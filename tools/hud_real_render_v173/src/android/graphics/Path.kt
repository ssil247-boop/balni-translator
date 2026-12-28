package android.graphics

class Path {
    sealed class Op {
        class Move(val x: Float, val y: Float) : Op()
        class Line(val x: Float, val y: Float) : Op()
        object Close : Op()
    }

    internal val ops = ArrayList<Op>()

    fun reset() { ops.clear() }
    fun moveTo(x: Float, y: Float) { ops.add(Op.Move(x, y)) }
    fun lineTo(x: Float, y: Float) { ops.add(Op.Line(x, y)) }
    fun close() { ops.add(Op.Close) }
}
