package com.balni.translator.shared.lang

import java.util.Locale

/**
 * v1.5-LANG-REGISTRY-01 — **언어 메타데이터 단일 레지스트리**(single source of truth).
 *
 *  기존 8곳에 흩어져 있던 목록(Prefs.SUPPORTED_TARGET_LANGS · AutoLangDetect.SUPPORTED · TtsVoice.localeTag/Name ·
 *  UiPolicy.langLabel/ChipCodeUpper · PartnerNotice · RescuePhrases · GeminiProtocol.targetLanguageName ·
 *  FallbackPolicy.MLKIT_LANGS)이 모두 이 표에서 파생된다. 새 언어를 추가할 때 한 곳만 고치면 된다.
 *
 *  v1.5 추가 언어: 네덜란드어(`nl`) · 말레이어(`ms`) · 광둥어(`yue`) · 아랍어(`ar`, RTL).
 *  지역 변이(선택): 영국 영어(`en-GB`) · 중남미 스페인어(`es-419`) · 브라질 포르투갈어(`pt-BR`) — TTS 로케일·프롬프트 이름만 달라진다.
 */
data class LangInfo(
    val code: String,
    val labelKo: String,
    val chip: String,
    val ttsLocale: String,
    val ttsName: String,
    val promptName: String,
    val iso: String,
    val base: String = code,
    val rtl: Boolean = false,
    val mlkit: Boolean = false,
    val spaceless: Boolean = false
)

object LangRegistry {

    const val DEFAULT_CODE = "en"

    /** 선택 그리드에 보이는 기본 18개 언어 */
    val SUPPORTED: List<LangInfo> = listOf(
        LangInfo("en", "영어", "한↔영", "en-US", "영어", "English", "EN", mlkit = true),
        LangInfo("ja", "일본어", "한↔일", "ja-JP", "일본어", "Japanese", "JA", mlkit = true),
        LangInfo("zh", "중국어(간체)", "한↔중", "zh-CN", "중국어(간체)", "Simplified Chinese", "ZH", mlkit = true),
        LangInfo("zh-tw", "중국어(번체·대만)", "한↔번체", "zh-TW", "중국어(번체·대만)", "Traditional Chinese (Taiwan)", "ZH-TW"),
        LangInfo("th", "태국어", "한↔태", "th-TH", "태국어", "Thai", "TH", spaceless = true),
        LangInfo("vi", "베트남어", "한↔베", "vi-VN", "베트남어", "Vietnamese", "VI"),
        LangInfo("id", "인도네시아어", "한↔인", "id-ID", "인도네시아어", "Indonesian", "ID"),
        LangInfo("fr", "프랑스어", "한↔프", "fr-FR", "프랑스어", "French", "FR"),
        LangInfo("de", "독일어", "한↔독", "de-DE", "독일어", "German", "DE"),
        LangInfo("es", "스페인어", "한↔스", "es-ES", "스페인어", "Spanish", "ES"),
        LangInfo("it", "이탈리아어", "한↔이", "it-IT", "이탈리아어", "Italian", "IT"),
        LangInfo("pt", "포르투갈어", "한↔포", "pt-PT", "포르투갈어", "Portuguese", "PT"),
        LangInfo("ru", "러시아어", "한↔러", "ru-RU", "러시아어", "Russian", "RU"),
        LangInfo("hi", "힌디어", "한↔힌", "hi-IN", "힌디어", "Hindi", "HI"),
        LangInfo("nl", "네덜란드어", "한↔네", "nl-NL", "네덜란드어", "Dutch", "NL"),
        LangInfo("ms", "말레이어", "한↔말", "ms-MY", "말레이어", "Malay", "MS"),
        LangInfo("yue", "광둥어", "한↔광둥", "yue-HK", "광둥어(홍콩)", "Cantonese", "YUE"),
        LangInfo("ar", "아랍어", "한↔아", "ar-SA", "아랍어", "Arabic", "AR", rtl = true)
    )

