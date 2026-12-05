package com.badnotes.ink.render

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import kotlin.math.max
import kotlin.math.min

/** Things drawn above the page content (selection box, dragged strokes, eraser ring). */
data class Overlay(
    val selectionPage: Int = -1,
    val selectionBounds: Bounds? = null,
    val floating: List<InkItem> = emptyList(),
    /** Objects being dragged (already at their resized bounds while a handle is dragged). */
    val floatingObjects: List<com.badnotes.ink.model.PageObject> = emptyList(),
    /** Draw the frame's corner handles (scale) and rotate handle. */
    val handles: Boolean = false,
    /** The rotate handle with the others (not in the shape editor). */
    val rotate: Boolean = true,
    /** Also the side handles (stretch). */
    val sides: Boolean = false,
    /** The selection box (page units, before [floatDx]/[floatDy]); null: upright [selectionBounds]. */
    val frame: com.badnotes.ink.model.Frame? = null,
    /** Turn/stretch shown on the dragged content (page units, before the float offset). */
    val floatMatrix: com.badnotes.ink.model.Affine? = null,
    /** The change [floatMatrix] comes from: dragged shapes are drawn reshaped by it, their lines not scaled. */
    val floatXform: com.badnotes.ink.model.Xform? = null,
    /** Alignment guides while moving (x0, y0, x1, y1 per line, page units of the selection's page). */
    val guides: FloatArray? = null,
    /** The lasso loop shown as the selection's border (page units, before the float offset); null: the frame. */
    val outline: FloatArray? = null,
    /** "Edit shape": the shape's corners (page units), each with a handle. */
    val vertices: FloatArray? = null,
    val floatDx: Float = 0f,
    val floatDy: Float = 0f,
    /** [floatingObjects] are new (a shape being drawn), not lifted off the page: always drawn. */
    val preview: Boolean = false,
    val eraserX: Float = -1f,
    val eraserY: Float = -1f,
    val eraserRadiusPx: Float = 0f,
)

/**
 * Draws the regular (multi-buffered) scene on the renderer thread:
 * desk → page shadow → cached tiles (or scaled tiles from another zoom level, or vector
 * fallback) → overlays. Missing/dirty tiles are queued for the background workers.
 */
