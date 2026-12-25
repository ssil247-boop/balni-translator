package com.balni.translator.shared.feedback

import com.balni.translator.shared.MiniJson
import com.balni.translator.shared.bool
import java.io.File

/**
 * v1.6 (VOICE-FEEDBACK-TAB-01 / FEEDBACK-EXIT-UPLOAD-01): **폰 앱 음성제보 정책** — 순수 Kotlin/JVM.
 *
 * · 폰 앱 `음성제보` 탭에서 개선사항을 말하고 **`"음성제보"` 또는 `"음성저장"`** 이라고 말하면
 *   STT 글 + `.m4a` 음성을 `filesDir/voice_feedback/translator_feedback_<epoch>.json|.m4a` 로 로컬 저장한다.
 * · 앱을 종료할 때 비공개 GitHub 저장소 `ssil247-boop/Balni-navi-feedback-` 의 **`translator-feedback/`**
 *   폴더로 자동 업로드한다(WorkManager 백오프 재시도 · 중복 방지 · `private == true` 검증 · 토큰 미하드코딩).
 * · 이 파일은 이름 규칙 · 트리거 문구 · JSON 직렬화 · 업로드 경로/검증만 담는다(네트워크·Android 의존 없음).
 */
data class VoiceFeedbackMeta(
    val epochMs: Long,
    val appVersion: String = "",
    val sttText: String = "",
    val hasAudio: Boolean = false,
    val audioMs: Long = 0L,
    /** STT 를 어디서 얻었는지 — `system_stt`(기기 음성인식) / `system_stt_pipe`(API 33+ 파이프) / `none` */
    val sttEngine: String = STT_ENGINE_NONE,
    /** `"음성제보"`·`"음성저장"` 트리거로 자동 저장됐는지(수동 저장이면 false) */
    val autoSaved: Boolean = false,
    val note: String = "",
    val source: String = SOURCE
) {
    companion object {
        const val STT_ENGINE_NONE = "none"
        const val STT_ENGINE_SYSTEM = "system_stt"
        const val STT_ENGINE_PIPE = "system_stt_pipe"
        const val SOURCE = "translator_voice_feedback"
    }
}

object VoiceFeedbackPolicy {

    /** 로컬 보관 폴더 — `filesDir/voice_feedback` */
    const val DIR_NAME = "voice_feedback"
    /** 비공개 GitHub 저장소 안의 업로드 경로(내비 `feedback/` 폴더는 건드리지 않는다) */
    const val REMOTE_FOLDER = "translator-feedback"
    const val FILE_PREFIX = "translator_feedback"
    /** 비공개 저장소 기본값 — 토큰은 절대 여기 하드코딩하지 않는다(사용자가 설정에 1회 입력) */
    const val DEFAULT_REPO = "ssil247-boop/Balni-navi-feedback-"
    const val WORK_NAME = "translator_feedback_upload"
    const val MAX_LOCAL_FILES = 60
    const val MAX_LOCAL_BYTES = 20L * 1024 * 1024
    /** 한 번의 음성제보 녹음 상한(30초) */
    const val MAX_RECORD_MS = 30_000L
    const val MIN_RECORD_MS = 400L
    /** 자동 저장을 부르는 말 — 띄어쓰기 변형("음성 제보"·"음성 저장")도 인식한다 */
    val SAVE_PHRASES: List<String> = listOf("음성제보", "음성저장")

    private val NAME_RE = Regex("^" + FILE_PREFIX + "_(\\d+)\\.(json|m4a)$")
    private val SAVE_PHRASE_RE = Regex("음성\\s*(제보|저장)")

    fun fileNameOf(epochMs: Long, ext: String): String = "${FILE_PREFIX}_${epochMs}.$ext"

    fun epochOf(fileName: String): Long? = NAME_RE.matchEntire(fileName)?.groupValues?.get(1)?.toLongOrNull()

    fun isRemoteName(fileName: String): Boolean = NAME_RE.matches(fileName)

    /** 업로드 대기 JSON — 오래된 것부터(epoch 오름차순). JSON 없는 고아 `.m4a` 는 올리지 않는다. */
    fun pendingJsonNames(fileNames: List<String>): List<String> =
        fileNames.mapNotNull { n ->
            val m = NAME_RE.matchEntire(n) ?: return@mapNotNull null
            if (m.groupValues[2] != "json") null else epochOf(n)?.let { n to it }
        }.sortedBy { it.second }.map { it.first }

    /** JSON 하나에 함께 올릴 오디오 파일 이름 (없으면 null) */
    fun audioNameFor(jsonName: String, hasAudio: Boolean): String? {
        if (!hasAudio) return null
        val epoch = epochOf(jsonName) ?: return null
        return fileNameOf(epoch, "m4a")
    }

