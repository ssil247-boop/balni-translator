package com.balni.translator.shared.hud

import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.text.HangulPronunciation
import com.balni.translator.shared.text.TextCut
import com.balni.translator.shared.text.TextMetrics

/**
 * 로키드 안경 HUD 레이아웃 엔진 — **480×640 세로**, 검정 바탕에 **#00FF66 단색 녹색** 계열 3단계.
 *
 * 화면 구성 (위 → 아래)
 *   ① 상단/중앙 메인 — 상대 말 **한국어 번역** 또는 내가 읽을 **외국어 한글 발음**
 *      30px 기본 한 줄 14자 × 3줄 = 42자 안전 영역 · 긴급/장문/설정이면 24px 3줄(18자×3 = 54자)
 *      뱃지(`[EN → KO] 상대 말 · ⚠ 확인 필요 · 원문 병기`) + 원문 작게 + 상태 한 줄
 *   ② 상단 하단(메인 영역 끝 y 420 직전) — **2지선다 답장 제안 2행**(24px × 2행, 한글 발음) — v1.1
 *   ③ 가운데는 비움 — 투과형 안경 시야 확보
 *   ④ 하단 스트립 (y 448~600) — 숫자·금액·시간·게이트 고정 스트립 + 연결/마이크/턴/톤/잠금 상태 + 배터리 + 1탭 안내
 *
 * 좌표 계산을 안드로이드 밖(`:shared`)에 두어 안경 [HudView] 가 그리는 값과 미리보기 이미지가 같아진다.
 * [HudOverlapChecker] 로 겹침 0건·영역 이탈 0건을 단위 테스트에서 확인한다.
 * v1.1: 상태줄↔배터리 박스 겹침(1~11px) 수정(배터리 박스 좌측 기준으로 maxW 축소) ·
 *        답장 제안 24px×2행 0px 겹침 · 야간 저휘도(nightMode) · 저전력(≤15%) 경고 · 톤 표시.
 */
enum class HudShade(val argb: Int) {
    BRIGHT(0xFF00FF66.toInt()),
    NORMAL(0xFF00CC52.toInt()),
    DIM(0xFF007A33.toInt());

    /** 야간 저휘도 — 한 단계씩 낮춘다 */
    fun night(): HudShade = when (this) {
        BRIGHT -> NORMAL
        NORMAL -> DIM
        DIM -> DIM
    }
}

enum class HudAlign { LEFT, CENTER, RIGHT }
enum class HudRegion { MAIN, BOTTOM }

data class HudText(
    val text: String,
    val x: Float,
    val baseline: Float,
    val sizePx: Float,
    val align: HudAlign = HudAlign.LEFT,
    val bold: Boolean = false,
    val shade: HudShade = HudShade.NORMAL,
    val maxWidth: Float = 0f,
    val region: HudRegion = HudRegion.MAIN
) {
    val estimatedWidth: Float get() = HudLayoutEngine.estimateWidth(text, sizePx)
    val left: Float
        get() = when (align) {
            HudAlign.LEFT -> x
            HudAlign.CENTER -> x - estimatedWidth / 2f
            HudAlign.RIGHT -> x - estimatedWidth
        }
    val right: Float get() = left + estimatedWidth
    val top: Float get() = baseline - sizePx * 0.82f
    val bottom: Float get() = baseline + sizePx * 0.24f
}

data class HudRule(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val shade: HudShade = HudShade.DIM,
    val strokeWidth: Float = 1f
)

data class HudBox(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val shade: HudShade = HudShade.NORMAL,
    val strokeWidth: Float = 1.5f,
    val filled: Boolean = false
)

data class HudFrame(
    val width: Int,
    val height: Int,
    /** 상단 메인 영역의 끝 — 이 아래로 메인 글자를 그리지 않는다 */
    val mainRegionBottom: Float,
    /** 하단 스트립 시작 — 이 위로 하단 글자를 그리지 않는다 */
    val bottomStripTop: Float,
    val texts: List<HudText>,
    val rules: List<HudRule> = emptyList(),
    val boxes: List<HudBox> = emptyList(),
    val background: Int = 0xFF000000.toInt()
)

