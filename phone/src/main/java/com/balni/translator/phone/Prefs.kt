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
        /** v1.3: 안경 글자 크기 기본 = 자동(탄력) — 작게 24px·4줄 / 보통 30px·3줄 / 크게 36px·2줄 */
        const val DEFAULT_FONT_SIZE_KEY = "auto"
        const val DEFAULT_MAX_LINES = 3
        const val DEFAULT_TTS_ON = false
        const val DEFAULT_AUTO_DETECT = false
        const val DEFAULT_MODEL_ID = GeminiModelPolicy.DEFAULT_MODEL
        /** v1.1: 안경 연결 기본 ON — 설정을 따로 켜지 않아도 왕복 가능(P-16) */
        const val DEFAULT_GLASSES_LINK_ON = true
        const val DEFAULT_ONBOARDING_ACCEPTED = false
        const val DEFAULT_DONATE_LINK: String = DonationPolicy.DEFAULT_LINK
        const val DEFAULT_TURN = "other"
        const val DEFAULT_TONE_MODE = "auto"
        const val DEFAULT_ON_DEVICE_ONLY = false
        const val DEFAULT_SECURE_FLAG = false
        const val DEFAULT_NIGHT_MODE = false
        const val DEFAULT_SESSION_LOG_ON = false
        /** v1.3 #4: 3초 자동 이어듣기 — 자동 턴 전환 기본 OFF (수동 1탭 전환을 기본으로) */
        const val DEFAULT_AUTO_CONTINUE_3S = false
        /** v1.2: 이어폰 전용 TTS (블루투스 이어폰 미연결 시 스피커 출력 금지) */
        const val DEFAULT_EARBUD_ONLY = false
        /** v1.4 #22: 배터리 절약 + 눈 피로 방지 모드 — 기본 ON */
        const val DEFAULT_ECO_MODE = true
        /** v1.4 #20: 통역 중 상대 안내 카드 — 기본 ON */
        const val DEFAULT_PARTNER_NOTICE_ON = true
        /** v1.4 #13: 한글 발음 강약·억양 안내 — 기본 ON */
        const val DEFAULT_PRON_GUIDE_ON = true
        /** v1.4 #21: 무음 자동 일시정지 — 기본 3분 */
        const val DEFAULT_IDLE_PAUSE = "3m"
        /** v1.4 #19: 듣기 범위 — 기본 앞사람 1:1 */
        const val DEFAULT_LISTEN_RANGE = "one"
        /** v1.4 #5: 현지어 TTS 속도·목소리 */
        const val DEFAULT_TTS_SPEED = "1.0"
        const val DEFAULT_TTS_VOICE = "default"
        /** v1.4 #18: 자동 언어 감지 모드 — 기본 OFF(수동 언어 선택 유지) */
        const val DEFAULT_AUTO_LANG_MODE = false
        /** v1.5: 명시적 전화 통역 모드 — 기본 OFF(v1.4처럼 통화 중 차단 유지) */
        const val DEFAULT_CALL_TRANSLATION_MODE = false
        /** v1.5: 데이터 절약 (로밍·미터드) — 기본 OFF */
        const val DEFAULT_DATA_SAVER = false
        /** v1.5: 대화 기록함(6개월 보관) — 기본 OFF(옵트인) */
        const val DEFAULT_ARCHIVE_ON = false
        const val DEFAULT_ARCHIVE_RETENTION_DAYS = 90
        /** v1.5: 야외·햇빛 프리셋 — 기본 OFF(eco 0.5 유지) */
        const val DEFAULT_OUTDOOR_MODE = false

        /** v1.8-GEMINI-LIVE-TRANSLATE-WS-01: Gemini Live 동시통역 기본값 — 발니님 지시(2026-12-30 `아니 바로 제미나이 라이브로 해`)로 기본 ON.
         *  OFF 로 토글하면 기존 방식(방법 A 스트리밍)으로 동작한다. 실패 시 자동으로 기존 방식으로 폴백한다. */
        const val DEFAULT_LIVE_TRANSLATE_ON = true
        /** v1.5: 조용한 곳 모드 — 기본 OFF */
        const val DEFAULT_QUIET_MODE = false

        /** v1.5: 지원 18개 언어 — [LangRegistry] 단일 표에서 파생 (nl·ms·yue·ar 추가) */
        val SUPPORTED_TARGET_LANGS: List<String> = com.balni.translator.shared.lang.LangRegistry.SUPPORTED_CODES

        /** v1.5: 지역 변이(선택) — en-GB · es-419 · pt-BR */
        val VARIANT_TARGET_LANGS: List<String> = com.balni.translator.shared.lang.LangRegistry.VARIANT_CODES

        fun normalizeTargetLang(code: String?): String = com.balni.translator.shared.lang.LangRegistry.normalize(code)

        fun normalizeFontSizeKey(key: String?): String = when (key) {
            "auto", "small", "medium", "large" -> key!!
            else -> DEFAULT_FONT_SIZE_KEY
        }

        /** 글자 크기 설정별 안경 본문 최대 줄 수 — 자동 3 · 작게 4 · 보통 3 · 크게 2 */
        fun linesForFontKey(key: String?): Int = when (normalizeFontSizeKey(key)) {
            "small" -> 4
            "large" -> 2
            else -> 3
        }

        /** 글자 크기 설정별 폰이 줄나눔할 때 쓰는 기준 글자 크기 */
        fun wrapFontPx(key: String?, urgent: Boolean): Float = when (normalizeFontSizeKey(key)) {
            "small" -> 24f
            "large" -> 36f
            "medium" -> 30f
            else -> if (urgent) 24f else 30f
        }
    }

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val keyStore: SecureKeyStore = SecureKeyStore.get(context.applicationContext ?: context)

    // ── API 키 (암호화 저장) ──────────────────────────────────────────

    /** v1.7.2-MINOR-CLEANUP-OPT-01: API 키 메모리 캐시 — 매 턴 Keystore 복호화를 반복하지 않는다 */
    @Volatile private var apiKeyCache: String? = null

    var geminiApiKey: String
        get() {
            apiKeyCache?.let { return it }
            val loaded = keyStore.getApiKey()
            apiKeyCache = loaded
            return loaded
        }
        set(value) {
            if (value.isBlank()) {
                keyStore.clearApiKey()
                apiKeyCache = ""
            } else {
                val norm = SettingsPolicy.normalizeApiKey(value)
                keyStore.setApiKey(norm)
                apiKeyCache = norm
            }
        }

    val hasApiKey: Boolean get() = geminiApiKey.isNotBlank()

    /** Keystore 암호화 저장소를 쓸 수 있는가 — false 면 앱 전용 평문 저장소 폴백(고지용) */
    val keyStoreEncrypted: Boolean get() = keyStore.encrypted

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

    /** v1.7.2-MIC-LEVEL-METER-AND-SOURCE-P0-01: 폰 마이크 입력 소스 — `auto`(음성인식 → MIC 폴백) / `vr` / `mic` */
    var micSourceMode: com.balni.translator.shared.v172.MicSourceMode
        get() = com.balni.translator.shared.v172.MicSourceMode.fromKey(sp.getString("mic_source", "auto"))
        set(value) { sp.edit().putString("mic_source", value.key).apply() }

    /** v1.7.2-SPEAKER-GENDER-REGIONAL-PROMPT-01: 화자 성별 — `auto` / `male` / `female` */
    var speakerGender: String
        get() = sp.getString("speaker_gender", "auto")?.let { if (it in setOf("male", "female")) it else "auto" } ?: "auto"
        set(value) { sp.edit().putString("speaker_gender", if (value in setOf("male", "female")) value else "auto").apply() }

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

    // ── v1.1 톤 · 관계 프로필 · 프라이버시 ─────────────────────────────

    /** 톤 모드 — auto / formal / casual / intimate */
    var toneMode: String
        get() = com.balni.translator.shared.engine.TonePolicy.normalize(sp.getString("tone_mode", DEFAULT_TONE_MODE))
        set(value) { sp.edit().putString("tone_mode", com.balni.translator.shared.engine.TonePolicy.normalize(value)).apply() }

    var partnerName: String
        get() = sp.getString("partner_name", "") ?: ""
        set(value) { sp.edit().putString("partner_name", value.take(40)).apply() }

    var partnerRelation: String
        get() = sp.getString("partner_relation", "") ?: ""
        set(value) { sp.edit().putString("partner_relation", value.take(40)).apply() }

    /** 용어집 — `원어=번역` 줄 목록(선택) */
    var glossary: String
        get() = sp.getString("glossary", "") ?: ""
        set(value) { sp.edit().putString("glossary", value.take(400)).apply() }

    /** 온디바이스 전용(ML Kit) 토글 — Gemini 로 보내지 않는다 */
    var onDeviceOnly: Boolean
        get() = sp.getBoolean("on_device_only", DEFAULT_ON_DEVICE_ONLY)
        set(value) { sp.edit().putBoolean("on_device_only", value).apply() }

    /** FLAG_SECURE — 화면 캡처·최근 앱 미리보기 가리기 */
    var secureFlag: Boolean
        get() = sp.getBoolean("secure_flag", DEFAULT_SECURE_FLAG)
        set(value) { sp.edit().putBoolean("secure_flag", value).apply() }

    /** 안경 야간/클럽 저휘도 모드 */
    var nightMode: Boolean
        get() = sp.getBoolean("night_mode", DEFAULT_NIGHT_MODE)
        set(value) { sp.edit().putBoolean("night_mode", value).apply() }

    /** 세션 대화 기록 옵트인 — 켰을 때만 타임코드 기록을 쌓고 SRT/VTT/CSV 로 내보낸다 */
    var sessionLogOn: Boolean
        get() = sp.getBoolean("session_log_on", DEFAULT_SESSION_LOG_ON)
        set(value) { sp.edit().putBoolean("session_log_on", value).apply() }

    /** v1.2: 3초 자동 이어듣기 토글 */
    var autoContinue3s: Boolean
        get() = sp.getBoolean("auto_continue_3s", DEFAULT_AUTO_CONTINUE_3S)
        set(value) { sp.edit().putBoolean("auto_continue_3s", value).apply() }

    /** v1.2: 이어폰 전용 TTS */
    var earbudOnly: Boolean
        get() = sp.getBoolean("earbud_only", DEFAULT_EARBUD_ONLY)
        set(value) { sp.edit().putBoolean("earbud_only", value).apply() }

    // ── v1.4 설정 ──────────────────────────────────────────────────

    /** v1.4 #17: 준비 메모 — 사용자가 `저장`을 누른 경우에만 기기에 남는다 */
    var prepNote: String
        get() = sp.getString("prep_note", "") ?: ""
        set(value) { sp.edit().putString("prep_note", com.balni.translator.shared.engine.PrepNotes.normalize(value)).apply() }

    var prepNotePersist: Boolean
        get() = sp.getBoolean("prep_note_persist", false)
        set(value) { sp.edit().putBoolean("prep_note_persist", value).apply() }

    fun clearPrepNote() {
        sp.edit().remove("prep_note").putBoolean("prep_note_persist", false).apply()
    }

    /** v1.4 #18: 자동 언어 감지 모드 — 켜면 상대 발화의 감지 언어로 번역(수동 턴 유지) */
    var autoLangMode: Boolean
        get() = sp.getBoolean("auto_lang_mode", DEFAULT_AUTO_LANG_MODE)
        set(value) { sp.edit().putBoolean("auto_lang_mode", value).apply() }

    /** v1.4 #19: 듣기 범위 — `one`(앞사람 1:1) / `wide`(주변 전체) */
    var listeningRange: String
        get() = if (sp.getString("listening_range", DEFAULT_LISTEN_RANGE) == "wide") "wide" else "one"
        set(value) { sp.edit().putString("listening_range", if (value == "wide") "wide" else "one").apply() }

    /** v1.4 #21: 무음 자동 일시정지 — `off` / `1m` / `3m` */
    var idlePauseMode: String
        get() = com.balni.translator.shared.turn.IdlePausePolicy.normalize(sp.getString("idle_pause_mode", DEFAULT_IDLE_PAUSE))
        set(value) { sp.edit().putString("idle_pause_mode", com.balni.translator.shared.turn.IdlePausePolicy.normalize(value)).apply() }

    /** v1.4 #22: 배터리 절약 + 눈 피로 방지 모드 */
    var ecoMode: Boolean
        get() = sp.getBoolean("eco_mode", DEFAULT_ECO_MODE)
        set(value) { sp.edit().putBoolean("eco_mode", value).apply() }

    /** v1.4 #20: 통역 중 상대 안내 카드 */
    var partnerNoticeOn: Boolean
        get() = sp.getBoolean("partner_notice_on", DEFAULT_PARTNER_NOTICE_ON)
        set(value) { sp.edit().putBoolean("partner_notice_on", value).apply() }

    /** v1.4 #13: 발음 강약·억양 안내 표시 */
    var pronGuideOn: Boolean
        get() = sp.getBoolean("pron_guide_on", DEFAULT_PRON_GUIDE_ON)
        set(value) { sp.edit().putBoolean("pron_guide_on", value).apply() }

    /** v1.7.2: 응급 카드에서 고른 국가 코드(빈 값이면 언어 기본값) */
    var emergencyCountryCode: String
        get() = sp.getString("emergency_country", "") ?: ""
        set(value) { sp.edit().putString("emergency_country", value.trim().uppercase(java.util.Locale.ROOT).take(3)).apply() }

    /** v1.4 #5: 현지어 TTS 속도·목소리 */
    var ttsSpeed: String
        get() = com.balni.translator.shared.text.TtsVoice.normalizeSpeed(sp.getString("tts_speed", DEFAULT_TTS_SPEED))
        set(value) { sp.edit().putString("tts_speed", com.balni.translator.shared.text.TtsVoice.normalizeSpeed(value)).apply() }

    var ttsVoice: String
        get() = com.balni.translator.shared.text.TtsVoice.normalizeVoice(sp.getString("tts_voice", DEFAULT_TTS_VOICE))
        set(value) { sp.edit().putString("tts_voice", com.balni.translator.shared.text.TtsVoice.normalizeVoice(value)).apply() }

    /** v1.4 #14: 복구 문장 언어쌍별 로컬 캐시(민감 내용 없음) */
    var rescueCacheJson: String
        get() = sp.getString("rescue_cache_json", "") ?: ""
        set(value) { sp.edit().putString("rescue_cache_json", value).apply() }

    // ── v1.5 설정 ─────────────────────────────────────────────────

    /** v1.5-CALL-MODE-01: 전화 통역 모드 — 사용자가 직접 켠 세션만, 통화 끝나면 자동 OFF */
    var callTranslationMode: Boolean
        get() = sp.getBoolean("call_translation_mode", DEFAULT_CALL_TRANSLATION_MODE)
        set(value) { sp.edit().putBoolean("call_translation_mode", value).apply() }

    /** v1.5-DATA-SAVER-01: 데이터 절약 — 글자 우선 전송·25초→15초 상한·WAV 재전송 금지 */
    var dataSaverOn: Boolean
        get() = sp.getBoolean("data_saver_on", DEFAULT_DATA_SAVER)
        set(value) { sp.edit().putBoolean("data_saver_on", value).apply() }

    /** v1.5-HISTORY-ARCHIVE-01: 대화 기록함(날짜별 영구 보관) — 기본 OFF(옵트인) */
    var archiveOn: Boolean
        get() = sp.getBoolean("archive_on", DEFAULT_ARCHIVE_ON)
        set(value) { sp.edit().putBoolean("archive_on", value).apply() }

    var archiveRetentionDays: Int
        get() = com.balni.translator.shared.session.ConversationArchivePolicy.normalizeRetention(sp.getInt("archive_retention_days", DEFAULT_ARCHIVE_RETENTION_DAYS))
        set(value) { sp.edit().putInt("archive_retention_days", com.balni.translator.shared.session.ConversationArchivePolicy.normalizeRetention(value)).apply() }

    /** v1.5-EMERGENCY-CARD-01: 알레르기·복용약·보험 카드(로컬 전용) */
    var medicalCardJson: String
        get() = sp.getString("medical_card_json", "") ?: ""
        set(value) { sp.edit().putString("medical_card_json", value).apply() }

    /** v1.5-PROFILE-PACK-01: 연락처·주소·기관 프로필 팩(여러 개) */
    var profilePackJson: String
        get() = sp.getString("profile_pack_json", "[]") ?: "[]"
        set(value) { sp.edit().putString("profile_pack_json", value).apply() }

    var activeProfileId: String
        get() = sp.getString("active_profile_id", "") ?: ""
        set(value) { sp.edit().putString("active_profile_id", value).apply() }

    /** v1.5-OFFLINE-CARDS-01: 오프라인 필수 문장 팩 캐시(언어별) */
    var offlinePackCacheJson: String
        get() = sp.getString("offline_pack_cache_json", "") ?: ""
        set(value) { sp.edit().putString("offline_pack_cache_json", value).apply() }

    /** v1.5-BRIGHT-OUTDOOR-01: 야외·햇빛 프리셋(밝기 1.0 · 슬립 30초) */
    var outdoorMode: Boolean
        get() = sp.getBoolean("outdoor_mode", DEFAULT_OUTDOOR_MODE)
        set(value) { sp.edit().putBoolean("outdoor_mode", value).apply() }

    /** v1.8-GEMINI-LIVE-TRANSLATE-WS-01: Gemini Live 동시통역(WebSocket) ON/OFF 토글 — OFF 면 기존 방법 A 스트리밍 */
    var liveTranslateOn: Boolean
        get() = sp.getBoolean("live_translate_on", DEFAULT_LIVE_TRANSLATE_ON)
        set(value) { sp.edit().putBoolean("live_translate_on", value).apply() }

    /** v1.8: Live 연결이 무료 한도(429)·오류로 폴백된 뒤 이번 세션에서 다시 시도하지 않는다(세션 시작 때 초기화) */
    var liveRetryBlockedUntilMs: Long
        get() = sp.getLong("live_retry_blocked_until_ms", 0L)
        set(value) { sp.edit().putLong("live_retry_blocked_until_ms", value).apply() }

    // ── v1.8.6 설정 ──────────────────────────────────────────────
    /** v1.8.6 ①: 이중 Live 세션 프리웜(옵션, 기본 OFF) — ko·내 말 세션을 미리 둘 다 연결 */
    var dualLivePrewarmOn: Boolean
        get() = sp.getBoolean("dual_live_prewarm_on", com.balni.translator.shared.v186.LiveDualPrewarmPolicy.ENABLED_BY_DEFAULT)
        set(value) { sp.edit().putBoolean("dual_live_prewarm_on", value).apply() }

    /** v1.8.6 ③: 오디오 백로그 300ms(기본 ON) — 끄면 기존 600ms */
    var liveLowBacklogOn: Boolean
        get() = sp.getBoolean("live_low_backlog_on", true)
        set(value) { sp.edit().putBoolean("live_low_backlog_on", value).apply() }

    /** v1.8.6 ③ + v1.8.7: 50ms 초저지연 오디오 청크 — v1.8.7 부터 기본 ON(끄면 공식 100ms 로 복귀) */
    var liveFastChunk50On: Boolean
        get() = sp.getBoolean("live_fast_chunk_50_on", com.balni.translator.shared.v187.LiveFastChunkV187.DEFAULT_ON)
        set(value) { sp.edit().putBoolean("live_fast_chunk_50_on", value).apply() }

    /** v1.8.6 ⑤: 번역 음성 배속 — 1.0 / 1.15(기본 권장) / 1.25 / 1.35× */
    var liveSpeechRate: String
        get() = com.balni.translator.shared.v186.LiveSpeechRatePolicy.normalize(sp.getString("live_speech_rate", com.balni.translator.shared.v186.LiveSpeechRatePolicy.DEFAULT_RATE_KEY))
        set(value) { sp.edit().putString("live_speech_rate", com.balni.translator.shared.v186.LiveSpeechRatePolicy.normalize(value)).apply() }

    /** v1.8.6 ⑧: 내 말(me) 턴 번역 음성 출력 — mute(끄기·기본) / phone(폰 스피커만) / glasses(안경 스피커) */
    var mineTurnAudioMode: String
        get() = com.balni.translator.shared.v186.MineTurnAudioPolicy.normalize(sp.getString("mine_turn_audio_mode", com.balni.translator.shared.v186.MineTurnAudioPolicy.DEFAULT_MODE))
        set(value) { sp.edit().putString("mine_turn_audio_mode", com.balni.translator.shared.v186.MineTurnAudioPolicy.normalize(value)).apply() }

    /** v1.8.7 ④: 안경 녹색 사각형 원인 비교용 진단 모드 — off(기본) / info / bitmap / dense */
    var hudDiagMode: String
        get() = com.balni.translator.shared.v187.HudDiagV187.normalize(sp.getString("hud_diag_mode", com.balni.translator.shared.v187.HudDiagV187.DEFAULT_MODE))
        set(value) { sp.edit().putString("hud_diag_mode", com.balni.translator.shared.v187.HudDiagV187.normalize(value)).apply() }

    /** v1.8.6 ⑦: 재기동 시 직전 크래시 기록 안내를 이미 보여 준 건수 */
    var lastCrashNoticeCount: Int
        get() = sp.getInt("last_crash_notice_count", 0)
        set(value) { sp.edit().putInt("last_crash_notice_count", value).apply() }

    /** v1.5-QUIET-MODE-01: 조용한 곳 모드(원탭) — 켰을 때 이전 TTS/이어폰/eco 값을 보관한다 */
    var quietMode: Boolean
        get() = sp.getBoolean("quiet_mode", DEFAULT_QUIET_MODE)
        set(value) { sp.edit().putBoolean("quiet_mode", value).apply() }

    var quietPrevTtsOn: Boolean
        get() = sp.getBoolean("quiet_prev_tts_on", DEFAULT_TTS_ON)
        set(value) { sp.edit().putBoolean("quiet_prev_tts_on", value).apply() }

    var quietPrevEarbudOnly: Boolean
        get() = sp.getBoolean("quiet_prev_earbud_only", DEFAULT_EARBUD_ONLY)
        set(value) { sp.edit().putBoolean("quiet_prev_earbud_only", value).apply() }

    var quietPrevEcoOn: Boolean
        get() = sp.getBoolean("quiet_prev_eco_on", DEFAULT_ECO_MODE)
        set(value) { sp.edit().putBoolean("quiet_prev_eco_on", value).apply() }

    /**
     * v1.5-TRIP-WIPE-01: 여행 전 · 국경 통과 **일괄 비우기** — 기기에 남은 대화·메모·카드 저장값을 모두 지운다.
     * 설정(언어·모델·API 키)은 유지한다. 지운 항목 수를 돌려준다.
     */
    fun wipeAllForTrip(): Int {
        val keys = listOf(
            "last_original", "last_korean", "last_pron", "last_badge", "last_engine", "last_at", "last_direction",
            "session_json", "session_summary_json", "favorite_phrases_json", "rescue_cache_json",
            "prep_note", "prep_note_persist", "offline_pack_cache_json", "medical_card_json",
            "profile_pack_json", "active_profile_id"
        )
        val e = sp.edit()
        for (k in keys) e.remove(k)
        e.apply()
        return keys.size
    }

    /** v1.2: 마지막 번역 방향 — ML Kit ‘내 말’(발음 빈 값)도 재시작 복원 시 방향을 바로 안다 */
    var lastDirection: String
        get() = sp.getString("last_direction", "") ?: ""
        set(value) { sp.edit().putString("last_direction", value).apply() }

    // ── v1.3 자주 쓰는 문장 · 세션 요약 (로컬 저장) ─────────────────

    /** 자주 쓰는 문장(즐겨찾기) JSON 목록 — 최대 100건, 이 휴대폰에만 저장 */
    var favoritePhrasesJson: String
        get() = sp.getString("favorite_phrases_json", "") ?: ""
        set(value) { sp.edit().putString("favorite_phrases_json", value).apply() }

    /** 세션 대화 요약 JSON — 세션 기록 비우기 때 함께 지운다 */
    var sessionSummaryJson: String
        get() = sp.getString("session_summary_json", "") ?: ""
        set(value) { sp.edit().putString("session_summary_json", value).apply() }

    fun clearSessionSummary() {
        sp.edit().remove("session_summary_json").apply()
    }

    /** 최근 번역·세션 JSON 지우기(프라이버시 초기화) */
    fun clearRecentTranslations() {
        sp.edit()
            .remove("last_original")
            .remove("last_korean")
            .remove("last_pron")
            .remove("last_badge")
            .remove("last_engine")
            .remove("last_at")
            .remove("last_direction")
            .remove("session_json")
            .apply()
    }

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
        lastModel = GeminiModelPolicy.normalize(sp.getString("usage_model", DEFAULT_MODEL_ID)),
        monthKey = sp.getString("usage_month", "") ?: "",
        monthRequests = sp.getInt("usage_month_requests", 0),
        monthInputTokens = sp.getLong("usage_month_input_tokens", 0L),
        monthOutputTokens = sp.getLong("usage_month_output_tokens", 0L)
    )

    fun saveUsage(u: DailyUsage) {
        sp.edit()
            .putString("usage_day", u.dayKey)
            .putInt("usage_requests", u.requests)
            .putLong("usage_input_tokens", u.inputTokens)
            .putLong("usage_output_tokens", u.outputTokens)
            .putString("usage_model", u.lastModel)
            .putString("usage_month", u.monthKey)
            .putInt("usage_month_requests", u.monthRequests)
            .putLong("usage_month_input_tokens", u.monthInputTokens)
            .putLong("usage_month_output_tokens", u.monthOutputTokens)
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
