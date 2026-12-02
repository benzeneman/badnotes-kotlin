package com.badnotes.ink.model

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Shapes the Shape tool draws (drag from corner to corner; a line from end to end). */
enum class ShapeKind(val label: String) {
    LINE("Line"), ARROW("Arrow"), CURVE("Curved arrow"), ELBOW("Elbow connector"), RECTANGLE("Rectangle"), ELLIPSE("Circle"), TRIANGLE("Triangle"),
    DIAMOND("Diamond"), ROUNDED("Rounded rectangle"), PENTAGON("Pentagon"), HEXAGON("Hexagon"), STAR("Star"), HEART("Heart");

    /** Drawn from end to end (open) instead of filling a box. */
    val isLine: Boolean get() = this == LINE || this == ARROW || this == CURVE || this == ELBOW

    /** Arrows: an arrowhead at the end unless the settings choose one. */
    val isArrow: Boolean get() = this == ARROW || this == CURVE || this == ELBOW
}

/**
 * A part of a shape rubbed out: an eraser sweep (points 0..1 of the shape's box, [radius] in page
 * units when the box was [refW] × [refH]; it grows and shrinks with the box).
 */
class ShapeErase(val radius: Float, val points: FloatArray, val refW: Float, val refH: Float)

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
    /** Parts rubbed out by the precise eraser; they move, turn and stretch with the shape. */
    val erase: List<ShapeErase> = emptyList(),
) : PageObject(id, z, box, locked, rotation) {

    override fun copy(z: Long, box: Bounds, locked: Boolean, rotation: Float) =
        ShapeItem(id, box, points, closed, style, z, locked, rotation, kind, erase)

    override fun duplicate(id: Long, z: Long, box: Bounds) = ShapeItem(id, box, points, closed, style, z, false, rotation, kind, erase)

    /** Same outline in another style; the box grows or shrinks with the style's reach. */
    fun withStyle(s: ShapeStyle): ShapeItem {
        val d = s.reach - style.reach
        val b = Bounds(box.left - d, box.top - d, box.right + d, box.bottom + d)
        return ShapeItem(id, b, points, closed, s, z, locked, rotation, kind, erase)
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

    /** Clip-out path of the erased parts (built once; a moved or resized shape is a new item). */
    private val cutPath: Path? by lazy { if (erase.isEmpty()) null else EraseMask.toPath(eraseMasks()) }

    /** The erased parts as eraser masks on the page (unturned, like [outline]). */
    fun eraseMasks(): List<EraseMask> {
        val b = inner
        return erase.map { e ->
            val k = kotlin.math.sqrt((b.width / e.refW.coerceAtLeast(1e-3f)) * (b.height / e.refH.coerceAtLeast(1e-3f)))
            EraseMask(e.radius * k, FloatArray(e.points.size) { i -> if (i % 2 == 0) b.left + e.points[i] * b.width else b.top + e.points[i] * b.height })
        }
    }

    /**
     * After the eraser swept along [pts] (page points) with [radius]: this same shape if it
     * wasn't touched, the shape with that part rubbed out, or null if nothing of it is left.
     * [whole]: the "Whole stroke" eraser, which takes the whole shape away once touched.
     */
    fun erasedBy(pts: FloatArray, radius: Float, whole: Boolean): ShapeItem? {
        // The sweep in the shape's own (unturned) page frame.
        val f = frame
        val cx = box.centerX; val cy = box.centerY
        val local = if (rotation == 0f) pts else FloatArray(pts.size) { i ->
            if (i % 2 == 0) cx + f.localX(pts[i], pts[i + 1]) else cy + f.localY(pts[i - 1], pts[i])
        }
        val o = outline()
        val n = o.size / 2
        val segs = if (closed) n else n - 1
        val reach = radius + style.width / 2f
        var onLine = false
        var onFill = false
        for (j in 0 until local.size / 2) {
            val x = local[2 * j]; val y = local[2 * j + 1]
            if (!onLine) for (i in 0 until segs) {
                val k = (i + 1) % n
                if (com.badnotes.ink.engine.Geometry.distToSegment(x, y, o[2 * i], o[2 * i + 1], o[2 * k], o[2 * k + 1]) <= reach) { onLine = true; break }
            }
            if (!onFill && closed && style.fill != 0 && com.badnotes.ink.engine.Geometry.pointInPolygon(x, y, o, n)) onFill = true
            if (onLine && (onFill || !closed || style.fill == 0)) break
        }
        if (!onLine && !onFill) return this
        if (whole) return null
        // The precise eraser takes a fill away whole as soon as it touches it (a fill is one
        // colour, like a stroke, not something to rub holes in); the outline is cut only where
        // the eraser went over it.
        val s = if (onFill) style.copy(fill = 0) else style
        var cuts = erase
        if (onLine) {
            val b = inner
            val w = b.width.coerceAtLeast(1e-3f); val h = b.height.coerceAtLeast(1e-3f)
            val norm = FloatArray(local.size) { i -> if (i % 2 == 0) (local[i] - b.left) / w else (local[i] - b.top) / h }
            cuts = erase + ShapeErase(radius, norm, w, h)
        }
        val next = ShapeItem(id, box, points, closed, s, z, locked, rotation, kind, cuts)
        // Nothing left: no fill and every bit of the outline is under the eraser.
        if (s.fill == 0 && (s.line == LineStyle.NONE || next.outlineGone())) return null
        return next
    }

    /** True if every bit of the outline (points a couple of units apart) is rubbed out. */
    private fun outlineGone(): Boolean {
        val masks = eraseMasks()
        val o = outline()
        val n = o.size / 2
        val segs = if (closed) n else n - 1
        val margin = style.width / 2f
        for (i in 0 until segs) {
            val k = (i + 1) % n
            val ax = o[2 * i]; val ay = o[2 * i + 1]; val bx = o[2 * k]; val by = o[2 * k + 1]
            val steps = (hypot(bx - ax, by - ay) / 2f).toInt().coerceIn(1, 500)
            for (t in 0..steps) {
                val x = ax + (bx - ax) * t / steps; val y = ay + (by - ay) * t / steps
                if (!EraseMask.covers(masks, x, y, margin)) return false
            }
        }
        return true
    }

    /**
     * Shown in the shape editor by its own points (GoodNotes way): a circle or oval (four points on
     * its curve), a line or arrow (its ends), a rectangle, triangle, star or any other outline of a
     * few corners (dragging one changes the shape). Rounded rectangles, curved and elbow arrows and
     * long outlines keep the box.
     */
    val editsByPoints: Boolean
        get() {
            if (kind == ShapeKind.ELLIPSE) return true
            if (kind == ShapeKind.ROUNDED || kind == ShapeKind.CURVE || kind == ShapeKind.ELBOW) return false
            val n = points.size / 2
            return n in 2..24
        }

    /**
     * The points the shape is edited by (page units, turned with it): a circle's four points on
     * its curve (top, right, bottom, left), else its outline's corners.
     */
    fun editPoints(): FloatArray {
        if (kind != ShapeKind.ELLIPSE) return pageOutline()
        val b = inner
        val f = Frame(box.centerX, box.centerY, b.width, b.height, rotation)
        val m = f.toWorld()
        val hw = b.width / 2; val hh = b.height / 2
        val us = floatArrayOf(0f, hw, 0f, -hw)
        val vs = floatArrayOf(-hh, 0f, hh, 0f)
        return FloatArray(8) { if (it % 2 == 0) m.x(us[it / 2], vs[it / 2]) else m.y(us[it / 2], vs[it / 2]) }
    }

    /**
     * A circle with its point [i] (0 top, 1 right, 2 bottom, 3 left) pulled to page point (px, py):
     * only that side moves, so it becomes an oval; the other sides stay where they are.
     */
    fun withEllipsePoint(i: Int, px: Float, py: Float): ShapeItem {
        val b = inner
        val f = Frame(box.centerX, box.centerY, b.width, b.height, rotation)
        val lx = f.localX(px, py); val ly = f.localY(px, py)
        var l = -b.width / 2; var r = b.width / 2; var t = -b.height / 2; var bt = b.height / 2
        val min = 4f
        when (i) {
            0 -> t = minOf(ly, bt - min)
            1 -> r = maxOf(lx, l + min)
            2 -> bt = maxOf(ly, t + min)
            else -> l = minOf(lx, r - min)
        }
        val m = f.toWorld()
        val ncx = m.x((l + r) / 2, (t + bt) / 2); val ncy = m.y((l + r) / 2, (t + bt) / 2)
        val w = r - l; val h = bt - t
        val made = create(id, ShapeKind.ELLIPSE, ncx - w / 2, ncy - h / 2, ncx + w / 2, ncy + h / 2, style)
        return ShapeItem(id, made.box, made.points, true, style, z, locked, rotation, ShapeKind.ELLIPSE, erase)
    }

    /** True if page point (x, y) is on the outline (within [reach]) or inside a filled shape. */
    fun hitsOutline(x: Float, y: Float, reach: Float): Boolean {
        val p = pageOutline()
        val n = p.size / 2
        if (n < 2) return false
        val segs = if (closed) n else n - 1
        val r = reach + style.width / 2f
        for (i in 0 until segs) {
            val k = (i + 1) % n
            if (com.badnotes.ink.engine.Geometry.distToSegment(x, y, p[2 * i], p[2 * i + 1], p[2 * k], p[2 * k + 1]) <= r) return true
        }
        return closed && style.fill != 0 && com.badnotes.ink.engine.Geometry.pointInPolygon(x, y, p, n)
    }

    /** The outline on the page, turned with the shape (x, y interleaved). */
    fun pageOutline(): FloatArray {
        val p = outline()
        if (rotation == 0f) return p
        val m = frame.toWorld().after(Affine.translate(-box.centerX, -box.centerY))
        return FloatArray(p.size) { i -> if (i % 2 == 0) m.x(p[i], p[i + 1]) else m.y(p[i - 1], p[i]) }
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
        val cut = cutPath
        if (cut != null) {
            canvas.save()
            canvas.clipOutPath(cut)
        }
        try {
            drawStyled(canvas, path, p, n, s)
        } finally {
            if (cut != null) canvas.restore()
        }
    }

    private fun drawStyled(canvas: Canvas, path: Path, p: FloatArray, n: Int, s: ShapeStyle) {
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
        // One set per thread: tiles render on several worker threads at once, and the live
        // preview on the front-buffer thread; a shared Paint changed mid-draw by another thread
        // drew a shape in another shape's colour or width.
        private val fillPaints = ThreadLocal.withInitial { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
        private val linePaints = ThreadLocal.withInitial { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE } }
        private val headPaints = ThreadLocal.withInitial {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
            }
        }
        private val fillPaint: Paint get() = fillPaints.get()!!
        private val linePaint: Paint get() = linePaints.get()!!
        private val headPaint: Paint get() = headPaints.get()!!

        /** "Rounded": joins softened about a line's width. */
        private fun cornerRadius(s: ShapeStyle) = max(s.width * 1.5f, 2f)

        /**
         * A new shape of [kind] spanning the drag from (x0, y0) to (x1, y1) (page units). A line
         * runs between the two points; other shapes fill the box they make.
         */
        fun create(id: Long, kind: ShapeKind, x0: Float, y0: Float, x1: Float, y1: Float, style: ShapeStyle): ShapeItem {
            if (kind == ShapeKind.ELBOW) {
                // Square-cornered: across, up or down, across (or the other way round when taller).
                val pts = if (abs(x1 - x0) >= abs(y1 - y0)) {
                    val mx = (x0 + x1) / 2
                    floatArrayOf(x0, y0, mx, y0, mx, y1, x1, y1)
                } else {
                    val my = (y0 + y1) / 2
                    floatArrayOf(x0, y0, x0, my, x1, my, x1, y1)
                }
                return fromPath(id, kind, pts, false, style)
            }
            if (kind.isLine) return fromPath(id, kind, floatArrayOf(x0, y0, x1, y1), false, style)
            val r = style.reach
            val l = min(x0, x1); val t = min(y0, y1); val rr = max(x0, x1); val b = max(y0, y1)
            return ShapeItem(id, Bounds(l - r, t - r, rr + r, b + r), outlineOf(kind), true, style, kind = kind)
        }

        /**
         * A shape along the page points [pts] (x, y interleaved): its box is the points' box (a
         * level or upright line has none that way: the points sit in its middle).
         */
        fun fromPath(id: Long, kind: ShapeKind?, pts: FloatArray, closed: Boolean, style: ShapeStyle): ShapeItem {
            val s = if (kind?.isArrow == true && style.arrowStart == ArrowHead.NONE && style.arrowEnd == ArrowHead.NONE) {
                style.copy(arrowEnd = ArrowHead.FILLED)
            } else style
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var rr = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
            for (i in 0 until pts.size / 2) {
                l = min(l, pts[2 * i]); rr = max(rr, pts[2 * i]); t = min(t, pts[2 * i + 1]); b = max(b, pts[2 * i + 1])
            }
            val w = rr - l; val h = b - t
            val norm = FloatArray(pts.size) { i ->
                if (i % 2 == 0) (if (w < 1e-3f) 0.5f else (pts[i] - l) / w) else (if (h < 1e-3f) 0.5f else (pts[i] - t) / h)
            }
            val r = s.reach
            return ShapeItem(id, Bounds(l - r, t - r, rr + r, b + r), norm, closed, s, kind = kind)
        }

        /**
         * A freehand line made smooth (curved arrow): evenly spaced points, then softened a few
         * times (the ends stay where they are).
         */
        fun smoothPath(raw: FloatArray, spacing: Float, passes: Int = 3): FloatArray {
            val n = raw.size / 2
            if (n < 3) return raw
            val out = ArrayList<Float>()
            out += raw[0]; out += raw[1]
            var px = raw[0]; var py = raw[1]
            var carry = 0f
            for (i in 1 until n) {
                val ax = raw[2 * i - 2]; val ay = raw[2 * i - 1]; val bx = raw[2 * i]; val by = raw[2 * i + 1]
                val seg = hypot(bx - ax, by - ay)
                var d = spacing - carry
                while (d <= seg) {
                    val f = d / seg
                    px = ax + (bx - ax) * f; py = ay + (by - ay) * f
                    out += px; out += py
                    d += spacing
                }
                carry = seg - (d - spacing)
            }
            out += raw[raw.size - 2]; out += raw[raw.size - 1]
            var p = out.toFloatArray()
            repeat(passes) {
                val q = p.copyOf()
                for (i in 1 until p.size / 2 - 1) {
                    q[2 * i] = (p[2 * i - 2] + 2 * p[2 * i] + p[2 * i + 2]) / 4f
                    q[2 * i + 1] = (p[2 * i - 1] + 2 * p[2 * i + 1] + p[2 * i + 3]) / 4f
                }
                p = q
            }
            return p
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
            ShapeKind.PENTAGON -> fillBox(ring(5, 0.5f, 0.5f, -PI.toFloat() / 2))
            ShapeKind.HEXAGON -> ring(6, 0.5f, 0.5f, 0f)
            ShapeKind.STAR -> fillBox(FloatArray(20) { i ->
                val k = i / 2
                val rad = if (k % 2 == 0) 0.5f else 0.2f
                val a = -PI.toFloat() / 2 + k * PI.toFloat() / 5
                if (i % 2 == 0) 0.5f + rad * cos(a) else 0.5f + rad * sin(a)
            })
            ShapeKind.ROUNDED -> stadium()
            ShapeKind.HEART -> fillBox(FloatArray(128) { i ->
                val a = (i / 2) * 2 * PI.toFloat() / 64
                val x = 16f * sin(a) * sin(a) * sin(a)
                val y = 13f * cos(a) - 5f * cos(2 * a) - 2f * cos(3 * a) - cos(4 * a)
                if (i % 2 == 0) 0.5f + x / 34f else 0.5f - y / 34f
            })
            ShapeKind.LINE, ShapeKind.ARROW -> floatArrayOf(0f, 0.5f, 1f, 0.5f)
            ShapeKind.ELBOW -> floatArrayOf(0f, 1f, 0.5f, 1f, 0.5f, 0f, 1f, 0f)
            ShapeKind.CURVE -> FloatArray(34) { i ->
                val k = (i / 2) / 16f
                if (i % 2 == 0) k else 0.5f - 0.4f * sin(k * 2 * PI.toFloat())
            }
        }

        /**
         * Stretches points (0..1 of the box) so they reach every side of it: a star or pentagon
         * then fits the box it is drawn in exactly (a drawn star keeps its size and shape).
         */
        private fun fillBox(p: FloatArray): FloatArray {
            var l = 1f; var t = 1f; var r = 0f; var b = 0f
            for (i in 0 until p.size / 2) {
                l = minOf(l, p[2 * i]); r = maxOf(r, p[2 * i]); t = minOf(t, p[2 * i + 1]); b = maxOf(b, p[2 * i + 1])
            }
            return FloatArray(p.size) { i -> if (i % 2 == 0) (p[i] - l) / (r - l) else (p[i] - t) / (b - t) }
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
