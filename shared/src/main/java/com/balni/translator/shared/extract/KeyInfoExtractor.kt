package com.balni.translator.shared.extract

/**
 * 대화에서 **숫자 · 금액 · 시간 · 게이트** 만 뽑아 안경 하단 고정 스트립으로 만든다.
 *
 * 예: `"It's 65,000 won, boarding at Gate 12 at 2:30 PM"` → `"65,000원 · Gate 12 · 14:30"`
 *
 * · 정규식은 공백·기호 변형(₩65,000 / 65,000원 / $12.50 / 2:30 PM / 오후 2시 30분 / 게이트 12 / G12)을 받아 준다.
 * · 뽑은 값은 원문에 나온 순서대로 최대 4개, 전체 44자 안으로 줄인다(안경 하단 한 줄).
 * · 스트립은 **사용자가 확인(안경 1탭)할 때까지** 유지한다 — [KeyStripPolicy.retain].
 */
data class KeyStrip(val items: List<String> = emptyList()) {
    val isEmpty: Boolean get() = items.isEmpty()
    val text: String get() = items.joinToString(" · ")
}

object KeyStripPolicy {
    /**
     * 새 발화에서 뽑은 키가 있으면 그것으로 바꾸고, 없으면 이전 스트립을 유지한다.
     * 사용자가 확인(1탭)하면 비운다.
     */
    fun retain(previous: KeyStrip, extracted: KeyStrip, confirmed: Boolean = false): KeyStrip {
        if (confirmed) return KeyStrip()
        return if (!extracted.isEmpty) extracted else previous
    }
}

object KeyInfoExtractor {

    const val MAX_ITEMS = 4
    const val MAX_CHARS = 44

    private val AMOUNT_CUR = Regex("""[₩$€£¥]\s?\d[\d,]*(?:\.\d+)?""")
    private val AMOUNT_WORD = Regex("""\d[\d,]*(?:\.\d+)?\s?(?:원|달러|엔|유로|위안|바트|동|링깃|페소)""")
    private val AMOUNT_CODE = Regex("""(?i)\b(?:KRW|USD|JPY|CNY|EUR|THB)\s?\d[\d,]*(?:\.\d+)?""")
    private val GATE = Regex("""(?i)(?:boarding\s+gate|gate|게이트|탑승구)\s?([A-Za-z]?\s?\d{1,3})""")
    private val GATE_SHORT = Regex("""(?i)(?<![A-Za-z])G\s?(\d{1,3})(?!\d)""")
    private val TIME_AMPM = Regex("""(?i)(?<![\d:])(1[0-2]|0?[1-9])(?::([0-5]\d))?\s?(a\.?m\.?|p\.?m\.?)(?![A-Za-z])""")
    private val TIME_HM = Regex("""(?<![\d:])([01]?\d|2[0-3]):([0-5]\d)(?![\d:])""")
    private val TIME_KO = Regex("""(오전|오후)\s?(\d{1,2})시(?:\s?(\d{1,2})분|\s?반)?""")
    private val TIME_KO_PLAIN = Regex("""(\d{1,2})시(?:\s?(\d{1,2})분|\s?반)?""")
    private val NUMBER_UNIT = Regex("""(?<!\d)(\d{1,4})\s?(번|층|호)""")
    private val PLAIN_NUMBER = Regex("""(?<![\d,.:/\-])\d{2,}(?![\d,])""")

    private data class Hit(val start: Int, val end: Int, val value: String, val priority: Int)

    private data class Span(var start: Int, var end: Int)

