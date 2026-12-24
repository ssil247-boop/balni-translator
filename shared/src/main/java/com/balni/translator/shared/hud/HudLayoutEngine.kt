package com.balni.translator.shared.hud

import com.balni.translator.shared.protocol.HudMode
import com.balni.translator.shared.protocol.ReplyOption
import com.balni.translator.shared.protocol.StatusMessage
import com.balni.translator.shared.protocol.SubtitleMessage
import com.balni.translator.shared.text.HangulPronunciation
import com.balni.translator.shared.text.PronSyllable
import com.balni.translator.shared.text.PronunciationGuide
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

    /** 30px 기본 한 줄 = 14자 × 3줄 = 42자 · 24px 긴급/장문 = 18자 × 3줄 = 54자 · v1.3 36px 크게 = 12자 × 2줄 */
    const val FONT_DEFAULT_BASE = 30f
    const val FONT_URGENT_BASE = 24f
    const val FONT_SMALL_BASE = 24f
    const val FONT_LARGE_BASE = 36f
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
    /** v1.3: `[직접 말하기]` 라벨 줄 */
    const val REPLY_LABEL_SIZE_BASE = 14f
    const val REPLY_MAX_OPTIONS = 3
    const val REPLY_ITEM_GAP = 8f
    /** v1.3: 답장 블록이 차지할 수 있는 최대 높이 — 이보다 커지면 탄력적으로 줄인다(메인 자막 자리 보호) */
    const val REPLY_BLOCK_BUDGET = 242f
    /** v1.3: 글자 크기 최소 하한 — 이 밑으로는 줄이지 않고 말줄임으로 전환 */
    const val REPLY_MIN_FONT = 12f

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

    /** 본문 글자 크기 선택 — v1.3: 자동(탄력) / 작게 24px·4줄 / 보통 30px·3줄 / 크게 36px·2줄 */
    fun mainFontSize(subtitle: SubtitleMessage): Float = when (subtitle.fontSize) {
        "small" -> FONT_SMALL_BASE
        "medium" -> FONT_DEFAULT_BASE
        "large" -> FONT_LARGE_BASE
        else -> if (subtitle.urgent) FONT_URGENT_BASE else if (
            HangulPronunciation.fitsDefaultLines(subtitle.main, 448f, FONT_DEFAULT_BASE, 3)
        ) FONT_DEFAULT_BASE else FONT_URGENT_BASE
    }

    /** 설정별 최대 줄 수 — 자동 3줄 · 작게 4줄 · 보통 3줄 · 크게 2줄 */
    fun maxLinesFor(subtitle: SubtitleMessage): Int = when (subtitle.fontSize) {
        "small" -> subtitle.maxLines.coerceIn(1, 4)
        "medium" -> subtitle.maxLines.coerceIn(1, 3)
        "large" -> subtitle.maxLines.coerceIn(1, 2)
        else -> subtitle.maxLines.coerceIn(1, 3)
    }

    /**
     * v1.3 탄력 글자 크기 — 자동 모드에서만 주어진 세로 공간에 맞춰 30px ↔ 24px 를 고른다.
     * 수동 선택(작게/보통/크게)은 사용자 선택을 그대로 우선한다.
     */
    fun adaptiveMainFont(subtitle: SubtitleMessage, maxWidth: Float, availableHeight: Float): Float {
        if (subtitle.fontSize == "small" || subtitle.fontSize == "medium" || subtitle.fontSize == "large") {
            return mainFontSize(subtitle)
        }
        if (subtitle.urgent) return FONT_URGENT_BASE
        val need30 = FONT_DEFAULT_BASE * 1.25f * 3f
        val fits30 = availableHeight >= need30 && HangulPronunciation.fitsDefaultLines(subtitle.main, maxWidth, FONT_DEFAULT_BASE, 3)
        return if (fits30) FONT_DEFAULT_BASE else FONT_URGENT_BASE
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

    /** v1.3: 항목이 보여 줄 내용이 있는가 — `[직접 말하기]` 는 한국어 원문·현지어·발음 중 하나면 된다 */
    fun replyHasContent(option: ReplyOption): Boolean =
        if (option.isCustom) option.meaningKo.isNotBlank() || option.text.isNotBlank() || option.pronunciation.isNotBlank()
        else replyRowText(option).isNotBlank()

    /** v1.3 탄력 답장 블록 치수 — 항목 1~3건·`[직접 말하기]` 유무에 따라 글자 크기·간격을 자동 조정 */
    data class ReplyMetrics(
        val header: Float,
        val label: Float,
        val orig: Float,
        val pron: Float,
        val mean: Float,
        val gap: Float,
        val pad1: Float,
        val pad2: Float,
        val scale: Float
    ) {
        fun recItemHeight(): Float = orig * 1.06f + pad1 + pron * 1.06f + pad2 + mean * 1.06f
        fun customItemHeight(): Float = label * 1.06f + 3f * scale + recItemHeight()
    }

    /**
     * 답장 블록 치수 계산 — 기준(2건)은 v1.2 와 같고, 3건이거나 `[직접 말하기]` 가 붙으면
     * [REPLY_BLOCK_BUDGET] 안에 들어오도록 글자 크기·간격을 비례 축소한다.
     * 글자 크기 하한 [REPLY_MIN_FONT] 밑으로는 줄이지 않는다(그 아래는 말줄임으로 처리).
     */
    fun replyMetrics(replyCount: Int, hasCustom: Boolean): ReplyMetrics {
        val base = ReplyMetrics(
            header = REPLY_HEADER_SIZE_BASE, label = REPLY_LABEL_SIZE_BASE, orig = REPLY_ORIG_SIZE_BASE,
            pron = REPLY_SIZE_BASE, mean = REPLY_MEANING_SIZE_BASE, gap = REPLY_ITEM_GAP, pad1 = 4f, pad2 = 2f, scale = 1f
        )
        val items = replyCount.coerceIn(0, REPLY_MAX_OPTIONS)
        if (items == 0 || (!hasCustom && items <= 2)) return base
        fun total(m: ReplyMetrics, k: Float): Float {
            val recCount = if (hasCustom) (items - 1).coerceAtLeast(0) else items
            var h = m.header * 1.25f * k
            h += recCount * (m.orig * k * 1.06f + m.pad1 * k + m.pron * k * 1.06f + m.pad2 * k + m.mean * k * 1.06f)
            if (hasCustom) h += (m.label * k * 1.06f + 3f * k) + (m.orig * k * 1.06f + m.pad1 * k + m.pron * k * 1.06f + m.pad2 * k + m.mean * k * 1.06f)
            h += (items - 1) * m.gap * k
            return h
        }
        val full = total(base, 1f)
        if (full <= REPLY_BLOCK_BUDGET) return base
        val kMin = REPLY_MIN_FONT / REPLY_LABEL_SIZE_BASE
        val k = (REPLY_BLOCK_BUDGET / full).coerceIn(kMin, 1f)
        fun r(v: Float): Float = Math.round(v * k * 10f) / 10f
        return ReplyMetrics(
            header = r(base.header).coerceAtLeast(REPLY_MIN_FONT),
            label = r(base.label).coerceAtLeast(REPLY_MIN_FONT),
            orig = r(base.orig).coerceAtLeast(REPLY_MIN_FONT),
            pron = r(base.pron).coerceAtLeast(REPLY_MIN_FONT),
            mean = r(base.mean).coerceAtLeast(REPLY_MIN_FONT),
            gap = r(base.gap).coerceAtLeast(4f),
            pad1 = r(base.pad1).coerceAtLeast(2f),
            pad2 = r(base.pad2).coerceAtLeast(1f),
            scale = k
        )
    }

    /** 답장 항목 1건 높이(3단: 원문 → 한글 발음 → 해석) */
    fun replyItemHeight(): Float =
        REPLY_ORIG_SIZE_BASE * 1.06f + 4f + REPLY_SIZE_BASE * 1.06f + 2f + REPLY_MEANING_SIZE_BASE * 1.06f

    /** 답장 블록(헤더 포함) 높이 — 구분선 간격 포함 */
    fun replyBlockHeight(replyCount: Int): Float = replyBlockHeight(replyCount, hasCustom = false)

    /** v1.3: 항목 수·`[직접 말하기]` 유무를 반영한 탄력 블록 높이 */
    fun replyBlockHeight(replyCount: Int, hasCustom: Boolean): Float {
        val n = replyCount.coerceIn(0, REPLY_MAX_OPTIONS)
        if (n == 0) return 0f
        val m = replyMetrics(n, hasCustom)
        val recCount = if (hasCustom) (n - 1).coerceAtLeast(0) else n
        var h = m.header * 1.25f + recCount * m.recItemHeight()
        if (hasCustom) h += m.customItemHeight()
        h += (n - 1) * m.gap
        return h
    }

    /** 답장 제안 블록의 첫 행 top — 메인 영역 끝(420) 기준으로 위로 쌓는다 */
    fun replyBlockTop(replyCount: Int): Float {
        val n = replyCount.coerceIn(0, REPLY_MAX_OPTIONS)
        if (n == 0) return MAIN_REGION_BOTTOM_BASE
        return MAIN_REGION_BOTTOM_BASE - replyBlockHeight(n)
    }

    fun replyBlockTop(replyCount: Int, hasCustom: Boolean): Float {
        val n = replyCount.coerceIn(0, REPLY_MAX_OPTIONS)
        if (n == 0) return MAIN_REGION_BOTTOM_BASE
        return MAIN_REGION_BOTTOM_BASE - replyBlockHeight(n, hasCustom)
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
        /** v1.3: 선택 완료된 항목 인덱스 (-1 = 없음) — `✓ 선택 완료`/`✓ 완료` 강조 */
        replyPicked: Int = -1,
        /** 야간/클럽 저휘도 모드 */
        nightMode: Boolean = false,
        /** 톤 표시 — `자동`/`격식`/`반말`/`친밀` */
        toneLabel: String = "",
        /** 3초 자동 이어듣기 대기 (v1.2) */
        autoContinue: Boolean = false,
        /** 이어폰 TTS 사용 중 표시 (v1.2) */
        earbudTts: Boolean = false,
        /** v1.4 #22: 배터리 절약 + 눈 피로 방지 모드 — 채움 박스 제거·여백 확대 */
        ecoMode: Boolean = false
    ): HudFrame {
        val width = BASE_WIDTH.toInt()
        val height = BASE_HEIGHT.toInt()
        val scale = 1f
        val pad = (if (ecoMode) EcoModePolicy.ECO_PADDING else PADDING_BASE) * scale
        val topMargin = TOP_MARGIN_BASE * scale
        val maxW = width - pad * 2f
        val mainBottom = MAIN_REGION_BOTTOM_BASE * scale
        val stripTop = BOTTOM_STRIP_TOP_BASE * scale
        val ruleY = BOTTOM_RULE_Y_BASE * scale
        val texts = ArrayList<HudText>(20)
        val rules = ArrayList<HudRule>(2)
        val boxes = ArrayList<HudBox>(4)

        val replyOpts = replies.take(REPLY_MAX_OPTIONS).filter { replyHasContent(it) }
        val replyCount = replyOpts.size
        val replyHasCustom = replyOpts.any { it.isCustom }
        val replyM = replyMetrics(replyCount, replyHasCustom)
        val replyTopBase = replyBlockTop(replyCount, replyHasCustom)
        val headerSize = replyM.header * scale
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
            // v1.4 #22: 배터리 절약 모드에서는 채움 박스를 없애고 얇은 1px 테두리만 남긴다
            if (ecoMode) {
                boxes.add(HudBox(bx, by, bw, bh, batShade, 1f, filled = false))
            } else {
                boxes.add(HudBox(bx, by, bw, bh, batShade, 1.5f, filled = false))
                boxes.add(HudBox(bx + bw, by + bh * 0.28f, 2.5f, bh * 0.44f, batShade, 1f, filled = true))
                val fillW = ((bw - 4f) * bat / 100f).coerceAtLeast(1f)
                boxes.add(HudBox(bx + 2f, by + 2f, fillW, bh - 4f, if (bat <= 20) HudShade.BRIGHT else HudShade.NORMAL, 1f, filled = true))
            }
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

            val guide = if (subtitle.mode == HudMode.MY_PRON && subtitle.pronGuide.isNotBlank()) {
                PronunciationGuide.decode(subtitle.pronGuide)
            } else null
            if (guide != null && guide.hasMarkers) {
                // ── v1.4 #13: 발음 강약·억양 큰 카드형 — 음절 위 화살표 · 강약(일)·성조 높이(중) ──
                val gHeader = 15f * scale
                addMain(fitTextToWidth(guide.header(), maxW, gHeader), cursorY + gHeader * 0.82f, gHeader, bold = true, shade = HudShade.NORMAL)
                cursorY += gHeader * 1.06f + 4f
                val annSize = 17f * scale
                val legendSize = 13f * scale
                val sumSize = 14f * scale
                val footerReserve = legendSize * 1.30f + sumSize * 1.30f + 6f
                val rowBudget = contentLimit - cursorY - footerReserve
                val sylSize = if (rowBudget >= (annSize * 1.08f + (30f * scale) * 1.08f + 12f)) 30f * scale else 24f * scale
                val rowH = annSize * 1.08f + sylSize * 1.08f + 12f

                fun annFor(s: PronSyllable): String {
                    if (!s.annotated) return ""
                    return if (guide.isChinese && s.tone in 1..5) s.arrow + s.tone.toString() else s.arrow
                }

                data class GuideCell(val s: PronSyllable, val w: Float, val ann: String)
                val cells = ArrayList<GuideCell>()
                for (s in guide.syllables) {
                    if (s.isSpace) {
                        cells.add(GuideCell(s, sylSize * 0.42f, ""))
                    } else {
                        val ann = annFor(s)
                        val annW = if (ann.isNotEmpty()) estimateWidth(ann, annSize) + 2f else 0f
                        val w = maxOf(estimateWidth(s.text, sylSize), annW) + 4f
                        cells.add(GuideCell(s, w.coerceAtMost(maxW), ann))
                    }
                }
                val rows = ArrayList<List<GuideCell>>()
                var curRow = ArrayList<GuideCell>()
                var curW = 0f
                for (c in cells) {
                    if (c.s.isSpace && curRow.isEmpty()) continue
                    if (curRow.isNotEmpty() && curW + c.w > maxW) {
                        while (curRow.isNotEmpty() && curRow.last().s.isSpace) curRow.removeAt(curRow.size - 1)
                        rows.add(curRow); curRow = ArrayList(); curW = 0f
                        if (c.s.isSpace) continue
                    }
                    curRow.add(c); curW += c.w
                }
                while (curRow.isNotEmpty() && curRow.last().s.isSpace) curRow.removeAt(curRow.size - 1)
                if (curRow.isNotEmpty()) rows.add(curRow)

                val maxRowsByHeight = (((contentLimit - cursorY - footerReserve) / rowH).toInt()).coerceAtLeast(1)
                val drawRows = minOf(rows.size, maxRowsByHeight)
                val truncated = drawRows < rows.size
                var rowTop = cursorY
                val barTopExtra = annSize * 1.08f + sylSize * 1.08f
                for (ri in 0 until drawRows) {
                    val row = rows[ri]
                    var x = pad
                    var prevToneX = -1f
                    var prevToneY = 0f
                    var prevToneOk = false
                    for (c in row) {
                        val s = c.s
                        if (!s.isSpace) {
                            val colW = c.w
                            if (s.annotated && c.ann.isNotEmpty()) {
                                addMain(
                                    c.ann, rowTop + annSize * 0.82f, annSize, bold = false, shade = HudShade.NORMAL,
                                    align = HudAlign.CENTER, x = x + colW / 2f, maxWidth = colW - 2f
                                )
                            }
                            val sylBaseline = rowTop + annSize * 1.08f + sylSize * 0.82f
                            addMain(fitTextToWidth(s.text, colW - 2f, sylSize), sylBaseline, sylSize, bold = true, shade = HudShade.BRIGHT, x = x, maxWidth = colW - 2f)
                            if (guide.isJapanese && s.annotated && s.strength > 0) {
                                val shade = when (s.strength) {
                                    3 -> HudShade.BRIGHT
                                    2 -> HudShade.NORMAL
                                    else -> HudShade.DIM
                                }
                                // v1.4 #22: 생태모드에서는 강약 막대도 채움 없이 얇은 테두리만
                                boxes.add(HudBox(x + 2f, rowTop + barTopExtra + 2f, (colW - 4f).coerceAtLeast(4f), 5f, shade, 1f, filled = !ecoMode))
                            }
                            if (guide.isChinese && s.annotated && s.tone in 1..5) {
                                val cx = x + colW / 2f
                                val cy = rowTop + barTopExtra + 3f + (5 - s.tone) / 4f * 10f
                                if (prevToneOk) rules.add(HudRule(prevToneX, prevToneY, cx, cy, HudShade.NORMAL, 1.2f))
                                prevToneX = cx; prevToneY = cy; prevToneOk = true
                            }
                        }
                        x += c.w
                    }
                    rowTop += rowH
                }
                // 범례 — 남는 자리가 있을 때만
                val legendBase = rowTop + legendSize * 1.10f
                if (legendBase + legendSize * 0.24f <= contentLimit) {
                    addMain(fitTextToWidth(guide.legend(), maxW, legendSize), legendBase, legendSize, bold = false, shade = HudShade.DIM)
                    rowTop = legendBase + legendSize * 0.24f + 8f
                }
                val sumText = "한 줄 요약: " + guide.summary() + if (truncated) " …" else ""
                val sumBase = rowTop + sumSize * 0.82f + 2f
                if (sumBase + sumSize * 0.24f <= contentLimit) {
                    addMain(fitTextToWidth(sumText, maxW, sumSize), sumBase, sumSize, bold = true, shade = HudShade.NORMAL)
                    rowTop = sumBase + sumSize * 0.24f
                }
                val noteSize2 = NOTE_SIZE_BASE * scale
                if (subtitle.state.isNotBlank()) {
                    val nb = rowTop + 6f + noteSize2 * 0.82f
                    if (nb + noteSize2 * 0.24f <= contentLimit) {
                        addMain(fitTextToWidth(subtitle.state, maxW, noteSize2), nb, noteSize2, bold = false, shade = HudShade.DIM)
                    }
                }
            } else {
                val fontSize = adaptiveMainFont(subtitle, maxW, contentLimit - cursorY) * scale
                val lineHeight = fontSize * 1.25f
                val maxLines = maxLinesFor(subtitle)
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
        }

        // 안내 한 줄 — 자막이 있어도 표시한다(P1-08)
        if (subtitle != null && noticeBaseline > 0f && notice.isNotBlank()) {
            addMain(fitTextToWidth(notice, maxW, noticeSize), noticeBaseline, noticeSize, bold = true, shade = HudShade.NORMAL)
        }

        // ── ② 답장 블록 (추천 답변 3단 × 최대 2건 + v1.3 `[직접 말하기]` 1건) ──
        if (replyCount > 0) {
            val selected = replySelected.coerceIn(0, replyCount - 1)
            val picked = if (replyPicked in 0 until replyCount) replyPicked else -1
            val header = if (picked >= 0) "[추천 답변] ✓ 선택 완료" else "[추천 답변] ${selected + 1}/$replyCount ↑ 질문 보기"
            addMain(fitTextToWidth(header, maxW, headerSize), replyTop + headerSize * 0.82f, headerSize, bold = true, shade = HudShade.NORMAL)
            var y = replyTop + headerSize * 1.25f
            val origSize = replyM.orig * scale
            val pronSize = replyM.pron * scale
            val meanSize = replyM.mean * scale
            val labelSize = replyM.label * scale
            val pad1 = replyM.pad1 * scale
            val pad2 = replyM.pad2 * scale
            val gap = replyM.gap * scale
            for (i in 0 until replyCount) {
                val row = replyOpts[i]
                val isCustom = row.isCustom
                val sel = i == selected && picked < 0
                val isPicked = i == picked
                val shadeMain = if (sel || isPicked) HudShade.BRIGHT else HudShade.NORMAL
                if (isCustom) {
                    val label = if (isPicked) "[직접 말하기] ✓ 완료" else "[직접 말하기]"
                    addMain(fitTextToWidth(label, maxW, labelSize), y + labelSize * 0.82f, labelSize, bold = true, shade = if (isPicked) HudShade.BRIGHT else HudShade.NORMAL)
                    y += labelSize * 1.06f + 3f * replyM.scale
                }
                val prefix = when {
                    isPicked && isCustom -> "✓ 완료 · ${i + 1}. "
                    isPicked -> "✓ 선택 완료 · ${i + 1}. "
                    sel -> "▶ ${i + 1}. "
                    else -> "${i + 1}. "
                }
                if (isCustom) {
                    // [직접 말하기] 순서 — 한국어(인식 원문) → 현지어(번역) → 한글 발음
                    val ko = row.meaningKo.trim().ifBlank { row.text.trim() }
                    addMain(fitTextToWidth(prefix + ko, maxW, origSize), y + origSize * 0.82f, origSize, bold = sel || isPicked, shade = shadeMain)
                    y += origSize * 1.06f + pad1
                    val foreign = row.text.trim()
                    if (foreign.isNotBlank()) {
                        addMain(fitTextToWidth(foreign, maxW, pronSize), y + pronSize * 0.82f, pronSize, bold = sel || isPicked, shade = shadeMain)
                    }
                    y += pronSize * 1.06f + pad2
                    val pron = HangulPronunciation.normalize(row.pronunciation)
                    if (pron.isNotBlank()) {
                        addMain(fitTextToWidth(pron, maxW, meanSize), y + meanSize * 0.82f, meanSize, bold = false, shade = if (sel || isPicked) HudShade.NORMAL else HudShade.DIM)
                    }
                    y += meanSize * 1.06f
                } else {
                    addMain(fitTextToWidth(prefix + row.text.trim(), maxW, origSize), y + origSize * 0.82f, origSize, bold = sel || isPicked, shade = shadeMain)
                    y += origSize * 1.06f + pad1
                    val pron = HangulPronunciation.normalize(row.pronunciation)
                    if (pron.isNotBlank()) {
                        addMain(fitTextToWidth(pron, maxW, pronSize), y + pronSize * 0.82f, pronSize, bold = sel || isPicked, shade = shadeMain)
                    }
                    y += pronSize * 1.06f + pad2
                    val meaning = row.meaningKo.trim()
                    if (meaning.isNotBlank()) {
                        addMain(fitTextToWidth("→ $meaning", maxW, meanSize), y + meanSize * 0.82f, meanSize, bold = false, shade = if (sel || isPicked) HudShade.NORMAL else HudShade.DIM)
                    }
                    y += meanSize * 1.06f
                }
                if (i < replyCount - 1) {
                    // v1.3: 다음 칸이 [직접 말하기] 면 라벨 줄이 구분선 역할을 하므로 선을 긋지 않는다
                    val nextIsCustom = replyOpts.getOrNull(i + 1)?.isCustom == true
                    if (!nextIsCustom) {
                        val divY = y + gap / 2f
                        rules.add(HudRule(pad, divY, width - pad, divY, HudShade.DIM, 1f))
                    }
                    y += gap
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
        val replyPickedNow = replyPicked in 0 until replyCount
        val hint = when {
            replyCount > 0 && replyPickedNow -> "✓ 선택 완료"
            replyCount > 0 && replyHasCustom -> "발음을 말하면 완료 · 1탭: 선택 · 길게: 직접 말하기"
            replyCount > 0 -> "발음을 말하면 선택 · 1탭: 선택 · 길게: 직접 말하기"
            else -> "1탭: 나↔상대 전환 · 두 번 탭: 종료"
        }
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