/** HUD 글자 겹침·화면 이탈·영역 침범 검사 — 테스트에서 "0건"을 확인한다. */
object HudOverlapChecker {

    data class Finding(val kind: String, val a: String, val b: String = "")

    fun check(frame: HudFrame): List<Finding> {
        val out = ArrayList<Finding>()
        val texts = frame.texts

        for (t in texts) {
            if (t.left < -0.5f || t.right > frame.width + 0.5f) {
                out.add(Finding("가로 이탈", t.text, "left=${t.left} right=${t.right} width=${frame.width}"))
            }
            if (t.top < -0.5f || t.bottom > frame.height + 0.5f) {
                out.add(Finding("세로 이탈", t.text, "top=${t.top} bottom=${t.bottom} height=${frame.height}"))
            }
            when (t.region) {
                HudRegion.MAIN -> if (t.bottom > frame.mainRegionBottom + 0.5f) {
                    out.add(Finding("상단 영역 침범", t.text, "bottom=${t.bottom} limit=${frame.mainRegionBottom}"))
                }
                HudRegion.BOTTOM -> if (t.top < frame.bottomStripTop - 0.5f) {
                    out.add(Finding("하단 영역 침범", t.text, "top=${t.top} limit=${frame.bottomStripTop}"))
                }
            }
            if (t.sizePx < 12f || t.sizePx > 40f) {
                out.add(Finding("글자 크기 이상", t.text, "size=${t.sizePx}"))
            }
            if (t.maxWidth > 0f && t.estimatedWidth > t.maxWidth + 2f) {
                out.add(Finding("폭 초과", t.text, "w=${t.estimatedWidth} max=${t.maxWidth}"))
            }
        }

        for (i in texts.indices) {
            for (j in i + 1 until texts.size) {
                val a = texts[i]
                val b = texts[j]
                val overlapX = a.left < b.right - 0.5f && b.left < a.right - 0.5f
                val overlapY = a.top < b.bottom - 0.5f && b.top < a.bottom - 0.5f
                if (overlapX && overlapY) {
                    out.add(Finding("글자 겹침", a.text, b.text))
                }
            }
        }

        // 구분선이 글자 사각형을 가로지르지 않아야 한다
        for (r in frame.rules) {
            if (r.y1 == r.y2) {
                for (t in texts) {
                    val crossesY = r.y1 > t.top + 1f && r.y1 < t.bottom - 1f
                    val overlapX = r.x1 < t.right - 0.5f && r.x2 > t.left + 0.5f
                    if (crossesY && overlapX) {
                        out.add(Finding("구분선·글자 겹침", t.text, "rule y=${r.y1}"))
                    }
                }
            }
        }

        for (b in frame.boxes) {
            if (b.x < 0f || b.y < 0f || b.x + b.w > frame.width + 0.5f || b.y + b.h > frame.height + 0.5f) {
                out.add(Finding("박스 이탈", "box", "$b"))
            }
            // 박스 테두리가 글자와 겹치지 않아야 한다(채운 박스는 배경이라 제외)
            if (!b.filled) {
                for (t in texts) {
                    val overlapX = b.x < t.right - 0.5f && b.x + b.w > t.left + 0.5f
                    val overlapY = b.y < t.bottom - 0.5f && b.y + b.h > t.top + 0.5f
                    if (overlapX && overlapY) out.add(Finding("박스·글자 겹침", t.text, "box=$b"))
                }
            }
        }
        return out
    }

    fun hasOverlap(frame: HudFrame): Boolean = check(frame).isNotEmpty()
}

object HudLayoutEngine {

    const val BASE_WIDTH = 480f
    const val BASE_HEIGHT = 640f

    const val TOP_MARGIN_BASE = 14f
    const val PADDING_BASE = 16f

    /** 30px 기본 한 줄 = 14자 × 3줄 = 42자 · 24px 긴급/장문 = 18자 × 3줄 = 54자 */
    const val FONT_DEFAULT_BASE = 30f
    const val FONT_URGENT_BASE = 24f
    const val BADGE_SIZE_BASE = 18f
    const val ORIGINAL_SIZE_BASE = 19f
    const val NOTE_SIZE_BASE = 15f
    const val WAITING_SIZE_BASE = 26f
    const val STRIP_SIZE_BASE = 20f
    const val STATUS_SIZE_BASE = 16f
    const val HINT_SIZE_BASE = 13f