    /** 지역 변이 — TTS 로케일·프롬프트 이름이 달라지는 선택 코드(기본 언어는 그대로) */
    val VARIANTS: List<LangInfo> = listOf(
        LangInfo("en-GB", "영어(영국)", "한↔영UK", "en-GB", "영어(영국)", "English (UK)", "EN-GB", base = "en"),
        LangInfo("en-AU", "영어(호주)", "한↔영AU", "en-AU", "영어(호주)", "English (Australia)", "EN-AU", base = "en"),
        LangInfo("es-419", "스페인어(중남미)", "한↔스419", "es-419", "스페인어(중남미)", "Latin American Spanish", "ES-419", base = "es"),
        LangInfo("pt-BR", "포르투갈어(브라질)", "한↔포BR", "pt-BR", "포르투갈어(브라질)", "Brazilian Portuguese", "PT-BR", base = "pt")
    )

    val ALL: List<LangInfo> = SUPPORTED + VARIANTS
    val SUPPORTED_CODES: List<String> = SUPPORTED.map { it.code }
    val VARIANT_CODES: List<String> = VARIANTS.map { it.code }
    val ALL_CODES: List<String> = ALL.map { it.code }

    /** 자동 감지가 받아들이는 지원 언어 코드(기본 18개) */
    val AUTO_DETECT_CODES: List<String> = SUPPORTED_CODES

    /** 프롬프트 ISO 예시 — NL·MS·YUE·AR 포함 */
    const val ISO_EXAMPLES = "EN, JA, ZH, ZH-TW, TH, VI, ID, FR, DE, ES, IT, PT, RU, HI, NL, MS, YUE, AR"

    /** ML Kit(온디바이스) 지원 언어 — ko ↔ en/ja/zh(간체)만 */
    val MLKIT_CODES: Set<String> = SUPPORTED.filter { it.mlkit }.map { it.code }.toSet() + "ko"

    /** 공백 없이 쓰는 문자(태국·라오·크메르·버마) — 단어 경계 줄바꿈 대상 */
    val SPACELESS_CODES: Set<String> = setOf("th", "lo", "km", "my")

    /** RTL 문자 언어(아랍·히브리·페르시아) — 지원은 ar, 메타데이터는 he/fa 도 포함 */
    val RTL_CODES: Set<String> = setOf("ar", "he", "fa", "ur", "iw")

    private val byCode: Map<String, LangInfo> = ALL.associateBy { it.code.lowercase(Locale.ROOT) }

    private val DETECT_ALIASES: Map<String, String> = mapOf(
        "ko" to "ko", "korean" to "ko", "ko-kr" to "ko",
        "en" to "en", "english" to "en",
        "ja" to "ja", "jp" to "ja", "japanese" to "ja",
        "zh" to "zh", "zh-cn" to "zh", "zh-hans" to "zh", "chinese" to "zh", "cmn" to "zh", "mandarin" to "zh",
        "zh-tw" to "zh-tw", "zh-hant" to "zh-tw", "taiwanese" to "zh-tw",
        "yue" to "yue", "zh-hk" to "yue", "zh-mo" to "yue", "cantonese" to "yue", "yue-hk" to "yue", "yue-hant" to "yue",
        "th" to "th", "thai" to "th",
        "vi" to "vi", "vietnamese" to "vi",
        "id" to "id", "indonesian" to "id", "bahasa" to "id",
        "fr" to "fr", "french" to "fr",
        "de" to "de", "german" to "de",
        "es" to "es", "spanish" to "es", "es-419" to "es", "es-mx" to "es",
        "it" to "it", "italian" to "it",
        "pt" to "pt", "portuguese" to "pt", "pt-br" to "pt",
        "ru" to "ru", "russian" to "ru",
        "hi" to "hi", "hindi" to "hi",
        "nl" to "nl", "dutch" to "nl", "flemish" to "nl", "nl-nl" to "nl",
        "ms" to "ms", "malay" to "ms", "bahasa melayu" to "ms", "ms-my" to "ms", "melayu" to "ms",
        "ar" to "ar", "arabic" to "ar", "ar-sa" to "ar"
    )

