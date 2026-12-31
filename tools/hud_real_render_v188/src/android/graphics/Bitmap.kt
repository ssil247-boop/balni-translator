package android.graphics

/** v1.8.7 렌더 하네스 스텁 — HudView 의 진단 모드 `drawBlackBitmapOverlay` 를 컴파일·실행하기 위한 최소 Bitmap. */
class Bitmap private constructor(val color: Int) {
    enum class Config { ARGB_8888 }

    companion object {
        fun createBitmap(colors: IntArray, width: Int, height: Int, config: Config): Bitmap =
            Bitmap(colors.firstOrNull() ?: 0)
    }
}