    /** 원문·번역문에서 키 정보를 뽑아 스트립으로 */
    fun extract(vararg texts: String): KeyStrip {
        val hits = ArrayList<Hit>()
        for (text in texts) {
            if (text.isBlank()) continue
            val spans = ArrayList<Span>()
            fun occupied(a: Int, b: Int): Boolean = spans.any { a < it.end && b > it.start }
            fun accept(m: MatchResult, value: String, priority: Int) {
                if (occupied(m.range.first, m.range.last + 1)) return
                spans.add(Span(m.range.first, m.range.last + 1))
                hits.add(Hit(m.range.first, m.range.last + 1, value, priority))
            }

            // 1) 금액 (통화 기호 → 단위 → 코드)
            for (m in AMOUNT_CUR.findAll(text)) accept(m, m.value.replace(Regex("\\s+"), "").trimEnd(',', '.'), 1)
            for (m in AMOUNT_CODE.findAll(text)) accept(m, m.value.replace(Regex("\\s+"), " ").trim().trimEnd(','), 1)
            for (m in AMOUNT_WORD.findAll(text)) accept(m, m.value.replace(Regex("\\s+"), "").trimEnd(','), 1)

            // 2) 게이트
            for (m in GATE.findAll(text)) {
                val code = m.groupValues[1].replace(" ", "").uppercase()
                accept(m, "Gate $code", 2)
            }
            for (m in GATE_SHORT.findAll(text)) accept(m, "Gate ${m.groupValues[1]}", 2)

            // 3) 시간 (12시간 AM/PM → 24시간)
            for (m in TIME_KO.findAll(text)) {
                val h = to24(m.groupValues[1], m.groupValues[2].toInt())
                val min = when {
                    m.groupValues[3].isNotBlank() -> m.groupValues[3].toInt()
                    m.value.endsWith("반") -> 30
                    else -> 0
                }
                accept(m, "%02d:%02d".format(h, min), 3)
            }
            for (m in TIME_AMPM.findAll(text)) {
                val h = to24(if (m.groupValues[3].lowercase().startsWith("p")) "오후" else "오전", m.groupValues[1].toInt())
                val min = m.groupValues[2].ifBlank { "00" }.toInt()
                accept(m, "%02d:%02d".format(h, min), 3)
            }
            for (m in TIME_HM.findAll(text)) {
                if (m.value.startsWith("+")) continue
                accept(m, "%02d:%02d".format(m.groupValues[1].toInt(), m.groupValues[2].toInt()), 3)
            }
            for (m in TIME_KO_PLAIN.findAll(text)) {
                if (m.groupValues[2].isBlank() && !m.value.endsWith("반")) continue
                val min = if (m.groupValues[2].isNotBlank()) m.groupValues[2].toInt()
                else if (m.value.endsWith("반")) 30 else 0
                accept(m, "%d:%02d".format(m.groupValues[1].toInt(), min), 3)
            }

            // 4) 번지·층·호
            for (m in NUMBER_UNIT.findAll(text)) accept(m, "${m.groupValues[1]}${m.groupValues[2]}", 4)

            // 5) 그 밖의 숫자 (2자리 이상)
            for (m in PLAIN_NUMBER.findAll(text)) accept(m, m.value, 5)
        }

        // 원문 등장 순서대로 — 같은 값 중복 제거
        val ordered = hits.sortedWith(compareBy({ it.start }, { it.priority }))
        val values = ArrayList<String>()
        val seen = HashSet<String>()
        for (h in ordered) {
            val key = h.value.lowercase()
            if (seen.add(key) && values.size < MAX_ITEMS) values.add(h.value)
        }
        return limitWidth(values)
    }

    /** 스트립 전체가 44자를 넘으면 뒤쪽 항목부터 뺀다 */
    private fun limitWidth(values: List<String>): KeyStrip {
        val out = ArrayList<String>()
        var len = 0
        for (v in values) {
            val add = if (out.isEmpty()) v.length else v.length + 3
            if (len + add > MAX_CHARS && out.isNotEmpty()) break
            out.add(v)
            len += add
        }
        return KeyStrip(out)
    }

    private fun to24(ampm: String, hour12: Int): Int {
        val pm = ampm == "오후" || ampm.equals("pm", true) || ampm.equals("p.m.", true)
        val h = hour12.coerceIn(0, 12)
        return when {
            pm && h < 12 -> h + 12
            !pm && h == 12 -> 0
            else -> h
        }
    }
}
