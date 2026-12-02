package com.badnotes.ink.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.RectF
import android.os.ParcelFileDescriptor
import android.util.LruCache
import io.legere.pdfiumandroid.PdfDocument
import io.legere.pdfiumandroid.PdfPage
import io.legere.pdfiumandroid.PdfiumCore
import java.io.Closeable
import java.io.File

/**
 * PDFium wrapper. PDFium is not re-entrant, so every call goes through one lock; callers are
 * the background tile workers, never the UI thread. Opened pages are kept in a small LRU.
 */
class PdfEngine private constructor(
    private val pfd: ParcelFileDescriptor,
    private val doc: PdfDocument,
) : Closeable {

    private val lock = Any()
    private var closed = false
    private val pages = object : LruCache<Int, PdfPage>(8) {
        override fun entryRemoved(evicted: Boolean, key: Int, oldValue: PdfPage, newValue: PdfPage?) {
            runCatching { oldValue.close() }
        }
    }

    val pageCount: Int = synchronized(lock) { doc.getPageCount() }

    /** Page size in PDF points. */
    fun pageSize(index: Int): Pair<Float, Float> = synchronized(lock) {
        val p = page(index) ?: return@synchronized 595f to 842f
        p.getPageWidthPoint().toFloat() to p.getPageHeightPoint().toFloat()
    }

    /**
     * Renders the part of page [index] selected by [pageToBitmap] into [bitmap].
     * Page units are PDF points, so the matrix is the same one the ink layers use.
     */
    fun render(index: Int, bitmap: Bitmap, pageToBitmap: Matrix) {
        synchronized(lock) {
            if (closed) return
            val p = page(index) ?: return
            p.renderPageBitmap(
                bitmap,
                pageToBitmap,
                RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()),
                renderAnnot = true,
                canvasColor = 0xFFFFFFFF.toInt(),
                pageBackgroundColor = 0xFFFFFFFF.toInt(),
            )
        }
    }

    /** Renders [page]'s PDF page (turned with the page, see [Page.pdfRotation]); [pageToBitmap] maps page units. */
    fun render(page: com.badnotes.ink.model.Page, bitmap: Bitmap, pageToBitmap: Matrix) {
        val r = page.pdfToPage()
        render(page.pdfPageIndex, bitmap, if (r == null) pageToBitmap else Matrix(pageToBitmap).apply { preConcat(r) })
    }

    private fun page(index: Int): PdfPage? {
        pages.get(index)?.let { return it }
        return doc.openPage(index)?.also { pages.put(index, it) }
    }

    override fun close() = synchronized(lock) {
        if (closed) return@synchronized
        closed = true
        pages.evictAll()
        runCatching { doc.close() }
        runCatching { pfd.close() }
        Unit
    }

    companion object {
        private var core: PdfiumCore? = null

        @Synchronized
        private fun core(context: Context): PdfiumCore =
            core ?: PdfiumCore(context.applicationContext).also { core = it }

        /** Opens [file]. Call off the main thread. */
        fun open(context: Context, file: File): PdfEngine {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            return try {
                PdfEngine(pfd, core(context).newDocument(pfd))
            } catch (t: Throwable) {
                pfd.close()
                throw t
            }
        }
    }
}
