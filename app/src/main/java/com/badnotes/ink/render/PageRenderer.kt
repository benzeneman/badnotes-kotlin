package com.badnotes.ink.render

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.ImageItem
import com.badnotes.ink.model.PageObject
import com.badnotes.ink.model.TextItem
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.Layer
import com.badnotes.ink.model.Page

/**
 * Draws one page region in strict layer order:
 *   1. paper (or the PDF, which the tile worker renders straight into the bitmap first)
 *   2. strokes and objects (images, ...) in one z order: strokes between two objects form a
 *      band of highlighter layer (MULTIPLY, so text/ink underneath stays readable) then ink
 *      layer (pens, pencil, brush); see [drawLayered]
 * Thread-safe: every thread gets its own CanvasStrokeRenderer.
 */
object PageRenderer {

    private val strokeRenderer = ThreadLocal.withInitial { CanvasStrokeRenderer.create(com.badnotes.ink.engine.PencilGrain) }
    private val scratchRect = ThreadLocal.withInitial { RectF() }

    private val paper = Paint().apply { color = 0xFFFFFFFF.toInt() }
    private val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFCFDDEE.toInt()
        strokeWidth = 0.6f
    }
    private val marginRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF0B4B4.toInt()
        strokeWidth = 0.7f
    }
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val multiply = Paint().apply { blendMode = BlendMode.MULTIPLY }

    const val RULE_GAP = 24f
    const val RULE_TOP = 72f
    const val MARGIN_X = 64f

    /**
     * [canvas] is in pixel space; [pageToPixels] maps page units to it.
     * [clip] limits the work (page units). [paperDrawn] = true when the PDF already filled it.
     */
    fun draw(
        canvas: Canvas,
        page: Page,
        pageToPixels: Matrix,
        clip: Bounds,
        paperDrawn: Boolean,
        skipIds: Set<Long>? = null,
        /** True for the saved home-screen picture: the whole page, whatever is playing back. */
        ignorePlayback: Boolean = false,
    ) {
        canvas.save()
        canvas.concat(pageToPixels)
        val r = scratchRect.get()!!
        r.set(clip.left, clip.top, clip.right, clip.bottom)
        canvas.clipRect(r)

        if (!paperDrawn) drawPaper(canvas, page, clip)

        // A recording playing back: the page as it was at that moment, instead of as it is now.
        val playback = if (ignorePlayback) null else page.playback
        if (playback != null) {
            // Spotlight: the finished page, faded, under what was there at that moment.
            val gi = playback.ghostInks.filter { it.bounds.intersects(clip) && it.mayShowIn(clip) }
            val go = playback.ghostObjects.filter { it.bounds.intersects(clip) }
            if (gi.isNotEmpty() || go.isNotEmpty()) {
                // One layer for all of it, so overlapping strokes don't get darker.
                canvas.saveLayerAlpha(clip.left, clip.top, clip.right, clip.bottom, GHOST_ALPHA)
                drawLayered(canvas, gi, go, pageToPixels, skipIds, clip)
                canvas.restore()
            }
            val items = playback.query(clip).filter { it.mayShowIn(clip) }
            val objects = playback.objects.filter { it.bounds.intersects(clip) }
            drawLayered(canvas, items, objects, pageToPixels, skipIds, clip)
            canvas.restore()
            return
        }

        var items = page.query(clip).filter { it.mayShowIn(clip) }
        var objects = page.objects.filter { it.bounds.intersects(clip) }
        val revealed = page.revealed
        if (revealed.isNotEmpty()) {
            // A revealed tape hides what was written on it (see Page.onTape).
            val hidden = revealed.values.flatMapTo(HashSet()) { it }
            items = items.filter { it.id !in hidden }
            objects = objects.filter { it.id !in hidden }
        }
        drawLayered(canvas, items, objects, pageToPixels, skipIds, clip, revealed.keys)
        canvas.restore()
    }

    /** Opacity (0..255) of what a Spotlight playback hasn't reached yet. */
    const val GHOST_ALPHA = 72

    /**
     * Strokes and objects in one z order. Strokes between two objects form a band drawn exactly
     * like a page without objects ([drawItems]: highlighters, then ink); each object is drawn
     * between the bands. No objects → one band → the same pixels as before objects existed.
     * [items] and [objects] must be sorted by z. Canvas in page units.
     */
    fun drawLayered(
        canvas: Canvas, items: List<InkItem>, objects: List<PageObject>, pageToPixels: Matrix, skipIds: Set<Long>?, clip: Bounds?,
        revealed: Set<Long> = emptySet(),
    ) {
        if (objects.isEmpty() && items.none { it.isTape }) {
            drawItems(canvas, items, pageToPixels, skipIds, clip)
            return
        }
        // Objects and tapes are walls in the z order: the strokes between two walls form a band
        // drawn as before (highlighters, then ink). So a highlighter drawn after a tape is on
        // top of it, and one drawn before is under it.
        val band = ArrayList<InkItem>()
        var oi = 0
        fun flush() {
            if (band.isEmpty()) return
            drawItems(canvas, band, pageToPixels, skipIds, clip)
            band.clear()
        }
        for (it in items) {
            while (oi < objects.size && objects[oi].z < it.z) { flush(); drawObject(canvas, objects[oi++]) }
            if (it.isTape) {
                flush()
                if (skipIds == null || it.id !in skipIds) drawTape(canvas, it, pageToPixels, clip, it.id in revealed)
            } else band += it
        }
        flush()
        while (oi < objects.size) drawObject(canvas, objects[oi++])
    }

    /** A tape strip; revealed, it is faint so what is under it shows. */
    private fun drawTape(canvas: Canvas, item: InkItem, pageToPixels: Matrix, clip: Bounds?, revealed: Boolean) {
        if (!revealed) {
            drawInk(canvas, item, pageToPixels, clip)
            return
        }
        val r = scratchRect.get()!!
        val b = item.bounds
        r.set(b.left - 1f, b.top - 1f, b.right + 1f, b.bottom + 1f)
        val saved = canvas.saveLayerAlpha(r, REVEALED_ALPHA)
        drawInk(canvas, item, pageToPixels, clip)
        canvas.restoreToCount(saved)
    }

    /** Opacity of a revealed tape (0..255). */
    private const val REVEALED_ALPHA = 64

    /** Draws one object. Canvas in page units. */
    fun drawObject(canvas: Canvas, obj: PageObject) {
        val b = obj.box
        obj.drawTurned(canvas) {
            when (obj) {
                is ImageItem -> obj.draw(canvas, imagePaint)
                is TextItem -> obj.draw(canvas)
                is com.badnotes.ink.model.StickyItem -> obj.draw(canvas)
                is com.badnotes.ink.model.StickerItem -> Stickers.draw(canvas, obj.name, b)
                is com.badnotes.ink.model.ShapeItem -> obj.draw(canvas)
            }
        }
    }

    /**
     * Erase feedback with "Erase only": objects and every stroke in [area] except the kinds being
     * erased ([allowed]), in their usual layers. Canvas in page units.
     */
    fun drawKept(canvas: Canvas, page: Page, area: Bounds, pageToPixels: Matrix, allowed: Set<com.badnotes.ink.model.Tool>) {
        val items = page.query(area).filter { it.tool !in allowed && it.mayShowIn(area) }
        val objs = page.objects.filter { it.bounds.intersects(area) }
        drawLayered(canvas, items, objs, pageToPixels, null, area, page.revealed.keys)
    }

    /** Only the objects in [area] (erase feedback: inside a fresh erase there is no ink left). */
    fun drawObjects(canvas: Canvas, page: Page, area: Bounds) {
        for (o in page.objects) if (o.bounds.intersects(area)) drawObject(canvas, o)
    }

    /**
     * Highlighter strokes first, each composited with MULTIPLY (dark ink stays dark, overlapping
     * highlighters get deeper, like real markers), then ink on top. Canvas must be in page units.
     */
    fun drawItems(canvas: Canvas, items: List<InkItem>, pageToPixels: Matrix, skipIds: Set<Long>?, clip: Bounds?) {
        for (it in items) {
            if (it.layer == Layer.HIGHLIGHT && (skipIds == null || it.id !in skipIds)) drawHighlight(canvas, it, pageToPixels, clip)
        }
        for (it in items) {
            if (it.layer == Layer.INK && (skipIds == null || it.id !in skipIds)) drawInk(canvas, it, pageToPixels, clip)
        }
    }

    private fun drawInk(canvas: Canvas, item: InkItem, pageToPixels: Matrix, clip: Bounds? = null) {
        val mask = item.clipPathFor(clip)
        if (mask == null) {
            strokeRenderer.get()!!.draw(canvas, item.stroke, pageToPixels)
            return
        }
        canvas.save()
        canvas.clipOutPath(mask)
        strokeRenderer.get()!!.draw(canvas, item.stroke, pageToPixels)
        canvas.restore()
    }

    private fun drawHighlight(canvas: Canvas, item: InkItem, pageToPixels: Matrix, clip: Bounds?) {
        val r = scratchRect.get()!!
        val b = item.bounds
        r.set(b.left - 1f, b.top - 1f, b.right + 1f, b.bottom + 1f)
        if (clip != null && !r.intersect(clip.left, clip.top, clip.right, clip.bottom)) return
        val saved = canvas.save()
        item.clipPathFor(clip)?.let { canvas.clipOutPath(it) }
        canvas.saveLayer(r, multiply)
        strokeRenderer.get()!!.draw(canvas, item.stroke, pageToPixels)
        canvas.restoreToCount(saved)
    }

    private val dstOut = Paint().apply { blendMode = BlendMode.DST_OUT }

    /**
     * Ink a new highlighter stroke must sit under: ink in [area] above every object there (the
     * new stroke's band). Ink under an object is hidden by it, so it doesn't count.
     */
    fun inkAbove(page: Page, area: Bounds): List<InkItem> {
        var top = Long.MIN_VALUE
        for (o in page.objects) if (o.z > top && o.bounds.intersects(area)) top = o.z
        val near = page.query(area)
        // A tape is a wall too: ink before it is under it, not above the new stroke.
        for (t in near) if (t.isTape && t.z > top) top = t.z
        return near.filter { it.layer == Layer.INK && !it.isTape && it.z > top && it.mayShowIn(area) }
    }

    /**
     * Removes the shapes of [inks] from what was drawn on the current layer in [area] (page
     * units), so ink under a live/new highlighter shows as if the highlighter were under it.
     */
    fun punchOut(canvas: Canvas, inks: List<InkItem>, pageToPixels: Matrix, area: Bounds) {
        if (inks.isEmpty()) return
        val r = scratchRect.get()!!
        r.set(area.left, area.top, area.right, area.bottom)
        canvas.saveLayer(r, dstOut)
        drawItems(canvas, inks, pageToPixels, null, area)
        canvas.restore()
    }

    /** A just-finished highlighter stroke drawn over a tile: multiplied, with the ink above it kept clean. */
    fun drawHighlightUnderInk(canvas: Canvas, page: Page, item: InkItem, pageToPixels: Matrix) {
        val r = scratchRect.get()!!
        val b = item.bounds.inset(1f)
        r.set(b.left, b.top, b.right, b.bottom)
        val saved = canvas.save()
        canvas.saveLayer(r, multiply)
        strokeRenderer.get()!!.draw(canvas, item.stroke, pageToPixels)
        punchOut(canvas, inkAbove(page, b).filter { it.id != item.id }, pageToPixels, b)
        canvas.restoreToCount(saved)
    }

    /** Draws one stroke on top of existing pixels (tile fast path). */
    fun drawSingle(canvas: Canvas, item: InkItem, pageToPixels: Matrix) {
        canvas.save()
        canvas.concat(pageToPixels)
        if (item.layer == Layer.HIGHLIGHT) drawHighlight(canvas, item, pageToPixels, null) else drawInk(canvas, item, pageToPixels)
        canvas.restore()
    }

    private val paperFill = ThreadLocal.withInitial { Paint() }
    private val ruling = ThreadLocal.withInitial {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.BUTT }
    }
    private val imageFill = ThreadLocal.withInitial { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }

    /**
     * The page's paper (its template): colour, then its ruling, or its picture. Drawn into the
     * tiles with the ink, so it costs nothing per frame; the ruling is a few batched draw calls
     * (see [com.badnotes.ink.model.PaperMarks]) cut by [clip].
     */
    fun drawPaper(canvas: Canvas, page: Page, clip: Bounds) {
        val pp = page.paper
        if (page.pdfPageIndex >= 0) {
            canvas.drawRect(clip.left, clip.top, clip.right, clip.bottom, paper)
            return
        }
        val fill = paperFill.get()!!
        fill.color = pp.color
        canvas.drawRect(clip.left, clip.top, clip.right, clip.bottom, fill)
        if (page.isBoard) {
            drawBoardDots(canvas, clip, pp)
            return
        }
        pp.image?.let { path ->
            PaperImages.get(path)?.let { bmp ->
                val r = scratchRect.get()!!
                r.set(0f, 0f, page.width, page.height)
                canvas.drawBitmap(bmp, null, r, imageFill.get()!!)
            }
            return
        }
        if (pp.pattern == com.badnotes.ink.model.PaperPattern.CLASSIC) {
            drawClassic(canvas, page, clip, pp)
            return
        }
        val marks = com.badnotes.ink.model.PaperMarks.of(pp.pattern, page.width, page.height, pp.lineGap)
        val p = ruling.get()!!
        val t = com.badnotes.ink.model.Paper.THICKNESS
        p.strokeWidth = t
        p.strokeCap = Paint.Cap.BUTT
        if (marks.primaryLines.isNotEmpty()) {
            p.color = withAlpha(pp.primary, RULE_ALPHA)
            canvas.drawLines(marks.primaryLines, p)
        }
        if (marks.secondaryLines.isNotEmpty()) {
            p.color = withAlpha(pp.secondary, RULE_ALPHA)
            canvas.drawLines(marks.secondaryLines, p)
        }
        if (marks.primaryDots.isNotEmpty()) {
            p.color = withAlpha(pp.primary, DOT_ALPHA)
            p.strokeWidth = t * 8f / 3f
            p.strokeCap = Paint.Cap.ROUND
            canvas.drawPoints(marks.primaryDots, p)
        }
    }

    /**
     * A whiteboard's paper: dots every [BOARD_DOT_GAP] units, only where [clip] is (the sheet is far
     * too big to mark all at once); left out when zoomed so far out they'd be a grey haze.
     */
    private fun drawBoardDots(canvas: Canvas, clip: Bounds, pp: com.badnotes.ink.model.Paper) {
        val g = BOARD_DOT_GAP
        val x0 = kotlin.math.floor(clip.left / g) * g
        val y0 = kotlin.math.floor(clip.top / g) * g
        val cols = ((clip.right - x0) / g).toInt() + 1
        val rows = ((clip.bottom - y0) / g).toInt() + 1
        if (cols <= 0 || rows <= 0 || cols.toLong() * rows > 40_000L) return
        val pts = FloatArray(cols * rows * 2)
        var k = 0
        for (r in 0 until rows) for (c in 0 until cols) { pts[k++] = x0 + c * g; pts[k++] = y0 + r * g }
        val p = ruling.get()!!
        p.color = withAlpha(pp.primary, DOT_ALPHA)
        p.strokeWidth = com.badnotes.ink.model.Paper.THICKNESS * 8f / 3f
        p.strokeCap = Paint.Cap.ROUND
        canvas.drawPoints(pts, 0, k, p)
    }

    /** The original ruled paper (older notes, and "Ruled (classic)"), on [pp]'s colour. */
    private fun drawClassic(canvas: Canvas, page: Page, clip: Bounds, pp: com.badnotes.ink.model.Paper) {
        val custom = pp.lines != 0 || pp.dark
        val r = if (custom) ruling.get()!!.apply { strokeWidth = 0.6f; color = withAlpha(pp.primary, 110) } else rule
        val gap = if (pp.gap > 0f) pp.gap else RULE_GAP
        var y = RULE_TOP
        while (y < page.height - 24f) {
            if (y >= clip.top - 1f && y <= clip.bottom + 1f) canvas.drawLine(0f, y, page.width, y, r)
            y += gap
        }
        if (MARGIN_X >= clip.left - 1f && MARGIN_X <= clip.right + 1f) {
            if (custom) {
                val m = ruling.get()!!
                m.strokeWidth = 0.7f
                m.color = withAlpha(pp.secondary, 110)
                canvas.drawLine(MARGIN_X, 0f, MARGIN_X, page.height, m)
            } else canvas.drawLine(MARGIN_X, 0f, MARGIN_X, page.height, marginRule)
        }
    }

    private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    /** Ruling opacity (Flutter's 0.2), and a little more for dots, which are small. */
    private const val RULE_ALPHA = 51
    private const val DOT_ALPHA = 64
    /** A whiteboard's dot spacing, page units. */
    private const val BOARD_DOT_GAP = 28f

    /** Page→pixel matrix helper for tiles. */
    fun tileMatrix(pixelsPerUnit: Float, offsetX: Float, offsetY: Float, out: Matrix): Matrix {
        out.setScale(pixelsPerUnit, pixelsPerUnit)
        out.postTranslate(-offsetX, -offsetY)
        return out
    }
}
