package com.badnotes.ink.render

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.Layer
import com.badnotes.ink.model.Page

/**
 * Draws one page region in strict layer order:
 *   1. paper (or the PDF, which the tile worker renders straight into the bitmap first)
 *   2. images
 *   3. highlighter layer, composited with MULTIPLY so text/ink underneath stays readable
 *   4. ink layer (pens, pencil, brush)
 * Thread-safe: every thread gets its own CanvasStrokeRenderer.
 */
object PageRenderer {

    private val strokeRenderer = ThreadLocal.withInitial { CanvasStrokeRenderer.create() }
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
    ) {
        canvas.save()
        canvas.concat(pageToPixels)
        val r = scratchRect.get()!!
        r.set(clip.left, clip.top, clip.right, clip.bottom)
        canvas.clipRect(r)

        if (!paperDrawn) drawPaper(canvas, page, clip)

        for (img in page.images) {
            if (!img.bounds.intersects(clip)) continue
            val bmp = img.bitmap ?: continue
            r.set(img.bounds.left, img.bounds.top, img.bounds.right, img.bounds.bottom)
            canvas.drawBitmap(bmp, null, r, imagePaint)
        }

        val items = page.query(clip)
        drawItems(canvas, items, pageToPixels, skipIds, clip)
        canvas.restore()
    }

    /** Highlight layer (multiply) then ink layer. Canvas must already be in page units. */
    fun drawItems(canvas: Canvas, items: List<InkItem>, pageToPixels: Matrix, skipIds: Set<Long>?, clip: Bounds?) {
        val renderer = strokeRenderer.get()!!
        if (items.any { it.layer == Layer.HIGHLIGHT }) {
            val r = scratchRect.get()!!
            if (clip != null) r.set(clip.left, clip.top, clip.right, clip.bottom)
            val saved = if (clip != null) canvas.saveLayer(r, multiply) else canvas.saveLayer(null, multiply)
            for (it in items) {
                if (it.layer == Layer.HIGHLIGHT && (skipIds == null || it.id !in skipIds)) renderer.draw(canvas, it.stroke, pageToPixels)
            }
            canvas.restoreToCount(saved)
        }
        for (it in items) {
            if (it.layer == Layer.INK && (skipIds == null || it.id !in skipIds)) renderer.draw(canvas, it.stroke, pageToPixels)
        }
    }

    /** Draws one stroke on top of existing pixels (tile fast path). */
    fun drawSingle(canvas: Canvas, item: InkItem, pageToPixels: Matrix) {
        canvas.save()
        canvas.concat(pageToPixels)
        if (item.layer == Layer.HIGHLIGHT) {
            val saved = canvas.saveLayer(null, multiply)
            strokeRenderer.get()!!.draw(canvas, item.stroke, pageToPixels)
            canvas.restoreToCount(saved)
        } else {
            strokeRenderer.get()!!.draw(canvas, item.stroke, pageToPixels)
        }
        canvas.restore()
    }

    /** White paper with faint ruling for blank notebook pages. */
    fun drawPaper(canvas: Canvas, page: Page, clip: Bounds) {
        canvas.drawRect(clip.left, clip.top, clip.right, clip.bottom, paper)
        if (page.pdfPageIndex >= 0) return
        var y = RULE_TOP
        while (y < page.height - 24f) {
            if (y >= clip.top - 1f && y <= clip.bottom + 1f) canvas.drawLine(0f, y, page.width, y, rule)
            y += RULE_GAP
        }
        if (MARGIN_X >= clip.left - 1f && MARGIN_X <= clip.right + 1f) {
            canvas.drawLine(MARGIN_X, 0f, MARGIN_X, page.height, marginRule)
        }
    }

    /** Page→pixel matrix helper for tiles. */
    fun tileMatrix(pixelsPerUnit: Float, offsetX: Float, offsetY: Float, out: Matrix): Matrix {
        out.setScale(pixelsPerUnit, pixelsPerUnit)
        out.postTranslate(-offsetX, -offsetY)
        return out
    }
}
