package com.badnotes.ink.model

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Shapes the Shape tool draws (drag from corner to corner; a line from end to end). */
enum class ShapeKind(val label: String) {
    LINE("Line"), ARROW("Arrow"), RECTANGLE("Rectangle"), ELLIPSE("Circle"), TRIANGLE("Triangle"),
    DIAMOND("Diamond"), ROUNDED("Rounded rectangle"), PENTAGON("Pentagon"), HEXAGON("Hexagon"), STAR("Star");

    /** Drawn from end to end (open) instead of filling a box. */
    val isLine: Boolean get() = this == LINE || this == ARROW
}

/** Outline style of a shape. */
enum class LineStyle(val label: String) { NONE("None"), SOLID("Solid"), DASHED("Dashed"), DOTTED("Dotted") }

/** Arrowhead at an end of an open shape. */
enum class ArrowHead(val label: String) { NONE("None"), OPEN("Open"), FILLED("Filled") }

/** How a shape looks (everything but its outline points). */
data class ShapeStyle(
    val color: Int,
    /** Outline width (page units). */
    val width: Float,
    /** Fill colour with its own alpha; 0 = no fill. Only closed shapes are filled. */
    val fill: Int = 0,
    val line: LineStyle = LineStyle.SOLID,
    val rounded: Boolean = true,
    val arrowStart: ArrowHead = ArrowHead.NONE,
    val arrowEnd: ArrowHead = ArrowHead.NONE,
) {
    /** How far the drawing reaches outside its outline points: half the line, or an arrowhead. */
    val reach: Float
        get() {
            val head = if (arrowStart != ArrowHead.NONE || arrowEnd != ArrowHead.NONE) arrowLength(width) else 0f
            return max(width / 2f, head) + 1f
        }

    companion object {
        fun arrowLength(width: Float) = max(width * 3.5f, 10f)
    }
}

/**
 * A shape (Shape tool, later draw and hold): an outline of [points] (x, y interleaved, 0..1 of the
 * inner box: [box] shrunk by the style's reach on every side, so the drawn line and arrowheads
 * stay inside [box]). Stretching the box stretches the outline; the line keeps its width.
 * See-through between its lines (a fill is translucent), so it is not opaque.
 */
