package com.badnotes.ink.ui.editor

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.badnotes.ink.BadNotesApp
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.engine.HandwritingRecognizer
import com.badnotes.ink.engine.NoteEditor
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.ImageItem
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.ToolState
import com.badnotes.ink.pdf.PdfEngine
import com.badnotes.ink.render.InkCanvasView
import com.badnotes.ink.render.PageThumbnails
import com.badnotes.ink.render.QualityGovernor
import com.badnotes.ink.render.SceneRenderer
import com.badnotes.ink.render.TileCache
import com.badnotes.ink.render.Viewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Everything one open note needs; built off the UI thread, lives as long as the ViewModel. */
class EditorSession(
    val doc: NoteDocument,
    val pdf: PdfEngine?,
    val tiles: TileCache,
    val editor: NoteEditor,
    val scene: SceneRenderer,
    val viewport: Viewport,
    val quality: QualityGovernor,
) {
    /** The live view (recreated if Compose recreates it). */
    @Volatile var view: InkCanvasView? = null
}

sealed interface EditorUi {
    data object Loading : EditorUi
    data class Ready(val session: EditorSession) : EditorUi
    data class Failed(val message: String) : EditorUi
}

class EditorViewModel(app: Application, private val noteId: String) : AndroidViewModel(app) {

    private val repo = NoteRepository(app)
    private val recognizer = HandwritingRecognizer()

    private val _ui = MutableStateFlow<EditorUi>(EditorUi.Loading)
    val ui: StateFlow<EditorUi> = _ui

    val tools = MutableStateFlow(ToolState())

    private val _recognized = MutableStateFlow<RecognitionState?>(null)
    val recognized: StateFlow<RecognitionState?> = _recognized

    sealed interface RecognitionState {
        data object Working : RecognitionState
        data class Done(val candidates: List<String>) : RecognitionState
        data class Error(val message: String) : RecognitionState
    }

    init {
        viewModelScope.launch {
            try {
                val doc = repo.load(noteId)
                val pdf = withContext(Dispatchers.IO) { doc.pdfFile?.let { PdfEngine.open(app, it) } }
                val quality = QualityGovernor(app)
                lateinit var session: EditorSession
                val maxBytes = (Runtime.getRuntime().maxMemory() / 3).coerceAtMost(384L * 1024 * 1024).toInt()
                val tiles = TileCache(doc, { pdf }, (maxBytes * quality.level.cacheFraction).toInt()) {
                    session.view?.requestScene()
                }
                quality.onLevelChanged = { level -> tiles.resize((maxBytes * level.cacheFraction).toInt()) }
                val editor = NoteEditor(doc, tiles, repo, { pdf }, (app as BadNotesApp).appScope) {
                    session.view?.requestScene()
                }
                val thumbs = PageThumbnails(doc, { pdf }, THUMB_BYTES) { session.view?.requestScene() }
                session = EditorSession(doc, pdf, tiles, editor, SceneRenderer(doc, tiles, quality, thumbs), Viewport(doc), quality)
                _ui.value = EditorUi.Ready(session)
                loadImages(session)
            } catch (t: Throwable) {
                _ui.value = EditorUi.Failed(t.message ?: t.javaClass.simpleName)
            }
        }
    }

    /** Decodes placed images with Coil, downsampled, as software bitmaps (tiles draw them on CPU). */
    private fun loadImages(session: EditorSession) {
        for (page in session.doc.pages) for (img in page.images) {
            viewModelScope.launch { decodeInto(session, page, img) }
        }
    }

    private suspend fun decodeInto(session: EditorSession, page: Page, img: ImageItem) {
        val app = getApplication<Application>()
        val request = ImageRequest.Builder(app)
            .data(File(session.doc.dir, img.fileName))
            .size(2048)
            .allowHardware(false)
            .build()
        val result = SingletonImageLoader.get(app).execute(request)
        if (result is SuccessResult) {
            img.bitmap = result.image.toBitmap()
            session.tiles.invalidate(page, img.bounds)
            session.view?.requestScene()
        }
    }

    /** Places a picked image in the middle of the visible part of the page under the screen centre. */
    fun insertImage(uri: Uri) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        viewModelScope.launch {
            val name = repo.importImage(session.doc, uri)
            val app = getApplication<Application>()
            val result = SingletonImageLoader.get(app).execute(
                ImageRequest.Builder(app).data(File(session.doc.dir, name)).size(2048).allowHardware(false).build(),
            )
            val bmp = (result as? SuccessResult)?.image?.toBitmap() ?: return@launch
            val v = session.viewport.state
            val cx = v.screenToDocX(v.width / 2f)
            val cy = v.screenToDocY(v.height / 2f)
            val page = session.doc.pageAt(cx, cy) ?: session.doc.nearestPage(cy) ?: return@launch
            val w = page.width * 0.6f
            val h = w * bmp.height / bmp.width.coerceAtLeast(1)
            val px = (cx - session.doc.pageLeft(page)).coerceIn(w / 2, page.width - w / 2)
            val py = (cy - page.top).coerceIn(h / 2, (page.height - h / 2).coerceAtLeast(h / 2))
            val item = ImageItem(NoteDocument.nextId(), name, Bounds(px - w / 2, py - h / 2, px + w / 2, py + h / 2))
            item.bitmap = bmp
            session.editor.addImage(page, item)
        }
    }

    fun recognize(items: List<InkItem>) {
        _recognized.value = RecognitionState.Working
        viewModelScope.launch {
            _recognized.value = try {
                val c = recognizer.recognize(items)
                if (c.isEmpty()) RecognitionState.Error("Nothing recognised") else RecognitionState.Done(c)
            } catch (t: Throwable) {
                RecognitionState.Error(t.message ?: "Recognition failed (needs internet once to download the model)")
            }
        }
    }

    fun dismissRecognition() {
        _recognized.value = null
    }

    override fun onCleared() {
        val session = (ui.value as? EditorUi.Ready)?.session
        recognizer.close()
        if (session != null) {
            // Final save on the app scope, then free native/bitmap resources.
            (getApplication<Application>() as BadNotesApp).appScope.launch {
                session.editor.saveNow(force = !File(session.doc.dir, NoteRepository.THUMB).exists())
                session.editor.close()
                session.tiles.close()
                session.scene.thumbs.close()
                session.pdf?.close()
            }
        }
    }

    private companion object {
        /** Page pictures (fill-in while tiles render): ~2.3 MB per PDF page, ~16 pages. */
        const val THUMB_BYTES = 40 * 1024 * 1024
    }

    class Factory(private val app: Application, private val noteId: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = EditorViewModel(app, noteId) as T
    }
}
