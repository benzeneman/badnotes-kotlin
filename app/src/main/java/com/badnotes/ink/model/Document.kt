package com.badnotes.ink.model

import android.graphics.Bitmap
import android.graphics.Path
import androidx.ink.strokes.Stroke
import com.badnotes.ink.engine.SpatialGrid
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** One finished stroke on a page. Immutable: edits replace items, they never mutate them. */
class InkItem(
    val id: Long,
    /** Paint order. Pieces cut by the precise eraser keep the z of the stroke they came from. */
    val z: Long,
    val tool: Tool,
    val color: Int,
    val size: Float,
    val stroke: Stroke,
    /** False on ends made by the precise eraser: those keep full width instead of tapering. */
    val taperStart: Boolean = true,
    val taperEnd: Boolean = true,
    /** Areas removed by the precise eraser (pixel-exact, GoodNotes-style). Rendered as clip-out. */
    val eraseMask: List<EraseMask> = emptyList(),
    /** Samples carried over from the item this one replaces (same stroke), to skip recomputing. */
    private val samplesSeed: FloatArray? = null,
    /** Which [samples] are already erased; carried over so the eraser never rescans old masks. */
    private val coverageSeed: BooleanArray? = null,
    /** Pen settings the stroke was drawn with; rebuilds the same brush when the note is loaded. */
    val pen: PenSettings = PenSettings.LEGACY,
    /**
     * When the pen went down for this stroke (wall clock, ms since the epoch), or 0 if not known
     * (strokes from before this was kept). A recording plays back the strokes written during it
     * by this time; each point's own time is its Ink elapsed time added to it. Moves and erases
     * keep it, so the stroke stays in sync with the sound.
     */
    val time: Long = 0L,
) {
    val layer: Layer = if (tool == Tool.HIGHLIGHTER) Layer.HIGHLIGHT else Layer.INK

    /** Tape: an opaque strip that hides what is under it until tapped (see [Page.revealed]). */
    val isTape: Boolean get() = tool == Tool.TAPE

    /** The same stroke in its dark-mode colour (lightness turned over), made once on first use. */
    @Volatile private var inverted: Stroke? = null
    fun invertedStroke(): Stroke = inverted ?: run {
        val c = stroke.brush.colorIntArgb
        val s = stroke.copy(stroke.brush.copyWithColorIntArgb(colorIntArgb = com.badnotes.ink.render.PageRenderer.invertColor(c)))
        inverted = s
        s
    }

    /**
     * True if (x, y) lies on this stroke's centre line within [reach] (page units). Uses the
     * centre-line [samples]; enough for tapping a tape strip and for what lies on it.
     */
    fun near(x: Float, y: Float, reach: Float): Boolean {
        val b = bounds
        if (x < b.left - reach || x > b.right + reach || y < b.top - reach || y > b.bottom + reach) return false
        val p = samples
        val n = p.size / 2
        if (n == 1) return kotlin.math.hypot(x - p[0], y - p[1]) <= reach
        for (i in 1 until n) {
            if (com.badnotes.ink.engine.Geometry.distToSegment(x, y, p[2 * i - 2], p[2 * i - 1], p[2 * i], p[2 * i + 1]) <= reach) return true
        }
        return false
    }
    val bounds: Bounds = stroke.shape.computeBoundingBox()
        ?.let { Bounds(it.xMin, it.yMin, it.xMax, it.yMax) } ?: Bounds.EMPTY

    /**
     * Centre-line points (x,y interleaved) spaced at most half a line width apart. Computed once
     * and reused by the eraser on every move, so erasing allocates nothing per stroke.
     */
    val samples: FloatArray by lazy {
        samplesSeed?.let { return@lazy it }
        val inputs = stroke.inputs
        val n = inputs.size
        val step = kotlin.math.max(0.5f, size * 0.5f)
        val out = FloatArrayList(n * 2 + 16)
        val a = androidx.ink.strokes.StrokeInput()
        val b = androidx.ink.strokes.StrokeInput()
        for (i in 0 until n) {
            inputs.populate(i, b)
            if (i > 0) {
                val len = kotlin.math.hypot(b.x - a.x, b.y - a.y)
                if (len > step) {
                    val k = kotlin.math.ceil(len / step).toInt().coerceAtMost(200)
                    for (j in 1 until k) {
                        val f = j.toFloat() / k
                        out.add(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
                    }
                }
            }
            out.add(b.x, b.y)
            a.update(b.x, b.y, b.elapsedTimeMillis, b.toolType, b.strokeUnitLengthCm, b.pressure, b.tiltRadians, b.orientationRadians)
        }
        out.toArray()
    }

    /**
     * Widest the drawn line gets on either side of its centre line (page units). The highlighter
     * tip is fixed; pens only swell with stylus pressure/tilt (finger strokes stay near [size]).
     */
    val halfWidth: Float by lazy {
        val stylus = stroke.inputs.size > 0 && stroke.inputs.getToolType() == androidx.ink.brush.InputToolType.STYLUS
        val factor = when {
            tool == Tool.HIGHLIGHTER -> 0.5f
            stylus -> 1.0f
            else -> 0.6f
        }
        size * factor + 0.5f
    }

    /**
     * Half width used to decide a spot is fully erased: [halfWidth] plus a safety margin. The
     * drawn line is the smoothed (modeled) stroke, which can sit a little off the raw input
     * points the samples come from; without the margin a thin edge of ink stayed visible while
     * the samples already counted as erased, and the eraser then never touched it again.
     */
    val coverRadius: Float get() = halfWidth + 1f + size * 0.15f

    /** Union of all eraser capsules as one path (page units), built once on first use. */
    val clipPath: Path? by lazy { if (eraseMask.isEmpty()) null else EraseMask.toPath(eraseMask) }

    /**
     * True if some not-yet-erased ink of this stroke may lie inside [area]. Long curvy strokes
     * have big bounding boxes; redrawing a small erased spot skips the many strokes whose ink
     * doesn't actually pass through it (each costs a layer + full mesh draw).
     */
    fun mayShowIn(area: Bounds): Boolean {
        val b = bounds
        if (b.left >= area.left && b.right <= area.right && b.top >= area.top && b.bottom <= area.bottom) return visibleSamples > 0
        val p = samples
        val cov = coverage
        val m = coverRadius
        val l = area.left - m; val t = area.top - m; val r = area.right + m; val bt = area.bottom + m
        for (i in cov.indices) {
            if (cov[i]) continue
            val x = p[2 * i]; val y = p[2 * i + 1]
            if (x >= l && x <= r && y >= t && y <= bt) return true
        }
        // Between two samples the line can cross a small area that holds neither: check the gaps.
        for (i in 1 until cov.size) {
            if (cov[i] && cov[i - 1]) continue
            val ax = p[2 * i - 2]; val ay = p[2 * i - 1]; val bx = p[2 * i]; val by = p[2 * i + 1]
            if (minOf(ax, bx) <= r && maxOf(ax, bx) >= l && minOf(ay, by) <= bt && maxOf(ay, by) >= t) return true
        }
        return false
    }

    /** Total capsule points in the mask (how costly [clipPath] is to clip with). */
    val maskPoints: Int by lazy { eraseMask.sumOf { it.pointCount } }

    /** Clip path for drawing only [area]: the whole cached path, or for big masks just the nearby part. */
    fun clipPathFor(area: Bounds?): Path? {
        if (eraseMask.isEmpty()) return null
        if (area == null || maskPoints <= LOCAL_MASK_POINTS) return clipPath
        return EraseMask.toPath(eraseMask, area)
    }

    /**
     * Per-sample "erased" flags: a sample counts as erased only once the line's whole width
     * around it ([halfWidth]) is inside the erased area, so wide highlighter edges the eraser
     * hasn't reached yet stay erasable. Built once from the masks after loading, then updated
     * incrementally by the eraser, so erasing cost stays the same however long you scribble.
     */
    val coverage: BooleanArray by lazy {
        coverageSeed ?: run {
            val p = samples
            val hw = coverRadius
            BooleanArray(p.size / 2) { i ->
                eraseMask.isNotEmpty() && EraseMask.coversDisc(eraseMask, p[2 * i], p[2 * i + 1], hw)
            }
        }
    }

    /** Number of samples not yet erased. */
    val visibleSamples: Int by lazy { coverage.count { !it } }

    /** Same stroke in another colour (lasso "Color"): its brush is rebuilt, everything else kept. */
    fun withColor(newColor: Int): InkItem {
        val brush = com.badnotes.ink.engine.Brushes.create(tool, newColor, size, taperStart, taperEnd, pen)
        return InkItem(id, z, tool, newColor, size, Stroke(brush, stroke.inputs), taperStart, taperEnd, eraseMask, samples, coverage, pen)
    }

    /** Same stroke with a thicker or thinner line (lasso "Thickness"); erased spots stay. */
    fun withSize(newSize: Float): InkItem {
        val brush = com.badnotes.ink.engine.Brushes.create(tool, color, newSize, taperStart, taperEnd, pen)
        return InkItem(id, z, tool, color, newSize, Stroke(brush, stroke.inputs), taperStart, taperEnd, eraseMask, pen = pen)
    }

    /** Same stroke at another place in the paint order (arranging a sticky note and its content). */
    fun withZ(z: Long) =
        InkItem(id, z, tool, color, size, stroke, taperStart, taperEnd, eraseMask, samples, coverage, pen, time)

    fun withMask(mask: List<EraseMask>, coverage: BooleanArray) =
        InkItem(NoteDocument.nextId(), z, tool, color, size, stroke, taperStart, taperEnd, mask, samples, coverage, pen, time)

    /** How long the stroke took to write (ms): the elapsed time of its last point. */
    val durationMs: Long by lazy {
        val n = stroke.inputs.size
        if (n == 0) 0L else stroke.inputs.get(n - 1).elapsedTimeMillis.coerceAtLeast(0L)
    }
}

/**
 * A page as a playing recording shows it at some moment: its strokes and objects then (drawn
 * instead of the page's own), and for Spotlight the rest of the finished page as [ghostInks] /
 * [ghostObjects], drawn faded under them. Immutable; built by the playback (see
 * com.badnotes.ink.render.PageTimeline) and read by the tile workers.
 */
class PagePlayback(
    inks: Collection<InkItem>,
    objects: Collection<PageObject>,
    ghostInks: Collection<InkItem> = emptyList(),
    ghostObjects: Collection<PageObject> = emptyList(),
) {
    val inks: List<InkItem> = inks.sortedWith(Page.ORDER)
    val objects: List<PageObject> = objects.sortedWith(Page.OBJECT_ORDER)
    val ghostInks: List<InkItem> = ghostInks.sortedWith(Page.ORDER)
    val ghostObjects: List<PageObject> = ghostObjects.sortedWith(Page.OBJECT_ORDER)
    private val grid = com.badnotes.ink.engine.SpatialGrid<InkItem>(64f) { it.bounds }.also { g -> this.inks.forEach(g::insert) }

    /** Strokes whose bounds touch [area], in paint order. */
    fun query(area: Bounds): List<InkItem> = synchronized(grid) { grid.query(area) }.sortedWith(Page.ORDER)
}

/** Minimal growable float buffer (no boxing). */
class FloatArrayList(capacity: Int) {
    private var data = FloatArray(capacity.coerceAtLeast(4))
    var size = 0
        private set

    fun add(x: Float, y: Float) {
        if (size + 2 > data.size) data = data.copyOf(data.size * 2)
        data[size++] = x
        data[size++] = y
    }

    fun get(i: Int): Float = data[i]

    fun toArray(): FloatArray = data.copyOf(size)
}

/**
 * One precise-eraser pass over a stroke: a polyline of eraser centres with a radius.
 * The erased area is the union of circles of [radius] swept along the polyline.
 */
class EraseMask(val radius: Float, val points: FloatArray) {
    val pointCount get() = points.size / 2

    /** Extent of this pass including its radius (cheap reject in [covers]). */
    private val extent: FloatArray by lazy {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until pointCount) {
            val x = points[2 * i]; val y = points[2 * i + 1]
            if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y
        }
        floatArrayOf(l - radius, t - radius, r + radius, b + radius)
    }

    fun mayContain(x: Float, y: Float): Boolean {
        val e = extent
        return x >= e[0] && x <= e[2] && y >= e[1] && y <= e[3]
    }

    fun translated(dx: Float, dy: Float) =
        EraseMask(radius, FloatArray(points.size) { i -> points[i] + if (i % 2 == 0) dx else dy })

    /** Moved by [m]; the radius grows by [k] (a stretch makes round passes only roughly round). */
    fun transformed(m: Affine, k: Float) = EraseMask(
        radius * k,
        FloatArray(points.size) { i -> if (i % 2 == 0) m.x(points[i], points[i + 1]) else m.y(points[i - 1], points[i]) },
    )

    companion object {
        /**
         * Every shape in a mask path must wind the same way: the path is filled with non-zero
         * winding, and a pass going right overlapping one going left (opposite winding) summed
         * to zero, leaving thin unerased strips between back-and-forth eraser passes. Quads are
         * always emitted with a positive shoelace area; [circleDir] is the circle direction that
         * winds the same way, found once by testing on this device's Skia.
         */
        private fun addQuad(path: Path, ax: Float, ay: Float, bx: Float, by: Float, nx: Float, ny: Float) {
            val x0 = ax + nx; val y0 = ay + ny
            val x1 = bx + nx; val y1 = by + ny
            val x2 = bx - nx; val y2 = by - ny
            val x3 = ax - nx; val y3 = ay - ny
            val area = (x0 * y1 - x1 * y0) + (x1 * y2 - x2 * y1) + (x2 * y3 - x3 * y2) + (x3 * y0 - x0 * y3)
            path.moveTo(x0, y0)
            if (area >= 0f) {
                path.lineTo(x1, y1); path.lineTo(x2, y2); path.lineTo(x3, y3)
            } else {
                path.lineTo(x3, y3); path.lineTo(x2, y2); path.lineTo(x1, y1)
            }
            path.close()
        }

        /** Adds a box wound like the mask shapes (for erase specks merged into a mask clip). */
        fun addBox(path: Path, l: Float, t: Float, r: Float, b: Float) {
            path.moveTo(l, t); path.lineTo(r, t); path.lineTo(r, b); path.lineTo(l, b); path.close()
        }

        private val circleDir: Path.Direction by lazy {
            // A circle inside a positively wound square: same winding → the centre stays filled.
            fun filled(dir: Path.Direction): Boolean {
                val p = Path()
                p.moveTo(-20f, -20f); p.lineTo(20f, -20f); p.lineTo(20f, 20f); p.lineTo(-20f, 20f); p.close()
                p.addCircle(0f, 0f, 5f, dir)
                val r = android.graphics.Region()
                r.setPath(p, android.graphics.Region(-30, -30, 30, 30))
                return r.contains(0, 0)
            }
            if (filled(Path.Direction.CW)) Path.Direction.CW else Path.Direction.CCW
        }

        /**
         * Builds the swept-circle union. Every circle and segment quad is added with the same
         * (counter-clockwise) orientation, so the default non-zero winding fill is their union.
         */
        fun toPath(masks: List<EraseMask>): Path {
            val path = Path()
            for (m in masks) {
                val r = m.radius
                val p = m.points
                for (i in 0 until m.pointCount) path.addCircle(p[2 * i], p[2 * i + 1], r, circleDir)
                for (i in 1 until m.pointCount) {
                    val ax = p[2 * i - 2]; val ay = p[2 * i - 1]
                    val bx = p[2 * i]; val by = p[2 * i + 1]
                    val dx = bx - ax; val dy = by - ay
                    val len = kotlin.math.hypot(dx, dy)
                    if (len < 1e-4f) continue
                    val nx = -dy / len * r
                    val ny = dx / len * r
                    addQuad(path, ax, ay, bx, by, nx, ny)
                }
            }
            return path
        }

        /**
         * Extends the last pass if this segment continues it, else starts a new pass.
         * Points closer than half the radius to the previous one move that point instead of
         * adding a new one: the swept area is the same within r/2, and masks stay small even
         * after minutes of scribbling (so drawing them stays cheap).
         */
        fun append(masks: List<EraseMask>, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): List<EraseMask> {
            val last = masks.lastOrNull()
            if (last != null && last.radius == radius && last.pointCount < 512) {
                val n = last.points.size
                val lx = last.points[n - 2]
                val ly = last.points[n - 1]
                if (kotlin.math.hypot(x0 - lx, y0 - ly) <= radius * 0.5f) {
                    val pts: FloatArray
                    // Move the tip while it is still within r/2 of the previous fixed point, so
                    // vertices end up ~r/2 apart and the polyline still follows curves.
                    val tipMoves = last.pointCount >= 2 &&
                        kotlin.math.hypot(x1 - last.points[n - 4], y1 - last.points[n - 3]) < radius * 0.5f
                    if (tipMoves) {
                        pts = last.points.copyOf()
                        pts[n - 2] = x1
                        pts[n - 1] = y1
                    } else {
                        pts = last.points.copyOf(n + 2)
                        pts[n] = x1
                        pts[n + 1] = y1
                    }
                    return masks.dropLast(1) + EraseMask(radius, pts)
                }
            }
            return masks + EraseMask(radius, floatArrayOf(x0, y0, x1, y1))
        }

        /** True if the whole disc of [r] around (x, y) is erased (centre + 8 points on its rim). */
        fun coversDisc(masks: List<EraseMask>, x: Float, y: Float, r: Float): Boolean {
            if (!covers(masks, x, y, 0f)) return false
            for (k in 0 until 8) {
                if (!covers(masks, x + r * RIM_X[k], y + r * RIM_Y[k], 0f)) return false
            }
            return true
        }

        private val RIM_X = FloatArray(8) { kotlin.math.cos(it * Math.PI / 4).toFloat() }
        private val RIM_Y = FloatArray(8) { kotlin.math.sin(it * Math.PI / 4).toFloat() }

        /**
         * Like [toPath], but only the capsules that reach [within] (page units): a stroke erased
         * many times redraws a small area with a small clip path instead of its whole mask.
         */
        fun toPath(masks: List<EraseMask>, within: Bounds): Path {
            val path = Path()
            for (m in masks) {
                val r = m.radius
                val p = m.points
                val l = within.left - r; val t = within.top - r; val rr = within.right + r; val b = within.bottom + r
                fun inside(i: Int) = p[2 * i] >= l && p[2 * i] <= rr && p[2 * i + 1] >= t && p[2 * i + 1] <= b
                for (i in 0 until m.pointCount) if (inside(i)) path.addCircle(p[2 * i], p[2 * i + 1], r, circleDir)
                for (i in 1 until m.pointCount) {
                    val ax = p[2 * i - 2]; val ay = p[2 * i - 1]
                    val bx = p[2 * i]; val by = p[2 * i + 1]
                    if (kotlin.math.max(ax, bx) < l || kotlin.math.min(ax, bx) > rr || kotlin.math.max(ay, by) < t || kotlin.math.min(ay, by) > b) continue
                    val dx = bx - ax; val dy = by - ay
                    val len = kotlin.math.hypot(dx, dy)
                    if (len < 1e-4f) continue
                    val nx = -dy / len * r
                    val ny = dx / len * r
                    addQuad(path, ax, ay, bx, by, nx, ny)
                }
            }
            return path
        }

        /** Distance from (x, y) to the nearest erased point minus... i.e. is (x, y) at least [margin] inside? */
        fun covers(masks: List<EraseMask>, x: Float, y: Float, margin: Float): Boolean {
            // Newest passes first: the point was most likely just erased by the latest movement.
            var mi = masks.size
            while (--mi >= 0) {
                val m = masks[mi]
                val p = m.points
                val limit = m.radius - margin
                if (limit < 0f) continue
                if (!m.mayContain(x, y)) continue
                if (m.pointCount == 1 && kotlin.math.hypot(x - p[0], y - p[1]) <= limit) return true
                for (i in m.pointCount - 1 downTo 1) {
                    if (com.badnotes.ink.engine.Geometry.distToSegment(x, y, p[2 * i - 2], p[2 * i - 1], p[2 * i], p[2 * i + 1]) <= limit) return true
                }
            }
            return false
        }
    }
}

