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
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow

/** Tile address: page, zoom level (pixels per unit = 2^level) and grid cell. */
data class TileKey(val page: Int, val level: Int, val tx: Int, val ty: Int)

/**
 * A rendered tile. The bitmap is [TileCache.TILE_PX] + 2 × [TileCache.PAD] pixels wide: one extra
 * pixel of real content on every side, so filtered (scaled) drawing never samples past the edge
 * and neighbouring tiles join without hairline seams.
 * Installed tiles are never drawn into again: edits produce a new bitmap (no tearing).
 */
class Tile(
    val key: TileKey,
    val bitmap: Bitmap,
    val version: Long,
    val stale: Boolean,
    /**
     * PDF pages only: the same tile with just the PDF page (no ink), kept so the precise eraser
     * can repaint an erased spot without asking PDFium to render the whole tile again.
     */
    val bg: Bitmap? = null,
)

/**
 * Page tiles cached as bitmaps (LRU by bytes), rendered by background workers:
 * PDF first (PDFium straight into the bitmap), then images, highlighter (multiply) and ink.
 *
 * Requests are served newest-first: while zooming/scrolling, the tiles for what is on screen
 * right now are rendered before older requests, and the queue is capped so stale requests from
 * a view the user already left are dropped instead of blocking the workers.
 */
