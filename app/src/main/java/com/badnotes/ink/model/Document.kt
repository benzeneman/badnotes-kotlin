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
) {
    val layer: Layer = if (tool == Tool.HIGHLIGHTER) Layer.HIGHLIGHT else Layer.INK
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

    fun withMask(mask: List<EraseMask>, coverage: BooleanArray) =
        InkItem(NoteDocument.nextId(), z, tool, color, size, stroke, taperStart, taperEnd, mask, samples, coverage)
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

/** A picture placed on the page. It sits between the PDF/paper and the highlighter layer. */
class ImageItem(
    val id: Long,
    val fileName: String,
    val bounds: Bounds,
) {
    /** Decoded (already downsampled) bitmap, filled in off the main thread. */
    @Volatile var bitmap: Bitmap? = null
}

/**
 * A page. Strokes are kept in copy-on-write lists so the render thread can read a consistent
 * snapshot without locking while the edit thread replaces the list.
 */
class Page(
    val index: Int,
    val width: Float,
    val height: Float,
    /** Page of the source PDF drawn underneath, or -1 for plain ruled paper. */
    val pdfPageIndex: Int,
) {
    /** Y offset of this page in document space (pages are stacked vertically). */
    var top: Float = 0f

    private val lock = Any()
    private val grid = SpatialGrid<InkItem>(64f) { it.bounds }

    @Volatile var inks: List<InkItem> = emptyList()
        private set

    @Volatile var images: List<ImageItem> = emptyList()
        private set

    /** Bumped on every change. Tiles remember which version they show. */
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

    fun addImage(image: ImageItem): Long = synchronized(lock) {
        images = images + image
        ++version
        version
    }

    fun removeImage(id: Long): Long = synchronized(lock) {
        images = images.filterNot { it.id == id }
        ++version
        version
    }

    /** Items whose bounds touch [area], in paint order. */
    fun query(area: Bounds): List<InkItem> = synchronized(lock) { grid.query(area) }.sortedWith(ORDER)

    fun clearAll() = synchronized(lock) {
        inks = emptyList()
        images = emptyList()
        grid.clear()
        ++version
    }

    companion object {
        val ORDER: Comparator<InkItem> = compareBy<InkItem>({ it.z }, { it.id })
    }
}

class NoteDocument(
    val id: String,
    val title: String,
    val dir: File,
    val pages: List<Page>,
    val pdfFile: File?,
) {
    val gap = 24f
    val width: Float = pages.maxOfOrNull { it.width } ?: 595f
    val height: Float

    init {
        var y = 0f
        for (p in pages) {
            p.top = y
            y += p.height + gap
        }
        height = (y - gap).coerceAtLeast(0f)
    }

    /** Left edge of a page in document space (pages are centred horizontally). */
    fun pageLeft(p: Page): Float = (width - p.width) / 2f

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

    companion object {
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
