package com.balni.translator.shared.text

/**
 * 한글 발음 표기 정책 — "내가 읽을 외국어 한글 발음" 을 안경 30px 3줄(42자) 안에 안전하게 담는다.
 *
 * · Gemini 가 `pronunciation_hangul` 로 준 값을 다듬는다(따옴표·괄호 제거, 연속 공백 정리, 줄바꿈 → 공백).
 * · 비어 있으면 현지어 원문(target_text)을 그대로 보여 주는 폴백을 쓴다.
 * · 발음 길이로 '읽는 동안 마이크 잠금' 시간을 정한다 — 3~4초 범위([READ_LOCK_MIN_MS]..[READ_LOCK_MAX_MS]).
 * · 발음은 안경에서 **읽기용**이라 번역문(원문)과 분리해 표시한다.
 */
object HangulPronunciation {

    const val MAX_CHARS = 120
    const val READ_LOCK_MIN_MS = 3_000L
    const val READ_LOCK_MAX_MS = 4_000L

    private val HANGUL_SYLLABLE = Regex("[\\uAC00-\\uD7A3]")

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
        // 한글이 전혀 없는 라틴 문자만 있으면(모델이 발음을 안 준 것) 비움으로 본다
        if (s.isBlank()) return ""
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

    /** 읽는 동안 마이크를 잠글 시간(ms) — 3~4초 (글자 수에 비례) */
    fun readingLockMs(pron: String): Long {
        val n = charCount(pron)
        return (READ_LOCK_MIN_MS + (n - 10).coerceAtLeast(0) * 45L).coerceIn(READ_LOCK_MIN_MS, READ_LOCK_MAX_MS)
    }

    /** 상대 말 번역이 '긴급/금액/동의' 문장인지 — 24px 3줄 고정 카드 대상 */
    fun isUrgent(text: String): Boolean {
        val t = text.lowercase()
        val keywords = listOf(
            "help", "emergency", "hospital", "doctor", "police", "ambulance", "allergic", "allergy",
            "urgent", "danger", "lost", "passport", "pharmacy", "medicine",
            "도와", "응급", "병원", "의사", "경찰", "구급", "알레르기", "위급", "분실", "여권", "약국", "약을", "긴급"
        )
        return keywords.any { t.contains(it) } ||
            Regex("[₩$€£¥]\\s?\\d|\\d[\\d,]*\\s?(원|달러|엔|유로)").containsMatchIn(text)
    }
}
