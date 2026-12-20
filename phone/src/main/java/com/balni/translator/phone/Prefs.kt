package com.balni.translator.phone

import android.content.Context
import android.content.SharedPreferences
import com.balni.translator.shared.engine.GeminiModelPolicy
import com.balni.translator.shared.session.SessionState
import com.balni.translator.shared.usage.DailyUsage

/**
 * 이 휴대폰의 `SharedPreferences` 에만 저장하는 설정·상태.
 *
 * · **API 키는 [SecureKeyStore](EncryptedSharedPreferences · Android Keystore)에만** 저장한다 — 여기(평문 prefs)에 두지 않는다.
 * · 대화 원문·음성은 저장하지 않는다. 최근 번역 1건(복원용)과 사용량 합계(횟수·토큰)만 기기에 남는다.
 * · 설정 저장 → 앱 재시작 → 복원 대상: API 키 · 언어쌍 · 자동감지 · 마이크 경로 · 글자 크기 · TTS · 모델 ID ·
 *   자동 펌업 · 안경 연결 · 후원 URL · 턴 · 최근 번역 · 사용량 · 첫 실행 고지.
 */
class Prefs(context: Context) {

    companion object {
        const val PREFS_NAME = "balni_translator_prefs"

        /** 자동 펌업(연결 시 안경 자동 펌업) 기본값 — 켜짐 */
        const val DEFAULT_AUTO_PUSH_GLASSES: Boolean = true
        const val DEFAULT_TARGET_LANG = "en"
        val DEFAULT_MIC_PATH: String = MicPath.PHONE.key
        const val DEFAULT_FONT_SIZE_KEY = "medium"
        const val DEFAULT_MAX_LINES = 3
        const val DEFAULT_TTS_ON = false
        const val DEFAULT_AUTO_DETECT = false
        const val DEFAULT_MODEL_ID = GeminiModelPolicy.DEFAULT_MODEL
        const val DEFAULT_GLASSES_LINK_ON = false
        const val DEFAULT_ONBOARDING_ACCEPTED = false
        const val DEFAULT_DONATE_LINK: String = DonationPolicy.DEFAULT_LINK
        const val DEFAULT_TURN = "other"

        val SUPPORTED_TARGET_LANGS = listOf("en", "ja", "zh")

        fun normalizeTargetLang(code: String?): String {
            val c = code?.trim()?.lowercase().orEmpty().substringBefore('-')
            return if (c in SUPPORTED_TARGET_LANGS) c else DEFAULT_TARGET_LANG
        }

        fun normalizeFontSizeKey(key: String?): String = when (key) {
            "small", "medium", "large" -> key!!
            else -> DEFAULT_FONT_SIZE_KEY
        }
    }

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val keyStore: SecureKeyStore = SecureKeyStore.get(context.applicationContext ?: context)

    // ── API 키 (암호화 저장) ──────────────────────────────────────────

    var geminiApiKey: String
        get() = keyStore.getApiKey()
        set(value) {
            if (value.isBlank()) keyStore.clearApiKey() else keyStore.setApiKey(SettingsPolicy.normalizeApiKey(value))
        }

    val hasApiKey: Boolean get() = geminiApiKey.isNotBlank()

    // ── 언어 · 마이크 · 표시 ─────────────────────────────────────────

    /** 대상 언어 — `en` / `ja` / `zh` (한국어 ↔ 대상 언어) */
    var targetLang: String
        get() = normalizeTargetLang(sp.getString("target_lang", DEFAULT_TARGET_LANG))
        set(value) { sp.edit().putString("target_lang", normalizeTargetLang(value)).apply() }

    /** 선택적 자동 감지 — 켜면 상대 발화 언어를 참고 뱃지로만 알려 준다(방향은 턴으로만 결정) */
    var autoDetect: Boolean
        get() = sp.getBoolean("auto_detect", DEFAULT_AUTO_DETECT)
        set(value) { sp.edit().putBoolean("auto_detect", value).apply() }

    /** 마이크 경로 — `phone` / `glasses` / `hfp` */
    var micPath: MicPath
        get() = MicPath.fromKey(sp.getString("mic_path", DEFAULT_MIC_PATH))
        set(value) { sp.edit().putString("mic_path", value.key).apply() }

    val micPathKey: String get() = micPath.key

    var fontSizeKey: String
        get() = normalizeFontSizeKey(sp.getString("font_size", DEFAULT_FONT_SIZE_KEY))
        set(value) { sp.edit().putString("font_size", normalizeFontSizeKey(value)).apply() }

    var maxLines: Int
        get() = sp.getInt("max_lines", DEFAULT_MAX_LINES).coerceIn(1, 3)
        set(value) { sp.edit().putInt("max_lines", value.coerceIn(1, 3)).apply() }

    /** TTS 기본 OFF — 켜면 재생 중 마이크 게이트 + 300ms 쿨다운 */
    var ttsOn: Boolean
        get() = sp.getBoolean("tts_on", DEFAULT_TTS_ON)
        set(value) { sp.edit().putBoolean("tts_on", value).apply() }

