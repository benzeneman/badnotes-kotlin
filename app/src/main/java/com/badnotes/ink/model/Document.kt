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

    /** Union of all eraser capsules as one path (page units), built once on first use. */
    val clipPath: Path? by lazy { if (eraseMask.isEmpty()) null else EraseMask.toPath(eraseMask) }

    /**
     * Per-sample "erased" flags (a sample counts as erased once the eraser covered it with a
     * quarter line-width to spare). Built once from the masks after loading, then updated
     * incrementally by the eraser, so erasing cost stays the same however long you scribble.
     */
    val coverage: BooleanArray by lazy {
        coverageSeed ?: run {
            val p = samples
            BooleanArray(p.size / 2) { i ->
                eraseMask.isNotEmpty() && EraseMask.covers(eraseMask, p[2 * i], p[2 * i + 1], size * 0.25f)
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

    fun translated(dx: Float, dy: Float) =
        EraseMask(radius, FloatArray(points.size) { i -> points[i] + if (i % 2 == 0) dx else dy })

    companion object {
        /**
         * Builds the swept-circle union. Every circle and segment quad is added with the same
         * (counter-clockwise) orientation, so the default non-zero winding fill is their union.
         */
        fun toPath(masks: List<EraseMask>): Path {
            val path = Path()
            for (m in masks) {
                val r = m.radius
                val p = m.points
                for (i in 0 until m.pointCount) path.addCircle(p[2 * i], p[2 * i + 1], r, Path.Direction.CCW)
                for (i in 1 until m.pointCount) {
                    val ax = p[2 * i - 2]; val ay = p[2 * i - 1]
                    val bx = p[2 * i]; val by = p[2 * i + 1]
                    val dx = bx - ax; val dy = by - ay
                    val len = kotlin.math.hypot(dx, dy)
                    if (len < 1e-4f) continue
                    val nx = -dy / len * r
                    val ny = dx / len * r
                    path.moveTo(ax + nx, ay + ny)
                    path.lineTo(bx + nx, by + ny)
                    path.lineTo(bx - nx, by - ny)
                    path.lineTo(ax - nx, ay - ny)
                    path.close()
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

        /** Distance from (x, y) to the nearest erased point minus... i.e. is (x, y) at least [margin] inside? */
        fun covers(masks: List<EraseMask>, x: Float, y: Float, margin: Float): Boolean {
            for (m in masks) {
                val p = m.points
                val limit = m.radius - margin
                if (limit < 0f) continue
                if (m.pointCount == 1 && kotlin.math.hypot(x - p[0], y - p[1]) <= limit) return true
                for (i in 1 until m.pointCount) {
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
