package com.badnotes.ink.engine

import android.util.Log
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.EraserMode
import com.badnotes.ink.model.PageObject
import com.badnotes.ink.model.StickyItem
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

/** What the lasso currently holds (strokes and/or placed objects). */
data class Selection(
    val page: Page,
    val items: List<InkItem>,
    val bounds: Bounds,
    val objects: List<PageObject> = emptyList(),
    /**
     * The box shown around the selection, with its handles: a lone object's own (turned) box,
     * else the upright box around everything, turned along when the selection is turned.
     */
    val frame: com.badnotes.ink.model.Frame = frameOf(items, objects, bounds),
    /**
     * The lasso loop (or rectangle) that made the selection, page units (x, y interleaved): shown
     * as its outline while the selection is only being moved. Null: show the [frame].
     */
    val outline: FloatArray? = null,
    /** Resize / rotate handles on (a tapped object, or after "Resize / rotate"); else move only. */
    val handles: Boolean = false,
    /**
     * Shape editor (a tap on a shape's line, or "Edit shape"): the lone shape's points (or, for a
     * rectangle, its box handles) change its form; it is not moved or turned. Else the lasso
     * selection: moved, turned and resized as a whole.
     */
    val editor: Boolean = false,
) {
    /**
     * The one object this selection is about (resize handles, tap to edit): a lone object, or a
     * sticky note together with its content.
     */
    val single: PageObject? get() = singleOf(items, objects)

    /** Only locked objects: they can be unlocked or deselected, never moved or deleted. */
    val locked: Boolean
        get() = single?.locked == true || (items.isEmpty() && objects.isNotEmpty() && objects.all { it.locked })

    /** The lone shape being edited in the [editor], or null. */
    val editorShape: com.badnotes.ink.model.ShapeItem?
        get() {
            if (!editor) return null
            val sh = single as? com.badnotes.ink.model.ShapeItem ?: return null
            if (items.isNotEmpty() || objects.size != 1 || outline != null || locked) return null
            return sh
        }

    /**
     * The shape in the [editor] when it shows handles on its own points (a circle's four points, a
     * triangle's corners...) instead of a box (rectangles, curved arrows).
     */
    val pointShape: com.badnotes.ink.model.ShapeItem?
        get() = editorShape?.takeIf { it.editsByPoints }
}

/**
 * A selection of [items] and [objects] plus the content of every sticky note among them
 * (strokes and objects lying fully on it, above it), notes on notes included. Null if empty.
 */
fun selectionOf(page: Page, items: List<InkItem>, objects: List<PageObject>): Selection? {
    if (items.isEmpty() && objects.isEmpty()) return null
    val its = LinkedHashMap<Long, InkItem>()
    items.forEach { its[it.id] = it }
    val objs = LinkedHashMap<Long, PageObject>()
    objects.forEach { objs[it.id] = it }
    var notes = objects.filterIsInstance<StickyItem>()
    while (notes.isNotEmpty()) {
        val more = ArrayList<StickyItem>()
        for (n in notes) {
            for (it in page.query(n.bounds)) if (it.z > n.z && n.holds(it)) its.putIfAbsent(it.id, it)
            for (o in page.objects) {
                if (o.id in objs || o.z <= n.z || !n.holds(o)) continue
                objs[o.id] = o
                if (o is StickyItem) more += o
            }
        }
        notes = more
    }
    val i = its.values.sortedWith(Page.ORDER)
    val o = objs.values.sortedWith(Page.OBJECT_ORDER)
    return Selection(page, i, boundsOf(i, o), o)
}

/** A lone object (or a sticky note holding the rest): its own box; else the upright box around all. */
fun frameOf(items: List<InkItem>, objects: List<PageObject>, bounds: Bounds): com.badnotes.ink.model.Frame =
    singleOf(items, objects)?.frame ?: com.badnotes.ink.model.Frame.of(bounds)

/** See [Selection.single]. */
fun singleOf(items: List<InkItem>, objects: List<PageObject>): PageObject? {
    if (items.isEmpty() && objects.size == 1) return objects[0]
    val note = objects.filterIsInstance<StickyItem>().minByOrNull { it.z } ?: return null
    return if (items.all { note.holds(it) } && objects.all { it === note || note.holds(it) }) note else null
}

