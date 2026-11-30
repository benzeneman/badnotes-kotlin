package com.badnotes.ink.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.util.LruCache
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.Layer
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.pdf.PdfEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow

/** Tile address: page, zoom level (pixels per unit = 2^level) and grid cell. */
data class TileKey(val page: Int, val level: Int, val tx: Int, val ty: Int)

/** Installed tiles are never drawn into again: edits produce a new bitmap (no tearing). */
class Tile(val key: TileKey, val bitmap: Bitmap, val version: Long, val stale: Boolean)

/**
 * Page tiles cached as bitmaps (LRU by bytes). Background workers render missing/dirty tiles:
 * PDF first (PDFium straight into the bitmap), then images, highlighter (multiply) and ink.
 */
class TileCache(
    private val doc: NoteDocument,
    private val pdf: () -> PdfEngine?,
    maxBytes: Int,
    /** Called (any thread) when a tile finished rendering, so the scene can redraw. */
    private val onTileReady: () -> Unit,
) {
    private val lru = object : LruCache<TileKey, Tile>(maxBytes) {
        override fun sizeOf(key: TileKey, value: Tile) = value.bitmap.byteCount
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(
        (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 4),
    ))
    private val inFlight = ConcurrentHashMap.newKeySet<TileKey>()

    operator fun get(key: TileKey): Tile? = lru.get(key)

    fun resize(maxBytes: Int) = lru.resize(maxBytes)

    fun trim() = lru.trimToSize(lru.maxSize() / 2)

    /** Queue a render for [key]; duplicates are ignored. */
    fun request(key: TileKey) {
        if (!inFlight.add(key)) return
        scope.launch {
            val again = try {
                render(key)
            } finally {
                inFlight.remove(key)
            }
            onTileReady()
            if (again) request(key) // content changed while rendering
        }
    }

    /** Returns true when the page changed during the render and the tile must be redone. */
    private fun render(key: TileKey): Boolean {
        val page = doc.pages.getOrNull(key.page) ?: return false
        val version = page.version
        val ppu = ppu(key.level)
        val units = TILE_PX / ppu
        val clip = Bounds(key.tx * units, key.ty * units, (key.tx + 1) * units, (key.ty + 1) * units)
        if (!clip.intersects(page.pageBounds)) return false
        val engine = if (page.pdfPageIndex >= 0) (pdf() ?: return false) else null

        val bitmap = Bitmap.createBitmap(TILE_PX.toInt(), TILE_PX.toInt(), Bitmap.Config.ARGB_8888)
        val m = PageRenderer.tileMatrix(ppu, key.tx * TILE_PX, key.ty * TILE_PX, Matrix())
        var paperDrawn = false
        if (engine != null) {
            engine.render(page.pdfPageIndex, bitmap, m)
            paperDrawn = true
        }
        PageRenderer.draw(Canvas(bitmap), page, m, clip, paperDrawn)
        bitmap.prepareToDraw()

        synchronized(lru) {
            val existing = lru.get(key)
            if (existing == null || version >= existing.version) {
                lru.put(key, Tile(key, bitmap, version, stale = page.version != version))
            }
        }
        return page.version != version
    }

    /**
     * Fast path after a pen stroke: copy each affected tile and draw only the new stroke on top
     * (exact for ink, which is the top layer). Highlighter is approximated and re-rendered exactly.
     */
    fun onStrokeAdded(page: Page, item: InkItem, versionBefore: Long, versionAfter: Long) {
        val m = Matrix()
        for (tile in tilesOf(page.index, item.bounds)) {
            if (tile.stale || tile.version != versionBefore) {
                markStale(tile)
                continue
            }
            val copy = tile.bitmap.copy(Bitmap.Config.ARGB_8888, true) ?: continue
            PageRenderer.drawSingle(Canvas(copy), item, PageRenderer.tileMatrix(ppu(tile.key.level), tile.key.tx * TILE_PX, tile.key.ty * TILE_PX, m))
            copy.prepareToDraw()
            val exact = item.layer == Layer.INK
            synchronized(lru) { lru.put(tile.key, Tile(tile.key, copy, versionAfter, stale = !exact)) }
            if (!exact) request(tile.key)
        }
    }

    /** Marks tiles touching [area] dirty; they stay visible until their replacement is ready. */
    fun invalidate(page: Page, area: Bounds) {
        if (area.isEmpty && area.width <= 0f) return
        for (tile in tilesOf(page.index, area.inset(2f))) markStale(tile)
    }

    fun invalidatePage(page: Page) = invalidate(page, page.pageBounds.inset(4f))

    private fun markStale(tile: Tile) {
        synchronized(lru) {
            if (lru.get(tile.key) === tile) lru.put(tile.key, Tile(tile.key, tile.bitmap, tile.version, stale = true))
        }
        request(tile.key)
    }

    private fun tilesOf(pageIndex: Int, area: Bounds): List<Tile> =
        lru.snapshot().values.filter { t ->
            if (t.key.page != pageIndex) return@filter false
            val units = TILE_PX / ppu(t.key.level)
            Bounds(t.key.tx * units, t.key.ty * units, (t.key.tx + 1) * units, (t.key.ty + 1) * units).intersects(area)
        }

    fun close() {
        scope.cancel()
        lru.evictAll()
    }

    companion object {
        const val TILE_PX = 256f
        const val MIN_LEVEL = -3
        const val MAX_LEVEL = 6

        fun ppu(level: Int): Float = 2f.pow(level)

        /** Smallest level whose resolution is >= the on-screen scale (tiles are drawn down, so crisp). */
        fun levelFor(scale: Float): Int = ceil(ln(scale.toDouble()) / ln(2.0) - 1e-4).toInt().coerceIn(MIN_LEVEL, MAX_LEVEL)

        fun tileRange(level: Int, area: Bounds): IntArray {
            val units = TILE_PX / ppu(level)
            return intArrayOf(
                floor(area.left / units).toInt(), floor(area.top / units).toInt(),
                floor((area.right - 1e-3f) / units).toInt(), floor((area.bottom - 1e-3f) / units).toInt(),
            )
        }
    }
}