class TileCache(
    private val doc: NoteDocument,
    private val pdf: () -> PdfEngine?,
    maxBytes: Int,
    /** Called (any thread) when a tile finished rendering, so the scene can redraw. */
    private val onTileReady: () -> Unit,
) {
    private val lru = object : LruCache<TileKey, Tile>(maxBytes) {
        override fun sizeOf(key: TileKey, value: Tile) = value.bitmap.byteCount + (value.bg?.byteCount ?: 0)

        override fun entryRemoved(evicted: Boolean, key: TileKey, oldValue: Tile, newValue: Tile?) {
            if (newValue?.bitmap !== oldValue.bitmap) recycleLater(oldValue.bitmap)
            val bg = oldValue.bg
            if (bg != null && newValue?.bg !== bg) recycleLater(bg)
        }
    }

    // ---- bitmap pool: tile bitmaps are 1 MB each; reusing them avoids a stream of native
    // allocations (and the NativeAlloc GC pauses they trigger) while zooming and erasing. ----

    private class Pooled(val bitmap: Bitmap, val since: Long)

    private val pool = ArrayDeque<Pooled>()

    private fun recycleLater(bitmap: Bitmap) {
        if (!bitmap.isMutable || bitmap.isRecycled) return
        synchronized(pool) {
            if (pool.size < POOL_MAX) pool.addLast(Pooled(bitmap, android.os.SystemClock.uptimeMillis()))
        }
    }

    /** A cleared tile-sized bitmap: reused if one left the cache over a second ago (so no frame still draws it). */
    private fun obtainBitmap(): Bitmap {
        val size = (TILE_PX + 2 * PAD).toInt()
        val now = android.os.SystemClock.uptimeMillis()
        val reused = synchronized(pool) {
            val first = pool.firstOrNull()
            if (first != null && now - first.since > 1000) pool.removeFirst().bitmap else null
        }
        if (reused != null && reused.width == size && reused.height == size && !reused.isRecycled) {
            reused.eraseColor(0)
            return reused
        }
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    }

    private val workers = (Runtime.getRuntime().availableProcessors() - 3).coerceIn(2, 4)

    /**
     * Tile workers run at background priority: heavy pages keep them busy, and they must never
     * take CPU from the UI thread or the render thread (that is what made zooming stutter).
     */
    private val executor = java.util.concurrent.Executors.newFixedThreadPool(workers) { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "bn-tiles")
    }
    private val scope = CoroutineScope(SupervisorJob() + executor.asCoroutineDispatcher())

    // LIFO request queue (guarded by itself) + a wake-up signal for the workers.
    private val queue = LinkedHashSet<TileKey>()
    private val running = HashSet<TileKey>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    init {
        repeat(workers) {
            scope.launch {
                while (true) {
                    val key = take()
                    if (key == null) {
                        wake.receive()
                        continue
                    }
                    var again = false
                    try {
                        again = render(key)
                    } catch (t: Throwable) {
                        android.util.Log.w("TileCache", "tile $key failed", t)
                    } finally {
                        synchronized(queue) { running.remove(key) }
                    }
                    onTileReady()
                    if (again) request(key)
                }
            }
        }
    }

    private fun take(): TileKey? = synchronized(queue) {
        val key = queue.lastOrNull() ?: return null
        queue.remove(key)
        running.add(key)
        key
    }

    operator fun get(key: TileKey): Tile? = lru.get(key)

    /**
     * Zoom level the scene is drawing right now (set every frame). Edits only keep tiles of this
     * level current; tiles of other levels are dropped instead of being re-rendered unseen.
     */
    @Volatile var activeLevel: Int = Int.MIN_VALUE

    /** A second level shown at the same time (the Zoom Window's panel), or MIN_VALUE. */
    @Volatile var secondLevel: Int = Int.MIN_VALUE

    /** The drawn level and the one below it (cheap: 1/4 the tiles) stay current as zoom fallback. */
    private fun isMaintained(level: Int) =
        activeLevel == Int.MIN_VALUE || level == activeLevel || level == activeLevel - 1 ||
            (secondLevel != Int.MIN_VALUE && (level == secondLevel || level == secondLevel - 1))

    private fun dropIfInactive(tile: Tile): Boolean {
        if (isMaintained(tile.key.level)) return false
        synchronized(lru) { if (lru.get(tile.key) === tile) lru.remove(tile.key) }
        return true
    }

    fun resize(maxBytes: Int) = lru.resize(maxBytes)

    fun trim() = lru.trimToSize(lru.maxSize() / 2)

    /** Queue a render for [key] (moves it to the front if already queued). */
    fun request(key: TileKey) {
        synchronized(queue) {
            if (key in running) return
            queue.remove(key)
            queue.add(key)
            while (queue.size > MAX_QUEUE) queue.remove(queue.first())
        }
        wake.trySend(Unit)
    }

    /** All cached tiles, copied once per frame by the scene (not once per check). */
    fun frameTiles(): Collection<Tile> = lru.snapshot().values

    /** True when every tile in [tiles] touching [area] of [page] shows [version] or newer. */
    fun isUpToDate(tiles: Collection<Tile>, page: Page, area: Bounds, version: Long): Boolean {
        for (t in tiles) {
            if (t.key.page != page.uid) continue
            if (activeLevel != Int.MIN_VALUE && t.key.level != activeLevel && t.key.level != secondLevel) continue // only what is on screen
            val units = TILE_PX / ppu(t.key.level)
            val l = t.key.tx * units
            val tp = t.key.ty * units
            if (l > area.right || l + units < area.left || tp > area.bottom || tp + units < area.top) continue
            if (t.stale || t.version < version) return false
        }
        return true
    }

    /** Returns true when the page changed during the render and the tile must be redone. */
    private fun render(key: TileKey): Boolean {
        val page = doc.page(key.page) ?: return false
        val version = page.version
        val ppu = ppu(key.level)
        val units = TILE_PX / ppu
        val pad = PAD / ppu
        val area = Bounds(key.tx * units, key.ty * units, (key.tx + 1) * units, (key.ty + 1) * units)
        if (!area.intersects(page.pageBounds)) return false
        val engine = if (page.pdfPageIndex >= 0) (pdf() ?: return false) else null

        val bitmap = obtainBitmap()
        val m = matrixFor(key, Matrix())
        var paperDrawn = false
        var bg: Bitmap? = null
        var reusedBg = false
        if (engine != null) {
            // Reuse this tile's PDF-only layer when there is one (PDF pixels never change).
            val old = lru.get(key)?.bg
            if (old != null && !old.isRecycled) {
                bg = old
                reusedBg = true
            } else {
                bg = obtainBitmap()
                engine.render(page, bg, m)
            }
            Canvas(bitmap).drawBitmap(bg, 0f, 0f, null)
            paperDrawn = true
        }
        PageRenderer.draw(Canvas(bitmap), page, m, area.inset(pad), paperDrawn, invert = PageRenderer.inverts(page))

        // The page may have changed while this (slow) render ran. Erases since then are patched
        // on top instead of starting over: on a heavy page re-rendering from scratch never
        // caught up with a running eraser and kept every worker busy.
        var bmp = bitmap
        var ver = version
        var tries = 0
        while (true) {
            val r = catchUp(key, page, bmp, bg, ver) ?: break
            if (r.first !== bmp) recycleLater(bmp)
            bmp = r.first
            ver = r.second
            if (++tries >= 6) break
        }
        bmp.prepareToDraw()

        var redo = false
        synchronized(lru) {
            val existing = lru.get(key)
            if (existing == null || ver >= existing.version) {
                // A reused PDF layer whose tile was evicted meanwhile may be back in the pool: don't keep it.
                val keepBg = if (bg != null && reusedBg && existing?.bg !== bg) null else bg
                // Still behind? Fine if only erases are missing: their patch reaches this tile
                // (they log before patching). Anything else needs a real re-render.
                val behind = page.version != ver
                val stale = behind && (hasLogAfter(key.page, ver) || (lastOtherChange[key.page] ?: -1L) > ver)
                lru.put(key, Tile(key, bmp, ver, stale = stale, bg = keepBg))
                redo = stale
            } else {
                recycleLater(bmp)
                if (bg != null && !reusedBg) recycleLater(bg)
            }
        }
        return redo
    }

    // ---- erase log: what each recent precise-erase batch repainted, so any tile that is a few
    // page versions behind can be brought up to date by repainting just those spots. ----

    private class EraseEdit(val after: Long, val area: Bounds, val clip: android.graphics.Path)

    /** Per page, ascending by version. Guarded by [lru]. */
    private val eraseLog = HashMap<Int, ArrayDeque<EraseEdit>>()

    /** Per page, the newest version made by something other than a logged erase. Guarded by [lru]. */
    private val lastOtherChange = HashMap<Int, Long>()

    private fun noteOtherChange(pageIndex: Int, version: Long) = synchronized(lru) {
        if ((lastOtherChange[pageIndex] ?: -1L) < version) lastOtherChange[pageIndex] = version
    }

    private fun hasLogAfter(pageIndex: Int, version: Long): Boolean =
        (eraseLog[pageIndex]?.lastOrNull()?.after ?: -1L) > version

    /**
     * Logged erases right after [from], one per page version with no gap: a version missing from
     * the log was some other change (stroke, undo, ...), which only a real re-render can show.
     */
    private fun editsAfter(pageIndex: Int, from: Long): List<EraseEdit> = synchronized(lru) {
        val log = eraseLog[pageIndex] ?: return emptyList()
        val out = ArrayList<EraseEdit>()
        var next = from + 1
        for (e in log) {
            if (e.after < next) continue
            if (e.after != next) break
            out += e
            next++
        }
        out
    }

    /**
     * Repaints onto a copy of [src] (version [from]) every logged erase since then that touches
     * this tile, with the page as it is now. Returns the bitmap (the same one when no erase
     * touched the tile) and the version it now shows, or null when there is nothing to apply.
     */
    private fun catchUp(key: TileKey, page: Page, src: Bitmap, bg: Bitmap?, from: Long): Pair<Bitmap, Long>? {
        val edits = editsAfter(key.page, from)
        if (edits.isEmpty()) return null
        val reached = edits.last().after
        val units = TILE_PX / ppu(key.level)
        val pad = PAD / ppu(key.level)
        val tileArea = Bounds(key.tx * units, key.ty * units, (key.tx + 1) * units, (key.ty + 1) * units).inset(pad)
        val clip = android.graphics.Path()
        var region = Bounds.EMPTY
        for (e in edits) {
            if (!e.area.intersects(tileArea)) continue
            clip.addPath(e.clip)
            region = region.union(e.area)
        }
        if (region.isEmpty && region.width <= 0f) return src to reached
        region = Bounds(
            maxOf(region.left, tileArea.left), maxOf(region.top, tileArea.top),
            minOf(region.right, tileArea.right), minOf(region.bottom, tileArea.bottom),
        )
        if (region.isEmpty) return src to reached
        if (page.pdfPageIndex >= 0 && (bg == null || bg.isRecycled)) return null
        val m = matrixFor(key, Matrix())
        val tilePath = android.graphics.Path()
        clip.transform(m, tilePath)
        val copy = obtainBitmap()
        val c = Canvas(copy)
        c.drawBitmap(src, 0f, 0f, null)
        // Redraw the region into a layer, then cut the layer to the erased shape once. Clipping
        // every draw to the shape separately let the paper show through at the anti-aliased
        // edge (a light outline left behind when erasing ink over an image).
        val px = android.graphics.RectF(region.left, region.top, region.right, region.bottom)
        m.mapRect(px)
        px.set(kotlin.math.floor(px.left), kotlin.math.floor(px.top), kotlin.math.ceil(px.right), kotlin.math.ceil(px.bottom))
        c.saveLayer(px, null)
        c.clipRect(px)
        // PDF page: put the untouched PDF pixels back first, then redraw what is left on top.
        if (bg != null) c.drawBitmap(bg, 0f, 0f, srcPaint)
        PageRenderer.draw(c, page, m, region, paperDrawn = bg != null, invert = PageRenderer.inverts(page))
        tilePath.fillType = android.graphics.Path.FillType.INVERSE_WINDING
        c.drawPath(tilePath, clearPaint)
        c.restore()
        return copy to reached
    }

    /**
     * Fast path after a pen stroke: copy each affected tile and draw only the new stroke on top
     * (exact for ink, which is the top layer). Highlighter is approximated and re-rendered exactly.
     */
    fun onStrokeAdded(page: Page, item: InkItem, versionBefore: Long, versionAfter: Long) {
        noteOtherChange(page.uid, versionAfter)
        val m = Matrix()
        val exact = item.layer == Layer.INK && item.eraseMask.isEmpty()
        for (tile in tilesOf(page.uid, item.bounds)) {
            // Highlighter/masked strokes are shown by the scene's pending overlay until the exact
            // re-render lands, so they are never blended into a tile twice.
            if (!exact || tile.stale || tile.version != versionBefore) {
                markStale(tile)
                continue
            }
            val copy = obtainBitmap()
            Canvas(copy).drawBitmap(tile.bitmap, 0f, 0f, null)
            PageRenderer.drawSingle(Canvas(copy), item, matrixFor(tile.key, m), PageRenderer.inverts(page))
            copy.prepareToDraw()
            synchronized(lru) { lru.put(tile.key, Tile(tile.key, copy, versionAfter, stale = false, bg = tile.bg)) }
        }
    }

    /**
     * Precise-eraser fast path (edit thread): the page only changed inside the swept polyline
     * (plus the last specks of strokes removed entirely). Each affected tile is copied and just
     * that region is redrawn (paper, images, remaining strokes), then installed as up to date.
     * No full re-render is queued, so erase feedback disappears at once and frames stay light
     * even with a small eraser on a dense page.
     */
    private val srcPaint = android.graphics.Paint().apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC)
    }
    private val clearPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
    }

    /**
     * Precise erase (edit thread): records which spot this page version repainted. Cheap; the
     * cached tiles are brought up to date by [flushErasePatches] a few times a second, one
     * redraw for many eraser batches (meanwhile the scene paints the erase trail on top).
     */
    fun logErase(page: Page, pts: FloatArray, radius: Float, specks: List<Bounds>, after: Long) {
        val clip = com.badnotes.ink.model.EraseMask.toPath(listOf(com.badnotes.ink.model.EraseMask(radius, pts)))
        var area = Bounds.EMPTY
        var i = 0
        while (i + 1 < pts.size) {
            area = area.union(Bounds(pts[i], pts[i + 1], pts[i] + 0.01f, pts[i + 1] + 0.01f))
            i += 2
        }
        area = area.inset(radius + 1f)
        for (b in specks) {
            com.badnotes.ink.model.EraseMask.addBox(clip, b.left, b.top, b.right, b.bottom)
            area = area.union(b)
        }
        synchronized(lru) {
            val log = eraseLog.getOrPut(page.uid) { ArrayDeque() }
            log.addLast(EraseEdit(after, area, clip))
            while (log.size > ERASE_LOG_MAX) log.removeFirst()
            pendingPatch[page.uid] = (pendingPatch[page.uid] ?: Bounds.EMPTY).union(area)
        }
    }

    /** Per page, the area logged erases touched since the last flush. Guarded by [lru]. */
    private val pendingPatch = HashMap<Int, Bounds>()

    /** Edit thread: repaints every on-screen tile the logged erases touched, once. */
    fun flushErasePatches() {
        val work = synchronized(lru) { HashMap(pendingPatch).also { pendingPatch.clear() } }
        for ((pageIndex, area) in work) {
            val page = doc.page(pageIndex) ?: continue
            // Both kept levels (on screen + zoom fallback) are patched: a fallback tile left
            // outdated showed erased ink again for a moment when zooming back.
            for (tile in tilesOf(pageIndex, area)) {
                if (dropIfInactive(tile)) continue
                if (tile.stale) continue // a full render is already on its way
                val bg = tile.bg
                if (page.pdfPageIndex >= 0 && (bg == null || bg.isRecycled)) {
                    markStale(tile)
                    continue
                }
                val r = catchUp(tile.key, page, tile.bitmap, bg, tile.version)
                if (r == null) {
                    // Can't catch up from the log (too far behind, or another change in
                    // between): it must be re-rendered, never left showing erased ink.
                    if (tile.version < page.version) markStale(tile)
                    continue
                }
                val (bmp, ver) = r
                if (bmp !== tile.bitmap) bmp.prepareToDraw()
                synchronized(lru) {
                    if (lru.get(tile.key) === tile) lru.put(tile.key, Tile(tile.key, bmp, ver, stale = false, bg = bg))
                    else if (bmp !== tile.bitmap) recycleLater(bmp)
                }
            }
        }
    }

    /**
     * Object lifted, dropped, re-ordered or deleted (edit thread): redraws just [area] of the
     * cached tiles right now and installs them as current, so the change shows in the next
     * frame with nothing in between (a queued re-render left the old tile up for a moment: the
     * object blinked, or ink on it showed behind it). Stale tiles get a normal re-render.
     *
     * A tile at an older version than [before] is fine too: every change patches or marks the
     * tiles it touches, so an older tile only missed changes elsewhere on the page (an object
     * dropped far from where it was lifted lands on such tiles). Pending erase patches are
     * applied first, so none is lost under the new version.
     */
    fun patchArea(page: Page, area: Bounds, before: Long, after: Long) {
        flushErasePatches()
        noteOtherChange(page.uid, after)
        if (area.isEmpty && area.width <= 0f) return
        val grown = area.inset(2f)
        val m = Matrix()
        val inv = Matrix()
        val px = android.graphics.RectF()
        val size = TILE_PX + 2 * PAD
        for (tile in tilesOf(page.uid, grown)) {
            if (dropIfInactive(tile)) continue
            val bg = tile.bg
            if (tile.stale || tile.version > before || (page.pdfPageIndex >= 0 && (bg == null || bg.isRecycled))) {
                markStale(tile)
                continue
            }
            matrixFor(tile.key, m)
            px.set(grown.left, grown.top, grown.right, grown.bottom)
            m.mapRect(px)
            // Whole pixels, so the redrawn region has no half-covered (blended) edge.
            px.set(
                kotlin.math.floor(px.left).coerceAtLeast(0f), kotlin.math.floor(px.top).coerceAtLeast(0f),
                kotlin.math.ceil(px.right).coerceAtMost(size), kotlin.math.ceil(px.bottom).coerceAtMost(size),
            )
            if (px.isEmpty) {
                synchronized(lru) { if (lru.get(tile.key) === tile) lru.put(tile.key, Tile(tile.key, tile.bitmap, after, stale = false, bg = bg)) }
                continue
            }
            val copy = obtainBitmap()
            val c = Canvas(copy)
            c.drawBitmap(tile.bitmap, 0f, 0f, null)
            c.save()
            c.clipRect(px)
            if (bg != null) c.drawBitmap(bg, 0f, 0f, srcPaint)
            m.invert(inv)
            inv.mapRect(px)
            PageRenderer.draw(c, page, m, Bounds(px.left, px.top, px.right, px.bottom), paperDrawn = bg != null, invert = PageRenderer.inverts(page))
            c.restore()
            copy.prepareToDraw()
            synchronized(lru) {
                if (lru.get(tile.key) === tile) lru.put(tile.key, Tile(tile.key, copy, after, stale = false, bg = bg))
                else recycleLater(copy)
            }
        }
    }

    /** Marks tiles touching [area] dirty; they stay visible until their replacement is ready. */
    fun invalidate(page: Page, area: Bounds) {
        noteOtherChange(page.uid, page.version)
        if (area.isEmpty && area.width <= 0f) return
        for (tile in tilesOf(page.uid, area.inset(2f))) markStale(tile)
    }

    fun invalidatePage(page: Page) = invalidate(page, page.pageBounds.inset(4f))

    private fun markStale(tile: Tile) {
        if (dropIfInactive(tile)) return
        synchronized(lru) {
            if (lru.get(tile.key) === tile) lru.put(tile.key, Tile(tile.key, tile.bitmap, tile.version, stale = true, bg = tile.bg))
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
        executor.shutdownNow()
        lru.evictAll()
    }

    companion object {
        const val TILE_PX = 512f
        /** Extra real-content pixels around each tile (see [Tile]). */
        const val PAD = 1f
        const val MIN_LEVEL = -3
        const val MAX_LEVEL = 6
        private const val MAX_QUEUE = 256
        /** Recent erase batches kept per page for catching tiles up (a few seconds of scribbling). */
        private const val ERASE_LOG_MAX = 512
        private const val POOL_MAX = 24

        fun ppu(level: Int): Float = 2f.pow(level)

        /** Page units → tile bitmap pixels (including the padding offset). */
        fun matrixFor(key: TileKey, out: Matrix): Matrix =
            PageRenderer.tileMatrix(ppu(key.level), key.tx * TILE_PX - PAD, key.ty * TILE_PX - PAD, out)

        /**
         * Tile level for an on-screen scale. Tiles may be up to ~1.23x upscaled (invisible on a
         * 300+ dpi screen) instead of always rendering the next power of two: at fit-width on a
         * tablet this needs ~15 tiles instead of ~60, so the cache holds the whole view and
         * zoom/erase don't keep re-rendering evicted tiles.
         */
        fun levelFor(scale: Float): Int = ceil(ln(scale.toDouble()) / ln(2.0) - 0.3).toInt().coerceIn(MIN_LEVEL, MAX_LEVEL)

        fun tileRange(level: Int, area: Bounds): IntArray {
            val units = TILE_PX / ppu(level)
            return intArrayOf(
                floor(area.left / units).toInt(), floor(area.top / units).toInt(),
                floor((area.right - 1e-3f) / units).toInt(), floor((area.bottom - 1e-3f) / units).toInt(),
            )
        }
    }
}
