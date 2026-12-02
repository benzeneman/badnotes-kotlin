package com.badnotes.ink.export

import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.util.LruCache
import android.view.Display
import android.view.View
import com.badnotes.ink.render.ViewState
import com.badnotes.ink.ui.editor.EditorSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** How the note is shown on a second screen (BadNotes' Go Live). */
enum class PresentMode(val title: String, val description: String) {
    EVERYTHING("Everything Live", "Your audience sees your whole screen, tools and all (screen mirroring)."),
    INK_ONLY("Ink Only", "Just your page and your ink, following where you are. No tools on their screen."),
    WHOLE_PAGE("Full Page Focus", "Always the whole page you're on. No tools, no zooming."),
}

/** The second screens a note can be shown on (a TV, projector or cast screen), if any. */
fun presentationDisplay(context: Context): Display? =
    (context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
        .getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()

/**
 * The note on a second screen, without any tools: what the tablet shows (Ink Only) or the
 * whole page in view (Full Page Focus). Ink appears as each stroke is finished; the laser
 * pointer shows too.
 */
class NotePresentation(
    context: Context,
    display: Display,
    private val session: EditorSession,
    mode: PresentMode,
) : Presentation(context, display) {

    private val view = PresentView(context, session, mode)

    var mode: PresentMode
        get() = view.mode
        set(value) { view.mode = value; view.invalidate() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(view)
    }

    override fun onStart() {
        super.onStart()
        session.view?.onSceneChanged = { view.postInvalidate() }
    }

    override fun onStop() {
        session.view?.onSceneChanged = null
        view.release()
        super.onStop()
    }
}

private class PresentView(context: Context, private val session: EditorSession, var mode: PresentMode) : View(context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** PDF pages drawn for this screen, by page uid and size. */
    private val pdfs = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val rendering = ConcurrentHashMap.newKeySet<String>()

    /** Off the screen: its pictures go (a page being drawn just finishes). */
    fun release() {
        pdfs.evictAll()
    }

    /** Where the note is on this screen. */
    private fun state(): ViewState? {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return null
        val doc = session.doc
        val main = session.viewport.state
        return when (mode) {
            PresentMode.WHOLE_PAGE -> {
                val page = doc.pages.getOrNull(session.viewport.currentPage()) ?: return null
                val k = minOf((w - 48f) / page.width, (h - 48f) / page.height)
                ViewState(k, w / 2f - (doc.pageLeft(page) + page.width / 2f) * k, h / 2f - (page.top + page.height / 2f) * k, w, h)
            }
            else -> {
                // the same part of the note as on the tablet, as big as fits this screen
                val k = main.scale * minOf(w.toFloat() / main.width, h.toFloat() / main.height)
                val cx = main.screenToDocX(main.width / 2f)
                val cy = main.screenToDocY(main.height / 2f)
                ViewState(k, w / 2f - cx * k, h / 2f - cy * k, w, h)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF2B2B2E.toInt())
        val s = state() ?: return
        val doc = session.doc
        val visible = s.visibleDoc()
        for (page in doc.pages) {
            val left = doc.pageLeft(page)
            if (left > visible[2] || left + page.width < visible[0] || page.top > visible[3] || page.top + page.height < visible[1]) continue
            val m = s.pageToScreen(doc, page)
            PagePainter.draw(canvas, page, m, pdfFor(page, s.scale), withPaper = true)
        }
        session.view?.drawLaser(canvas, s)
    }

    /** The page's PDF at this screen's size: drawn in the background the first time (the page shows white meanwhile). */
    private fun pdfFor(page: com.badnotes.ink.model.Page, scale: Float): Bitmap? {
        val pdf = session.pdf ?: return null
        if (page.pdfPageIndex < 0) return null
        // sizes in steps, so a small zoom doesn't draw the page again
        val k = Math.round(scale * 4f).coerceAtLeast(1) / 4f
        val key = "${page.uid}:$k"
        pdfs.get(key)?.let { return it }
        if (rendering.add(key)) scope.launch {
            try {
                PagePainter.pdfBitmap(pdf, page, k)?.let { pdfs.put(key, it) }
                postInvalidate()
            } finally {
                rendering.remove(key)
            }
        }
        // meanwhile any size of it there is
        return pdfs.snapshot().entries.firstOrNull { it.key.startsWith("${page.uid}:") }?.value
    }
}
