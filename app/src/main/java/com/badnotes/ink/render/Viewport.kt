package com.badnotes.ink.render

import android.graphics.Matrix
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page

/**
 * Immutable camera snapshot: screen = doc * scale + (tx, ty).
 * The UI thread publishes a new one per gesture frame; render threads only read snapshots.
 */
data class ViewState(
    val scale: Float,
    val tx: Float,
    val ty: Float,
    val width: Int,
    val height: Int,
) {
    fun docToScreenX(x: Float) = x * scale + tx
    fun docToScreenY(y: Float) = y * scale + ty
    fun screenToDocX(x: Float) = (x - tx) / scale
    fun screenToDocY(y: Float) = (y - ty) / scale

    /** Page-local units → screen pixels for [page]. */
    fun pageToScreen(doc: NoteDocument, page: Page, out: Matrix = Matrix()): Matrix {
        out.setScale(scale, scale)
        out.postTranslate(docToScreenX(doc.pageLeft(page)), docToScreenY(page.top))
        return out
    }

    /** Visible document rect. */
    fun visibleDoc(): FloatArray = floatArrayOf(
        screenToDocX(0f), screenToDocY(0f), screenToDocX(width.toFloat()), screenToDocY(height.toFloat()),
    )
}

/** Owns zoom/pan limits. UI-thread only. */
class Viewport(private val doc: NoteDocument) {

    @Volatile var state = ViewState(1f, 0f, 0f, 1, 1)
        private set

    private var fitScale = 1f
    val fit get() = fitScale
    val minScale get() = fitScale * (if (doc.isBoard) 0.1f else 0.4f) // 40% (a whiteboard: 10%)
    val maxScale get() = fitScale * (if (doc.isBoard) 6f else 4f) // 400% (a whiteboard: 600%)
    val zoomPercent get() = (state.scale / fitScale * 100f).toInt()

