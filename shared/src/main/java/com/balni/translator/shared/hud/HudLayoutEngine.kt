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
import com.balni.translator.shared.text.WrapResult
import com.balni.translator.shared.v187.PronHangulV187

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

/** v1.5-AVATAR-BUBBLE-01: 단색 라인 사람 아이콘 — 머리 원 + 어깨 호 */
data class HudAvatar(
    val cx: Float,
    val cy: Float,
    val r: Float,
    /** `left`(나) / `right`(상대) */
    val side: String = "left",
    val shade: HudShade = HudShade.BRIGHT,
    val strokeWidth: Float = 1.8f
)

/** v1.5-AVATAR-BUBBLE-01: 꼬리 달린 말풍선 — 테두리 1.8px 둥근 사각형 + 삼각 꼬리 */
data class HudBubble(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    /** 꼬리가 튀어나오는 쪽 — `left`(나, 왼쪽 아바타 방향) / `right`(상대, 오른쪽 아바타 방향) */
    val tailSide: String = "right",
    val tailY: Float = 0f,
    val tailW: Float = 14f,
    val tailH: Float = 20f,
    val corner: Float = 14f,
    val shade: HudShade = HudShade.BRIGHT,
    val strokeWidth: Float = 1.8f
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
    /** v1.7.3-HUD-FORCE-PURE-BLACK-01: 바탕은 불투명 순수 검정(#000000 · 0xFF000000) — v1.7 투명 바탕 원복 */
    val background: Int = 0xFF000000.toInt(),
    /** v1.5-AVATAR-BUBBLE-01 */
    val avatars: List<HudAvatar> = emptyList(),
    val bubbles: List<HudBubble> = emptyList(),
    /** v1.6-REPLY-SPEAKER-TTS-01: 답장 항목 스피커 버튼(터치 히트 영역) */
    val buttons: List<HudButton> = emptyList()
)

/**
 * v1.6-REPLY-SPEAKER-TTS-01: 안경 HUD 위 작은 스피커 버튼 — 답장 항목(1·2·직접 말하기)마다 하나.
 * 누르면 폰에 `tap kind="speak" idx=N` 을 보내 그 항목의 **현지어 답변 TTS** 를 재생한다.
 */
data class HudButton(
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    /** `speaker` — 스피커 아이콘 */
    val icon: String = ICON_SPEAKER,
    /** 답장 항목 인덱스 (0-based) */
    val index: Int = 0,
    val shade: HudShade = HudShade.NORMAL,
    val strokeWidth: Float = 1.6f
) {
    fun contains(px: Float, py: Float, margin: Float = 0f): Boolean =
        px >= x - margin && px <= x + w + margin && py >= y - margin && py <= y + h + margin

    companion object {
        const val ICON_SPEAKER = "speaker"
    }
}

/** HUD 글자 겹침·화면 이탈·영역 침범 검사 — 테스트에서 "0건"을 확인한다. */
object HudOverlapChecker {