    /** 2지선다 답장 제안 — 25px × 2행(한글 발음). 본문 24px 긴급/장문과 크기로 구분된다 */
    const val REPLY_SIZE_BASE = 25f
    const val REPLY_HEADER_SIZE_BASE = 15f
    const val REPLY_MAX_OPTIONS = 2

    const val MAIN_REGION_BOTTOM_BASE = 420f
    const val BOTTOM_RULE_Y_BASE = 446f
    const val BOTTOM_STRIP_TOP_BASE = 458f

    /** 글자 폭 근사 — 안경 monospace: 한글 1em, 라틴 0.58em, 숫자 0.62em, 공백 0.40em */
    fun estimateWidth(text: String, sizePx: Float): Float = TextMetrics.widthPx(text, sizePx)

    /** [maxWidth] 에 맞게 오른쪽 끝을 `…` 로 줄인다(그래핌 안전). */
    fun fitTextToWidth(text: String, maxWidth: Float, sizePx: Float): String {
        val t = text.trim()
        if (t.isEmpty() || maxWidth <= 0f) return t
        if (estimateWidth(t, sizePx) <= maxWidth) return t
        val g = TextMetrics.graphemes(t)
        for (cut in g.size - 1 downTo 1) {
            val candidate = g.subList(0, cut).joinToString("").trimEnd() + "…"
            if (estimateWidth(candidate, sizePx) <= maxWidth) return candidate
        }
        return "…"
    }

    /** 본문 글자 크기 선택 — 긴급/장문이거나 설정이 small 이면 24px, 기본 30px */
    fun mainFontSize(subtitle: SubtitleMessage): Float = when {
        subtitle.urgent -> FONT_URGENT_BASE
        subtitle.fontSize == "small" -> FONT_URGENT_BASE
        subtitle.fontSize == "large" -> 30f
        else -> FONT_DEFAULT_BASE
    }

    /** 답장 제안 행에 보여 줄 글자 — 한글 발음 우선(읽기용), 없으면 현지어 문장 */
    fun replyRowText(option: ReplyOption): String {
        val pron = HangulPronunciation.normalize(option.pronunciation)
        return when {
            pron.isNotBlank() -> pron
            option.text.isNotBlank() -> option.text.trim()
            else -> ""
        }
    }

    /** 답장 제안 블록의 첫 행 top — 메인 영역 끝(420) 기준으로 2행×24px 를 쌓는다 */
    fun replyBlockTop(replyCount: Int): Float {
        val n = replyCount.coerceIn(0, REPLY_MAX_OPTIONS)
        if (n == 0) return MAIN_REGION_BOTTOM_BASE
        val lineH = REPLY_SIZE_BASE * 1.25f
        return MAIN_REGION_BOTTOM_BASE - n * lineH - 4f
    }

    /** 안경 하단 상태 줄 — 연결 · 마이크 · 턴 · 톤 · 잠금 · 저전력 · 배터리 */
    fun bottomStatusLine(
        status: StatusMessage?,
        connected: Boolean,
        micLabel: String = "폰",
        turn: String = "other",
        locked: Boolean = false,
        batteryPercent: Int = -1,
        toneLabel: String = ""
    ): String {
        val parts = ArrayList<String>()
        val isConnected = status?.connected ?: connected
        parts.add(if (isConnected) "● 연결" else "○ 연결 대기")
        val turnLabel = when (status?.turn ?: turn) {
            "me" -> "내 차례"
            else -> "상대 차례"
        }
        parts.add(turnLabel)
        val mic = if (status?.micOn == true) "🎤 $micLabel 켜짐" else "🔇 $micLabel 꺼짐"
        parts.add(mic)
        val tone = status?.tone?.takeIf { it.isNotBlank() } ?: toneLabel
        if (tone.isNotBlank()) parts.add("톤 $tone")
        if (status?.locked == true || locked) parts.add("🔒 잠금")
        val bat = status?.batteryPercent?.takeIf { it in 0..100 } ?: batteryPercent.takeIf { it in 0..100 }
        if (bat != null && bat <= 15) parts.add("⚠ 저전력 ${bat}%")
        else if (bat != null) parts.add("배터리 ${bat}%")
        return parts.joinToString(" · ")
    }