/**
 * Something placed on the page that isn't a stroke (image; later text, sticky note, sticker).
 * Immutable like [InkItem]: moving, resizing or re-ordering replaces it with a copy (same [id]).
 * [z] shares the stroke paint order: strokes with a lower z are under it, higher z on top.
 */
sealed class PageObject(val id: Long, val z: Long, val box: Bounds, val locked: Boolean, val rotation: Float = 0f) {
    /** Hides what lies under it (the eraser leaves strokes under it alone). */
    open val opaque: Boolean get() = false

    /** The box turned by [rotation] degrees around its centre. */
    val frame: Frame get() = Frame.of(box, rotation)

    /** Upright box around the (possibly turned) object: what it covers on the page. */
    val bounds: Bounds = if (rotation == 0f) box else frame.outer

    abstract fun copy(z: Long = this.z, box: Bounds = this.box, locked: Boolean = this.locked, rotation: Float = this.rotation): PageObject

    /** A new object like this one (copy/paste, duplicate): its own [id], unlocked, same turn. */
    abstract fun duplicate(id: Long, z: Long, box: Bounds): PageObject

    fun moved(dx: Float, dy: Float) = copy(box = box.offset(dx, dy))

    /** True if the page point (x, y) is on the object (its turned box). */
    fun hit(x: Float, y: Float): Boolean = if (rotation == 0f) box.contains(x, y) else frame.contains(x, y)

