package com.balni.translator.phone

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.balni.translator.shared.feedback.VoiceFeedbackPolicy
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * v1.6-FEEDBACK-EXIT-UPLOAD-01: **앱 종료 시 음성제보 일괄 자동 업로드**(WorkManager 작업자).
 *
 * · 로컬 `filesDir/voice_feedback/translator_feedback_<epoch>.json|.m4a` 를 오래된 것부터 비공개 GitHub
 *   `ssil247-boop/Balni-navi-feedback-` 의 **`translator-feedback/`** 폴더로 올린다(내비 `feedback/` 건드리지 않음).
 * · 업로드 전 `GET /repos/{owner}/{repo}` 로 **`private == true`** 를 확인한다 — 공개 저장소에는 절대 올리지 않는다.
 * · **토큰은 하드코딩하지 않는다** — 설정(⚙️ → 🔑 API 입력)에서 사용자가 1회 입력한 값을 Keystore 암호화 저장소에서 읽는다.
 * · **중복 방지(dedupe)**: 성공하면 로컬 json·m4a 를 지우고, 원격에 같은 이름이 이미 있으면(재시도·다른 기기) 건너뛰고 로컬만 정리한다.
 * · 네트워크 오류로 실패하면 `Result.retry()` 로 지수 백오프(30초) 재시도 — 앱을 다시 열면 시작 시 [TranslatorFeedbackScheduler.enqueueIfPending].
 */
class TranslatorFeedbackWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        return try {
            val repo = TranslatorFeedbackSettings.repo()
            val token = TranslatorFeedbackSettings.token(applicationContext)
            if (!VoiceFeedbackPolicy.isConfigured(repo, token)) {
                Log.i(TAG, "translator feedback upload skipped — 저장소·토큰 미설정(로컬 보관만)")
                TranslatorFeedbackSettings.lastResult = "토큰 미설정 — 로컬 보관만 (${TranslatorVoiceFeedback.pendingCount(applicationContext)}건 대기)"
                return Result.success()
            }
            val uploader = TranslatorFeedbackUploader(applicationContext)
            val res = uploader.uploadPendingBatch(repo, token)
            Log.i(TAG, "translator feedback batch done — uploaded=${res.uploaded} skipped=${res.skipped} failed=${res.failed}")
            TranslatorFeedbackSettings.lastResult = res.summary()
            if (res.retry) Result.retry() else Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "translator feedback batch error: ${e.javaClass.simpleName}")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "FeedbackUploadWorker"
    }
}

/** v1.6: 음성제보 업로드 설정 — 토큰은 [SecureKeyStore](Keystore 암호화)에만, 저장소는 비공개 기본값 */
object TranslatorFeedbackSettings {
    @Volatile var lastResult: String = ""

    fun repo(): String = VoiceFeedbackPolicy.DEFAULT_REPO

    fun token(context: Context): String = try {
        SecureKeyStore.get(context.applicationContext ?: context).getFeedbackToken()
    } catch (_: Exception) { "" }

    fun saveToken(context: Context, token: String) {
        SecureKeyStore.get(context.applicationContext ?: context).setFeedbackToken(token)
    }

    fun clearToken(context: Context) {
        SecureKeyStore.get(context.applicationContext ?: context).clearFeedbackToken()
    }

    fun isConfigured(context: Context): Boolean = VoiceFeedbackPolicy.isConfigured(repo(), token(context))
}

/** v1.6: 앱 종료(종료 버튼·뒤로가기)·시작 시 업로드 작업을 예약한다 */
object TranslatorFeedbackScheduler {

    private const val TAG = "FeedbackScheduler"

    /** 앱 시작 때 — 못 올린 제보가 남아 있을 때만 예약한다 */
    fun enqueueIfPending(context: Context): Boolean {
        return try {
            val app = context.applicationContext ?: context
            if (TranslatorVoiceFeedback.pendingCount(app) <= 0) return false
            enqueue(app)
        } catch (e: Exception) {
            Log.w(TAG, "음성제보 재시도 예약 확인 실패: ${e.javaClass.simpleName}")
            false
        }
    }

    /** 앱 종료 때 — 버튼 없이 자동 예약(네트워크 연결 시 실행, 실패 시 지수 백오프 재시도) */
    fun enqueue(context: Context): Boolean {
        return try {
            val app = context.applicationContext ?: context
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<TranslatorFeedbackWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(VoiceFeedbackPolicy.WORK_NAME)
                .build()
            WorkManager.getInstance(app)
                .enqueueUniqueWork(VoiceFeedbackPolicy.WORK_NAME, ExistingWorkPolicy.KEEP, request)
            true
        } catch (e: Exception) {
            Log.w(TAG, "음성제보 업로드 예약 실패: ${e.javaClass.simpleName}")
            false
        }
    }

}

/**
 * v1.6: 비공개 GitHub `translator-feedback/` 폴더 업로더 — `private == true` 검증 · 중복 방지 · 토큰 로그 금지.
 */
class TranslatorFeedbackUploader(private val context: Context) {

    data class BatchResult(
        val uploaded: Int,
        val skipped: Int,
        val failed: Int,
        val retry: Boolean = failed > 0
    ) {
        fun summary(): String = when {
            uploaded > 0 && skipped > 0 -> "업로드 ${uploaded}건 · 이미 있음 ${skipped}건"
            uploaded > 0 -> "업로드 완료 ${uploaded}건"
            skipped > 0 && failed == 0 -> "이미 올라가 있음 ${skipped}건 — 로컬 정리"
            failed > 0 -> "업로드 실패 ${failed}건 — 로컬 보존·재시도"
            else -> "올릴 음성제보 없음"
        }
    }

