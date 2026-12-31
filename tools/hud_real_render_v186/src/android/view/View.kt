package android.view

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet

open class View(
    val context: Context?,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) {
    var isClickable: Boolean = false
    private var bgColorValue: Int = 0
    var renderWidth: Int = 480
    var renderHeight: Int = 640
    val width: Int get() = renderWidth
    val height: Int get() = renderHeight

    fun setBackgroundColor(color: Int) { bgColorValue = color }
    fun invalidate() {}

    // v1.8.4 `GLASSES-PERIODIC-REDRAW-01` 스텁 — HudView 주기 갱신 수명주기 메서드
    fun postInvalidate() {}
    fun postDelayed(action: Runnable, delayMillis: Long): Boolean = true
    fun removeCallbacks(action: Runnable) {}
    open fun onAttachedToWindow() {}
    open fun onDetachedFromWindow() {}

    protected open fun onDraw(canvas: Canvas) {}
    open fun onTouchEvent(event: MotionEvent): Boolean = false

    /** 실제 View.draw 흐름 모사 — 뷰 바탕(backgroundColor)을 채운 뒤 onDraw(canvas) 호출 */
    fun draw(canvas: Canvas) {
        if ((bgColorValue ushr 24) != 0) canvas.drawColor(bgColorValue)
        onDraw(canvas)
    }
}