    const val BASE_OVERLAP_WIDTH = 480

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
            if (frame.width == BASE_OVERLAP_WIDTH && (t.sizePx < 12f || t.sizePx > 40f)) {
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

        // v1.5-AVATAR-BUBBLE-01: 아바타는 화면 안, 말풍선 테두리는 글자와 교차하지 않는다(안쪽 글자는 완전히 안에)
        for (a in frame.avatars) {
            if (a.cx - a.r < -0.5f || a.cy - a.r < -0.5f || a.cx + a.r > frame.width + 0.5f || a.cy + a.r > frame.height + 0.5f) {
                out.add(Finding("아바타 이탈", a.side, "$a"))
            }
            for (t in texts) {
                val ox = a.cx - a.r < t.right - 0.5f && a.cx + a.r > t.left + 0.5f
                val oy = a.cy - a.r < t.bottom - 0.5f && a.cy + a.r > t.top + 0.5f
                if (ox && oy) out.add(Finding("아바타·글자 겹침", t.text, "avatar=${a.side}"))
            }
        }
        for (b in frame.bubbles) {
            if (b.x < -0.5f || b.y < -0.5f || b.x + b.w > frame.width + 0.5f || b.y + b.h > frame.height + 0.5f) {
                out.add(Finding("말풍선 이탈", "bubble", "$b"))
            }
            val tailX0 = if (b.tailSide == "right") b.x + b.w else b.x - b.tailW
            val tailX1 = if (b.tailSide == "right") b.x + b.w + b.tailW else b.x
            for (t in texts) {
                val inside = t.left >= b.x - 0.5f && t.right <= b.x + b.w + 0.5f && t.top >= b.y - 0.5f && t.bottom <= b.y + b.h + 0.5f
                val hitBox = b.x - 0.75f < t.right && b.x + b.w + 0.75f > t.left && b.y - 0.75f < t.bottom && b.y + b.h + 0.75f > t.top
                val hitTail = tailX0 < t.right && tailX1 > t.left && (b.tailY - b.tailH / 2f) < t.bottom && (b.tailY + b.tailH / 2f) > t.top
                if ((hitBox && !inside) || (hitTail && !inside)) {
                    out.add(Finding("말풍선 테두리·글자 겹침", t.text, "bubble=${b.tailSide}"))
                }
            }
        }
        // v1.6-REPLY-SPEAKER-TTS-01: 스피커 버튼은 화면 안, 글자와 겹치지 않는다
        for (b in frame.buttons) {
            if (b.x < -0.5f || b.y < -0.5f || b.x + b.w > frame.width + 0.5f || b.y + b.h > frame.height + 0.5f) {
                out.add(Finding("버튼 이탈", b.icon, "$b"))
            }
            for (t in texts) {
                val overlapX = b.x < t.right - 0.5f && b.x + b.w > t.left + 0.5f
                val overlapY = b.y < t.bottom - 0.5f && b.y + b.h > t.top + 0.5f
                if (overlapX && overlapY) out.add(Finding("버튼·글자 겹침", t.text, "button=${b.icon}#${b.index}"))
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

    /** v1.5-AVATAR-BUBBLE-01: 화자별 아바타 + 꼬리 말풍선 치수(480×640 기준, HudView 가 화면 크기로 비례 확대) */
    const val AVATAR_SIZE = 36f
    const val AVATAR_GAP = 8f
    const val BUBBLE_PAD = 12f
    const val BUBBLE_TAIL_W = 14f
    const val BUBBLE_TAIL_H = 20f
    const val BUBBLE_LABEL_SIZE = 15f
    const val BUBBLE_FONT_BIG = 28f
    const val BUBBLE_FONT_BIG_MIN = 24f
    const val BUBBLE_FONT_MID = 18f
    const val BUBBLE_FONT_SMALL = 18f
    const val BUBBLE_DIVIDER_H = 10f
    const val BUBBLE_MAX_BIG_LINES = 5
    /** v1.6-KO-TO-TARGET-PRONUNCIATION-01: 내 말 말풍선 ③단(한글 발음) 글자 크기 */
    const val BUBBLE_FONT_PRON = 24f
    const val BUBBLE_FONT_PRON_MIN = 20f
    /** v1.6-REPLY-SPEAKER-TTS-01: 답장 항목 오른쪽 스피커 버튼 열 폭 · 버튼 크기 */
    const val REPLY_SPEAKER_COL_W = 22f
    const val REPLY_SPEAKER_BTN = 20f
    /** v1.6-AUTO-TURN-HANDOFF-10S-01: 왼쪽 위 구석 10→0 카운트 글자 크기 */
    const val COUNTDOWN_SIZE = 16f
    /** v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01: 안경 대기 화면 구석 실제 설치 버전 글자 크기 */
    const val VERSION_LABEL_SIZE = 13f

    /** v1.5-HUD-GLYPH-QA-01: 기준 화면을 다른 해상도(예: 320×480)로 비례 변환 — 겹침 검사용 */
    fun scaleFrame(frame: HudFrame, width: Int, height: Int): HudFrame {
        val sx = width / frame.width.toFloat()
        val sy = height / frame.height.toFloat()
        val sk = minOf(sx, sy)
        return frame.copy(
            width = width,
            height = height,
            mainRegionBottom = frame.mainRegionBottom * sy,
            bottomStripTop = frame.bottomStripTop * sy,
            texts = frame.texts.map {
                it.copy(
                    x = it.x * sx, baseline = it.baseline * sy, sizePx = it.sizePx * sk,
                    maxWidth = if (it.maxWidth > 0f) it.maxWidth * sx else 0f
                )
            },
            rules = frame.rules.map { it.copy(x1 = it.x1 * sx, x2 = it.x2 * sx, y1 = it.y1 * sy, y2 = it.y2 * sy) },
            boxes = frame.boxes.map { it.copy(x = it.x * sx, y = it.y * sy, w = it.w * sx, h = it.h * sy) },
            avatars = frame.avatars.map { it.copy(cx = it.cx * sx, cy = it.cy * sy, r = it.r * sk) },
            bubbles = frame.bubbles.map {
                it.copy(
                    x = it.x * sx, y = it.y * sy, w = it.w * sx, h = it.h * sy, tailY = it.tailY * sy,
                    tailW = it.tailW * sx, tailH = it.tailH * sy, corner = it.corner * sk
                )
            },
            buttons = frame.buttons.map { it.copy(x = it.x * sx, y = it.y * sy, w = it.w * sx, h = it.h * sy) }
        )
    }

    /** 뱃지에서 ISO 코드만 (`[EN → KO] 상대 말` → EN, `[KO → EN] 내 말 · 한글 발음` → EN) */
    fun badgeIso(badge: String, fallback: String = ""): String {
        val inside = badge.substringAfter('[', "").substringBefore(']', "")
        if (inside.isBlank()) return fallback
        val parts = inside.split("→", "->").map { it.trim() }
        // 뱃지는 [원문언어 → 번역언어] — 한국어가 아닌 쪽이 상대(외국) 언어다
        val pick = parts.firstOrNull { !it.equals("KO", ignoreCase = true) } ?: parts.lastOrNull().orEmpty()
        val iso = pick.filter { it.isLetter() || it == '-' }.trim()
        return iso.ifBlank { fallback }
    }

    /** v1.7.2-BUBBLE-MODE-REGRESSION-FIX-01: 글자 크기 설정을 말풍선 글자 크기에 반영 (자동 28 / 작게 24 / 보통 28 / 크게 32) */
    fun bubbleFontFor(fontSizeKey: String): Float = when (fontSizeKey) {
        "small" -> 24f
        "large" -> 32f
        else -> BUBBLE_FONT_BIG
    }

    /** 말풍선 글자 크기별 최대 줄 수 */
    fun bubbleMaxLinesFor(fontSizeKey: String): Int = when (fontSizeKey) {
        "small" -> 4
        "large" -> 2
        else -> BUBBLE_MAX_BIG_LINES
    }

    /** v1.7.2-HUD-GLYPH-FONT-POLISH-01: 태국어 성조·모음은 줄간격 1.35× (그 외 1.2×) */
    fun lineFactor(text: String): Float = if (text.any { it.code in 0x0E00..0x0E7F }) 1.35f else 1.22f

    /** 글자 폭 근사 — 안경 monospace: 한글 1em, 라틴 0.58em, 숫자 0.62em, 공백 0.40em */
    fun estimateWidth(text: String, sizePx: Float): Float = TextMetrics.widthPx(text, sizePx)

    /**
     * v1.7.1-BUBBLE-PAGE-FIT-FIX-01: 폰이 말풍선 실측 폭으로 이미 나눈 페이지 글자를 그대로 쓴다.
     *  `\n` 으로 나뉜 줄이 모두 폭 안에 들어오고 줄 수 상한 안이면 다시 줄바꿈하지 않는다 —
     *  다시 줄바꿈하면 태국어 같은 무공백 문자의 단어 경계가 틀어져 줄이 넘치고 `…` 로 잘릴 수 있다.
     */
    fun pageWrap(raw: String, maxW: Float, font: Float, maxLines: Int): WrapResult {
        val clean = raw.replace("\r", "").trim()
        if (clean.isEmpty() || maxLines <= 0) return WrapResult(emptyList(), false, clean)
        if (clean.contains('\n')) {
            val explicit = clean.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (explicit.isNotEmpty() && explicit.size <= maxLines && explicit.all { estimateWidth(it, font) <= maxW * 1.02f }) {
                return WrapResult(explicit, false, "")
            }
        }
        return TextCut.wrap(clean, maxW, font, maxLines, "th")
    }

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
        // v1.7.2-HUD-GLYPH-FONT-POLISH-01: 상태줄 이모지(🎤/🔇/🔒/⚠)는 HudGlyphPolicy.sanitizeForHud 로 ASCII 대체(□ 방지)
        val mic = if (status?.micOn == true) "🎤 $micLabel" else "🔇 $micLabel"
        parts.add(HudGlyphPolicy.sanitizeForHud(mic))
        val bat = status?.batteryPercent?.takeIf { it in 0..100 } ?: batteryPercent.takeIf { it in 0..100 }
        if (bat != null && bat <= 15) parts.add(HudGlyphPolicy.sanitizeForHud("⚠ 저전력"))
        if (status?.locked == true || locked) parts.add(HudGlyphPolicy.sanitizeForHud("🔒 잠금"))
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
        ecoMode: Boolean = false,
        /** v1.5-AVATAR-BUBBLE-01: 화자별 사람 아이콘 + 좌우 꼬리 말풍선 렌더러(기본 OFF — 기존 레이아웃 유지) */
        avatarBubble: Boolean = false,
        /** v1.6-AUTO-TURN-HANDOFF-10S-01: 답장 대기 남은 시간(초) — 0이면 표시 안 함. 왼쪽 위 구석에 10→0 */
        countdownSec: Int = 0,
        /** v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01: 안경 대기 화면 구석에 작게 표시할 실제 설치 버전 — 예: `v1.7.4 · b12` */
        versionLabel: String = ""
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
        val avatars = ArrayList<HudAvatar>(1)
        val bubbles = ArrayList<HudBubble>(1)
        val buttons = ArrayList<HudButton>(3)

        val replyOpts = replies.take(REPLY_MAX_OPTIONS).filter { replyHasContent(it) }
        val replyCount = replyOpts.size
        val replyHasCustom = replyOpts.any { it.isCustom }
        val replyM = replyMetrics(replyCount, replyHasCustom)
        // v1.5-REPLY-WRAP-01: 긴 추천 답변 외국어 원문을 2줄까지 — 남는 예산만큼만 늘린다
        // v1.6-REPLY-SPEAKER-TTS-01: 오른쪽에 스피커 버튼 열(30px)을 비워 두고 글자를 줄바꿈한다
        val replyRowMaxW = (maxW - REPLY_SPEAKER_COL_W * scale).coerceAtLeast(120f)
        val replyExtraLines = IntArray(replyOpts.size) { 0 }
        var replyExtraH = 0f
        if (replyCount > 0) {
            val origSizeR = replyM.orig * scale
            val baseBlockH = replyBlockHeight(replyCount, replyHasCustom)
            var spare = (REPLY_BLOCK_BUDGET - baseBlockH).coerceAtLeast(0f)
            for (i in replyOpts.indices) {
                val opt = replyOpts[i]
                if (opt.isCustom) continue
                val two = TextCut.wrap("${i + 1}. " + opt.text.trim(), replyRowMaxW, origSizeR, 2)
                if (two.lines.size > 1 && spare >= origSizeR * 1.06f) {
                    replyExtraLines[i] = 1
                    spare -= origSizeR * 1.06f
                    replyExtraH += origSizeR * 1.06f
                }
            }
        }
        val replyTopBase = if (replyCount > 0) replyBlockTop(replyCount, replyHasCustom) - replyExtraH else mainBottom
        // v1.7.2-BUBBLE-REPLY3-OVERFLOW-01: 답장 3칸 + 데이터 절약 안내 줄이 동시에 오면 안내를 생략해야 자막 줄이 유지된다
        val effNotice = if (replyCount >= 3) "" else notice
        val headerSize = replyM.header * scale
        val noticeSize = NOTE_SIZE_BASE * scale
        // 안내(notice)는 자막이 있어도 보여 준다(P1-08) — 답장 블록이 있으면 그 위, 없으면 메인 영역 끝에
        val replyTop: Float
        val noticeBaseline: Float
        val contentLimit: Float
        if (replyCount > 0) {
            replyTop = replyTopBase
            if (effNotice.isNotBlank()) {
                noticeBaseline = replyTopBase - 6f
                contentLimit = noticeBaseline - noticeSize * 0.82f - 2f
            } else {
                noticeBaseline = -1f
                contentLimit = replyTopBase - 4f
            }
        } else {
            replyTop = mainBottom
            if (subtitle != null && effNotice.isNotBlank()) {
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
            maxWidth: Float = maxW,
            align: HudAlign = HudAlign.LEFT,
            x: Float = pad
        ): HudText {
            val t = HudText(
                text = text, x = x, baseline = baseline, sizePx = sizePx, align = align,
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
            // v1.7-HUD-BG-BLACK-CLEAR-01: 녹색 채움 박스 전부 제거 — 모드와 상관없이 얇은 1px 테두리만 남긴다(글자·아이콘·테두리)
            boxes.add(HudBox(bx, by, bw, bh, batShade, 1f, filled = false))
            boxes.add(HudBox(bx + bw, by + bh * 0.28f, 2.5f, bh * 0.44f, batShade, 1f, filled = false))
            val levelW = ((bw - 4f) * bat / 100f).coerceAtLeast(2f)
            boxes.add(HudBox(bx + 2f, by + 2f, levelW, bh - 4f, if (bat <= 20) HudShade.BRIGHT else HudShade.DIM, 1f, filled = false))
        }

        // ── ⓪-2 v1.6: 남은 시간 카운트(10→0) — 왼쪽 위 구석에 작게 ──────────────
        if (countdownSec > 0) {
            val cdSize = COUNTDOWN_SIZE * scale
            addMain(
                fitTextToWidth("남은 ${countdownSec}초", maxW - 150f, cdSize), topMargin + cdSize * 0.82f, cdSize,
                bold = true, shade = HudShade.BRIGHT, maxWidth = maxW - 150f
            )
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
            // v1.7.4-GLASSES-SUBTITLE-WAIT-FIX-01: 대기 화면 구석에 실제 설치 버전을 작게 — 구버전 설치 여부를 1초에 확인
            if (versionLabel.isNotBlank()) {
                val vSize = VERSION_LABEL_SIZE * scale
                addMain(
                    fitTextToWidth(versionLabel, maxW, vSize), mainBottom - vSize * 0.24f - 2f, vSize,
                    bold = false, shade = HudShade.DIM, align = HudAlign.RIGHT, x = width - pad, maxWidth = maxW
                )
            }
        } else if (avatarBubble && !(subtitle.mode == HudMode.MY_PRON && subtitle.pronGuide.isNotBlank() &&
                PronunciationGuide.decode(subtitle.pronGuide)?.hasMarkers == true)) {
            // ── v1.5-AVATAR-BUBBLE-01: 화자별 라인 아바타 + 꼬리 말풍선 ───────────────
            //  v1.7.2-BUBBLE-MODE-REGRESSION-FIX-01: 발음 강약·억양 카드(pronGuide)는 말풍선 모드에서도 카드로 보여 준다
            //  오른쪽 = 상대방(`듣는 중` + 한국어 번역 크게 + 원문 작게)
            //  왼쪽  = 나(`나 · 실시간` + 외국어 번역 크게 + 한글 발음 + 한국어 원문 작게)
            val rtlPolicy = com.balni.translator.shared.text.RtlPolicy
            val isMine = subtitle.mode == HudMode.MY_PRON
            val iso = badgeIso(subtitle.badge, fallback = "")
            // 뱃지 줄 — 기존 정보(지원·감지·긴급) 유지, 말풍선 위에 작게
            val badgeSize = 15f * scale
            val badgeText = buildString {
                if (subtitle.badge.isNotBlank()) append(subtitle.badge)
                if (subtitle.pages > 1) {
                    if (isNotEmpty()) append("  ")
                    append("${subtitle.page}/${subtitle.pages}")
                }
            }
            if (badgeText.isNotBlank()) {
                addMain(fitTextToWidth(badgeText, maxW, badgeSize), cursorY + badgeSize * 0.82f, badgeSize, bold = true, shade = HudShade.DIM)
                cursorY += badgeSize * 1.06f + 6f
            }
            val avatarSize = AVATAR_SIZE * scale
            val gap = AVATAR_GAP * scale
            val bpad = BUBBLE_PAD * scale
            val tailW = BUBBLE_TAIL_W * scale
            val tailH = BUBBLE_TAIL_H * scale
            val labelSize = BUBBLE_LABEL_SIZE * scale
            val bubbleLeft = if (isMine) pad + avatarSize + gap else pad
            val bubbleRight = if (isMine) width - pad else width - pad - avatarSize - gap
            val bubbleW = bubbleRight - bubbleLeft
            val innerW = (bubbleW - 2 * bpad).coerceAtLeast(40f)
            val labelH = labelSize * 1.15f
            // 화자 라벨 줄(말풍선 위) — 왼쪽: 듣는 중(파형) / 나 · 실시간, 오른쪽: 상대방 · 언어 / 언어
            val labelBaseline = cursorY + labelSize * 0.82f
            val leftLabel: String
            val rightLabel: String
            if (isMine) {
                leftLabel = "나 · 실시간"
                rightLabel = subtitle.langName.ifBlank { iso }
            } else {
                leftLabel = "듣는 중"
                rightLabel = "상대방" + when {
                    subtitle.langName.isNotBlank() -> " · ${subtitle.langName}"
                    iso.isNotBlank() -> " · $iso"
                    else -> ""
                }
            }
            val waveW = if (isMine) 0f else 30f * scale
            if (!isMine) {
                // 파형 막대 4개(라인 아이콘 근사) — 작은 채움 박스
                val heights = floatArrayOf(6f, 11f, 14f, 8f)
                var wx = bubbleLeft
                val waveTop = labelBaseline - labelSize * 0.82f + 2f * scale
                for (hgt in heights) {
                    val hh = hgt * scale
                    // v1.7: 채움 막대 → 1px 테두리 막대(저알파 녹색 채움 제거)
                    boxes.add(HudBox(wx, waveTop + (labelH - hh) / 2f - 2f * scale, 4f * scale, hh, HudShade.BRIGHT, 1f, filled = false))
                    wx += 6f * scale
                }
            }
            addMain(
                fitTextToWidth(leftLabel, bubbleW - 120f * scale, labelSize),
                labelBaseline, labelSize, bold = true, shade = HudShade.BRIGHT,
                x = bubbleLeft + waveW + (if (isMine) 0f else 4f * scale)
            )
            if (rightLabel.isNotBlank()) {
                addMain(
                    fitTextToWidth(rightLabel, 170f * scale, labelSize), labelBaseline, labelSize,
                    bold = false, shade = HudShade.NORMAL, align = HudAlign.RIGHT, x = bubbleRight, maxWidth = 170f * scale
                )
            }
            val bubbleTop = cursorY + labelH + 3f * scale
            val available = (contentLimit - bubbleTop).coerceAtLeast(48f)

            // 본문 — 상대(오른쪽): 한국어 번역 크게 + 원문 작게
            // v1.6-KO-TO-TARGET-PRONUNCIATION-01: 나(왼쪽)는 ① 내 말 한글 원문 → ② 상대 외국어 원문 → ③ 한글 발음 순서
            val mineSteps = isMine && subtitle.koSource.isNotBlank()
            val origTagText = "원문 · " + iso.ifBlank { subtitle.langName.ifBlank { "-" } }
            val smallTag = "원문 · " + (if (isMine) "KO" else iso.ifBlank { subtitle.langName.ifBlank { "-" } })
            val smallTagSize = 12f * scale
            val tagW = estimateWidth(smallTag, smallTagSize) + 8f * scale
            val smallMaxW = (innerW - tagW).coerceAtLeast(40f)
            // v1.7.2-BUBBLE-MODE-REGRESSION-FIX-01: fontSizeKey(작게/보통/크게) 말풍선 글자 크기 반영
            val keyBigFont = bubbleFontFor(subtitle.fontSize) * scale
            val keyMaxBig = bubbleMaxLinesFor(subtitle.fontSize)
            var bubbleH: Float
            var bigFont = keyBigFont
            var bLines: List<String> = emptyList()
            var mLines: List<String> = emptyList()
            var sLines: List<String> = emptyList()
            var rtlBig = false
            var rtlSmall = false
            var aFont = keyBigFont
            var aLines: List<String> = emptyList()
            var b2Lines: List<String> = emptyList()
            var cLines: List<String> = emptyList()
            val pronFont = BUBBLE_FONT_PRON * scale
            var pronFontUsed = pronFont
            var rtlKo = false
            var rtlOrig = false
            var koTagW = 0f
            var origTagW = 0f
            var pronTagW = 0f
            var koMaxW = innerW
            var origMaxW = innerW
            var pronMaxW = innerW
            var koLF = 1.22f
            var origLF = 1.22f
            var bigLF = 1.22f
            var smallLF = 1.22f
            if (mineSteps) {
                val koRaw = subtitle.koSource.replace("\n", " ").trim()
                val koSourceRaw = subtitle.koSource.trim()
                val foreign = subtitle.original.trim().ifBlank { subtitle.main.replace("\n", " ").trim() }
                val origRawText = subtitle.original.trim().ifBlank { subtitle.main.trim() }
                val mainFlat = subtitle.main.replace("\n", " ").trim()
                // v1.7.1-BUBBLE-PAGE-FIT-FIX-01: 페이지로 나뉜 발음 조각(subtitle.main)을 먼저 쓴다 —
                //  첫 페이지가 전체 발음(pronunciation)을 다시 받아 줄 수를 넘겨 잘리지 않게 한다.
                //  단, 옛 메시지처럼 main 이 발음과 무관한 값이면(접두사가 아니면) pronunciation 을 쓴다.
                val pronField = subtitle.pronunciation.trim()
                val mainNoSp = mainFlat.replace(" ", "")
                val pronNoSp = HangulPronunciation.normalize(pronField).replace(" ", "")
                val mainIsPronFragment = mainFlat.isNotBlank() && mainFlat != foreign && mainFlat != koRaw && when {
                    pronNoSp.isEmpty() -> true
                    mainNoSp.isEmpty() -> false
                    pronNoSp.startsWith(mainNoSp) -> true
                    else -> false
                }
                val pronRaw0 = when {
                    mainIsPronFragment -> subtitle.main.trim()   // 페이지 줄바꿈(\n) 보존 — 다시 줄바꿈하지 않는다
                    pronField.isNotBlank() && pronField != foreign -> pronField
                    else -> ""
                }
                // v1.8.7 ② `LIVE-HANGUL-PRON-NO-KANJI-AND-FIT-01`: 발음 줄은 표시 전 항상 순수 한글 필터(한자·가나·라틴·원문 0자)
                val pronRaw = PronHangulV187.pureHangul(pronRaw0)
                val tagSize = 12f * scale
                koTagW = estimateWidth("내 말 · KO", tagSize) + 8f * scale
                origTagW = estimateWidth(origTagText, tagSize) + 8f * scale
                pronTagW = estimateWidth("한글 발음", tagSize) + 8f * scale
                koMaxW = (innerW - koTagW).coerceAtLeast(60f)
                origMaxW = (innerW - origTagW).coerceAtLeast(60f)
                pronMaxW = (innerW - pronTagW).coerceAtLeast(60f)
                // v1.8.7 ②: 짧은 문장은 자동 글자 축소(하한 BUBBLE_FONT_PRON_MIN)로 1줄, 긴 문장은 어절 기준 균형 2줄
                val pronBaseLayout = PronHangulV187.layout(pronRaw, pronMaxW, pronFont, BUBBLE_FONT_PRON_MIN * scale)
                pronFontUsed = pronBaseLayout.fontPx
                val pronLayoutLines = pronBaseLayout.lines
                rtlKo = rtlPolicy.alignRight(koRaw, null)
                rtlOrig = rtlPolicy.alignRight(foreign, null)
                // v1.7-HUD-MINE-CARD-FIT-01: 잘린 줄은 마지막 줄 끝에 `…` 를 붙인다(원문이 잘린 채 조용히 사라지지 않게)
                fun cutLines(w: WrapResult, maxW: Float, font: Float): List<String> {
                    val out = w.lines.toMutableList()
                    if (out.isEmpty()) return listOf("")
                    if (w.truncated) out[out.size - 1] = fitTextToWidth(out[out.size - 1] + "…", maxW, font)
                    return out
                }
                fun wrapSteps(maxKo: Int, maxOrig: Int, maxPron: Int): Triple<List<String>, List<String>, List<String>> {
                    // v1.7.1: 폰이 실측 폭으로 나눈 페이지 줄(\n)은 그대로 쓰고, 없으면 같은 설정으로 줄바꿈한다
                    val aW = pageWrap(koSourceRaw, koMaxW, aFont, maxKo)
                    val a = cutLines(aW, koMaxW, aFont)
                    val b = if (origRawText.isBlank() || maxOrig <= 0) emptyList() else cutLines(pageWrap(origRawText, origMaxW, BUBBLE_FONT_MID * scale, maxOrig), origMaxW, BUBBLE_FONT_MID * scale)
                    val c = if (pronRaw.isBlank() || maxPron <= 0 || pronLayoutLines.isEmpty()) emptyList()
                    else pronLayoutLines.take(minOf(maxPron, 2)).map { ln ->
                        if (estimateWidth(ln, pronFontUsed) <= pronMaxW) ln else fitTextToWidth(ln, pronMaxW, pronFontUsed)
                    }
                    return Triple(a, b, c)
                }
                koLF = lineFactor(koSourceRaw)
                origLF = lineFactor(origRawText)
                fun stepsHeight(koFont: Float, nA: Int, nB: Int, nC: Int): Float {
                    var h = bpad + nA * koFont * koLF
                    if (nB > 0) h += 4f * scale + nB * BUBBLE_FONT_MID * scale * origLF
                    if (nC > 0) h += BUBBLE_DIVIDER_H * scale + nC * pronFontUsed * 1.22f
                    return h + bpad
                }
                var maxKo = if (subtitle.fontSize == "small") 4 else if (subtitle.fontSize == "large") 2 else 3
                var maxOrig = if (subtitle.fontSize == "small") 3 else 2
                var maxPron = if (subtitle.fontSize == "small") 5 else if (subtitle.fontSize == "large") 3 else 4
                var st = wrapSteps(maxKo, maxOrig, maxPron)
                aLines = st.first; b2Lines = st.second; cLines = st.third
                while (stepsHeight(aFont, aLines.size, b2Lines.size, cLines.size) > available && aFont > BUBBLE_FONT_BIG_MIN * scale + 0.01f) {
                    aFont = (aFont - 2f * scale).coerceAtLeast(BUBBLE_FONT_BIG_MIN * scale)
                    st = wrapSteps(maxKo, maxOrig, maxPron); aLines = st.first; b2Lines = st.second; cLines = st.third
                }
                while (stepsHeight(aFont, aLines.size, b2Lines.size, cLines.size) > available && maxPron > 1) {
                    maxPron--
                    st = wrapSteps(maxKo, maxOrig, maxPron); aLines = st.first; b2Lines = st.second; cLines = st.third
                }
                while (stepsHeight(aFont, aLines.size, b2Lines.size, cLines.size) > available && maxOrig > 1) {
                    maxOrig--
                    st = wrapSteps(maxKo, maxOrig, maxPron); aLines = st.first; b2Lines = st.second; cLines = st.third
                }
                while (stepsHeight(aFont, aLines.size, b2Lines.size, cLines.size) > available && maxKo > 1) {
                    maxKo--
                    st = wrapSteps(maxKo, maxOrig, maxPron); aLines = st.first; b2Lines = st.second; cLines = st.third
                }
                while (stepsHeight(aFont, aLines.size, b2Lines.size, cLines.size) > available && aLines.size > 1) {
                    st = wrapSteps(aLines.size - 1, maxOrig, maxPron); aLines = st.first; b2Lines = st.second; cLines = st.third
                }
                bubbleH = stepsHeight(aFont, aLines.size, b2Lines.size, cLines.size).coerceAtMost(available).coerceAtLeast(bpad * 2f + aFont)
            } else {
                val bigRaw: String
                val midRaw: String
                val smallRaw: String
                // v1.7.1: 줄바꿈(\n)을 보존한 페이지 원문 — 렌더러가 다시 줄바꿈하지 않게
                val bigPage: String
                val midPage: String
                if (isMine) {
                    val foreign = subtitle.original.trim().ifBlank { subtitle.main.replace("\n", " ").trim() }
                    val mainFlat = subtitle.main.replace("\n", " ").trim()
                    val pron = subtitle.pronunciation.trim().let {
                        if (it.isNotBlank() && it != foreign) it else if (mainFlat.isNotBlank() && mainFlat != foreign) mainFlat else ""
                    }.let { PronHangulV187.pureHangul(it) }
                    bigRaw = foreign
                    // v1.7-HUD-MINE-CARD-FIT-01: 레거시 분기 발음 중복 제거 — 큰 줄과 같은 발음은 다시 그리지 않는다
                    midRaw = if (pron.isNotBlank() && pron != foreign) pron else ""
                    smallRaw = subtitle.koSource.trim()
                    bigPage = subtitle.original.trim().ifBlank { subtitle.main.trim() }
                    midPage = midRaw
                } else {
                    bigRaw = subtitle.main.replace("\n", " ").trim()
                    midRaw = ""
                    smallRaw = subtitle.original.trim()
                    bigPage = subtitle.main.trim()
                    midPage = ""
                }
                rtlBig = rtlPolicy.alignRight(bigRaw, null)
                rtlSmall = rtlPolicy.alignRight(smallRaw, null)
                bigLF = lineFactor(bigRaw)
                smallLF = lineFactor(smallRaw)
                // 원문 태그 폭을 먼저 빼고 작은 줄을 줄바꿈한다(태그가 글자를 밀어 잘리지 않게)
                fun bubbleHeight(bigFont: Float, bN: Int, mN: Int, sN: Int): Float {
                    var h = bpad + bN * bigFont * bigLF
                    if (mN > 0) h += mN * BUBBLE_FONT_MID * scale * 1.22f + 4f * scale
                    if (sN > 0) h += BUBBLE_DIVIDER_H * scale + sN * BUBBLE_FONT_SMALL * scale * smallLF
                    return h + bpad
                }
                fun cutBig(w: WrapResult, font: Float, maxW: Float): List<String> {
                    val out = w.lines.toMutableList()
                    if (out.isEmpty()) return listOf("")
                    if (w.truncated) out[out.size - 1] = fitTextToWidth(out[out.size - 1] + "…", maxW, font)
                    return out
                }
                fun bubbleWrapped(bigFont: Float, maxBig: Int, maxSmall: Int): Triple<List<String>, List<String>, List<String>> {
                    val b = if (bigPage.isBlank()) emptyList() else cutBig(pageWrap(bigPage, innerW, bigFont, maxBig), bigFont, innerW)
                    val m = if (midPage.isBlank()) emptyList() else cutBig(pageWrap(midPage, innerW, BUBBLE_FONT_MID * scale, 2), BUBBLE_FONT_MID * scale, innerW)
                    // v1.7.2-OTHER-ORIG-PAGING-01: 상대 말 원문도 페이지로 나눠 온 `\n` 줄을 그대로 그린다
                    val s = if (smallRaw.isBlank() || maxSmall <= 0) emptyList() else cutBig(pageWrap(smallRaw, smallMaxW, BUBBLE_FONT_SMALL * scale, maxSmall), BUBBLE_FONT_SMALL * scale, smallMaxW)
                    return Triple(b, m, s)
                }
                var t = bubbleWrapped(bigFont, keyMaxBig, 2)
                bLines = t.first; mLines = t.second; sLines = t.third
                while (bubbleHeight(bigFont, bLines.size, mLines.size, sLines.size) > available && bigFont > BUBBLE_FONT_BIG_MIN * scale + 0.01f) {
                    bigFont = (bigFont - 2f * scale).coerceAtLeast(BUBBLE_FONT_BIG_MIN * scale)
                    t = bubbleWrapped(bigFont, keyMaxBig, 2); bLines = t.first; mLines = t.second; sLines = t.third
                }
                if (bubbleHeight(bigFont, bLines.size, mLines.size, sLines.size) > available) {
                    t = bubbleWrapped(bigFont, keyMaxBig, 1); bLines = t.first; mLines = t.second; sLines = t.third
                }
                if (bubbleHeight(bigFont, bLines.size, mLines.size, sLines.size) > available) {
                    t = bubbleWrapped(bigFont, keyMaxBig, 0); bLines = t.first; mLines = t.second; sLines = t.third
                }
                while (bubbleHeight(bigFont, bLines.size, mLines.size, sLines.size) > available && bLines.size > 1) {
                    t = bubbleWrapped(bigFont, bLines.size - 1, sLines.size); bLines = t.first; mLines = t.second; sLines = t.third
                }
                bubbleH = bubbleHeight(bigFont, bLines.size, mLines.size, sLines.size).coerceAtMost(available).coerceAtLeast(bpad * 2f + bigFont)
            }
            // 말풍선 · 꼬리 · 아바타
            val avatarCx = if (isMine) pad + avatarSize / 2f else width - pad - avatarSize / 2f
            val avatarCy = bubbleTop + avatarSize / 2f
            avatars.add(
                HudAvatar(
                    cx = avatarCx, cy = avatarCy, r = avatarSize / 2f - 1f,
                    side = if (isMine) "left" else "right", shade = HudShade.BRIGHT, strokeWidth = 1.8f * scale
                )
            )
            bubbles.add(
                HudBubble(
                    x = bubbleLeft, y = bubbleTop, w = bubbleW, h = bubbleH,
                    tailSide = if (isMine) "left" else "right",
                    tailY = (bubbleTop + 26f * scale).coerceIn(bubbleTop + tailH / 2f + 2f, bubbleTop + bubbleH - tailH / 2f - 2f),
                    tailW = tailW, tailH = tailH, corner = 14f * scale, shade = HudShade.BRIGHT, strokeWidth = 1.8f * scale
                )
            )
            // 본문 글자
            var y = bubbleTop + bpad
            if (mineSteps) {
                val tagSize = 12f * scale
                // ① 내 말 한글 원문 (표기 오류 수정) — 굵게
                for ((idx, line) in aLines.withIndex()) {
                    val base = y + aFont * 0.82f
                    if (rtlKo) {
                        addMain(
                            fitTextToWidth(line, koMaxW, aFont), base, aFont, bold = true, shade = HudShade.BRIGHT,
                            align = HudAlign.RIGHT, x = bubbleRight - bpad, maxWidth = koMaxW
                        )
                        if (idx == 0) addMain("내 말 · KO", base - (aFont - tagSize) * 0.55f, tagSize, false, HudShade.DIM, x = bubbleLeft + bpad, maxWidth = koTagW)
                    } else {
                        addMain(
                            fitTextToWidth(line, koMaxW, aFont), base, aFont, bold = true, shade = HudShade.BRIGHT,
                            x = bubbleLeft + bpad, maxWidth = koMaxW
                        )
                        if (idx == 0) addMain("내 말 · KO", base - (aFont - tagSize) * 0.55f, tagSize, false, HudShade.DIM, align = HudAlign.RIGHT, x = bubbleRight - bpad, maxWidth = koTagW)
                    }
                    y += aFont * koLF
                }
                // ② 상대 외국어 원문 — 보통 굵기
                if (b2Lines.isNotEmpty()) {
                    y += 4f * scale
                    val midFont = BUBBLE_FONT_MID * scale
                    for ((idx, line) in b2Lines.withIndex()) {
                        val base = y + midFont * 0.82f
                        if (rtlOrig) {
                            addMain(
                                fitTextToWidth(line, origMaxW, midFont), base, midFont, bold = false, shade = HudShade.NORMAL,
                                align = HudAlign.RIGHT, x = bubbleRight - bpad, maxWidth = origMaxW
                            )
                            if (idx == 0) addMain(origTagText, base - (midFont - tagSize) * 0.55f, tagSize, false, HudShade.DIM, x = bubbleLeft + bpad, maxWidth = origTagW)
                        } else {
                            addMain(
                                fitTextToWidth(line, origMaxW, midFont), base, midFont, bold = false, shade = HudShade.NORMAL,
                                x = bubbleLeft + bpad, maxWidth = origMaxW
                            )
                            if (idx == 0) addMain(origTagText, base - (midFont - tagSize) * 0.55f, tagSize, false, HudShade.DIM, align = HudAlign.RIGHT, x = bubbleRight - bpad, maxWidth = origTagW)
                        }
                        y += midFont * origLF
                    }
                }
                // ③ 상대 외국어 발음 한글 표기 — 굵게
                if (cLines.isNotEmpty()) {
                    val divY = y + BUBBLE_DIVIDER_H * scale * 0.45f
                    rules.add(HudRule(bubbleLeft + bpad, divY, bubbleRight - bpad, divY, HudShade.DIM, 1f))
                    y += BUBBLE_DIVIDER_H * scale
                    for ((idx, line) in cLines.withIndex()) {
                        val base = y + pronFontUsed * 0.82f
                        addMain(
                            fitTextToWidth(line, pronMaxW, pronFontUsed), base, pronFontUsed, bold = true, shade = HudShade.BRIGHT,
                            x = bubbleLeft + bpad, maxWidth = pronMaxW
                        )
                        if (idx == 0) addMain("한글 발음", base - (pronFontUsed - tagSize) * 0.55f, tagSize, false, HudShade.DIM, align = HudAlign.RIGHT, x = bubbleRight - bpad, maxWidth = pronTagW)
                        y += pronFontUsed * 1.22f
                    }
                }
            } else {
                val bigLH = bigFont * bigLF
                for (line in bLines) {
                    val base = y + bigFont * 0.82f
                    addMain(
                        text = fitTextToWidth(line, innerW, bigFont), baseline = base, sizePx = bigFont,
                        bold = true, shade = HudShade.BRIGHT, align = if (rtlBig) HudAlign.RIGHT else HudAlign.LEFT,
                        x = if (rtlBig) bubbleRight - bpad else bubbleLeft + bpad, maxWidth = innerW
                    )
                    y += bigLH
                }
                if (mLines.isNotEmpty()) {
                    y += 2f * scale
                    val midFont = BUBBLE_FONT_MID * scale
                    for (line in mLines) {
                        addMain(
                            text = fitTextToWidth(line, innerW, midFont), baseline = y + midFont * 0.82f, sizePx = midFont,
                            bold = false, shade = HudShade.NORMAL, x = bubbleLeft + bpad, maxWidth = innerW
                        )
                        y += midFont * 1.22f
                    }
                }
                if (sLines.isNotEmpty()) {
                    val divY = y + BUBBLE_DIVIDER_H * scale * 0.45f
                    rules.add(HudRule(bubbleLeft + bpad, divY, bubbleRight - bpad, divY, HudShade.DIM, 1f))
                    y += BUBBLE_DIVIDER_H * scale
                    val smallFont = BUBBLE_FONT_SMALL * scale
                    val tagSize = smallTagSize
                    val tag = smallTag
                    for ((idx, line) in sLines.withIndex()) {
                        val base = y + smallFont * 0.82f
                        if (rtlSmall) {
                            addMain(
                                text = fitTextToWidth(line, smallMaxW, smallFont), baseline = base, sizePx = smallFont,
                                bold = false, shade = HudShade.NORMAL, align = HudAlign.RIGHT,
                                x = bubbleRight - bpad, maxWidth = smallMaxW
                            )
                            if (idx == 0) addMain(tag, base - (smallFont - tagSize) * 0.6f, tagSize, false, HudShade.DIM, x = bubbleLeft + bpad, maxWidth = tagW)
                        } else {
                            addMain(
                                text = fitTextToWidth(line, smallMaxW, smallFont), baseline = base, sizePx = smallFont,
                                bold = false, shade = HudShade.NORMAL, x = bubbleLeft + bpad, maxWidth = smallMaxW
                            )
                            if (idx == 0) addMain(tag, base - (smallFont - tagSize) * 0.6f, tagSize, false, HudShade.DIM, align = HudAlign.RIGHT, x = bubbleRight - bpad, maxWidth = tagW)
                        }
                        y += smallFont * smallLF
                    }
                }
            }
            // 상태 메모(읽는 중 · 마이크 꺼짐 등) — 말풍선 아래, 남는 자리만
            val noteSizeB = NOTE_SIZE_BASE * scale
            val noteTextB = when {
                subtitle.state.isNotBlank() -> subtitle.state
                subtitle.mode == HudMode.MY_PRON -> "읽는 동안 마이크 꺼짐 · 안경 1탭 = 재개"
                else -> ""
            }
            if (noteTextB.isNotBlank()) {
                val nb = bubbleTop + bubbleH + 6f * scale + noteSizeB * 0.82f
                if (nb + noteSizeB * 0.24f <= contentLimit) {
                    addMain(fitTextToWidth(noteTextB, maxW, noteSizeB), nb, noteSizeB, bold = false, shade = HudShade.DIM)
                }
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
                    return if (guide.isChinese && s.tone in 1..6) s.arrow + s.tone.toString() else s.arrow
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
                                // v1.7: 강약 막대도 채움 없이 1px 테두리만
                                boxes.add(HudBox(x + 2f, rowTop + barTopExtra + 2f, (colW - 4f).coerceAtLeast(4f), 5f, shade, 1f, filled = false))
                            }
                            if (guide.isChinese && s.annotated && s.tone in 1..6) {
                                val cx = x + colW / 2f
                                val cy = rowTop + barTopExtra + 3f + (6 - s.tone) / 5f * 10f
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
                val mainLF = lineFactor(subtitle.main)
                val lineHeight = fontSize * mainLF
                val maxLines = maxLinesFor(subtitle)
                // v1.7.2-LEGACY-NONBUBBLE-CLEAN-01: `\n` 페이지 줄 보존(pageWrap) + RTL 정렬 적용
                val wrapped = pageWrap(subtitle.main, maxW, fontSize, maxLines)
                var lines = wrapped.lines
                if (lines.isEmpty()) lines = listOf("")
                var baseline = cursorY + fontSize * 0.82f
                val rtlMain = com.balni.translator.shared.text.RtlPolicy.alignRight(subtitle.main, null)
                for (line in lines) {
                    if (baseline + fontSize * 0.24f > contentLimit) break
                    addMain(
                        fitTextToWidth(line, maxW, fontSize), baseline, fontSize, bold = true, shade = HudShade.BRIGHT,
                        align = if (rtlMain) HudAlign.RIGHT else HudAlign.LEFT, x = if (rtlMain) width - pad else pad, maxWidth = maxW
                    )
                    baseline += lineHeight
                }
                var lastBottom = baseline - lineHeight + fontSize * 0.24f

                // 원문(작게) — 상대 말 원문 또는 내 말의 현지어 원문
                if (subtitle.original.isNotBlank()) {
                    val origSize = ORIGINAL_SIZE_BASE * scale
                    val origLF = lineFactor(subtitle.original)
                    val wrappedOrig = pageWrap(subtitle.original, maxW, origSize, 2)
                    var origBaseline = lastBottom + 8f + origSize * 0.82f
                    val rtlOrig = com.balni.translator.shared.text.RtlPolicy.alignRight(subtitle.original, null)
                    for (line in wrappedOrig.lines) {
                        if (origBaseline - origSize * 0.82f + origSize * 1.06f > contentLimit) break
                        addMain(
                            fitTextToWidth(line, maxW, origSize), origBaseline, origSize, bold = false, shade = HudShade.NORMAL,
                            align = if (rtlOrig) HudAlign.RIGHT else HudAlign.LEFT, x = if (rtlOrig) width - pad else pad, maxWidth = maxW
                        )
                        lastBottom = origBaseline + origSize * 0.24f
                        origBaseline += origSize * origLF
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
        if (subtitle != null && noticeBaseline > 0f && effNotice.isNotBlank()) {
            addMain(fitTextToWidth(effNotice, maxW, noticeSize), noticeBaseline, noticeSize, bold = true, shade = HudShade.NORMAL)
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
            val speakerBtn = REPLY_SPEAKER_BTN * scale
            val speakerX = width - pad - speakerBtn
            // v1.7.2-RTL-REPLY-STRIP-ALIGN-01: 답장 외국어 줄이 RTL 이면 오른쪽 정렬(스피커 버튼 왼쪽까지)
            fun addReply(text: String, baseline: Float, size: Float, bold: Boolean, shade: HudShade) {
                val rtl = com.balni.translator.shared.text.RtlPolicy.alignRight(text, null)
                addMain(
                    fitTextToWidth(text, replyRowMaxW, size), baseline, size, bold = bold, shade = shade,
                    align = if (rtl) HudAlign.RIGHT else HudAlign.LEFT,
                    x = if (rtl) speakerX - 4f else pad, maxWidth = replyRowMaxW
                )
            }
            for (i in 0 until replyCount) {
                val row = replyOpts[i]
                val isCustom = row.isCustom
                val sel = i == selected && picked < 0
                val isPicked = i == picked
                val shadeMain = if (sel || isPicked) HudShade.BRIGHT else HudShade.NORMAL
                val itemTop = y
                if (isCustom) {
                    val label = if (isPicked) "[직접 말하기] ✓ 완료" else "[직접 말하기]"
                    addMain(fitTextToWidth(label, replyRowMaxW, labelSize), y + labelSize * 0.82f, labelSize, bold = true, shade = if (isPicked) HudShade.BRIGHT else HudShade.NORMAL, maxWidth = replyRowMaxW)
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
                    addReply(prefix + ko, y + origSize * 0.82f, origSize, sel || isPicked, shadeMain)
                    y += origSize * 1.06f + pad1
                    val foreign = row.text.trim()
                    if (foreign.isNotBlank()) {
                        addReply(foreign, y + pronSize * 0.82f, pronSize, sel || isPicked, shadeMain)
                    }
                    y += pronSize * 1.06f + pad2
                    val pron = HangulPronunciation.normalize(row.pronunciation)
                    if (pron.isNotBlank()) {
                        addReply(pron, y + meanSize * 0.82f, meanSize, false, if (sel || isPicked) HudShade.NORMAL else HudShade.DIM)
                    }
                    y += meanSize * 1.06f
                } else {
                    // v1.5-REPLY-WRAP-01: 남는 예산이 있으면 외국어 원문을 2줄까지 보여 준다
                    val origFull = prefix + row.text.trim()
                    val origLines = if (replyExtraLines.getOrElse(i) { 0 } > 0) {
                        TextCut.wrap(origFull, replyRowMaxW, origSize, 2, "th").lines.ifEmpty { listOf(origFull) }
                    } else listOf(fitTextToWidth(origFull, replyRowMaxW, origSize))
                    for (ln in origLines) {
                        val cut = if (ln == origLines.last()) ln else ln
                        addReply(cut, y + origSize * 0.82f, origSize, sel || isPicked, shadeMain)
                        y += origSize * 1.06f
                    }
                    y += pad1
                    val pron = HangulPronunciation.normalize(row.pronunciation)
                    if (pron.isNotBlank()) {
                        addReply(pron, y + pronSize * 0.82f, pronSize, sel || isPicked, shadeMain)
                    }
                    y += pronSize * 1.06f + pad2
                    val meaning = row.meaningKo.trim()
                    if (meaning.isNotBlank()) {
                        addReply("→ $meaning", y + meanSize * 0.82f, meanSize, false, if (sel || isPicked) HudShade.NORMAL else HudShade.DIM)
                    }
                    y += meanSize * 1.06f
                }
                // v1.6-REPLY-SPEAKER-TTS-01: 항목마다 스피커 버튼 — 누르면 현지어 답변 TTS + 상대 차례 전환
                val itemBottom = y
                buttons.add(
                    HudButton(
                        x = speakerX, y = ((itemTop + itemBottom) / 2f - speakerBtn / 2f).coerceAtLeast(itemTop),
                        w = speakerBtn, h = speakerBtn, icon = HudButton.ICON_SPEAKER, index = i,
                        shade = if (sel || isPicked) HudShade.BRIGHT else HudShade.NORMAL, strokeWidth = 1.6f * scale
                    )
                )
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
            // v1.7.2-RTL-REPLY-STRIP-ALIGN-01: 하단 스트립 RTL 정렬 보강
            val rtlStrip = com.balni.translator.shared.text.RtlPolicy.alignRight(fitted, null)
            addBottom(
                fitted, stripCursor + stripSize * 0.82f, stripSize, bold = true, shade = HudShade.BRIGHT, maxWidth = statusMaxW,
                align = if (rtlStrip) HudAlign.RIGHT else HudAlign.LEFT, x = if (rtlStrip) width - pad else pad
            )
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
            replyCount > 0 && replyHasCustom -> "발음을 말하면 완료 · 스피커: 듣기 · 1탭: 화자 전환"
            replyCount > 0 -> "발음을 말하면 선택 · 스피커: 듣기 · 1탭: 화자 전환"
            else -> "1탭: 나↔상대 전환 · 두 번 탭: 종료"
        }
        addBottom(fitTextToWidth(hint, maxW, hintSize), (stripCursor + hintSize * 0.82f).coerceAtMost(height - pad - hintSize * 0.2f), hintSize, bold = false, shade = HudShade.DIM)

        if (closingMessage.isNotBlank()) {
            // 종료 안내는 화면 가운데에 잠깐 덮어 보여 준다
            texts.clear()
            rules.clear()
            boxes.clear()
            avatars.clear()
            bubbles.clear()
            buttons.clear()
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
        val finalAvatars = if (nightMode) avatars.map { it.copy(shade = it.shade.night()) } else avatars
        val finalBubbles = if (nightMode) bubbles.map { it.copy(shade = it.shade.night()) } else bubbles
        val finalButtons = if (nightMode) buttons.map { it.copy(shade = it.shade.night()) } else buttons

        return HudFrame(
            width = width,
            height = height,
            mainRegionBottom = mainBottom,
            bottomStripTop = stripTop,
            texts = finalTexts,
            rules = finalRules,
            boxes = finalBoxes,
            avatars = finalAvatars,
            bubbles = finalBubbles,
            buttons = finalButtons
        )
    }
}