    private class UploadHttpException(val code: Int, message: String) : Exception(message)

    @Volatile var lastStatus: String = ""
        private set

    /** 로컬 대기 음성제보를 오래된 것부터 올린다(동기, Worker 에서 호출) */
    fun uploadPendingBatch(repo: String, token: String): BatchResult {
        val dir = File(context.applicationContext.filesDir, VoiceFeedbackPolicy.DIR_NAME)
        val names = dir.listFiles()?.filter { it.isFile }?.map { it.name } ?: emptyList()
        val pending = VoiceFeedbackPolicy.pendingJsonNames(names)
        if (pending.isEmpty()) {
            lastStatus = "올릴 음성제보 없음"
            return BatchResult(0, 0, 0)
        }
        if (!isPrivateRepo(repo, token)) {
            lastStatus = "공개 저장소는 업로드 금지 — 로컬 보관만"
            Log.w(TAG, "translator feedback skipped: repo not private")
            return BatchResult(0, 0, 0, retry = false)
        }
        var uploaded = 0
        var skipped = 0
        var failed = 0
        for (name in pending) {
            val jsonFile = File(dir, name)
            if (!jsonFile.exists()) continue
            try {
                val json = jsonFile.readText(Charsets.UTF_8)
                val hasAudio = VoiceFeedbackPolicy.parseHasAudio(json)
                val audioName = VoiceFeedbackPolicy.audioNameFor(name, hasAudio)
                val audioFile = audioName?.let { File(dir, it) }
                val remoteJson = VoiceFeedbackPolicy.remotePath(name)
                // 중복 방지(dedupe): 원격에 같은 이름이 이미 있으면 다시 올리지 않는다
                if (remoteExists(repo, token, remoteJson)) {
                    removeLocal(jsonFile, audioFile)
                    skipped++
                    continue
                }
                putContents(repo, token, remoteJson, json.toByteArray(Charsets.UTF_8), "Add translator feedback $name")
                if (audioName != null && audioFile != null && audioFile.exists()) {
                    val remoteAudio = VoiceFeedbackPolicy.remotePath(audioName)
                    if (!remoteExists(repo, token, remoteAudio)) {
                        putContents(repo, token, remoteAudio, audioFile.readBytes(), "Add translator feedback audio $audioName")
                    }
                }
                removeLocal(jsonFile, audioFile)
                uploaded++
            } catch (e: UploadHttpException) {
                if (e.code == 422) {
                    // GitHub Contents API 422 = 같은 경로가 이미 있음(sha 없이 덮어쓰기 불가) → 중복으로 정리
                    val hasAudio = try { VoiceFeedbackPolicy.parseHasAudio(jsonFile.readText(Charsets.UTF_8)) } catch (_: Exception) { false }
                    removeLocal(jsonFile, VoiceFeedbackPolicy.audioNameFor(name, hasAudio)?.let { File(dir, it) })
                    skipped++
                } else {
                    failed++
                    Log.w(TAG, "translator feedback item failed: HTTP ${e.code}")
                }
            } catch (e: Exception) {
                failed++
                Log.w(TAG, "translator feedback item failed: ${e.javaClass.simpleName}")
            }
        }
        lastStatus = when {
            failed > 0 -> "업로드 실패 ${failed}건 — 로컬 보존"
            uploaded > 0 -> "업로드 완료 ${uploaded}건"
            else -> "이미 올라가 있음 ${skipped}건"
        }
        return BatchResult(uploaded, skipped, failed)
    }

    private fun removeLocal(jsonFile: File, audioFile: File?) {
        try { jsonFile.delete() } catch (_: Exception) {}
        try { if (audioFile != null && audioFile.exists()) audioFile.delete() } catch (_: Exception) {}
    }

    /** 공개 저장소 방지 — `GET /repos/{owner}/{repo}` 의 `private == true` 만 허용 */
    fun isPrivateRepo(repo: String, token: String): Boolean {
        val conn = (URL(VoiceFeedbackPolicy.repoApiUrl(repo)).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Authorization", "Bearer ${token.trim()}")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BalniTranslator")
        }
        try {
            if (conn.responseCode !in 200..299) return false
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return VoiceFeedbackPolicy.isPrivateRepoJson(body)
        } catch (_: Exception) {
            return false
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }

    private fun remoteExists(repo: String, token: String, path: String): Boolean {
        val conn = (URL(VoiceFeedbackPolicy.contentsApiUrl(repo, path)).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Authorization", "Bearer ${token.trim()}")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BalniTranslator")
        }
        return try {
            conn.responseCode == 200
        } catch (_: Exception) {
            false
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }

    private fun putContents(repo: String, token: String, path: String, bytes: ByteArray, message: String) {
        val conn = (URL(VoiceFeedbackPolicy.contentsApiUrl(repo, path)).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer ${token.trim()}")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "BalniTranslator")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            val payload = "{\"message\":${com.balni.translator.shared.MiniJson.quote(message)}," +
                "\"content\":\"${Base64.encodeToString(bytes, Base64.NO_WRAP)}\"}"
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) throw UploadHttpException(code, "GitHub contents upload HTTP $code")
        } finally {
            try { conn.disconnect() } catch (_: Exception) {}
        }
    }

    companion object {
        private const val TAG = "TranslatorFeedback"
    }
}
