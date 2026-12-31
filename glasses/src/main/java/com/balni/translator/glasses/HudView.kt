package com.balni.translator.glasses

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import com.balni.translator.shared.hud.HudAlign
import com.balni.translator.shared.hud.HudFrame
import com.balni.translator.shared.hud.HudLayoutEngine
import com.balni.translator.shared.hud.HudShade
import com.balni.translator.shared.v184.HudPeriodicRedrawPolicy
import com.balni.translator.shared.v187.HudDiagV187

/**
 * 로키드 안경 HUD — **순수 검정(#000000) 바탕** 에 **#00FF66 단색 녹색** 계열 3단계(BRIGHT/NORMAL/DIM) 글자·아이콘·테두리만.
 * (v1.7.3-HUD-FORCE-PURE-BLACK-01: v1.7 에서 바꾼 투명 바탕을 원복 — 단색 녹색 MicroLED 안경에서 RGB #000000(LED OFF)이 사람 눈에
 *  완전 투명하게 보이는 반면, Android Color.TRANSPARENT 는 OS/합성 레이어가 비쳐 옅은 녹색 잔광을 만들었다.)
 * 좌표는 [HudLayoutEngine] 이 계산한 값을 그대로 그린다(폰 미리보기와 동일한 배치).
 *
 *  · 상단/중앙: 상대 말 한국어 번역 또는 내가 읽을 현지어 한글 발음 (30px 3줄 / 긴급 24px 3줄)
 *  · 하단 스트립: 숫자·금액·시간·게이트 + 연결/마이크/턴/잠금 상태 + 배터리 박스
 *  · 터치: 한 번 탭 = 재개·다음 페이지·스트립 확인, 길게 누르기 = 상대 말 듣기(인터럽트), 두 번 탭 = 종료
 */
