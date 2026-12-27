package com.balni.translator.shared.text

/**
 * 한글 발음 표기 정책 — "내가 읽을 외국어 한글 발음" 을 안경 30px 3줄(42자) 안에 안전하게 담는다.
 *
 * · Gemini 가 `pronunciation_hangul` 로 준 값을 다듬는다(따옴표·괄호 제거, 연속 공백 정리, 줄바꿈 → 공백).
 * · **한글 음절 검증 가드**(v1.1) — 라틴 문자 전사(예: `"sawasdee krub"`)처럼 한글이 없는 값은 버리고 빈 값으로 본다.
 * · 비어 있으면 현지어 원문(target_text)을 그대로 보여 주는 폴백을 쓴다.
 * · 발음 길이로 '읽는 동안 마이크 잠금' 시간을 정한다 — 3~4초 범위([READ_LOCK_MIN_MS]..[READ_LOCK_MAX_MS]).
 * · 응급 키워드(v1.1 확장: 119·흉통·출산·양수·진통·경련·출혈·아기 발열 등)와 단순 금액을 분리한다([isEmergency] / [isPriceAmount]).
 */
object HangulPronunciation {

    const val MAX_CHARS = 120
    /** v1.2 P0-08: 글자 수 비례 2,500 + n×230ms, 상한 12,000ms (60대가 천천히 읽어도 족게) */
    const val READ_LOCK_MIN_MS = 2_500L
    const val READ_LOCK_MAX_MS = 12_000L

    private val HANGUL_SYLLABLE = Regex("[\\uAC00-\\uD7A3]")
    private val LATIN_LETTER = Regex("[A-Za-z]")

    /** 한글 음절이 들어 있어야 발음으로 인정 — 라틴 문자만 있는 값은 거부한다 */
    fun isValidPronunciation(text: String): Boolean {
        val hangul = HANGUL_SYLLABLE.findAll(text).count()
        if (hangul == 0) return false
        val latin = LATIN_LETTER.findAll(text).count()
        // 한글 음절이 라틴 글자 수의 절반 이상이어야 한다(예: "웨, 플리즈 (Yes, please)" 같은 전사+영문 혼합 거부)
        return latin == 0 || hangul * 2 >= latin
    }

    /** Gemini 응답의 발음 문자열을 표시용으로 다듬는다 — 비면 빈 문자열 */
    fun normalize(raw: String?): String {
        val joined = raw?.lineSequence()?.map { it.trim() }?.filter { it.isNotEmpty() }?.joinToString(" ").orEmpty()
        if (joined.isEmpty()) return ""
        var s = joined
        // 앞뒤 괄호/따옴표 제거 (여러 겹까지)
        while (s.length >= 2 && (
                (s.first() == '(' && s.last() == ')') ||
                    (s.first() == '[' && s.last() == ']') ||
                    (s.first() == '"' && s.last() == '"') ||
                    (s.first() == '\'' && s.last() == '\'') ||
                    (s.first() == '“' && s.last() == '”')
                )
        ) s = s.substring(1, s.length - 1).trim()
        s = s.replace(Regex("\\s+"), " ").trim()
        if (s.isBlank()) return ""
        // 한글 발음 가드 — 라틴 전사(예: "sawasdee krub")는 발음 칸에 넣지 않는다
        if (!isValidPronunciation(s)) return ""
        return if (s.length > MAX_CHARS) TextCut.safeTruncate(s, MAX_CHARS) else s
    }

    /** 한글 음절 수 — 읽는 시간 추정에 쓴다 */
    fun syllableCount(text: String): Int = HANGUL_SYLLABLE.findAll(text).count()

    /** 공백을 뺀 글자 수(가중치 없음) */
    fun charCount(text: String): Int = text.count { !it.isWhitespace() }

    /**
     * 발음이 없을 때의 HUD 본문 — 발음이 있으면 발음, 없으면 원문으로 대체한다.
     * 둘 다 비면 빈 문자열.
     */
    fun forHud(targetText: String, pronunciation: String?): String {
        val p = normalize(pronunciation)
        if (p.isNotBlank()) return p
        return targetText.trim()
    }

    /** 30px 3줄(42자) 안에 들어가는가 — 넘치면 24px 3줄(54자) 전환 판단에 쓴다 */
    fun fitsDefaultLines(pron: String, maxWidthPx: Float = 448f, sizePx: Float = 30f, maxLines: Int = 3): Boolean {
        val w = TextCut.wrap(pron, maxWidthPx, sizePx, maxLines)
        return !w.truncated
    }

    /** 읽는 동안 마이크를 잠글 시간(ms) — 2,500 + 글자수×230ms, 최대 12초 */
    fun readingLockMs(pron: String): Long {
        val n = charCount(pron)
        return (READ_LOCK_MIN_MS + n * 230L).coerceIn(READ_LOCK_MIN_MS, READ_LOCK_MAX_MS)
    }

