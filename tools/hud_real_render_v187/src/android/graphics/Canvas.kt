package android.graphics

import java.awt.BasicStroke
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * 실제 `HudView.onDraw` 를 JVM 에서 실행해 PNG 로 뽑기 위한 소프트웨어 Canvas 스텁.
 * Android 프레임워크 없이 `android.graphics.Canvas/Paint/Path/...` 호출을 AWT 로 래스터화한다.
 */
class Canvas(val width: Int, val height: Int) {
    val image: BufferedImage = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
    private val g: Graphics2D = image.createGraphics()
    private var sx = 1f
    private var sy = 1f
    private val stack = ArrayDeque<Pair<Float, Float>>()

    init {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    }

    private fun scaleAvg(): Float = (sx + sy) / 2f

    private fun awt(c: Int): java.awt.Color =
        java.awt.Color((c ushr 16) and 0xFF, (c ushr 8) and 0xFF, c and 0xFF, (c ushr 24) and 0xFF)

    fun save() { stack.addLast(sx to sy) }
    fun restore() { val p = stack.removeLast(); sx = p.first; sy = p.second }
    fun scale(x: Float, y: Float) { sx *= x; sy *= y }

    fun drawColor(color: Int) {
        if ((color ushr 24) == 0) return
        g.color = awt(color)
        g.fillRect(0, 0, width, height)
    }

    fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float, paint: Paint) {
        g.color = awt(paint.color)
        g.stroke = BasicStroke(maxOf(1f, paint.strokeWidth * scaleAvg()))
        g.draw(Line2D.Float(x1 * sx, y1 * sy, x2 * sx, y2 * sy))
    }

    fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
        g.color = awt(paint.color)
        val r = Rectangle2D.Float(left * sx, top * sy, (right - left) * sx, (bottom - top) * sy)
        if (paint.style == Paint.Style.FILL) {
            g.fill(r)
        } else {
            g.stroke = BasicStroke(maxOf(1f, paint.strokeWidth * scaleAvg()))
            g.draw(r)
        }
    }

    fun drawRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float, paint: Paint) {
        g.color = awt(paint.color)
        val r = RoundRectangle2D.Float(
            left * sx, top * sy, (right - left) * sx, (bottom - top) * sy,
            2f * rx * sx, 2f * ry * sy
        )
        if (paint.style == Paint.Style.FILL) {
            g.fill(r)
        } else {
            g.stroke = BasicStroke(maxOf(1f, paint.strokeWidth * scaleAvg()))
            g.draw(r)
        }
    }

    fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
        g.color = awt(paint.color)
        val e = Ellipse2D.Float((cx - radius) * sx, (cy - radius) * sy, 2f * radius * sx, 2f * radius * sy)
        if (paint.style == Paint.Style.FILL) {
            g.fill(e)
        } else {
            g.stroke = BasicStroke(maxOf(1f, paint.strokeWidth * scaleAvg()))
            g.draw(e)
        }
    }

    fun drawArc(oval: RectF, startAngle: Float, sweepAngle: Float, useCenter: Boolean, paint: Paint) {
        g.color = awt(paint.color)
        val x = oval.left * sx
        val y = oval.top * sy
        val w = (oval.right - oval.left) * sx
        val h = (oval.bottom - oval.top) * sy
        val type = if (useCenter) Arc2D.PIE else Arc2D.OPEN
        val arc = Arc2D.Double(x.toDouble(), y.toDouble(), w.toDouble(), h.toDouble(),
            startAngle.toDouble(), sweepAngle.toDouble(), type)
        if (paint.style == Paint.Style.FILL) {
            g.fill(arc)
        } else {
            g.stroke = BasicStroke(maxOf(1f, paint.strokeWidth * scaleAvg()))
            g.draw(arc)
        }
    }


    /** v1.8.7 진단 모드 `drawBlackBitmapOverlay` 스텁 — 1×1 단색 비트맵을 dst 사각형 전체에 채운다 */
    fun drawBitmap(bmp: Bitmap, src: Any?, dst: RectF?, paint: Paint?) {
        g.color = awt(bmp.color)
        val r = if (dst != null) Rectangle2D.Float(dst.left * sx, dst.top * sy, (dst.right - dst.left) * sx, (dst.bottom - dst.top) * sy)
        else Rectangle2D.Float(0f, 0f, width.toFloat(), height.toFloat())
        g.fill(r)
    }

    fun drawPath(path: Path, paint: Paint) {
        g.color = awt(paint.color)
        val p = Path2D.Float()
        for (op in path.ops) when (op) {
            is Path.Op.Move -> p.moveTo(op.x * sx, op.y * sy)
            is Path.Op.Line -> p.lineTo(op.x * sx, op.y * sy)
            Path.Op.Close -> p.closePath()
        }
        if (paint.style == Paint.Style.FILL) {
            g.fill(p)
        } else {
            g.stroke = BasicStroke(maxOf(1f, paint.strokeWidth * scaleAvg()))
            g.draw(p)
        }
    }

    fun drawText(text: String, x: Float, baseline: Float, paint: Paint) {
        val alpha = (paint.color ushr 24) and 0xFF
        if (alpha == 0 || text.isEmpty()) return
        g.color = awt(paint.color)
        val bold = paint.typeface?.bold == true
        val f = FontHolder.font(bold, paint.textSize * sy)
        g.font = f
        val fm = g.fontMetrics
        val w = fm.stringWidth(text).toFloat()
        val dx = when (paint.textAlign) {
            Paint.Align.CENTER -> -w / 2f
            Paint.Align.RIGHT -> -w
            else -> 0f
        }
        val px = x * sx + dx
        val py = baseline * sy
        g.drawString(text, px, py)
        if (bold) {
            // Noto Sans Mono CJK KR 에는 굵은 얼굴이 없어 옅은 이중 그리기로 굵기를 흉내
            g.drawString(text, px + 0.7f, py)
            g.drawString(text, px, py - 0.35f)
        }
    }
}

private object FontHolder {
    private val base: Font? = try {
        Font.createFont(Font.TRUETYPE_FONT, File("/usr/share/fonts/pickle-hwp/NotoSansMonoCJKkr-Regular.ttf"))
    } catch (_: Exception) {
        null
    }
    private val cache = HashMap<Pair<Boolean, Int>, Font>()

    fun font(bold: Boolean, size: Float): Font {
        val sz = size.coerceAtLeast(1f)
        return cache.getOrPut(bold to sz.toInt()) {
            if (base != null) base.deriveFont(if (bold) Font.BOLD else Font.PLAIN, sz)
            else Font("Monospaced", if (bold) Font.BOLD else Font.PLAIN, sz.toInt())
        }
    }
}