    /** Draws it turned (canvas in page units); [draw] paints it upright in [box]. */
    inline fun drawTurned(canvas: android.graphics.Canvas, draw: () -> Unit) {
        if (rotation == 0f) { draw(); return }
        canvas.save()
        canvas.rotate(rotation, box.centerX, box.centerY)
        draw()
        canvas.restore()
    }
}

/** Shared by every copy of one image, so a decode that finishes after a move still shows. */
class BitmapHolder {
    @Volatile var bitmap: Bitmap? = null
}

/**
 * A picture placed on the page. Old notes (saved before z existed) load it with z = 0: under
 * all ink. A [sticker] (the user's own PNG from "My stickers") is see-through: the eraser
 * still erases ink under it.
 */
class ImageItem(
    id: Long,
    val fileName: String,
    box: Bounds,
    z: Long = id,
    locked: Boolean = false,
    val holder: BitmapHolder = BitmapHolder(),
    val sticker: Boolean = false,
    rotation: Float = 0f,
    /** Part of the picture shown (0..1 of its width/height); the file itself is never cut. */
    val crop: Bounds = FULL,
    /** Freehand crop: outline (x, y interleaved, 0..1 of [box]) outside which nothing shows; null = whole box. */
    val clip: FloatArray? = null,
) : PageObject(id, z, box, locked, rotation) {
    /** Decoded (already downsampled) bitmap, filled in off the main thread. */
    var bitmap: Bitmap?
        get() = holder.bitmap
        set(value) { holder.bitmap = value }

    /** A freehand-cropped picture shows what is under it around its outline. */
    override val opaque: Boolean get() = !sticker && clip == null

    override fun copy(z: Long, box: Bounds, locked: Boolean, rotation: Float) =
        ImageItem(id, fileName, box, z, locked, holder, sticker, rotation, crop, clip)

    override fun duplicate(id: Long, z: Long, box: Bounds) = ImageItem(id, fileName, box, z, false, holder, sticker, rotation, crop, clip)

    /** The same picture stored under another file name (pasting into another note). */
    fun withFile(name: String, id: Long, z: Long, box: Bounds) = ImageItem(id, name, box, z, false, holder, sticker, rotation, crop, clip)

    /** Shows another part of the picture in [box] (crop / undo crop). */
    fun withCrop(box: Bounds, crop: Bounds, clip: FloatArray?) = ImageItem(id, fileName, box, z, locked, holder, sticker, rotation, crop, clip)

    /** Draws it upright in its box (canvas in page units). */
    fun draw(canvas: android.graphics.Canvas, paint: android.graphics.Paint) {
        val bmp = bitmap ?: return
        val b = box
        val src = android.graphics.Rect(
            (crop.left * bmp.width).toInt(), (crop.top * bmp.height).toInt(),
            kotlin.math.ceil(crop.right * bmp.width).toInt(), kotlin.math.ceil(crop.bottom * bmp.height).toInt(),
        )
        val dst = android.graphics.RectF(b.left, b.top, b.right, b.bottom)
        val c = clip
        if (c == null || c.size < 6) {
            canvas.drawBitmap(bmp, src, dst, paint)
            return
        }
        val path = Path()
        path.moveTo(b.left + c[0] * b.width, b.top + c[1] * b.height)
        for (i in 1 until c.size / 2) path.lineTo(b.left + c[2 * i] * b.width, b.top + c[2 * i + 1] * b.height)
        path.close()
        canvas.save()
        canvas.clipPath(path)
        canvas.drawBitmap(bmp, src, dst, paint)
        canvas.restore()
    }

    companion object {
        val FULL = Bounds(0f, 0f, 1f, 1f)
    }
}

