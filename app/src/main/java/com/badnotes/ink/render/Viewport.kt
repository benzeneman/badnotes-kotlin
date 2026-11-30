package com.badnotes.ink.render

import android.graphics.Matrix
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import kotlin.math.max
import kotlin.math.min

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
    val minScale get() = fitScale * 0.35f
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

    /** Remaining scroll room, for fling bounds. */
    fun scrollRange(): IntArray {
        val s = state
        val contentW = doc.width * s.scale
        val contentH = doc.height * s.scale
        // Same freedom as panning: fling may carry the pages until 15% of the screen shows them.
        val minTx = s.width * 0.15f - contentW
        val maxTx = s.width * 0.85f
        val minTy = s.height * 0.15f - contentH
        val maxTy = s.height * 0.85f
        return intArrayOf(minTx.toInt(), maxTx.toInt(), minTy.toInt(), maxTy.toInt())
    }

    fun setTranslation(tx: Float, ty: Float) {
        state = constrain(state.copy(tx = tx, ty = ty))
    }

    /**
     * True during a pinch: the page follows the fingers freely (only 15% of the screen must
     * still show it), so the spot under the fingers stays put even at a page corner.
     * [settled] gives the in-bounds position to animate to when the fingers lift.
     */
    var loose = false

    fun settled(): ViewState = constrain(state)

    /** Page under the middle of the screen (0-based). */
    fun currentPage(): Int {
        val s = state
        val p = doc.pageAt(doc.width / 2f, s.screenToDocY(s.height / 2f)) ?: doc.nearestPage(s.screenToDocY(s.height / 2f))
        return p?.index ?: 0
    }

    fun setState(v: ViewState) {
        state = constrain(v)
    }

    /**
     * Free canvas like GoodNotes: pages stay wherever pan/zoom leaves them (no snapping back to
     * the centre or an edge); only 15% of the screen must keep showing the document.
     */
    private fun constrain(v: ViewState): ViewState {
        val contentW = doc.width * v.scale
        val contentH = doc.height * v.scale
        val tx = v.tx.coerceIn(v.width * 0.15f - contentW, v.width * 0.85f)
        val ty = v.ty.coerceIn(v.height * 0.15f - contentH, v.height * 0.85f)
        return v.copy(tx = tx, ty = ty)
    }

    private fun strict(v: ViewState): ViewState {
        val contentW = doc.width * v.scale
        val contentH = doc.height * v.scale
        // A page narrower than the screen may sit anywhere on it (not forced to the centre),
        // so pinching at a page corner zooms exactly into that corner.
        // A page narrower than the screen may rest anywhere as long as half of it stays visible,
        // so after zooming at a corner it doesn't jump away from where the fingers were.
        val tx = if (contentW + 32f <= v.width) v.tx.coerceIn(16f - contentW * 0.5f, v.width - 16f - contentW * 0.5f)
        else v.tx.coerceIn(v.width - contentW - 16f, 16f)
        val ty = if (contentH + 32f <= v.height) v.ty.coerceIn(16f, max(16f, v.height - contentH - 16f))
        else v.ty.coerceIn(v.height - contentH - 16f, 16f)
        return v.copy(tx = tx, ty = ty)
    }
}
