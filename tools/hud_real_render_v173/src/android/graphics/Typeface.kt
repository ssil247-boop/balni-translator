package android.graphics

class Typeface {
    var bold: Boolean = false

    companion object {
        val MONOSPACE: Typeface = Typeface()
        const val BOLD: Int = 1
        const val NORMAL: Int = 0

        fun create(family: Typeface?, style: Int): Typeface =
            Typeface().also { it.bold = (style and BOLD) != 0 }
    }
}
