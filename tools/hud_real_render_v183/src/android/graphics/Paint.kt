package android.graphics

class Paint {
    var color: Int = 0
    var strokeWidth: Float = 0f
    var style: Style = Style.FILL
    var typeface: Typeface? = null
    var textSize: Float = 12f
    var textAlign: Align = Align.LEFT
    var isUnderlineText: Boolean = false
    var isAntiAlias: Boolean = true
    var isDither: Boolean = false
    var xfermode: Any? = null

    enum class Style { FILL, STROKE }
    enum class Align { LEFT, CENTER, RIGHT }

    constructor()

    constructor(flags: Int) {
        isAntiAlias = (flags and ANTI_ALIAS_FLAG) != 0
    }

    companion object {
        const val ANTI_ALIAS_FLAG: Int = 0x01
    }
}
