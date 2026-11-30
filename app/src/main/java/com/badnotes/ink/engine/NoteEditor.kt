package com.badnotes.ink.engine

import android.util.Log
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.EraserMode
import com.badnotes.ink.model.ImageItem
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.pdf.PdfEngine
import com.badnotes.ink.render.TileCache
import androidx.ink.strokes.StrokeInput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/** What the lasso currently holds. */
data class Selection(val page: Page, val items: List<InkItem>, val bounds: Bounds)

/**
 * All document mutations except pen-stroke commits run on one "edit" thread, in order:
 * eraser, undo/redo, lasso, moves, images. Pen strokes are committed on the front-buffer render
 * thread so the finished stroke is in the model before the multi-buffer frame that replaces the
 * live ink (no flicker). Page keeps copy-on-write lists, so both writers are safe.
 */
class NoteEditor(
    val doc: NoteDocument,
    val tiles: TileCache,
    private val repo: NoteRepository,
    private val pdf: () -> PdfEngine?,
    private val scope: CoroutineScope,
    /** Called from any thread when the scene must be redrawn. */
    private val onSceneChanged: () -> Unit,
) {
    private val editExecutor = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "bn-edit") }
    val editDispatcher = editExecutor.asCoroutineDispatcher()

    private class Edit(val page: Page, val removed: List<InkItem>, val added: List<InkItem>, val images: List<ImageItem> = emptyList())

    private val undo = ArrayDeque<Edit>()
    private val redo = ArrayDeque<Edit>()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo
    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo
    private val _selection = MutableStateFlow<Selection?>(null)
    val selection: StateFlow<Selection?> = _selection
    private val _saving = MutableStateFlow(false)
    val saving: StateFlow<Boolean> = _saving

    private val eraser = EraserEngine()

    private fun edit(block: () -> Unit) {
        editExecutor.execute {
            try {
                block()
            } catch (t: Throwable) {
                Log.e(TAG, "edit failed", t)
            }
        }
    }

    // ---------- pen ----------

    /** Render thread: put the finished stroke in the model and patch the cached tiles. */
    fun commitStroke(page: Page, item: InkItem) {
        val before = page.version
        val after = page.update(emptyList(), listOf(item))
        tiles.onStrokeAdded(page, item, before, after)
        edit { push(Edit(page, emptyList(), listOf(item))) }
        scheduleSave()
    }

    // ---------- eraser ----------

    private var gestureRemoved = LinkedHashMap<Long, InkItem>()
    private var gestureAdded = LinkedHashMap<Long, InkItem>()
    private var gesturePage: Page? = null

    /** Told (edit thread) which eraser move [seq] is now in the page, and the page version. */
    @Volatile var onEraseApplied: ((page: Page, seq: Long, version: Long) -> Unit)? = null

    private class EraseMove(val page: Page, val x0: Float, val y0: Float, val x1: Float, val y1: Float,
                            val radius: Float, val mode: EraserMode, val seq: Long)

    private val eraseQueue = ArrayList<EraseMove>()
    private var eraseDrainScheduled = false

    /**
     * Queues one eraser movement. Movements that pile up while the edit thread is busy are
     * processed together as one polyline (one page update, one tile invalidation), so erasing
     * keeps up with the finger however large the swept area or dense the page.
     */
    fun erase(page: Page, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, mode: EraserMode, seq: Long = 0L) {
        synchronized(eraseQueue) {
            eraseQueue += EraseMove(page, x0, y0, x1, y1, radius, mode, seq)
            if (eraseDrainScheduled) return
            eraseDrainScheduled = true
        }
        edit { drainErase() }
    }

    private fun drainErase() {
        val moves = synchronized(eraseQueue) {
            eraseDrainScheduled = false
            ArrayList(eraseQueue).also { eraseQueue.clear() }
        }
        var i = 0
        while (i < moves.size) {
            // Group consecutive moves on the same page/eraser into one connected polyline.
            val first = moves[i]
            val pts = ArrayList<Float>()
            pts += first.x0; pts += first.y0; pts += first.x1; pts += first.y1
            var j = i + 1
            while (j < moves.size) {
                val m = moves[j]
                if (m.page !== first.page || m.radius != first.radius || m.mode != first.mode) break
                if (m.x0 != pts[pts.size - 2] || m.y0 != pts[pts.size - 1]) { pts += m.x0; pts += m.y0 }
                pts += m.x1; pts += m.y1
                j++
            }
            eraseApply(first.page, pts.toFloatArray(), first.radius, first.mode, moves[j - 1].seq)
            i = j
        }
    }

    private fun eraseApply(page: Page, pts: FloatArray, radius: Float, mode: EraserMode, seq: Long) {
        if (gesturePage != null && gesturePage !== page) flushEraseGesture()
        gesturePage = page
        val t0 = System.nanoTime()
        val r = eraser.erasePath(page, pts, radius, mode)
        val t1 = System.nanoTime()
        if (r.isEmpty) {
            onEraseApplied?.invoke(page, seq, page.version)
            return
        }
        val version = page.update(r.removed, r.added)
        if (mode == EraserMode.PRECISE) {
            // Pixels only change inside the swept area: patch the cached tiles right now
            // (PDF pages too: tiles keep their PDF-only layer for this).
            tiles.logErase(page, pts, radius, r.specks, version)
            schedulePatchFlush()
        } else {
            tiles.invalidate(page, r.dirty)
        }
        val t2 = System.nanoTime()
        com.badnotes.ink.render.InkStats.apply {
            eraseBatches++
            eraseFindMs = (t1 - t0) / 1e6f
            eraseWorstMs = maxOf(eraseWorstMs, (t2 - t0) / 1e6f)
        }
        if (t2 - t0 > 20_000_000L) {
            android.util.Log.d(
                "BNErase",
                "slow batch: find %.1f patch %.1f ms, pts %d, strokes %d".format((t1 - t0) / 1e6f, (t2 - t1) / 1e6f, pts.size / 2, r.removed.size),
            )
        }
        onEraseApplied?.invoke(page, seq, version)
        // Fold into one undo step per gesture; pieces created and erased again cancel out.
        for (it in r.removed) if (gestureAdded.remove(it.id) == null) gestureRemoved[it.id] = it
        for (it in r.added) gestureAdded[it.id] = it
        onSceneChanged()
    }

    /**
     * The eraser touch turned out to be the start of a two-finger zoom/pan: undo what it erased
     * (the first finger lands a moment before the second) instead of keeping a stray bite.
     */
    fun cancelErase() = edit {
        val page = gesturePage
        if (page != null && (gestureRemoved.isNotEmpty() || gestureAdded.isNotEmpty())) {
            applyEdit(page, removed = gestureAdded.values.toList(), added = gestureRemoved.values.toList(), imagesAdd = emptyList(), imagesRemove = emptyList())
        }
        gestureRemoved = LinkedHashMap()
        gestureAdded = LinkedHashMap()
        gesturePage = null
        flushPatchesNow()
    }

    fun endErase() = edit {
        flushEraseGesture()
        flushPatchesNow()
    }

    // Tile patches for erases are batched: at most every PATCH_INTERVAL_MS while erasing.
    private var patchFlushScheduled = false
    private var lastPatchFlush = 0L

    private fun schedulePatchFlush() {
        if (patchFlushScheduled) return
        patchFlushScheduled = true
        val wait = (PATCH_INTERVAL_MS - (android.os.SystemClock.uptimeMillis() - lastPatchFlush)).coerceIn(0L, PATCH_INTERVAL_MS)
        editExecutor.schedule({
            try {
                flushPatchesNow()
            } catch (t: Throwable) {
                Log.e(TAG, "patch failed", t)
            }
        }, wait, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    private fun flushPatchesNow() {
        patchFlushScheduled = false
        val t0 = System.nanoTime()
        tiles.flushErasePatches()
        lastPatchFlush = android.os.SystemClock.uptimeMillis()
        val ms = (System.nanoTime() - t0) / 1e6f
        com.badnotes.ink.render.InkStats.erasePatchMs = ms
        if (ms > 40f) Log.d("BNErase", "slow patch flush %.1f ms".format(ms))
        onSceneChanged()
    }

    private fun flushEraseGesture() {
        val page = gesturePage ?: return
        if (gestureRemoved.isNotEmpty() || gestureAdded.isNotEmpty()) {
            push(Edit(page, gestureRemoved.values.toList(), gestureAdded.values.toList()))
            scheduleSave()
        }
        gestureRemoved = LinkedHashMap()
        gestureAdded = LinkedHashMap()
        gesturePage = null
    }

    // ---------- undo / redo ----------

    fun undo() = edit {
        flushEraseGesture()
        val e = undo.removeLastOrNull() ?: return@edit
        applyEdit(e.page, removed = e.added, added = e.removed, imagesAdd = emptyList(), imagesRemove = e.images)
        redo.addLast(e)
        publishUndo()
    }

    fun redo() = edit {
        val e = redo.removeLastOrNull() ?: return@edit
        applyEdit(e.page, removed = e.removed, added = e.added, imagesAdd = e.images, imagesRemove = emptyList())
        undo.addLast(e)
        publishUndo()
    }

    private fun applyEdit(page: Page, removed: List<InkItem>, added: List<InkItem>, imagesAdd: List<ImageItem>, imagesRemove: List<ImageItem>) {
        page.update(removed, added)
        imagesAdd.forEach { page.addImage(it) }
        imagesRemove.forEach { page.removeImage(it.id) }
        val dirty = (removed + added).fold(Bounds.EMPTY) { a, it -> a.union(it.bounds) }
            .union((imagesAdd + imagesRemove).fold(Bounds.EMPTY) { a, it -> a.union(it.bounds) })
        tiles.invalidate(page, dirty)
        _selection.value = null
        onSceneChanged()
        scheduleSave()
    }

    private fun push(e: Edit) {
        undo.addLast(e)
        if (undo.size > 200) undo.removeFirst()
        redo.clear()
        publishUndo()
    }

    private fun publishUndo() {
        _canUndo.value = undo.isNotEmpty()
        _canRedo.value = redo.isNotEmpty()
    }

    // ---------- lasso ----------

    /** Selects strokes with most of their points inside the lasso polygon (page units). */
    fun select(page: Page, polygon: FloatArray) = edit {
        val n = polygon.size / 2
        if (n < 3) { _selection.value = null; return@edit }
        var area = Bounds.EMPTY
        for (i in 0 until n) area = area.union(Bounds(polygon[2 * i], polygon[2 * i + 1], polygon[2 * i] + 0.01f, polygon[2 * i + 1] + 0.01f))
        val tmp = StrokeInput()
        val chosen = page.query(area).filter { item ->
            val inputs = item.stroke.inputs
            var inside = 0
            for (i in 0 until inputs.size) {
                inputs.populate(i, tmp)
                if (Geometry.pointInPolygon(tmp.x, tmp.y, polygon, n)) inside++
            }
            inputs.size > 0 && inside * 10 >= inputs.size * 6
        }
        _selection.value = if (chosen.isEmpty()) null
        else Selection(page, chosen, chosen.fold(Bounds.EMPTY) { a, it -> a.union(it.bounds) })
        onSceneChanged()
    }

    fun clearSelection() {
        _selection.value = null
        onSceneChanged()
    }

    fun deleteSelection() = edit {
        val sel = _selection.value ?: return@edit
        sel.page.update(sel.items, emptyList())
        tiles.invalidate(sel.page, sel.bounds)
        push(Edit(sel.page, sel.items, emptyList()))
        _selection.value = null
        onSceneChanged()
        scheduleSave()
    }

    private var lifted: Selection? = null

    /** Takes the selection off the page so it can be dragged as an overlay. */
    fun liftSelection(onLifted: (Selection) -> Unit) = edit {
        val sel = _selection.value ?: return@edit
        sel.page.update(sel.items, emptyList())
        tiles.invalidate(sel.page, sel.bounds)
        lifted = sel
        onLifted(sel)
        onSceneChanged()
    }

    /**
     * Drops the lifted selection moved by (dx, dy) as new strokes; one undo step.
     * Runs after [liftSelection] on the same thread, so it works even if the pen is lifted
     * before the lift finished.
     */
    fun dropSelection(dx: Float, dy: Float, onDropped: () -> Unit) = edit {
        val sel = lifted ?: return@edit
        lifted = null
        val moved = if (dx == 0f && dy == 0f) sel.items else sel.items.map { StrokeOps.translated(it, dx, dy) }
        sel.page.update(emptyList(), moved)
        val bounds = moved.fold(Bounds.EMPTY) { a, it -> a.union(it.bounds) }
        tiles.invalidate(sel.page, bounds.union(sel.bounds))
        if (moved !== sel.items) push(Edit(sel.page, sel.items, moved))
        _selection.value = Selection(sel.page, moved, bounds)
        onDropped()
        onSceneChanged()
        scheduleSave()
    }

    // ---------- images ----------

    fun addImage(page: Page, image: ImageItem) = edit {
        page.addImage(image)
        tiles.invalidate(page, image.bounds)
        push(Edit(page, emptyList(), emptyList(), listOf(image)))
        onSceneChanged()
        scheduleSave()
    }

    // ---------- saving ----------

    private var saveJob: Job? = null
    @Volatile private var dirty = false

    /** Debounced autosave: 1.5 s after the last change, on the IO dispatcher. */
    fun scheduleSave() {
        dirty = true
        synchronized(this) {
            saveJob?.cancel()
            saveJob = scope.launch {
                delay(1500)
                saveNow()
            }
        }
    }

    suspend fun saveNow(force: Boolean = false) {
        if (!dirty && !force) return
        dirty = false
        _saving.value = true
        try {
            repo.save(doc, pdf())
        } catch (t: Throwable) {
            Log.e(TAG, "save failed", t)
        } finally {
            _saving.value = false
        }
    }

    fun close() {
        editExecutor.shutdown()
    }

    companion object {
        private const val TAG = "NoteEditor"
        /** Erase tile patches run at most this often while erasing (the trail covers the gap). */
        private const val PATCH_INTERVAL_MS = 90L
    }
}
