package com.balni.translator.shared.text

import java.text.BreakIterator
import java.util.Locale

/**
 * 안경 HUD 글자 폭 계산·줄바꿈·코드포인트/이모지 안전 절단 — 순수 Kotlin/JVM.
 *
 * · 안경 480×640, 가용 폭 448px 기준으로 한글 1.0em · 라틴 0.58em · 숫자 0.62em · 공백 0.40em 으로 폭을 어림한다.
 * · `String.substring` 로 자르면 서로게이트 쌍(이모지 등)이 반으로 잘려 깨진 글자가 생기므로,
 *   **그래핌 클러스터(결합 문자·ZWJ·피부색·지역 표시기 포함)** 단위로 자른다.
 * · 숫자·금액(`65,000`, `14:30`, `Gate 12`)은 되도록 한 줄에 붙여 둔다(줄바꿈 금지 토큰).
 * · v1.1: 한국어 고아 줄(`30` 단독 줄) 방지 밸런싱 · 일본어 금칙 처리(`。` 등이 줄 첫머리에 오지 않음) ·
 *   라틴 낱말 중간 절단 방지 · 3줄 잘림은 [paginate] 로 이어 페이지에 남긴다.
 */
object TextMetrics {

    fun charWeight(c: Char): Float {
        if (c.isWhitespace()) return 0.40f
        // v1.5-THAI-WRAP-01: 결합부호를 먼저 본다 — 태국어·인도계 성조/모음은 자폭이 조금 있고, 라틴 결합부호는 0
        val type = Character.getType(c)
        if (type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt()
        ) {
            return when (c.code) {
                in 0x0E00..0x0E7F -> 0.35f   // 태국어·라오어 결합부호(성조·모음)
                in 0x0900..0x0DFF -> 0.15f   // 인도계 결합부호
                in 0x0600..0x06FF -> 0.20f   // 아랍어 결합부호
                else -> 0.0f
            }
        }
        return when {
            c.code in 0xAC00..0xD7A3 -> 1.0f      // 한글 음절
            c.code in 0x2E80..0x9FFF -> 1.0f      // 한자·일본어 가나·중국어
            c.code in 0x3000..0x303F -> 1.0f      // CJK 문장부호
            c.code in 0xFF00..0xFFEF -> 1.0f      // 전각
            c.code in 0x0E00..0x0E7F -> 0.95f     // 태국어
            c.code in 0x0900..0x0DFF -> 0.95f     // 데바나가리·벵골·타밀 등 인도계 문자
            c.code in 0x0600..0x06FF -> 0.85f     // 아랍어
            c.code in 0x0590..0x05FF -> 0.85f     // 히브리어
            c in '0'..'9' -> 0.62f
            c.isUpperCase() -> 0.68f
            c in "ilj|!'.,:;·()[]…-/…" -> 0.40f
            else -> 0.58f
        }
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

    /** 천단위 점/쉼표/공백(1 234,56) — v1.5-KEYINFO-INTL-01 과 같은 규칙 */
    private const val NUM_TOKEN = "(?:\\d{1,3}(?:[.,\\u00A0\\u202F ]\\d{3})+(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d+)?)"

    private val KEEP_TOGETHER = Regex(
        "(?:[₩$€£¥￥₹฿₺₽₱₪₴]?\\s?" + NUM_TOKEN + "\\s?(?:원|달러|엔|유로|위안|바트|동|링깃|페소|mg|kg|ml|mL|%)?" +
            "|(?i)R\\$\\s?" + NUM_TOKEN +
            "|(?i)Rp\\s?" + NUM_TOKEN +
            "|\\d[\\d.]*₫" +
            // v1.7.2-TEXTCUT-ARABIC-TIME-01: 유니코드 숫자 시각(`١٠:٤٥`)도 한 토큰으로
            "|[\\p{Nd}]{1,2}[:：][\\p{Nd}]{2}" +
            // v1.7.2-TEXTCUT-KO-JA-COUNTER-01: 한·일 숫자+단위(시·분·초·번·층·호·개·명·잔·時·分·円·人·番) 보호
            "|[\\p{Nd}]+\\s?(?:시|분|초|번|층|호|개|명|잔|時|分|円|人|番|개월|시간|년|주|달)" +
            "|(?i)gate\\s?[A-Z]?\\d{1,3}" +
            "|(?i)@[A-Za-z0-9_.]{2,30}" +
            "|[A-Za-z]{1,3}-\\d[\\d-]*" +
            "|[A-Z]\\d{1,3}" +
            "|[\\u0590-\\u05FF\\u0600-\\u06FF]{2,}" +
            // v1.7.2-TEXTCUT-UNICODE-WORD-WRAP-01: 모든 유니코드 문자(라틴·키릴·그리스·데바나가리·벵골·타밀·베트남·태국 등) 단어 토큰
            "|[\\p{L}\\p{M}]+(?:['’][\\p{L}\\p{M}]+)*)"
    )

    /** 줄 첫머리에 올 수 없는 닫는 문장부호(일본어·중국어 금칙 포함) — v1.5: 다다(।)·»·태국 문장부호 추가 */
    private const val NO_LINE_START = "。、，．,.;:!?！？：；)）]】」』〉》】।॥»ๆฯ๏๚๛”’"
    /** 줄 끝에 올 수 없는 여는 괄호 — v1.5: «·“·‘ 추가 */
    private const val NO_LINE_END = "([{（「『【〈《«“‘"

    /** 공백 없이 쓰는 문자(태국·라오·크메르·버마) — 단어 경계 줄바꿈 대상 */
    private val SPACELESS_RANGES = listOf(0x0E00..0x0E7F, 0x0E80..0x0EFF, 0x1780..0x17FF, 0x1000..0x109F)

    fun isSpacelessText(text: String): Boolean = text.any { c -> SPACELESS_RANGES.any { c.code in it } }

    /**
     * v1.5-THAI-WRAP-01: 공백 없는 문자의 **단어 경계** 분절 — JDK BreakIterator(태국어 사전 분절)를 쓰고,
     * 쓸 수 없거나 한 덩어리로만 나오면 그래핌 클러스터로 안전하게 대체한다.
     */
    fun segmentSpaceless(text: String, langTag: String = "th"): List<String> {
        try {
            val bi = BreakIterator.getWordInstance(Locale.forLanguageTag(langTag.ifBlank { "th" }))
            bi.setText(text)
            val out = ArrayList<String>()
            var i = bi.first()
            var guard = 0
            while (i != BreakIterator.DONE && guard++ < 4096) {
                val j = bi.next()
                if (j == BreakIterator.DONE) break
                if (j > i) out.add(text.substring(i, j))
                i = j
            }
            if (out.size > 1) return out
        } catch (_: Exception) { /* 미지원 JVM — 아래 그래핌 대체 */ }
        val gs = TextMetrics.graphemes(text)
        // BreakIterator 가 한 덩어리로만 돌려주거나 실패하면 4그래핌 단위로 묶어 단어 중간 절단을 줄인다
        if (gs.size <= 6) return gs
        return gs.chunked(4).map { it.joinToString("") }
    }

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

    private fun nonSpaceLen(s: String): Int = s.count { !it.isWhitespace() }

    /** 마지막 줄이 1~2글자 고아 줄이면 앞 줄에서 낱말/글자를 내려 균형을 맞춘다 */
    private fun fixOrphan(lines: MutableList<String>, maxWidthPx: Float, sizePx: Float) {
        if (lines.size < 2) return
        val last = lines[lines.size - 1]
        val prev = lines[lines.size - 2]
        if (nonSpaceLen(last) > 2) return
        // 1) 앞 줄의 마지막 낱말을 내려 본다
        val sp = prev.lastIndexOf(' ')
        if (sp > 0) {
            val head = prev.substring(0, sp).trimEnd()
            val tail = prev.substring(sp + 1)
            val cand = (tail + " " + last).trim()
            if (head.isNotEmpty() && TextMetrics.widthPx(head, sizePx) <= maxWidthPx &&
                TextMetrics.widthPx(cand, sizePx) <= maxWidthPx) {
                lines[lines.size - 2] = head
                lines[lines.size - 1] = cand
                return
            }
        }
        // 2) 긴 한글 토큰(공백 없음) — 앞 줄 끝 글자를 내려 고아 줄을 채운다
        val pg = TextMetrics.graphemes(prev)
        val lg = TextMetrics.graphemes(last)
        if (pg.size <= 3) return
        val newPrev = pg.toMutableList()
        val moved = ArrayList<String>()
        while (newPrev.size > 3 && moved.size < 3) {
            // moved 는 앞 줄 끝에서 꺼낸 순서(역순)이므로 앞에 붙인다
            val nextChar = newPrev.last()
            val trialLast = nextChar + moved.joinToString("") + last
            if (TextMetrics.widthPx(trialLast, sizePx) > maxWidthPx) break
            newPrev.removeAt(newPrev.size - 1)
            moved.add(0, nextChar)
            if (nonSpaceLen(trialLast) >= 4) break
        }
        if (moved.isNotEmpty()) {
            val newPrevStr = newPrev.joinToString("").trimEnd()
            val newLastStr = (moved.joinToString("") + last).trimStart()
            if (newPrevStr.isNotEmpty() && TextMetrics.widthPx(newPrevStr, sizePx) <= maxWidthPx &&
                TextMetrics.widthPx(newLastStr, sizePx) <= maxWidthPx) {
                lines[lines.size - 2] = newPrevStr
                lines[lines.size - 1] = newLastStr
            }
        }
    }

    /** 금칙 처리 — 열린 괄호가 줄 끝에 남지 않게 다음 줄로 넘긴다 */
    private fun carryOpeningBracket(lines: MutableList<String>, maxWidthPx: Float, sizePx: Float) {
        if (lines.size < 2) return
        for (i in 0 until lines.size - 1) {
            val cur = lines[i]
            if (cur.isEmpty()) continue
            val lastCh = cur.last()
            if (lastCh in NO_LINE_END) {
                val head = cur.dropLast(1).trimEnd()
                val next = (lastCh + lines[i + 1]).trimStart()
                if (head.isNotEmpty() && TextMetrics.widthPx(next, sizePx) <= maxWidthPx) {
                    lines[i] = head
                    lines[i + 1] = next
                }
            }
        }
    }

    /**
     * [maxWidthPx] 안에 들어가도록 줄을 나눈다. [maxLines] 를 넘으면 `truncated=true` 와 남은 글자를 돌려준다.
     * 공백 단위로 끊고, 한 토큰이 한 줄보다 길면 그래핌 단위로 끊는다.
     */
    fun wrap(text: String, maxWidthPx: Float, sizePx: Float, maxLines: Int, langTag: String = ""): WrapResult {
        val clean = text.replace("\r", "").replace("\n", " ").trim()
        if (clean.isEmpty() || maxLines <= 0) return WrapResult(emptyList(), false, clean)
        val lines = ArrayList<String>(maxLines + 2)
        var current = StringBuilder()
        val splitTokens = ArrayList<String>()

        fun flushLine() {
            val s = current.toString().trimEnd()
            lines.add(s)
            current = StringBuilder()
        }

        val german = langTag.trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_') == "de"

        /** v1.7.2-HUD-GLYPH-FONT-POLISH-01: 독일어 긴 복합어는 줄 끝에 `-` 로 분절한다 */
        fun appendHyphenated(word: String) {
            val gs = TextMetrics.graphemes(word)
            var i = 0
            while (i < gs.size) {
                var take = 0
                while (i + take < gs.size && TextMetrics.widthPx(current.toString() + gs.subList(i, i + take + 1).joinToString(""), sizePx) <= maxWidthPx) take++
                if (i + take >= gs.size) {
                    current.append(gs.subList(i, gs.size).joinToString(""))
                    return
                }
                // 더 남았으면 최소 2글자 + 하이픈이 들어가게 잘라 줄끝에 `-`
                var cut = take
                while (cut > 2 && TextMetrics.widthPx(current.toString() + gs.subList(i, i + cut).joinToString("") + "-", sizePx) > maxWidthPx) cut--
                if (cut < 2) {
                    if (current.isNotEmpty()) { flushLine(); continue }
                    cut = take.coerceAtLeast(1)
                }
                current.append(gs.subList(i, i + cut).joinToString("")).append('-')
                flushLine()
                i += cut
            }
        }

        fun appendGraphemes(t2: String) {
            val gs = TextMetrics.graphemes(t2)
            for (gi in gs.indices) {
                val g = gs[gi]
                if (current.isNotEmpty() && TextMetrics.widthPx(current.toString() + g, sizePx) > maxWidthPx) {
                    val firstCh = g.firstOrNull() ?: ' '
                    if (firstCh in NO_LINE_START && current.length > 1) {
                        // 앞 글자와 함께 다음 줄로 보낸다
                        val curG = TextMetrics.graphemes(current.toString())
                        if (curG.size > 1) {
                            val lastG = curG.last()
                            current = StringBuilder(curG.dropLast(1).joinToString(""))
                            flushLine()
                            current.append(lastG).append(g)
                            continue
                        }
                    }
                    flushLine()
                }
                current.append(g)
            }
        }

        fun appendPiece(piece: String) {
            // 공백으로 시작하는 토큰은 줄 첫머리에서 떼어 낸다
            val trimmed = if (current.isEmpty()) piece.trimStart() else piece
            if (trimmed.isEmpty()) return
            if (TextMetrics.widthPx(current.toString() + trimmed, sizePx) <= maxWidthPx) {
                current.append(trimmed)
                return
            }
            // v1.7.2-TEXTCUT-NO-LINE-START-01: 토큰 경계에서도 닫는 문장부호(`?`, `.`, `)`)가 줄 첫머리에 오지 않게
            //  현재 줄 마지막 그래핌을 함께 내려 보낸다
            val t0 = trimmed.trimStart()
            val firstCh = t0.firstOrNull() ?: ' '
            if (current.isNotEmpty() && firstCh in NO_LINE_START) {
                val curG = TextMetrics.graphemes(current.toString().trimEnd())
                if (curG.size > 1) {
                    val lastG = curG.last()
                    current = StringBuilder(curG.dropLast(1).joinToString("").trimEnd())
                    flushLine()
                    if (TextMetrics.widthPx(lastG + t0, sizePx) <= maxWidthPx) {
                        current.append(lastG).append(t0)
                        return
                    }
                    current.append(lastG)
                }
            }
            // 현재 줄이 비어 있지 않으면 줄바꿈 후 다시 시도
            if (current.isNotEmpty()) flushLine()
            val t2 = trimmed.trimStart()
            if (TextMetrics.widthPx(t2, sizePx) <= maxWidthPx) {
                current.append(t2)
                return
            }
            // 토큰이 한 줄보다 길다
            if (isSpacelessText(t2) && TextMetrics.graphemes(t2).size > 6) {
                // v1.5-THAI-WRAP-01: 태국어 등 — 단어 경계로 나눠 줄바꿈(금칙 처리 포함)
                val words = segmentSpaceless(t2, langTag)
                for (w in words) {
                    if (w.isEmpty()) continue
                    if (current.isNotEmpty() && TextMetrics.widthPx(current.toString() + w, sizePx) > maxWidthPx) {
                        val firstCh = w.firstOrNull() ?: ' '
                        if (firstCh in NO_LINE_START && current.length > 1) {
                            val curG = TextMetrics.graphemes(current.toString())
                            if (curG.size > 1) {
                                val lastG = curG.last()
                                current = StringBuilder(curG.dropLast(1).joinToString(""))
                                flushLine()
                                current.append(lastG)
                            } else {
                                flushLine()
                            }
                        } else {
                            flushLine()
                        }
                    }
                    if (TextMetrics.widthPx(w, sizePx) > maxWidthPx) {
                        appendGraphemes(w)
                    } else {
                        current.append(w)
                    }
                }
                splitTokens.add(t2)
                return
            }
            // v1.7.2: 독일어 긴 복합어 — 하이픈 분절
            if (german && t2.all { it.isLetter() } && TextMetrics.graphemes(t2).size > 6) {
                appendHyphenated(t2)
                splitTokens.add(t2)
                return
            }
            // 그 밖의 토큰은 그래핌 단위로 자른다 (금칙: 닫는 문장부호가 줄 첫머리에 오지 않게)
            appendGraphemes(t2)
            if (t2.length > 1) splitTokens.add(t2)
        }

        for (token in tokenize(clean)) appendPiece(token)
        if (current.isNotEmpty()) flushLine()

        // 고아 줄·여는 괄호 금칙 보정
        fixOrphan(lines, maxWidthPx, sizePx)
        carryOpeningBracket(lines, maxWidthPx, sizePx)

        if (lines.size <= maxLines) return WrapResult(lines, false, "", splitTokens)

        // 넘친 줄을 이어 붙여 remainder 로 돌려준다(페이지 2 로 이어 표시)
        val shown = lines.subList(0, maxLines)
        val rest = lines.subList(maxLines, lines.size).joinToString(" ").trim()
        return WrapResult(shown, rest.isNotEmpty(), rest, splitTokens)
    }

    /** 긴 글을 페이지 단위로 나눈다(안경 1탭 = 다음 페이지). 페이지마다 maxLines 줄 */
    fun paginate(text: String, maxWidthPx: Float, sizePx: Float, maxLines: Int, langTag: String = ""): List<List<String>> {
        val pages = ArrayList<List<String>>()
        var rest = text.trim()
        var guard = 0
        while (rest.isNotEmpty() && guard++ < 12) {
            val w = wrap(rest, maxWidthPx, sizePx, maxLines, langTag)
            if (w.lines.isNotEmpty()) pages.add(w.lines)
            if (!w.truncated) break
            rest = w.remainder
        }
        return if (pages.isEmpty()) listOf(emptyList()) else pages
    }
}
