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
import com.badnotes.ink.model.TextItem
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
    val audio: com.badnotes.ink.audio.AudioNotes,
    val playback: com.badnotes.ink.render.PlaybackDriver,
    /** The note's search: its handwriting as read, typed text and PDF text. */
    val search: com.badnotes.ink.search.NoteSearch,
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
    private val indexRequests = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)


    private val _ui = MutableStateFlow<EditorUi>(EditorUi.Loading)
    val ui: StateFlow<EditorUi> = _ui

    val tools = MutableStateFlow(SizePrefs.load(app, ColorPrefs.load(app, LaserPrefs.load(app, ShapePrefs.load(app, LassoPrefs.load(app, EraserPrefs.load(app, ToolState(pens = PenPrefs.load(app), fingerDraws = com.badnotes.ink.data.AppPrefs.fingerDrawing.value))))))))

    /** Tool before the eraser was picked ("Back to last tool after erasing"). */
    private var beforeEraser: com.badnotes.ink.model.Tool? = null

    /** The tool before the Eraser or the Text tool, for tapping it again in the dock. */
    fun backFrom(t: com.badnotes.ink.model.Tool): com.badnotes.ink.model.Tool = when (t) {
        com.badnotes.ink.model.Tool.ERASER -> beforeEraser
        com.badnotes.ink.model.Tool.TEXT -> beforeTextTool
        else -> null
    }?.takeIf { it != t } ?: com.badnotes.ink.model.Tool.FOUNTAIN

    /** An erase gesture ended: back to the previous tool if that option is on. */
    fun eraseFinished() {
        val t = tools.value
        val back = beforeEraser ?: return
        if (t.eraserBack && t.tool == com.badnotes.ink.model.Tool.ERASER) tools.value = t.copy(tool = back)
    }

    /** Called when the user picks another tool (not the Lasso): clears the selection. */
    var onToolPicked: (() -> Unit)? = null

    /** Tool to return to when the selection made by a hold or an insert goes away. */
    private var returnTool: com.badnotes.ink.model.Tool? = null

    /** Palette/menu change. Picking another tool by hand cancels the automatic return. */
    fun setTools(state0: ToolState) {
        // the calligraphy pen is hidden (the user didn't want it); its strokes still draw
        val state = if (state0.tool == com.badnotes.ink.model.Tool.CALLIGRAPHY) state0.copy(tool = com.badnotes.ink.model.Tool.FOUNTAIN) else state0
        val old = tools.value
        // saved a moment after the last change, not on every step of a slider
        if (prefsFrom == null) prefsFrom = old
        prefsJob?.cancel()
        prefsJob = viewModelScope.launch { kotlinx.coroutines.delay(400); savePrefs() }
        if (state.tool == com.badnotes.ink.model.Tool.ERASER && old.tool != com.badnotes.ink.model.Tool.ERASER) beforeEraser = old.tool
        if (state.tool != tools.value.tool) {
            returnTool = null
            // Another tool picked: the selection (shape, picture, text, sticky note...) goes.
            if (state.tool != com.badnotes.ink.model.Tool.LASSO) onToolPicked?.invoke()
            if (state.tool == com.badnotes.ink.model.Tool.TEXT || state.tool == com.badnotes.ink.model.Tool.STICKY) {
                beforeTextTool = tools.value.tool
            }
        }
        tools.value = state
    }

    /** The tools as last saved, while a save waits ([prefsJob]). */
    private var prefsFrom: ToolState? = null
    private var prefsJob: kotlinx.coroutines.Job? = null

    /** Saves the tool settings changed since [prefsFrom]. */
    private fun savePrefs() {
        val old = prefsFrom ?: return
        prefsFrom = null
        val state = tools.value
        val app = getApplication<Application>()
        if (state.pens != old.pens) PenPrefs.save(app, state.pens)
        if (state.erasePen != old.erasePen || state.erasePencil != old.erasePencil || state.eraseHighlighter != old.eraseHighlighter ||
            state.eraseTape != old.eraseTape || state.eraserBack != old.eraserBack
        ) EraserPrefs.save(app, state)
        if (LassoPrefs.changed(state, old)) LassoPrefs.save(app, state)
        if (ShapePrefs.changed(state, old)) ShapePrefs.save(app, state)
        if (LaserPrefs.changed(state, old)) LaserPrefs.save(app, state)
        if (ColorPrefs.changed(state, old)) ColorPrefs.save(app, state)
        if (SizePrefs.changed(state, old)) SizePrefs.save(app, state)
    }

    /** An object got selected by a hold or an insert: switch to the Lasso, remember the pen. */
    fun enterLasso() {
        val t = tools.value
        if (t.tool == com.badnotes.ink.model.Tool.LASSO) return
        returnTool = t.tool
        tools.value = t.copy(tool = com.badnotes.ink.model.Tool.LASSO)
    }

    /**
     * Text being typed: a text box ([original] null for a new one) or a sticky note's text
     * ([sticky] set). Position and width (where lines wrap) in page units.
     */
    data class TextEdit(
        val page: Page,
        val original: TextItem?,
        val x: Float,
        val y: Float,
        val width: Float,
        val text: String,
        val sticky: com.badnotes.ink.model.StickyItem? = null,
    )

    private val _textEdit = MutableStateFlow<TextEdit?>(null)
    val textEdit: StateFlow<TextEdit?> = _textEdit

    /** Tool to go back to after the text box (the one before the Text tool or the edit). */
    private var textReturn: com.badnotes.ink.model.Tool? = null

    /** The box was started with the text tool (not by editing one under the lasso). */
    private var textFromTool = false
    private var beforeTextTool: com.badnotes.ink.model.Tool? = null

    /**
     * Opens the text field for [item] (existing box) or a new box at (x, y) on [page]. The Text
     * tool is active while typing, so the palette sets its colour and size.
     */
    fun startText(page: Page, target: com.badnotes.ink.model.PageObject?, x: Float, y: Float) {
        // a folded note opens with its Expand button, not by typing
        if (target is com.badnotes.ink.model.StickyItem && target.collapsed) return
        if (target is com.badnotes.ink.model.StickyItem) return startSticky(page, target)
        val item = target as? TextItem
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        if (_textEdit.value != null) finishText()
        val t = tools.value
        val now = t.tool
        textFromTool = now == com.badnotes.ink.model.Tool.TEXT
        textReturn = when {
            now == com.badnotes.ink.model.Tool.TEXT -> beforeTextTool ?: com.badnotes.ink.model.Tool.FOUNTAIN
            now == com.badnotes.ink.model.Tool.LASSO && returnTool != null -> returnTool
            else -> now
        }
        returnTool = null
        var next = t.copy(tool = com.badnotes.ink.model.Tool.TEXT)
        if (item != null) next = next.withColor(item.color)
        // The box's own size as is: a box scaled with its handles can be outside the slider's range.
        if (item != null) next = next.copy(sizes = next.sizes + (com.badnotes.ink.model.Tool.TEXT to item.size))
        // the bar shows the box's own format, and changes it
        if (item != null) next = next.copy(textFormat = item.format)
        tools.value = next
        if (item != null) session.editor.beginTextEdit(page, item)
        // New box: text may run to the page's right margin before it wraps; the box hugs the text.
        val width = item?.wrapWidth ?: (page.width - x - 24f).coerceAtLeast(TextItem.MIN_WIDTH * 3)
        _textEdit.value = TextEdit(page, item, item?.box?.left ?: x, item?.box?.top ?: y, width, item?.text ?: "")
        logTyping()
    }

    /** Types into [note]: the note stays on the page, the field covers it while typing. */
    private fun startSticky(page: Page, note: com.badnotes.ink.model.StickyItem) {
        if (_textEdit.value != null) finishText()
        val w = note.box.width
        val left = com.badnotes.ink.model.StickyItem.insetLeft(w, note.style)
        val top = com.badnotes.ink.model.StickyItem.insetTop(w, note.style)
        _textEdit.value = TextEdit(page, null, note.box.left + left, note.box.top + top, com.badnotes.ink.model.StickyItem.textWidth(w, note.style), note.text, note)
        logTyping()
    }

    /**
     * Sticky tool tap: a new note (tool's colour and size) centred at (x, y), selected under the
     * Lasso (back to the tool before the Sticky tool once deselected). No keyboard: write on it
     * with a pen, or tap it to type.
     */
    fun placeSticky(page: Page, x: Float, y: Float) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        val t = tools.value
        val side = t.sizeOf(com.badnotes.ink.model.Tool.STICKY).coerceAtMost(minOf(page.width, page.height) - 16f)
        val l = (x - side / 2).coerceIn(8f, page.width - side - 8f)
        val tp = (y - side / 2).coerceIn(8f, page.height - side - 8f)
        val note = com.badnotes.ink.model.StickyItem(NoteDocument.nextId(), t.color, "", com.badnotes.ink.model.Bounds(l, tp, l + side, tp + side), style = t.stickyStyle)
        session.editor.addObject(page, note)
        val back = beforeTextTool ?: com.badnotes.ink.model.Tool.FOUNTAIN
        tools.value = t.copy(tool = com.badnotes.ink.model.Tool.LASSO)
        returnTool = back
    }

    /**
     * A shape drawn with the Shape tool goes on the page selected (to move, turn or restyle it);
     * the Shape tool stays, so the next drag elsewhere draws the next shape.
     */
    fun placeShape(page: Page, shape: com.badnotes.ink.model.ShapeItem) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        val id = NoteDocument.nextId()
        session.editor.addObject(page, shape.duplicate(id, id, shape.box))
        // The Shape tool stays: the next drag draws the next shape (the new one stays selected
        // until then, to move or resize it), like GoodNotes.
    }

    /** The text box's side handle: lines wrap at [width] (page units), kept on the page. */
    fun setTextWidth(width: Float) {
        val te = _textEdit.value ?: return
        if (te.sticky != null) return
        val max = (te.page.width - te.x).coerceAtLeast(TextItem.MIN_WIDTH)
        _textEdit.value = te.copy(width = width.coerceIn(TextItem.MIN_WIDTH, max))
        logTyping()
    }

    fun updateText(text: String) {
        _textEdit.value = _textEdit.value?.copy(text = text)
        logTyping()
    }

    /** Recording: the text as typed so far shows in playback where it is typed (nothing otherwise). */
    private fun logTyping() {
        val te = _textEdit.value ?: return
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        if (session.editor.log == null) return
        val shown = te.sticky?.withText(te.text.trimEnd()) ?: if (te.text.isBlank()) null else {
            val t = tools.value
            TextItem.of(
                te.original?.id ?: Long.MAX_VALUE / 2, te.text.trimEnd(),
                t.sizeOf(com.badnotes.ink.model.Tool.TEXT), t.color, te.x, te.y, te.width,
                te.original?.z ?: Long.MAX_VALUE / 2, false, te.original?.rotation ?: 0f, t.textFormat,
            )
        }
        session.editor.logLive(te.page.uid, emptyList(), listOfNotNull(shown))
    }

    /** Puts the typed text on the page (selected, under the Lasso), or nothing if it is empty. */
    fun finishText() {
        val te = _textEdit.value ?: return
        _textEdit.value = null
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        te.sticky?.let { note ->
            // The note keeps its tool state; it grows to fit the text.
            session.editor.endTextEdit(te.page, note, note.withText(te.text.trimEnd()))
            session.editor.logLiveEnd(te.page.uid)
            return
        }
        val t = tools.value
        val new = if (te.text.isBlank()) null else TextItem.of(
            te.original?.id ?: NoteDocument.nextId(), te.text.trimEnd(),
            t.sizeOf(com.badnotes.ink.model.Tool.TEXT), t.color, te.x, te.y, te.width,
            te.original?.z ?: NoteDocument.nextId(), te.original?.locked ?: false, te.original?.rotation ?: 0f, t.textFormat,
        )
        session.editor.endTextEdit(te.page, te.original, new)
        session.editor.logLiveEnd(te.page.uid)
        val back = textReturn ?: com.badnotes.ink.model.Tool.FOUNTAIN
        if (t.pinText && textFromTool) {
            // pinned: the text tool stays, ready for the next box
            tools.value = t.copy(tool = com.badnotes.ink.model.Tool.TEXT)
            return
        }
        textReturn = null
        if (new != null) {
            returnTool = back
            tools.value = t.copy(tool = com.badnotes.ink.model.Tool.LASSO)
        } else {
            tools.value = t.copy(tool = back)
        }
    }

    /** The pen went off a held object's selection: straight back to the tool from before (or null). */
    fun leaveHeldLasso(): com.badnotes.ink.model.Tool? {
        val r = returnTool ?: return null
        if (tools.value.tool != com.badnotes.ink.model.Tool.LASSO) return null
        returnTool = null
        tools.value = tools.value.copy(tool = r)
        return r
    }

    /** Selection cleared: back to the tool used before [enterLasso]. */
    fun selectionCleared() {
        val r = returnTool ?: return
        returnTool = null
        if (tools.value.tool == com.badnotes.ink.model.Tool.LASSO) tools.value = tools.value.copy(tool = r)
    }


    /** Cloud sync leaves this note alone while it is open here (closed once, after the final save). */
    private val syncOpen = java.util.concurrent.atomic.AtomicBoolean(true)

    private fun closeForSync() {
        if (syncOpen.getAndSet(false)) {
            com.badnotes.ink.sync.OpenNotes.close(noteId)
            com.badnotes.ink.sync.CloudSync.noteClosed(getApplication())
        }
    }

    init {
        com.badnotes.ink.data.Recents.opened(app, noteId)
        com.badnotes.ink.sync.OpenNotes.open(noteId)
        viewModelScope.launch {
            try {
                // a sync swapping this note's files in finishes first
                com.badnotes.ink.sync.OpenNotes.awaitStable(noteId)
                val doc = repo.load(noteId)
                val pdf = withContext(Dispatchers.IO) {
                    // Paper pictures (a cover page) of the page it opens on and its neighbours are
                    // decoded here, off the screen's threads, so the first frame already has them.
                    val start = com.badnotes.ink.data.LastPages.get(app, noteId)
                    for (i in intArrayOf(start, start + 1, start - 1)) {
                        doc.pages.getOrNull(i)?.paper?.image?.let { runCatching { com.badnotes.ink.render.PaperImages.get(it) } }
                    }
                    doc.pdfFile?.let { PdfEngine.open(app, it) }
                }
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
                val scene = SceneRenderer(doc, tiles, quality, thumbs)
                val audio = com.badnotes.ink.audio.AudioNotes(app, doc.dir)
                val search = com.badnotes.ink.search.NoteSearch(doc, pdf, com.badnotes.ink.search.HandwritingIndex(app, doc.dir))
                session = EditorSession(doc, pdf, tiles, editor, scene, Viewport(doc), quality, audio, com.badnotes.ink.render.PlaybackDriver(editor, scene), search)
                // The handwriting is read for search after each save, a moment after writing stops.
                editor.onSaved = {
                    indexRequests.trySend(Unit)
                    // (cloud sync hears of the save from NoteRepository.save)
                    // BadNotes: a version is kept when the newest one is 2 hours old (saves while writing)
                    val now = System.currentTimeMillis()
                    val last = lastKeptVersion
                    if (last != null && now - last >= 2 * 3600_000L) {
                        lastKeptVersion = now
                        (app as BadNotesApp).appScope.launch { com.badnotes.ink.data.NoteVersions.keep(app, noteId) }
                    }
                }
                launch {
                    // none yet: long ago, so the first save keeps one
                    lastKeptVersion = com.badnotes.ink.data.NoteVersions.list(app, noteId).firstOrNull()?.time ?: 0L
                }
                launchIndexer(session)
                audio.logHooks = logHooks(doc, editor)
                audio.onCompleted = {
                    session.playback.end()
                    session.scene.playbackActive = false
                    session.view?.requestScene()
                }
                audio.onChanged = { session.view?.requestScene() }
                _ui.value = EditorUi.Ready(session)
                loadImages(session)
            } catch (t: Throwable) {
                _ui.value = EditorUi.Failed(t.message ?: t.javaClass.simpleName)
            }
        }
    }

    /** Reads changed pages' handwriting for search: once on opening, then after saves. Never while the pen is down. */
    private fun launchIndexer(session: EditorSession) {
        viewModelScope.launch(Dispatchers.Default) {
            val index = session.search.index
            index.load()
            kotlinx.coroutines.delay(2000)
            index.update(session.doc.pages) { session.view?.penDown == true }
            while (true) {
                indexRequests.receive()
                kotlinx.coroutines.delay(1000)
                indexRequests.tryReceive() // asked again meanwhile: one read covers both
                index.update(session.doc.pages) { session.view?.penDown == true }
            }
        }
    }

    /** Reads the handwriting that changed (or all of it, in new languages) for search, soon. */
    fun indexHandwriting() {
        indexRequests.trySend(Unit)
    }

    /** Decodes placed images with Coil, downsampled, as software bitmaps (tiles draw them on CPU). */
    private fun loadImages(session: EditorSession) {
        for (page in session.doc.pages) for (img in page.objects.filterIsInstance<ImageItem>()) {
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
            // The image may have moved meanwhile (copies share the bitmap): refresh where it is now.
            val now = page.objects.firstOrNull { it.id == img.id } ?: img
            session.tiles.invalidate(page, now.bounds)
            session.view?.requestScene()
        }
    }

    /** Places a picked image, about half the page in size, in the middle of the visible part of the page under the screen centre. */
    fun insertImage(uri: Uri) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        viewModelScope.launch {
            val name = repo.importImage(session.doc, uri)
            val app = getApplication<Application>()
            val result = SingletonImageLoader.get(app).execute(
                ImageRequest.Builder(app).data(File(session.doc.dir, name)).size(2048).allowHardware(false).build(),
            )
            val bmp = (result as? SuccessResult)?.image?.toBitmap() ?: return@launch
            // about half the page: half its width, or half its height for a tall picture
            val aspect = bmp.height.toFloat() / bmp.width.coerceAtLeast(1)
            place(session, widthOf = { minOf(it.width * 0.5f, it.height * 0.5f / aspect.coerceAtLeast(0.01f)) }, aspect = aspect) { b ->
                ImageItem(NoteDocument.nextId(), name, b).also { it.bitmap = bmp }
            }
        }
    }

    /**
     * Puts a new object in the middle of the view (on the page under the screen centre), sized
     * [widthOf] the page and [aspect] (height / width) tall. Insert is one-shot (like GoodNotes):
     * it is selected under the Lasso, ready to move or resize.
     */
    private fun place(session: EditorSession, widthOf: (Page) -> Float, aspect: Float, make: (Bounds) -> com.badnotes.ink.model.PageObject) {
        val v = session.viewport.state
        val cx = v.screenToDocX(v.width / 2f)
        val cy = v.screenToDocY(v.height / 2f)
        val page = session.doc.pageAt(cx, cy) ?: session.doc.nearestPage(cy) ?: return
        val w = widthOf(page)
        val h = w * aspect
        val px = (cx - session.doc.pageLeft(page)).coerceIn(w / 2, page.width - w / 2)
        val py = (cy - page.top).coerceIn(h / 2, (page.height - h / 2).coerceAtLeast(h / 2))
        session.editor.addObject(page, make(Bounds(px - w / 2, py - h / 2, px + w / 2, py + h / 2)))
        enterLasso()
    }

    // ---- stickers ----

    private val _myStickers = MutableStateFlow<List<File>>(emptyList())
    val myStickers: StateFlow<List<File>> = _myStickers

    fun loadMyStickers() {
        viewModelScope.launch { _myStickers.value = repo.myStickers() }
    }

    /** Built-in vector sticker, about 1/6 of the page wide (labels and tape a bit wider). */
    fun insertSticker(name: String) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        val s = com.badnotes.ink.render.Stickers[name] ?: return
        place(session, widthOf = { it.width * s.w / 600f }, aspect = s.h / s.w) { b ->
            com.badnotes.ink.model.StickerItem(NoteDocument.nextId(), name, b)
        }
    }

    fun addMySticker(uri: Uri) {
        viewModelScope.launch {
            runCatching { repo.addSticker(uri) }
            _myStickers.value = repo.myStickers()
        }
    }

    fun removeMySticker(file: File) {
        viewModelScope.launch {
            repo.removeSticker(file)
            _myStickers.value = repo.myStickers()
        }
    }

    /** One of "My stickers": copied into the note, placed like a picture but see-through. */
    fun insertMySticker(file: File) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        viewModelScope.launch {
            val name = repo.stickerIntoNote(session.doc, file)
            val app = getApplication<Application>()
            val result = SingletonImageLoader.get(app).execute(
                ImageRequest.Builder(app).data(File(session.doc.dir, name)).size(1024).allowHardware(false).build(),
            )
            val bmp = (result as? SuccessResult)?.image?.toBitmap() ?: return@launch
            place(session, widthOf = { it.width / 4f }, aspect = bmp.height.toFloat() / bmp.width.coerceAtLeast(1)) { b ->
                ImageItem(NoteDocument.nextId(), name, b, sticker = true).also { it.bitmap = bmp }
            }
        }
    }

    /**
     * Renders [area] of [page] (page units) as it looks (PDF, objects, ink) into a PNG in the
     * cache's shared folder, for the share sheet. About 3 pixels per point, at most 4096 wide.
     */
    suspend fun renderRegion(page: Page, area: Bounds): File? = withContext(Dispatchers.Default) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return@withContext null
        val a = Bounds(
            area.left.coerceAtLeast(0f), area.top.coerceAtLeast(0f),
            area.right.coerceAtMost(page.width), area.bottom.coerceAtMost(page.height),
        )
        if (a.isEmpty) return@withContext null
        val scale = minOf(3f, 4096f / maxOf(a.width, a.height))
        val w = (a.width * scale).toInt().coerceAtLeast(1)
        val h = (a.height * scale).toInt().coerceAtLeast(1)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val m = android.graphics.Matrix().apply { setScale(scale, scale); postTranslate(-a.left * scale, -a.top * scale) }
        var pdfDrawn = false
        if (page.pdfPageIndex >= 0) {
            session.pdf?.let { it.render(page, bmp, m); pdfDrawn = true }
        }
        com.badnotes.ink.render.PageRenderer.draw(android.graphics.Canvas(bmp), page, m, a, paperDrawn = pdfDrawn)
        val dir = File(getApplication<Application>().cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "badnotes_${System.currentTimeMillis()}.png")
        withContext(Dispatchers.IO) { f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } }
        bmp.recycle()
        f
    }

    /**
     * A screenshot of [area] of [page] (lasso Screenshot card): cut to the lasso [outline] if
     * given, with the page's paper (lines, PDF) or without it (just what is on the page, the rest
     * see-through). Null if the area is off the page.
     */
    suspend fun renderShot(page: Page, area: Bounds, outline: FloatArray?, withPaper: Boolean): android.graphics.Bitmap? =
        withContext(Dispatchers.Default) {
            val session = (ui.value as? EditorUi.Ready)?.session ?: return@withContext null
            val a = Bounds(
                area.left.coerceAtLeast(0f), area.top.coerceAtLeast(0f),
                area.right.coerceAtMost(page.width), area.bottom.coerceAtMost(page.height),
            )
            if (a.isEmpty) return@withContext null
            val scale = minOf(3f, 3000f / maxOf(a.width, a.height))
            val w = (a.width * scale).toInt().coerceAtLeast(1)
            val h = (a.height * scale).toInt().coerceAtLeast(1)
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val m = android.graphics.Matrix().apply { setScale(scale, scale); postTranslate(-a.left * scale, -a.top * scale) }
            val canvas = android.graphics.Canvas(bmp)
            if (outline != null && outline.size >= 6) {
                val path = android.graphics.Path()
                path.moveTo(outline[0], outline[1])
                for (i in 1 until outline.size / 2) path.lineTo(outline[2 * i], outline[2 * i + 1])
                path.close()
                path.transform(m)
                canvas.clipPath(path)
            }
            var paperDone = !withPaper
            if (withPaper && page.pdfPageIndex >= 0) {
                session.pdf?.let { pdf ->
                    // The PDF renders into a bitmap of its own; drawn through the lasso cut.
                    val pdfBmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                    pdf.render(page, pdfBmp, m)
                    canvas.drawBitmap(pdfBmp, 0f, 0f, null)
                    pdfBmp.recycle()
                    paperDone = true
                }
            }
            com.badnotes.ink.render.PageRenderer.draw(canvas, page, m, a, paperDrawn = paperDone)
            bmp
        }

    /**
     * BadNotes' Take Screenshot: what is on screen inside [frame] (canvas pixels), drawn again at
     * [quality] times the screen's sharpness (at most 4096 px a side), on the desk colour.
     */
    suspend fun renderScreen(st: com.badnotes.ink.render.ViewState, frame: android.graphics.RectF, quality: Float, desk: Int): android.graphics.Bitmap? =
        withContext(Dispatchers.Default) {
            val session = (ui.value as? EditorUi.Ready)?.session ?: return@withContext null
            if (frame.width() < 1f || frame.height() < 1f) return@withContext null
            val q = minOf(quality, 4096f / maxOf(frame.width(), frame.height()))
            val w = (frame.width() * q).toInt().coerceAtLeast(1)
            val h = (frame.height() * q).toInt().coerceAtLeast(1)
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            canvas.drawColor(desk)
            for (page in session.doc.pages) {
                val m = st.pageToScreen(session.doc, page)
                m.postTranslate(-frame.left, -frame.top)
                m.postScale(q, q)
                // The part of the page in the frame, in page units.
                val inv = android.graphics.Matrix()
                if (!m.invert(inv)) continue
                val r = android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat())
                inv.mapRect(r)
                val a = Bounds(
                    r.left.coerceAtLeast(0f), r.top.coerceAtLeast(0f),
                    r.right.coerceAtMost(page.width), r.bottom.coerceAtMost(page.height),
                )
                if (a.isEmpty || a.right <= a.left || a.bottom <= a.top) continue
                var paperDone = false
                if (page.pdfPageIndex >= 0) {
                    session.pdf?.let { pdf ->
                        val pdfBmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                        pdf.render(page, pdfBmp, m)
                        canvas.save()
                        val pr = android.graphics.RectF(0f, 0f, page.width, page.height)
                        m.mapRect(pr)
                        canvas.clipRect(pr)
                        canvas.drawBitmap(pdfBmp, 0f, 0f, null)
                        canvas.restore()
                        pdfBmp.recycle()
                        paperDone = true
                    }
                }
                com.badnotes.ink.render.PageRenderer.draw(canvas, page, m, a, paperDrawn = paperDone)
            }
            bmp
        }

    /** Writes [bmp] as a PNG to the shared cache folder (for the share sheet). */
    suspend fun sharePng(bmp: android.graphics.Bitmap): File = withContext(Dispatchers.IO) {
        val dir = File(getApplication<Application>().cacheDir, "shared").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "badnotes_${System.currentTimeMillis()}.png")
        f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        f
    }

    /** Saves [bmp] to the gallery (Pictures/BadNotes). True if it worked. */
    suspend fun saveToGallery(bmp: android.graphics.Bitmap): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = getApplication<Application>().contentResolver
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "badnotes_${System.currentTimeMillis()}.png")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BadNotes")
            }
            val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
            resolver.openOutputStream(uri)?.use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) } != null
        }.getOrDefault(false)
    }

    /**
     * "Copy" in the screenshot card: the picture goes to the app clipboard, to Paste on any page
     * as a picture, [area] page units in size.
     */
    suspend fun copyShot(bmp: android.graphics.Bitmap, area: Bounds) = withContext(Dispatchers.IO) {
        val dir = File(getApplication<Application>().cacheDir, "clip").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val name = "shot_${System.currentTimeMillis()}.png"
        File(dir, name).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val b = Bounds(0f, 0f, area.width, area.height)
        val img = ImageItem(NoteDocument.nextId(), name, b).also { it.bitmap = bmp.copy(android.graphics.Bitmap.Config.ARGB_8888, false) }
        com.badnotes.ink.engine.Clipboard.put(emptyList(), listOf(img), b, dir)
    }

    /**
     * Lasso "Copy as Text" / "Convert to Text": the best reading of [items], or null when nothing
     * was read. Throws when the recogniser can't run (its model needs internet once).
     */
    suspend fun recognizeText(items: List<InkItem>): String? =
        recognizer.recognize(items).firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    // ---- recordings ----

    val playbackMode = MutableStateFlow(RecordingPrefs.mode(app))

    fun setPlaybackMode(mode: com.badnotes.ink.audio.PlaybackMode) {
        // Real-time reveal and Spotlight are BadNotes Pro
        if (mode != com.badnotes.ink.audio.PlaybackMode.STATIC && !com.badnotes.ink.pro.Pro.require(com.badnotes.ink.pro.ProFeature.PLAYBACK)) return
        RecordingPrefs.saveMode(getApplication(), mode)
        playbackMode.value = mode
        // Playing: the ink switches to the new way at once.
        if ((ui.value as? EditorUi.Ready)?.session?.audio?.player?.value != null) showInk()
    }

    fun startRecording(choice: RecordingPrefs.Choice, projectionCode: Int = 0, projectionData: android.content.Intent? = null) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        session.audio.startRecording(choice.audio, choice.mic, choice.device, projectionCode, projectionData)
    }

    fun stopRecording() {
        (ui.value as? EditorUi.Ready)?.session?.audio?.stopRecording()
    }

    fun play(index: Int) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        session.audio.play(index)
        showInk(0L)
    }

    /** Plays the recording the selected strokes were written in, from just before them. */
    fun playFrom(items: List<InkItem>): Boolean {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return false
        val (i, from) = session.audio.whereWritten(items) ?: return false
        session.audio.play(i, from)
        showInk(from)
        return true
    }

    fun stopPlaying() {
        (ui.value as? EditorUi.Ready)?.session?.audio?.stopPlayback()
    }

    /** True if some of [items] were written during a recording. */
    fun recorded(items: List<InkItem>): Boolean {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return false
        val recs = session.audio.recordings.value
        return items.any { item -> recs.any { it.contains(item) } }
    }

    // Logs of recordings made or read in this session (by file name), so playing doesn't read
    // them again. Read on the first play of each.
    private val logs = java.util.concurrent.ConcurrentHashMap<String, com.badnotes.ink.model.EditLog>()

    /** The editor logs the note's changes while a recording runs; saved next to its sound. */
    private fun logHooks(doc: NoteDocument, editor: NoteEditor) = object : com.badnotes.ink.audio.AudioNotes.LogHooks {
        override fun begin() = editor.startLog()

        override fun end(fileName: String) {
            val log = editor.stopLog() ?: return
            logs[fileName] = log
            // On the app scope: a recording stopped by closing the note is still saved.
            (getApplication<Application>() as BadNotesApp).appScope.launch(Dispatchers.IO) {
                try {
                    com.badnotes.ink.data.EditLogFile.write(log, File(doc.dir, fileName), repo)
                } catch (t: Throwable) {
                    android.util.Log.e("Recording", "log not saved", t)
                }
            }
        }

        override fun cancel() {
            editor.stopLog()
        }
    }

    /** Which loaded recording the ink playback is for, so a late load doesn't start an old one. */
    private var inkFor: com.badnotes.ink.audio.Recording? = null

    /**
     * The ink follows the recording loaded, the chosen way (none for Static), from [atMs] (or
     * where it is now). The recording's log is read first if needed (a moment, off the main
     * thread); the sound already plays meanwhile.
     */
    private fun showInk(atMs: Long? = null) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        val rec = session.audio.current
        session.playback.end()
        session.scene.playbackActive = false
        inkFor = rec
        // Real-time reveal and Spotlight are BadNotes Pro: static for free users
        val mode = if (com.badnotes.ink.pro.Pro.has) playbackMode.value else com.badnotes.ink.audio.PlaybackMode.STATIC
        if (rec == null || mode == com.badnotes.ink.audio.PlaybackMode.STATIC) {
            session.view?.requestScene()
            return
        }
        viewModelScope.launch {
            val timelines = timelinesFor(session, rec)
            // Still the same recording, still playing, same mode?
            if (inkFor !== rec || session.audio.current !== rec || playbackMode.value != mode || !com.badnotes.ink.pro.Pro.has) return@launch
            // Where the sound is now (reading the log took a moment); a fresh seek reads as its target.
            val at = session.audio.positionMs() ?: atMs ?: 0L
            session.playback.begin(timelines, mode == com.badnotes.ink.audio.PlaybackMode.SPOTLIGHT, at)
            session.scene.playbackActive = true
            session.view?.requestScene()
        }
    }

    /** Each page [rec] changed, with its changes; from its log, or (older recordings) stroke times. */
    private suspend fun timelinesFor(session: EditorSession, rec: com.badnotes.ink.audio.Recording): List<com.badnotes.ink.render.PageTimeline> {
        val doc = session.doc
        if (rec.log.isNotEmpty()) {
            val log = logs[rec.log] ?: withContext(Dispatchers.Default) {
                val file = File(doc.dir, rec.log)
                if (!file.exists()) null
                else try {
                    com.badnotes.ink.data.EditLogFile.read(file, doc, repo).also { l ->
                        logs[rec.log] = l
                        imagesOf(session, l)
                    }
                } catch (t: Throwable) {
                    android.util.Log.e("Recording", "log not read", t)
                    null
                }
            }
            if (log != null) return com.badnotes.ink.render.PageTimeline.fromLog(doc, log, rec.startedAt)
        }
        return com.badnotes.ink.render.PageTimeline.fromStrokeTimes(doc, rec.startedAt, rec.endAt)
    }

    /**
     * Pictures in a log read from disk that the note no longer shows the same way: they share the
     * note's decoded picture of the same file, or are decoded now.
     */
    private fun imagesOf(session: EditorSession, log: com.badnotes.ink.model.EditLog) {
        val byFile = HashMap<String, ImageItem>()
        for (p in session.doc.pages) for (o in p.objects) if (o is ImageItem) byFile.putIfAbsent(o.fileName, o)
        val all = log.snapshot.values.flatMap { it.objects } + log.events.flatMap { it.objAdded + it.objRemoved }
        for (img in all.filterIsInstance<ImageItem>()) {
            if (img.bitmap != null) continue
            val same = byFile[img.fileName]
            if (same != null && same.holder !== img.holder) {
                img.bitmap = same.bitmap
                if (img.bitmap != null) continue
            }
            viewModelScope.launch {
                val app = getApplication<Application>()
                val result = SingletonImageLoader.get(app).execute(
                    ImageRequest.Builder(app).data(File(session.doc.dir, img.fileName)).size(2048).allowHardware(false).build(),
                )
                if (result is SuccessResult) {
                    img.bitmap = result.image.toBitmap()
                    // Redrawn where a playing page shows it.
                    for (p in session.doc.pages) if (p.playback != null) session.tiles.invalidate(p, img.bounds)
                    session.view?.requestScene()
                }
            }
        }
    }

    /** "Change template": the page at [pageIndex], or every page, gets [choice]'s paper. */
    fun changeTemplate(choice: TemplateChoice, pageIndex: Int) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        viewModelScope.launch {
            var paper = choice.paper
            paper.image?.let { src ->
                val local = withContext(Dispatchers.IO) { runCatching { repo.copyTemplateInto(session.doc.dir, File(src)) }.getOrNull() }
                paper = if (local != null) paper.copy(image = local) else return@launch
            }
            val pages = if (choice.allPages) session.doc.pages else listOfNotNull(session.doc.pages.getOrNull(pageIndex))
            session.editor.changePaper(pages, paper)
        }
    }

    /**
     * Add Page with the picture(s) at [uri] (an image, a photo, a scan or a PDF) as their paper, at
     * [at], each page as wide as [like] and the picture's shape. Returns an error message, or null.
     */
    suspend fun addPicturePages(uri: Uri, at: Int, like: Page?, onAdded: (Page) -> Unit): String? {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return null
        val pics = runCatching { repo.pagePictures(session.doc.dir, uri) }.getOrElse { return "Could not add this: ${it.message}" }
        if (pics.isEmpty()) return "Nothing to add"
        val w = like?.width ?: NoteRepository.A4_W.toFloat()
        val pages = pics.map { p ->
            com.badnotes.ink.engine.NoteEditor.NewPage(
                com.badnotes.ink.model.Paper(com.badnotes.ink.model.PaperPattern.PLAIN, image = p.path),
                w, w * p.height / p.width.coerceAtLeast(1),
            )
        }
        session.editor.addPages(at, like, pages, onAdded)
        return null
    }

    /** Add Page with the paper picked in "More from Templates" (a picture template is copied into the note first). */
    fun addTemplatePage(paper: com.badnotes.ink.model.Paper, at: Int, like: Page?, onAdded: (Page) -> Unit) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        viewModelScope.launch {
            var p = paper
            p.image?.let { src ->
                val local = withContext(Dispatchers.IO) { runCatching { repo.copyTemplateInto(session.doc.dir, File(src)) }.getOrNull() }
                p = if (local != null) p.copy(image = local) else return@launch
            }
            session.editor.addPages(at, like, listOf(com.badnotes.ink.engine.NoteEditor.NewPage(p)), onAdded)
        }
    }

    /** "Save this page" as a picture template: the page as it looks, paper included. */
    suspend fun savePageAsTemplate(pageIndex: Int, name: String, withInk: Boolean = true): File? = withContext(Dispatchers.Default) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return@withContext null
        val page = session.doc.pages.getOrNull(pageIndex) ?: return@withContext null
        runCatching {
            val scale = 1600f / maxOf(page.width, page.height)
            val bmp = android.graphics.Bitmap.createBitmap(
                (page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1),
                android.graphics.Bitmap.Config.ARGB_8888,
            )
            val m = android.graphics.Matrix().apply { setScale(scale, scale) }
            var paperDrawn = false
            val pdf = session.pdf
            if (page.pdfPageIndex >= 0 && pdf != null) {
                bmp.eraseColor(0xFFFFFFFF.toInt())
                pdf.render(page, bmp, m)
                paperDrawn = true
            }
            val canvas = android.graphics.Canvas(bmp)
            if (withInk) {
                com.badnotes.ink.render.PageRenderer.draw(canvas, page, m, page.pageBounds, paperDrawn, ignorePlayback = true)
            } else if (!paperDrawn) {
                // "Only the paper": its colour and lines (or picture), nothing written on it.
                canvas.concat(m)
                com.badnotes.ink.render.PageRenderer.drawPaper(canvas, page, page.pageBounds)
            }
            withContext(Dispatchers.IO) { repo.saveTemplate(bmp, name) }.also { bmp.recycle() }
        }.getOrNull()
    }

    val repository: NoteRepository get() = repo


    /** When this note's newest version was kept (read as it opens). */
    @Volatile private var lastKeptVersion: Long? = null
    /** A version was put back: the note on screen is not saved over it when it closes. */
    @Volatile private var replaced = false
    /** The session while the screen shows Loading for a restore (still freed when this goes). */
    @Volatile private var heldSession: EditorSession? = null

    /** Saves the note, puts [v] back (keeping the current state as a version too), then [then] reopens it. */
    fun restoreVersion(v: com.badnotes.ink.data.NoteVersion, then: () -> Unit) {
        val session = (ui.value as? EditorUi.Ready)?.session ?: return
        (getApplication<Application>() as BadNotesApp).appScope.launch {
            session.audio.close()
            withContext(session.editor.editDispatcher) {}
            session.editor.saveNow(force = true)
            replaced = true
            heldSession = session
            _ui.value = EditorUi.Loading
            com.badnotes.ink.data.NoteVersions.restore(getApplication(), v)
            withContext(Dispatchers.Main) { then() }
        }
    }

    /** Saves the note, then makes a new note from [v]; its id goes to [then]. */
    fun openVersionCopy(v: com.badnotes.ink.data.NoteVersion, then: (String) -> Unit) {
        viewModelScope.launch {
            // a new note: within the free limits (BadNotes Pro), else the paywall
            if (!com.badnotes.ink.pro.Pro.mayDuplicate(getApplication(), listOf(v.noteId))) return@launch
            val id = com.badnotes.ink.data.NoteVersions.openAsCopy(getApplication(), v)
            then(id)
        }
    }

    override fun onCleared() {
        prefsJob?.cancel()
        savePrefs()
        val session = (ui.value as? EditorUi.Ready)?.session ?: heldSession
        recognizer.close()
        if (session != null) {
            // A recording going is finished and kept; playing stops.
            session.audio.close()
            session.playback.end()
            // A box still being typed into goes back on the page before the final save.
            _textEdit.value?.let { session.editor.endTextEdit(it.page, it.sticky ?: it.original, it.sticky ?: it.original) }
            // Settings > Editor > Clear whiteboards on exit: the board is left empty for next time.
            if (com.badnotes.ink.data.AppPrefs.autoClearBoard.value && session.doc.isBoard) session.editor.clearPage(session.doc.pages[0])
            // Final save on the app scope, then free native/bitmap resources.
            (getApplication<Application>() as BadNotesApp).appScope.launch {
                withContext(session.editor.editDispatcher) {} // edits queued above are applied
                if (!replaced) {
                    session.editor.saveNow(force = !File(session.doc.dir, NoteRepository.THUMB).exists())
                    // BadNotes: a version is kept when a changed note is closed
                    com.badnotes.ink.data.NoteVersions.keep(getApplication(), noteId)
                }
                session.editor.close()
                session.tiles.close()
                session.scene.thumbs.close()
                session.pdf?.close()
                closeForSync()
            }
        } else closeForSync()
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