    /** 저장·선택 코드 정규화 — 지원 밖이면 기본값(`en`)으로 조용히 바꾼다([normalizeStrict] 로 먼저 거른다) */
    fun normalize(code: String?): String {
        val strict = normalizeStrict(code)
        if (strict != null) return strict
        // 언어 이름 표기(cantonese·mandarin·bahasa …)도 받아 준다
        val lower = code?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-').orEmpty()
        DETECT_ALIASES[lower]?.let { alias -> if (alias != "ko") normalizeStrict(alias)?.let { return it } }
        return DEFAULT_CODE
    }

    fun isSupported(code: String?): Boolean = normalizeStrict(code) != null

    /** 지원(18개 기본 + 변이) 코드면 정규화 코드, 아니면 null */
    fun normalizeStrict(code: String?): String? {
        val raw = code?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-').orEmpty()
        if (raw.isEmpty()) return null
        return when {
            raw == "en-gb" || raw == "en-uk" || raw.startsWith("en-gb-") || raw.startsWith("en-uk-") -> "en-GB"
            // v1.7.2-LOCALE-NORM-LATAM-AU-YUE-01: 중남미 스페인어·호주 영어·광둥어 정규화 보강
            raw == "en-au" || raw.startsWith("en-au-") -> "en-AU"
            raw == "es-419" || raw == "es-mx" || raw.startsWith("es-419-") ||
                raw.substringBefore('-') == "es" && raw.substringAfter('-', "") in LATAM_ES_REGIONS -> "es-419"
            raw == "pt-br" || raw.startsWith("pt-br-") -> "pt-BR"
            raw == "zh-tw" || raw == "zh-hant" || raw.startsWith("zh-tw-") || raw.startsWith("zh-hant") -> "zh-tw"
            raw == "zh-hk" || raw == "zh-mo" || raw == "yue" || raw.startsWith("yue-") || raw == "zh-yue" || raw.startsWith("zh-yue-") -> "yue"
            raw == "zh" || raw == "zh-cn" || raw == "zh-hans" || raw.startsWith("zh-cn") -> "zh"
            raw.substringBefore('-') in SUPPORTED_CODES -> raw.substringBefore('-')
            else -> null
        }
    }

    /** v1.7.2: 중남미 국가별 스페인어 → es-419 */
    private val LATAM_ES_REGIONS = setOf("ar", "co", "cl", "pe", "ve", "uy", "py", "ec", "bo", "cr", "pa", "gt", "do", "pr", "ni", "hn", "sv")

    fun info(code: String?): LangInfo? {
        val strict = normalizeStrict(code) ?: return null
        return byCode[strict.lowercase(Locale.ROOT)]
    }

    fun baseCode(code: String?): String {
        val strict = normalizeStrict(code) ?: return code?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-').orEmpty()
        return byCode[strict.lowercase(Locale.ROOT)]?.base ?: strict
    }

    fun label(code: String?): String = info(code)?.labelKo ?: code.orEmpty()

    fun chip(code: String?): String = info(code)?.chip ?: "한↔영"

    fun iso(code: String?): String = info(code)?.iso ?: code.orEmpty().uppercase(Locale.ROOT)

    fun ttsLocale(code: String?): String {
        val raw = code?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-').orEmpty()
        if (raw.isEmpty() || raw == "auto") return "en-US"
        info(raw)?.let { return it.ttsLocale }
        // v1.5-TTS-LOCALE-02: 모르는 코드는 en-US 로 몰래 바꾸지 않고 Locale.forLanguageTag 로 만든다
        val tag = try { Locale.forLanguageTag(raw).toLanguageTag() } catch (_: Exception) { "" }
        return tag.ifBlank { raw }
    }

    fun ttsName(code: String?): String = info(code)?.ttsName ?: code.orEmpty()

