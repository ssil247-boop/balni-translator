package com.balni.translator.shared.hud

import com.balni.translator.shared.text.TextCut

/**
 * v1.7.1-BUBBLE-PAGE-FIT-FIX-01 — 안경 HUD **말풍선의 실제 렌더 폭·글자 크기·줄 수** 기준으로 페이지를 나눈다(순수 Kotlin/JVM).
 *
 *  · 말풍선 안쪽 폭 = 480 - 좌우 여백 32 - 아바타 36 - 간격 8 - 말풍선 좌우 패딩 24 = **380px**
 *    (v1.7 의 `paginate(448px/3줄)` 은 말풍선 바깥 기준이라 실제 렌더에서 페이지 경계 글자가 `…` 로 잘렸다)
 *  · 내 말 3단 말풍선(`HudLayoutEngine` mineSteps 와 같은 값):
 *      ① 한국어 원문  28px · 3줄 · 폭 380 - ('내 말 · KO' 태그 + 8)
 *      ② 외국어 원문  18px · 2줄 · 폭 380 - ('원문 · EN' 태그 + 8)
 *      ③ 한글 발음    24px · 4줄 · 폭 380 - ('한글 발음' 태그 + 8)
 *  · 상대 말 말풍선:
 *      번역 28px · **답장 제안이 붙으면 3줄, 없으면 5줄** (HudLayoutEngine 이 답장 블록 자리만큼 줄여 그린다)
 *      원문 18px · 2줄
 *  · 페이지 수는 세 갈래 중 **가장 많은 쪽(최대 페이지 수)** 에 맞춘다 — 발음보다 긴 한국어 원문·외국어 원문
 *    페이지가 통째로 숨지 않는다.
 */
object BubblePagePolicy {

    const val BUBBLE_INNER_W: Float = HudLayoutEngine.BASE_WIDTH - 2 * HudLayoutEngine.PADDING_BASE -
        HudLayoutEngine.AVATAR_SIZE - HudLayoutEngine.AVATAR_GAP - 2 * HudLayoutEngine.BUBBLE_PAD // 380

    const val TAG_SIZE = 12f
    const val TAG_PAD = 8f
    const val KO_TAG = "내 말 · KO"
    const val PRON_TAG = "한글 발음"
    const val ORIG_TAG_PREFIX = "원문 · "

    const val MINE_KO_FONT = HudLayoutEngine.BUBBLE_FONT_BIG   // 28
    const val MINE_KO_LINES = 3
    const val MINE_ORIG_FONT = HudLayoutEngine.BUBBLE_FONT_MID // 18
    const val MINE_ORIG_LINES = 2
    const val MINE_PRON_FONT = HudLayoutEngine.BUBBLE_FONT_PRON // 24
    /** v1.8.7 ②: 한글 발음은 가독 하한 20px · 최대 2줄(균형 분할) — 페이지도 하한 폭·2줄 기준으로 나눈다 */
    const val MINE_PRON_FONT_MIN = HudLayoutEngine.BUBBLE_FONT_PRON_MIN // 20
    const val MINE_PRON_LINES = 2

    const val OTHER_FONT = HudLayoutEngine.BUBBLE_FONT_BIG // 28
    const val OTHER_LINES_NO_REPLIES = HudLayoutEngine.BUBBLE_MAX_BIG_LINES // 5
    const val OTHER_LINES_WITH_REPLIES = 3
    const val OTHER_ORIG_FONT = HudLayoutEngine.BUBBLE_FONT_SMALL // 18
    const val OTHER_ORIG_LINES = 2

    fun koWidth(): Float =
        (BUBBLE_INNER_W - (HudLayoutEngine.estimateWidth(KO_TAG, TAG_SIZE) + TAG_PAD)).coerceAtLeast(60f)

    fun pronWidth(): Float =
        (BUBBLE_INNER_W - (HudLayoutEngine.estimateWidth(PRON_TAG, TAG_SIZE) + TAG_PAD)).coerceAtLeast(60f)

    fun origWidth(origLang: String): Float =
        (BUBBLE_INNER_W - (HudLayoutEngine.estimateWidth(ORIG_TAG_PREFIX + origLang.ifBlank { "-" }, TAG_SIZE) + TAG_PAD)).coerceAtLeast(60f)

    /** 내 말 3단 말풍선 페이지 — ko / orig / pron 각각의 페이지 줄 목록과 최대 페이지 수 */
    data class MinePages(
        val ko: List<List<String>>,
        val orig: List<List<String>>,
        val pron: List<List<String>>
    ) {
        val count: Int get() = maxOf(ko.size, orig.size, pron.size, 1)
        // v1.7.1: 폰이 나눈 줄을 `\n` 으로 그대로 넘긴다 — 렌더러가 같은 줄을 다시 줄바꿈하며 태국어 단어 경계가 틀어지지 않게
        fun koText(idx: Int): String = ko.getOrElse(idx) { emptyList() }.joinToString("\n")
        fun origText(idx: Int): String = orig.getOrElse(idx) { emptyList() }.joinToString("\n")
        fun pronText(idx: Int): String = pron.getOrElse(idx) { emptyList() }.joinToString("\n")
    }

    fun paginateMine(ko: String, foreign: String, pron: String, origLang: String = "", fontSizeKey: String = "auto"): MinePages {
        // v1.7.2-BUBBLE-MODE-REGRESSION-FIX-01: 글자 크기 설정(작게/보통/크게)을 페이지 분배에도 반영
        val koFont = HudLayoutEngine.bubbleFontFor(fontSizeKey)
        val koLines = when (fontSizeKey) { "small" -> 4; "large" -> 2; else -> MINE_KO_LINES }
        val origLines = if (fontSizeKey == "small") 3 else MINE_ORIG_LINES
        val pronLines = MINE_PRON_LINES
        val koPages = if (ko.isBlank()) emptyList() else TextCut.paginate(ko, koWidth(), koFont, koLines, "th")
        val origPages = if (foreign.isBlank()) emptyList() else TextCut.paginate(foreign, origWidth(origLang), MINE_ORIG_FONT, origLines, "th")
        val pronPages = if (pron.isBlank()) emptyList() else TextCut.paginate(pron, pronWidth(), MINE_PRON_FONT_MIN, pronLines, "th")
        return MinePages(koPages, origPages, pronPages)
    }

    /** 상대 말 번역 줄 수 — 답장 제안 블록이 자리를 차지하면 3줄, 없으면 5줄 */
    fun otherLines(hasReplies: Boolean): Int =
        if (hasReplies) OTHER_LINES_WITH_REPLIES else OTHER_LINES_NO_REPLIES

    fun otherLines(hasReplies: Boolean, fontSizeKey: String): Int {
        val base = otherLines(hasReplies)
        return when (fontSizeKey) {
            "small" -> base + 1
            "large" -> minOf(base, 2)
            else -> base
        }
    }

    fun paginateOther(text: String, hasReplies: Boolean, fontSizeKey: String = "auto"): List<List<String>> =
        if (text.isBlank()) listOf(emptyList()) else TextCut.paginate(text, BUBBLE_INNER_W, HudLayoutEngine.bubbleFontFor(fontSizeKey), otherLines(hasReplies, fontSizeKey), "th")

    fun paginateOtherOriginal(text: String, origLang: String): List<List<String>> =
        if (text.isBlank()) emptyList() else TextCut.paginate(text, origWidth(origLang), OTHER_ORIG_FONT, OTHER_ORIG_LINES, "th")
}
