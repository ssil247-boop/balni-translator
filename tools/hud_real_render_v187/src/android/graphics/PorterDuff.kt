package android.graphics

/** v1.8.2 렌더 하네스용 스텁 — HudView.bgPaint 의 PorterDuffXfermode(PorterDuff.Mode.SRC) 를 컴파일하기 위한 최소 타입 */
class PorterDuff {
    enum class Mode { SRC, SRC_OVER, CLEAR, DST }
}

class PorterDuffXfermode(val mode: PorterDuff.Mode) {
    override fun toString(): String = "PorterDuffXfermode($mode)"
}
