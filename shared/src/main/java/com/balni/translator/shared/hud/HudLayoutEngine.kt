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
    /** v1.2: 야간 하한 3.83:1(AA 미달) → #00A344 (6.32:1) */
    DIM(0xFF00A344.toInt());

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
    const val ORIGINAL_SIZE_BASE = 20f
    const val NOTE_SIZE_BASE = 16f
    const val WAITING_SIZE_BASE = 26f
    const val STRIP_SIZE_BASE = 20f
    const val STATUS_SIZE_BASE = 16f
    const val HINT_SIZE_BASE = 14f

    /** v1.2 상단 우측 배터리 아이콘 + `%` 숫자 (16px급 아이콘, 18px 숫자) */
    const val BATTERY_TEXT_SIZE = 18f
    const val BATTERY_ICON_W = 24f
    const val BATTERY_ICON_H = 13f
    const val TOP_ROW_H = 26f

    /** 2지선다 답장 제안 — 3단(외국어 원문 18px → 한글 발음 25px → 해석 16px) × 2건 */
    const val REPLY_SIZE_BASE = 25f
    const val REPLY_ORIG_SIZE_BASE = 18f
    const val REPLY_MEANING_SIZE_BASE = 16f
    const val REPLY_HEADER_SIZE_BASE = 16f
    const val REPLY_MAX_OPTIONS = 2
    const val REPLY_ITEM_GAP = 8f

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

    /** 답장 항목 1건 높이(3단: 원문 → 한글 발음 → 해석) */
    fun replyItemHeight(): Float =
        REPLY_ORIG_SIZE_BASE * 1.06f + 4f + REPLY_SIZE_BASE * 1.06f + 2f + REPLY_MEANING_SIZE_BASE * 1.06f

    /** 답장 블록(헤더 포함) 높이 — 2건이면 구분선 간격 1개 포함 */
    fun replyBlockHeight(replyCount: Int): Float {
        val n = replyCount.coerceIn(0, REPLY_MAX_OPTIONS)
        if (n == 0) return 0f
        val headerH = REPLY_HEADER_SIZE_BASE * 1.25f
        return headerH + n * replyItemHeight() + (n - 1) * REPLY_ITEM_GAP
    }

    /** 답장 제안 블록의 첫 행 top — 메인 영역 끝(420) 기준으로 2건×3단 + 구분선을 쌓는다 */
    fun replyBlockTop(replyCount: Int): Float {
        val n = replyCount.coerceIn(0, REPLY_MAX_OPTIONS)
        if (n == 0) return MAIN_REGION_BOTTOM_BASE
        return MAIN_REGION_BOTTOM_BASE - replyBlockHeight(n)
    }

    /** 실명 대신 `[이름]` 자리표시 — 상대 프로필 이름이 응답에 들어가면 가린다 */
    fun maskName(text: String, name: String): String {
        val n = name.trim()
        if (n.length < 2) return text
        return text.replace(n, "[이름]")
    }

    /** 하단 상태 줄 — 연결 · 턴 · 마이크 · (3초 이어듣기 대기 · 이어폰 TTS · 잠금 · 저전력). 배터리는 상단 우측 `%` 로 뺐다 */
    fun bottomStatusLine(
        status: StatusMessage?,
        connected: Boolean,
        micLabel: String = "폰",
        turn: String = "other",
        locked: Boolean = false,
        batteryPercent: Int = -1,
        toneLabel: String = "",
        autoContinue: Boolean = false,
        earbudTts: Boolean = false
    ): String {
        val parts = ArrayList<String>()
        val isConnected = status?.connected ?: connected
        parts.add(if (isConnected) "● 연결" else "○ 대기")
        val turnLabel = when (status?.turn ?: turn) {
            "me" -> "내 차례"
            else -> "상대 차례"
        }
        parts.add(turnLabel)
        val mic = if (status?.micOn == true) "🎤 $micLabel" else "🔇 $micLabel"
        parts.add(mic)
        val bat = status?.batteryPercent?.takeIf { it in 0..100 } ?: batteryPercent.takeIf { it in 0..100 }
        if (bat != null && bat <= 15) parts.add("⚠ 저전력")
        if (status?.locked == true || locked) parts.add("🔒 잠금")
        if (status?.autoContinue == true || autoContinue) parts.add("3초 이어듣기 대기")
        if (status?.earbudTts == true || earbudTts) parts.add("이어폰 TTS")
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
        toneLabel: String = "",
        /** 3초 자동 이어듣기 대기 (v1.2) */
        autoContinue: Boolean = false,
        /** 이어폰 TTS 사용 중 표시 (v1.2) */
        earbudTts: Boolean = false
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
        val replyTopBase = replyBlockTop(replyCount)
        val headerSize = REPLY_HEADER_SIZE_BASE * scale
        val noticeSize = NOTE_SIZE_BASE * scale
        // 안내(notice)는 자막이 있어도 보여 준다(P1-08) — 답장 블록이 있으면 그 위, 없으면 메인 영역 끝에
        val replyTop: Float
        val noticeBaseline: Float
        val contentLimit: Float
        if (replyCount > 0) {
            replyTop = replyTopBase
            if (notice.isNotBlank()) {
                noticeBaseline = replyTopBase - 6f
                contentLimit = noticeBaseline - noticeSize * 0.82f - 2f
            } else {
                noticeBaseline = -1f
                contentLimit = replyTopBase - 4f
            }
        } else {
            replyTop = mainBottom
            if (subtitle != null && notice.isNotBlank()) {
                noticeBaseline = mainBottom - noticeSize * 0.24f
                contentLimit = noticeBaseline - noticeSize * 0.82f - 2f
            } else {
                noticeBaseline = -1f
                contentLimit = mainBottom
            }
        }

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

        val bat = status?.batteryPercent?.takeIf { it in 0..100 } ?: batteryPercent.takeIf { it in 0..100 }

        // ── ⓪ 상단 우측 배터리 아이콘 + % 숫자 (v1.2 #3) ─────────────
        val batSize = BATTERY_TEXT_SIZE * scale
        val batText = if (bat != null) "$bat%" else "--%"
        val batShade = when {
            bat == null -> HudShade.NORMAL
            bat <= 20 -> HudShade.BRIGHT
            else -> HudShade.NORMAL
        }
        val batTextRight = width - pad
        val batTextW = estimateWidth(batText, batSize)
        texts.add(
            HudText(
                text = batText, x = batTextRight, baseline = topMargin + batSize * 0.82f, sizePx = batSize,
                align = HudAlign.RIGHT, bold = bat != null && bat <= 20, shade = batShade,
                maxWidth = 52f, region = HudRegion.MAIN
            )
        )
        if (bat != null) {
            val bw = BATTERY_ICON_W * scale
            val bh = BATTERY_ICON_H * scale
            val bx = batTextRight - batTextW - 5f - bw
            val by = topMargin + (batSize * 0.82f - bh) / 2f
            boxes.add(HudBox(bx, by, bw, bh, batShade, 1.5f, filled = false))
            boxes.add(HudBox(bx + bw, by + bh * 0.28f, 2.5f, bh * 0.44f, batShade, 1f, filled = true))
            val fillW = ((bw - 4f) * bat / 100f).coerceAtLeast(1f)
            boxes.add(HudBox(bx + 2f, by + 2f, fillW, bh - 4f, if (bat <= 20) HudShade.BRIGHT else HudShade.NORMAL, 1f, filled = true))
        }

        // ── ① 상단/중앙 메인 ───────────────────────────────────────────
        var cursorY = topMargin + TOP_ROW_H * scale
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

        // 안내 한 줄 — 자막이 있어도 표시한다(P1-08)
        if (subtitle != null && noticeBaseline > 0f && notice.isNotBlank()) {
            addMain(fitTextToWidth(notice, maxW, noticeSize), noticeBaseline, noticeSize, bold = true, shade = HudShade.NORMAL)
        }

        // ── ② 2지선다 답장 제안 (외국어 원문 → 한글 발음 → 해석 3단 × 2건) ──
        if (replyCount > 0) {
            val selected = replySelected.coerceIn(0, replyCount - 1)
            val header = "[추천 답변] ${selected + 1}/$replyCount ↑ 질문 보기"
            addMain(fitTextToWidth(header, maxW, headerSize), replyTop + headerSize * 0.82f, headerSize, bold = true, shade = HudShade.NORMAL)
            var y = replyTop + headerSize * 1.25f
            val origSize = REPLY_ORIG_SIZE_BASE * scale
            val pronSize = REPLY_SIZE_BASE * scale
            val meanSize = REPLY_MEANING_SIZE_BASE * scale
            for (i in 0 until replyCount) {
                val row = replyOpts[i]
                val sel = i == selected
                val prefix = if (sel) "▶ ${i + 1}. " else "${i + 1}. "
                val shadeMain = if (sel) HudShade.BRIGHT else HudShade.NORMAL
                addMain(fitTextToWidth(prefix + row.text.trim(), maxW, origSize), y + origSize * 0.82f, origSize, bold = sel, shade = shadeMain)
                y += origSize * 1.06f + 4f
                val pron = HangulPronunciation.normalize(row.pronunciation)
                if (pron.isNotBlank()) {
                    addMain(fitTextToWidth(pron, maxW, pronSize), y + pronSize * 0.82f, pronSize, bold = sel, shade = shadeMain)
                }
                y += pronSize * 1.06f + 2f
                val meaning = row.meaningKo.trim()
                if (meaning.isNotBlank()) {
                    addMain(fitTextToWidth("→ $meaning", maxW, meanSize), y + meanSize * 0.82f, meanSize, bold = false, shade = if (sel) HudShade.NORMAL else HudShade.DIM)
                }
                y += meanSize * 1.06f
                if (i < replyCount - 1) {
                    val divY = y + REPLY_ITEM_GAP / 2f
                    rules.add(HudRule(pad, divY, width - pad, divY, HudShade.DIM, 1f))
                    y += REPLY_ITEM_GAP
                }
            }
        }

        // ── ③ 하단 스트립 ──────────────────────────────────────────────
        rules.add(HudRule(pad, ruleY, width - pad, ruleY, HudShade.DIM, 1f))
        var stripCursor = stripTop + 8f
        val stripSize = STRIP_SIZE_BASE * scale
        val statusMaxW = maxW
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
            toneLabel = toneLabel,
            autoContinue = autoContinue,
            earbudTts = earbudTts
        )
        // 상태줄이 480px 폭을 넘지 않게 — 넘치면 12px까지 줄여서 다 보여 준다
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