/**
 * Typed text. Lines wrap at [wrapWidth]; the box itself hugs the text (as wide as its longest
 * line, as tall as its lines), so a short note gets a small box.
 * Not opaque: what is under it shows between the letters (the eraser still erases it).
 */
class TextItem private constructor(
    id: Long,
    val text: String,
    /** Font size in page units (points). */
    val size: Float,
    val color: Int,
    /** Where lines wrap; the box is never wider than the text needs. */
    val wrapWidth: Float,
    box: Bounds,
    z: Long,
    locked: Boolean,
    rotation: Float,
    private val layout: android.text.StaticLayout,
    /** Font, style, alignment, list and box (BadNotes' text format). */
    val format: TextFormat,
) : PageObject(id, z, box, locked, rotation) {

    /**
     * A move keeps everything; a resize (new box width) scales the text like a picture: font
     * size and wrap width grow or shrink by the same factor, so the lines break the same way.
     */
    override fun copy(z: Long, box: Bounds, locked: Boolean, rotation: Float): TextItem {
        if (box.width == this.box.width) return of(id, text, size, color, box.left, box.top, wrapWidth, z, locked, rotation, format)
        val k = (box.width / this.box.width).coerceIn(MIN_SIZE / size, MAX_SIZE / size)
        return of(id, text, size * k, color, box.left, box.top, wrapWidth * k, z, locked, rotation, format)
    }

    override fun duplicate(id: Long, z: Long, box: Bounds) = of(id, text, size, color, box.left, box.top, wrapWidth, z, false, rotation, format)

    /** Same text in another colour. */
    fun withColor(newColor: Int) = of(id, text, size, newColor, box.left, box.top, wrapWidth, z, locked, rotation, format)

    /** Same text in another format. */
    fun withFormat(f: TextFormat) = of(id, text, size, color, box.left, box.top, wrapWidth, z, locked, rotation, f)

    /** Same text at another size. */
    fun withSize(s: Float) = of(id, text, s.coerceIn(MIN_SIZE, MAX_SIZE), color, box.left, box.top, wrapWidth, z, locked, rotation, format)

    /** Draws the text upright at its box (canvas in page units). Layouts aren't thread-safe: one at a time. */
    fun draw(canvas: android.graphics.Canvas) {
        val f = format
        if (f.boxed) {
            val r = f.boxRadius
            if (f.boxShadow) canvas.drawRoundRect(box.left + 1f, box.top + 2f, box.right + 1f, box.bottom + 2f, r, r, boxShadowPaint)
            f.boxFill?.let { fill -> boxPaint.color = fill; boxPaint.style = android.graphics.Paint.Style.FILL; canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, r, r, boxPaint) }
            if (f.boxBorderWidth > 0f) {
                boxPaint.color = f.boxBorder ?: 0xFF202124.toInt(); boxPaint.style = android.graphics.Paint.Style.STROKE; boxPaint.strokeWidth = f.boxBorderWidth
                val h = f.boxBorderWidth / 2f
                canvas.drawRoundRect(box.left + h, box.top + h, box.right - h, box.bottom - h, r, r, boxPaint)
            }
        }
        canvas.save()
        canvas.translate(box.left + f.padding, box.top + f.padding)
        synchronized(layout) { layout.draw(canvas) }
        canvas.restore()
    }

    companion object {
        const val MIN_WIDTH = 24f
        const val MIN_SIZE = 4f
        const val MAX_SIZE = 300f

        private val boxPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val boxShadowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x26000000 }

        fun paint(size: Float, color: Int, format: TextFormat = TextFormat()) = android.text.TextPaint(
            android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.SUBPIXEL_TEXT_FLAG or android.graphics.Paint.LINEAR_TEXT_FLAG,
        ).apply {
            textSize = size
            this.color = color
            if (format.font != null || format.bold || format.italic) typeface = TextFonts.typeface(format.font, format.bold, format.italic)
            isUnderlineText = format.underline
            isStrikeThruText = format.strike
        }

        /** The text as shown: each line a bullet or a number for a list. */
        fun shown(text: String, list: Int): String = when (list) {
            TextFormat.LIST_BULLETS -> text.split('\n').joinToString("\n") { "•  $it" }
            TextFormat.LIST_NUMBERS -> text.split('\n').mapIndexed { i, l -> "${i + 1}.  $l" }.joinToString("\n")
            else -> text
        }

        /** Builds the item: lays the text out at [wrapWidth], then fits the box to it. */
        fun of(
            id: Long, text: String, size: Float, color: Int, left: Float, top: Float, wrapWidth: Float, z: Long, locked: Boolean,
            rotation: Float = 0f, format: TextFormat = TextFormat(),
        ): TextItem {
            val wrap = wrapWidth.coerceAtLeast(MIN_WIDTH)
            val pad = format.padding
            val shown = shown(text, format.list)
            val paint = paint(size, color, format)
            val b = android.text.StaticLayout.Builder
                .obtain(shown, 0, shown.length, paint, kotlin.math.ceil(wrap).toInt())
                .setIncludePad(false)
                .setAlignment(
                    when (format.align) {
                        TextFormat.ALIGN_CENTER -> android.text.Layout.Alignment.ALIGN_CENTER
                        TextFormat.ALIGN_RIGHT -> android.text.Layout.Alignment.ALIGN_OPPOSITE
                        else -> android.text.Layout.Alignment.ALIGN_NORMAL
                    },
                )
            format.lineHeight?.let { lh ->
                val fm = paint.fontMetrics
                b.setLineSpacing(size * lh - (fm.descent - fm.ascent), 1f)
            }
            var layout = b.build()
            var widest = 0f
            for (i in 0 until layout.lineCount) widest = maxOf(widest, layout.getLineWidth(i))
            val w = (kotlin.math.ceil(widest) + 2f).coerceIn(size * 0.6f, wrap)
            // centred or right-aligned text lines up within the box it ends up in
            if (format.align != TextFormat.ALIGN_LEFT && kotlin.math.ceil(w).toInt() < kotlin.math.ceil(wrap).toInt()) {
                val again = android.text.StaticLayout.Builder.obtain(shown, 0, shown.length, paint, kotlin.math.ceil(w).toInt())
                    .setIncludePad(false).setAlignment(layout.alignment)
                format.lineHeight?.let { lh -> val fm = paint.fontMetrics; again.setLineSpacing(size * lh - (fm.descent - fm.ascent), 1f) }
                layout = again.build()
            }
            val h = layout.height.toFloat().coerceAtLeast(size)
            return TextItem(id, text, size, color, wrap, Bounds(left, top, left + w + 2 * pad, top + h + 2 * pad), z, locked, rotation, layout, format)
        }
    }
}

