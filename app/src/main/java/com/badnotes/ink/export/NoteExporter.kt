package com.badnotes.ink.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.provider.MediaStore
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.pdf.PdfEngine
import com.badnotes.ink.render.PageRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ceil

/** Draws a whole page for export or a second screen: white, its PDF, its paper (or not), then everything on it. */
object PagePainter {
    private val white = Paint().apply { color = 0xFFFFFFFF.toInt() }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /**
     * [pageToCanvas] maps page units to [canvas]. [pdfBitmap] is the page's PDF already drawn
     * (whole page), or null for none. Without [withPaper] the page is plain white.
     */
    fun draw(canvas: Canvas, page: Page, pageToCanvas: Matrix, pdfBitmap: Bitmap?, withPaper: Boolean) {
        canvas.save()
        canvas.concat(pageToCanvas)
        canvas.drawRect(0f, 0f, page.width, page.height, white)
        if (pdfBitmap != null) canvas.drawBitmap(pdfBitmap, null, RectF(0f, 0f, page.width, page.height), bitmapPaint)
        canvas.restore()
        PageRenderer.draw(canvas, page, pageToCanvas, page.pageBounds, paperDrawn = pdfBitmap != null || !withPaper, ignorePlayback = true)
    }

    /** [page]'s PDF drawn [pxPerUnit] pixels a page unit (at most [maxSide] px a side), or null if it has none. */
    fun pdfBitmap(pdf: PdfEngine?, page: Page, pxPerUnit: Float, maxSide: Int = 3000): Bitmap? {
        if (pdf == null || page.pdfPageIndex < 0) return null
        val k = minOf(pxPerUnit, maxSide / maxOf(page.width, page.height))
        val bmp = Bitmap.createBitmap(ceil(page.width * k).toInt().coerceAtLeast(1), ceil(page.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFFFFFFFF.toInt())
        pdf.render(page, bmp, Matrix().apply { setScale(k, k) })
        return bmp
    }
}

/**
 * Share and Export (BadNotes): a note's pages as a PDF (ink stays vector), as PNG pictures, or
 * the whole note as a BadNotes note file another device can import. Files go to cache/shared,
 * which the FileProvider hands to the share sheet.
 */
class NoteExporter(private val context: Context, private val doc: NoteDocument, private val pdf: PdfEngine?) {
    private val outDir = File(context.cacheDir, "shared").apply { mkdirs() }

    /** The note's title, safe as a file name. */
    val baseName: String
        get() = doc.title.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").trim().take(80).ifEmpty { "Note" }

    /** A PDF of [pages]: one PDF page each, at the page's size; ink and text vector, a PDF under it as a picture. */
    suspend fun pdf(pages: List<Page>, withPaper: Boolean, progress: (Int, Int) -> Unit): File = withContext(Dispatchers.Default) {
        val file = File(outDir, "$baseName.pdf")
        val pd = android.graphics.pdf.PdfDocument()
        try {
            for ((i, page) in pages.withIndex()) {
                progress(i, pages.size)
                val info = android.graphics.pdf.PdfDocument.PageInfo.Builder(
                    ceil(page.width).toInt().coerceAtLeast(1), ceil(page.height).toInt().coerceAtLeast(1), i + 1,
                ).create()
                val p = pd.startPage(info)
                val bmp = PagePainter.pdfBitmap(pdf, page, 2.5f)
                PagePainter.draw(p.canvas, page, Matrix(), bmp, withPaper)
                pd.finishPage(p)
                bmp?.recycle()
            }
            FileOutputStream(file).use { pd.writeTo(it) }
        } finally {
            pd.close()
        }
        file
    }

    /** One PNG a page, twice the page's size (at most 4000 px a side). */
    suspend fun pngs(pages: List<Page>, withPaper: Boolean, progress: (Int, Int) -> Unit): List<File> = withContext(Dispatchers.Default) {
        pages.mapIndexed { i, page ->
            progress(i, pages.size)
            val k = minOf(2f, 4000f / maxOf(page.width, page.height))
            val bmp = Bitmap.createBitmap(ceil(page.width * k).toInt().coerceAtLeast(1), ceil(page.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            val pdfBmp = PagePainter.pdfBitmap(pdf, page, k)
            PagePainter.draw(Canvas(bmp), page, Matrix().apply { setScale(k, k) }, pdfBmp, withPaper)
            pdfBmp?.recycle()
            val name = if (pages.size == 1) "$baseName - page ${page.index + 1}.png" else "$baseName - ${page.index + 1}.png"
            val file = File(outDir, name)
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            file
        }
    }

    /** The whole note (ink, pictures, PDF, recordings) in one file; save the note first. */
    suspend fun noteFile(): File = withContext(Dispatchers.IO) {
        val file = File(outDir, "$baseName.$NOTE_EXT")
        val root = doc.dir.canonicalFile
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            root.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") && it.name != "ocr.json" }.forEach { f ->
                zip.putNextEntry(ZipEntry(f.canonicalFile.relativeTo(root).invariantSeparatorsPath))
                FileInputStream(f).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        file
    }

    /** Copies [files] (PNGs) into the gallery, Pictures/BadNotes. */
    suspend fun saveToGallery(files: List<File>) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        for (f in files) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, f.name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BadNotes")
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("Could not save to the gallery")
            resolver.openOutputStream(uri).use { out -> requireNotNull(out); FileInputStream(f).use { it.copyTo(out) } }
        }
    }

    /** Copies [file] to [uri] (a place picked with the system's Save dialog). */
    suspend fun copyTo(file: File, uri: Uri) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri).use { out -> requireNotNull(out); FileInputStream(file).use { it.copyTo(out) } }
    }

    companion object {
        const val NOTE_EXT = "badnote"
    }
}

/** Prints a PDF already made (Android's print dialog: a printer, or Save as PDF). */
class PdfFilePrintAdapter(private val file: File, private val name: String) : PrintDocumentAdapter() {
    override fun onLayout(
        oldAttributes: PrintAttributes?, newAttributes: PrintAttributes, cancellationSignal: CancellationSignal,
        callback: LayoutResultCallback, extras: Bundle?,
    ) {
        if (cancellationSignal.isCanceled) { callback.onLayoutCancelled(); return }
        callback.onLayoutFinished(
            PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(),
            oldAttributes != newAttributes,
        )
    }

    override fun onWrite(
        pages: Array<out PageRange>, destination: ParcelFileDescriptor, cancellationSignal: CancellationSignal,
        callback: WriteResultCallback,
    ) {
        try {
            FileInputStream(file).use { input -> FileOutputStream(destination.fileDescriptor).use { input.copyTo(it) } }
            if (cancellationSignal.isCanceled) callback.onWriteCancelled() else callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (t: Throwable) {
            callback.onWriteFailed(t.message)
        }
    }
}
