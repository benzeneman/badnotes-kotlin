package com.badnotes.ink.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.os.Process
import android.os.SystemClock
import android.util.LruCache
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.pdf.PdfEngine

/**
 * One small picture of each whole page (PDF + highlighter + ink), the last-resort fill for a
 * tile that isn't rendered yet. Without it a missing tile showed blank paper (on a PDF: the
 * strokes on white, with the PDF picture missing) until the tile landed: the flicker seen when
 * a PDF is opened or zoomed. With it the area looks slightly soft for a moment, then sharpens.
 *
 * Cost control, so drawing, erasing and zooming never get slower:
 *  - one worker thread at the lowest priority;
 *  - nothing is rendered while the pen or eraser is down ([paused]);
 *  - a page that just changed is re-rendered only after it stayed unchanged for [SETTLE_MS];
 *  - bitmaps are small (≤ [THUMB_PX] wide) and the cache has a fixed byte budget.
 *
 * PDF pages also keep a PDF-only copy. While a page's picture is out of date (it was just
 * edited), only that copy is used: an outdated picture could show erased ink again.
 */
class PageThumbnails(
    private val doc: NoteDocument,
    private val pdf: () -> PdfEngine?,
    maxBytes: Int,
    /** Called (worker thread) when a picture is ready, so the scene can redraw. */
    private val onReady: () -> Unit,
) {
    class Thumb(
        /** Page + highlighter + ink, as of [version]. */
        val full: Bitmap,
        /** PDF pages: the PDF alone (never goes out of date). */
        val pdfOnly: Bitmap?,
        val version: Long,
        /** Bitmap pixels per page unit. */
        val ppu: Float,
        /** Drawn for dark mode ([PageRenderer.inverts]). */
        val inv: Boolean = false,
    ) {
        val bytes: Int get() = full.byteCount + (pdfOnly?.byteCount ?: 0)
    }

    private val cache = object : LruCache<Int, Thumb>(maxBytes) {
        override fun sizeOf(key: Int, value: Thumb) = value.bytes
    }

    /** The page's picture, if it was drawn in the page's current light/dark look. */
    operator fun get(page: Page): Thumb? = cache.get(page.uid)?.takeIf { it.inv == PageRenderer.inverts(page) }

    /** Set by the view while the pen or eraser is down: no rendering then. */
    @Volatile var paused = false

    private val lock = Object()
    private val wanted = LinkedHashSet<Int>() // newest request last = rendered first
    private val changedAt = HashMap<Int, Long>() // page → when we first saw its current version
    private val seenVersion = HashMap<Int, Long>()
    @Volatile private var closed = false

    private val worker = Thread({
        Process.setThreadPriority(Process.THREAD_PRIORITY_LOWEST)
        loop()
    }, "bn-thumbs").apply {
        isDaemon = true
        start()
    }

    /**
     * Render thread, every frame, for the pages on (or next to) the screen: asks for a picture
     * if there is none or it is out of date and the page has settled.
     */
    fun want(page: Page) {
        val v = page.version
        val have = get(page)
        if (have != null && have.version == v) return
        val now = SystemClock.uptimeMillis()
        synchronized(lock) {
            if (seenVersion[page.uid] != v) {
                seenVersion[page.uid] = v
                changedAt[page.uid] = now
            }
            // A page with no picture at all gets one right away; an outdated one waits until
            // the edits stop (a picture per eraser batch would only burn CPU).
            if (have != null && now - (changedAt[page.uid] ?: 0L) < SETTLE_MS) return
            wanted.remove(page.uid)
            wanted.add(page.uid)
            while (wanted.size > MAX_WANTED) wanted.remove(wanted.first())
            lock.notifyAll()
        }
    }

    private fun loop() {
        while (!closed) {
            val index: Int
            synchronized(lock) {
                while (!closed && (wanted.isEmpty() || paused)) lock.wait(if (paused) 50L else 0L)
                if (closed) return
                index = wanted.last()
                wanted.remove(index)
            }
            val page = doc.page(index) ?: continue
            try {
                render(page)?.let {
                    cache.put(index, it)
                    onReady()
                }
            } catch (t: Throwable) {
                android.util.Log.w("PageThumbnails", "page $index failed", t)
            }
        }
    }

    private fun render(page: Page): Thumb? {
        val version = page.version
        val ppu = THUMB_PX / maxOf(page.width, page.height)
        val w = (page.width * ppu).toInt().coerceAtLeast(1)
        val h = (page.height * ppu).toInt().coerceAtLeast(1)
        val m = Matrix().apply { setScale(ppu, ppu) }
        var pdfOnly: Bitmap? = null
        if (page.pdfPageIndex >= 0) {
            val engine = pdf() ?: return null
            // The PDF never changes: reuse the old copy when only the ink changed.
            pdfOnly = cache.get(page.uid)?.pdfOnly
            if (pdfOnly == null) {
                pdfOnly = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                engine.render(page, pdfOnly, m)
                pdfOnly.prepareToDraw()
            }
        }
        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(full)
        if (pdfOnly != null) c.drawBitmap(pdfOnly, 0f, 0f, null)
        val inv = PageRenderer.inverts(page)
        PageRenderer.draw(c, page, m, page.pageBounds, paperDrawn = pdfOnly != null, invert = inv)
        full.prepareToDraw()
        return Thumb(full, pdfOnly, version, ppu, inv)
    }

    fun close() {
        closed = true
        synchronized(lock) { lock.notifyAll() }
        cache.evictAll()
    }

    companion object {
        /** Longest side of a picture, in pixels (about a page at 40% zoom on this screen). */
        const val THUMB_PX = 640f
        private const val SETTLE_MS = 600L
        private const val MAX_WANTED = 16
    }
}