/** A built-in vector sticker ([com.badnotes.ink.render.Stickers]), see-through around its shape. */
class StickerItem(id: Long, val name: String, box: Bounds, z: Long = id, locked: Boolean = false, rotation: Float = 0f) :
    PageObject(id, z, box, locked, rotation) {
    override fun copy(z: Long, box: Bounds, locked: Boolean, rotation: Float) = StickerItem(id, name, box, z, locked, rotation)

    override fun duplicate(id: Long, z: Long, box: Bounds) = StickerItem(id, name, box, z, false, rotation)
}

/**
 * A sticky note: coloured paper with typed text. Opaque. Whatever lies fully on it and above
 * it (strokes, text, images, other notes) is its content and moves, arranges and deletes with
 * it; that is worked out when it is selected, so dropping something on a note attaches it.
 */
class StickyItem(
    id: Long,
    val color: Int,
    val text: String,
    box: Bounds,
    z: Long = id,
    locked: Boolean = false,
    rotation: Float = 0f,
    /** Font size of the note's text (grows and shrinks with the note under the lasso). */
    val textSize: Float = TEXT_SIZE,
    /** BadNotes design ([com.badnotes.ink.render.StickyPaper]), or -1: this app's plain square. */
    val style: Int = -1,
    /** Folded down (BadNotes' Collapse): the note's open size (width, height); null when open. */
    val fullSize: Pair<Float, Float>? = null,
) : PageObject(id, z, box, locked, rotation) {
    override val opaque: Boolean get() = fullSize == null

    val collapsed: Boolean get() = fullSize != null

    override fun copy(z: Long, box: Bounds, locked: Boolean, rotation: Float) = StickyItem(id, color, text, box, z, locked, rotation, textSize, style, fullSize)

    override fun duplicate(id: Long, z: Long, box: Bounds) = StickyItem(id, color, text, box, z, false, rotation, textSize, style, fullSize)

    /** Folded to a small square at its top left, or opened back to its size. */
    fun withCollapsed(on: Boolean): StickyItem = when {
        on && fullSize == null -> StickyItem(
            id, color, text, Bounds(box.left, box.top, box.left + FOLDED, box.top + FOLDED), z, locked, rotation, textSize, style,
            box.width to box.height,
        )
        !on && fullSize != null -> StickyItem(
            id, color, text, Bounds(box.left, box.top, box.left + fullSize.first, box.top + fullSize.second), z, locked, rotation, textSize, style,
        )
        else -> this
    }

    /** Same note on paper of another colour. */
    fun withColor(c: Int) = StickyItem(id, c, text, box, z, locked, rotation, textSize, style, fullSize)

    /** Same note in another design. */
    fun withStyle(st: Int) = StickyItem(id, color, text, box, z, locked, rotation, textSize, st, fullSize)

    /** Same note, its text [k] times as big. */
    fun withTextScale(k: Float) = StickyItem(id, color, text, box, z, locked, rotation, (textSize * k).coerceIn(4f, 300f), style, fullSize)

    /** New text; the note grows taller if the text needs it (never shrinks). */
    fun withText(t: String): StickyItem {
        val need = layoutFor(t, textWidth(box.width, style), textSize).height + insetTop(box.width, style) + insetBottom(box.width, style)
        val h = maxOf(box.height, need)
        return StickyItem(id, color, t, Bounds(box.left, box.top, box.right, box.top + h), z, locked, rotation, textSize, style)
    }

    /** True if the stroke lies on this note (its content). */
    fun holds(item: InkItem): Boolean {
        if (rotation == 0f) return holds(item.bounds)
        val f = frame
        val p = item.samples
        val pad = -2f - item.halfWidth
        for (i in 0 until p.size / 2) if (!f.contains(p[2 * i], p[2 * i + 1], pad)) return false
        return true
    }

    /** True if the object lies on this note (its content). */
    fun holds(o: PageObject): Boolean {
        if (rotation == 0f && o.rotation == 0f) return holds(o.bounds)
        val f = frame
        val c = o.frame.corners()
        for (i in 0 until 4) if (!f.contains(c[2 * i], c[2 * i + 1], -2f)) return false
        return true
    }

    private fun holds(b: Bounds): Boolean = box.inset(2f).contains(b)

    private val layout by lazy { layoutFor(text, textWidth(box.width, style), textSize) }
    private val fill by lazy { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = this@StickyItem.color } }

    /** Draws the note upright in its box (canvas in page units). */
    fun draw(canvas: android.graphics.Canvas) {
        val b = box
        if (fullSize != null) {
            // BadNotes' folded note: a square with a turned corner and three lines
            canvas.save()
            canvas.translate(b.left, b.top)
            val k = b.width / FOLDED
            canvas.scale(k, k)
            canvas.drawPath(foldedPaper, fill)
            canvas.drawPath(foldedTurn, foldShade)
            canvas.drawPath(foldedLines, foldLine)
            canvas.restore()
            return
        }
        if (style >= 0) {
            canvas.save()
            canvas.clipRect(b.left, b.top, b.right, b.bottom)
            val lineH = if (text.isNotEmpty() && layout.lineCount > 0) synchronized(layout) { (layout.getLineBottom(0) - layout.getLineTop(0)).toFloat() }
            else textSize * 1.17f
            com.badnotes.ink.render.StickyPaper.draw(canvas, style, color, b.left, b.top, b.width, b.height, lineH)
            canvas.restore()
        } else {
            // Shadow stays within 2 units of the note: what an edit repaints around an object (a
            // larger shadow left a thin line behind when the note was moved).
            canvas.drawRoundRect(b.left + 1f, b.top + 1.5f, b.right + 1f, b.bottom + 1.5f, CORNER, CORNER, shadow)
            canvas.drawRoundRect(b.left, b.top, b.right, b.bottom, CORNER, CORNER, fill)
        }
        if (text.isEmpty()) return
        canvas.save()
        canvas.clipRect(b.left, b.top, b.right, b.bottom)
        canvas.translate(b.left + insetLeft(b.width, style), b.top + insetTop(b.width, style))
        synchronized(layout) { layout.draw(canvas) }
        canvas.restore()
    }

    companion object {
        /** Text inset from the paper's edge (page units). */
        const val PAD = 10f
        const val TEXT_SIZE = 14f
        const val TEXT_COLOR = 0xFF1B1B1F.toInt()
        const val CORNER = 3f
        /** Side of a folded note (BadNotes: 56). */
        const val FOLDED = 56f
        private val foldedPaper = android.graphics.Path().apply { moveTo(4f, 4f); lineTo(52f, 4f); lineTo(52f, 40f); lineTo(40f, 52f); lineTo(4f, 52f); close() }
        private val foldedTurn = android.graphics.Path().apply { moveTo(40f, 52f); lineTo(40f, 40f); lineTo(52f, 40f); close() }
        private val foldedLines = android.graphics.Path().apply { moveTo(12f, 18f); lineTo(44f, 18f); moveTo(12f, 27f); lineTo(44f, 27f); moveTo(12f, 36f); lineTo(32f, 36f) }
        private val foldShade = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x2E000000 }
        private val foldLine = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeWidth = 2.5f; strokeCap = android.graphics.Paint.Cap.ROUND; color = 0x73202124
        }
        private val shadow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x26000000 }

        /** Where a [style] note's text sits inside a note [w] wide. */
        fun insetLeft(w: Float, style: Int) = if (style < 0) PAD else com.badnotes.ink.render.StickyPaper.left(w)
        fun insetTop(w: Float, style: Int) = if (style < 0) PAD else com.badnotes.ink.render.StickyPaper.top(style, w)
        fun insetBottom(w: Float, style: Int) = if (style < 0) PAD else com.badnotes.ink.render.StickyPaper.bottom(style, w)
        fun textWidth(w: Float, style: Int) = w - 2 * insetLeft(w, style)

        private fun layoutFor(text: String, width: Float, size: Float): android.text.StaticLayout {
            val w = kotlin.math.ceil(width).toInt().coerceAtLeast(8)
            return android.text.StaticLayout.Builder
                .obtain(text, 0, text.length, TextItem.paint(size, TEXT_COLOR), w)
                .setIncludePad(false)
                .build()
        }
    }
}

