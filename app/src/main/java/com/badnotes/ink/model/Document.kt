package com.badnotes.ink.model

import android.graphics.Bitmap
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
) {
    val layer: Layer = if (tool == Tool.HIGHLIGHTER) Layer.HIGHLIGHT else Layer.INK
    val bounds: Bounds = stroke.shape.computeBoundingBox()
        ?.let { Bounds(it.xMin, it.yMin, it.xMax, it.yMax) } ?: Bounds.EMPTY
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
            list = if (appendOnly) list + added.sortedWith(ORDER) else (list + added).sortedWith(ORDER)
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