class SceneRenderer(
    private val doc: NoteDocument,
    val tiles: TileCache,
    private val quality: QualityGovernor,
    val thumbs: PageThumbnails,
) {
    @Volatile var overlay = Overlay()
        set(v) {
            field = v
            onOverlay?.invoke(v)
        }

    /** Told each new [overlay] (the thread that set it): a recording logs what was dragged. */
    @Volatile var onOverlay: ((Overlay) -> Unit)? = null

    /** A change on its way into the tiles: [version] of page [page] has it in [area]. */
    class Landing(val page: Int, val area: Bounds, val version: Long)

    /**
     * Set by the editor thread once the lifted selection is off the page, before the tiles are
     * patched. The floating copy shows only from then on, and not over the tiles (as drawn this
     * frame) that still show it in place: both at once looked darker for a frame (highlighter),
     * neither left a hole.
     */
    @Volatile var lifting: Landing? = null
    private val liftClip = android.graphics.Path()

    /**
     * Set by the editor thread before the drop is patched into the tiles. While the floating copy
     * is still up, it is drawn only over the tiles (as drawn this frame) that don't show the
     * drop yet: on both it looked darker for a frame (highlighter).
     */
    @Volatile var landing: Landing? = null
    private val landingClip = android.graphics.Path()
    private val landingMatrix = Matrix()

    /** The tile drawn this frame for each key on screen (null: filled from elsewhere). */
    private val drawnTiles = HashMap<TileKey, Tile?>()

    /** True while the eraser (or a drag) is running: the view sets it for the gesture. */
    @Volatile var interacting = false

    /**
     * A recording playing back: strokes drawn over the tiles this frame (being written, cut to
     * where the pen had got, or finished since the tiles were last updated). See [PlaybackDriver].
     */
    @Volatile var playbackLive: List<Pair<Page, InkItem>> = emptyList()

    /** What showed over [page] at that moment of the recording ([matrix]: page → where it showed). */
    class PlaybackOver(
        val page: Page,
        val inks: List<InkItem>,
        val objects: List<com.badnotes.ink.model.PageObject>,
        val matrix: FloatArray?,
    )

    /** A recording playing back: what showed over the pages then (dragged, previewed, typed...). */
    @Volatile var playbackOver: List<PlaybackOver> = emptyList()

    /** Drawn over everything, in screen pixels (laser pointer, ruler, zoom box). */
    @Volatile var onTop: ((Canvas, ViewState) -> Unit)? = null

    /** True while a recording plays back with its ink (page pictures wait until it ends). */
    @Volatile var playbackActive = false

    /** While a pinch is running, tiles are locked to this level and simply scaled. */
    @Volatile var lockedLevel: Int? = null

    /** BadNotes' desk behind the pages: #F6F6F4, or #111113 in dark mode (follows the system, as the theme does). */
    private val desk: Int get() = deskColor()
    /** BadNotes' page edge: two hard rings, black 12 % all round and black 6 % dropped 2 (page units). */
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1F000000 }
    private val shadowLow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x0F000000 }
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tilePaintFast = Paint()
    private val whitePaint = Paint().apply { color = 0xFFFFFFFF.toInt() }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xFF5B6CFF.toInt()
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f, 6f), 0f)
    }
    // BadNotes' selection look: accent #2D3260, sizes in dp
    private val dpx = android.content.res.Resources.getSystem().displayMetrics.density
    private val selectionFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x142D3260 }
    private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val handleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * dpx
        color = SEL_ACCENT
    }
    /** The box round the selection: a thin solid accent line. */
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * dpx
        color = SEL_ACCENT
    }
    /** White under the lasso's dashes. */
    private val antsUnder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.4f * dpx
        strokeJoin = Paint.Join.ROUND
        color = 0xFFFFFFFF.toInt()
    }
    private val knobRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * dpx
        color = 0xFFFFFFFF.toInt()
    }
    private val knobInner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * dpx
        color = 0xFFFFFFFF.toInt()
    }
    private val pillRect = android.graphics.RectF()
    private val vertexRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * dpx
        color = SEL_ACCENT
    }
    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0x99000000.toInt()
    }
    private val pageMatrix = Matrix()

    // ---- feedback layers that bridge the gap until tiles are re-rendered ----

    private class Pending(val page: Page, val item: InkItem, val version: Long) {
        /** The main view's tiles show it (the Zoom Window's may not yet). */
        @Volatile var mainOk = false
    }
    /**
     * A short piece of a precise-eraser sweep, painted as paper until the tiles under it show
     * the erase. Pieces are small so finished ones drop out while a long scribble goes on,
     * keeping the overlay (and its clip path) small however long the user erases.
     */
    private class Chunk(val page: Page, val allowed: Set<com.badnotes.ink.model.Tool>?) {
        var masks: List<com.badnotes.ink.model.EraseMask> = emptyList()
        var bounds: Bounds = Bounds.EMPTY
        var lastSeq = 0L
        var points = 0
        val created = SystemClock.uptimeMillis()
        /** Page version that contains every move in this chunk (-1 until the editor applied them). */
        @Volatile var appliedVersion = -1L
        var path: android.graphics.Path? = null
    }

    private val pending = java.util.concurrent.CopyOnWriteArrayList<Pending>()
    private val trails = java.util.concurrent.CopyOnWriteArrayList<Chunk>()

    /** A just-finished stroke, drawn on top until the tiles under it include it. */
    fun addPending(page: Page, item: InkItem, version: Long) {
        pending += Pending(page, item, version)
    }

    /**
     * An object just placed (draw and hold): drawn on top from the frame the live preview goes
     * until the tiles under it show it, so it never blinks out in between. [version] is the page
     * version that holds it, -1 until the editor has added it.
     */
    private class PendingObject(val page: Page, val obj: com.badnotes.ink.model.PageObject, val since: Long) {
        @Volatile var version = -1L
    }

    private val pendingObjects = java.util.concurrent.CopyOnWriteArrayList<PendingObject>()

    fun addPendingObject(page: Page, obj: com.badnotes.ink.model.PageObject) {
        pendingObjects += PendingObject(page, obj, SystemClock.uptimeMillis())
    }

    /** Precise-eraser sweep: paper is painted over it until the re-rendered tiles arrive. */
    /**
     * [allowed]: the kinds of ink this erase removes ("Erase only"), or null for all. With a
     * filter the trail shows the page without just those kinds (what stays is drawn again).
     */
    fun addEraseTrail(
        page: Page, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, seq: Long, allowed: Set<com.badnotes.ink.model.Tool>? = null,
    ) = synchronized(trails) {
        var c = trails.lastOrNull()
        if (c == null || c.page !== page || c.allowed != allowed || c.points >= CHUNK_POINTS || c.appliedVersion >= 0) {
            c = Chunk(page, allowed)
            trails += c
        }
        c.masks = com.badnotes.ink.model.EraseMask.append(c.masks, x0, y0, x1, y1, radius)
        c.bounds = c.bounds.union(Bounds.ofPoints(x0, y0, x1, y1).inset(radius + 1f))
        c.lastSeq = seq
        c.points++
        c.path = null
    }

    /** The eraser touch was cancelled (it became a pinch): drop its feedback at once. */
    fun clearEraseTrails() = synchronized(trails) { trails.clear() }

    /** Edit thread: eraser moves up to [seq] are in [page] as of [version]. */
    fun markEraseApplied(page: Page, seq: Long, version: Long) = synchronized(trails) {
        for (c in trails) {
            if (c.page === page && c.appliedVersion < 0 && c.lastSeq <= seq) c.appliedVersion = version
        }
    }

    private val tmpMatrix = Matrix()
    private val dst = RectF()
    private val src = android.graphics.Rect()
    private val srcF = RectF()

    /**
     * The Zoom Window's panel: [view] shows the zoomed part of the page in a region of the
     * screen ([left], [top], view.width × view.height px). [marker] is the part shown, on page
     * [markerPage] (page units), outlined on the main view. [margin]: the auto-advance strip's
     * share of the panel's width (0 = none).
     */
    class Panel(
        val view: ViewState, val left: Float, val top: Float,
        val markerPage: Page, val marker: Bounds, val margin: Float,
    )

    @Volatile var panel: Panel? = null

    private val panelBg = Paint().apply { color = 0xFFDCDAD4.toInt() }
    private val markerFill = Paint().apply { color = 0x1A2D3260 }
    private val markerStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0xFF2D3260.toInt()
    }
    private val marginPaint = Paint().apply { color = 0x142D3260 }
    private val marginEdge = Paint().apply { color = 0x662D3260; strokeWidth = 2f }
    private val panelEdge = Paint().apply { color = 0x33000000; strokeWidth = 2f }

    fun draw(canvas: Canvas, view: ViewState) {
        val start = SystemClock.elapsedRealtimeNanos()
        // While erasing or zooming, never draw vectors in the frame: missing tiles show paper
        // for a moment instead of costing milliseconds every frame.
        vectorBudget = if (interacting || lockedLevel != null) 0 else VECTOR_STROKES_PER_FRAME
        canvas.drawColor(desk)
        drawnTiles.clear()
        val lifted = lifting
        val landed = landing
        // Page pictures are made only while nothing is being drawn or erased.
        thumbs.paused = interacting || InkStats.drawing || playbackActive
        val pv = panel
        // The panel's level stays kept current by edits too (it shows another zoom).
        tiles.secondLevel = if (pv != null) TileCache.levelFor(pv.view.scale) else Int.MIN_VALUE
        if (pv != null) {
            canvas.save()
            canvas.clipOutRect(pv.left, pv.top, pv.left + pv.view.width, pv.top + pv.view.height)
        }
        drawView(canvas, view, lifted, landed, main = true, panelOpen = pv != null)
        if (pv != null) {
            // The part shown in the panel, outlined on the page.
            view.pageToScreen(doc, pv.markerPage, feedbackMatrix)
            val r = RectF(pv.marker.left, pv.marker.top, pv.marker.right, pv.marker.bottom)
            feedbackMatrix.mapRect(r)
            canvas.drawRect(r, markerFill)
            markerStroke.strokeWidth = 2f * markerDensity
            canvas.drawRect(r, markerStroke)
            canvas.restore()
            canvas.save()
            canvas.translate(pv.left, pv.top)
            canvas.clipRect(0f, 0f, pv.view.width.toFloat(), pv.view.height.toFloat())
            canvas.drawPaint(panelBg)
            drawView(canvas, pv.view, lifted, landed, main = false, panelOpen = true)
            if (pv.margin > 0f) {
                // Auto-advance: writing into this strip moves the window on.
                val x = pv.view.width * (1f - pv.margin)
                canvas.drawRect(x, 0f, pv.view.width.toFloat(), pv.view.height.toFloat(), marginPaint)
                canvas.drawLine(x, 0f, x, pv.view.height.toFloat(), marginEdge)
            }
            canvas.restore()
            canvas.drawLine(pv.left, pv.top, pv.left + pv.view.width, pv.top, panelEdge)
        }
        onTop?.invoke(canvas, view)
        quality.reportRenderFrame(SystemClock.elapsedRealtimeNanos() - start)
    }

    /** Screen density, for the marker outline. */
    @Volatile var markerDensity = 1f

    /** One view of the pages: the main one, or the Zoom Window's panel ([main] false). */
    private fun drawView(canvas: Canvas, view: ViewState, lifted: Landing?, landed: Landing?, main: Boolean, panelOpen: Boolean) {
        val q = quality.level
        val vis = view.visibleDoc()
        val locked = if (main) lockedLevel else null
        val idealLevel = TileCache.levelFor(view.scale)
        // During a pinch/zoom animation ("locked"), draw at the level that fits the current scale
        // using whatever is cached (other levels are scaled in), but request no new renders until
        // the gesture ends. Zooming out therefore uses a few big cached tiles instead of hundreds
        // of small ones from the starting level.
        val gesturing = locked != null
        val level = (idealLevel - (if (gesturing) q.gestureTileBias else 0)).coerceIn(TileCache.MIN_LEVEL, TileCache.MAX_LEVEL)
        // Mid-zoom the cache must keep other levels (they are scaled in); otherwise only this
        // level is maintained by edits.
        if (main) tiles.activeLevel = if (gesturing) Int.MIN_VALUE else level
        frameLevel = level
        feedbackMain = main
        feedbackPanelOpen = panelOpen
        val paint = if (q.filterBitmaps) tilePaint else tilePaintFast
        var firstShown = Int.MAX_VALUE
        var lastShown = -1

        for (page in doc.pages) {
            val left = doc.pageLeft(page)
            if (page.top > vis[3] || page.top + page.height < vis[1]) continue
            if (left > vis[2] || left + page.width < vis[0]) continue

            val sl = view.docToScreenX(left)
            val st = view.docToScreenY(page.top)
            val sr = view.docToScreenX(left + page.width)
            val sb = view.docToScreenY(page.top + page.height)
            if (q.shadows) {
                val k = view.scale
                canvas.drawRect(sl - k, st - k + 2f * k, sr + k, sb + k + 2f * k, shadowLow)
                canvas.drawRect(sl - k, st - k, sr + k, sb + k, shadow)
            }
            if (main) thumbs.want(page)
            firstShown = min(firstShown, page.index)
            lastShown = max(lastShown, page.index)

            canvas.save()
            canvas.clipRect(sl, st, sr, sb)
            view.pageToScreen(doc, page, pageMatrix)

            // Visible part of this page in page units.
            val area = Bounds(
                max(0f, vis[0] - left), max(0f, vis[1] - page.top),
                min(page.width, vis[2] - left), min(page.height, vis[3] - page.top),
            )
            drawTiles(canvas, page, area, level, view, paint, request = !gesturing)
            // Prefetch one ring around the viewport when idle.
            if (!gesturing && main) prefetch(page, area, level)
            canvas.restore()
        }
        // Neighbours too, so pages scrolled or zoomed into view already have a picture.
        if (main && lastShown >= 0) {
            for (i in intArrayOf(lastShown + 1, firstShown - 1, lastShown + 2, firstShown - 2)) {
                doc.pages.getOrNull(i)?.let { thumbs.want(it) }
            }
        }
        drawPlayback(canvas, view)
        drawFeedback(canvas, view)
        drawOverlay(canvas, view, lifted, landed)
    }

    /** Which view [drawFeedback] draws for (a just-written stroke stays until both views show it). */
    private var feedbackMain = true
    private var feedbackPanelOpen = false

    private fun drawTiles(canvas: Canvas, page: Page, area: Bounds, level: Int, view: ViewState, paint: Paint, request: Boolean) {
        val r = TileCache.tileRange(level, area)
        val units = TileCache.TILE_PX / TileCache.ppu(level)
        for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
            val key = TileKey(page.uid, level, tx, ty)
            val tile = tiles[key]
            drawnTiles[key] = tile
            val tileArea = Bounds(tx * units, ty * units, (tx + 1) * units, (ty + 1) * units)
            if (tile != null) {
                drawBitmapForArea(canvas, page, tile, tileArea, tileArea, view, paint)
                if (tile.stale && request) tiles.request(key)
            } else {
                if (!drawFromOtherLevels(canvas, page, level, tileArea, view, paint) &&
                    !drawThumb(canvas, page, tileArea, view)
                ) {
                    // Mid-gesture: never block the frame on vector drawing; show paper and let the
                    // workers fill the tile in. When idle, draw the vectors so nothing is missing.
                    if (lockedLevel != null) drawPaperOnly(canvas, page, tileArea) else drawVector(canvas, page, tileArea)
                }
                if (request) tiles.request(key)
            }
        }
    }

    private val thumbSrc = android.graphics.Rect()

    /**
     * Fills [area] from the page's small picture while its tile renders. An out-of-date picture
     * (page just edited) is never shown with its ink: PDF pages show the PDF-only copy (plus the
     * ink as vectors when the frame has budget for it); other pages fall back to paper/vectors.
     */
    private fun drawThumb(canvas: Canvas, page: Page, area: Bounds, view: ViewState): Boolean {
        val t = thumbs[page] ?: return false
        val fresh = t.version == page.version
        val bmp = if (fresh) t.full else (t.pdfOnly ?: return false)
        val l = max(0f, area.left); val tp = max(0f, area.top)
        val r = min(page.width, area.right); val b = min(page.height, area.bottom)
        if (r <= l || b <= tp) return true
        thumbSrc.set(
            (l * t.ppu).toInt(), (tp * t.ppu).toInt(),
            Math.ceil((r * t.ppu).toDouble()).toInt().coerceAtMost(bmp.width),
            Math.ceil((b * t.ppu).toDouble()).toInt().coerceAtMost(bmp.height),
        )
        val ox = doc.pageLeft(page)
        dst.set(
            Math.round(view.docToScreenX(ox + thumbSrc.left / t.ppu)).toFloat(),
            Math.round(view.docToScreenY(page.top + thumbSrc.top / t.ppu)).toFloat(),
            Math.round(view.docToScreenX(ox + thumbSrc.right / t.ppu)).toFloat(),
            Math.round(view.docToScreenY(page.top + thumbSrc.bottom / t.ppu)).toFloat(),
        )
        canvas.save()
        canvas.clipRect(
            view.docToScreenX(ox + l), view.docToScreenY(page.top + tp),
            view.docToScreenX(ox + r), view.docToScreenY(page.top + b),
        )
        canvas.drawBitmap(bmp, thumbSrc, dst, tilePaint)
        canvas.restore()
        if (!fresh) {
            val bounds = Bounds(l, tp, r, b)
            val n = page.query(bounds).size
            if (n <= vectorBudget) {
                vectorBudget -= n
                PageRenderer.draw(canvas, page, pageMatrix, bounds, paperDrawn = true, invert = PageRenderer.inverts(page))
            }
        }
        return true
    }

    /** Uses a coarser (or finer) cached level, scaled — what the user sees mid-zoom. */
    private fun drawFromOtherLevels(canvas: Canvas, page: Page, level: Int, area: Bounds, view: ViewState, paint: Paint): Boolean {
        for (d in intArrayOf(-1, -2, 1, -3, 2, 3)) {
            val l = level + d
            if (l < TileCache.MIN_LEVEL || l > TileCache.MAX_LEVEL) continue
            val r = TileCache.tileRange(l, area)
            val units = TileCache.TILE_PX / TileCache.ppu(l)
            val found = ArrayList<Tile>()
            var complete = true
            loop@ for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
                val t = tiles[TileKey(page.uid, l, tx, ty)]
                if (t == null) { complete = false; break@loop }
                found += t
            }
            if (!complete) continue
            for (t in found) {
                val ta = Bounds(t.key.tx * units, t.key.ty * units, (t.key.tx + 1) * units, (t.key.ty + 1) * units)
                drawBitmapForArea(canvas, page, t, ta, area, view, paint)
            }
            return true
        }
        return false
    }

    /** Draws the part of [tile] (covering [tileArea]) that falls inside [target] (page units). */
    private fun drawBitmapForArea(canvas: Canvas, page: Page, tile: Tile, tileArea: Bounds, target: Bounds, view: ViewState, paint: Paint) =
        drawBitmapForArea(canvas, page, tile.bitmap, tileArea, target, view, paint)

    private fun drawBitmapForArea(canvas: Canvas, page: Page, bitmap: android.graphics.Bitmap, tileArea: Bounds, target: Bounds, view: ViewState, paint: Paint) {
        val l = max(tileArea.left, target.left)
        val t = max(tileArea.top, target.top)
        val r = min(tileArea.right, target.right)
        val b = min(tileArea.bottom, target.bottom)
        if (r <= l || b <= t) return
        val px = TileCache.TILE_PX / tileArea.width
        val pad = TileCache.PAD
        srcF.set(
            pad + (l - tileArea.left) * px, pad + (t - tileArea.top) * px,
            pad + (r - tileArea.left) * px, pad + (b - tileArea.top) * px,
        )
        srcF.round(src)
        val ox = doc.pageLeft(page)
        // Snap to whole pixels so neighbouring tiles share exact edges (no hairline seams).
        dst.set(
            Math.round(view.docToScreenX(ox + l)).toFloat(), Math.round(view.docToScreenY(page.top + t)).toFloat(),
            Math.round(view.docToScreenX(ox + r)).toFloat(), Math.round(view.docToScreenY(page.top + b)).toFloat(),
        )
        canvas.drawBitmap(bitmap, src, dst, paint)
    }

    /** Level the tiles of the current frame are drawn at (for the PDF erase feedback). */
    private var frameLevel = 0

    private val trailMatrix = Matrix()
    private val trailInverse = Matrix()
    private val trailPath = android.graphics.Path()
    private val trailPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /**
     * PDF erase feedback for one trail piece: the eraser's sweep drawn as a thick round line
     * filled with the tiles' PDF-only pixels. Same shape as the swept-circle mask, but a plain
     * stroked path is cheap for the GPU (a merged complex clip path cost 10-20 ms a frame once
     * many pieces were alive).
     */
    private fun drawPdfTrail(canvas: Canvas, c: Chunk, view: ViewState) {
        val page = c.page
        val masks = c.masks
        if (masks.isEmpty()) return
        val level = frameLevel
        val area = Bounds(max(0f, c.bounds.left), max(0f, c.bounds.top), min(page.width, c.bounds.right), min(page.height, c.bounds.bottom))
        if (area.isEmpty) return
        val r = TileCache.tileRange(level, area)
        val units = TileCache.TILE_PX / TileCache.ppu(level)
        view.pageToScreen(doc, page, feedbackMatrix)
        canvas.save()
        canvas.concat(feedbackMatrix)
        canvas.clipRect(0f, 0f, page.width, page.height) // never onto the desk
        for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
            val key = TileKey(page.uid, level, tx, ty)
            val bg = tiles[key]?.bg ?: continue
            if (bg.isRecycled) continue
            TileCache.matrixFor(key, trailMatrix)
            trailMatrix.invert(trailInverse)
            val shader = android.graphics.BitmapShader(bg, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP)
            shader.setLocalMatrix(trailInverse)
            trailPaint.shader = shader
            canvas.save()
            canvas.clipRect(tx * units, ty * units, (tx + 1) * units, (ty + 1) * units)
            for (m in masks) {
                val p = m.points
                if (m.pointCount == 1) {
                    trailPaint.style = Paint.Style.FILL
                    canvas.drawCircle(p[0], p[1], m.radius, trailPaint)
                    continue
                }
                trailPaint.style = Paint.Style.STROKE
                trailPaint.strokeWidth = m.radius * 2f
                trailPath.rewind()
                trailPath.moveTo(p[0], p[1])
                for (i in 1 until m.pointCount) trailPath.lineTo(p[2 * i], p[2 * i + 1])
                canvas.drawPath(trailPath, trailPaint)
            }
            canvas.restore()
        }
        trailPaint.shader = null
        // Objects under/over the erased ink stay (the trail above only put the PDF back).
        if (page.objects.any { it.bounds.intersects(area) }) {
            val p = synchronized(trails) {
                c.path ?: com.badnotes.ink.model.EraseMask.toPath(c.masks).also { c.path = it }
            }
            drawMasked(canvas, p, area) { drawLeft(canvas, page, area, c.allowed) }
        } else if (c.allowed != null) {
            val p = synchronized(trails) {
                c.path ?: com.badnotes.ink.model.EraseMask.toPath(c.masks).also { c.path = it }
            }
            drawMasked(canvas, p, area) { drawLeft(canvas, page, area, c.allowed) }
        }
        canvas.restore()
    }

    /** What an erase leaves in [area]: objects, plus the ink it doesn't erase ("Erase only"). */
    private fun drawLeft(canvas: Canvas, page: Page, area: Bounds, allowed: Set<com.badnotes.ink.model.Tool>?) {
        if (allowed == null) PageRenderer.drawObjects(canvas, page, area)
        else PageRenderer.drawKept(canvas, page, area, feedbackMatrix, allowed)
    }

    /** Strokes the current frame may still draw as vectors (keeps every frame well under budget). */
    private var vectorBudget = 0

    /**
     * Last resort while a tile renders: paper + strokes as vectors (PDF pages show white).
     * Heavy areas (more strokes than the frame budget allows) show paper until the tile lands,
     * instead of stalling the frame for hundreds of milliseconds.
     */
    private fun drawVector(canvas: Canvas, page: Page, area: Bounds) {
        val n = page.query(area).size
        if (n > vectorBudget) {
            drawPaperOnly(canvas, page, area)
            return
        }
        vectorBudget -= n
        PageRenderer.draw(canvas, page, pageMatrix, area, paperDrawn = false, invert = PageRenderer.inverts(page))
    }

    private fun drawPaperOnly(canvas: Canvas, page: Page, area: Bounds) {
        canvas.save()
        canvas.concat(pageMatrix)
        PageRenderer.drawPaper(canvas, page, area, PageRenderer.inverts(page))
        canvas.restore()
    }

    private fun prefetch(page: Page, area: Bounds, level: Int) {
        val units = TileCache.TILE_PX / TileCache.ppu(level)
        val ring = area.inset(units).let {
            Bounds(max(0f, it.left), max(0f, it.top), min(page.width, it.right), min(page.height, it.bottom))
        }
        val r = TileCache.tileRange(level, ring)
        for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
            val key = TileKey(page.uid, level, tx, ty)
            if (tiles[key] == null) tiles.request(key)
        }
    }

    private val feedbackMatrix = Matrix()
    private val playbackMatrix = Matrix()

    /** The recording's strokes the tiles don't show yet, page by page, in paint order. */
    private fun drawPlayback(canvas: Canvas, view: ViewState) {
        val live = playbackLive
        val over = playbackOver
        if (live.isEmpty() && over.isEmpty()) return
        val vis = view.visibleDoc()
        for ((page, items) in live.groupBy({ it.first }, { it.second })) {
            if (page.top > vis[3] || page.top + page.height < vis[1]) continue
            view.pageToScreen(doc, page, playbackMatrix)
            canvas.save()
            canvas.concat(playbackMatrix)
            canvas.clipRect(0f, 0f, page.width, page.height) // never onto the desk
            PageRenderer.drawItems(canvas, items.sortedWith(Page.ORDER), playbackMatrix, null, null, PageRenderer.inverts(page))
            canvas.restore()
        }
        for (o in over) {
            val page = o.page
            if (page.top > vis[3] || page.top + page.height < vis[1]) continue
            view.pageToScreen(doc, page, playbackMatrix)
            canvas.save()
            canvas.concat(playbackMatrix)
            canvas.clipRect(0f, 0f, page.width, page.height)
            o.matrix?.let { m ->
                overMatrix.setValues(floatArrayOf(m[0], m[2], m[4], m[1], m[3], m[5], 0f, 0f, 1f))
                canvas.concat(overMatrix)
                playbackMatrix.preConcat(overMatrix)
            }
            PageRenderer.drawLayered(canvas, o.inks.sortedWith(Page.ORDER), o.objects, playbackMatrix, null, null, inv = PageRenderer.inverts(page))
            canvas.restore()
        }
    }

    private val overMatrix = Matrix()

    private fun drawFeedback(canvas: Canvas, view: ViewState) {
        if (pendingObjects.isNotEmpty()) drawPendingObjects(canvas, view)
        if (trails.isEmpty() && pending.isEmpty()) return
        if (trails.isNotEmpty()) {
            val cached = tiles.frameTiles()
            val now = SystemClock.uptimeMillis()
            // Drop chunks whose erase is in the tiles; merge the rest into one clip per page.
            val byPage = HashMap<Pair<Page, Set<com.badnotes.ink.model.Tool>?>, Pair<android.graphics.Path, Bounds>>()
            for (c in trails) {
                val applied = c.appliedVersion
                val done = if (applied >= 0) tiles.isUpToDate(cached, c.page, c.bounds, applied) else now - c.created > UNAPPLIED_TRAIL_MS
                if (done) {
                    // Under the same lock as addEraseTrail: it reads size then the last element,
                    // and an unlocked removal in between crashed it (index == length).
                    synchronized(trails) { trails.remove(c) }
                    continue
                }
                if (c.page.pdfPageIndex >= 0) {
                    drawPdfTrail(canvas, c, view)
                    continue
                }
                synchronized(trails) {
                    val p = c.path ?: com.badnotes.ink.model.EraseMask.toPath(c.masks).also { c.path = it }
                    val key = c.page to c.allowed
                    val acc = byPage[key]
                    if (acc == null) byPage[key] = android.graphics.Path(p) to c.bounds
                    else {
                        acc.first.addPath(p)
                        byPage[key] = acc.first to acc.second.union(c.bounds)
                    }
                }
            }
            for ((key, pb) in byPage) {
                val (page, allowed) = key
                val (path, bounds) = pb
                view.pageToScreen(doc, page, feedbackMatrix)
                val area = Bounds(
                    max(0f, bounds.left), max(0f, bounds.top),
                    min(page.width, bounds.right), min(page.height, bounds.bottom),
                )
                if (area.isEmpty) continue
                canvas.save()
                canvas.concat(feedbackMatrix)
                // Only on the page itself: never paint paper onto the desk around it.
                canvas.clipRect(0f, 0f, page.width, page.height)
                if (allowed == null && page.objects.none { it.bounds.intersects(area) }) {
                    canvas.clipPath(path)
                    PageRenderer.drawPaper(canvas, page, area, PageRenderer.inverts(page))
                } else {
                    // An erase leaves no ink in its path, but objects (images, ...) stay. Paper +
                    // objects go into a layer cut to the path once: clipping both draws let the
                    // paper show at the anti-aliased edge (light outline over an image).
                    drawMasked(canvas, path, area) {
                        PageRenderer.drawPaper(canvas, page, area, PageRenderer.inverts(page))
                        drawLeft(canvas, page, area, allowed)
                    }
                }
                canvas.restore()
            }
        }
        if (pending.isNotEmpty()) {
            val level = frameLevel
            val units = TileCache.TILE_PX / TileCache.ppu(level)
            for (p in pending) {
                val page = p.page
                if (page.inks.none { it.id == p.item.id }) {
                    pending.remove(p)
                    continue
                }
                // Drawn only over the tiles that don't show it yet (as drawn this frame): a tile
                // already redrawn with a highlighter must not get it a second time, it looked
                // darker there until the last of its tiles landed.
                val b = p.item.bounds
                val area = Bounds(max(0f, b.left - 2f), max(0f, b.top - 2f), min(page.width, b.right + 2f), min(page.height, b.bottom + 2f))
                pendingClip.rewind()
                var outdated = false
                if (!area.isEmpty) {
                    val r = TileCache.tileRange(level, area)
                    for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
                        val key = TileKey(page.uid, level, tx, ty)
                        // No tile (filled from elsewhere, or off screen and not cached): skipped,
                        // as before.
                        val t = (if (drawnTiles.containsKey(key)) drawnTiles[key] else tiles[key]) ?: continue
                        if (t.stale || t.version < p.version) {
                            pendingClip.addRect(tx * units, ty * units, (tx + 1) * units, (ty + 1) * units, android.graphics.Path.Direction.CW)
                            outdated = true
                        }
                    }
                }
                if (!outdated) {
                    // With the Zoom Window open the stroke goes once both views show it.
                    if (!feedbackPanelOpen || !feedbackMain && p.mainOk) pending.remove(p)
                    else if (feedbackMain) p.mainOk = true
                    continue
                }
                if (feedbackMain) p.mainOk = false
                view.pageToScreen(doc, page, feedbackMatrix)
                canvas.save()
                canvas.concat(feedbackMatrix)
                canvas.clipRect(0f, 0f, page.width, page.height) // never onto the desk
                canvas.clipPath(pendingClip)
                if (p.item.layer == com.badnotes.ink.model.Layer.HIGHLIGHT) {
                    // Under the ink from the first frame: no jump when its tile lands.
                    PageRenderer.drawHighlightUnderInk(canvas, p.page, p.item, feedbackMatrix)
                } else {
                    PageRenderer.drawItems(canvas, listOf(p.item), feedbackMatrix, null, null, PageRenderer.inverts(p.page))
                }
                canvas.restore()
            }
        }
    }

    private val pendingClip = android.graphics.Path()

    /**
     * Placed objects not in their tiles yet, drawn only over the tiles that don't show them: a
     * tile already redrawn with the object must not get it a second time (a see-through fill
     * would look darker on that tile for a frame).
     */
    private fun drawPendingObjects(canvas: Canvas, view: ViewState) {
        val now = SystemClock.uptimeMillis()
        val level = frameLevel
        val units = TileCache.TILE_PX / TileCache.ppu(level)
        for (p in pendingObjects) {
            val page = p.page
            val onPage = page.objects.any { it === p.obj }
            if (onPage && p.version < 0) p.version = page.version
            if ((p.version >= 0 && !onPage) || now - p.since > PENDING_OBJECT_MS) {
                // Undone at once, or a safety net if it never landed.
                pendingObjects.remove(p)
                continue
            }
            val b = p.obj.bounds
            val area = Bounds(max(0f, b.left - 2f), max(0f, b.top - 2f), min(page.width, b.right + 2f), min(page.height, b.bottom + 2f))
            if (area.isEmpty) {
                pendingObjects.remove(p)
                continue
            }
            pendingClip.rewind()
            var outdated = false
            if (p.version < 0) {
                // Not on the page yet: no tile can show it.
                pendingClip.addRect(area.left, area.top, area.right, area.bottom, android.graphics.Path.Direction.CW)
                outdated = true
            } else {
                val r = TileCache.tileRange(level, area)
                for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
                    val t = tiles[TileKey(page.uid, level, tx, ty)]
                    if (t == null || t.stale || t.version < p.version) {
                        pendingClip.addRect(tx * units, ty * units, (tx + 1) * units, (ty + 1) * units, android.graphics.Path.Direction.CW)
                        outdated = true
                    }
                }
            }
            if (!outdated) {
                pendingObjects.remove(p)
                continue
            }
            view.pageToScreen(doc, page, feedbackMatrix)
            canvas.save()
            canvas.concat(feedbackMatrix)
            canvas.clipRect(0f, 0f, page.width, page.height) // never onto the desk
            canvas.clipPath(pendingClip)
            PageRenderer.drawObject(canvas, p.obj, PageRenderer.inverts(page))
            canvas.restore()
        }
    }

    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
    }
    private val maskPath = android.graphics.Path()

    /** Draws [block] in a layer over [area] (page units), then cuts the layer to [path] once. */
    private inline fun drawMasked(canvas: Canvas, path: android.graphics.Path, area: Bounds, block: () -> Unit) {
        canvas.saveLayer(area.left, area.top, area.right, area.bottom, null)
        block()
        maskPath.set(path)
        maskPath.fillType = android.graphics.Path.FillType.INVERSE_WINDING
        canvas.drawPath(maskPath, clearPaint)
        canvas.restore()
    }

    private val aboveMatrix = Matrix()

    /**
     * While an object is dragged, what lies above it on the page (ink written on it, objects
     * with a higher z) is drawn again over the dragged copy, clipped to it: ink on an image
     * stays on top of it during the move instead of disappearing behind it.
     */
    /**
     * The dragged content, in its place in the paint order: what lies above it on the page (by z)
     * is drawn again over it where it now is, so a word under a picture stays under it while
     * dragged, the same as once dropped. Highlighters above aren't redrawn (they would darken).
     */
    private val floatPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val floatMultiplyPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = android.graphics.BlendMode.MULTIPLY }
    private val floatDst = RectF()
    private var floatBitmap: android.graphics.Bitmap? = null
    private var floatKeyInk: Any? = null
    private var floatKeyObj: Any? = null
    private var floatScale = 0f
    private var floatMultiply = false
    private var floatInv = false
    private val floatScreenPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = android.graphics.BlendMode.SCREEN }

    /**
     * The dragged selection drawn once into a bitmap at the current zoom (render thread), reused
     * while the same selection is dragged; null if it would be too big (then it's drawn as
     * vectors). Highlighters keep blending with the page (MULTIPLY) when there's nothing else.
     */
    private fun floatingPicture(o: Overlay, scale: Float, area: Bounds, inv: Boolean): android.graphics.Bitmap? {
        // Turning, stretching or reshaping (changes every move): the vector path draws it exactly.
        if (o.floatMatrix != null || o.vertices != null || o.preview) return null
        if (o.floating === floatKeyInk && o.floatingObjects === floatKeyObj && scale == floatScale && inv == floatInv) return floatBitmap
        floatBitmap?.recycle()
        floatBitmap = null
        floatKeyInk = o.floating
        floatKeyObj = o.floatingObjects
        floatScale = scale
        floatInv = inv
        val w = kotlin.math.ceil(area.width * scale + 2 * FLOAT_PAD).toInt()
        val h = kotlin.math.ceil(area.height * scale + 2 * FLOAT_PAD).toInt()
        if (w <= 0 || h <= 0 || w.toLong() * h > FLOAT_MAX_PIXELS) return null
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val m = Matrix()
        m.setScale(scale, scale)
        m.postTranslate(-area.left * scale + FLOAT_PAD, -area.top * scale + FLOAT_PAD)
        val c = Canvas(bmp)
        c.concat(m)
        PageRenderer.drawLayered(c, o.floating, o.floatingObjects, m, null, null, inv = inv)
        floatMultiply = o.floatingObjects.isEmpty() && o.floating.any { it.layer == com.badnotes.ink.model.Layer.HIGHLIGHT }
        floatBitmap = bmp
        return bmp
    }

    private fun releaseFloatingPicture() {
        val b = floatBitmap ?: return
        floatBitmap = null
        floatKeyInk = null
        floatKeyObj = null
        b.recycle()
    }

    private val pagesClip = android.graphics.Path()

    /** Clips to the pages on screen (not the desk between and around them). */
    private fun clipToPages(canvas: Canvas, view: ViewState) {
        val vis = view.visibleDoc()
        pagesClip.rewind()
        for (p in doc.pages) {
            if (p.top > vis[3] || p.top + p.height < vis[1]) continue
            val l = doc.pageLeft(p)
            pagesClip.addRect(
                view.docToScreenX(l), view.docToScreenY(p.top), view.docToScreenX(l + p.width), view.docToScreenY(p.top + p.height),
                android.graphics.Path.Direction.CW,
            )
        }
        canvas.clipPath(pagesClip)
    }

    private val fixedMatrix = Matrix()

    /**
     * [drawFloating] while shapes are resized: everything by z, in runs of the same source
     * (dragged with the matrix, dragged shapes already reshaped, page content above them).
     */
    private fun drawFloatingRuns(
        canvas: Canvas, view: ViewState, page: Page, o: Overlay,
        objects: List<com.badnotes.ink.model.PageObject>, fixed: List<com.badnotes.ink.model.PageObject>,
        pageItems: List<InkItem>, pageObjs: List<com.badnotes.ink.model.PageObject>, region: Bounds,
    ) {
        view.pageToScreen(doc, page, aboveMatrix)
        // 0 dragged, 1 reshaped shape, 2 page
        class E(val z: Long, val src: Int, val item: InkItem?, val obj: com.badnotes.ink.model.PageObject?)
        val all = ArrayList<E>(o.floating.size + objects.size + fixed.size + pageItems.size + pageObjs.size)
        o.floating.forEach { all += E(it.z, 0, it, null) }
        objects.forEach { all += E(it.z, 0, null, it) }
        fixed.forEach { all += E(it.z, 1, null, it) }
        pageItems.forEach { all += E(it.z, 2, it, null) }
        pageObjs.forEach { all += E(it.z, 2, null, it) }
        all.sortBy { it.z }
        val inv = PageRenderer.inverts(page)
        canvas.save()
        clipToPages(canvas, view)
        var i = 0
        while (i < all.size) {
            val src = all[i].src
            val items = ArrayList<InkItem>()
            val objs = ArrayList<com.badnotes.ink.model.PageObject>()
            while (i < all.size && all[i].src == src) {
                all[i].item?.let { items += it }
                all[i].obj?.let { objs += it }
                i++
            }
            val m = when (src) { 0 -> tmpMatrix; 1 -> fixedMatrix; else -> aboveMatrix }
            canvas.save()
            canvas.concat(m)
            if (src == 2) {
                canvas.clipRect(region.left, region.top, region.right, region.bottom)
                PageRenderer.drawLayered(canvas, items, objs, m, null, region, inv = inv)
            } else {
                PageRenderer.drawLayered(canvas, items, objs, m, null, null, inv = inv)
            }
            canvas.restore()
        }
        canvas.restore()
    }

    private fun drawFloating(canvas: Canvas, view: ViewState, page: Page, o: Overlay) {
        view.pageToScreen(doc, page, tmpMatrix)
        tmpMatrix.preTranslate(o.floatDx, o.floatDy)
        o.floatMatrix?.let { floatM.setValues(it.values()); tmpMatrix.preConcat(floatM) }
        // Shapes being resized are drawn as they will land (outline stretched, line width kept),
        // not stretched like a picture by the matrix.
        val xf = o.floatXform
        val fixed = if (xf == null) emptyList()
        else o.floatingObjects.filterIsInstance<com.badnotes.ink.model.ShapeItem>().map { com.badnotes.ink.engine.StrokeOps.transformed(it, xf) }
        if (fixed.isNotEmpty()) {
            view.pageToScreen(doc, page, fixedMatrix)
            fixedMatrix.preTranslate(o.floatDx, o.floatDy)
        }
        val floatingObjects = if (fixed.isEmpty()) o.floatingObjects else o.floatingObjects.filter { it !is com.badnotes.ink.model.ShapeItem }
        var area = Bounds.EMPTY
        var minZ = Long.MAX_VALUE
        for (it in o.floating) { area = area.union(it.bounds); minZ = min(minZ, it.z) }
        for (it in o.floatingObjects) { area = area.union(it.bounds); minZ = min(minZ, it.z) }
        val region = mapBounds(o.floatMatrix, area).offset(o.floatDx, o.floatDy).inset(2f)
        val pageItems = page.query(region).filter { it.z > minZ && it.tool != com.badnotes.ink.model.Tool.HIGHLIGHTER && it.mayShowIn(region) }
        val pageObjs = page.objects.filter { it.z > minZ && it.bounds.intersects(region) }
        if (fixed.isNotEmpty()) {
            drawFloatingRuns(canvas, view, page, o, floatingObjects, fixed, pageItems, pageObjs, region)
            return
        }
        // Dragged content shows on pages only, never on the desk around them (it can't be
        // dropped there either).
        canvas.save()
        clipToPages(canvas, view)
        if (pageItems.isEmpty() && pageObjs.isEmpty()) {
            val inv = PageRenderer.inverts(page)
            val bmp = floatingPicture(o, view.scale, area, inv)
            canvas.concat(tmpMatrix)
            if (bmp != null) {
                // One picture of the selection, made when the drag began, moved each frame: many
                // highlighter layers cost one bitmap draw instead of one blended layer each.
                val pad = FLOAT_PAD / floatScale
                floatDst.set(area.left - pad, area.top - pad, area.left - pad + bmp.width / floatScale, area.top - pad + bmp.height / floatScale)
                canvas.drawBitmap(bmp, null, floatDst, if (!floatMultiply) floatPaint else if (inv) floatScreenPaint else floatMultiplyPaint)
            } else {
                PageRenderer.drawLayered(canvas, o.floating, o.floatingObjects, tmpMatrix, null, null, inv = inv)
            }
            canvas.restore()
            return
        }
        view.pageToScreen(doc, page, aboveMatrix)
        // Everything by z, in runs of the same source (dragged or page): each run is drawn with
        // its own transform; page runs only inside the dragged content's area.
        class E(val z: Long, val dragged: Boolean, val item: InkItem?, val obj: com.badnotes.ink.model.PageObject?)
        val all = ArrayList<E>(o.floating.size + o.floatingObjects.size + pageItems.size + pageObjs.size)
        o.floating.forEach { all += E(it.z, true, it, null) }
        o.floatingObjects.forEach { all += E(it.z, true, null, it) }
        pageItems.forEach { all += E(it.z, false, it, null) }
        pageObjs.forEach { all += E(it.z, false, null, it) }
        all.sortBy { it.z }
        var i = 0
        while (i < all.size) {
            val dragged = all[i].dragged
            val items = ArrayList<InkItem>()
            val objs = ArrayList<com.badnotes.ink.model.PageObject>()
            while (i < all.size && all[i].dragged == dragged) {
                all[i].item?.let { items += it }
                all[i].obj?.let { objs += it }
                i++
            }
            canvas.save()
            if (dragged) {
                canvas.concat(tmpMatrix)
                PageRenderer.drawLayered(canvas, items, objs, tmpMatrix, null, null, inv = PageRenderer.inverts(page))
            } else {
                canvas.concat(aboveMatrix)
                canvas.clipRect(region.left, region.top, region.right, region.bottom)
                PageRenderer.drawLayered(canvas, items, objs, aboveMatrix, null, region, inv = PageRenderer.inverts(page))
            }
            canvas.restore()
        }
        canvas.restore() // clipToPages
    }

    /**
     * Screen-space path of the tiles drawn this frame under [l] that don't show it yet, into
     * [out]; false when there are none. [missing]: tiles not drawn from a tile count as behind.
     */
    private fun tilesBehind(l: Landing, view: ViewState, out: android.graphics.Path, missing: Boolean): Boolean {
        val page = doc.page(l.page) ?: return true
        val level = frameLevel
        val units = TileCache.TILE_PX / TileCache.ppu(level)
        val a = l.area
        val area = Bounds(max(0f, a.left - 2f), max(0f, a.top - 2f), min(page.width, a.right + 2f), min(page.height, a.bottom + 2f))
        out.rewind()
        if (area.isEmpty) return false
        var waiting = false
        val r = TileCache.tileRange(level, area)
        for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
            val t = drawnTiles[TileKey(page.uid, level, tx, ty)]
            if (if (t == null) missing else t.stale || t.version < l.version) {
                out.addRect(tx * units, ty * units, (tx + 1) * units, (ty + 1) * units, android.graphics.Path.Direction.CW)
                waiting = true
            }
        }
        if (!waiting) return false
        view.pageToScreen(doc, page, landingMatrix)
        out.transform(landingMatrix)
        return true
    }

    private fun drawOverlay(canvas: Canvas, view: ViewState, lifted: Landing?, landed: Landing?) {
        val o = overlay
        val page = doc.page(o.selectionPage)
        if (page != null) {
            if (o.floating.isNotEmpty() || o.floatingObjects.isNotEmpty()) {
                // Before the lift the page still shows it. Then: not over tiles still showing it in
                // place, and after a drop only over tiles that don't show it landed yet (one
                // tile-accurate picture each frame, never twice, never a hole).
                if (o.preview) {
                    // Not on the page yet: nothing to hide in the tiles, nothing to wait for.
                    drawFloating(canvas, view, page, o)
                } else if (lifted != null) {
                    canvas.save()
                    if (tilesBehind(lifted, view, liftClip, missing = false)) canvas.clipOutPath(liftClip)
                    val landing = landed == null || tilesBehind(landed, view, landingClip, missing = true)
                    if (landing) {
                        if (landed != null) canvas.clipPath(landingClip)
                        drawFloating(canvas, view, page, o)
                    }
                    canvas.restore()
                }
            } else releaseFloatingPicture()
            // dashes 6 / gap 5 dp, one period every 700 ms (BadNotes)
            val period = (ANTS_DASH_DP + ANTS_GAP_DP) * dpx
            antsPaint.pathEffect = android.graphics.DashPathEffect(
                floatArrayOf(ANTS_DASH_DP * dpx, ANTS_GAP_DP * dpx), -((SystemClock.uptimeMillis() % 700L) / 700f * period),
            )
            val loop = o.outline
            o.guides?.let { g ->
                val ox = doc.pageLeft(page)
                for (i in 0 until g.size / 4) {
                    canvas.drawLine(
                        view.docToScreenX(ox + g[4 * i]), view.docToScreenY(page.top + g[4 * i + 1]),
                        view.docToScreenX(ox + g[4 * i + 2]), view.docToScreenY(page.top + g[4 * i + 3]), guidePaint,
                    )
                }
            }
            if (loop != null && loop.size >= 6) {
                // The lasso loop itself, its dashes running.
                val ox = doc.pageLeft(page) + o.floatDx
                val oy = page.top + o.floatDy
                framePath.reset()
                framePath.moveTo(view.docToScreenX(ox + loop[0]), view.docToScreenY(oy + loop[1]))
                for (i in 1 until loop.size / 2) framePath.lineTo(view.docToScreenX(ox + loop[2 * i]), view.docToScreenY(oy + loop[2 * i + 1]))
                framePath.close()
                canvas.drawPath(framePath, selectionFill)
                canvas.drawPath(framePath, antsUnder)
                canvas.drawPath(framePath, antsPaint)
            }
            // A shape edited by its points shows just them (GoodNotes): no box around it.
            val frame = if (loop != null || o.vertices != null) null else o.frame ?: o.selectionBounds?.let { com.badnotes.ink.model.Frame.of(it) }
            if (frame != null) {
                val p = handlePoints(frame, view, doc.pageLeft(page) + o.floatDx, page.top + o.floatDy)
                framePath.reset()
                framePath.moveTo(p[0], p[1])
                for (i in 1..3) framePath.lineTo(p[2 * i], p[2 * i + 1])
                framePath.close()
                canvas.drawPath(framePath, selectionFill)
                canvas.drawPath(framePath, boxPaint)
                if (o.handles) {
                    // Rotate handle (BadNotes): a line down from the bottom side to an accent knob.
                    if (o.rotate) {
                        canvas.drawLine(p[12], p[13], p[16], p[17], stalkPaint)
                        canvas.drawCircle(p[16], p[17], 8f * dpx, handleDot)
                        canvas.drawCircle(p[16], p[17], 8f * dpx, knobRing)
                        canvas.drawCircle(p[16], p[17], 3.5f * dpx, knobInner)
                    }
                    for (i in 0..3) {
                        canvas.drawCircle(p[2 * i], p[2 * i + 1], 5f * dpx, handleFill)
                        canvas.drawCircle(p[2 * i], p[2 * i + 1], 5f * dpx, handleStroke)
                    }
                    // Side handles: small pills along their side.
                    if (o.sides) for (i in 4..7) {
                        val a = (i - 4)
                        val x0 = p[2 * a]; val y0 = p[2 * a + 1]
                        val x1 = p[2 * ((a + 1) % 4)]; val y1 = p[2 * ((a + 1) % 4) + 1]
                        val deg = Math.toDegrees(kotlin.math.atan2((y1 - y0).toDouble(), (x1 - x0).toDouble())).toFloat()
                        canvas.save()
                        canvas.rotate(deg, p[2 * i], p[2 * i + 1])
                        pillRect.set(p[2 * i] - 7f * dpx, p[2 * i + 1] - 2.5f * dpx, p[2 * i] + 7f * dpx, p[2 * i + 1] + 2.5f * dpx)
                        canvas.drawRoundRect(pillRect, 2.5f * dpx, 2.5f * dpx, handleFill)
                        canvas.drawRoundRect(pillRect, 2.5f * dpx, 2.5f * dpx, handleStroke)
                        canvas.restore()
                    }
                }
            }
        }
        if (page != null) o.vertices?.let { v ->
            val ox = doc.pageLeft(page)
            for (i in 0 until v.size / 2) {
                val x = view.docToScreenX(ox + v[2 * i]); val y = view.docToScreenY(page.top + v[2 * i + 1])
                // BadNotes: white r7 with a 2.5 accent ring
                canvas.drawCircle(x, y, 7f * dpx, handleFill)
                canvas.drawCircle(x, y, 7f * dpx, vertexRing)
            }
        }
        if (o.eraserRadiusPx > 0f) canvas.drawCircle(o.eraserX, o.eraserY, o.eraserRadiusPx, eraserPaint)
    }

    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xFFE53935.toInt()
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }
    private val floatM = Matrix()
    /** The lasso loop: accent dashes over a white line that run along it (marching ants). */
    private val antsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * dpx
        strokeJoin = Paint.Join.ROUND
        color = SEL_ACCENT
    }
    private val framePath = android.graphics.Path()
    private val stalkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SEL_ACCENT; strokeWidth = 1.4f * dpx }
    private val handleDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SEL_ACCENT }

    /** Upright box around [b] after [m] (or [b] itself). */
    private fun mapBounds(m: com.badnotes.ink.model.Affine?, b: Bounds): Bounds {
        if (m == null) return b
        val xs = floatArrayOf(b.left, b.right, b.right, b.left)
        val ys = floatArrayOf(b.top, b.top, b.bottom, b.bottom)
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var bt = -Float.MAX_VALUE
        for (i in 0..3) {
            val x = m.x(xs[i], ys[i]); val y = m.y(xs[i], ys[i])
            l = min(l, x); r = max(r, x); t = min(t, y); bt = max(bt, y)
        }
        return Bounds(l, t, r, bt)
    }

    companion object {
        /**
         * Screen points (x, y interleaved) of a selection frame's handles: corners TL TR BR BL
         * (0-3), side middles top, right, bottom, left (4-7), rotate knob (8). The frame is drawn
         * 8 px outside the content; [ox]/[oy] place the page in the document.
         */
        fun handlePoints(f: com.badnotes.ink.model.Frame, view: ViewState, ox: Float, oy: Float): FloatArray {
            val pad = 8f / view.scale
            val c = f.corners(pad)
            val out = FloatArray(18)
            for (i in 0..3) {
                out[2 * i] = view.docToScreenX(ox + c[2 * i])
                out[2 * i + 1] = view.docToScreenY(oy + c[2 * i + 1])
            }
            for (i in 0..3) {
                val j = (i + 1) % 4
                out[8 + 2 * i] = (out[2 * i] + out[2 * j]) / 2f
                out[9 + 2 * i] = (out[2 * i + 1] + out[2 * j + 1]) / 2f
            }
            // Down from the bottom side (BadNotes): from the top middle through the bottom middle.
            val ux = out[12] - out[8]; val uy = out[13] - out[9]
            val len = kotlin.math.hypot(ux, uy).coerceAtLeast(1e-3f)
            val stalk = ROTATE_STALK_DP * android.content.res.Resources.getSystem().displayMetrics.density
            out[16] = out[12] + ux / len * stalk
            out[17] = out[13] + uy / len * stalk
            return out
        }

        const val ROTATE_PX = 13f
        private const val ANTS_DASH_DP = 6f
        private const val ANTS_GAP_DP = 5f
        private const val SEL_ACCENT = 0xFF2D3260.toInt()
        const val SIDE_PX = 7f
        /** From the bottom side to the rotate knob (BadNotes: 32 × 1.4). */
        private const val ROTATE_STALK_DP = 44.8f
        private const val VECTOR_STROKES_PER_FRAME = 40
        /** Room around the dragged selection's picture (px), for anti-aliased edges. */
        private const val FLOAT_PAD = 3f
        /** Largest dragged-selection picture (pixels, ~32 MB); bigger ones are drawn as vectors. */
        private const val FLOAT_MAX_PIXELS = 8_000_000L
        /** A placed object that never shows up in the page is drawn on top at most this long. */
        private const val PENDING_OBJECT_MS = 3_000L
        /** Radius of a resize handle on screen (px); the view uses the same for hit testing. */
        const val HANDLE_PX = 9f
        private const val CHUNK_POINTS = 24
        /**
         * Safety net only: a trail whose erase never reached the edit thread is dropped after
         * this. Heavy pages (many highlighter layers) can take seconds, and dropping the trail
         * earlier made erased ink flash back until the tiles caught up.
         */
        private const val UNAPPLIED_TRAIL_MS = 20_000L
    }
}

/** BadNotes' desk behind the pages: #F6F6F4, or #111113 in dark mode (follows the system, as the theme does). */
fun deskColor(): Int = if (com.badnotes.ink.data.AppPrefs.isDark(
        (android.content.res.Resources.getSystem().configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES,
    )
) 0xFF111113.toInt() else 0xFFF6F6F4.toInt()
