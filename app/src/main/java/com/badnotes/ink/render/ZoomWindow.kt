package com.badnotes.ink.render

import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page

/**
 * The Zoom Window (GoodNotes / the Flutter app): a panel at the bottom of the screen showing a
 * part of a page enlarged, to write small and neat; the ink lands on the page at its normal size.
 * A box on the page marks the part shown. The arrows step along the line (75% of the box, so
 * some stays in view) and on to the next line and the next page; with Auto-advance, writing
 * into the panel's right strip moves on by itself once the pen rests.
 *
 * Main thread only; [panelFor] gives the scene what to draw.
 */
class ZoomWindow(private val doc: NoteDocument) {
    var open = false
    var pageIndex = 0
    /** Top left of the part shown, page units. */
    var ox = 0f
    var oy = 0f
    /** How much of the page's width the panel shows (smaller = bigger). */
    var widthFraction = 0.45f
    var autoAdvance = false

    /** The panel's writing area on screen (px). */
    var left = 0f
    var top = 0f
    var width = 0
    var height = 0

    val page: Page? get() = doc.pages.getOrNull(pageIndex)

    /** Screen px per page unit in the panel. */
    fun scale(p: Page = page!!) = width / (p.width * widthFraction)

    fun boxW(p: Page = page!!) = width / scale(p)
    fun boxH(p: Page = page!!) = height / scale(p)

    fun clamp() {
        val p = page ?: return
        ox = ox.coerceIn(0f, maxOf(0f, p.width - boxW(p)))
        oy = oy.coerceIn(0f, maxOf(0f, p.height - boxH(p)))
    }

    /** The panel's view: page point (ox, oy) at the panel's top left (panel-local px). */
    fun panelView(): ViewState? {
        val p = page ?: return null
        if (width <= 0 || height <= 0) return null
        val s = scale(p)
        return ViewState(s, -(doc.pageLeft(p) + ox) * s, -(p.top + oy) * s, width, height)
    }

    /** The same, in screen px (for mapping touches in the panel). */
    fun screenView(): ViewState? = panelView()?.let { it.copy(tx = it.tx + left, ty = it.ty + top) }

    fun contains(x: Float, y: Float) = open && x >= left && x < left + width && y >= top && y < top + height

    fun panelFor(): SceneRenderer.Panel? {
        if (!open) return null
        val p = page ?: return null
        clamp()
        val v = panelView() ?: return null
        return SceneRenderer.Panel(v, left, top, p, Bounds(ox, oy, ox + boxW(p), oy + boxH(p)), if (autoAdvance) MARGIN else 0f)
    }

    /** Opens on [p] around page point (x, y). */
    fun openAt(p: Page, x: Float, y: Float) {
        open = true
        pageIndex = p.index
        if (width > 0) {
            ox = x - boxW(p) * 0.25f
            oy = y - boxH(p) * 0.5f
        } else { ox = x; oy = y }
        clamp()
    }

    fun nextLine() {
        val p = page ?: return
        val y = oy + boxH(p)
        if (y < p.height - 1f) {
            ox = 0f; oy = y
        } else if (pageIndex < doc.pages.size - 1) {
            pageIndex++
            ox = 0f; oy = 0f
        }
        clamp()
    }

    /** Sideways by 75% of the box; past the line's end, to the next line. */
    fun step(direction: Int) {
        val p = page ?: return
        val atEnd = ox >= p.width - boxW(p) - 1f
        if (direction > 0 && atEnd) return nextLine()
        if (direction < 0 && ox <= 0.5f) {
            // Back past the start: the end of the line above.
            if (oy > 0.5f) { oy -= boxH(p); ox = p.width } else if (pageIndex > 0) {
                pageIndex--
                val prev = page!!
                oy = prev.height; ox = prev.width
            }
            clamp()
            return
        }
        ox += direction * boxW(p) * 0.75f
        clamp()
    }

    fun zoomBy(f: Float) {
        val p = page ?: return
        // Keep the box's left edge and middle line where they are.
        val cy = oy + boxH(p) / 2f
        widthFraction = (widthFraction * f).coerceIn(MIN_FRACTION, MAX_FRACTION)
        oy = cy - boxH(p) / 2f
        clamp()
    }

    /** Two fingers in the panel: the page point under them stays there; [span] ratio zooms. */
    fun pinch(lastFx: Float, lastFy: Float, fx: Float, fy: Float, spanRatio: Float) {
        val p = page ?: return
        val s0 = scale(p)
        val px = ox + lastFx / s0
        val py = oy + lastFy / s0
        widthFraction = (widthFraction / spanRatio).coerceIn(MIN_FRACTION, MAX_FRACTION)
        val s1 = scale(p)
        ox = px - fx / s1
        oy = py - fy / s1
        clamp()
    }

    /** Pans the shown part by screen px in the panel. */
    fun panBy(dx: Float, dy: Float) {
        val p = page ?: return
        val s = scale(p)
        ox -= dx / s; oy -= dy / s
        clamp()
    }

    /** Moves the box by page units (dragging the box on the page). */
    fun moveBox(dx: Float, dy: Float) { ox += dx; oy += dy; clamp() }

    val zoomPercent: Int get() = page?.let { (scale(it) * 100f / 1f).toInt() } ?: 100

    companion object {
        const val MIN_FRACTION = 0.15f
        const val MAX_FRACTION = 1f
        /** Auto-advance strip: the right part of the panel. */
        const val MARGIN = 0.18f
    }
}
