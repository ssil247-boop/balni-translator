package android.graphics

class RectF {
    var left: Float = 0f
    var top: Float = 0f
    var right: Float = 0f
    var bottom: Float = 0f

    constructor()

    constructor(l: Float, t: Float, r: Float, b: Float) { set(l, t, r, b) }

    fun set(l: Float, t: Float, r: Float, b: Float) {
        left = l
        top = t
        right = r
        bottom = b
    }
}