class HudView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var state: HudState = HudState()
        set(value) {
            // v1.3: 같은 상태가 다시 오면 다시 그리지 않는다(중복 invalidate 정리)
            if (field == value) return
            field = value
            frameCache = null
            frameCacheKey = null
            invalidate()
        }

    // v1.7.2-STREAM-PARTIAL-THROTTLE-OPT-01: onDraw 프레임 캐시 — 상태·크기가 같으면 레이아웃을 다시 계산하지 않는다
    private var frameCache: HudFrame? = null
    private var frameCacheKey: Triple<Int, Int, HudState>? = null

    /**
     * v1.8.4 `GLASSES-PERIODIC-REDRAW-01`: 안경 배경 지글지글 잔상 대비 — Balni 내비와 남은 마지막 동작 차이인
     * 주기적 화면 갱신. 화면에 붙어 있고(`attachedToWindow`) 잠들지 않았을 때(`periodicRedrawAllowed`)만
     * [HudPeriodicRedrawPolicy.INTERVAL_MS](700ms) 마다 `postInvalidate()` 한다.
     */
    @Volatile var periodicRedrawAllowed: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            if (value) schedulePeriodicRedraw() else removeCallbacks(periodicRedraw)
        }
    @Volatile private var attachedToWindow = false
    private val periodicRedraw = object : Runnable {
        override fun run() {
            if (!HudPeriodicRedrawPolicy.shouldRedraw(attachedToWindow, periodicRedrawAllowed)) return
            postInvalidate()
            postDelayed(this, HudPeriodicRedrawPolicy.nextDelayMs())
        }
    }

    private fun schedulePeriodicRedraw() {
        removeCallbacks(periodicRedraw)
        if (HudPeriodicRedrawPolicy.shouldRedraw(attachedToWindow, periodicRedrawAllowed)) {
            postDelayed(periodicRedraw, HudPeriodicRedrawPolicy.nextDelayMs())
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attachedToWindow = true
        schedulePeriodicRedraw()
    }

    override fun onDetachedFromWindow() {
        attachedToWindow = false
        removeCallbacks(periodicRedraw)
        super.onDetachedFromWindow()
    }

    /** v1.6: 1탭 — 좌표를 넘긴다(답장 스피커 버튼 히트 테스트용) */
    var onSingleTap: ((Float, Float) -> Unit)? = null
    var onLongPress: (() -> Unit)? = null
    var onDoubleTap: (() -> Unit)? = null

    private val paints = HashMap<HudShade, Paint>()
    private val boldPaints = HashMap<HudShade, Paint>()
    private val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = HudShade.DIM.argb
        strokeWidth = 1f
        style = Paint.Style.STROKE
    }
    /**
     * v1.8 #16: Balni 내비와 동일한 바탕 채우기 — FILL #000000 paint 로 drawRect(0,0,w,h).
     * v1.8.5 `GLASSES-GREEN-NOISE-NEXT-CHECK-01` (D3): v1.8.2 에서 얹은 `PorterDuff.Mode.SRC` · `isDither=false` · `isAntiAlias=false`
     * 를 **원복**했다 — 내비는 평범한 `Paint().apply { color = BLACK; style = FILL }` 를 쓰고, SRC xfermode 는 글자 획(alpha<255)과 섞일 때
     * 내비와 다른 불렌딩 경로를 탄다(옅은 녹색 지글지글 후보 H2).
     */
    private val bgPaint = Paint().apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }
    /** v1.8.7 ④: 안경 진단 모드 — 진단 줄 텍스트(HudActivity 가 실제 창·뷰 런타임 값으로 채운다) */
    @Volatile var diagLine: String = ""
    private var blackBitmap: Bitmap? = null
    private val diagDst = RectF()
    private val boxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val boxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    // v1.5-AVATAR-BUBBLE-01: 꼬리 말풍선 둥근 테두리 · 삼각 꼬리 · 라인 사람 아이콘
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val avatarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tailPath = Path()
    private val avatarRect = RectF()

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        // v1.2 P0-04: DOWN 을 소비해야 ViewGroup 이 UP/MOVE 를 뷰로 전달한다
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            onSingleTap?.invoke(e.x, e.y)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            onLongPress?.invoke()
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            onDoubleTap?.invoke()
            return true
        }
    })

    private fun paintFor(shade: HudShade, bold: Boolean): Paint {
        val map = if (bold) boldPaints else paints
        return map.getOrPut(shade) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = shade.argb
                typeface = if (bold) Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) else Typeface.MONOSPACE
                textSize = 24f
                // v1.2: 밑줄 제거 — 도파관 하단 획 번짐 방지
                isUnderlineText = false
            }
        }
    }

    /** 현재 상태로 HUD 프레임을 만든다 — 미리보기·테스트와 같은 계산 */
    fun buildFrame(width: Int, height: Int): HudFrame {
        val key = Triple(width, height, state)
        frameCacheKey?.let { if (it == key) frameCache?.let { f -> return f } }
        val frame = buildFrameUncached(width, height)
        frameCacheKey = key
        frameCache = frame
        return frame
    }

    private fun buildFrameUncached(width: Int, height: Int): HudFrame {
        val turn = state.subtitle?.turn ?: state.status?.turn ?: "other"
        val micLabel = state.subtitle?.mic ?: "폰"
        return HudLayoutEngine.build(
            subtitle = state.subtitle,
            status = state.effectiveStatus(),
            notice = state.noticeForHud(),
            connected = state.btConnected,
            batteryPercent = state.batteryPercent,
            micLabel = micLabel,
            stripText = state.stripForHud(),
            closingMessage = state.closingMessage,
            replies = state.replyOptions(),
            replySelected = state.replySelected,
            replyPicked = state.replyPicked(),
            nightMode = state.nightModeForHud(),
            toneLabel = state.status?.tone.orEmpty(),
            autoContinue = state.status?.autoContinue == true,
            earbudTts = state.status?.earbudTts == true,
            ecoMode = state.ecoModeForHud(),
            avatarBubble = state.avatarBubbleForHud(),
            countdownSec = state.countdownForHud(),
            versionLabel = state.appVersionLabel
        )
    }

    /** v1.6-REPLY-SPEAKER-TTS-01: 탭한 화면 좌표가 답장 항목 스피커 버튼 안이면 그 항목 index, 아니면 -1 */
    fun hitTestSpeaker(viewX: Float, viewY: Float, margin: Float = 8f): Int {
        if (width <= 0 || height <= 0) return -1
        val frame = buildFrame(width, height)
        if (frame.buttons.isEmpty()) return -1
        val sx = width.toFloat() / frame.width
        val sy = height.toFloat() / frame.height
        val fx = viewX / sx
        val fy = viewY / sy
        for (b in frame.buttons) {
            if (b.contains(fx, fy, margin)) return b.index
        }
        return -1
    }

    override fun onDraw(canvas: Canvas) {
        // v1.8.1 `GLASSES-SIGNAL-NOISE-PARITY-01`: Balni 내비(rokid-maps) HudView 와 1:1 동일 순서 —
        //  `super.onDraw(canvas)` 먼저 → FILL #000000 bgPaint 로 화면 전체 drawRect.
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        // v1.8.7 ④ GLASSES-GREEN-RECT-DEEP-DIFF-01: 원인 비교용 진단 모드(기본 off — 평소 동작 0 변경)
        val diag = HudDiagV187.normalize(state.diagModeForHud())
        if (HudDiagV187.useBlackBitmap(diag)) drawBlackBitmapOverlay(canvas)
        if (HudDiagV187.useDensePattern(diag)) drawDensePatternOverlay(canvas)
        val frame = buildFrame(width, height)
        val sx = if (frame.width > 0) width.toFloat() / frame.width else 1f
        val sy = if (frame.height > 0) height.toFloat() / frame.height else 1f
        canvas.save()
        canvas.scale(sx, sy)

        for (r in frame.rules) {
            rulePaint.color = r.shade.argb
            rulePaint.strokeWidth = r.strokeWidth
            canvas.drawLine(r.x1, r.y1, r.x2, r.y2, rulePaint)
        }
        for (b in frame.boxes) {
            val paint = if (b.filled) boxFillPaint else boxStrokePaint
            paint.color = b.shade.argb
            if (!b.filled) paint.strokeWidth = b.strokeWidth
            canvas.drawRect(b.x, b.y, b.x + b.w, b.y + b.h, paint)
        }
        // v1.5-AVATAR-BUBBLE-01: 말풍선(둥근 사각형 테두리 + 삼각 꼬리) → 아바타(머리 원 + 어깨 호)
        for (b in frame.bubbles) {
            bubblePaint.color = b.shade.argb
            bubblePaint.strokeWidth = b.strokeWidth
            canvas.drawRoundRect(b.x, b.y, b.x + b.w, b.y + b.h, b.corner, b.corner, bubblePaint)
            tailPaint.color = b.shade.argb
            tailPath.reset()
            if (b.tailSide == "right") {
                val bx = b.x + b.w
                tailPath.moveTo(bx - 0.5f, b.tailY - b.tailH / 2f)
                tailPath.lineTo(bx + b.tailW, b.tailY)
                tailPath.lineTo(bx - 0.5f, b.tailY + b.tailH / 2f)
            } else {
                val bx = b.x
                tailPath.moveTo(bx + 0.5f, b.tailY - b.tailH / 2f)
                tailPath.lineTo(bx - b.tailW, b.tailY)
                tailPath.lineTo(bx + 0.5f, b.tailY + b.tailH / 2f)
            }
            tailPath.close()
            canvas.drawPath(tailPath, tailPaint)
        }
        for (a in frame.avatars) {
            avatarPaint.color = a.shade.argb
            avatarPaint.strokeWidth = a.strokeWidth
            canvas.drawCircle(a.cx, a.cy - a.r * 0.26f, a.r * 0.32f, avatarPaint)
            avatarRect.set(a.cx - a.r * 0.72f, a.cy + a.r * 0.42f - a.r * 0.62f, a.cx + a.r * 0.72f, a.cy + a.r * 0.42f + a.r * 0.62f)
            canvas.drawArc(avatarRect, 196f, 148f, false, avatarPaint)
        }
        for (t in frame.texts) {
            val paint = paintFor(t.shade, t.bold)
            paint.textSize = t.sizePx
            paint.textAlign = when (t.align) {
                HudAlign.LEFT -> Paint.Align.LEFT
                HudAlign.CENTER -> Paint.Align.CENTER
                HudAlign.RIGHT -> Paint.Align.RIGHT
            }
            canvas.drawText(t.text, t.x, t.baseline, paint)
        }
        // v1.6-REPLY-SPEAKER-TTS-01: 답장 항목 스피커 아이콘(상자 + 원뿔 + 소리 파형 호)
        for (btn in frame.buttons) {
            bubblePaint.color = btn.shade.argb
            bubblePaint.strokeWidth = btn.strokeWidth
            tailPaint.color = btn.shade.argb
            val cx = btn.x + btn.w * 0.30f
            val cy = btn.y + btn.h * 0.5f
            val bw = btn.w * 0.18f
            val bh = btn.h * 0.28f
            canvas.drawRect(cx - bw, cy - bh / 2f, cx, cy + bh / 2f, bubblePaint)
            tailPath.reset()
            tailPath.moveTo(cx, cy - bh / 2f)
            tailPath.lineTo(cx + btn.w * 0.22f, cy - btn.h * 0.34f)
            tailPath.lineTo(cx + btn.w * 0.22f, cy + btn.h * 0.34f)
            tailPath.lineTo(cx, cy + bh / 2f)
            tailPath.close()
            canvas.drawPath(tailPath, tailPaint)
            avatarRect.set(cx + btn.w * 0.20f, cy - btn.h * 0.30f, cx + btn.w * 0.62f, cy + btn.h * 0.30f)
            canvas.drawArc(avatarRect, -55f, 110f, false, bubblePaint)
        }
        // v1.8.7 ④: 진단 줄 — 실제 창 밝기·flags·layerType·format·HW 값을 화면 위에 작게
        if (HudDiagV187.showInfo(diag) && diagLine.isNotBlank()) {
            val dp = paintFor(HudShade.DIM, false)
            dp.textSize = 11f
            dp.textAlign = Paint.Align.LEFT
            canvas.drawText(fitDiagLine(diagLine), 6f, 12f, dp)
        }
        canvas.restore()
    }

    /** v1.8.7 ④ D14 A/B: Balni 내비의 타일 drawBitmap 경로처럼 검정 1×1 비트맵을 화면 전체에 먼저 그린다 */
    private fun drawBlackBitmapOverlay(canvas: Canvas) {
        try {
            val bmp = blackBitmap ?: Bitmap.createBitmap(intArrayOf(Color.BLACK), 1, 1, Bitmap.Config.ARGB_8888)
                .also { blackBitmap = it }
            diagDst.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawBitmap(bmp, null, diagDst, null)
        } catch (_: Throwable) {}
    }

    /** v1.8.7 ④ D16 A/B: 화면 45% 를 밝은 녹색 바로 채우는 콘텐츠 밀도 패턴 */
    private fun drawDensePatternOverlay(canvas: Canvas) {
        try {
            boxFillPaint.color = HudShade.NORMAL.argb
            val w = width.toFloat()
            val h = height.toFloat()
            var y = h * 0.50f
            var i = 0
            while (y + 28f <= h - 12f && i < 12) {
                canvas.drawRect(14f, y, w - 14f, y + 28f, boxFillPaint)
                y += 36f; i++
            }
        } catch (_: Throwable) {}
    }

    private fun fitDiagLine(text: String): String {
        if (text.length <= 58) return text
        return text.substring(0, 57) + "…"
    }

    init {
        // v1.2 P0-04: clickable 뷰로 등록해 터치 DOWN 을 확실히 소비한다
        isClickable = true
        // v1.8 #16: 내비 HudView 와 동일 — 뷰 배경은 onDraw 의 bgPaint drawRect 로만 채운다(별도 setBackgroundColor 없음).
    }

    override fun onTouchEvent(event: MotionEvent): Boolean =
        gestureDetector.onTouchEvent(event) || super.onTouchEvent(event)
}