    fun onSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val first = state.width <= 1
        fitScale = fitFor(width, height)
        state = if (first && doc.isBoard) {
            // a whiteboard opens on the middle of its sheet
            val p = doc.pages[0]
            strict(ViewState(fitScale, width / 2f - (p.left + p.width / 2f) * fitScale, height / 2f - (p.top + p.height / 2f) * fitScale, width, height))
        } else if (first) {
            ViewState(fitScale, 16f, 16f, width, height)
        } else {
            // Keep the doc point at the screen centre stable across rotation/resizes.
            val cx = state.screenToDocX(state.width / 2f)
            val cy = state.screenToDocY(state.height / 2f)
            val s = state.scale
            constrain(ViewState(s, width / 2f - cx * s, height / 2f - cy * s, width, height))
        }
    }

    fun panBy(dx: Float, dy: Float) {
        val r = raw
        if (r != null) {
            setRaw(r.copy(tx = r.tx + dx, ty = r.ty + dy))
            return
        }
        state = constrain(state.copy(tx = state.tx + dx, ty = state.ty + dy))
    }

    fun zoomBy(factor: Float, focusX: Float, focusY: Float) {
        val base = raw ?: state
        val s = (base.scale * factor).coerceIn(minScale, maxScale)
        val f = s / base.scale
        val v = base.copy(scale = s, tx = focusX - (focusX - base.tx) * f, ty = focusY - (focusY - base.ty) * f)
        if (raw != null) setRaw(v) else state = constrain(v)
    }

    /**
     * During a pinch the fingers drive an unclamped [raw] position (so the spot under them is
     * tracked exactly), and what's shown is that position pulled into the normal bounds with a
     * small rubber band (at most [RUBBER_PX]), like an iPad scroll view. The page never wanders
     * around the screen; when the fingers lift it springs the last few pixels back.
     */
    private var raw: ViewState? = null

    private fun setRaw(v: ViewState) {
        val r = free(v)
        raw = r
        val contentW = doc.width * r.scale
        val contentH = doc.height * r.scale
        val (minTx, maxTx) = xRange(contentW, r.width)
        val (minTy, maxTy) = yRange(contentH, r.height)
        state = r.copy(tx = rubber(r.tx, minTx, maxTx), ty = rubber(r.ty, minTy, maxTy))
    }

    private fun rubber(x: Float, lo: Float, hi: Float): Float = when {
        x < lo -> lo - band(lo - x)
        x > hi -> hi + band(x - hi)
        else -> x
    }

    private fun band(d: Float) = RUBBER_PX * d / (d + RUBBER_PX)

    fun setScaleAnimated(target: Float, focusX: Float, focusY: Float, t: Float, from: ViewState) {
        fun at(scale: Float): ViewState {
            val f = scale / from.scale
            return from.copy(scale = scale, tx = focusX - (focusX - from.tx) * f, ty = focusY - (focusY - from.ty) * f)
        }
        // Zoom around the focus, and blend in the correction that puts the final frame in the
        // normal bounds gradually (no jump on the first frame, even from a pinch-left position).
        val endRaw = at(target)
        val end = strict(endRaw)
        val now = at(from.scale + (target - from.scale) * t)
        state = now.copy(tx = now.tx + (end.tx - endRaw.tx) * t, ty = now.ty + (end.ty - endRaw.ty) * t)
    }

    /** Remaining scroll room, for fling bounds (the normal bounds). */
    fun scrollRange(): IntArray {
        val s = state
        val contentW = doc.width * s.scale
        val contentH = doc.height * s.scale
        val (minTx, maxTx) = xRange(contentW, s.width)
        val (minTy, maxTy) = yRange(contentH, s.height)
        return intArrayOf(minTx.toInt(), maxTx.toInt(), minTy.toInt(), maxTy.toInt())
    }

    fun setTranslation(tx: Float, ty: Float) {
        state = constrain(state.copy(tx = tx, ty = ty))
    }

    /** True while a pinch is in progress (see [raw]). */
    var loose = false
        set(value) {
            field = value
            raw = if (value) state else null
        }

    /** Where the page belongs once the fingers lift (normal bounds). */
    fun settled(): ViewState = strict(state)

    /** For the short spring-back after a pinch: frames between the pinch spot and [settled]. */
    fun setStateUnchecked(v: ViewState) {
        state = v
    }

    /**
     * The scale at 100%: the note's width fills the screen; scrolling sideways, a whole page
     * fits on it (one page at a time, like a book).
     */
    private fun fitFor(width: Int, height: Int): Float =
        if (doc.isBoard) (minOf(width, height) - 32f) / BOARD_VIEW
        else if (doc.mode == com.badnotes.ink.model.PageLayout.HORIZONTAL) {
            minOf((width - 32f) / doc.maxPageWidth, (height - 32f) / doc.maxPageHeight)
        } else (width - 32f) / doc.width

    /** Page under the middle of the screen (0-based). */
    fun currentPage(): Int {
        val s = state
        val cx = s.screenToDocX(s.width / 2f)
        val cy = s.screenToDocY(s.height / 2f)
        val p = doc.pageAt(cx, cy) ?: doc.nearestPage(cx, cy)
        return p?.index ?: 0
    }

    /** Where page [index] fills the screen at the current zoom: its top left in view, centred if it fits. */
    fun stateForPage(index: Int): ViewState? {
        val p = doc.pages.getOrNull(index) ?: return null
        val s = state
        val k = s.scale
        val pw = p.width * k
        val ph = p.height * k
        val tx = if (pw + 32f <= s.width && doc.mode == com.badnotes.ink.model.PageLayout.HORIZONTAL) (s.width - pw) / 2f - p.left * k
        else if (doc.mode == com.badnotes.ink.model.PageLayout.HORIZONTAL) 16f - p.left * k
        else s.tx
        val ty = if (doc.mode == com.badnotes.ink.model.PageLayout.HORIZONTAL && ph + 32f <= s.height) (s.height - ph) / 2f - p.top * k
        else 16f - p.top * k
        return strict(s.copy(tx = tx, ty = ty))
    }

    fun setState(v: ViewState) {
        state = constrain(v)
    }

    private fun constrain(v: ViewState): ViewState = strict(v)

    private fun free(v: ViewState): ViewState {
        val contentW = doc.width * v.scale
        val contentH = doc.height * v.scale
        val tx = v.tx.coerceIn(v.width * 0.15f - contentW, v.width * 0.85f)
        val ty = v.ty.coerceIn(v.height * 0.15f - contentH, v.height * 0.85f)
        return v.copy(tx = tx, ty = ty)
    }

    /**
     * Normal bounds. A page no wider than the screen is held in the horizontal centre (sideways
     * swipes don't move it); a wider one scrolls only up to its edges (16 px margin).
     * Vertically the pages scroll up to the first/last page edge.
     */
    private fun strict(v: ViewState): ViewState {
        val contentW = doc.width * v.scale
        val contentH = doc.height * v.scale
        val (minTx, maxTx) = xRange(contentW, v.width)
        val (minTy, maxTy) = yRange(contentH, v.height)
        return v.copy(tx = v.tx.coerceIn(minTx, maxTx), ty = v.ty.coerceIn(minTy, maxTy))
    }

    private fun xRange(contentW: Float, width: Int): Pair<Float, Float> =
        if (contentW + 32f <= width) {
            val c = (width - contentW) / 2f
            c to c
        } else (width - contentW - 16f) to 16f

    private fun yRange(contentH: Float, height: Int): Pair<Float, Float> =
        if (contentH + 32f <= height) {
            // A row of pages shorter than the screen sits in the middle; a column starts at the top.
            val c = if (doc.mode == com.badnotes.ink.model.PageLayout.HORIZONTAL) (height - contentH) / 2f else 16f
            c to c
        } else (height - contentH - 16f) to 16f

    private companion object {
        const val RUBBER_PX = 80f
        /** Page units across the screen's short side at a whiteboard's 100%. */
        const val BOARD_VIEW = 700f
    }
}
