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
    private val screen = Paint().apply { blendMode = BlendMode.SCREEN }

    /**
     * Dark mode (BadNotes' editorAutoInvert): the app is dark and the setting is on. Set from the
     * UI; the editor's tiles are drawn again when it changes.
     */
    @Volatile var darkInvert = false

    /**
     * Whether [page] shows inverted on screen: [darkInvert], on plain white paper (a chosen
     * paper colour, a picture or a PDF keeps its own look).
     */
    fun inverts(page: Page): Boolean =
        darkInvert && page.pdfPageIndex < 0 && page.paper.image == null && page.paper.color == com.badnotes.ink.model.Paper.WHITE

    /**
     * [c] with its lightness turned over, hue and saturation kept (BadNotes' withInversion): every
     * channel moves by 1 - brightest - dimmest.
     */
    fun invertColor(c: Int): Int {
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        val shift = 255 - maxOf(r, g, b) - minOf(r, g, b)
        fun ch(v: Int) = (v + shift).coerceIn(0, 255)
        return (c and 0xFF000000.toInt()) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    /**
     * Typed text and shapes on an inverted page: lightness flipped by a colour matrix (inverted,
     * then the hue turned back by 180°), close to [invertColor] for flat colours.
     */
    private val flipPaint = Paint().apply {
        colorFilter = android.graphics.ColorMatrixColorFilter(
            floatArrayOf(
                0.574f, -1.430f, -0.144f, 0f, 255f,
                -0.426f, -0.430f, -0.144f, 0f, 255f,
                -0.426f, -1.430f, 0.856f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }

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
        /** Dark mode on screen: the page drawn with its lightness turned over ([inverts]). */
        invert: Boolean = false,
    ) {
        canvas.save()
        canvas.concat(pageToPixels)
        val r = scratchRect.get()!!
        r.set(clip.left, clip.top, clip.right, clip.bottom)
        canvas.clipRect(r)

        if (!paperDrawn) drawPaper(canvas, page, clip, invert)

        // A recording playing back: the page as it was at that moment, instead of as it is now.
        val playback = if (ignorePlayback) null else page.playback
        if (playback != null) {
            // Spotlight: the finished page, faded, under what was there at that moment.
            val gi = playback.ghostInks.filter { it.bounds.intersects(clip) && it.mayShowIn(clip) }
            val go = playback.ghostObjects.filter { it.bounds.intersects(clip) }
            if (gi.isNotEmpty() || go.isNotEmpty()) {
                // One layer for all of it, so overlapping strokes don't get darker.
                canvas.saveLayerAlpha(clip.left, clip.top, clip.right, clip.bottom, GHOST_ALPHA)
                drawLayered(canvas, gi, go, pageToPixels, skipIds, clip, inv = invert)
                canvas.restore()
            }
            val items = playback.query(clip).filter { it.mayShowIn(clip) }
            val objects = playback.objects.filter { it.bounds.intersects(clip) }
            drawLayered(canvas, items, objects, pageToPixels, skipIds, clip, inv = invert)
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
        drawLayered(canvas, items, objects, pageToPixels, skipIds, clip, revealed.keys, invert)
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
        inv: Boolean = false,
    ) {
        if (objects.isEmpty() && items.none { it.isTape }) {
            drawItems(canvas, items, pageToPixels, skipIds, clip, inv)
            return
        }
        // Objects and tapes are walls in the z order: the strokes between two walls form a band
        // drawn as before (highlighters, then ink). So a highlighter drawn after a tape is on
        // top of it, and one drawn before is under it.
        val band = ArrayList<InkItem>()
        var oi = 0
        fun flush() {
            if (band.isEmpty()) return
            drawItems(canvas, band, pageToPixels, skipIds, clip, inv)
            band.clear()
        }
        for (it in items) {
            while (oi < objects.size && objects[oi].z < it.z) { flush(); drawObject(canvas, objects[oi++], inv) }
            if (it.isTape) {
                flush()
                if (skipIds == null || it.id !in skipIds) drawTape(canvas, it, pageToPixels, clip, it.id in revealed, inv)
            } else band += it
        }
        flush()
        while (oi < objects.size) drawObject(canvas, objects[oi++], inv)
    }

    /** A tape strip; revealed, it is faint so what is under it shows. */
    private fun drawTape(canvas: Canvas, item: InkItem, pageToPixels: Matrix, clip: Bounds?, revealed: Boolean, inv: Boolean) {
        if (!revealed) {
            drawInk(canvas, item, pageToPixels, clip, inv)
            return
        }
        val r = scratchRect.get()!!
        val b = item.bounds
        r.set(b.left - 1f, b.top - 1f, b.right + 1f, b.bottom + 1f)
        val saved = canvas.saveLayerAlpha(r, REVEALED_ALPHA)
        drawInk(canvas, item, pageToPixels, clip, inv)
        canvas.restoreToCount(saved)
    }

    /** Opacity of a revealed tape (0..255). */
    private const val REVEALED_ALPHA = 64

    /** Draws one object. Canvas in page units. */
    fun drawObject(canvas: Canvas, obj: PageObject, inv: Boolean = false) {
        val b = obj.box
        // Dark mode: typed text and shapes flip their lightness (black text turns white);
        // pictures, stickers and sticky notes keep their colours.
        val flip = inv && (obj is TextItem || obj is com.badnotes.ink.model.ShapeItem)
        val saved = if (flip) {
            val ob = obj.bounds
            canvas.saveLayer(ob.left - 4f, ob.top - 4f, ob.right + 4f, ob.bottom + 4f, flipPaint)
        } else -1
        obj.drawTurned(canvas) {
            when (obj) {
                is ImageItem -> obj.draw(canvas, imagePaint)
                is TextItem -> obj.draw(canvas)
                is com.badnotes.ink.model.StickyItem -> obj.draw(canvas)
                is com.badnotes.ink.model.StickerItem -> Stickers.draw(canvas, obj.name, b)
                is com.badnotes.ink.model.ShapeItem -> obj.draw(canvas)
            }
        }
        if (saved >= 0) canvas.restoreToCount(saved)
    }

    /**
     * Erase feedback with "Erase only": objects and every stroke in [area] except the kinds being
     * erased ([allowed]), in their usual layers. Canvas in page units.
     */
    fun drawKept(canvas: Canvas, page: Page, area: Bounds, pageToPixels: Matrix, allowed: Set<com.badnotes.ink.model.Tool>) {
        val items = page.query(area).filter { it.tool !in allowed && it.mayShowIn(area) }
        val objs = page.objects.filter { it.bounds.intersects(area) }
        drawLayered(canvas, items, objs, pageToPixels, null, area, page.revealed.keys, inverts(page))
    }

    /** Only the objects in [area] (erase feedback: inside a fresh erase there is no ink left). */
    fun drawObjects(canvas: Canvas, page: Page, area: Bounds) {
        val inv = inverts(page)
        for (o in page.objects) if (o.bounds.intersects(area)) drawObject(canvas, o, inv)
    }

    /**
     * Highlighter strokes first, each composited with MULTIPLY (dark ink stays dark, overlapping
     * highlighters get deeper, like real markers), then ink on top. Canvas must be in page units.
     */
    fun drawItems(canvas: Canvas, items: List<InkItem>, pageToPixels: Matrix, skipIds: Set<Long>?, clip: Bounds?, inv: Boolean = false) {
        for (it in items) {
            if (it.layer == Layer.HIGHLIGHT && (skipIds == null || it.id !in skipIds)) drawHighlight(canvas, it, pageToPixels, clip, inv)
        }
        for (it in items) {
            if (it.layer == Layer.INK && (skipIds == null || it.id !in skipIds)) drawInk(canvas, it, pageToPixels, clip, inv)
        }
    }

    private fun drawInk(canvas: Canvas, item: InkItem, pageToPixels: Matrix, clip: Bounds? = null, inv: Boolean = false) {
        val stroke = if (inv) item.invertedStroke() else item.stroke
        val mask = item.clipPathFor(clip)
        if (mask == null) {
            strokeRenderer.get()!!.draw(canvas, stroke, pageToPixels)
            return
        }
        canvas.save()
        canvas.clipOutPath(mask)
        strokeRenderer.get()!!.draw(canvas, stroke, pageToPixels)
        canvas.restore()
    }

    /**
     * Highlighters keep their colour on a dark page but blend with SCREEN instead of MULTIPLY
     * (the dark-paper twin: light ink under them stays light).
     */
    private fun drawHighlight(canvas: Canvas, item: InkItem, pageToPixels: Matrix, clip: Bounds?, inv: Boolean = false) {
        val r = scratchRect.get()!!
        val b = item.bounds
        r.set(b.left - 1f, b.top - 1f, b.right + 1f, b.bottom + 1f)
        if (clip != null && !r.intersect(clip.left, clip.top, clip.right, clip.bottom)) return
        val saved = canvas.save()
        item.clipPathFor(clip)?.let { canvas.clipOutPath(it) }
        canvas.saveLayer(r, if (inv) screen else multiply)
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
        canvas.saveLayer(r, if (inverts(page)) screen else multiply)
        strokeRenderer.get()!!.draw(canvas, item.stroke, pageToPixels)
        punchOut(canvas, inkAbove(page, b).filter { it.id != item.id }, pageToPixels, b)
        canvas.restoreToCount(saved)
    }

    /** Draws one stroke on top of existing pixels (tile fast path). */
    fun drawSingle(canvas: Canvas, item: InkItem, pageToPixels: Matrix, inv: Boolean = false) {
        canvas.save()
        canvas.concat(pageToPixels)
        if (item.layer == Layer.HIGHLIGHT) drawHighlight(canvas, item, pageToPixels, null, inv) else drawInk(canvas, item, pageToPixels, null, inv)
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
    fun drawPaper(canvas: Canvas, page: Page, clip: Bounds, inv: Boolean = false) {
        val pp = if (inv) page.paper.let { it.copy(color = invertColor(it.color), lines = invertColor(it.primary)) } else page.paper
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
        val t = com.badnotes.ink.model.Paper.THICKNESS * pp.weight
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
        // a whiteboard's background (BadNotes BoardPaper): blank, dots, squares or lines, at [Paper.gap]
        val pattern = pp.pattern
        if (pattern == com.badnotes.ink.model.PaperPattern.PLAIN) return
        val g = if (pp.gap > 0f) pp.gap else BOARD_DOT_GAP
        val x0 = kotlin.math.floor(clip.left / g) * g
        val y0 = kotlin.math.floor(clip.top / g) * g
        val cols = ((clip.right - x0) / g).toInt() + 1
        val rows = ((clip.bottom - y0) / g).toInt() + 1
        if (pattern == com.badnotes.ink.model.PaperPattern.GRID || pattern == com.badnotes.ink.model.PaperPattern.LINED) {
            if (cols + rows > 8_000) return
            val p = ruling.get()!!
            p.color = withAlpha(pp.primary, RULE_ALPHA)
            p.strokeWidth = com.badnotes.ink.model.Paper.THICKNESS * pp.weight
            p.strokeCap = Paint.Cap.BUTT
            for (r in 0 until rows) { val y = y0 + r * g; canvas.drawLine(clip.left, y, clip.right, y, p) }
            if (pattern == com.badnotes.ink.model.PaperPattern.GRID) for (c in 0 until cols) { val x = x0 + c * g; canvas.drawLine(x, clip.top, x, clip.bottom, p) }
            return
        }
        if (cols <= 0 || rows <= 0 || cols.toLong() * rows > 40_000L) return
        val pts = FloatArray(cols * rows * 2)
        var k = 0
        for (r in 0 until rows) for (c in 0 until cols) { pts[k++] = x0 + c * g; pts[k++] = y0 + r * g }
        val p = ruling.get()!!
        p.color = withAlpha(pp.primary, DOT_ALPHA)
        p.strokeWidth = com.badnotes.ink.model.Paper.THICKNESS * pp.weight * 8f / 3f
        p.strokeCap = Paint.Cap.ROUND
        canvas.drawPoints(pts, 0, k, p)
    }

    /** The original ruled paper (older notes, and "Ruled (classic)"), on [pp]'s colour. */
    private fun drawClassic(canvas: Canvas, page: Page, clip: Bounds, pp: com.badnotes.ink.model.Paper) {
        val custom = pp.lines != 0 || pp.dark
        val r = when {
            custom -> ruling.get()!!.apply { strokeWidth = 0.6f * pp.weight; color = withAlpha(pp.primary, 110) }
            pp.weight != 1f -> ruling.get()!!.apply { strokeWidth = 0.6f * pp.weight; color = rule.color }
            else -> rule
        }
        val gap = if (pp.gap > 0f) pp.gap else RULE_GAP
        var y = RULE_TOP
        while (y < page.height - 24f) {
            if (y >= clip.top - 1f && y <= clip.bottom + 1f) canvas.drawLine(0f, y, page.width, y, r)
            y += gap
        }
        if (MARGIN_X >= clip.left - 1f && MARGIN_X <= clip.right + 1f) {
            if (custom) {
                val m = ruling.get()!!
                m.strokeWidth = 0.7f * pp.weight
                m.color = withAlpha(pp.secondary, 110)
                canvas.drawLine(MARGIN_X, 0f, MARGIN_X, page.height, m)
            } else if (pp.weight != 1f) {
                val m = ruling.get()!!
                m.strokeWidth = 0.7f * pp.weight
                m.color = marginRule.color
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