    fun build(
        subtitle: SubtitleMessage?,
        status: StatusMessage? = null,
        notice: String = "",
        connected: Boolean = true,
        batteryPercent: Int = -1,
        micLabel: String = "폰",
        stripText: String = "",
        closingMessage: String = "",
        /** 2지선다 답장 제안 — 최대 2개(24px × 2행) */
        replies: List<ReplyOption> = emptyList(),
        /** 지금 강조된 답장 번호(0-based) */
        replySelected: Int = 0,
        /** 야간/클럽 저휘도 모드 */
        nightMode: Boolean = false,
        /** 톤 표시 — `자동`/`격식`/`반말`/`친밀` */
        toneLabel: String = ""
    ): HudFrame {
        val width = BASE_WIDTH.toInt()
        val height = BASE_HEIGHT.toInt()
        val scale = 1f
        val pad = PADDING_BASE * scale
        val topMargin = TOP_MARGIN_BASE * scale
        val maxW = width - pad * 2f
        val mainBottom = MAIN_REGION_BOTTOM_BASE * scale
        val stripTop = BOTTOM_STRIP_TOP_BASE * scale
        val ruleY = BOTTOM_RULE_Y_BASE * scale
        val texts = ArrayList<HudText>(20)
        val rules = ArrayList<HudRule>(2)
        val boxes = ArrayList<HudBox>(4)

        val replyOpts = replies.take(REPLY_MAX_OPTIONS).filter { replyRowText(it).isNotBlank() }
        val replyCount = replyOpts.size
        val replyTop = replyBlockTop(replyCount)
        val replyHeaderBaseline = replyTop - 8f
        // 답장 블록이 있으면 본문은 그 위(헤더 포함)까지만 쓴다
        val contentLimit = if (replyCount > 0) replyTop - 18f - NOTE_SIZE_BASE * 0.82f else mainBottom

        fun addMain(
            text: String,
            baseline: Float,
            sizePx: Float,
            bold: Boolean,
            shade: HudShade,
            align: HudAlign = HudAlign.LEFT,
            x: Float = pad,
            maxWidth: Float = maxW,
            region: HudRegion = HudRegion.MAIN
        ): HudText {
            val t = HudText(
                text = text, x = x, baseline = baseline, sizePx = sizePx, align = align,
                bold = bold, shade = shade, maxWidth = maxWidth, region = region
            )
            texts.add(t)
            return t
        }

        fun addBottom(
            text: String,
            baseline: Float,
            sizePx: Float,
            bold: Boolean,
            shade: HudShade,
            maxWidth: Float = maxW
        ): HudText {
            val t = HudText(
                text = text, x = pad, baseline = baseline, sizePx = sizePx, align = HudAlign.LEFT,
                bold = bold, shade = shade, maxWidth = maxWidth, region = HudRegion.BOTTOM
            )
            texts.add(t)
            return t
        }

        // ── ① 상단/중앙 메인 ───────────────────────────────────────────
        var cursorY = topMargin
        if (subtitle == null) {
            val size = WAITING_SIZE_BASE * scale
            val title = when {
                notice.isNotBlank() -> fitTextToWidth(notice, maxW, size)
                connected -> "통역 대기 중"
                else -> "폰 연결 대기 중"
            }
            addMain(title, cursorY + size * 0.82f, size, bold = true, shade = HudShade.BRIGHT)
            cursorY += size * 1.06f + 10f
            val sub = when {
                notice.isNotBlank() -> ""
                connected -> "폰에서 시작을 누르면 여기에 번역이 뜹니다"
                else -> "폰에서 Balni 양방향 통역을 실행하세요"
            }
            if (sub.isNotBlank()) {
                val noteSize = NOTE_SIZE_BASE * scale
                addMain(fitTextToWidth(sub, maxW, noteSize), cursorY + noteSize * 0.82f, noteSize, bold = false, shade = HudShade.NORMAL)
            }
        } else {
            // 뱃지 줄
            val badgeSize = BADGE_SIZE_BASE * scale
            val badgeText = buildString {
                if (subtitle.badge.isNotBlank()) append(subtitle.badge)
                if (subtitle.pages > 1) {
                    if (isNotEmpty()) append("  ")
                    append("${subtitle.page}/${subtitle.pages}")
                }
            }
            if (badgeText.isNotBlank()) {
                addMain(fitTextToWidth(badgeText, maxW, badgeSize), cursorY + badgeSize * 0.82f, badgeSize, bold = true, shade = HudShade.NORMAL)
                cursorY += badgeSize * 1.06f + 8f
            }

            val fontSize = mainFontSize(subtitle) * scale
            val lineHeight = fontSize * 1.25f
            val maxLines = subtitle.maxLines.coerceIn(1, 3)
            val wrapped = TextCut.wrap(subtitle.main, maxW, fontSize, maxLines)
            var lines = wrapped.lines
            if (lines.isEmpty()) lines = listOf("")
            var baseline = cursorY + fontSize * 0.82f
            for (line in lines) {
                if (baseline + fontSize * 0.24f > contentLimit) break
                addMain(fitTextToWidth(line, maxW, fontSize), baseline, fontSize, bold = true, shade = HudShade.BRIGHT)
                baseline += lineHeight
            }
            var lastBottom = baseline - lineHeight + fontSize * 0.24f

            // 원문(작게) — 상대 말 원문 또는 내 말의 현지어 원문
            if (subtitle.original.isNotBlank()) {
                val origSize = ORIGINAL_SIZE_BASE * scale
                val wrappedOrig = TextCut.wrap(subtitle.original, maxW, origSize, 2)
                var origBaseline = lastBottom + 8f + origSize * 0.82f
                for (line in wrappedOrig.lines) {
                    if (origBaseline - origSize * 0.82f + origSize * 1.06f > contentLimit) break
                    addMain(fitTextToWidth(line, maxW, origSize), origBaseline, origSize, bold = false, shade = HudShade.NORMAL)
                    lastBottom = origBaseline + origSize * 0.24f
                    origBaseline += origSize * 1.16f
                }
            }

            // 상태 메모(읽는 중 · 마이크 꺼짐 · 뜻 등)
            val noteSize = NOTE_SIZE_BASE * scale
            val noteText = when {
                subtitle.state.isNotBlank() -> subtitle.state
                subtitle.mode == HudMode.MY_PRON -> "읽는 동안 마이크 꺼짐 · 안경 1탭 = 재개"
                else -> ""
            }
            if (noteText.isNotBlank()) {
                val nb = lastBottom + 10f + noteSize * 0.82f
                if (nb + noteSize * 0.24f <= contentLimit) {
                    addMain(fitTextToWidth(noteText, maxW, noteSize), nb, noteSize, bold = false, shade = HudShade.DIM)
                }
            }
        }

        // ── ② 2지선다 답장 제안 (24px × 2행, 한글 발음) ────────────────
        if (replyCount > 0) {
            val headerSize = REPLY_HEADER_SIZE_BASE * scale
            val header = "답장 제안 ${replyCount}개 · 1탭 선택" + if (replyCount == 2) " (1↔2)" else ""
            addMain(fitTextToWidth(header, maxW, headerSize), replyHeaderBaseline, headerSize, bold = false, shade = HudShade.DIM)
            val rowSize = REPLY_SIZE_BASE * scale
            val lineH = rowSize * 1.25f
            val selected = replySelected.coerceIn(0, replyCount - 1)
            for (i in 0 until replyCount) {
                val row = replyOpts[i]
                val label = "${i + 1}. " + replyRowText(row)
                val baseline = replyTop + i * lineH + rowSize * 0.82f
                addMain(
                    fitTextToWidth(label, maxW, rowSize),
                    baseline, rowSize,
                    bold = (i == selected),
                    shade = if (i == selected) HudShade.BRIGHT else HudShade.NORMAL
                )
            }
        }

        // ── ③ 하단 스트립 ──────────────────────────────────────────────
        rules.add(HudRule(pad, ruleY, width - pad, ruleY, HudShade.DIM, 1f))
        var stripCursor = stripTop + 8f
        val stripSize = STRIP_SIZE_BASE * scale
        // 배터리 박스 (오른쪽 위) — 글자보다 먼저 자리를 잡아 상태줄 폭을 제한한다
        val bat = status?.batteryPercent?.takeIf { it in 0..100 } ?: batteryPercent.takeIf { it in 0..100 }
        val bx = width - pad - 34f
        val by = stripTop + 14f
        if (bat != null) {
            boxes.add(HudBox(bx, by, 30f, 14f, HudShade.NORMAL, 1.5f, filled = false))
            boxes.add(HudBox(bx + 30f, by + 4f, 3f, 6f, HudShade.NORMAL, 1f, filled = true))
            val fillW = (26f * bat / 100f).coerceAtLeast(1f)
            boxes.add(HudBox(bx + 2f, by + 2f, fillW, 10f, if (bat <= 20) HudShade.BRIGHT else HudShade.NORMAL, 1f, filled = true))
        }
        // 배터리 박스 좌측을 넘지 않게 — 상태줄↔배터리 박스 겹침 0px (v1.1 P0)
        val statusMaxW = if (bat != null) (bx - pad - 4f) else maxW
        val cleanStrip = stripText.ifBlank { subtitle?.strip.orEmpty() }.trim()
        if (cleanStrip.isNotBlank()) {
            val fitted = fitTextToWidth(cleanStrip, statusMaxW, stripSize)
            addBottom(fitted, stripCursor + stripSize * 0.82f, stripSize, bold = true, shade = HudShade.BRIGHT, maxWidth = statusMaxW)
            stripCursor += stripSize * 1.20f + 6f
        } else {
            stripCursor += 6f
        }
        val statusLine = bottomStatusLine(
            status = status,
            connected = connected,
            micLabel = micLabel,
            turn = subtitle?.turn ?: "other",
            locked = subtitle?.state?.contains("잠금") == true,
            batteryPercent = batteryPercent,
            toneLabel = toneLabel
        )
        // 상태줄이 배터리 박스 좌측을 넘지 않게 — 넘치면 12px까지 줄여서 다 보여 준다(v1.1)
        var statusSize = STATUS_SIZE_BASE * scale
        while (statusSize > 12f && estimateWidth(statusLine, statusSize) > statusMaxW) statusSize -= 1f
        addBottom(fitTextToWidth(statusLine, statusMaxW, statusSize), stripCursor + statusSize * 0.82f, statusSize, bold = false, shade = HudShade.NORMAL, maxWidth = statusMaxW)
        stripCursor += statusSize * 1.24f + 4f
        val hintSize = HINT_SIZE_BASE * scale
        val hint = if (replyCount > 0) "1탭: 답장 선택 · 길게: 상대 말 · 두 번 탭: 종료"
        else "1탭: 재개·다음 · 길게: 상대 말 · 두 번 탭: 종료"
        addBottom(fitTextToWidth(hint, maxW, hintSize), (stripCursor + hintSize * 0.82f).coerceAtMost(height - pad - hintSize * 0.2f), hintSize, bold = false, shade = HudShade.DIM)

        if (closingMessage.isNotBlank()) {
            // 종료 안내는 화면 가운데에 잠깐 덮어 보여 준다
            texts.clear()
            rules.clear()
            boxes.clear()
            val cs = 22f
            texts.add(
                HudText(
                    text = fitTextToWidth(closingMessage, maxW, cs), x = width / 2f, baseline = height / 2f - cs * 0.3f,
                    sizePx = cs, align = HudAlign.CENTER, bold = true, shade = HudShade.BRIGHT,
                    maxWidth = maxW, region = HudRegion.MAIN
                )
            )
        }

        val finalTexts = if (nightMode) texts.map { it.copy(shade = it.shade.night()) } else texts
        val finalRules = if (nightMode) rules.map { it.copy(shade = it.shade.night()) } else rules
        val finalBoxes = if (nightMode) boxes.map { it.copy(shade = it.shade.night()) } else boxes

        return HudFrame(
            width = width,
            height = height,
            mainRegionBottom = mainBottom,
            bottomStripTop = stripTop,
            texts = finalTexts,
            rules = finalRules,
            boxes = finalBoxes
        )
    }
}
