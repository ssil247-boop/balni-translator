package com.balni.translator.shared.text

/**
 * 안경 HUD 글자 폭 계산·줄바꿈·코드포인트/이모지 안전 절단 — 순수 Kotlin/JVM.
 *
 * · 안경 480×640, 가용 폭 448px 기준으로 한글 1.0em · 라틴 0.58em · 숫자 0.62em · 공백 0.40em 으로 폭을 어림한다.
 * · `String.substring` 로 자르면 서로게이트 쌍(이모지 등)이 반으로 잘려 깨진 글자가 생기므로,
 *   **그래핌 클러스터(결합 문자·ZWJ·피부색·지역 표시기 포함)** 단위로 자른다.
 * · 숫자·금액(`65,000`, `14:30`, `Gate 12`)은 되도록 한 줄에 붙여 둔다(줄바꿈 금지 토큰).
 */
object TextMetrics {

    fun charWeight(c: Char): Float = when {
        c.isWhitespace() -> 0.40f
        c.code in 0xAC00..0xD7A3 -> 1.0f      // 한글 음절
        c.code in 0x2E80..0x9FFF -> 1.0f      // 한자·일본어 가나·중국어
        c.code in 0x3000..0x303F -> 1.0f      // CJK 문장부호
        c.code in 0xFF00..0xFFEF -> 1.0f      // 전각
        c in '0'..'9' -> 0.62f
        c.isUpperCase() -> 0.68f
        c in "ilj|!'.,:;·()[]…-/" -> 0.40f
        else -> 0.58f
    }

    /** 화면 픽셀 기준 어림 폭(px) */
    fun widthPx(text: String, sizePx: Float): Float {
        var w = 0f
        for (c in text) w += charWeight(c)
        return w * sizePx
    }

    /** 30px·24px 기준 한 줄에 안전하게 들어가는 최대 글자 수(한글 기준) */
    fun safeCharsPerLine(sizePx: Float, maxWidthPx: Float = 448f): Int =
        (maxWidthPx / sizePx / 1.02f).toInt().coerceAtLeast(1)

    /**
     * 문자열을 그래핌 클러스터 목록으로 나눈다.
     * ZWJ(`\u200D`)로 이어진 이모지, 결합 문자(변형 선택자·피부색·악센트), 지역 표시기 쌍을 한 덩어리로 묶는다.
     */
    fun graphemes(text: String): List<String> {
        val out = ArrayList<String>(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val sb = StringBuilder()
            sb.appendCodePoint(cp)
            var next = i + Character.charCount(cp)
            var prevWasRi = isRegionalIndicator(cp)
            while (next < text.length) {
                val n = text.codePointAt(next)
                val nLen = Character.charCount(n)
                when {
                    isCombining(n) || isVariationSelector(n) || isSkinTone(n) -> {
                        sb.appendCodePoint(n); next += nLen
                    }
                    n == 0x200D -> { // ZWJ — 다음 코드포인트를 붙인다
                        sb.appendCodePoint(n); next += nLen
                        if (next < text.length) {
                            val after = text.codePointAt(next)
                            sb.appendCodePoint(after); next += Character.charCount(after)
                        }
                    }
                    isRegionalIndicator(n) && prevWasRi -> {
                        sb.appendCodePoint(n); next += nLen; prevWasRi = false
                    }
                    else -> break
                }
            }
            out.add(sb.toString())
            i = next
        }
        return out
    }

    private fun isRegionalIndicator(cp: Int) = cp in 0x1F1E6..0x1F1FF
    private fun isSkinTone(cp: Int) = cp in 0x1F3FB..0x1F3FF
    private fun isVariationSelector(cp: Int) = cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF
    private fun isCombining(cp: Int): Boolean {
        val type = Character.getType(cp)
        return type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt()
    }
}

data class WrapResult(
    val lines: List<String>,
    val truncated: Boolean,
    val remainder: String,
    /** 줄바꿈 금지 토큰(금액·시간·게이트)이 두 줄로 쪼개졌다면 true — 테스트에서 0건이어야 한다 */
    val splitTokens: List<String> = emptyList()
)

object TextCut {

    private val KEEP_TOGETHER = Regex("""(?:[₩$€£¥]?\s?\d[\d,]*(?:\.\d+)?\s?(?:원|달러|엔|유로|위안)?|\d{1,2}:\d{2}|(?i)gate\s?[A-Z]?\d{1,3}|[A-Z]\d{1,3}|[A-Za-z]{2,})""")

