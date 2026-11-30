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
    val minScale get() = fitScale * 0.5f // 50%
    val maxScale get() = fitScale * 4f // 400%
    val zoomPercent get() = (state.scale / fitScale * 100f).toInt()

    fun onSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val first = state.width <= 1
        fitScale = (width - 32f) / doc.width
        state = if (first) {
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
        state = constrain(state.copy(tx = state.tx + dx, ty = state.ty + dy))
    }

    fun zoomBy(factor: Float, focusX: Float, focusY: Float) {
        val s = (state.scale * factor).coerceIn(minScale, maxScale)
        val f = s / state.scale
        state = constrain(
            state.copy(scale = s, tx = focusX - (focusX - state.tx) * f, ty = focusY - (focusY - state.ty) * f),
        )
    }

    fun setScaleAnimated(target: Float, focusX: Float, focusY: Float, t: Float, from: ViewState) {
        val s = from.scale + (target - from.scale) * t
        val f = s / from.scale
        state = constrain(from.copy(scale = s, tx = focusX - (focusX - from.tx) * f, ty = focusY - (focusY - from.ty) * f))
    }

    /** Remaining scroll room, for fling bounds (always the normal, strict bounds). */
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

    /**
     * True only while a pinch is in progress: the page follows the fingers (only 15% of the
     * screen must still show it), so the spot under the fingers, even a page corner, stays
     * under them. When the fingers lift, [settled] gives the normal position to glide to.
     */
    var loose = false

    fun settled(): ViewState = strict(state)

    /** Page under the middle of the screen (0-based). */
    fun currentPage(): Int {
        val s = state
        val p = doc.pageAt(doc.width / 2f, s.screenToDocY(s.height / 2f)) ?: doc.nearestPage(s.screenToDocY(s.height / 2f))
        return p?.index ?: 0
    }

    fun setState(v: ViewState) {
        state = constrain(v)
    }

    /** For the settle glide only: an in-between frame from the pinch spot to [settled]. */
    fun setStateUnchecked(v: ViewState) {
        state = v
    }

    private fun constrain(v: ViewState): ViewState = if (loose) free(v) else strict(v)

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
        if (contentH + 32f <= height) 16f to 16f else (height - contentH - 16f) to 16f
}