    /** Gemini 프롬프트용 언어 이름 */
    fun promptName(code: String?): String {
        val raw = code?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-').orEmpty()
        if (raw == "auto") return "Auto-detect (unknown language)"
        if (raw == "ko") return "Korean"
        info(raw)?.let { return it.promptName }
        return when (raw) {
            "sv" -> "Swedish"
            "pl" -> "Polish"
            "tr" -> "Turkish"
            "uk" -> "Ukrainian"
            "tl", "fil" -> "Filipino"
            "he", "iw" -> "Hebrew"
            "fa" -> "Persian"
            "lo" -> "Lao"
            "km" -> "Khmer"
            "my" -> "Burmese"
            else -> code.orEmpty()
        }
    }

    fun isRtl(code: String?): Boolean {
        val base = baseCode(code).lowercase(Locale.ROOT)
        return base in RTL_CODES
    }

    fun isSpaceless(code: String?): Boolean = baseCode(code).lowercase(Locale.ROOT) in SPACELESS_CODES

    fun supportsMlKit(code: String?): Boolean {
        val raw = code?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-').orEmpty()
        if (raw == "zh-tw" || raw == "zh-hant" || raw == "zh-hk" || raw == "zh-mo" || raw.startsWith("zh-tw-") || raw.startsWith("zh-hant")) return false
        val base = baseCode(raw).lowercase(Locale.ROOT)
        return base in MLKIT_CODES
    }

    /** 자동 감지 `detected_lang` 문자열 정규화 — 지원 코드(변이 포함) 또는 "ko"/원문 대문자 */
    fun normalizeDetected(raw: String?): String {
        val t = raw?.trim()?.uppercase(Locale.ROOT)?.replace('_', '-')?.replace(" ", " ").orEmpty()
        if (t.isEmpty()) return ""
        val lower = t.lowercase(Locale.ROOT)
        // v1.7.2-DETECTED-LOCALE-KEEP-01: en-GB·zh-Hant-TW 같은 변이 감지어를 보존한다
        if (lower == "en-gb" || lower == "en-uk" || lower.startsWith("en-gb-") || lower.startsWith("en-uk-")) return "en-GB"
        if (lower == "en-au" || lower.startsWith("en-au-")) return "en-AU"
        if (lower == "zh-tw" || lower.startsWith("zh-hant-tw") || lower.startsWith("zh-tw-") || lower == "zh-hant") return "zh-tw"
        if (lower == "zh-hk" || lower == "zh-mo" || lower.startsWith("zh-hk-") || lower.startsWith("zh-mo-") || lower == "yue" || lower.startsWith("yue-") || lower == "zh-yue") return "yue"
        if (lower == "es-419" || lower.startsWith("es-419-")) return "es-419"
        if (lower.substringBefore('-') == "es" && lower.substringAfter('-', "") in LATAM_ES_REGIONS) return "es-419"
        if (lower == "pt-br" || lower.startsWith("pt-br-")) return "pt-BR"
        DETECT_ALIASES[lower]?.let { return it }
        if (lower.startsWith("en-")) return "en"
        if (lower.startsWith("ja-")) return "ja"
        if (lower.startsWith("zh-")) return "zh"
        if (lower.startsWith("th-")) return "th"
        if (lower.startsWith("vi-")) return "vi"
        if (lower.startsWith("id-")) return "id"
        if (lower.startsWith("fr-")) return "fr"
        if (lower.startsWith("de-")) return "de"
        if (lower.startsWith("es-")) return "es"
        if (lower.startsWith("it-")) return "it"
        if (lower.startsWith("pt-")) return "pt"
        if (lower.startsWith("ru-")) return "ru"
        if (lower.startsWith("hi-")) return "hi"
        if (lower.startsWith("nl-")) return "nl"
        if (lower.startsWith("ms-")) return "ms"
        if (lower.startsWith("ar-")) return "ar"
        return t
    }
}
