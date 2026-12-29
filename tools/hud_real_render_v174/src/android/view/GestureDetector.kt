package android.view

import android.content.Context

class GestureDetector(context: Context?, listener: SimpleOnGestureListener) {

    open class SimpleOnGestureListener {
        open fun onDown(e: MotionEvent): Boolean = false
        open fun onSingleTapConfirmed(e: MotionEvent): Boolean = false
        open fun onLongPress(e: MotionEvent) {}
        open fun onDoubleTap(e: MotionEvent): Boolean = false
    }

    fun onTouchEvent(event: MotionEvent): Boolean = false
}
