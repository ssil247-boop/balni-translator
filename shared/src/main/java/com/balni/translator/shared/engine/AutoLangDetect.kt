package com.balni.translator.shared.engine

/**
 * v1.4 #18 — 자동 언어 감지 모드(선택 · 기본 OFF).
 *
 *  · 언어 선택 그리드의 `🌐 자동 감지` 칩 1개로 켠다. 기존 14개 언어는 수동 그대로.
 *  · 상대 턴 발화에서 Gemini 가 준 `detected_lang` 을 신뢰도와 함께 본다.
 *     - 지원 14개 언어면 그 언어로 번역하고 뱃지·답장 제안을 그 언어로 맞춘다.
 *     - 지원 밖이면 "감지한 언어(OO)는 지원 밖" 안내 + 원문만 표시.
 *     - 0.5초 미만 짧은 발화·저신뢰도(0.6 미만)·한국어로 감지되면 직전 언어 유지.
 *  · **자동 턴 전환은 하지 않는다** — 방향은 계속 턴(나/상대)으로만 정한다(수동 1탭 유지).
 *  · 추가 API 호출 0회 — 기존 Gemini 응답의 `detected_lang`·`confidence` 를 쓴다.
 */
object AutoLangDetect {

    const val MIN_CONFIDENCE = 0.6
    const val MIN_UTTERANCE_MS = 500L

    val SUPPORTED = listOf("en", "ja", "zh", "zh-tw", "th", "vi", "id", "fr", "de", "es", "it", "pt", "ru", "hi")

    sealed class Decision {
        /** 지원 언어로 감지 — 그 언어로 번역 */
        data class Switch(val targetLang: String, val display: String) : Decision()
        /** 지원 밖 언어 — 원문만 표시 + 안내 */
        data class Unsupported(val detected: String, val notice: String) : Decision()
        /** 짧은 발화·저신뢰도·한국어·미감지 — 직전 언어 유지 */
        data class Keep(val reason: String) : Decision()
    }

    /** `detected_lang` 문자열 정규화 — 지원 14개 코드 또는 "ko"/원문 대문자 */
    fun normalizeDetected(raw: String?): String {
        val t = raw?.trim()?.uppercase()?.replace('_', '-').orEmpty()
        if (t.isEmpty()) return ""
        return when {
            t == "KO" || t == "KOREAN" || t == "KO-KR" -> "ko"
            t == "EN" || t.startsWith("EN-") || t == "ENGLISH" -> "en"
            t == "JA" || t == "JP" || t.startsWith("JA-") || t == "JAPANESE" -> "ja"
            t == "ZH-TW" || t == "ZH-HANT" || t == "ZH-HK" || t == "ZH-MO" -> "zh-tw"
            t == "ZH" || t == "ZH-CN" || t == "ZH-HANS" || t.startsWith("ZH-") || t == "CHINESE" || t == "CMN" -> "zh"
            t == "TH" || t.startsWith("TH-") || t == "THAI" -> "th"
            t == "VI" || t.startsWith("VI-") || t == "VIETNAMESE" -> "vi"
            t == "ID" || t.startsWith("ID-") || t == "INDONESIAN" -> "id"
            t == "FR" || t.startsWith("FR-") || t == "FRENCH" -> "fr"
            t == "DE" || t.startsWith("DE-") || t == "GERMAN" -> "de"
            t == "ES" || t.startsWith("ES-") || t == "SPANISH" -> "es"
            t == "IT" || t.startsWith("IT-") || t == "ITALIAN" -> "it"
            t == "PT" || t.startsWith("PT-") || t == "PORTUGUESE" -> "pt"
            t == "RU" || t.startsWith("RU-") || t == "RUSSIAN" -> "ru"
            t == "HI" || t.startsWith("HI-") || t == "HINDI" -> "hi"
            else -> t
        }
    }

    fun displayName(code: String): String = when (code.lowercase()) {
        "en" -> "영어"
        "ja" -> "일본어"
        "zh" -> "중국어(간체)"
        "zh-tw" -> "중국어(번체·대만)"
        "th" -> "태국어"
        "vi" -> "베트남어"
        "id" -> "인도네시아어"
        "fr" -> "프랑스어"
        "de" -> "독일어"
        "es" -> "스페인어"
        "it" -> "이탈리아어"
        "pt" -> "포르투갈어"
        "ru" -> "러시아어"
        "hi" -> "힌디어"
        else -> code
    }

    fun unsupportedNotice(detected: String): String =
        "감지한 언어(${if (detected.isBlank()) "알 수 없음" else detected})는 지원 밖 — 원문만 보여 드려요"

    /**
     * @param detectedLang Gemini 응답의 detected_lang
     * @param confidence Gemini 응답 confidence (0..1)
     * @param utteranceMs 발화 길이(ms) — 모르면 0 (텍스트 입력은 제한 없음)
     */
    fun decide(detectedLang: String?, confidence: Double, utteranceMs: Long, fromText: Boolean = false): Decision {
        val code = normalizeDetected(detectedLang)
        if (code.isEmpty()) return Decision.Keep("no_detected_lang")
        if (code == "ko") return Decision.Keep("korean")
        if (!fromText && utteranceMs in 1 until MIN_UTTERANCE_MS) return Decision.Keep("too_short")
        if (confidence > 0.0 && confidence < MIN_CONFIDENCE) return Decision.Keep("low_confidence")
        if (code in SUPPORTED) return Decision.Switch(code, displayName(code))
        return Decision.Unsupported(detectedLang?.trim().orEmpty().ifBlank { code }, unsupportedNotice(detectedLang?.trim().orEmpty().ifBlank { code }))
    }
}