class ShapeItem(
    id: Long,
    box: Bounds,
    val points: FloatArray,
    val closed: Boolean,
    val style: ShapeStyle,
    z: Long = id,
    locked: Boolean = false,
    rotation: Float = 0f,
    /** What it was made as (a circle and a rounded rectangle draw as exact curves); null: an outline. */
    val kind: ShapeKind? = null,
) : PageObject(id, z, box, locked, rotation) {

    override fun copy(z: Long, box: Bounds, locked: Boolean, rotation: Float) =
        ShapeItem(id, box, points, closed, style, z, locked, rotation, kind)

    override fun duplicate(id: Long, z: Long, box: Bounds) = ShapeItem(id, box, points, closed, style, z, false, rotation, kind)

    /** Same outline in another style; the box grows or shrinks with the style's reach. */
    fun withStyle(s: ShapeStyle): ShapeItem {
        val d = s.reach - style.reach
        val b = Bounds(box.left - d, box.top - d, box.right + d, box.bottom + d)
        return ShapeItem(id, b, points, closed, s, z, locked, rotation, kind)
    }

    /** The outline's own box (page units, unturned). */
    val inner: Bounds
        get() {
            val r = style.reach
            return Bounds(box.left + r, box.top + r, max(box.left + r, box.right - r), max(box.top + r, box.bottom - r))
        }

    /** The outline in page units (unturned). */
    fun outline(): FloatArray {
        val b = inner
        return FloatArray(points.size) { if (it % 2 == 0) b.left + points[it] * b.width else b.top + points[it] * b.height }
    }

    /** Draws it upright (canvas in page units). */
    fun draw(canvas: Canvas) {
        val p = outline()
        val n = p.size / 2
        if (n < 2) return
        val path = Path()
        val b = inner
        when (kind) {
            ShapeKind.ELLIPSE -> path.addOval(b.left, b.top, b.right, b.bottom, Path.Direction.CW)
            ShapeKind.ROUNDED -> {
                val rad = min(b.width, b.height) / 2f
                path.addRoundRect(b.left, b.top, b.right, b.bottom, rad, rad, Path.Direction.CW)
            }
            else -> {
                path.moveTo(p[0], p[1])
                for (i in 1 until n) path.lineTo(p[2 * i], p[2 * i + 1])
                if (closed) path.close()
            }
        }
        val s = style
        if (closed && s.fill != 0) {
            fillPaint.color = s.fill
            fillPaint.pathEffect = if (s.rounded) android.graphics.CornerPathEffect(cornerRadius(s)) else null
            canvas.drawPath(path, fillPaint)
        }
        if (s.line == LineStyle.NONE) return
        val paint = linePaint
        paint.color = s.color
        paint.strokeWidth = s.width
        paint.strokeCap = if (s.rounded || s.line == LineStyle.DOTTED) Paint.Cap.ROUND else Paint.Cap.BUTT
        paint.strokeJoin = if (s.rounded) Paint.Join.ROUND else Paint.Join.MITER
        val corner = if (s.rounded) android.graphics.CornerPathEffect(cornerRadius(s)) else null
        val dash = when (s.line) {
            LineStyle.DASHED -> android.graphics.DashPathEffect(floatArrayOf(s.width * 4f, s.width * 2.5f), 0f)
            LineStyle.DOTTED -> android.graphics.DashPathEffect(floatArrayOf(0.01f, s.width * 2f), 0f)
            else -> null
        }
        paint.pathEffect = when {
            corner != null && dash != null -> android.graphics.ComposePathEffect(dash, corner)
            else -> dash ?: corner
        }
        canvas.drawPath(path, paint)
        if (!closed) {
            if (s.arrowEnd != ArrowHead.NONE) arrow(canvas, p, n - 1, -1, s.arrowEnd)
            if (s.arrowStart != ArrowHead.NONE) arrow(canvas, p, 0, 1, s.arrowStart)
        }
    }

    /** Arrowhead at point [tip], pointing away from the line (which runs toward [step]). */
    private fun arrow(canvas: Canvas, p: FloatArray, tip: Int, step: Int, head: ArrowHead) {
        val tx = p[2 * tip]; val ty = p[2 * tip + 1]
        val len = ShapeStyle.arrowLength(style.width)
        // Direction: from a point about a head's length back along the line.
        var i = tip + step
        var bx = p[2 * i]; var by = p[2 * i + 1]
        while (i + step in 0 until p.size / 2 && hypot(bx - tx, by - ty) < len) {
            i += step
            bx = p[2 * i]; by = p[2 * i + 1]
        }
        if (hypot(bx - tx, by - ty) < 1e-3f) return
        val a = atan2(ty - by, tx - bx)
        val spread = 0.5f
        val x1 = tx - len * cos(a - spread); val y1 = ty - len * sin(a - spread)
        val x2 = tx - len * cos(a + spread); val y2 = ty - len * sin(a + spread)
        val path = Path()
        path.moveTo(x1, y1); path.lineTo(tx, ty); path.lineTo(x2, y2)
        val paint = headPaint
        paint.color = style.color
        paint.strokeWidth = style.width
        if (head == ArrowHead.FILLED) {
            path.close()
            paint.style = Paint.Style.FILL_AND_STROKE
        } else {
            paint.style = Paint.Style.STROKE
        }
        canvas.drawPath(path, paint)
    }

    companion object {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val headPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }

        /** "Rounded": joins softened about a line's width. */
        private fun cornerRadius(s: ShapeStyle) = max(s.width * 1.5f, 2f)

        /**
         * A new shape of [kind] spanning the drag from (x0, y0) to (x1, y1) (page units). A line
         * runs between the two points; other shapes fill the box they make.
         */
        fun create(id: Long, kind: ShapeKind, x0: Float, y0: Float, x1: Float, y1: Float, style: ShapeStyle): ShapeItem {
            val r = style.reach
            if (kind.isLine) {
                val l = min(x0, x1); val t = min(y0, y1)
                val w = max(x1 - x0, x0 - x1); val h = max(y1 - y0, y0 - y1)
                // A level or upright line has no width/height: the points sit in the middle.
                fun nx(x: Float) = if (w < 1e-3f) 0.5f else (x - l) / w
                fun ny(y: Float) = if (h < 1e-3f) 0.5f else (y - t) / h
                val box = Bounds(l - r, t - r, l + w + r, t + h + r)
                val s = if (kind == ShapeKind.ARROW && style.arrowEnd == ArrowHead.NONE) style.copy(arrowEnd = ArrowHead.FILLED) else style
                return ShapeItem(id, box.withReach(r, s.reach), floatArrayOf(nx(x0), ny(y0), nx(x1), ny(y1)), false, s, kind = kind)
            }
            val l = min(x0, x1); val t = min(y0, y1); val rr = max(x0, x1); val b = max(y0, y1)
            return ShapeItem(id, Bounds(l - r, t - r, rr + r, b + r), outlineOf(kind), true, style, kind = kind)
        }

        private fun Bounds.withReach(old: Float, new: Float): Bounds {
            val d = new - old
            return Bounds(left - d, top - d, right + d, bottom + d)
        }

        /** The outline of [kind] in a unit box (x, y interleaved, 0..1). */
        fun outlineOf(kind: ShapeKind): FloatArray = when (kind) {
            ShapeKind.RECTANGLE -> floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
            ShapeKind.TRIANGLE -> floatArrayOf(0.5f, 0f, 1f, 1f, 0f, 1f)
            ShapeKind.DIAMOND -> floatArrayOf(0.5f, 0f, 1f, 0.5f, 0.5f, 1f, 0f, 0.5f)
            ShapeKind.ELLIPSE -> ring(96, 0.5f, 0.5f, 0f)
            ShapeKind.PENTAGON -> ring(5, 0.5f, 0.5f, -PI.toFloat() / 2)
            ShapeKind.HEXAGON -> ring(6, 0.5f, 0.5f, 0f)
            ShapeKind.STAR -> FloatArray(20) { i ->
                val k = i / 2
                val rad = if (k % 2 == 0) 0.5f else 0.2f
                val a = -PI.toFloat() / 2 + k * PI.toFloat() / 5
                if (i % 2 == 0) 0.5f + rad * cos(a) else 0.5f + rad * sin(a)
            }
            ShapeKind.ROUNDED -> stadium()
            ShapeKind.LINE, ShapeKind.ARROW -> floatArrayOf(0f, 0.5f, 1f, 0.5f)
        }

        private fun ring(n: Int, rx: Float, ry: Float, start: Float) = FloatArray(n * 2) { i ->
            val a = start + (i / 2) * 2 * PI.toFloat() / n
            if (i % 2 == 0) 0.5f + rx * cos(a) else 0.5f + ry * sin(a)
        }

        /** A rectangle with round ends along its length (a pill) as polygon points. */
        private fun stadium(): FloatArray {
            // Corners of radius 0.25 of the box, 8 steps each.
            val out = ArrayList<Float>()
            val c = 0.25f
            val centres = listOf(1f - c to c, 1f - c to 1f - c, c to 1f - c, c to c)
            val starts = listOf(-PI / 2, 0.0, PI / 2, PI)
            for (k in 0..3) {
                for (j in 0..8) {
                    val a = starts[k] + j * (PI / 2) / 8
                    out += centres[k].first + c * cos(a).toFloat()
                    out += centres[k].second + c * sin(a).toFloat()
                }
            }
            return out.toFloatArray()
        }
    }
}
