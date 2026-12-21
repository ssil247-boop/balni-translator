package com.balni.translator.phone

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.balni.translator.shared.update.ApkTransfer
import com.balni.translator.shared.update.ReleaseAsset
import com.balni.translator.shared.update.ReleaseInfo
import com.balni.translator.shared.update.ReleaseManifest
import com.balni.translator.shared.update.UpdatePolicy
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * GitHub Release `apk-latest` 확인·내려받기·설치.
 *
 * · 확인: `https://api.github.com/repos/ssil247-boop/balni-translator/releases/tags/apk-latest` (공개 API, 토큰 없음)
 *   → 본문의 `VERSION_CODE=1` / `VERSION_NAME=1.0` 으로 버전 비교
 * · 자산 이름은 버전마다 바뀐다 — `BalniTranslator-Phone-v1.0.apk`, `BalniTranslator-Glasses-v1.0.apk` (접두사로 찾는다)
 * · 내려받기: 릴리스의 `sha256.txt` 를 먼저 받아 해시를 읽고, APK 를 받으면서 SHA-256 을 계산해 대조한다.
 *   대조에 실패한 파일은 지우고 설치하지 않는다.
 * · `Accept-Encoding: identity` — 프록시·CDN 압축으로 해시가 어긋나지 않게 원본 바이트로 받는다.
 * · 설치는 `FileProvider` URI + `ACTION_VIEW` 로 안드로이드 패키지 설치 화면을 연다.
 */
class UpdateManager(private val context: Context, private val prefs: Prefs) {

    companion object {
        private const val TAG = "TranslatorUpdate"
        val RELEASE_API: String =
            "https://api.github.com/repos/${ReleaseInfo.REPO_OWNER}/${ReleaseInfo.REPO_NAME}/releases/tags/${ReleaseInfo.RELEASE_TAG}"
        private const val TIMEOUT_MS = 15_000
        private const val JSON_LIMIT = 1_000_000
        private const val SHA_LIMIT = 64 * 1024
        private val RELEASE_TTL_MS = 10 * 60_000L

        /** 자동 펌업 경로가 새 APK 를 내려받으려 할 때 보여 주는 문구(비밀번호 원문 없음) */
        const val PASSWORD_REQUIRED_MESSAGE: String = UpdatePolicy.PASSWORD_REQUIRED_MESSAGE
    }

    data class Check(val ok: Boolean, val remote: ReleaseInfo?, val message: String)

    data class Download(val ok: Boolean, val file: File?, val message: String)

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var cached: ReleaseInfo? = null
    @Volatile private var cachedAt = 0L

    val localVersionCode: Int get() = BuildConfig.VERSION_CODE
    val localVersionName: String get() = BuildConfig.VERSION_NAME

    private val updateDir: File
        get() = File(context.filesDir, "updates").apply { if (!exists()) mkdirs() }

    fun apkFile(assetName: String): File = File(updateDir, assetName)

    private fun markerFile(assetName: String): File = File(updateDir, "$assetName.version")

    // ── 릴리스 확인 ───────────────────────────────────────────────────

    fun cachedRelease(): ReleaseInfo? {
        val value = cached
        return if (value != null && System.currentTimeMillis() - cachedAt < RELEASE_TTL_MS) value else null
    }

    fun fetchReleaseBlocking(force: Boolean = false): ReleaseInfo? {
        if (!force) cachedRelease()?.let { return it }
        return try {
            val bytes = httpGetBytes(RELEASE_API, "application/vnd.github+json", JSON_LIMIT)
            val json = String(bytes, Charsets.UTF_8)
            val info = ReleaseManifest.parseReleaseJson(json)
            if (info == null) {
                Log.w(TAG, "릴리스 응답을 해석하지 못했습니다: ${json.take(120)}")
            } else {
                cached = info
                cachedAt = System.currentTimeMillis()
                prefs.lastUpdateCheckAt = cachedAt
            }
            info
        } catch (e: Exception) {
            Log.w(TAG, "릴리스 확인 실패: ${e.message}")
            cached
        }
    }