    /** 말 안에 `"음성제보"`/`"음성저장"` 이 들어 있는가 — 띄어쓰기·문장부호 무시 */
    fun containsSavePhrase(text: String): Boolean {
        if (text.isBlank()) return false
        val compact = text.replace(Regex("\\s+"), "")
        if (SAVE_PHRASES.any { compact.contains(it) }) return true
        return SAVE_PHRASE_RE.containsMatchIn(text)
    }

    /** 저장할 STT 글에서 **문장 끝의 명령 트리거**("음성제보"·"음성저장")를 뗀다. 문장 중간의 같은 말("음성 제보하는 방법…")은 뺀지 않는다. */
    fun stripSavePhrase(text: String): String {
        val t = text.trim()
        if (t.isEmpty()) return ""
        val trailing = Regex("[\\s,.;!?~。、…]*음성\\s*(제보|저장)[\\s.!?~。…]*$")
        val stripped = trailing.replace(t, "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('?', '.', ',', '!', '~', '。', '、', '…')
            .trim()
        if (stripped.isNotBlank()) return stripped
        // 트리거 문구만 말한 경우 → 빈 글이 되지 않게 원문을 남긴다
        val anywhere = SAVE_PHRASE_RE.replace(t, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('?', '.', ',', '!', '~', '。', '、', '…')
            .trim()
        return anywhere.ifBlank { t }
    }

    /** STT 글 (트리거 문구 포함) → 저장용 글. 비어 있으면 그대로 빈 문자열 */
    fun sttForSave(raw: String): String = stripSavePhrase(raw).ifBlank { raw.trim() }

    /** 피드백 JSON — 토큰 등 비밀값은 절대 넣지 않는다. */
    fun buildJson(meta: VoiceFeedbackMeta): String {
        val sb = StringBuilder(512)
        sb.append('{')
        sb.append("\"ts\":").append(meta.epochMs).append(',')
        sb.append("\"source\":").append(MiniJson.quote(meta.source)).append(',')
        sb.append("\"appVersion\":").append(MiniJson.quote(meta.appVersion)).append(',')
        sb.append("\"sttText\":").append(MiniJson.quote(meta.sttText.trim().take(4000))).append(',')
        sb.append("\"hasAudio\":").append(meta.hasAudio).append(',')
        sb.append("\"audioMs\":").append(meta.audioMs.coerceAtLeast(0L)).append(',')
        sb.append("\"sttEngine\":").append(MiniJson.quote(meta.sttEngine)).append(',')
        sb.append("\"autoSaved\":").append(meta.autoSaved)
        if (meta.note.isNotBlank()) sb.append(",\"note\":").append(MiniJson.quote(meta.note.take(400)))
        sb.append('}')
        return sb.toString()
    }

    fun parseHasAudio(json: String): Boolean = try {
        MiniJson.parseObject(json)?.bool("hasAudio") ?: false
    } catch (_: Exception) {
        false
    }

    /** GitHub `GET /repos/{owner}/{repo}` 응답에서 `private == true` 인가 */
    fun isPrivateRepoJson(json: String): Boolean = try {
        MiniJson.parseObject(json)?.bool("private") ?: false
    } catch (_: Exception) {
        false
    }

    fun isValidRepoSlug(slug: String?): Boolean {
        val s = slug?.trim().orEmpty()
        if (s.isEmpty()) return false
        val parts = s.split("/")
        if (parts.size != 2) return false
        val re = Regex("^[A-Za-z0-9_.-]{1,100}$")
        return re.matches(parts[0]) && re.matches(parts[1])
    }

    /** 저장소·토큰이 모두 있어야 업로드한다(토큰은 사용자가 설정에 입력한 값만) */
    fun isConfigured(repo: String?, token: String?): Boolean =
        isValidRepoSlug(repo) && !token.isNullOrBlank()

    fun repoApiUrl(repo: String): String = "https://api.github.com/repos/${repo.trim()}"

    fun contentsApiUrl(repo: String, path: String): String =
        "https://api.github.com/repos/${repo.trim()}/contents/$path"

    fun remotePath(fileName: String): String = "$REMOTE_FOLDER/$fileName"

    fun effectiveRepo(stored: String?): String = stored?.trim().orEmpty().ifBlank { DEFAULT_REPO }

    /** 로컬 보관 상한(건수·용량)으로 오래된 것부터 정리한다. 남긴 파일 목록 반환. */
    fun pruneLocal(dir: File, maxFiles: Int = MAX_LOCAL_FILES, maxBytes: Long = MAX_LOCAL_BYTES): List<File> {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: return emptyList()
        val kept = ArrayList<File>()
        var total = 0L
        for (f in files) {
            total += f.length()
            if (kept.size < maxFiles && total <= maxBytes) kept.add(f) else {
                try { f.delete() } catch (_: Exception) {}
            }
        }
        return kept
    }
}
