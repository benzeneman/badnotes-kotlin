package com.badnotes.ink.ui.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.badnotes.ink.data.NoteRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A notebook's cover as its first page (GoodNotes): the cover design drawn page-sized, with the
 * name on it when "Show notebook name" is on, saved as the cover page's paper.
 */
object CoverPages {
    /** Logical width the design is painted at (about the studio preview), then scaled to the page. */
    private const val LOGICAL_W = 300f

    /** Pixels per page unit of the cover page's picture. */
    private const val PX_PER_UNIT = 2f

    /**
     * Sets note [id]'s cover to [cover] ("" for none) with its name shown or not, and adds,
     * redraws or removes its cover page to match.
     */
    suspend fun apply(context: Context, id: String, cover: String, showName: Boolean) {
        val repo = NoteRepository(context)
        val design = Covers.of(cover)
        val picture = if (design == null) null else withContext(Dispatchers.Default) {
            val (w, h) = repo.firstPageSize(id) ?: (NoteRepository.A4_W.toFloat() to NoteRepository.A4_H.toFloat())
            runCatching { render(design, repo.info(id)?.title.orEmpty(), showName, w, h) }.getOrNull()
        }
        try {
            repo.setCover(id, cover, showName, picture)
        } finally {
            picture?.recycle()
        }
    }

    /** [design] on a [w] × [h] page (page units), with [title] at the bottom left when [showName]. */
    fun render(design: CoverDesign, title: String, showName: Boolean, w: Float, h: Float): Bitmap {
        val bw = (w * PX_PER_UNIT).toInt().coerceAtLeast(1)
        val bh = (h * PX_PER_UNIT).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val k = bw / LOGICAL_W
        val lw = LOGICAL_W
        val lh = bh / k
        c.scale(k, k)
        design.paint(c, lw, lh)
        if (showName && title.isNotEmpty()) drawTitle(c, design, title, lw, lh)
        return bmp
    }

    /** The name as the home cover writes it (CoverTitle): bottom left, a white pill on busy art. */
    private fun drawTitle(c: Canvas, design: CoverDesign, title: String, w: Float, h: Float) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = w * 0.07f
            typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            color = if (design.dark) 0xCCFFFFFF.toInt() else 0xBF1C1C1E.toInt()
        }
        val left = w * 0.136f
        val maxW = (w - left - w * 0.08f).toInt().coerceAtLeast(1)
        val busy = !design.label || design.id in busyCovers
        val padX = if (busy) w * 0.05f else 0f
        val padY = if (busy) w * 0.03f else 0f
        val layout = StaticLayout.Builder.obtain(title, 0, title.length, paint, (maxW - 2 * padX).toInt().coerceAtLeast(1))
            .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        val textW = (0 until layout.lineCount).maxOf { layout.getLineWidth(it) }
        val bottom = h - w * 0.09f
        val top = bottom - layout.height - 2 * padY
        if (busy) {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEBFFFFFF.toInt() }
            val r = w * 0.02f
            c.drawRoundRect(RectF(left, top, left + textW + 2 * padX, bottom), r, r, bg)
        }
        c.save()
        c.translate(left + padX, top + padY)
        layout.draw(c)
        c.restore()
    }
}