internal fun boundsOf(items: List<InkItem>, objects: List<PageObject>): Bounds =
    objects.fold(items.fold(Bounds.EMPTY) { a, it -> a.union(it.bounds) }) { a, it -> a.union(it.bounds) }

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

    private class Edit(
        val page: Page,
        val removed: List<InkItem>,
        val added: List<InkItem>,
        val objRemoved: List<PageObject> = emptyList(),
        val objAdded: List<PageObject> = emptyList(),
        /** Done and undone together with this one (a move to another page changes two pages). */
        val more: Edit? = null,
        /** A template change: the page's paper before and after (no strokes change). */
        val paperFrom: com.badnotes.ink.model.Paper? = null,
        val paperTo: com.badnotes.ink.model.Paper? = null,
        /** A change of the page list (added, moved, trashed, restored): the lists before and after. */
        val pagesFrom: Pages? = null,
        val pagesTo: Pages? = null,
    )

    /** The note's pages and its page trash at one moment. */
    private class Pages(val pages: List<Page>, val trash: List<com.badnotes.ink.model.TrashedPage>)

    private val _pagesVersion = MutableStateFlow(0L)
    /** Bumped when pages are added, moved, trashed or restored (page count, Pages panel). */
    val pagesVersion: StateFlow<Long> = _pagesVersion

    /** Main thread is told the page list changed (the view keeps its scroll inside the note). */
    @Volatile var onLayoutChanged: (() -> Unit)? = null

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

    /**
     * While a recording runs: every change to the note, with its time, so playback can show
     * the pages as they were at each moment (see [EditLog]). Null otherwise.
     */
    @Volatile var log: com.badnotes.ink.model.EditLog? = null
        private set

    /** Starts logging changes (the snapshot is taken on the edit thread, between edits). */
    fun startLog(onStarted: (com.badnotes.ink.model.EditLog) -> Unit = {}) = edit {
        val l = com.badnotes.ink.model.EditLog.begin(doc)
        log = l
        onStarted(l)
    }

    /**
     * Stops logging and returns what was logged. Right away, on the calling thread: it also runs
     * while the editor closes, when the edit thread takes no more work. (An eraser gesture still
     * going is in the log already: it is logged per movement.)
     */
    fun stopLog(): com.badnotes.ink.model.EditLog? {
        val l = log
        log = null
        return l
    }

    private fun logEdit(e: Edit, kind: com.badnotes.ink.model.EditLog.Kind = com.badnotes.ink.model.EditLog.Kind.OTHER) {
        val l = log ?: return
        var x: Edit? = e
        // A move to another page changes both pages.
        while (x != null) {
            l.add(x.page.uid, kind, x.removed, x.added, x.objRemoved, x.objAdded)
            x = x.more
        }
    }

    /**
     * Recording: what shows over page [page] right now and isn't in it (dragged, previewed,
     * typed...), see [com.badnotes.ink.model.EditLog.Kind.LIVE]. Nothing when not recording.
     */
    fun logLive(
        page: Int, inks: List<InkItem>, objects: List<PageObject>, matrix: FloatArray? = null,
        start: Long = 0L, reveal: Boolean = false,
    ) {
        val l = log ?: return
        if (reveal) l.live(page, inks, objects, matrix, start = start, reveal = true) else l.live(page, inks, objects, matrix)
    }

    /**
     * Recording: nothing shows over page [page] any more. Logged from the edit thread, after the
     * edits asked for before (what it became is in the page by then).
     */
    fun logLiveEnd(page: Int) {
        if (log == null) return
        edit { log?.live(page, emptyList(), emptyList()) }
    }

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
    /** Several strokes from one pen stroke (cut at the page's edge): one undo step. */
    fun commitStrokes(page: Page, items: List<InkItem>, start: Long = 0L, replaced: Boolean = false) {
        if (items.size == 1) return commitStroke(page, items[0], start, replaced)
        // Like commitStroke, one stroke at a time (the tiles get each stroke as it comes).
        for (it in items) {
            val before = page.version
            val after = page.update(emptyList(), listOf(it))
            tiles.onStrokeAdded(page, it, before, after)
        }
        // Logged like commitStroke: each piece written from the pen-down by its points' times.
        val l = log
        if (l != null && start != 0L) {
            val now = System.currentTimeMillis()
            for (it in items) {
                if (replaced) l.add(page.uid, com.badnotes.ink.model.EditLog.Kind.STROKE, added = listOf(it), t = now)
                else l.add(page.uid, com.badnotes.ink.model.EditLog.Kind.STROKE, added = listOf(it), t = start + it.durationMs, start = start)
            }
        }
        edit { push(Edit(page, emptyList(), items), logged = l != null && start != 0L) }
        scheduleSave()
    }

    /**
     * [replaced]: the pen's own line was replaced while drawing (a straight line, a snapped
     * shape): a recording shows it whole when the pen lifted, not written from the pen-down.
     * [start0]: wall clock of the pen-down when [item] has none.
     */
    fun commitStroke(page: Page, item: InkItem, start0: Long = 0L, replaced: Boolean = false) {
        val before = page.version
        val after = page.update(emptyList(), listOf(item))
        tiles.onStrokeAdded(page, item, before, after)
        // Logged as written from pen-down to its last point (the time playback writes it).
        log?.let { l ->
            val start = if (item.time != 0L) item.time else if (start0 != 0L) start0 else System.currentTimeMillis()
            if (replaced) l.add(page.uid, com.badnotes.ink.model.EditLog.Kind.STROKE, added = listOf(item))
            else l.add(page.uid, com.badnotes.ink.model.EditLog.Kind.STROKE, added = listOf(item), t = start + item.durationMs, start = start)
        }
        edit { push(Edit(page, emptyList(), listOf(item)), logged = true) }
        scheduleSave()
    }

    // ---------- eraser ----------

    private var gestureRemoved = LinkedHashMap<Long, InkItem>()
    private var gestureAdded = LinkedHashMap<Long, InkItem>()
    /** Shapes an erase gesture changed: as they were before it, and as they are now (null: gone). */
    private var gestureObjFirst = LinkedHashMap<Long, PageObject>()
    private var gestureObjNow = LinkedHashMap<Long, PageObject?>()
    private var gesturePage: Page? = null

    /** Told (edit thread) which eraser move [seq] is now in the page, and the page version. */
    @Volatile var onEraseApplied: ((page: Page, seq: Long, version: Long) -> Unit)? = null

    private class EraseMove(val page: Page, val x0: Float, val y0: Float, val x1: Float, val y1: Float,
                            val radius: Float, val mode: EraserMode, val seq: Long, val allowed: Set<com.badnotes.ink.model.Tool>?)

    private val eraseQueue = ArrayList<EraseMove>()
    private var eraseDrainScheduled = false

    /**
     * Queues one eraser movement. Movements that pile up while the edit thread is busy are
     * processed together as one polyline (one page update, one tile invalidation), so erasing
     * keeps up with the finger however large the swept area or dense the page.
     */
    fun erase(
        page: Page, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, mode: EraserMode, seq: Long = 0L,
        allowed: Set<com.badnotes.ink.model.Tool>? = null,
    ) {
        synchronized(eraseQueue) {
            eraseQueue += EraseMove(page, x0, y0, x1, y1, radius, mode, seq, allowed)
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
                if (m.page !== first.page || m.radius != first.radius || m.mode != first.mode || m.allowed != first.allowed) break
                if (m.x0 != pts[pts.size - 2] || m.y0 != pts[pts.size - 1]) { pts += m.x0; pts += m.y0 }
                pts += m.x1; pts += m.y1
                j++
            }
            eraseApply(first.page, pts.toFloatArray(), first.radius, first.mode, moves[j - 1].seq, first.allowed)
            i = j
        }
    }

    private fun eraseApply(page: Page, pts: FloatArray, radius: Float, mode: EraserMode, seq: Long, allowed: Set<com.badnotes.ink.model.Tool>?) {
        if (gesturePage != null && gesturePage !== page) flushEraseGesture()
        gesturePage = page
        val t0 = System.nanoTime()
        val r = eraser.erasePath(page, pts, radius, mode, allowed)
        // Shapes: the precise eraser rubs out parts of them, the whole-stroke eraser takes them
        // away (only when pens are among what it erases).
        val shapeOld = ArrayList<PageObject>()
        val shapeNew = ArrayList<PageObject>()
        if (allowed == null || com.badnotes.ink.model.Tool.FOUNTAIN in allowed) {
            var sweep = Bounds.EMPTY
            for (i in 0 until pts.size / 2) sweep = sweep.union(Bounds(pts[2 * i], pts[2 * i + 1], pts[2 * i], pts[2 * i + 1]))
            sweep = sweep.inset(radius)
            for (o in page.objects) {
                if (o !is com.badnotes.ink.model.ShapeItem || o.locked || !o.bounds.intersects(sweep)) continue
                val after = o.erasedBy(pts, radius, whole = mode == EraserMode.STROKE)
                if (after === o) continue
                shapeOld += o
                if (after != null) shapeNew += after
                if (!gestureObjFirst.containsKey(o.id)) gestureObjFirst[o.id] = o
                gestureObjNow[o.id] = after
            }
        }
        val t1 = System.nanoTime()
        if (r.isEmpty && shapeOld.isEmpty()) {
            onEraseApplied?.invoke(page, seq, page.version)
            return
        }
        var version = if (r.isEmpty) page.version else page.update(r.removed, r.added)
        if (shapeOld.isNotEmpty()) version = page.updateObjects(shapeOld, shapeNew)
        log?.add(page.uid, com.badnotes.ink.model.EditLog.Kind.ERASE, r.removed, r.added, shapeOld, shapeNew)
        // What the eraser changed is no longer the selected item: let go of the selection, or
        // its box and corner handles stay on screen around nothing.
        _selection.value?.let { sel ->
            val gone = shapeOld.any { o -> sel.objects.any { it === o } } || r.removed.any { i -> sel.items.any { it === i } }
            if (gone) _selection.value = null
        }
        if (mode == EraserMode.PRECISE) {
            // Pixels only change inside the swept area: patch the cached tiles right now
            // (PDF pages too: tiles keep their PDF-only layer for this).
            // A shape whose fill went is redrawn whole (the fill reaches past the swept area).
            val fillGone = shapeOld.indices.mapNotNull { i ->
                val o = shapeOld[i] as? com.badnotes.ink.model.ShapeItem
                val nw = shapeNew.firstOrNull { it.id == o?.id } as? com.badnotes.ink.model.ShapeItem
                if (o != null && o.style.fill != 0 && (nw == null || nw.style.fill == 0)) o.bounds else null
            }
            tiles.logErase(page, pts, radius, r.specks + fillGone, version)
            schedulePatchFlush()
        } else {
            tiles.invalidate(page, shapeOld.fold(r.dirty) { a, o -> a.union(o.bounds) })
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
        if (page != null && (gestureRemoved.isNotEmpty() || gestureAdded.isNotEmpty() || gestureObjFirst.isNotEmpty())) {
            applyEdit(
                page, removed = gestureAdded.values.toList(), added = gestureRemoved.values.toList(),
                objRemoved = gestureObjNow.values.filterNotNull(), objAdded = gestureObjFirst.values.toList(),
            )
        }
        gestureRemoved = LinkedHashMap()
        gestureAdded = LinkedHashMap()
        gestureObjFirst = LinkedHashMap()
        gestureObjNow = LinkedHashMap()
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
        if (gestureRemoved.isNotEmpty() || gestureAdded.isNotEmpty() || gestureObjFirst.isNotEmpty()) {
            // Already logged movement by movement (eraseApply).
            push(
                Edit(
                    page, gestureRemoved.values.toList(), gestureAdded.values.toList(),
                    gestureObjFirst.values.toList(), gestureObjNow.values.filterNotNull(),
                ),
                logged = true,
            )
            scheduleSave()
        }
        gestureRemoved = LinkedHashMap()
        gestureAdded = LinkedHashMap()
        gestureObjFirst = LinkedHashMap()
        gestureObjNow = LinkedHashMap()
        gesturePage = null
    }

    // ---------- undo / redo ----------

    fun undo() = edit {
        flushEraseGesture()
        val e = undo.removeLastOrNull() ?: return@edit
        var x: Edit? = e
        while (x != null) {
            val from = x.paperFrom
            val pagesFrom = x.pagesFrom
            if (pagesFrom != null) applyPages(pagesFrom)
            else if (from != null) applyPaper(x.page, from)
            else applyEdit(x.page, removed = x.added, added = x.removed, objRemoved = x.objAdded, objAdded = x.objRemoved)
            x = x.more
        }
        redo.addLast(e)
        publishUndo()
    }

    fun redo() = edit {
        val e = redo.removeLastOrNull() ?: return@edit
        var x: Edit? = e
        while (x != null) {
            val to = x.paperTo
            val pagesTo = x.pagesTo
            if (pagesTo != null) applyPages(pagesTo)
            else if (to != null) applyPaper(x.page, to)
            else applyEdit(x.page, removed = x.removed, added = x.added, objRemoved = x.objRemoved, objAdded = x.objAdded)
            x = x.more
        }
        undo.addLast(e)
        publishUndo()
    }

    private fun applyEdit(page: Page, removed: List<InkItem>, added: List<InkItem>, objRemoved: List<PageObject>, objAdded: List<PageObject>) {
        log?.add(page.uid, com.badnotes.ink.model.EditLog.Kind.OTHER, removed, added, objRemoved, objAdded)
        page.update(removed, added)
        if (objRemoved.isNotEmpty() || objAdded.isNotEmpty()) page.updateObjects(objRemoved, objAdded)
        val dirty = boundsOf(removed + added, objRemoved + objAdded)
        tiles.invalidate(page, dirty)
        _selection.value = null
        onSceneChanged()
        scheduleSave()
    }

    /** Light/dark look changed (dark-mode inversion): every page is drawn again. */
    fun refreshLook() {
        for (p in doc.pages) tiles.invalidatePage(p)
        onSceneChanged()
    }

    private fun applyPaper(page: Page, paper: com.badnotes.ink.model.Paper) {
        page.setPaper(paper)
        tiles.invalidatePage(page)
        onSceneChanged()
        scheduleSave()
    }

    // ---------- pages ----------

    private fun applyPages(p: Pages) {
        doc.setPages(p.pages, p.trash)
        _selection.value = null
        _pagesVersion.value = doc.layoutVersion
        onLayoutChanged?.invoke()
        onSceneChanged()
        scheduleSave()
    }

    /** Changes the page list to [pages] / [trash]; one undo step. */
    private fun changePages(pages: List<Page>, trash: List<com.badnotes.ink.model.TrashedPage> = doc.trash) {
        val before = Pages(doc.pages, doc.trash)
        val after = Pages(pages, trash)
        val anchor = pages.firstOrNull() ?: doc.pages.first()
        applyPages(after)
        undo.addLast(Edit(anchor, emptyList(), emptyList(), pagesFrom = before, pagesTo = after))
        if (undo.size > 200) undo.removeFirst()
        redo.clear()
        publishUndo()
    }

    /** A blank page like [like] (size and paper; a PDF page gives plain paper of its size). */
    private fun blankLike(like: Page?): Page {
        val ref = like ?: doc.pages.lastOrNull()
        val paper = when {
            ref == null -> com.badnotes.ink.model.Paper.CLASSIC
            ref.pdfPageIndex < 0 -> ref.paper
            else -> doc.pages.lastOrNull { it.pdfPageIndex < 0 }?.paper ?: com.badnotes.ink.model.Paper.CLASSIC
        }
        return Page(0, ref?.width ?: 595f, ref?.height ?: 842f, -1, paper, uid = doc.newUid())
    }

    /** "Add page": a blank page at [at] (0..page count), like the page before it. */
    fun addPage(at: Int, onAdded: (Page) -> Unit = {}) = edit {
        if (doc.isBoard) return@edit // a whiteboard is one endless sheet
        val list = doc.pages
        val i = at.coerceIn(0, list.size)
        val page = blankLike(list.getOrNull(i - 1) ?: list.getOrNull(i))
        changePages(list.toMutableList().apply { add(i, page) })
        onAdded(page)
    }

    /** One page for [addPages]: its paper and size (null: like the page it is made like). */
    data class NewPage(val paper: com.badnotes.ink.model.Paper? = null, val width: Float? = null, val height: Float? = null)

    /** The Add Page menu: [pages] at [at] (0..page count), made like [like]; one undo step. */
    fun addPages(at: Int, like: Page?, pages: List<NewPage>, onAdded: (Page) -> Unit = {}) = edit {
        if (doc.isBoard || pages.isEmpty()) return@edit
        val list = doc.pages
        val i = at.coerceIn(0, list.size)
        val ref = like?.takeIf { it in list } ?: list.getOrNull(i - 1) ?: list.getOrNull(i)
        val b = blankLike(ref) // newUid() only looks at pages already in the note: number on from it
        val made = pages.mapIndexed { k, n -> Page(0, n.width ?: b.width, n.height ?: b.height, -1, n.paper ?: b.paper, uid = b.uid + k) }
        changePages(list.toMutableList().apply { addAll(i, made) })
        onAdded(made.first())
    }

    /**
     * "Move page to trash": a page with something on it waits in the trash (to be put back);
     * an empty one just goes. The only page left is replaced by a blank one.
     */
    fun trashPage(page: Page) = edit {
        val list = doc.pages
        val i = list.indexOf(page)
        if (i < 0) return@edit
        val rest = list.toMutableList().apply { removeAt(i) }
        if (rest.isEmpty()) rest += blankLike(page)
        val empty = page.inks.isEmpty() && page.objects.isEmpty()
        val trash = if (empty) doc.trash else doc.trash + com.badnotes.ink.model.TrashedPage(page, i, System.currentTimeMillis())
        if (page.revealed.isNotEmpty()) page.setRevealed(emptyMap())
        changePages(rest, trash)
    }

    /** "Put back": the page returns to where it was (or the end, if the note got shorter). */
    fun restorePage(t: com.badnotes.ink.model.TrashedPage) = edit {
        if (t !in doc.trash) return@edit
        val list = doc.pages.toMutableList()
        list.add(t.from.coerceIn(0, list.size), t.page)
        changePages(list, doc.trash - t)
    }

    /** "Delete for good": out of the trash (undo still brings it back while this note is open). */
    fun deleteForever(t: com.badnotes.ink.model.TrashedPage) = edit {
        if (t !in doc.trash) return@edit
        changePages(doc.pages, doc.trash - t)
    }

    /** Moves [page] to position [to] (Pages panel). */
    fun movePage(page: Page, to: Int) = edit {
        val list = doc.pages.toMutableList()
        val from = list.indexOf(page)
        if (from < 0) return@edit
        list.removeAt(from)
        val i = to.coerceIn(0, list.size)
        if (i == from) return@edit
        list.add(i, page)
        changePages(list)
    }

    /**
     * "Copy Page": a copy of [page] (paper, PDF page, everything on it, bookmark) right after
     * it; one undo step. [onAdded] gets the copy (edit thread).
     */
    fun duplicatePage(page: Page, onAdded: (Page) -> Unit = {}) = edit {
        if (doc.isBoard) return@edit
        val list = doc.pages
        val i = list.indexOf(page)
        if (i < 0) return@edit
        val copy = Page(0, page.width, page.height, page.pdfPageIndex, page.paper, uid = doc.newUid(), pdfRotation = page.pdfRotation)
        copy.favorite = page.favorite
        val all = (page.inks.map { it.z to (it as Any) } + page.objects.map { it.z to (it as Any) }).sortedBy { it.first }
        val inks = ArrayList<InkItem>()
        val objs = ArrayList<PageObject>()
        for ((_, x) in all) {
            val z = NoteDocument.nextId()
            when (x) {
                is InkItem -> inks += com.badnotes.ink.engine.StrokeOps.translated(x, 0f, 0f).withZ(z)
                is PageObject -> objs += x.duplicate(NoteDocument.nextId(), z, x.box).let { d ->
                    if (d.rotation != x.rotation) d.copy(rotation = x.rotation) else d
                }
            }
        }
        if (inks.isNotEmpty()) copy.update(emptyList(), inks)
        if (objs.isNotEmpty()) copy.updateObjects(emptyList(), objs)
        changePages(list.toMutableList().apply { add(i + 1, copy) })
        onAdded(copy)
    }

    /**
     * "Rotate Page": a quarter turn, everything on it with it (and its PDF page); the paper is
     * drawn again for the new shape. The turned page replaces the old one; one undo step.
     */
    fun rotatePage(page: Page, clockwise: Boolean) = edit {
        val list = doc.pages
        val i = list.indexOf(page)
        if (i < 0) return@edit
        val w = page.width
        val h = page.height
        // Clockwise: (x, y) → (h − y, x). Anticlockwise: (x, y) → (y, w − x).
        val m = if (clockwise) com.badnotes.ink.model.Affine(0f, 1f, -1f, 0f, h, 0f)
        else com.badnotes.ink.model.Affine(0f, -1f, 1f, 0f, 0f, w)
        val xf = com.badnotes.ink.model.Xform(m, if (clockwise) 90f else -90f, 1f, 1f, 0f)
        val turned = Page(
            0, h, w, page.pdfPageIndex, page.paper, uid = doc.newUid(),
            pdfRotation = (page.pdfRotation + if (clockwise) 1 else 3) and 3,
        )
        turned.favorite = page.favorite
        val inks = page.inks.map { com.badnotes.ink.engine.StrokeOps.transformed(it, xf) }
        val objs = page.objects.map { com.badnotes.ink.engine.StrokeOps.transformed(it, xf) }
        if (inks.isNotEmpty()) turned.update(emptyList(), inks)
        if (objs.isNotEmpty()) turned.updateObjects(emptyList(), objs)
        changePages(list.toMutableList().apply { set(i, turned) })
    }

    /** What "Delete Specific Items" can remove. */
    enum class ItemKind(val label: String) {
        PEN("Pen"), PENCIL("Pencil"), HIGHLIGHTER("Highlighter"), SHAPES("Shapes"), TAPE("Tape"),
        IMAGES("Images & stickers"), TEXT("Typed text & sticky notes"),
    }

    private fun kindOf(it: InkItem): ItemKind = when {
        it.isTape -> ItemKind.TAPE
        it.tool == com.badnotes.ink.model.Tool.PENCIL -> ItemKind.PENCIL
        it.tool == com.badnotes.ink.model.Tool.HIGHLIGHTER -> ItemKind.HIGHLIGHTER
        else -> ItemKind.PEN
    }

    private fun kindOf(o: PageObject): ItemKind = when (o) {
        is com.badnotes.ink.model.ShapeItem -> ItemKind.SHAPES
        is com.badnotes.ink.model.TextItem, is StickyItem -> ItemKind.TEXT
        else -> ItemKind.IMAGES
    }

    /** The kinds of things on [pages], in menu order. */
    fun kindsOn(pages: List<Page>): List<ItemKind> {
        val found = HashSet<ItemKind>()
        for (p in pages) {
            for (it in p.inks) found += kindOf(it)
            for (o in p.objects) found += kindOf(o)
        }
        return ItemKind.entries.filter { it in found }
    }

    /** "Delete Specific Items": everything of [kinds] on [pages] goes; one undo step. */
    fun deleteKinds(pages: List<Page>, kinds: Set<ItemKind>) = edit {
        if (kinds.isEmpty()) return@edit
        var chain: Edit? = null
        for (page in pages.asReversed()) {
            val inks = page.inks.filter { kindOf(it) in kinds }
            val objs = page.objects.filter { kindOf(it) in kinds }
            if (inks.isEmpty() && objs.isEmpty()) continue
            page.update(inks, emptyList())
            if (objs.isNotEmpty()) page.updateObjects(objs, emptyList())
            if (page.revealed.isNotEmpty()) page.setRevealed(emptyMap())
            tiles.invalidate(page, boundsOf(inks, objs))
            val e = Edit(page, inks, emptyList(), objs, emptyList(), more = chain)
            logEdit(Edit(page, inks, emptyList(), objs, emptyList()))
            chain = e
        }
        val e = chain ?: return@edit
        undo.addLast(e)
        if (undo.size > 200) undo.removeFirst()
        redo.clear()
        publishUndo()
        _selection.value = null
        onSceneChanged()
        scheduleSave()
    }

    /** Bookmarks a page ("Add to Favorites"): saved, not an undo step (as in BadNotes). */
    fun setFavorite(page: Page, on: Boolean) {
        if (page.favorite == on) return
        page.favorite = on
        _pagesVersion.value = _pagesVersion.value + 1
        scheduleSave()
    }

    /** "Change template": [pages] get [paper]; one undo step. */
    fun changePaper(pages: List<Page>, paper: com.badnotes.ink.model.Paper) = edit {
        var chain: Edit? = null
        for (page in pages.asReversed()) {
            if (page.pdfPageIndex >= 0 || page.paper == paper) continue
            chain = Edit(page, emptyList(), emptyList(), more = chain, paperFrom = page.paper, paperTo = paper)
            applyPaper(page, paper)
        }
        val e = chain ?: return@edit
        undo.addLast(e)
        if (undo.size > 200) undo.removeFirst()
        redo.clear()
        publishUndo()
    }

    /** A new undo step; also logged for a recording unless [logged] already. */
    private fun push(e: Edit, logged: Boolean = false) {
        if (!logged) logEdit(e)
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
    fun select(
        page: Page, polygon: FloatArray,
        takesInk: (InkItem) -> Boolean = { true }, takesObject: (PageObject) -> Boolean = { true },
        /** Called (edit thread) when the loop picked up nothing, with the loop's bounds. */
        onEmpty: ((Bounds) -> Unit)? = null,
    ) = edit {
        val n = polygon.size / 2
        if (n < 3) { _selection.value = null; return@edit }
        var area = Bounds.EMPTY
        for (i in 0 until n) area = area.union(Bounds(polygon[2 * i], polygon[2 * i + 1], polygon[2 * i] + 0.01f, polygon[2 * i + 1] + 0.01f))
        val tmp = StrokeInput()
        // Anything the loop touches is picked: a stroke with a point inside the loop or crossing
        // its line, an object overlapping it at all (locked ones stay put).
        val chosen = page.query(area).filter { item ->
            if (!takesInk(item)) return@filter false
            val inputs = item.stroke.inputs
            val tol = item.size / 2f
            var px = 0f; var py = 0f
            for (i in 0 until inputs.size) {
                inputs.populate(i, tmp)
                if (Geometry.pointInPolygon(tmp.x, tmp.y, polygon, n)) return@filter true
                if (i == 0) { px = tmp.x; py = tmp.y }
                if (Geometry.nearPolyline(px, py, tmp.x, tmp.y, polygon, n, tol)) return@filter true
                px = tmp.x; py = tmp.y
            }
            false
        }
        val objs = page.objects.filter { o ->
            if (o.locked || !takesObject(o)) return@filter false
            val b = o.bounds
            val rect = floatArrayOf(b.left, b.top, b.right, b.top, b.right, b.bottom, b.left, b.bottom)
            (0 until 4).any { Geometry.pointInPolygon(rect[2 * it], rect[2 * it + 1], polygon, n) } ||
                (0 until n).any { b.contains(polygon[2 * it], polygon[2 * it + 1]) } ||
                (0 until 4).any { Geometry.nearPolyline(rect[2 * it], rect[2 * it + 1], rect[(2 * it + 2) % 8], rect[(2 * it + 3) % 8], polygon, n, 0f) }
        }
        _selection.value = selectionOf(page, chosen, objs)?.copy(outline = polygon.copyOf(n * 2))
        if (_selection.value == null) onEmpty?.invoke(area)
        onSceneChanged()
    }

    /** "Select all": everything on [page] the lasso settings include (locked objects stay out). */
    fun selectAll(page: Page, takesInk: (InkItem) -> Boolean = { true }, takesObject: (PageObject) -> Boolean = { true }) = edit {
        _selection.value = selectionOf(page, page.inks.filter(takesInk), page.objects.filter { !it.locked && takesObject(it) })
        onSceneChanged()
    }

    // ---------- lasso: colour, clipboard ----------

    /** "Color": the selected strokes (and text boxes) take [color]; one undo step. */
    fun recolor(color: Int) = edit {
        val sel = _selection.value ?: return@edit
        if (sel.locked) return@edit
        val items = sel.items.map { it.withColor(color) }
        val objs = sel.objects.map { if (it is com.badnotes.ink.model.TextItem) it.withColor(color) else it }
        val changedObjs = objs.filterIndexed { i, o -> o !== sel.objects[i] }
        val oldObjs = sel.objects.filterIndexed { i, o -> o !== objs[i] }
        if (items.isEmpty() && changedObjs.isEmpty()) return@edit
        val before = sel.page.version
        sel.page.update(sel.items, items)
        if (changedObjs.isNotEmpty()) sel.page.updateObjects(oldObjs, changedObjs)
        tiles.patchArea(sel.page, sel.bounds, before, sel.page.version)
        push(Edit(sel.page, sel.items, items, oldObjs, changedObjs))
        _selection.value = sel.copy(items = items, objects = objs)
        onSceneChanged()
        scheduleSave()
    }

    /** "Thickness": every selected stroke's line [k] times as wide; one undo step. */
    fun rethick(k: Float) = edit {
        val sel = _selection.value ?: return@edit
        if (sel.locked || sel.items.isEmpty()) return@edit
        val items = sel.items.map { it.withSize((it.size * k).coerceIn(0.3f, 200f)) }
        val before = sel.page.version
        sel.page.update(sel.items, items)
        val bounds = boundsOf(items, sel.objects)
        // Old and new outline both repainted: a thinner line leaves its old edge behind otherwise.
        tiles.patchArea(sel.page, bounds.union(sel.bounds), before, sel.page.version)
        push(Edit(sel.page, sel.items, items))
        _selection.value = sel.copy(
            items = items, bounds = bounds,
            frame = if (sel.frame.angle == 0f) frameOf(items, sel.objects, bounds) else refit(sel.frame, items, sel.objects),
        )
        onSceneChanged()
        scheduleSave()
    }

    /** [f] turned the same way, resized to fit [items] (their lines' width included) and [objects]. */
    private fun refit(f: com.badnotes.ink.model.Frame, items: List<InkItem>, objects: List<PageObject>): com.badnotes.ink.model.Frame {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        fun add(x: Float, y: Float, pad: Float) {
            val u = f.localX(x, y); val v = f.localY(x, y)
            l = minOf(l, u - pad); r = maxOf(r, u + pad); t = minOf(t, v - pad); b = maxOf(b, v + pad)
        }
        for (it in items) {
            val p = it.samples
            for (i in 0 until p.size / 2) add(p[2 * i], p[2 * i + 1], it.halfWidth)
        }
        for (o in objects) {
            val c = o.frame.corners()
            for (i in 0 until 4) add(c[2 * i], c[2 * i + 1], 0f)
        }
        if (l > r) return f
        // Back from the frame's own axes to the page: the new middle.
        val w = f.toWorld()
        val mu = (l + r) / 2; val mv = (t + b) / 2
        return com.badnotes.ink.model.Frame(w.x(mu, mv), w.y(mu, mv), r - l, b - t, f.angle)
    }

    /**
     * Scribble to erase: [items] and [objects] go from [page]; the [scribble] itself never goes in.
     * One undo step, and undo brings back what was erased with the scribble over it: the step
     * counts the scribble as removed too, so undo adds it and redo takes both away again.
     */
    fun scribbleErase(page: Page, items: List<InkItem>, objects: List<PageObject>, scribble: InkItem) = edit {
        if (items.isEmpty() && objects.isEmpty()) return@edit
        val before = page.version
        page.update(items, emptyList())
        if (objects.isNotEmpty()) page.updateObjects(objects, emptyList())
        tiles.patchArea(page, boundsOf(items, objects), before, page.version)
        push(Edit(page, items + scribble, emptyList(), objects, emptyList()))
        onSceneChanged()
        scheduleSave()
    }

    /**
     * Circle to lasso: the pen loop [loop] goes (one undo step brings it back) and what it went
     * round is selected, as if it had been drawn with the Lasso.
     */
    fun loopToLasso(
        page: Page, loop: InkItem, polygon: FloatArray,
        takesInk: (InkItem) -> Boolean, takesObject: (PageObject) -> Boolean,
    ) = edit {
        if (page.inks.none { it.id == loop.id }) return@edit
        val before = page.version
        page.update(listOf(loop), emptyList())
        tiles.patchArea(page, loop.bounds, before, page.version)
        push(Edit(page, listOf(loop), emptyList()))
        scheduleSave()
    }.also { select(page, polygon, takesInk, takesObject) }

    /** Shape editor on (its points, no move) or off (the lasso: move, turn, resize). */
    fun setEditor(on: Boolean) {
        val sel = _selection.value ?: return
        _selection.value = sel.copy(editor = on, handles = true, outline = null)
        onSceneChanged()
    }

    /** "Change shape": the selected closed shapes become [kind] in the same box, same style and turn. */
    fun changeShape(kind: com.badnotes.ink.model.ShapeKind) = changeSelectedObjects { _, o ->
        if (o is com.badnotes.ink.model.ShapeItem && o.closed) {
            val b = o.inner
            com.badnotes.ink.model.ShapeItem.create(o.id, kind, b.left, b.top, b.right, b.bottom, o.style)
                .copy(z = o.z, locked = o.locked, rotation = o.rotation)
        } else o
    }

    /**
     * Drops the lifted selection as [objects] instead (a shape whose corner was dragged); its
     * strokes go back as they were. One undo step; the shape stays selected for more edits.
     */
    fun dropReplaced(objects: List<PageObject>, onDropped: () -> Unit) = edit {
        val sel = lifted ?: return@edit
        lifted = null
        val before = sel.page.version
        sel.page.update(emptyList(), sel.items)
        sel.page.updateObjects(emptyList(), objects)
        log?.add(sel.page.uid, com.badnotes.ink.model.EditLog.Kind.OTHER, added = sel.items) // back from the lift
        val bounds = boundsOf(sel.items, objects)
        tiles.patchArea(sel.page, bounds.union(sel.bounds), before, sel.page.version)
        push(Edit(sel.page, emptyList(), emptyList(), sel.objects, objects))
        // Still in the shape editor.
        _selection.value = selectionOf(sel.page, sel.items, objects)?.copy(handles = true, editor = true)
        onDropped()
        onSceneChanged()
        scheduleSave()
    }

    /** "Resize / rotate": the selection shows its box with handles (instead of the lasso loop). */
    fun showHandles() {
        val sel = _selection.value ?: return
        _selection.value = sel.copy(handles = true, outline = null)
        onSceneChanged()
    }

    /**
     * The selection bar's expand arrows: the resize / rotate handles on, or off again (the box
     * stays, to move it). Not in the shape editor, which needs its handles.
     */
    fun toggleHandles() {
        val sel = _selection.value ?: return
        if (sel.editor) return
        if (!sel.handles) { showHandles(); return }
        _selection.value = sel.copy(handles = false, outline = null)
        onSceneChanged()
    }

    /**
     * Shape colour, fill and stroke settings: [change] applied to every selected shape. Live (a
     * slider being dragged): only the newest change waits, and a run of them is one undo step.
     */
    fun restyleShapes(change: (com.badnotes.ink.model.ShapeStyle) -> com.badnotes.ink.model.ShapeStyle) =
        changeSelectedObjectsLive { _, o -> if (o is com.badnotes.ink.model.ShapeItem) o.withStyle(change(o.style)) else o }

    /** A selected text box's colour, size and format (BadNotes' text bar on a selection); live, as [restyleShapes]. */
    fun restyleText(color: Int, size: Float, format: com.badnotes.ink.model.TextFormat) = changeSelectedObjectsLive { _, o ->
        if (o is com.badnotes.ink.model.TextItem) o.withColor(color).withSize(size).withFormat(format) else o
    }

    /** "Resize": the selection [k] times as big around its middle; one undo step. */
    fun scaleSelection(k: Float) = edit {
        val sel = _selection.value ?: return@edit
        if (sel.locked || k == 1f || k <= 0f) return@edit
        val xf = com.badnotes.ink.model.Xform.scale(sel.frame, 0f, 0f, k, k)
        val items = sel.items.map { StrokeOps.transformed(it, xf) }
        val objs = sel.objects.map { StrokeOps.transformed(it, xf) }
        val before = sel.page.version
        sel.page.update(sel.items, items)
        if (objs.isNotEmpty()) sel.page.updateObjects(sel.objects, objs)
        val bounds = boundsOf(items, objs)
        tiles.patchArea(sel.page, bounds.union(sel.bounds), before, sel.page.version)
        push(Edit(sel.page, sel.items, items, sel.objects, objs))
        _selection.value = Selection(sel.page, items, bounds, objs, singleOf(items, objs)?.frame ?: xf.apply(sel.frame), null, true, sel.editor)
        onSceneChanged()
        scheduleSave()
    }

    /** Collapse / Expand (BadNotes): the selected sticky notes fold to a small square or open again; one undo step. */
    fun toggleCollapse() = changeSelectedObjects { _, o -> if (o is StickyItem) o.withCollapsed(!o.collapsed) else o }

    /** Sticky note colour: the selected notes get [color] paper; one undo step. */
    fun recolorNotes(color: Int) = changeSelectedObjects { _, o -> if (o is StickyItem) o.withColor(color) else o }

    /**
     * "Convert to text": the selected strokes give way to a text box with [text] where they were
     * (about as tall as the writing, in its colour); one undo step. The box is selected.
     */
    fun replaceWithText(text: String) = edit {
        val sel = _selection.value ?: return@edit
        if (sel.locked || sel.items.isEmpty() || text.isBlank()) return@edit
        val ink = boundsOf(sel.items, emptyList())
        val lines = text.count { it == '\n' } + 1
        val size = (ink.height / lines * 0.7f).coerceIn(8f, 72f)
        val color = sel.items.groupingBy { it.color }.eachCount().maxBy { it.value }.key
        val box = com.badnotes.ink.model.TextItem.of(
            NoteDocument.nextId(), text.trim(), size, color, ink.left, ink.top,
            (sel.page.width - ink.left - 24f).coerceAtLeast(com.badnotes.ink.model.TextItem.MIN_WIDTH * 3),
            NoteDocument.nextId(), false,
        )
        val before = sel.page.version
        sel.page.update(sel.items, emptyList())
        sel.page.updateObjects(emptyList(), listOf(box))
        tiles.patchArea(sel.page, ink.union(box.bounds), before, sel.page.version)
        push(Edit(sel.page, sel.items, emptyList(), emptyList(), listOf(box)))
        _selection.value = Selection(sel.page, emptyList(), box.bounds, listOf(box), handles = true)
        onSceneChanged()
        scheduleSave()
    }

    /**
     * Crops [img] to [crop] (0..1 of the whole picture) and the freehand outline [clip] (0..1 of
     * the cropped part, or null): the shown part stays where it was on the page, at the same
     * size, turned the same. Nothing is cut from the file: cropping again can bring it all back.
     */
    fun cropImage(page: Page, img: com.badnotes.ink.model.ImageItem, crop: Bounds, clip: FloatArray?) = edit {
        val now = page.objects.firstOrNull { it.id == img.id } as? com.badnotes.ink.model.ImageItem ?: return@edit
        val b = now.box
        val c = now.crop
        // The whole picture's size and its top-left, in the box's own (unturned) frame.
        val fullW = b.width / c.width
        val fullH = b.height / c.height
        val fx = -b.width / 2 - c.left * fullW
        val fy = -b.height / 2 - c.top * fullH
        val lx = fx + crop.centerX * fullW
        val ly = fy + crop.centerY * fullH
        val r = Math.toRadians(now.rotation.toDouble())
        val cx = b.centerX + (lx * kotlin.math.cos(r) - ly * kotlin.math.sin(r)).toFloat()
        val cy = b.centerY + (lx * kotlin.math.sin(r) + ly * kotlin.math.cos(r)).toFloat()
        val w = crop.width * fullW
        val h = crop.height * fullH
        val cropped = now.withCrop(Bounds(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), crop, clip)
        val before = page.version
        page.updateObjects(listOf(now), listOf(cropped))
        tiles.patchArea(page, now.bounds.union(cropped.bounds), before, page.version)
        push(Edit(page, emptyList(), emptyList(), listOf(now), listOf(cropped)))
        _selection.value = selectionOf(page, emptyList(), listOf(cropped))?.copy(handles = true)
        onSceneChanged()
        scheduleSave()
    }

    /** "Copy": the selection goes to the app clipboard. */
    fun copySelection() = edit {
        val sel = _selection.value ?: return@edit
        Clipboard.put(sel.items, sel.objects, sel.bounds, doc.dir)
    }

    /** "Cut": copy, then delete. */
    fun cutSelection() {
        copySelection()
        deleteSelection()
    }

    /** "Duplicate": a copy a little to the right and down, selected (the clipboard is left alone). */
    fun duplicateSelection() = edit {
        val sel = _selection.value ?: return@edit
        place(sel.page, sel.items, sel.objects, 16f, 16f, doc.dir)
    }

    /**
     * "Paste": the clipboard centred at ([x], [y]) on [page] (page units), on top of everything,
     * selected. Images copied from another note bring their files along.
     */
    fun paste(page: Page, x: Float, y: Float) = edit {
        if (Clipboard.isEmpty) return@edit
        val b = Clipboard.bounds
        // Centred on (x, y) but kept on the page (pasting near an edge never cuts it off).
        fun keep(d: Float, lo: Float, hi: Float, max: Float) = if (hi - lo >= max) -lo else d.coerceIn(-lo, max - hi)
        val dx = keep(x - b.centerX, b.left, b.right, page.width)
        val dy = keep(y - b.centerY, b.top, b.bottom, page.height)
        place(page, Clipboard.items, Clipboard.objects, dx, dy, Clipboard.noteDir)
    }

    /** Adds copies of [items]/[objects] moved by ([dx], [dy]) to [page] with new ids, above all; one undo step. */
    private fun place(page: Page, items: List<InkItem>, objects: List<PageObject>, dx: Float, dy: Float, fromDir: java.io.File?) {
        // New z in the same order as before (all above what is on the page now).
        val all = (items.map { it.z to (it as Any) } + objects.map { it.z to (it as Any) }).sortedBy { it.first }
        val newItems = ArrayList<InkItem>()
        val newObjs = ArrayList<PageObject>()
        for ((_, x) in all) {
            val z = NoteDocument.nextId()
            when (x) {
                is InkItem -> newItems += StrokeOps.translated(x, dx, dy).withZ(z)
                is PageObject -> {
                    val b = x.box.offset(dx, dy)
                    if (x is com.badnotes.ink.model.ImageItem && fromDir != null && fromDir != doc.dir) {
                        val name = "img_${System.currentTimeMillis()}_${newObjs.size}"
                        // The picture's file could not be copied: leave it out rather than paste a blank.
                        val copied = runCatching { java.io.File(fromDir, x.fileName).copyTo(java.io.File(doc.dir, name)) }.isSuccess
                        if (copied) newObjs += x.withFile(name, NoteDocument.nextId(), z, b)
                    } else newObjs += x.duplicate(NoteDocument.nextId(), z, b)
                }
            }
        }
        val before = page.version
        page.update(emptyList(), newItems)
        if (newObjs.isNotEmpty()) page.updateObjects(emptyList(), newObjs)
        val area = boundsOf(newItems, newObjs)
        tiles.patchArea(page, area, before, page.version)
        push(Edit(page, emptyList(), newItems, emptyList(), newObjs))
        _selection.value = Selection(page, newItems.sortedWith(Page.ORDER), area, newObjs.sortedWith(Page.OBJECT_ORDER))
        onSceneChanged()
        scheduleSave()
    }

    /** Selects exactly [objects] (tap, hold, or just inserted); [editor]: a shape in its editor. */
    fun selectObjects(page: Page, objects: List<PageObject>, editor: Boolean = false) = edit {
        _selection.value = selectionOf(page, emptyList(), objects)?.copy(handles = true, editor = editor)
        onSceneChanged()
    }

    fun clearSelection() {
        _selection.value = null
        onSceneChanged()
    }

    fun deleteSelection() = edit {
        val sel = _selection.value ?: return@edit
        val before = sel.page.version
        sel.page.update(sel.items, emptyList())
        if (sel.objects.isNotEmpty()) sel.page.updateObjects(sel.objects, emptyList())
        tiles.patchArea(sel.page, sel.bounds, before, sel.page.version)
        push(Edit(sel.page, sel.items, emptyList(), sel.objects))
        _selection.value = null
        onSceneChanged()
        scheduleSave()
    }

    private var lifted: Selection? = null

    /** Takes the selection off the page so it can be dragged as an overlay. */
    fun liftSelection(onLifted: (Selection) -> Unit) = edit {
        val sel = _selection.value ?: return@edit
        val before = sel.page.version
        sel.page.update(sel.items, emptyList())
        if (sel.objects.isNotEmpty()) sel.page.updateObjects(sel.objects, emptyList())
        // A recording shows it off the page while it is dragged (drawn where it is dragged).
        log?.add(sel.page.uid, com.badnotes.ink.model.EditLog.Kind.OTHER, removed = sel.items, objRemoved = sel.objects)
        onLifting?.invoke(sel.page, sel.bounds, sel.page.version)
        // Patched now (not queued): the old spot must never show the lifted content again.
        tiles.patchArea(sel.page, sel.bounds, before, sel.page.version)
        lifted = sel
        onLifted(sel)
        onSceneChanged()
    }

    /**
     * Drops the lifted selection moved by (dx, dy) as new strokes; one undo step.
     * Runs after [liftSelection] on the same thread, so it works even if the pen is lifted
     * before the lift finished.
     */
    /**
     * Editor thread, just before a dropped selection is patched into the tiles: the page, the
     * area and the page version that holds it (the scene stops floating it over those tiles).
     */
    @Volatile var onLanding: ((Page, Bounds, Long) -> Unit)? = null

    /** Editor thread, once a lifted selection is off the page and before its tiles are patched. */
    @Volatile var onLifting: ((Page, Bounds, Long) -> Unit)? = null

    fun dropSelection(
        dx: Float, dy: Float, xf: com.badnotes.ink.model.Xform? = null,
        /** Dropped on another page: lands there ([dx], [dy] are then in that page's units). */
        target: Page? = null,
        onDropped: () -> Unit,
    ) = edit {
        val sel = lifted ?: return@edit
        lifted = null
        if (target != null && target !== sel.page && xf == null) {
            dropOnPage(sel, target, dx, dy)
            onDropped()
            return@edit
        }
        val still = dx == 0f && dy == 0f && xf == null
        // Strokes and objects keep their z: moving one never changes what it covers.
        val moved = when {
            still -> sel.items
            xf != null -> sel.items.map { StrokeOps.transformed(it, xf) }
            else -> sel.items.map { StrokeOps.translated(it, dx, dy) }
        }
        val movedObjs = when {
            still -> sel.objects
            xf != null -> sel.objects.map { StrokeOps.transformed(it, xf) }
            else -> sel.objects.map { it.moved(dx, dy) }
        }
        val before = sel.page.version
        sel.page.update(emptyList(), moved)
        if (movedObjs.isNotEmpty()) sel.page.updateObjects(emptyList(), movedObjs)
        val bounds = boundsOf(moved, movedObjs)
        onLanding?.invoke(sel.page, bounds, sel.page.version)
        // The tiles are ready before the dragged overlay goes away (onDropped): no blink.
        tiles.patchArea(sel.page, bounds, before, sel.page.version)
        if (!still) push(Edit(sel.page, sel.items, moved, sel.objects, movedObjs))
        else log?.add(sel.page.uid, com.badnotes.ink.model.EditLog.Kind.OTHER, added = sel.items, objAdded = sel.objects) // back from the lift
        // The frame turns and stretches with the content (a lone object's is its own box).
        val frame = when {
            still -> sel.frame
            xf != null -> singleOf(moved, movedObjs)?.frame ?: xf.apply(sel.frame)
            else -> sel.frame.offset(dx, dy)
        }
        // A move carries the lasso outline along; a turn or stretch shows the box from then on.
        val outline = when {
            still -> sel.outline
            xf != null -> null
            else -> sel.outline?.let { o -> FloatArray(o.size) { i -> o[i] + if (i % 2 == 0) dx else dy } }
        }
        _selection.value = Selection(sel.page, moved, bounds, movedObjs, frame, outline, sel.handles || xf != null, sel.editor)
        onDropped()
        onSceneChanged()
        scheduleSave()
    }

    /** The lifted [sel] goes to [target] page, moved by (dx, dy) in its units; one undo step. */
    private fun dropOnPage(sel: Selection, target: Page, dx: Float, dy: Float) {
        val moved = sel.items.map { StrokeOps.translated(it, dx, dy) }
        val movedObjs = sel.objects.map { it.moved(dx, dy) }
        // Off the old page: already off since the lift (its tiles were patched then).
        val before = target.version
        target.update(emptyList(), moved)
        if (movedObjs.isNotEmpty()) target.updateObjects(emptyList(), movedObjs)
        val bounds = boundsOf(moved, movedObjs)
        onLanding?.invoke(target, bounds, target.version)
        tiles.patchArea(target, bounds, before, target.version)
        push(Edit(sel.page, sel.items, emptyList(), sel.objects, emptyList(), more = Edit(target, emptyList(), moved, emptyList(), movedObjs)))
        val outline = sel.outline?.let { o -> FloatArray(o.size) { i -> o[i] + if (i % 2 == 0) dx else dy } }
        _selection.value = Selection(target, moved, bounds, movedObjs, sel.frame.offset(dx, dy), outline, sel.handles, sel.editor)
        onSceneChanged()
        scheduleSave()
    }

    // ---------- objects ----------

    /** Places [obj] (on top: its z is new) and selects it, ready to move or resize. */
    fun addObject(page: Page, obj: PageObject, select: Boolean = true) = edit {
        val before = page.version
        page.updateObjects(emptyList(), listOf(obj))
        tiles.patchArea(page, obj.bounds, before, page.version)
        push(Edit(page, emptyList(), emptyList(), objAdded = listOf(obj)))
        if (select) _selection.value = Selection(page, emptyList(), obj.bounds, listOf(obj), handles = true)
        onSceneChanged()
        scheduleSave()
    }

    /** "Clear page": every stroke and object on [page] goes, as one undo step. */
    fun clearPage(page: Page) = edit {
        val inks = page.inks
        val objs = page.objects
        if (inks.isEmpty() && objs.isEmpty()) return@edit
        page.update(inks, emptyList())
        page.updateObjects(objs, emptyList())
        if (page.revealed.isNotEmpty()) page.setRevealed(emptyMap())
        tiles.invalidatePage(page)
        push(Edit(page, inks, emptyList(), objs, emptyList()))
        _selection.value = null
        onSceneChanged()
        scheduleSave()
    }

    // ---------- tape ----------

    /**
     * Tap on a tape: reveal what is under it (the tape turns faint, what was written on it
     * hides) or cover it again. Not an edit: no undo step, not saved.
     */
    fun toggleTape(page: Page, tape: InkItem) = edit {
        val now = page.revealed
        val next = if (tape.id in now) now - tape.id else now + (tape.id to page.onTape(tape))
        val before = page.version
        page.setRevealed(next)
        tiles.patchArea(page, tape.bounds.inset(2f), before, page.version)
        onSceneChanged()
    }

    /** Shows (or covers again) what's under [tape]: the tape quiz's Reveal. Not an edit. */
    fun setTapeRevealed(page: Page, tape: InkItem, reveal: Boolean) = edit {
        val now = page.revealed
        if ((tape.id in now) == reveal) return@edit
        val next = if (reveal) now + (tape.id to page.onTape(tape)) else now - tape.id
        val before = page.version
        page.setRevealed(next)
        tiles.patchArea(page, tape.bounds.inset(2f), before, page.version)
        onSceneChanged()
    }

    /** Covers every tape again on [pages] (a quiz starts and ends with everything covered). */
    fun coverAllTape(pages: List<Page>) = edit {
        for (page in pages) {
            val now = page.revealed
            if (now.isEmpty()) continue
            val area = page.inks.filter { it.id in now }.fold(Bounds.EMPTY) { a, it -> a.union(it.bounds.inset(2f)) }
            val before = page.version
            page.setRevealed(emptyMap())
            if (area != Bounds.EMPTY) tiles.patchArea(page, area, before, page.version) else tiles.invalidate(page, page.pageBounds)
        }
        onSceneChanged()
    }

    // ---------- recording playback ----------

    /**
     * Shows [page] as a playing recording has it: [compute] (run here, on the edit thread) gives
     * the page at that moment (null: as it is) and the area that changed; the cached tiles are
     * redrawn there right away, like a tape reveal. Not an edit: no undo step, not saved.
     * [onDone] gets the page version the tiles now show and the area redrawn.
     */
    fun runPlayback(
        page: Page,
        compute: () -> Pair<com.badnotes.ink.model.PagePlayback?, Bounds>,
        onDone: (version: Long, area: Bounds) -> Unit = { _, _ -> },
    ) = edit {
        val (value, area) = compute()
        val before = page.version
        val after = page.setPlayback(value)
        tiles.patchArea(page, area, before, after)
        onDone(after, area)
        onSceneChanged()
    }

    /** "Remove all tape" on [page]: one undo step. */
    fun removeAllTape(page: Page) = edit {
        val tapes = page.inks.filter { it.isTape }
        if (tapes.isEmpty()) return@edit
        page.update(tapes, emptyList())
        if (page.revealed.isNotEmpty()) page.setRevealed(emptyMap())
        tiles.invalidate(page, tapes.fold(Bounds.EMPTY) { a, it -> a.union(it.bounds) })
        push(Edit(page, tapes, emptyList()))
        _selection.value = null
        onSceneChanged()
        scheduleSave()
    }

    // ---------- text editing ----------

    /** Takes [item] off the page while its text is edited in the on-screen field (no double text). */
    fun beginTextEdit(page: Page, item: PageObject) = edit {
        _selection.value = null
        val before = page.version
        page.updateObjects(listOf(item), emptyList())
        // A recording shows the text being typed instead (see EditorViewModel.updateText).
        log?.add(page.uid, com.badnotes.ink.model.EditLog.Kind.OTHER, objRemoved = listOf(item))
        tiles.patchArea(page, item.bounds, before, page.version)
        onSceneChanged()
    }

    /**
     * Ends an edit: [new] replaces [old] (either may be null: a new box, or text cleared) as one
     * undo step, and stays selected. Unchanged text just goes back.
     */
    fun endTextEdit(page: Page, old: PageObject?, new: PageObject?) = edit {
        val before = page.version
        // Replaced by id: a text box was taken off while typing, a sticky note stays on.
        page.updateObjects(listOfNotNull(old), listOfNotNull(new))
        val area = (old?.bounds ?: Bounds.EMPTY).union(new?.bounds ?: Bounds.EMPTY)
        tiles.patchArea(page, area, before, page.version)
        val same = when {
            old is com.badnotes.ink.model.TextItem && new is com.badnotes.ink.model.TextItem ->
                old.text == new.text && old.size == new.size && old.color == new.color && old.bounds == new.bounds && old.format == new.format
            old is StickyItem && new is StickyItem -> old.text == new.text && old.bounds == new.bounds
            else -> false
        }
        if (!same && (old != null || new != null)) {
            push(Edit(page, emptyList(), emptyList(), listOfNotNull(old), listOfNotNull(new)))
            scheduleSave()
        } else if (old != null || new != null) {
            // Back as it was (it was off the page while typing, see beginTextEdit).
            log?.add(page.uid, com.badnotes.ink.model.EditLog.Kind.OTHER, objRemoved = listOfNotNull(old), objAdded = listOfNotNull(new))
        }
        _selection.value = new?.let { selectionOf(page, emptyList(), listOf(it))?.copy(handles = true) }
        onSceneChanged()
    }

    /** Replaces the selected objects with [change]d copies as one undo step; keeps them selected. */
    private fun changeSelectedObjects(change: (Page, PageObject) -> PageObject) = edit { applyObjectChange(change, live = false) }

    /** The live changes not yet applied, as one (they're cheap to run; the page work is what costs). */
    private var pendingLive: ((Page, PageObject) -> PageObject)? = null
    private val liveLock = Any()
    /** The undo step the last live change made, and when: changes close together join it. */
    private var liveEdit: Edit? = null
    private var liveAt = 0L

    /**
     * As [changeSelectedObjects], for changes that come many a second (a width or opacity slider):
     * at most one task waits on the edit thread (with every change since), so the page keeps up with the finger;
     * changes less than [LIVE_JOIN_MS] apart are one undo step.
     */
    private fun changeSelectedObjectsLive(change: (Page, PageObject) -> PageObject) {
        val first = synchronized(liveLock) {
            val prev = pendingLive
            pendingLive = if (prev == null) change else { p, o -> change(p, prev(p, o)) }
            prev == null
        }
        if (!first) return // the waiting task takes this one too
        edit {
            val c = synchronized(liveLock) { pendingLive.also { pendingLive = null } }
            if (c != null) applyObjectChange(c, live = true)
        }
    }

    private fun applyObjectChange(change: (Page, PageObject) -> PageObject, live: Boolean) {
        val sel = _selection.value ?: return
        if (sel.objects.isEmpty()) return
        val now = sel.objects.map { change(sel.page, it) }
        val before = sel.page.version
        sel.page.updateObjects(sel.objects, now)
        // A change can resize objects (a wider shape outline): repaint and re-fit to both.
        val bounds = boundsOf(sel.items, now)
        tiles.patchArea(sel.page, sel.bounds.union(bounds), before, sel.page.version)
        val t = android.os.SystemClock.uptimeMillis()
        val last = liveEdit
        if (live && last != null && undo.lastOrNull() === last && redo.isEmpty() && last.page === sel.page &&
            t - liveAt < LIVE_JOIN_MS && last.objAdded.map { it.id } == sel.objects.map { it.id }
        ) {
            // Same run: the step now goes from before the run to this.
            logEdit(Edit(sel.page, emptyList(), emptyList(), sel.objects, now))
            undo.removeLastOrNull()
            val joined = Edit(sel.page, emptyList(), emptyList(), last.objRemoved, now)
            push(joined, logged = true)
            liveEdit = joined
        } else {
            val e = Edit(sel.page, emptyList(), emptyList(), sel.objects, now)
            push(e)
            liveEdit = if (live) e else null
        }
        liveAt = t
        _selection.value = if (bounds == sel.bounds) sel.copy(objects = now)
        else Selection(sel.page, sel.items, bounds, now, outline = sel.outline, handles = sel.handles, editor = sel.editor)
        onSceneChanged()
        scheduleSave()
    }

    /** Bring to Front: above every stroke and object. */
    fun bringToFront() = reorder(front = true)

    /** Send to Back: below every stroke and object. */
    fun sendToBack() = reorder(front = false)

    /**
     * Moves the whole selection (objects, and strokes with them, e.g. a sticky note's content)
     * to the top or bottom of the paint order; inside the selection the order stays the same.
     */
    private fun reorder(front: Boolean) = edit {
        val sel = _selection.value ?: return@edit
        if (sel.locked) return@edit
        val all = (sel.items.map { it.z to (it as Any) } + sel.objects.map { it.z to (it as Any) }).sortedBy { it.first }
        var z = sel.page.minZ() - all.size - 1
        val items = ArrayList<InkItem>()
        val objs = ArrayList<PageObject>()
        for ((_, x) in all) {
            val nz = if (front) NoteDocument.nextId() else z++
            when (x) {
                is InkItem -> items += x.withZ(nz)
                is PageObject -> objs += x.copy(z = nz)
            }
        }
        val before = sel.page.version
        sel.page.update(sel.items, items)
        sel.page.updateObjects(sel.objects, objs)
        tiles.patchArea(sel.page, sel.bounds, before, sel.page.version)
        push(Edit(sel.page, sel.items, items, sel.objects, objs))
        _selection.value = sel.copy(items = items.sortedWith(Page.ORDER), objects = objs.sortedWith(Page.OBJECT_ORDER))
        onSceneChanged()
        scheduleSave()
    }

    fun toggleLock() {
        val lock = !(_selection.value?.locked ?: return)
        changeSelectedObjects { _, o -> o.copy(locked = lock) }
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

    /** Told after each save (the handwriting is read again for search then). */
    @Volatile var onSaved: (() -> Unit)? = null

    suspend fun saveNow(force: Boolean = false) {
        if (!dirty && !force) return
        dirty = false
        _saving.value = true
        try {
            repo.save(doc, pdf())
            onSaved?.invoke()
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
        /** Live changes (a slider) closer together than this are one undo step. */
        private const val LIVE_JOIN_MS = 1200L
    }
}