    fun checkAsync(force: Boolean = true, done: (Check) -> Unit) {
        Thread {
            val remote = fetchReleaseBlocking(force)
            val result = when {
                remote == null -> Check(false, null, "업데이트 정보를 확인하지 못했습니다 (네트워크·릴리스 확인)")
                else -> Check(true, remote, "확인 완료")
            }
            main.post { done(result) }
        }.start()
    }

    // ── 내려받기 ──────────────────────────────────────────────────────

    fun cachedApk(assetName: String, versionCode: Int): File? {
        val file = apkFile(assetName)
        if (!file.exists() || file.length() <= 0L) return null
        val marker = markerFile(assetName)
        val marked = if (marker.exists()) marker.readText().trim().toIntOrNull() ?: 0 else 0
        if (marked != versionCode) return null
        return file
    }

    fun downloadAsync(
        asset: ReleaseAsset,
        versionCode: Int,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null,
        /** false 면 새 내려받기를 막고 이미 받아 둔 APK 만 돌려준다(자동 펌업 경로용 — 비밀번호 게이트는 수동 경로만). */
        allowNetworkDownload: Boolean = true,
        done: (Download) -> Unit
    ) {
        Thread {
            val result = downloadBlocking(asset, versionCode, onProgress, allowNetworkDownload)
            main.post { done(result) }
        }.start()
    }

