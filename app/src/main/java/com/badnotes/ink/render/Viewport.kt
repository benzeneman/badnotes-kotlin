package com.badnotes.ink.render

import android.graphics.Matrix
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import kotlin.math.abs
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

    /** Remaining scroll room, for fling bounds (same soft bounds as panning). */
    fun scrollRange(): IntArray {
        val s = state
        val contentW = doc.width * s.scale
        val contentH = doc.height * s.scale
        val (minTx, maxTx) = xRange(contentW, s.width)
        val (minTy, maxTy) = yRange(contentH, s.height)
        return intArrayOf(
            min(minTx, s.tx).toInt(), max(maxTx, s.tx).toInt(),
            min(minTy, s.ty).toInt(), max(maxTy, s.ty).toInt(),
        )
    }

    fun setTranslation(tx: Float, ty: Float) {
        state = constrain(state.copy(tx = tx, ty = ty))
    }

    /**
     * True only while a pinch is in progress. Once the pinch really zooms (more than 3%), the
     * page follows the fingers freely (only 15% of the screen must still show it), so the spot
     * under the fingers, even a page corner, stays exactly under them. When the fingers lift the
     * page stays where it is (no glide back), like GoodNotes.
     */
    var loose = false
        set(value) {
            field = value
            if (value) pinchStartScale = state.scale
        }
    private var pinchStartScale = 1f

    /** Page under the middle of the screen (0-based). */
    fun currentPage(): Int {
        val s = state
        val p = doc.pageAt(doc.width / 2f, s.screenToDocY(s.height / 2f)) ?: doc.nearestPage(s.screenToDocY(s.height / 2f))
        return p?.index ?: 0
    }

    fun setState(v: ViewState) {
        state = constrain(v)
    }

    private fun constrain(v: ViewState): ViewState = when {
        loose && abs(v.scale / pinchStartScale - 1f) > 0.03f -> free(v)
        loose || v.scale == state.scale -> soft(v, state)
        else -> strict(v)
    }

    private fun free(v: ViewState): ViewState {
        val contentW = doc.width * v.scale
        val contentH = doc.height * v.scale
        val tx = v.tx.coerceIn(v.width * 0.15f - contentW, v.width * 0.85f)
        val ty = v.ty.coerceIn(v.height * 0.15f - contentH, v.height * 0.85f)
        return v.copy(tx = tx, ty = ty)
    }

    /**
     * Pans and flings: inside the normal bounds ([strict]) anything goes. A page a pinch left
     * outside them is never pulled back (no jump, no snapping); it may only move back towards the
     * bounds, never further out. A narrow page in the centre therefore can't move sideways.
     */
    private fun soft(v: ViewState, old: ViewState): ViewState {
        if (old.width != v.width || old.height != v.height || old.width <= 1) return strict(v)
        val contentW = doc.width * v.scale
        val contentH = doc.height * v.scale
        val (minTx, maxTx) = xRange(contentW, v.width)
        val (minTy, maxTy) = yRange(contentH, v.height)
        val oldTx = old.tx
        val oldTy = old.ty
        val tx = v.tx.coerceIn(min(minTx, oldTx), max(maxTx, oldTx))
        val ty = v.ty.coerceIn(min(minTy, oldTy), max(maxTy, oldTy))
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
