package com.balni.translator.shared.text

/**
 * v1.4 #5 — 현지어 TTS(상대에게 현지어로 들려주기) + 목소리·속도.
 *
 *  · 내 말 번역문(target_text)을 **대상 언어 TTS**로 읽어 상대에게 들려준다(기본: 켜짐 설정은 기존 `번역 읽어 주기`).
 *    상대 말(한국어 번역)은 지금처럼 한국어 TTS.
 *  · 속도: 0.75× / 1.0× / 1.25×. 목소리: 기본 / 여(높은 톤) / 남(낮은 톤) — 안드로이드 TTS 에는 성별 선택 API 가 없어 피치(pitch)로 근사한다(정직 고지).
 *  · 장치 TTS 가 그 로케일을 지원하지 않으면 한글 발음으로 폴백한다(0원 · Android TextToSpeech).
 */
object TtsVoice {

    const val SPEED_SLOW = "0.75"
    const val SPEED_NORMAL = "1.0"
    const val SPEED_FAST = "1.25"
    val SPEEDS = listOf(SPEED_SLOW, SPEED_NORMAL, SPEED_FAST)

    const val VOICE_DEFAULT = "default"
    const val VOICE_FEMALE = "female"
    const val VOICE_MALE = "male"
    val VOICES = listOf(VOICE_DEFAULT, VOICE_FEMALE, VOICE_MALE)

    fun normalizeSpeed(key: String?): String = if (key in SPEEDS) key!! else SPEED_NORMAL
    fun normalizeVoice(key: String?): String = if (key in VOICES) key!! else VOICE_DEFAULT

    fun speedRate(key: String?): Float = normalizeSpeed(key).toFloat()

    fun speedLabel(key: String?): String = normalizeSpeed(key) + "×"
    fun voiceLabel(key: String?): String = when (normalizeVoice(key)) {
        VOICE_FEMALE -> "여(높은 톤)"
        VOICE_MALE -> "남(낮은 톤)"
        else -> "기본"
    }

    /** 피치 — 여 1.12 / 남 0.86 / 기본 1.0 */
    fun pitch(key: String?): Float = when (normalizeVoice(key)) {
        VOICE_FEMALE -> 1.12f
        VOICE_MALE -> 0.86f
        else -> 1.0f
    }

    /** 대상 언어 → TTS 로케일 태그 (`en-US`, `ja-JP`, …) */
    fun localeTag(targetLang: String): String = when (targetLang.lowercase()) {
        "en" -> "en-US"
        "ja" -> "ja-JP"
        "zh" -> "zh-CN"
        "zh-tw" -> "zh-TW"
        "th" -> "th-TH"
        "vi" -> "vi-VN"
        "id" -> "id-ID"
        "fr" -> "fr-FR"
        "de" -> "de-DE"
        "es" -> "es-ES"
        "it" -> "it-IT"
        "pt" -> "pt-PT"
        "ru" -> "ru-RU"
        "hi" -> "hi-IN"
        else -> "en-US"
    }

    fun localeName(targetLang: String): String = when (targetLang.lowercase()) {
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
        else -> targetLang
    }

    /** 내 말일 때 TTS 로 읽을 문장 — 대상 언어 문장 우선(현지어 TTS), 없으면 한글 발음 */
    fun textForMine(targetText: String, pronunciationHangul: String): String =
        targetText.trim().ifBlank { pronunciationHangul.trim() }

    fun note(): String =
        "내 말 번역문은 상대가 듣도록 그 나라 언어 목소리로 읽습니다. 기기에 그 언어 목소리가 없으면 한글 발음으로 대신 읽습니다. " +
            "목소리(남/여)는 안드로이드 TTS 선택 기능이 없어 높낮기(피치)로 근사합니다."
}