    /** Gemini 모델 ID — 기본 `gemini-3.5-flash-lite`, 종료 모델은 저장 단계에서 기본값으로 정리 */
    var modelId: String
        get() = GeminiModelPolicy.normalize(sp.getString("model_id", DEFAULT_MODEL_ID))
        set(value) { sp.edit().putString("model_id", GeminiModelPolicy.normalize(value)).apply() }

    // ── 첫 실행 고지 3종 ─────────────────────────────────────────────

    var onboardingAccepted: Boolean
        get() = sp.getBoolean("onboarding_accepted", DEFAULT_ONBOARDING_ACCEPTED)
        set(value) { sp.edit().putBoolean("onboarding_accepted", value).apply() }

    // ── 대화 · 턴 복원 ───────────────────────────────────────────────

    var lastTurn: String
        get() = sp.getString("last_turn", DEFAULT_TURN) ?: DEFAULT_TURN
        set(value) { sp.edit().putString("last_turn", if (value == "me") "me" else "other").apply() }

    var sessionJson: String
        get() = sp.getString("session_json", "") ?: ""
        set(value) { sp.edit().putString("session_json", value).apply() }

    var lastOriginal: String
        get() = sp.getString("last_original", "") ?: ""
        set(value) { sp.edit().putString("last_original", value.take(400)).apply() }

    var lastKorean: String
        get() = sp.getString("last_korean", "") ?: ""
        set(value) { sp.edit().putString("last_korean", value.take(400)).apply() }

    var lastPron: String
        get() = sp.getString("last_pron", "") ?: ""
        set(value) { sp.edit().putString("last_pron", value.take(400)).apply() }

    var lastBadge: String
        get() = sp.getString("last_badge", "") ?: ""
        set(value) { sp.edit().putString("last_badge", value.take(60)).apply() }

    var lastEngine: String
        get() = sp.getString("last_engine", "") ?: ""
        set(value) { sp.edit().putString("last_engine", value).apply() }

    var lastAt: Long
        get() = sp.getLong("last_at", 0L)
        set(value) { sp.edit().putLong("last_at", value).apply() }

    // ── 사용량 (날짜별 횟수·토큰 합계만) ──────────────────────────────

    fun loadUsage(): DailyUsage = DailyUsage(
        dayKey = sp.getString("usage_day", "") ?: "",
        requests = sp.getInt("usage_requests", 0),
        inputTokens = sp.getLong("usage_input_tokens", 0L),
        outputTokens = sp.getLong("usage_output_tokens", 0L),
        lastModel = GeminiModelPolicy.normalize(sp.getString("usage_model", DEFAULT_MODEL_ID))
    )

    fun saveUsage(u: DailyUsage) {
        sp.edit()
            .putString("usage_day", u.dayKey)
            .putInt("usage_requests", u.requests)
            .putLong("usage_input_tokens", u.inputTokens)
            .putLong("usage_output_tokens", u.outputTokens)
            .putString("usage_model", u.lastModel)
            .apply()
    }

    // ── 업데이트 · 안경 연결 ─────────────────────────────────────────

    var autoPushGlasses: Boolean
        get() = sp.getBoolean("auto_push_glasses", DEFAULT_AUTO_PUSH_GLASSES)
        set(value) { sp.edit().putBoolean("auto_push_glasses", value).apply() }

    var glassesLinkOn: Boolean
        get() = sp.getBoolean("glasses_link_on", DEFAULT_GLASSES_LINK_ON)
        set(value) { sp.edit().putBoolean("glasses_link_on", value).apply() }

    var glassesVersionCode: Int
        get() = sp.getInt("glasses_version_code", -1)
        set(value) { sp.edit().putInt("glasses_version_code", value).apply() }

    var glassesVersionName: String
        get() = sp.getString("glasses_version_name", "") ?: ""
        set(value) { sp.edit().putString("glasses_version_name", value).apply() }

    var lastPushedGlassesVersionCode: Int
        get() = sp.getInt("last_pushed_glasses_version_code", 0)
        set(value) { sp.edit().putInt("last_pushed_glasses_version_code", value).apply() }

    var lastUpdateCheckAt: Long
        get() = sp.getLong("last_update_check_at", 0L)
        set(value) { sp.edit().putLong("last_update_check_at", value).apply() }

    // ── 후원 ─────────────────────────────────────────────────────────

    var donateLink: String
        get() = DonationPolicy.resolveLink(sp.getString("donate_link", null))
        set(value) { sp.edit().putString("donate_link", DonationPolicy.normalizeLink(value) ?: "").apply() }

    // ── 세션 요약 만든기 ─────────────────────────────────────────────

    fun currentSession(directionKey: String = "target_to_ko", active: Boolean = false): SessionState = SessionState(
        active = active,
        direction = if (directionKey == "ko_to_target") com.balni.translator.shared.engine.Direction.KO_TO_TARGET else com.balni.translator.shared.engine.Direction.TARGET_TO_KO,
        targetLang = targetLang,
        micPath = micPathKey,
        turn = lastTurn,
        keyStrip = "",
        lastGoText = lastOriginal,
        lastKoText = lastKorean,
        lastPron = lastPron,
        updatedAtMs = lastAt
    )
}