/**
 * For each object (sorted by z), the index in the z-sorted strokes where the strokes above it
 * start. Strokes between two objects form one "band", drawn as before (highlighters, then ink).
 */
fun bandEnds(strokeZ: LongArray, objectZ: LongArray): IntArray {
    val out = IntArray(objectZ.size)
    var i = 0
    for (k in objectZ.indices) {
        while (i < strokeZ.size && strokeZ[i] < objectZ[k]) i++
        out[k] = i
    }
    return out
}

/**
 * A page. Strokes are kept in copy-on-write lists so the render thread can read a consistent
 * snapshot without locking while the edit thread replaces the list.
 */
class Page(
    /**
     * Where the page is in the note (0-based), for page numbers and the page in view. Changes
     * when pages are added, moved or trashed; caches and recordings key pages by [uid] instead.
     */
    index: Int,
    val width: Float,
    val height: Float,
    /** Page of the source PDF drawn underneath, or -1 for plain ruled paper. */
    val pdfPageIndex: Int,
    paper: Paper = Paper.CLASSIC,
    /**
     * Stays the same for the page's whole life in this note (saved). Notes from before pages
     * could change have uid = position, so recordings made then still find their pages.
     */
    val uid: Int = index,
    /** Quarter turns clockwise of the PDF page drawn underneath (Rotate Page); saved. */
    val pdfRotation: Int = 0,
) {
    /** PDF page points → page units, for a turned PDF page; null when not turned. */
    fun pdfToPage(): android.graphics.Matrix? = when (pdfRotation and 3) {
        1 -> floatArrayOf(0f, -1f, width, 1f, 0f, 0f, 0f, 0f, 1f)
        2 -> floatArrayOf(-1f, 0f, width, 0f, -1f, height, 0f, 0f, 1f)
        3 -> floatArrayOf(0f, 1f, 0f, -1f, 0f, height, 0f, 0f, 1f)
        else -> null
    }?.let { android.graphics.Matrix().apply { setValues(it) } }

    @Volatile var index: Int = index
        internal set

    /** A whiteboard's one endless sheet (BadNotes `isBoard`): no edges, its own scrolling and paper. */
    val isBoard: Boolean get() = width >= BOARD_SIDE

    /** Y offset of this page in document space. */
    @Volatile var top: Float = 0f
    /** X offset of this page in document space (see [NoteDocument.layout]). */
    @Volatile var left: Float = 0f

    /** Bookmarked ("Add to Favorites"); saved. */
    @Volatile var favorite: Boolean = false

    private val lock = Any()

    /** The paper (template) under everything; PDF pages show the PDF instead. */
    @Volatile var paper: Paper = paper
        private set

    /** Changes [paper]; bumps [version] so tiles redraw. */
    fun setPaper(value: Paper): Long = synchronized(lock) {
        paper = value
        ++version
        version
    }
    private val grid = SpatialGrid<InkItem>(64f) { it.bounds }

    @Volatile var inks: List<InkItem> = emptyList()
        private set

    /** Placed objects, sorted by z (a page holds few, so lists are scanned directly). */
    @Volatile var objects: List<PageObject> = emptyList()
        private set

    /**
     * Tapes revealed by a tap (tape id → ids of what lies on that tape and is hidden while it is
     * revealed). Not saved: a reopened note has every tape covering again, ready to study.
     */
    @Volatile var revealed: Map<Long, Set<Long>> = emptyMap()
        private set

    /** A recording playing back on this page, or null (see [PagePlayback]). Not saved. */
    @Volatile var playback: PagePlayback? = null
        private set

    /** Changes [playback]; bumps [version] so tiles redraw. */
    fun setPlayback(value: PagePlayback?): Long = synchronized(lock) {
        playback = value
        ++version
        version
    }

    /** Changes [revealed]; bumps [version] so tiles redraw. */
    fun setRevealed(value: Map<Long, Set<Long>>): Long = synchronized(lock) {
        revealed = value
        ++version
        version
    }

    /** Topmost tape strip under (x, y), with a little slack for a finger. */
    fun tapeAt(x: Float, y: Float): InkItem? {
        val area = Bounds(x - 1f, y - 1f, x + 1f, y + 1f)
        return query(area).lastOrNull { it.isTape && it.near(x, y, it.size * 0.5f + 2f) }
    }

    /**
     * What lies on [tape] and was put there after it (strokes, highlights, text, stickers...):
     * hidden while the tape is revealed, so an answer written on the tape makes way for the
     * one under it. Something only partly on the tape stays.
     */
    fun onTape(tape: InkItem): Set<Long> {
        val reach = tape.size * 0.5f + 1f
        val area = tape.bounds.inset(reach)
        val out = HashSet<Long>()
        for (it in query(area)) {
            if (it.z <= tape.z || it.id == tape.id || !area.contains(it.bounds)) continue
            val p = it.samples
            var all = true
            var i = 0
            while (i < p.size) {
                if (!tape.near(p[i], p[i + 1], reach)) { all = false; break }
                i += 2
            }
            if (all) out += it.id
        }
        for (o in objects) {
            if (o.z <= tape.z || !area.contains(o.bounds)) continue
            val b = o.bounds
            if (tape.near(b.left, b.top, reach) && tape.near(b.right, b.top, reach) &&
                tape.near(b.left, b.bottom, reach) && tape.near(b.right, b.bottom, reach) &&
                tape.near(b.centerX, b.centerY, reach)
            ) out += o.id
        }
        return out
    }
    @Volatile var version: Long = 0L
        private set

    val pageBounds: Bounds get() = Bounds(0f, 0f, width, height)

    fun update(removed: Collection<InkItem>, added: Collection<InkItem>): Long = synchronized(lock) {
        var list = inks
        if (removed.isNotEmpty()) {
            val ids = removed.mapTo(HashSet()) { it.id }
            list = list.filterNot { it.id in ids }
            removed.forEach(grid::remove)
        }
        if (added.isNotEmpty()) {
            val last = list.lastOrNull()
            val appendOnly = last == null || added.all { it.z > last.z }
            list = if (appendOnly) {
                list + added.sortedWith(ORDER)
            } else {
                // Binary-insert into the already sorted list (eraser edits replace strokes in place).
                val out = ArrayList<InkItem>(list.size + added.size)
                out.addAll(list)
                for (item in added) {
                    val i = out.binarySearch(item, ORDER)
                    out.add(if (i < 0) -i - 1 else i, item)
                }
                out
            }
            added.forEach(grid::insert)
        }
        inks = list
        ++version
        version
    }

    /** Replaces objects by id ([removed] first, then [added]). */
    fun updateObjects(removed: Collection<PageObject>, added: Collection<PageObject>): Long = synchronized(lock) {
        val ids = removed.mapTo(HashSet()) { it.id }
        objects = (objects.filterNot { it.id in ids } + added).sortedWith(OBJECT_ORDER)
        ++version
        version
    }

    /** Topmost object under (x, y) (page units), optionally skipping locked ones. */
    fun objectAt(x: Float, y: Float, includeLocked: Boolean): PageObject? =
        objects.lastOrNull { (includeLocked || !it.locked) && it.hit(x, y) }

    /** Lowest z on the page (strokes and objects), for Send to Back. */
    fun minZ(): Long = minOf(inks.firstOrNull()?.z ?: Long.MAX_VALUE, objects.firstOrNull()?.z ?: Long.MAX_VALUE)
        .let { if (it == Long.MAX_VALUE) 0L else it }

    /** Items whose bounds touch [area], in paint order. */
    fun query(area: Bounds): List<InkItem> = synchronized(lock) { grid.query(area) }.sortedWith(ORDER)

    fun clearAll() = synchronized(lock) {
        inks = emptyList()
        objects = emptyList()
        grid.clear()
        ++version
    }

    companion object {
        val ORDER: Comparator<InkItem> = compareBy<InkItem>({ it.z }, { it.id })
        val OBJECT_ORDER: Comparator<PageObject> = compareBy<PageObject>({ it.z }, { it.id })
    }
}