    /** 코드포인트(그래핌) 안전 절단 — `maxGraphemes` 를 넘으면 잘라내고 끝에 `…` 를 붙인다. */
    fun safeTruncate(text: String, maxGraphemes: Int, ellipsis: String = "…"): String {
        if (maxGraphemes <= 0) return ""
        val g = TextMetrics.graphemes(text)
        if (g.size <= maxGraphemes) return text
        val keep = (maxGraphemes - ellipsis.length).coerceAtLeast(1)
        return g.subList(0, keep).joinToString("") + ellipsis
    }

    /** 줄바꿈 금지 토큰으로 나눈 조각들 — 공백은 조각에 포함된다 */
    private fun tokenize(text: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            val m = KEEP_TOGETHER.find(text, i)
            if (m == null) {
                out.add(text.substring(i))
                break
            }
            if (m.range.first > i) out.add(text.substring(i, m.range.first))
            out.add(m.value)
            i = m.range.last + 1
        }
        return out.filter { it.isNotEmpty() }
    }

    /**
     * [maxWidthPx] 안에 들어가도록 줄을 나눈다. [maxLines] 를 넘으면 `truncated=true` 와 남은 글자를 돌려준다.
     * 공백 단위로 끊고, 한 토큰이 한 줄보다 길면 그래핌 단위로 끊는다.
     */
    fun wrap(text: String, maxWidthPx: Float, sizePx: Float, maxLines: Int): WrapResult {
        val clean = text.replace("\r", "").replace("\n", " ").trim()
        if (clean.isEmpty() || maxLines <= 0) return WrapResult(emptyList(), false, clean)
        val lines = ArrayList<String>(maxLines)
        var current = StringBuilder()
        val splitTokens = ArrayList<String>()

        fun flushLine() {
            val s = current.toString().trimEnd()
            lines.add(s)
            current = StringBuilder()
        }

        fun appendPiece(piece: String) {
            // 공백으로 시작하는 토큰은 줄 첫머리에서 떼어 낸다
            val trimmed = if (current.isEmpty()) piece.trimStart() else piece
            if (trimmed.isEmpty()) return
            if (TextMetrics.widthPx(current.toString() + trimmed, sizePx) <= maxWidthPx) {
                current.append(trimmed)
                return
            }
            // 현재 줄이 비어 있지 않으면 줄바꿈 후 다시 시도
            if (current.isNotEmpty()) flushLine()
            val t2 = trimmed.trimStart()
            if (TextMetrics.widthPx(t2, sizePx) <= maxWidthPx) {
                current.append(t2)
                return
            }
            // 토큰이 한 줄보다 길다 — 그래핌 단위로 자른다
            for (g in TextMetrics.graphemes(t2)) {
                if (current.isNotEmpty() && TextMetrics.widthPx(current.toString() + g, sizePx) > maxWidthPx) flushLine()
                current.append(g)
            }
            if (t2.length > 1) splitTokens.add(t2)
        }

        for (token in tokenize(clean)) appendPiece(token)
        if (current.isNotEmpty()) flushLine()

        if (lines.size <= maxLines) return WrapResult(lines, false, "", splitTokens)

        // 넘친 줄을 이어 붙여 remainder 로 돌려준다(페이지 2 로 이어 표시)
        val shown = lines.subList(0, maxLines)
        val rest = lines.subList(maxLines, lines.size).joinToString(" ").trim()
        // 마지막 줄이 잘린 경우 표시용으로 남긴다 — remainder 가 있으면 잘린 것
        return WrapResult(shown, rest.isNotEmpty(), rest, splitTokens)
    }

    /** 긴 글을 페이지 단위로 나눈다(안경 1탭 = 다음 페이지). 페이지마다 maxLines 줄 */
    fun paginate(text: String, maxWidthPx: Float, sizePx: Float, maxLines: Int): List<List<String>> {
        val pages = ArrayList<List<String>>()
        var rest = text.trim()
        var guard = 0
        while (rest.isNotEmpty() && guard++ < 12) {
            val w = wrap(rest, maxWidthPx, sizePx, maxLines)
            if (w.lines.isNotEmpty()) pages.add(w.lines)
            if (!w.truncated) break
            rest = w.remainder
        }
        return if (pages.isEmpty()) listOf(emptyList()) else pages
    }
}