    /**
     * APK 내려받기 — 해시 확인까지 끝나야 성공이다.
     * 이미 같은 버전을 받아 두었으면 네트워크를 쓰지 않고 그 파일을 돌려준다.
     * [allowNetworkDownload] 가 false 면 새 내려받기를 하지 않는다(이미 받아 둔 APK 만 허용).
     */
    fun downloadBlocking(
        asset: ReleaseAsset,
        versionCode: Int,
        onProgress: ((sentBytes: Long, totalBytes: Long) -> Unit)? = null,
        allowNetworkDownload: Boolean = true
    ): Download {
        if (versionCode <= 0) return Download(false, null, "릴리스에 VERSION_CODE 가 없습니다")
        val assetName = asset.name
        if (asset.downloadUrl.isBlank()) return Download(false, null, "$assetName 주소가 없습니다")

        // 자동 펌업 경로는 이미 내려받은 APK 만 보낸다 — 새 내려받기는 비밀번호 게이트(수동)만.
        if (!allowNetworkDownload && cachedApk(assetName, versionCode) == null) {
            return Download(false, null, UpdatePolicy.PASSWORD_REQUIRED_MESSAGE)
        }

        val release = cachedRelease() ?: fetchReleaseBlocking()
        val shaUrl = release?.sha256Asset?.downloadUrl
            ?: return Download(false, null, "릴리스에 sha256.txt 가 없습니다")
        val expected = try {
            val shaText = String(httpGetBytes(shaUrl, "text/plain", SHA_LIMIT), Charsets.UTF_8)
            ReleaseManifest.sha256For(shaText, assetName)
        } catch (e: Exception) {
            Log.w(TAG, "sha256.txt 를 읽지 못했습니다: ${e.message}")
            null
        }
        if (expected == null) return Download(false, null, "sha256.txt 에 $assetName 해시가 없습니다")

        cachedApk(assetName, versionCode)?.let { file ->
            if (ReleaseManifest.sha256Matches(expected, ApkTransfer.sha256Hex(file.readBytes()))) {
                return Download(true, file, "이미 받아 둔 ${file.name}")
            }
            file.delete()
        }

        val tmp = File(updateDir, "$assetName.part")
        var written = 0L
        try {
            tmp.delete()
            val total = asset.size
            val digest = MessageDigest.getInstance("SHA-256")
            var connection: HttpURLConnection? = null
            try {
                connection = open(asset.downloadUrl, "application/octet-stream")
                val code = connection.responseCode
                if (code != 200) throw IOException("HTTP $code")
                val declaredTotal = if (total > 0L) total else connection.contentLengthLong
                FileOutputStream(tmp).use { out ->
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(64 * 1024)
                        var lastReport = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            out.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            written += read
                            if (written - lastReport >= 512 * 1024) {
                                lastReport = written
                                onProgress?.invoke(written, declaredTotal)
                            }
                        }
                    }
                }
                onProgress?.invoke(written, if (declaredTotal > 0) declaredTotal else written)
            } finally {
                try { connection?.disconnect() } catch (_: Exception) {}
            }
            if (written <= 0L) return Download(false, null, "내려받은 파일이 비어 있습니다")
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!ReleaseManifest.sha256Matches(expected, actual)) {
                tmp.delete()
                return Download(false, null, "SHA-256 이 릴리스와 다릅니다 — 파일을 지웠습니다")
            }
            val target = apkFile(assetName)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            markerFile(assetName).writeText(versionCode.toString())
            return Download(true, target, "${target.name} 내려받기 완료 (${formatMb(written)})")
        } catch (e: Exception) {
            Log.w(TAG, "내려받기 실패: ${e.message}")
            try { tmp.delete() } catch (_: Exception) {}
            return Download(false, null, e.message ?: "내려받기 실패")
        }
    }

    // ── 설치 ──────────────────────────────────────────────────────────

    fun canInstallPackages(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openInstallPermissionSettings() {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                .setData(Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            Log.w(TAG, "설정 화면을 열지 못했습니다: ${e.message}")
        }
    }

    /** 패키지 설치 화면 열기 — null 이면 성공, 아니면 사용자에게 보여 줄 이유 */
    fun install(file: File, authoritySuffix: String = "fileprovider"): String? {
        if (!file.exists()) return "업데이트 파일이 없습니다"
        if (!canInstallPackages()) return "설정에서 이 앱의 '출처를 알 수 없는 앱 설치'를 허용해 주세요"
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.$authoritySuffix", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            null
        } catch (e: Exception) {
            Log.w(TAG, "설치 화면을 열지 못했습니다: ${e.message}")
            "설치 화면을 열지 못했습니다: ${e.message}"
        }
    }

    // ── HTTP ──────────────────────────────────────────────────────────

    private fun open(url: String, accept: String): HttpURLConnection {
        var current = URL(url)
        if (current.protocol != "https") throw IOException("HTTPS 주소만 허용합니다")
        var redirects = 0
        while (true) {
            val connection = current.openConnection() as HttpURLConnection
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "BalniTranslator/${BuildConfig.VERSION_NAME}")
            connection.setRequestProperty("Accept", accept)
            // 프록시·CDN 이 압축을 걸면 SHA-256 이 어긋나므로 원본 바이트로 받는다.
            connection.setRequestProperty("Accept-Encoding", "identity")
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank() || ++redirects > 5) throw IOException("리디렉션 오류 ($code)")
                val next = URL(current, location)
                // v1.1: HTTPS 가 아닌 리디렉션은 거부(다운그레이드 공격 방지)
                if (next.protocol != "https") throw IOException("HTTPS 가 아닌 리디렉션을 거부했습니다")
                current = next
                continue
            }
            return connection
        }
    }

    private fun httpGetBytes(url: String, accept: String, limit: Int): ByteArray {
        val connection = open(url, accept)
        try {
            val code = connection.responseCode
            if (code != 200) throw IOException("HTTP $code")
            connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (out.size() < limit) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, minOf(read, limit - out.size()))
                }
                return out.toByteArray()
            }
        } finally {
            try { connection.disconnect() } catch (_: Exception) {}
        }
    }

    private fun formatMb(bytes: Long): String =
        String.format(java.util.Locale.KOREA, "%.1fMB", bytes / 1024.0 / 1024.0)
}