/** How the pages are laid out: a column, a row (Horizontal scrolling), or two by two like a book. */
enum class PageLayout { VERTICAL, HORIZONTAL, TWO_PAGES, TWO_PAGES_COVER }

/** A page moved to the note's trash: [from] is where it was, to put it back there. */
class TrashedPage(val page: Page, val from: Int, val time: Long)

class NoteDocument(
    val id: String,
    val title: String,
    val dir: File,
    pages: List<Page>,
    val pdfFile: File?,
    trash: List<TrashedPage> = emptyList(),
) {
    /** Space between pages one after another (scrolling up/down or sideways). */
    val gap = 14f

    /** The pages in order. Replaced as a whole (copy-on-write) when pages are added, moved or trashed. */
    @Volatile var pages: List<Page> = pages
        private set

    /** Pages in the trash, newest last (saved with the note). */
    @Volatile var trash: List<TrashedPage> = trash
        private set

    @Volatile var width: Float = 595f
        private set
    @Volatile var height: Float = 0f
        private set

    /** Widest and tallest page (fitting the screen in a row). */
    @Volatile var maxPageWidth: Float = 595f
        private set
    @Volatile var maxPageHeight: Float = 842f
        private set

    /** The layout in use (see [PageLayout]); the view picks it from the note's settings and its width. */
    @Volatile var mode: PageLayout = PageLayout.VERTICAL
        private set

    /** This note's scrolling direction: true = horizontal, false = vertical, null = the app default (saved). */
    @Volatile var horizontalScroll: Boolean? = null
    /** Two pages side by side on a wide screen (saved). */
    @Volatile var twoPages: Boolean = false
    /** With two pages: the first page alone, like a book's cover (saved). */
    @Volatile var coverAlone: Boolean = false

    /** A whiteboard: one endless sheet. Only whiteboards get the free scrolling; notebooks are untouched. */
    val isBoard: Boolean get() = pages.size == 1 && pages[0].isBoard

    fun setMode(value: PageLayout) {
        synchronized(this) {
            if (mode == value) return
            mode = value
            layout()
        }
    }

    /** Bumped on every change of the page list (UI listens through the editor). */
    @Volatile var layoutVersion: Long = 0L
        private set

    private var byUid: Map<Int, Page> = emptyMap()

    init {
        layout()
    }

    /** New page list (and trash): positions, offsets and size are worked out again. */
    fun setPages(pages: List<Page>, trash: List<TrashedPage> = this.trash) {
        synchronized(this) {
            this.pages = pages
            this.trash = trash
            layout()
        }
    }

    private fun layout() {
        val list = pages
        for ((i, p) in list.withIndex()) p.index = i
        val maxW = list.maxOfOrNull { it.width } ?: 595f
        val maxH = list.maxOfOrNull { it.height } ?: 842f
        maxPageWidth = maxW
        maxPageHeight = maxH
        when (mode) {
            PageLayout.VERTICAL -> {
                var y = 0f
                for (p in list) {
                    p.top = y
                    p.left = (maxW - p.width) / 2f
                    y += p.height + gap
                }
                width = maxW
                height = (y - gap).coerceAtLeast(0f)
            }
            PageLayout.HORIZONTAL -> {
                var x = 0f
                for (p in list) {
                    p.left = x
                    p.top = (maxH - p.height) / 2f
                    x += p.width + gap
                }
                width = (x - gap).coerceAtLeast(0f)
                height = maxH
            }
            PageLayout.TWO_PAGES, PageLayout.TWO_PAGES_COVER -> {
                // Book spreads: the left page against the spine, the right one after it. With a
                // cover, page 1 sits alone on the right, then 2-3, 4-5...
                val spine = BOOK_GAP
                var y = 0f
                var i = 0
                val cover = mode == PageLayout.TWO_PAGES_COVER
                while (i < list.size) {
                    val leftPage = if (cover && i == 0) null else list[i]
                    val rightPage = if (leftPage == null) list[0] else list.getOrNull(i + 1)
                    var rowH = 0f
                    leftPage?.let { p -> p.left = maxW - p.width; p.top = y; rowH = maxOf(rowH, p.height) }
                    rightPage?.let { p -> p.left = maxW + spine; p.top = y; rowH = maxOf(rowH, p.height) }
                    i += if (leftPage == null) 1 else 2
                    y += rowH + ROW_GAP
                }
                width = maxW * 2f + spine
                height = (y - ROW_GAP).coerceAtLeast(0f)
            }
        }
        byUid = HashMap<Int, Page>(list.size * 2 + trash.size * 2).apply {
            for (t in trash) put(t.page.uid, t.page)
            for (p in list) put(p.uid, p)
        }
        layoutVersion++
    }

    /** The page with this [Page.uid] (in the note or its trash), or null. */
    fun page(uid: Int): Page? = byUid[uid]

    /** A uid no page of this note (or its trash) has. */
    fun newUid(): Int = maxOf(pages.maxOfOrNull { it.uid } ?: -1, trash.maxOfOrNull { it.page.uid } ?: -1) + 1

    /** Left edge of a page in document space. */
    fun pageLeft(p: Page): Float = p.left

    fun pageAt(docX: Float, docY: Float): Page? = pages.firstOrNull { p ->
        val l = pageLeft(p)
        docX >= l && docX <= l + p.width && docY >= p.top && docY <= p.top + p.height
    }

    fun nearestPage(docY: Float): Page? = pages.minByOrNull { p ->
        when {
            docY < p.top -> p.top - docY
            docY > p.top + p.height -> docY - p.top - p.height
            else -> 0f
        }
    }

    /** The page nearest to (docX, docY) (distance to its edges). */
    fun nearestPage(docX: Float, docY: Float): Page? = pages.minByOrNull { p ->
        val dx = maxOf(p.left - docX, 0f, docX - p.left - p.width)
        val dy = maxOf(p.top - docY, 0f, docY - p.top - p.height)
        dx * dx + dy * dy
    }

    companion object {
        /** Space between the two pages of a spread (the spine). */
        const val BOOK_GAP = 3f
        /** Space between one spread and the next (small, but they don't touch). */
        const val ROW_GAP = 10f
        private val ids = AtomicLong(System.currentTimeMillis() * 1000)
        fun nextId(): Long = ids.incrementAndGet()

        /** After loading a note, make sure new ids paint above everything loaded. */
        fun ensureIdsAbove(value: Long) {
            ids.updateAndGet { maxOf(it, value) }
        }
    }
}

/** Masks bigger than this are clipped per drawn area instead of whole (see [InkItem.clipPathFor]). */
private const val LOCAL_MASK_POINTS = 96


/** Each side of a whiteboard's sheet in page units (about 34 A4 widths); its middle is where it opens. */
const val BOARD_SIDE = 20000f