    private val EMERGENCY_KEYWORDS = listOf(
        // English
        "help", "emergency", "hospital", "doctor", "police", "ambulance", "allergic", "allergy",
        "urgent", "danger", "lost", "passport", "pharmacy", "medicine", "stolen",
        "chest pain", "heart attack", "stroke", "seizure", "bleeding", "fainted", "unconscious",
        "can't breathe", "cannot breathe", "breathing", "labor", "water broke", "water breaking",
        "contractions", "giving birth", "pregnant", "baby fever", "high fever", "fire",
        // 한국어
        "도와", "응급", "병원", "의사", "경찰", "구급", "알레르기", "위급", "분실", "여권", "약국", "약을", "긴급",
        "쓰러", "흉통", "가슴 통증", "호흡곤란", "숨을 못", "출산", "양수", "진통", "경련", "출혈",
        "아기 열", "발열", "고열", "실신", "의식", "화재", "불이야", "조난", "도둑", "강도",
        // v1.5-EMERGENCY-CARD-01: 현지어 원문 응급 키워드 (번역 전 원문에서 바로 잡는다)
        // 일본어
        "病院", "助けて", "救急", "救急車", "警察", "薬局", "倒れ", "息ができない", "息苦しい", "出血",
        // 중국어(간체·번체)
        "医院", "醫院", "救命", "救护车", "救護車", "警察", "药店", "藥局", "昏倒", "呼吸困难", "呼吸困難", "流血", "急救",
        // 태국어
        "โรงพยาบาล", "ช่วยด้วย", "รถพยาบาล", "ตำรวจ", "ร้านขายยา", "หมดสติ", "หายใจไม่ออก", "เลือดออก",
        // 베트남어
        "bệnh viện", "cứu", "cấp cứu", "cảnh sát", "nhà thuốc", "ngất", "khó thở", "chảy máu",
        // 프랑스어
        "hôpital", "secours", "ambulance", "police", "urgences", "pharmacie", "évanoui", "respirer", "saignement",
        // 스페인어
        "hospital", "socorro", "ambulancia", "policía", "urgencias", "farmacia", "desmayo", "sangrado", "dolor",
        // 이탈리아어·포르투갈어
        "ospedale", "aiuto", "ambulanza", "pronto soccorso", "farmácia", "socorro", "sangue",
        // 독일어
        "krankenhaus", "notarzt", "polizei", "apotheke", "ohnmacht", "starke blutung",
        // 네덜란드어
        "ziekenhuis", "ambulance", "politie", "apotheek", "flauwgevallen", "bloedverlies",
        // 말레이어
        "kecemasan", "ambulans", "polisi", "farmasi", "pengsan", "sesak nafas", "pendarahan",
        // v1.7.2-MINOR-ID-EMERGENCY-TIME-01: 인도네시아어 응급 키워드
        "rumah sakit", "tolong", "apotek", "pingsan",
        // 아랍어
        "مستشفى", "ساعدني", "إسعاف", "شرطة", "صيدلية", "أغمي", "أتنفس", "ألم شديد",
        // 러시아어·힌디어
        "больница", "скорая", "помогите", "аптека", "кровь", "अस्पताल", "मदद", "खून", "दवा"
    )

    private val PRICE_PATTERN = Regex(
        "(?i)[₩$€£¥₹฿]\\s?\\d|\\d[\\d,.]*\\s?(?:만|억|천|백|십)?\\s?(?:원|달러|엔|유로|바트|동|위안|엔화|baht|won|dollar|yen|euro|dong|yuan)|Rp\\s?\\d|\\d[\\d.]*₫"
    )

    /** v1.7.2-EMERGENCY-NUM-FALSEPOS-01: 응급번호는 독립 토큰일 때만 — `Room 112`·`버스 119번`·`010-9112-3456` 오탐 제거 */
    private val EMERGENCY_NUMBER = Regex("(?<![\\p{L}\\p{N}])(112|119|911)(?![\\p{L}\\p{N}])")
    private val NUMBER_CONTEXT_BEFORE = Regex("(?i)(room|flight|bus|gate|seat|platform|버스|호|번|층|객실|탑승구|게이트)\\s*$")

    /** 응급 키워드가 있는가 — 단순 금액은 여기 포함하지 않는다(v1.1 분리) */
    fun isEmergency(text: String): Boolean {
        val t = text.lowercase(java.util.Locale.ROOT)
        if (EMERGENCY_KEYWORDS.any { t.contains(it) }) return true
        for (m in EMERGENCY_NUMBER.findAll(text)) {
            val before = text.substring(0, m.range.first).takeLast(14)
            if (!NUMBER_CONTEXT_BEFORE.containsMatchIn(before)) return true
        }
        return false
    }

    /** 금액·가격 표현이 있는가 — 응급과 별개로 24px 전환에만 쓴다 */
    fun isPriceAmount(text: String): Boolean = PRICE_PATTERN.containsMatchIn(text)

    /** 24px 3줄 고정 카드 대상 — 응급 또는 금액 포함 (응급 여부는 [isEmergency] 로 따로 판별) */
    fun isUrgent(text: String): Boolean = isEmergency(text) || isPriceAmount(text)
}
