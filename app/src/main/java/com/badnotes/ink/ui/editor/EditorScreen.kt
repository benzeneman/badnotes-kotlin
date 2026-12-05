package com.badnotes.ink.ui.editor

import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.MicNone
import androidx.compose.material.icons.filled.Mic
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.filled.Check
import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.layout.PaddingValues
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.BnPopover
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.imeAnimationTarget
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.outlined.ZoomIn
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.CircularProgressIndicator
import com.badnotes.ink.ui.components.BnM3DropdownMenu as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.badnotes.ink.render.InkCanvasView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun EditorScreen(
    noteId: String,
    onBack: () -> Unit,
    /** Another note is open beside this one. */
    splitOpen: Boolean = false,
    /** More menu's Split View: open another note beside this one, or close the other. */
    onSplitView: () -> Unit = {},
    /** Opens another note in this one's place (a version opened as a copy). */
    onOpenNote: (String) -> Unit = {},
    /** Opens this note afresh (after a version was put back). */
    onReopen: () -> Unit = {},
    /** The note's ViewModel store, already loaded in the background ([TabbedEditor]). */
    owner: androidx.lifecycle.ViewModelStoreOwner? = null,
) {
    val context = LocalContext.current
    // The note's ViewModel lives while this screen shows it: leaving the note (or closing it in
    // Split View) saves it and frees its tiles, PDF and pictures. (Kept by the Activity it stayed
    // in memory, with all of that, until the app was closed.) Turning the tablet doesn't
    // recreate the screen (the Activity handles it), so the note isn't loaded again then.
    val store = remember(noteId) {
        owner ?: object : androidx.lifecycle.ViewModelStoreOwner {
            override val viewModelStore = androidx.lifecycle.ViewModelStore()
        }
    }
    androidx.compose.runtime.DisposableEffect(store) { onDispose { store.viewModelStore.clear() } }
    val vm: EditorViewModel = viewModel(
        viewModelStoreOwner = store,
        key = noteId,
        factory = EditorViewModel.Factory(context.applicationContext as Application, noteId),
    )
    val ui by vm.ui.collectAsState()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (val s = ui) {
            EditorUi.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            is EditorUi.Failed -> Column(Modifier.align(Alignment.Center)) {
                LaunchedEffect(noteId) { EditorPaint.painted(noteId) }
                Text("Could not open note: ${s.message}")
                TextButton(onClick = onBack) { Text("Back") }
            }
            is EditorUi.Ready -> ReadyEditor(vm, s.session, onBack, splitOpen, onSplitView, onOpenNote, onReopen)
        }
    }
}

@Composable
private fun ReadyEditor(
    vm: EditorViewModel, session: EditorSession, onBack: () -> Unit, splitOpen: Boolean, onSplitView: () -> Unit,
    onOpenNote: (String) -> Unit = {}, onReopen: () -> Unit = {},
) {
    val context = LocalContext.current
    var shownTitle by remember(session) { mutableStateOf(session.doc.title) }
    var naming by remember(session) {
        mutableStateOf(
            com.badnotes.ink.data.AppPrefs.askName.value && session.doc.title.contains("Untitled") &&
                session.doc.pages.all { it.inks.isEmpty() && it.objects.isEmpty() },
        )
    }
    // Dark mode: white pages dark, ink light (BadNotes' editorAutoInvert). Set before the tiles draw.
    val invertPref by com.badnotes.ink.data.AppPrefs.invertPages.collectAsState()
    val pagesInverted = invertPref && com.badnotes.ink.ui.theme.BnTheme.colors.isDark
    com.badnotes.ink.render.PageRenderer.darkInvert = pagesInverted
    var lookSeen by remember { mutableStateOf(pagesInverted) }
    LaunchedEffect(pagesInverted) {
        if (lookSeen != pagesInverted) { lookSeen = pagesInverted; session.editor.refreshLook() }
    }
    val tools by vm.tools.collectAsState()
    val canUndo by session.editor.canUndo.collectAsState()
    val canRedo by session.editor.canRedo.collectAsState()
    val selection by session.editor.selection.collectAsState()
    val saving by session.editor.saving.collectAsState()
    var zoom by remember { mutableIntStateOf(100) }
    val textEdit by vm.textEdit.collectAsState()
    /** Bumped whenever the view moves, so the text field follows the page. */
    var viewTick by remember { mutableIntStateOf(0) }
    var pullProgress by remember { mutableStateOf(0f) }
    var pullReady by remember { mutableStateOf(false) }
    var pageLabel by remember { mutableStateOf("") }
    var labelTick by remember { mutableIntStateOf(0) }
    var labelVisible by remember { mutableStateOf(false) }
    // Page label shows while scrolling/zooming and fades a moment after it stops.
    LaunchedEffect(labelTick) {
        if (labelTick == 0) return@LaunchedEffect
        labelVisible = true
        delay(1200)
        labelVisible = false
    }
    var menu by remember { mutableStateOf(false) }
    var lowLatency by remember { mutableStateOf(com.badnotes.ink.render.LowLatencySupport.isUserEnabled(context)) }
    var showHud by remember { mutableStateOf(false) } // BadNotes has no HUD; More can turn it on
    var reference by remember { mutableStateOf<Uri?>(null) }
    val snackbar = remember { com.badnotes.ink.ui.components.BnBannerState() }
    val scope = rememberCoroutineScope()

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.insertImage(uri)
    }
    // Insert > Camera: the photo goes to cache/shared (the FileProvider's folder), then onto the page
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) cameraUri?.let { vm.insertImage(it) }
    }
    fun openCamera() {
        val dir = java.io.File(context.cacheDir, "shared").apply { mkdirs() }
        val file = java.io.File(dir, "camera-${System.currentTimeMillis()}.jpg")
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", file)
        cameraUri = uri
        try { takePhoto.launch(uri) } catch (_: android.content.ActivityNotFoundException) {
            scope.launch { snackbar.showSnackbar("Could not open the camera") }
        }
    }
    var stickersOpen by remember { mutableStateOf(false) }
    var penPanel by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var templateOpen by remember { mutableStateOf(false) }
    // ---- pages (Pages panel, More menu) ----
    var pagesOpen by remember { mutableStateOf(false) }
    // the pages panel opened on its Audio tab (Recordings)
    var pagesAudio by remember { mutableStateOf(false) }
    var goToOpen by remember { mutableStateOf(false) }
    var confirmTrash by remember { mutableStateOf<com.badnotes.ink.model.Page?>(null) }
    var saveTemplateOf by remember { mutableStateOf<Int?>(null) }
    var deleteSpecificOf by remember { mutableStateOf<com.badnotes.ink.model.Page?>(null) }
    // ---- reading mode, full screen, layout ----
    var readingMode by remember { mutableStateOf(false) }
    var readingBar by remember { mutableStateOf(true) }
    var fullScreen by remember { mutableStateOf(false) }
    var scrollDialog by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchState by remember { mutableStateOf<SearchState?>(null) }
    var languagesDialog by remember { mutableStateOf(false) }
    var layoutTick by remember { mutableIntStateOf(0) }
    Immersive(readingMode || fullScreen)
    androidx.activity.compose.BackHandler(enabled = readingMode) { readingMode = false }
    /** The note's layout settings changed: saved with the note, pages laid out again. */
    fun layoutChanged() {
        session.editor.scheduleSave()
        session.view?.applyLayout()
        layoutTick++
    }
    /** Goes to a search result and lights up its words. */
    fun showSearchHit(hit: com.badnotes.ink.search.SearchHit) {
        if (hit.page !in session.doc.pages) return
        scope.launch {
            val rects = session.search.rectsOf(hit)
            session.view?.showSearchHit(hit.page, rects)
        }
    }
    // opened from the home search: find the words and go to the page they were found on
    LaunchedEffect(session.doc.id) {
        val (q, pageIndex) = com.badnotes.ink.search.OpenSearch.take(session.doc.id) ?: return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { session.search.index.load() }
        kotlinx.coroutines.delay(250)
        val hits = session.search.search(q)
        if (hits.isEmpty()) { searchState = SearchState(q, hits, 0); searchOpen = true; return@LaunchedEffect }
        val at = hits.indexOfFirst { session.doc.pages.indexOf(it.page) == pageIndex }.coerceAtLeast(0)
        searchState = SearchState(q, hits, at)
        showSearchHit(hits[at])
    }
    var currentPage by remember { mutableIntStateOf(0) }
    val previews = remember(session) { PagePreviews(session) }
    fun pageInView() = session.doc.pages.getOrNull(session.viewport.currentPage())
    /** The page the More panel acts on: the one in view when it opened. */
    var moreOf by remember { mutableStateOf(pageInView()) }
    // ---- share, export and presenting ----
    var shareOpen by remember { mutableStateOf(false) }
    var choosePick by remember { mutableStateOf<Pair<ExportFormat, Boolean>?>(null) }
    var choosing by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableStateOf<Triple<String, Int, Int>?>(null) }
    var presenting by remember { mutableStateOf<com.badnotes.ink.export.PresentMode?>(null) }
    var connectFor by remember { mutableStateOf<com.badnotes.ink.export.PresentMode?>(null) }
    /** Asked to present and sent to connect a screen: starts when one is connected. */
    var waitingFor by remember { mutableStateOf<com.badnotes.ink.export.PresentMode?>(null) }
    var chosenPages by remember { mutableStateOf<List<com.badnotes.ink.model.Page>?>(null) }
    val presentationRef = remember { arrayOfNulls<com.badnotes.ink.export.NotePresentation>(1) }
    val exporter = remember(session) { com.badnotes.ink.export.NoteExporter(context.applicationContext, session.doc, session.pdf) }
    var pendingSave by remember { mutableStateOf<java.io.File?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val f = pendingSave
        pendingSave = null
        if (uri != null && f != null) scope.launch {
            runCatching { exporter.copyTo(f, uri) }
                .onSuccess { snackbar.showSnackbar("Saved ${f.name}") }
                .onFailure { snackbar.showSnackbar("Could not save: ${it.message}") }
        }
    }
    fun shareFiles(files: List<java.io.File>, mime: String) {
        val uris = files.map { androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", it) }
        val send = if (uris.size == 1) android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_STREAM, uris[0])
        else android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, ArrayList(uris))
        send.setType(mime).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(android.content.Intent.createChooser(send, "Share"))
    }
    /** Makes the export and prints, saves or shares it. */
    fun runExport(format: ExportFormat, pages: List<com.badnotes.ink.model.Page>, withPaper: Boolean, action: ExportAction) {
        shareOpen = false
        if (format != ExportFormat.NOTE && pages.isEmpty()) return
        scope.launch {
            try {
                when {
                    format == ExportFormat.NOTE -> {
                        exportProgress = Triple("Preparing the note", 0, 1)
                        session.editor.saveNow(force = true)
                        val f = exporter.noteFile()
                        if (action == ExportAction.SHARE) shareFiles(listOf(f), "application/zip")
                        else { pendingSave = f; saveLauncher.launch(f.name) }
                    }
                    format == ExportFormat.PDF || action == ExportAction.PRINT -> {
                        val f = exporter.pdf(pages, withPaper) { d, n -> exportProgress = Triple("Making the PDF", d, n) }
                        when (action) {
                            ExportAction.PRINT -> {
                                val pm = context.getSystemService(android.content.Context.PRINT_SERVICE) as android.print.PrintManager
                                pm.print(exporter.baseName, com.badnotes.ink.export.PdfFilePrintAdapter(f, exporter.baseName), null)
                            }
                            ExportAction.SAVE -> { pendingSave = f; saveLauncher.launch(f.name) }
                            ExportAction.SHARE -> shareFiles(listOf(f), "application/pdf")
                        }
                    }
                    else -> {
                        val files = exporter.pngs(pages, withPaper) { d, n -> exportProgress = Triple("Making the pictures", d, n) }
                        if (action == ExportAction.SAVE) {
                            exporter.saveToGallery(files)
                            exportProgress = null
                            snackbar.showSnackbar(if (files.size == 1) "Saved to Photos" else "${files.size} pictures saved to Photos")
                        } else shareFiles(files, "image/png")
                    }
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                exportProgress = null
                snackbar.showSnackbar("Could not export: ${t.message ?: t.javaClass.simpleName}")
            } finally {
                exportProgress = null
            }
        }
    }
    fun stopPresenting() {
        presentationRef[0]?.dismiss()
        presentationRef[0] = null
        presenting = null
    }
    /** Shows the note on a second screen (or asks to connect one). */
    fun present(mode: com.badnotes.ink.export.PresentMode) {
        shareOpen = false
        val display = com.badnotes.ink.export.presentationDisplay(context)
        if (mode == com.badnotes.ink.export.PresentMode.EVERYTHING) {
            // the system mirrors the whole screen when nothing else is shown on it
            presentationRef[0]?.dismiss(); presentationRef[0] = null
            if (display == null) { presenting = null; connectFor = mode } else presenting = mode
            return
        }
        if (display == null) { connectFor = mode; return }
        presentationRef[0]?.let { it.mode = mode; presenting = mode; return }
        val p = com.badnotes.ink.export.NotePresentation(context, display, session, mode)
        p.setOnDismissListener { if (presentationRef[0] === p) { presentationRef[0] = null; presenting = null } }
        p.show()
        presentationRef[0] = p
        presenting = mode
    }
    // A screen connected while waiting for one: presenting starts; leaving the note ends it.
    DisposableEffect(session) {
        val dm = context.getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager
        val listener = object : android.hardware.display.DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {
                val m = waitingFor ?: connectFor ?: return
                if (m != com.badnotes.ink.export.PresentMode.EVERYTHING && com.badnotes.ink.export.presentationDisplay(context) != null) {
                    connectFor = null
                    waitingFor = null
                    present(m)
                }
            }
            override fun onDisplayRemoved(displayId: Int) {
                if (presenting == com.badnotes.ink.export.PresentMode.EVERYTHING && com.badnotes.ink.export.presentationDisplay(context) == null) presenting = null
            }
            override fun onDisplayChanged(displayId: Int) {}
        }
        dm.registerDisplayListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        onDispose {
            dm.unregisterDisplayListener(listener)
            presentationRef[0]?.dismiss()
            presentationRef[0] = null
        }
    }
    // ---- Add Page menu (nav bar): where the new page goes, then a template or a picture ----
    var addMenu by remember { mutableStateOf(false) }
    /** Where the picked picture / template goes (index, and the page it is made like), set when the menu picks. */
    var addTarget by remember { mutableStateOf<Pair<Int, com.badnotes.ink.model.Page?>?>(null) }
    var addTemplateOpen by remember { mutableStateOf(false) }
    val goToAdded: (com.badnotes.ink.model.Page) -> Unit = { page -> session.view?.post { session.view?.scrollToPage(page.index) } }
    fun addPicture(uri: Uri?) {
        val (at, like) = addTarget ?: return
        addTarget = null
        if (uri != null) scope.launch { vm.addPicturePages(uri, at, like, goToAdded)?.let { snackbar.showSnackbar(it) } }
    }
    val addImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> addPicture(uri) }
    val addFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> addPicture(uri) }
    var addCameraUri by remember { mutableStateOf<Uri?>(null) }
    val addPhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> addPicture(if (ok) addCameraUri else null) }
    fun addFromCamera() {
        val dir = java.io.File(context.cacheDir, "shared").apply { mkdirs() }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", java.io.File(dir, "page-${System.currentTimeMillis()}.jpg"))
        addCameraUri = uri
        try { addPhoto.launch(uri) } catch (_: android.content.ActivityNotFoundException) {
            addTarget = null
            scope.launch { snackbar.showSnackbar("Could not open the camera") }
        }
    }
    // Scan Documents: ML Kit's scanner (as on the home screen); its pages come back as one PDF
    val addScan = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val pdf = com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pdf?.uri
        addPicture(if (r.resultCode == android.app.Activity.RESULT_OK) pdf else null)
    }
    fun addFromScanner() {
        var a: android.content.Context = context
        while (a !is android.app.Activity && a is android.content.ContextWrapper) a = a.baseContext
        val activity = a as? android.app.Activity ?: return addFromCamera()
        val o = com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(o).getStartScanIntent(activity)
            .addOnSuccessListener { addScan.launch(androidx.activity.result.IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { addFromCamera() }
    }
    fun onAddPick(where: AddWhere, pick: AddPick) {
        val pages = session.doc.pages
        val cur = session.viewport.currentPage().coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val like = pages.getOrNull(cur)
        val at = when (where) {
            AddWhere.Before -> cur
            AddWhere.After -> cur + 1
            AddWhere.Last -> pages.size
        }
        when (pick) {
            is AddPick.Template -> {
                pick.paper?.let { com.badnotes.ink.ui.editor.TemplatePrefs.addRecent(context, it) }
                session.editor.addPages(at, like, listOf(com.badnotes.ink.engine.NoteEditor.NewPage(pick.paper)), goToAdded)
            }
            AddPick.MoreTemplates -> { addTarget = at to like; addTemplateOpen = true }
            AddPick.Image -> { addTarget = at to like; addImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            AddPick.Photo -> { addTarget = at to like; addFromCamera() }
            AddPick.Scan -> { addTarget = at to like; addFromScanner() }
            AddPick.Import -> { addTarget = at to like; addFile.launch(arrayOf("application/pdf", "image/*")) }
        }
    }
    /**
     * Lasso Copy as Text / Convert to Text: reads the selected writing in the background (a
     * "Reading…" banner meanwhile), then [then] gets the text; nothing read says so.
     */
    fun readHandwriting(sel: com.badnotes.ink.engine.Selection, then: (String) -> Unit) {
        snackbar.show("Reading handwriting…")
        scope.launch {
            val text = try { vm.recognizeText(sel.items) } catch (t: Throwable) {
                snackbar.show("Couldn't read that", com.badnotes.ink.ui.components.BannerKind.Error, subtitle = "Needs internet once to download the handwriting model")
                return@launch
            }
            snackbar.current?.let { snackbar.dismiss(it.id) }
            if (text == null) snackbar.show("Couldn't read that", com.badnotes.ink.ui.components.BannerKind.Warning) else then(text)
        }
    }
    /** A blank page after page [after] (0-based), then the view goes to it. */
    fun addPageAfter(after: Int) {
        session.editor.addPage(after + 1) { page -> session.view?.post { session.view?.scrollToPage(page.index) } }
    }
    // ---- tape quiz (BadNotes): every tape in turn, like flashcards ----
    var quiz by remember { mutableStateOf<com.badnotes.ink.engine.TapeQuiz?>(null) }
    var quizTick by remember { mutableIntStateOf(0) }
    var quizRevealed by remember { mutableStateOf(false) }
    var quizAsk by remember { mutableStateOf(false) }
    val noteId = session.doc.id
    fun tapeOf(c: com.badnotes.ink.engine.QuizCard): Pair<com.badnotes.ink.model.Page, com.badnotes.ink.model.InkItem>? {
        val p = session.doc.page(c.page)?.takeIf { it in session.doc.pages } ?: return null
        val t = p.inks.firstOrNull { it.id == c.tape && it.isTape } ?: return null
        return p to t
    }
    fun allCards() = session.doc.pages.flatMap { p ->
        p.inks.filter { it.isTape }.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
            .map { com.badnotes.ink.engine.QuizCard(p.uid, it.id) }
    }
    fun endQuiz() {
        quiz?.let { if (!it.finished) com.badnotes.ink.engine.QuizStore.save(context, noteId, it) }
        session.editor.coverAllTape(session.doc.pages.toList())
        session.view?.setQuizMark(null, null)
        quiz = null
        quizRevealed = false
    }
    fun finishQuiz() {
        val q = quiz ?: return
        if (q.total > 0) {
            val days = com.badnotes.ink.engine.QuizStore.quizDone(context, noteId, q.firstTry, q.total)
            scope.launch {
                snackbar.showSnackbar("${q.firstTry} of ${q.total} known at the first try. Revise again in $days ${if (days == 1) "day" else "days"}")
            }
        }
        com.badnotes.ink.engine.QuizStore.save(context, noteId, null)
        endQuiz()
    }
    /** Brings the tape being asked into view and rings it. */
    fun showCard() {
        var q = quiz ?: return
        if (q.current?.let { tapeOf(it) } == null) {
            q = q.keepOnly { tapeOf(it) != null }
            quiz = q
        }
        val c = q.current ?: return finishQuiz()
        val (p, t) = tapeOf(c) ?: return finishQuiz()
        val r = android.graphics.RectF(t.bounds.left, t.bounds.top, t.bounds.right, t.bounds.bottom)
        session.view?.bringIntoView(p, r)
        session.view?.setQuizMark(p, r)
        quizRevealed = false
        quizTick++
    }
    fun startQuiz(q: com.badnotes.ink.engine.TapeQuiz) {
        quizAsk = false
        session.editor.clearSelection()
        session.editor.coverAllTape(session.doc.pages.toList())
        quiz = q
        showCard()
    }
    fun beginQuiz() {
        if (allCards().isEmpty()) {
            scope.launch { snackbar.showSnackbar("Cover something with tape first, then quiz yourself") }
            return
        }
        quizAsk = true
    }
    fun revealCard() {
        val c = quiz?.current ?: return
        val (p, t) = tapeOf(c) ?: return showCard()
        session.editor.setTapeRevealed(p, t, true)
        quizRevealed = true
    }
    fun answerCard(knewIt: Boolean) {
        val q = quiz ?: return
        q.current?.let { c -> tapeOf(c)?.let { (p, t) -> session.editor.setTapeRevealed(p, t, false) } }
        q.answer(knewIt)
        if (q.finished) return finishQuiz()
        com.badnotes.ink.engine.QuizStore.save(context, noteId, q)
        showCard()
    }
    // Opening a note whose revision is due: offered at once.
    LaunchedEffect(session) {
        if (com.badnotes.ink.engine.QuizStore.isDue(context, noteId) && allCards().isNotEmpty()) {
            val r = snackbar.showSnackbar("Time to revise this note", actionLabel = "Quiz me", duration = androidx.compose.material3.SnackbarDuration.Long)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) beginQuiz()
        }
    }
    DisposableEffect(session) { onDispose { quiz?.let { if (!it.finished) com.badnotes.ink.engine.QuizStore.save(context, noteId, it) } } }

    // ---- accessories (Zoom Window, Ruler, Timer) ----
    var accessories by remember { mutableStateOf(false) }
    var zoomOpen by remember { mutableStateOf(false) }
    var zoomPct by remember { mutableIntStateOf(100) }
    var autoAdvance by remember { mutableStateOf(false) }
    var rulerShown by remember { mutableStateOf(false) }
    var customizeOpen by remember { mutableStateOf(false) }
    var versionsOpen by remember { mutableStateOf(false) }
    var tagsOpen by remember { mutableStateOf(false) }
    var rulerMenu by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
    var rulerAngle by remember { mutableStateOf(false) }
    LaunchedEffect(readingMode) {
        session.view?.readOnly = readingMode
        if (readingMode) {
            readingBar = true
            pagesOpen = false; penPanel = false; stickersOpen = false
            session.editor.clearSelection()
            session.view?.closeZoom(); zoomOpen = false
            if (rulerShown) { rulerShown = false; session.view?.showRuler(false) }
        }
    }
    var timerOpen by remember { mutableStateOf(false) }
    var canvasW by remember { mutableIntStateOf(0) }
    var canvasH by remember { mutableIntStateOf(0) }
    var paletteTop by remember { mutableFloatStateOf(-1f) }
    var pageMenu by remember { mutableStateOf<PagePoint?>(null) }
    var emptyLasso by remember { mutableStateOf<AreaPoint?>(null) }
    var shot by remember { mutableStateOf<ShotRequest?>(null) }
    /** BadNotes' full-screen Take Screenshot is open, starting from this frame (or the middle). */
    var screenShot by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var screenShotOn by remember { mutableStateOf(false) }
    /** A selection is being dragged or turned: its menu hides meanwhile. */
    var dragging by remember { mutableStateOf(false) }
    var cropTarget by remember { mutableStateOf<Pair<com.badnotes.ink.model.Page, com.badnotes.ink.model.ImageItem>?>(null) }
    val myStickers by vm.myStickers.collectAsState()
    val pickSticker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.addMySticker(uri)
    }
    val pickReference = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) reference = uri
    }

    // ---- recordings ----
    val audio = session.audio
    val live by audio.live.collectAsState()
    val recordings by audio.recordings.collectAsState()
    val player by audio.player.collectAsState()
    val chosenPlayback by vm.playbackMode.collectAsState()
    // Real-time reveal and Spotlight are BadNotes Pro: free users play back static
    val proOn by com.badnotes.ink.pro.Pro.isPro.collectAsState()
    val playbackMode = if (proOn) chosenPlayback else com.badnotes.ink.audio.PlaybackMode.STATIC
    val audioError by audio.errors.collectAsState()
    var recordDialog by remember { mutableStateOf(false) }
    var recordingsOpen by remember { mutableStateOf(false) }
    var pendingChoice by remember { mutableStateOf<RecordingPrefs.Choice?>(null) }
    LaunchedEffect(audioError) {
        val e = audioError ?: return@LaunchedEffect
        audio.errors.value = null
        snackbar.showSnackbar(e)
    }
    val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val ch = pendingChoice
        pendingChoice = null
        if (ch != null && res.resultCode == Activity.RESULT_OK && res.data != null) vm.startRecording(ch, res.resultCode, res.data)
        else scope.launch { snackbar.showSnackbar("Recording the tablet's sound needs the screen-sharing permission") }
    }
    fun proceed(ch: RecordingPrefs.Choice) {
        if (ch.audio && ch.device) {
            val mpm = context.getSystemService(android.media.projection.MediaProjectionManager::class.java)
            projectionLauncher.launch(mpm.createScreenCaptureIntent())
        } else {
            pendingChoice = null
            vm.startRecording(ch)
        }
    }
    fun missing(p: String) =
        androidx.core.content.ContextCompat.checkSelfPermission(context, p) != android.content.pm.PackageManager.PERMISSION_GRANTED
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
        val ch = pendingChoice ?: return@rememberLauncherForActivityResult
        // Checked again rather than read from the result: a permission granted earlier isn't in it.
        if (ch.audio && missing(android.Manifest.permission.RECORD_AUDIO)) {
            pendingChoice = null
            scope.launch { snackbar.showSnackbar("The microphone permission is needed to record sound") }
        } else proceed(ch)
    }
    fun beginRecording(ch: RecordingPrefs.Choice) {
        RecordingPrefs.save(context, ch)
        pendingChoice = ch
        val need = ArrayList<String>()
        // Needed for the tablet's own sound too (Android's audio capture asks for it).
        if (ch.audio && missing(android.Manifest.permission.RECORD_AUDIO)) need += android.Manifest.permission.RECORD_AUDIO
        // The "recording" notification (asked once; recording works without it).
        if (ch.audio && android.os.Build.VERSION.SDK_INT >= 33 && missing(android.Manifest.permission.POST_NOTIFICATIONS) &&
            !context.getSharedPreferences("recording", 0).getBoolean("askedNotify", false)
        ) {
            context.getSharedPreferences("recording", 0).edit().putBoolean("askedNotify", true).apply()
            need += android.Manifest.permission.POST_NOTIFICATIONS
        }
        if (need.isNotEmpty()) permissionLauncher.launch(need.toTypedArray()) else proceed(ch)
    }
    val toggleRecording: () -> Unit = {
        if (live != null) vm.stopRecording() else recordDialog = true
        Unit
    }

    // Adaptive quality listens to the UI window's frames while the editor is open.
    DisposableEffect(session) {
        (context as? Activity)?.window?.let { session.quality.track(it) }
        onDispose { session.quality.setTracking(false) }
    }

    LaunchedEffect(tools) { session.view?.toolState = tools }
    LaunchedEffect(selection) {
        session.view?.showSelection(selection)
        if (selection == null) vm.selectionCleared()
    }
    // Back with something selected lets go of it first (it used to close the note).
    androidx.activity.compose.BackHandler(enabled = selection != null) { session.editor.clearSelection() }

    // ---- BadNotes header and tool dock ----
    val chrome = rememberToolbarChrome()
    var panel by remember { mutableStateOf(ChromePanel.None) }
    var panelAnchor by remember { mutableStateOf(BnAnchor()) }
    val insertAnchor = remember { BnAnchor() }
    val moreAnchor = remember { BnAnchor() }
    val shareAnchor = remember { BnAnchor() }
    val addAnchor = remember { BnAnchor() }
    val subBarAnchors = remember { SubBarAnchors() }
    val typingAnchors = remember { SubBarAnchors() }
    val density8 = androidx.compose.ui.platform.LocalDensity.current
    /** The pen the dock's Pen button picks (the last of fountain, ball and brush used). */
    var lastPen by remember { mutableStateOf(if (tools.tool in com.badnotes.ink.model.PEN_KINDS) tools.tool else LastPen.tool) }
    LaunchedEffect(tools.tool) {
        if (tools.tool == com.badnotes.ink.model.Tool.FOUNTAIN || tools.tool == com.badnotes.ink.model.Tool.BALL || tools.tool == com.badnotes.ink.model.Tool.BRUSH || tools.tool == com.badnotes.ink.model.Tool.CALLIGRAPHY) { lastPen = tools.tool; LastPen.tool = tools.tool }
        // a new tool closes its old tool's panel (switching pen kind in the pen panel keeps it)
        val penKind = tools.tool in setOf(com.badnotes.ink.model.Tool.FOUNTAIN, com.badnotes.ink.model.Tool.BALL, com.badnotes.ink.model.Tool.BRUSH, com.badnotes.ink.model.Tool.CALLIGRAPHY)
        if (!(panel == ChromePanel.Tool && penKind) && panel != ChromePanel.Insert && panel != ChromePanel.Stickers) panel = ChromePanel.None
    }
    // Settings > Editor > Toolbar in full screen.
    val toolbarFs by com.badnotes.ink.data.AppPrefs.toolbarInFullscreen.collectAsState()
    androidx.compose.runtime.SideEffect { chrome.showsTools = !readingMode && (!fullScreen || toolbarFs) }
    val chromeActions = ChromeActions(
        setTools = vm::setTools,
        backFrom = vm::backFrom,
        recording = live != null,
        onRecord = toggleRecording,
        onPhoto = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onInsert = { panel = if (panel == ChromePanel.Insert) ChromePanel.None else ChromePanel.Insert },
        rulerOn = rulerShown,
        onRuler = { rulerShown = !rulerShown; session.view?.showRuler(rulerShown) },
        zoomOn = zoomOpen,
        onZoom = { if (zoomOpen) session.view?.closeZoom() else session.view?.openZoom() },
        timerOn = timerOpen,
        onTimer = { timerOpen = !timerOpen },
        onStickers = { vm.loadMyStickers(); panel = if (panel == ChromePanel.Stickers) ChromePanel.None else ChromePanel.Stickers },
        onPanel = { p, anchor ->
            val next = when (p) {
                ToolPanel.Tool -> ChromePanel.Tool
                ToolPanel.Size -> ChromePanel.Size
                ToolPanel.Tune -> ChromePanel.Tune
                ToolPanel.EraserType -> ChromePanel.EraserType
                ToolPanel.Color -> ChromePanel.Color
                ToolPanel.ChangeColor -> ChromePanel.ChangeColor
                ToolPanel.TextSize -> ChromePanel.TextSize
                ToolPanel.TextFont -> ChromePanel.TextFont
                ToolPanel.TextStyle -> ChromePanel.TextStyle
                ToolPanel.TextAlign -> ChromePanel.TextAlign
                ToolPanel.TextList -> ChromePanel.TextList
                ToolPanel.TextBox -> ChromePanel.TextBox
            }
            if (panel == next) panel = ChromePanel.None else { panelAnchor = anchor; panel = next }
        },
    )

    Column(Modifier.fillMaxSize().onGloballyPositioned { c ->
        chrome.root = c.boundsInWindow()
        val wDp = c.size.width / density8.density
        chrome.compact = wDp < 520f
        chrome.phone = wDp < 600f
        chrome.wide = wDp >= 1000f
    }) {
        // ---------- header (BadNotes) ----------
        // back from reading mode in one quick fade; its height is final from the first frame
        androidx.compose.animation.AnimatedVisibility(
            !readingMode,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(120)),
            exit = androidx.compose.animation.ExitTransition.None,
        ) { EditorHeader(
            chrome,
            HeaderActions(
                title = shownTitle,
                noteId = session.doc.id,
                onSwitch = onOpenNote,
                saving = saving,
                pageNumber = currentPage + 1,
                pageCount = session.doc.pages.size,
                onBack = onBack,
                pagesOpen = pagesOpen,
                onPages = { pagesOpen = !pagesOpen; pagesAudio = false; currentPage = session.viewport.currentPage() },
                onSearch = { searchOpen = true; vm.indexHandwriting() },
                onReading = { readingMode = true },
                twoPages = if (session.view?.twoPagesFit() == true) session.doc.twoPages else null,
                onTwoPages = { session.doc.twoPages = !session.doc.twoPages; layoutChanged() },
                fingerDraws = tools.fingerDraws,
                onFinger = { vm.tools.value = tools.copy(fingerDraws = !tools.fingerDraws) },
                onAddPage = { addMenu = !addMenu },
                addAnchor = addAnchor,
                addOpen = addMenu,
                onShare = { shareOpen = true },
                shareAnchor = shareAnchor,
                onMore = { if (!menu) moreOf = pageInView(); menu = !menu },
                moreAnchor = moreAnchor,
                moreOpen = menu,
            ),
            tools, lastPen, chromeActions, insertAnchor, panel == ChromePanel.Insert,
            timers = { TimeKeeperPills() },
            immersive = fullScreen,
        ) }

        // ---------- canvas (+ optional reference panel) ----------
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.weight(1f).fillMaxHeight().onSizeChanged { canvasW = it.width; canvasH = it.height }.onGloballyPositioned { chrome.area = it.boundsInWindow() }) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        InkCanvasView(ctx, session.doc, session.editor, session.scene, session.viewport, session.quality).also { v ->
                            v.toolState = vm.tools.value
                            v.horizontalByDefault = EditorPrefs.horizontal(ctx)
                            v.readOnly = readingMode
                            v.onReadingTap = { readingBar = !readingBar }
                            v.onLeaveHeldLasso = { vm.leaveHeldLasso() }
                            v.onZoomWindowChanged = {
                                zoomOpen = v.zoom.open
                                zoomPct = v.zoomPanelPercent()
                                autoAdvance = v.zoom.autoAdvance
                            }
                            v.onRulerMenu = { sx, sy -> rulerMenu = androidx.compose.ui.geometry.Offset(sx, sy) }
                            if (rulerShown) v.showRuler(true)
                            v.onZoomChanged = { zoom = it; viewTick++ }
                            v.onPull = { p, r -> pullProgress = p; pullReady = r }
                            v.onPullAdd = { addPageAfter(session.doc.pages.size - 1) }
                            v.onViewportMoved = { page, total ->
                                viewTick++
                                currentPage = page - 1
                                com.badnotes.ink.data.LastPages.set(ctx, session.doc.id, page - 1)
                                pageLabel = "$page / $total"
                                labelTick++
                            }
                            v.onStylusDetected = {
                                // Settings > Writing > Auto-disable finger drawing when a pen is used.
                                if (com.badnotes.ink.data.AppPrefs.autoFingerOff.value && vm.tools.value.fingerDraws) {
                                    vm.tools.value = vm.tools.value.copy(fingerDraws = false)
                                    scope.launch { snackbar.showSnackbar("Pen detected. Finger drawing is off; one finger scrolls.") }
                                } else if (vm.tools.value.fingerDraws) {
                                    scope.launch { snackbar.showSnackbar("Pen detected. One finger still writes; turn off Finger drawing in ⋮ to scroll with one finger.") }
                                }
                            }
                            v.onShapeSnapped = { kind -> scope.launch { snackbar.showSnackbar("Snapped to $kind") } }
                            v.onObjectHeld = { vm.enterLasso() }
                            vm.onToolPicked = { session.editor.clearSelection() }
                            v.onEditText = { page, item, x, y -> vm.startText(page, item, x, y) }
                            v.onPlaceSticky = { page, x, y -> vm.placeSticky(page, x, y) }
                            v.onPlaceShape = { page, shape -> vm.placeShape(page, shape) }
                            v.onEraseEnd = { vm.eraseFinished() }
                            v.onLongPressEmpty = { page, x, y, sx, sy -> pageMenu = PagePoint(page, x, y, sx, sy) }
                            v.onEmptyLasso = { page, b, loop ->
                                val st = session.viewport.state
                                // The pill sits above the loop's middle.
                                emptyLasso = AreaPoint(
                                    page, b,
                                    st.docToScreenX(session.doc.pageLeft(page) + b.centerX),
                                    st.docToScreenY(page.top + b.top) - 12f,
                                    loop,
                                )
                            }
                            v.onLoopCleared = { emptyLasso = null }
                            v.onDragging = { dragging = it }
                            v.playback = session.playback
                            v.playbackPosition = { session.audio.positionMs() }
                            v.playbackRunning = { session.audio.player.value?.playing == true }
                            v.onBackendFallback = {
                                scope.launch { snackbar.showSnackbar("Switched to compatibility rendering. Reopen this note if ink still doesn't show.") }
                            }
                            session.view = v
                            // reopen on the page it was last on (or a bookmarked page tapped on Home)
                            // (set before the first layout, so the first frame is already that page)
                            v.startPage = com.badnotes.ink.data.LastPages.get(ctx, session.doc.id)
                            v.onFirstFrame = { EditorPaint.painted(session.doc.id) }
                        }
                    },
                    onRelease = { v ->
                        if (session.view === v) session.view = null
                        v.release()
                    },
                )

                if (com.badnotes.ink.BuildConfig.DEV_TOOLS && showHud) PerfHud(session, Modifier.align(Alignment.TopStart).padding(8.dp))
                // the bar stays while it springs out (a drag, a tap off the selection), then goes
                val barSel = selection?.takeIf { textEdit == null && !dragging }
                var lastBarSel by remember { mutableStateOf<com.badnotes.ink.engine.Selection?>(null) }
                if (barSel != null && barSel !== lastBarSel) lastBarSel = barSel
                lastBarSel?.let { sel ->
                    run {
                        SelectionMenu(
                            sel, session, viewTick, canPaste = !com.badnotes.ink.engine.Clipboard.isEmpty,
                            visible = barSel != null, onHidden = { lastBarSel = null }, room = { chrome.room },
                            a = SelectionActions(
                                color = session.editor::recolor,
                                cut = {
                                    com.badnotes.ink.engine.Clipboard.offer.value = copiedSummary(sel)
                                    session.editor.cutSelection()
                                },
                                copy = {
                                    com.badnotes.ink.engine.Clipboard.offer.value = copiedSummary(sel)
                                    session.editor.copySelection()
                                },
                                duplicate = session.editor::duplicateSelection,
                                delete = session.editor::deleteSelection,
                                paste = { com.badnotes.ink.engine.Clipboard.offer.value = null; session.editor.paste(sel.page, sel.bounds.centerX + 24f, sel.bounds.centerY + 24f) },
                                front = session.editor::bringToFront,
                                back = session.editor::sendToBack,
                                lock = session.editor::toggleLock,
                                copyText = {
                                    readHandwriting(sel) { t ->
                                        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("text", t))
                                        snackbar.show("Copied", com.badnotes.ink.ui.components.BannerKind.Success)
                                    }
                                },
                                convertText = {
                                    readHandwriting(sel) { t ->
                                        // only if the same writing is still selected
                                        if (session.editor.selection.value?.items?.toSet() == sel.items.toSet()) session.editor.replaceWithText(t)
                                    }
                                },
                                screenshot = {
                                    val o = sel.outline
                                    val area = if (o != null) outlineBounds(o).inset(4f) else sel.bounds.inset(6f)
                                    val st = session.viewport.state
                                    val ox = session.doc.pageLeft(sel.page)
                                    shot = ShotRequest(
                                        sel.page, area, o,
                                        st.docToScreenX(ox + area.right) + 10f, st.docToScreenY(sel.page.top + area.centerY),
                                        left = st.docToScreenX(ox + area.left) - 10f, top = st.docToScreenY(sel.page.top + area.top) - 10f,
                                    )
                                    session.editor.clearSelection()
                                },
                                screenFrame = {
                                    val st = session.viewport.state
                                    val ox = session.doc.pageLeft(sel.page)
                                    val b = sel.bounds
                                    screenShot = androidx.compose.ui.geometry.Rect(
                                        st.docToScreenX(ox + b.left), st.docToScreenY(sel.page.top + b.top),
                                        st.docToScreenX(ox + b.right), st.docToScreenY(sel.page.top + b.bottom),
                                    )
                                    screenShotOn = true
                                    session.editor.clearSelection()
                                },
                                selectAll = { session.editor.selectAll(sel.page, { tools.lassoTakes(it) }, { tools.lassoTakes(it) }) },
                                done = session.editor::clearSelection,
                                handles = session.editor::toggleHandles,
                                scale = session.editor::scaleSelection,
                                collapse = session.editor::toggleCollapse,
                                restyleText = session.editor::restyleText,
                                tools = tools,
                                setTools = vm::setTools,
                                editText = (sel.single as? com.badnotes.ink.model.PageObject)?.takeIf {
                                    it is com.badnotes.ink.model.TextItem || (it is com.badnotes.ink.model.StickyItem && !it.collapsed)
                                }?.let { obj ->
                                    {
                                        session.editor.clearSelection()
                                        vm.startText(sel.page, obj, obj.bounds.centerX, obj.bounds.centerY)
                                    }
                                },
                                noteColor = session.editor::recolorNotes,
                                shapeStyle = session.editor::restyleShapes,
                                setEditor = session.editor::setEditor,
                                changeShape = session.editor::changeShape,
                                crop = { (sel.single as? com.badnotes.ink.model.ImageItem)?.let { cropTarget = sel.page to it } },
                                play = if (live == null && vm.recorded(sel.items)) ({
                                    if (vm.playFrom(sel.items)) session.editor.clearSelection()
                                }) else null,
                            ),
                        )
                    }
                }
                pageMenu?.let { pm ->
                    PageMenu(
                        pm.sx, pm.sy, canPaste = !com.badnotes.ink.engine.Clipboard.isEmpty,
                        onPaste = { pageMenu = null; com.badnotes.ink.engine.Clipboard.offer.value = null; session.editor.paste(pm.page, pm.x, pm.y) },
                        onSelectAll = { pageMenu = null; vm.enterLasso(); session.editor.selectAll(pm.page, { tools.lassoTakes(it) }, { tools.lassoTakes(it) }) },
                        onDismiss = { pageMenu = null },
                        onZoomHere = { pageMenu = null; session.view?.openZoom(pm.page, pm.x, pm.y) },
                    )
                }
                emptyLasso?.let { el ->
                    EmptyLassoMenu(
                        el.sx, el.sy, room = { chrome.room },
                        onScreenshot = {
                            emptyLasso = null
                            session.view?.clearLoop()
                            val st = session.viewport.state
                            val ox = session.doc.pageLeft(el.page)
                            shot = ShotRequest(
                                el.page, el.bounds.inset(4f), el.outline,
                                st.docToScreenX(ox + el.bounds.right) + 10f, st.docToScreenY(el.page.top + el.bounds.centerY),
                                left = st.docToScreenX(ox + el.bounds.left) - 10f, top = st.docToScreenY(el.page.top + el.bounds.top) - 10f,
                            )
                        },
                    )
                }
                if (screenShotOn) {
                    ScreenshotOverlay(
                        initial = screenShot,
                        render = { f, q ->
                            vm.renderScreen(
                                session.viewport.state, android.graphics.RectF(f.left, f.top, f.right, f.bottom), q,
                                com.badnotes.ink.render.deskColor(),
                            )
                        },
                        onDone = { message ->
                            screenShotOn = false; screenShot = null
                            if (message != null) scope.launch { snackbar.showSnackbar(message) }
                        },
                        vm = vm,
                    )
                }
                shot?.let { req ->
                    ScreenshotCard(req, vm) { message ->
                        shot = null
                        if (message != null) scope.launch { snackbar.showSnackbar(message) }
                    }
                }
                cropTarget?.let { (page, img) ->
                    CropDialog(
                        img,
                        onDone = { crop, clip -> cropTarget = null; session.editor.cropImage(page, img, crop, clip) },
                        onDismiss = { cropTarget = null },
                    )
                }
                PageSlider(
                    session.view, viewTick, currentPage, session.doc.pages.size,
                    onTap = { goToOpen = true },
                    modifier = Modifier.fillMaxSize(),
                )
                androidx.compose.runtime.SideEffect { session.view?.pullToAdd = !readingMode }
                AddPagePill(
                    pullProgress, pullReady, session.view?.scrollsSideways == true,
                    if (session.view?.scrollsSideways == true) Modifier.align(Alignment.CenterEnd).clearOfToolbar(chrome).padding(end = 16.dp)
                    else Modifier.align(Alignment.BottomCenter).clearOfToolbar(chrome).padding(bottom = 24.dp),
                )
                TapToAddHint(
                    when {
                        textEdit != null || selection != null -> null
                        tools.tool == com.badnotes.ink.model.Tool.TEXT -> "Tap to add a text box."
                        tools.tool == com.badnotes.ink.model.Tool.STICKY -> "Tap to add a sticky note."
                        else -> null
                    },
                    onClose = { vm.setTools(tools.copy(tool = vm.backFrom(tools.tool))) },
                    modifier = Modifier.align(Alignment.BottomCenter).clearOfToolbar(chrome).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                )
                val offer by com.badnotes.ink.engine.Clipboard.offer.collectAsState()
                PastePill(
                    offer?.takeIf { textEdit == null },
                    onPaste = {
                        com.badnotes.ink.engine.Clipboard.offer.value = null
                        pasteInView(session)
                    },
                    onClose = { com.badnotes.ink.engine.Clipboard.offer.value = null },
                    modifier = Modifier.align(Alignment.TopCenter).clearOfToolbar(chrome).padding(top = 12.dp),
                )
                val loaded = player
                val loadedRec = loaded?.let { recordings.getOrNull(it.index) }
                if (loaded != null && loadedRec != null && !(pagesOpen && pagesAudio) && selection == null) {
                    PlayerBar(
                        audio, loaded, loadedRec, loaded.index, playbackMode,
                        onOpen = { pagesOpen = true; pagesAudio = true },
                        onClose = vm::stopPlaying,
                        modifier = Modifier.align(Alignment.TopCenter).clearOfToolbar(chrome).padding(top = 12.dp),
                    )
                }
                // the pages panel slides in over the note's left side on a spring: the note isn't
                // squeezed narrower frame by frame (that re-laid out the canvas and stuttered)
                androidx.compose.animation.AnimatedVisibility(
                    visible = pagesOpen,
                    enter = androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 520f)) { -it } +
                        androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(140)),
                    exit = androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.spring(dampingRatio = 1f, stiffness = 700f)) { -it } +
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160, delayMillis = 60)),
                    modifier = Modifier.align(Alignment.CenterStart).fillMaxHeight(),
                ) {
                    PagesPanel(
                        session, previews, currentPage,
                        onGo = { i -> session.view?.scrollToPage(i); currentPage = i },
                        onAddAfter = { i -> addPageAfter(i) },
                        onClose = { pagesOpen = false },
                        onExport = { ps -> chosenPages = ps; shareOpen = true },
                        recordings = recordings,
                        onPlay = vm::play,
                        showAudio = pagesAudio,
                        audio = {
                            RecordingsPanel(
                                audio = audio,
                                recordings = recordings,
                                player = player,
                                recording = live != null,
                                mode = playbackMode,
                                onMode = vm::setPlaybackMode,
                                onPlay = vm::play,
                                onRecord = { toggleRecording() },
                                onClose = { pagesOpen = false },
                                embedded = true,
                            )
                        },
                        modifier = Modifier.shadow(18.dp, RectangleShape, ambientColor = Color(0x33000000), spotColor = Color(0x33000000)),
                    )
                }
                textEdit?.let { te ->
                    TextEditorOverlay(te, session, tools, viewTick, onChange = vm::updateText, onDone = vm::finishText, onWidth = vm::setTextWidth)
                }
                // BadNotes' bar while typing: the text bar (for a text box) and Done. Drawn over the
                // text overlay, whose tap-anywhere-to-finish layer used to swallow its taps.
                val typing = textEdit
                val voice = rememberVoiceTyping(
                    read = { vm.textEdit.value?.text ?: "" },
                    write = { vm.updateText(it) },
                )
                if (typing != null) Column(
                    Modifier.align(Alignment.TopCenter).clearOfToolbar(chrome).padding(top = 8.dp, start = 8.dp, end = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val shape = RoundedCornerShape(16.dp)
                    val cc = com.badnotes.ink.ui.theme.BnTheme.colors
                    Row(
                        Modifier
                            .shadow(4.dp, shape, ambientColor = Color(0x73000000), spotColor = Color(0x73000000))
                            .background(cc.surface, shape).padding(4.dp)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (typing.sticky == null) {
                            // with the text tool the sub-bar already shows these: once is enough
                            if (!(tools.tool == com.badnotes.ink.model.Tool.TEXT && chrome.showsTools)) {
                                TextBarChips(tools, { p, an -> chromeActions.onPanel(p, an) }, typingAnchors)
                                Box(Modifier.padding(6.dp).size(1.dp, 22.dp).background(cc.divider))
                            }
                            // voice typing (BadNotes): mic, and English / Hindi
                            val red = Color(0xFFD93A2B)
                            Box(
                                Modifier.height(36.dp).widthIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
                                    .background(if (voice.listening) Color(0x33D93A2B) else Color.Transparent)
                                    .clickable(onClickLabel = if (voice.listening) "Stop voice typing" else "Voice typing") { voice.toggle() }
                                    .padding(horizontal = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    if (voice.listening) androidx.compose.material.icons.Icons.Filled.Mic else androidx.compose.material.icons.Icons.Filled.MicNone,
                                    null, Modifier.size(21.dp), tint = if (voice.listening) red else cc.text2,
                                )
                            }
                            Box(
                                Modifier.height(36.dp).widthIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable(onClickLabel = "Language") { voice.hindi = !voice.hindi }.padding(horizontal = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (voice.hindi) "हिं" else "EN",
                                    style = androidx.compose.ui.text.TextStyle(color = cc.text2, fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                                )
                            }
                            Box(Modifier.padding(6.dp).size(1.dp, 22.dp).background(cc.divider))
                        }
                        Box(
                            Modifier.height(36.dp).widthIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
                                .clickable(onClickLabel = "Done") { vm.finishText() }.padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) { Icon(androidx.compose.material.icons.Icons.Filled.Check, "Done", Modifier.size(21.dp), tint = cc.text2) }
                    }
                    // what voice typing says (no microphone, nothing heard…), above the keyboard
                    voice.message?.let { m ->
                        Text(
                            m, Modifier.padding(top = 6.dp).shadow(3.dp, RoundedCornerShape(10.dp))
                                .background(cc.surface, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                            style = com.badnotes.ink.ui.theme.BnType.caption.copy(color = cc.text),
                        )
                    }
                }
                if (zoomOpen && canvasH > 0) {
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    val bottom = if (paletteTop > 0f) paletteTop else canvasH - with(density) { 150.dp.toPx() }
                    val total = minOf(with(density) { 300.dp.toPx() }, canvasH * 0.42f)
                    val bar = with(density) { 44.dp.toPx() }
                    val barTop = bottom - total
                    val areaTop = barTop + bar
                    val areaH = (bottom - areaTop).toInt().coerceAtLeast(1)
                    LaunchedEffect(areaTop, areaH, canvasW) { session.view?.setZoomArea(0f, areaTop, canvasW, areaH) }
                    ZoomBar(
                        percent = zoomPct, autoAdvance = autoAdvance,
                        onLeft = { session.view?.zoomStep(-1) },
                        onRight = { session.view?.zoomStep(1) },
                        onNextLine = { session.view?.zoomNextLine() },
                        onZoomOut = { session.view?.zoomBy(1.25f) },
                        onZoomIn = { session.view?.zoomBy(1f / 1.25f) },
                        onAutoAdvance = { session.view?.zoomAutoAdvance(it) },
                        onClose = { session.view?.closeZoom() },
                        modifier = Modifier.offset { androidx.compose.ui.unit.IntOffset(0, barTop.roundToInt()) }.fillMaxWidth().height(44.dp),
                    )
                }
                rulerMenu?.let { at ->
                    RulerMenu(
                        at, inches = session.view?.ruler?.inches == true,
                        onAngle = { rulerMenu = null; rulerAngle = true },
                        onCenter = { rulerMenu = null; session.view?.let { it.ruler.centerOn(it.width, it.height); it.refresh() } },
                        onHide = { rulerMenu = null; rulerShown = false; session.view?.showRuler(false) },
                        onUnits = { rulerMenu = null; session.view?.let { it.ruler.inches = !it.ruler.inches; it.refresh() } },
                        onDismiss = { rulerMenu = null },
                    )
                }
                TimeUpBanner(Modifier.align(Alignment.TopCenter).clearOfToolbar(chrome).padding(top = 12.dp))
                searchState?.let { st ->
                    if (!searchOpen && !readingMode) SearchPill(
                        st,
                        onStep = { by ->
                            if (st.hits.isNotEmpty()) {
                                val i = ((st.index + by) % st.hits.size + st.hits.size) % st.hits.size
                                searchState = SearchState(st.query, st.hits, i)
                                showSearchHit(st.hits[i])
                            }
                        },
                        onList = { searchOpen = true },
                        onClose = { searchState = null; session.view?.clearSearchHit() },
                        modifier = Modifier.align(Alignment.TopCenter).clearOfToolbar(chrome).padding(top = 12.dp),
                    )
                }
                presenting?.let { pm ->
                    PresentingPill(
                        pm, onSwitch = { shareOpen = true }, onStop = { stopPresenting() },
                        modifier = Modifier.align(Alignment.TopEnd).clearOfToolbar(chrome).padding(top = 12.dp, end = 12.dp),
                    )
                }
                quiz?.let { q ->
                    // quizTick: the bar shows the quiz's progress afresh after each card
                    androidx.compose.runtime.key(quizTick) { TapeQuizBar(
                        q.done, q.total, quizRevealed,
                        onReveal = { revealCard() }, onAnswer = { answerCard(it) }, onClose = { endQuiz() },
                        modifier = Modifier.align(Alignment.BottomCenter).clearOfToolbar(chrome).padding(start = 8.dp, end = 8.dp, bottom = 12.dp),
                    ) }
                }


                if (readingMode) ReadingTools(session.view, readingBar, pageLabel, onExit = { readingMode = false })
                if (!readingMode) {
                    FloatingToolbar(
                        chrome, tools, lastPen, chromeActions, subBarAnchors, insertAnchor, panel == ChromePanel.Insert,
                        onBarTop = { top -> paletteTop = if (top >= 0f) top else canvasH - with(density8) { 8.dp.toPx() } },
                    )
                    UndoPill(
                        canUndo, canRedo, session.editor::undo, session.editor::redo,
                        Modifier.align(Alignment.TopEnd).clearOfToolbar(chrome, top = false).padding(top = 14.dp, end = 16.dp),
                    )
                    val rec = live
                    if (rec != null) Box(Modifier.align(Alignment.TopEnd).clearOfToolbar(chrome, top = false).padding(top = 70.dp, end = 16.dp)) {
                        RecordingPill(rec, onStop = vm::stopRecording)
                    }
                }
                // "12 of 24 · 100%", quiet in the corner (above the exit button in reading mode)
                if (session.doc.isBoard && !readingMode && presenting == null) BoardMiniMap(
                    session, Modifier.align(Alignment.BottomEnd).clearOfToolbar(chrome).navigationBarsPadding().padding(end = 16.dp, bottom = 16.dp),
                )
                else if (session.doc.pages.isNotEmpty() && presenting == null) PageCorner(
                    currentPage + 1, session.doc.pages.size, zoom, onZoom = { session.view?.toggleZoom() },
                    Modifier.align(Alignment.BottomEnd).clearOfToolbar(chrome).navigationBarsPadding()
                        .padding(end = 36.dp, bottom = if (readingMode) 72.dp else 8.dp),
                )
            }
            reference?.let { uri ->
                ReferencePanel(uri, onClose = { reference = null }, modifier = Modifier.weight(0.6f).fillMaxHeight())
            }
        }
    }

    // ---------- toolbar drag, More, and the tool panels (BadNotes) ----------
    ToolbarDragLayer(chrome, tools, lastPen)
    com.badnotes.ink.ui.components.BnBannerHost(snackbar)
    val morePageOf = moreOf
    val moreLive = androidx.compose.runtime.rememberUpdatedState(
        MoreActions(
            pageNumber = (morePageOf?.index ?: 0) + 1,
            pageCount = session.doc.pages.size,
            favorite = morePageOf?.favorite == true,
            onFavorite = { on -> morePageOf?.let { session.editor.setFavorite(it, on) } },
            onCopyPage = {
                morePageOf?.let { p -> session.editor.duplicatePage(p) { copy -> session.view?.post { session.view?.scrollToPage(copy.index) } } }
            },
            onRotate = { cw -> morePageOf?.let { session.editor.rotatePage(it, cw) } },
            // saving your own templates is BadNotes Pro
            onSaveTemplate = { if (com.badnotes.ink.pro.Pro.require(com.badnotes.ink.pro.ProFeature.TEMPLATES)) saveTemplateOf = morePageOf?.index },
            onChangeTemplate = { templateOpen = true },
            onGoToPage = { goToOpen = true },
            onDeleteSpecific = { deleteSpecificOf = morePageOf },
            onClearPage = { confirmClear = true },
            onTrashPage = { confirmTrash = morePageOf },
            fullScreen = fullScreen,
            onFullScreen = { fullScreen = !fullScreen },
            horizontal = session.doc.horizontalScroll ?: EditorPrefs.horizontal(context),
            onScrollDirection = { h, forAll ->
                if (forAll) {
                    EditorPrefs.setHorizontal(context, h)
                    session.view?.horizontalByDefault = h
                }
                session.doc.horizontalScroll = h
                layoutChanged()
            },
            twoPages = if (session.view?.twoPagesFit() == true) session.doc.twoPages else null,
            onTwoPages = { on -> session.doc.twoPages = on; layoutChanged() },
            cover = session.doc.coverAlone,
            onCover = { on -> session.doc.coverAlone = on; layoutChanged() },
            fingerDraws = tools.fingerDraws,
            onFingerDraws = { vm.tools.value = tools.copy(fingerDraws = !tools.fingerDraws) },
            hud = showHud,
            onHud = { showHud = !showHud },
            onReferenceImage = { pickReference.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onTapeQuiz = { beginQuiz() },
            onVersionHistory = { versionsOpen = true },
            onTags = { tagsOpen = true },
            onSplitView = onSplitView,
            splitOpen = splitOpen,
        ),
    )
    com.badnotes.ink.ui.components.BnToolPanel(menu, moreAnchor, onDismiss = { menu = false }) { morePage(moreLive) }
    ToolPanels(
        panel = panel,
        anchor = panelAnchor,
        setPanel = { panel = it },
        tools = tools,
        setTools = vm::setTools,
        insertAnchor = insertAnchor,
        stickers = { onClose ->
            StickerPanel(
                mine = myStickers,
                onBuiltIn = { onClose(); vm.insertSticker(it) },
                onMine = { onClose(); vm.insertMySticker(it) },
                onAdd = { pickSticker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onRemove = vm::removeMySticker,
            )
        },
        onOpenStickers = { vm.loadMyStickers() },
        insert = { onClose, openStickers ->
            InsertPanelContent(
                onPhoto = { onClose(); pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onCamera = { onClose(); openCamera() },
                onSticker = openStickers,
                onSticky = { onClose(); vm.setTools(tools.copy(tool = com.badnotes.ink.model.Tool.STICKY)) },
                onTextBox = { onClose(); vm.setTools(tools.copy(tool = com.badnotes.ink.model.Tool.TEXT)) },
                onRecordings = { onClose(); pagesOpen = true; pagesAudio = true; currentPage = session.viewport.currentPage() },
                ruler = rulerShown,
                onRuler = { onClose(); rulerShown = !rulerShown; session.view?.showRuler(rulerShown) },
                zoomWindow = zoomOpen,
                onZoomWindow = { onClose(); if (zoomOpen) session.view?.closeZoom() else session.view?.openZoom() },
                timerOn = TimeKeeper.countdown.collectAsState().value != null || TimeKeeper.stopwatch.collectAsState().value != null,
                onTimer = { onClose(); timerOpen = true },
                onCustomize = { onClose(); customizeOpen = true },
            )
        },
        onClearPage = { confirmClear = true },
        onRemoveAllTape = {
            session.doc.pages.getOrNull(session.viewport.currentPage())?.let { session.editor.removeAllTape(it) }
        },
        lowLatency = lowLatency,
        onLowLatency = { on ->
            lowLatency = on
            com.badnotes.ink.render.LowLatencySupport.setUserEnabled(context, on)
            scope.launch { snackbar.showSnackbar("Reopen the note to apply") }
        },
    )

    // Settings > Editor > Ask for a name: a new, still-unnamed, empty note asks for one on open.
    if (naming) com.badnotes.ink.ui.home.RenameNoteDialog(
        "", title = "Name this note", saveLabel = "Save", icon = null,
        onSave = { t -> naming = false; shownTitle = t; scope.launch { vm.repository.rename(session.doc.id, t) } },
        onDismiss = { naming = false },
    )
    if (customizeOpen) ToolbarCustomizer(chrome) { customizeOpen = false }
    if (tagsOpen) TagsDialog(session.doc.id, session.doc.title) { tagsOpen = false }
    if (versionsOpen) VersionHistoryDialog(
        noteId = noteId, title = session.doc.title,
        onRestore = { v -> vm.restoreVersion(v) { versionsOpen = false; onReopen() } },
        onOpenCopy = { v -> vm.openVersionCopy(v) { id -> versionsOpen = false; onOpenNote(id) } },
        onDismiss = { versionsOpen = false },
    )

    if (recordDialog) {
        RecordOptionsDialog(
            initial = remember { RecordingPrefs.load(context) },
            onStart = { recordDialog = false; beginRecording(it) },
            onDismiss = { recordDialog = false },
        )
    }

    if (timerOpen) TimerDialog(onDismiss = { timerOpen = false })
    if (rulerAngle) {
        var text by remember { mutableStateOf(session.view?.ruler?.degrees?.toString() ?: "0") }
        val setAngle = {
            rulerAngle = false
            text.toFloatOrNull()?.let { d -> session.view?.let { it.ruler.setDegrees(d); it.refresh() } }
            Unit
        }
        com.badnotes.ink.ui.components.BnAlertDialog(
            onDismiss = { rulerAngle = false }, title = "Set angle", confirmLabel = "Set", onConfirm = setAngle,
        ) {
            com.badnotes.ink.ui.components.BnTextField(
                text, { text = it.filter { c -> c.isDigit() || c == '.' || c == '-' }.take(6) },
                hint = "Degrees", autofocus = true, number = true, onSubmit = setAngle,
            )
        }
    }

    if (addMenu) {
        val cur = session.doc.pages.getOrNull(session.viewport.currentPage())
        AddPageMenu(addAnchor.rect, cur, previews, hasScan = true, pick = ::onAddPick, onDismiss = { addMenu = false })
    }
    if (addTemplateOpen) {
        val like = addTarget?.second
        TemplateSheet(
            current = like?.paper?.takeIf { like.pdfPageIndex < 0 } ?: com.badnotes.ink.model.Paper.CLASSIC,
            newNotebook = false,
            repo = vm.repository,
            onApply = { choice ->
                addTemplateOpen = false
                val (at, l) = addTarget ?: return@TemplateSheet
                addTarget = null
                com.badnotes.ink.ui.editor.TemplatePrefs.addRecent(context, choice.paper)
                vm.addTemplatePage(choice.paper, at, l, goToAdded)
            },
            onDismiss = { addTemplateOpen = false; addTarget = null },
            addPage = true,
        )
    }

    if (templateOpen) {
        val pageIndex = remember { session.viewport.currentPage() }
        val page = session.doc.pages.getOrNull(pageIndex)
        TemplateSheet(
            current = page?.paper ?: com.badnotes.ink.model.Paper.CLASSIC,
            newNotebook = false,
            repo = vm.repository,
            onSavePage = { name -> vm.savePageAsTemplate(pageIndex, name) },
            onApply = { choice ->
                templateOpen = false
                if (page != null && page.pdfPageIndex >= 0 && !choice.allPages) {
                    scope.launch { snackbar.showSnackbar("PDF pages keep their PDF; templates go on notebook pages") }
                } else vm.changeTemplate(choice, pageIndex)
            },
            onDismiss = { templateOpen = false },
        )
    }

    if (searchOpen) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { searchOpen = false; searchState = null; session.view?.clearSearchHit() },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            SearchPanel(
                session.search,
                initialQuery = searchState?.query ?: "",
                initialSelected = searchState?.index ?: 0,
                onPick = { hits, i, q ->
                    searchOpen = false
                    searchState = SearchState(q, hits, i)
                    showSearchHit(hits[i])
                },
                onLanguages = { languagesDialog = true },
                // Cancel (or tapping outside) ends the search: the pill and the lit words go too
                onDismiss = { searchOpen = false; searchState = null; session.view?.clearSearchHit() },
            )
        }
    }
    if (quizAsk) {
        val saved = remember { com.badnotes.ink.engine.QuizStore.saved(context, noteId)?.keepOnly { tapeOf(it) != null }?.takeIf { !it.finished } }
        StartQuizDialog(
            cards = allCards().size,
            left = saved?.let { it.total - it.done },
            onStart = { shuffle -> allCards().let { startQuiz(com.badnotes.ink.engine.TapeQuiz(if (shuffle) it.shuffled() else it)) } },
            onResume = { saved?.let { startQuiz(it) } },
            onDismiss = { quizAsk = false },
        )
    }
    if (shareOpen) {
        ShareExportDialog(
            pageCount = session.doc.pages.size,
            presenting = presenting,
            chosen = chosenPages?.size,
            initial = choosePick,
            onExport = { f, which, paper, action ->
                val pages = when (which) {
                    ExportPages.THIS_PAGE -> listOfNotNull(pageInView())
                    ExportPages.CHOSEN -> chosenPages.orEmpty().filter { it in session.doc.pages }
                    ExportPages.ALL -> session.doc.pages.toList()
                }
                chosenPages = null
                choosePick = null
                runExport(f, pages, paper, action)
            },
            onChoosePages = { f, paper -> shareOpen = false; choosePick = f to paper; choosing = true },
            onPresent = { present(it) },
            onDismiss = { shareOpen = false; chosenPages = null; choosePick = null },
        )
    }
    if (choosing) {
        ChoosePagesDialog(
            session.doc.pages.toList(), previews,
            onDone = { chosen -> choosing = false; chosenPages = chosen; shareOpen = true },
            onDismiss = { choosing = false; shareOpen = true },
        )
    }
    exportProgress?.let { (label, d, n) -> ExportProgressDialog(label, d, n) }
    connectFor?.let { m ->
        ConnectScreenDialog(
            m,
            onCast = {
                connectFor = null
                waitingFor = if (m == com.badnotes.ink.export.PresentMode.EVERYTHING) null else m
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_CAST_SETTINGS)) }
                    .onFailure { runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS)) } }
            },
            onDismiss = { connectFor = null },
        )
    }
    if (languagesDialog) {
        HandwritingLanguagesDialog { changed ->
            languagesDialog = false
            if (changed) vm.indexHandwriting()
        }
    }

    if (scrollDialog) {
        ScrollDirectionDialog(
            horizontal = session.doc.horizontalScroll ?: EditorPrefs.horizontal(context),
            onPick = { h, forAll ->
                scrollDialog = false
                if (forAll) {
                    EditorPrefs.setHorizontal(context, h)
                    session.view?.horizontalByDefault = h
                }
                session.doc.horizontalScroll = h
                layoutChanged()
            },
            onDismiss = { scrollDialog = false },
        )
    }

    if (goToOpen) {
        var text by remember { mutableStateOf("") }
        val total = session.doc.pages.size
        val go = {
            goToOpen = false
            text.toIntOrNull()?.let { n -> session.view?.scrollToPage((n - 1).coerceIn(0, total - 1)) }
            Unit
        }
        com.badnotes.ink.ui.components.BnAlertDialog(
            onDismiss = { goToOpen = false }, title = "Jump to page", confirmLabel = "Go", onConfirm = go,
        ) {
            com.badnotes.ink.ui.components.BnTextField(
                text, { text = it.filter(Char::isDigit).take(5) },
                hint = "1 - $total", autofocus = true, number = true,
                imeAction = androidx.compose.ui.text.input.ImeAction.Go, onSubmit = go,
            )
        }
    }

    confirmTrash?.let { page ->
        com.badnotes.ink.ui.components.BnAlertDialog(
            onDismiss = { confirmTrash = null },
            title = "Move this page to trash?",
            text = "You can put it back from Pages, under Trash.",
            confirmLabel = "Move to trash",
            onConfirm = { confirmTrash = null; session.editor.trashPage(page) },
        )
    }

    saveTemplateOf?.let { index ->
        SaveTemplateDialog(
            initial = "Page ${index + 1}",
            onSave = { name, withInk ->
                saveTemplateOf = null
                scope.launch {
                    val f = vm.savePageAsTemplate(index, name.ifBlank { "Page ${index + 1}" }, withInk)
                    snackbar.showSnackbar(if (f != null) "Saved to My templates" else "Could not save the template")
                }
            },
            onDismiss = { saveTemplateOf = null },
        )
    }

    deleteSpecificOf?.let { page ->
        DeleteSpecificDialog(
            session.editor, page,
            onEmpty = { deleteSpecificOf = null; scope.launch { snackbar.showSnackbar("This page is empty") } },
            onDone = { deleteSpecificOf = null },
        )
    }

    if (confirmClear) {
        // BadNotes asks only when there is something to clear
        val clearing = session.doc.pages.getOrNull(session.viewport.currentPage())
        if (clearing == null || (clearing.inks.isEmpty() && clearing.objects.isEmpty())) {
            LaunchedEffect(Unit) { confirmClear = false }
        } else com.badnotes.ink.ui.components.BnAlertDialog(
            onDismiss = { confirmClear = false },
            title = "Clear this page?",
            text = "All writing and images on it are removed. You can undo this.",
            confirmLabel = "Clear",
            onConfirm = {
                confirmClear = false
                penPanel = false
                session.doc.pages.getOrNull(session.viewport.currentPage())?.let { session.editor.clearPage(it) }
            },
        )
    }
}

@Composable
private fun PerfHud(session: EditorSession, modifier: Modifier) {
    var text by remember { mutableStateOf("") }
    LaunchedEffect(session) {
        while (true) {
            val v = session.view
            val hz = v?.display?.refreshRate ?: 0f
            text = "display %.0f Hz · scene %.1f ms · quality %s\n".format(hz, session.quality.lastRenderMs, session.quality.level.name) +
                com.badnotes.ink.render.InkStats.summary()
            delay(300)
        }
    }
    Text(
        text,
        modifier.background(Color(0xCC000000), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        color = Color.White,
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
    )
}

/**
 * The text field shown over a text box (or a sticky note, with the note's paper behind it)
 * while typing, at its place and zoom. Taps outside it (or Back) finish. For a text box the
 * palette stays usable above it for colour and size.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TextEditorOverlay(
    te: EditorViewModel.TextEdit,
    session: EditorSession,
    tools: com.badnotes.ink.model.ToolState,
    viewTick: Int,
    onChange: (String) -> Unit,
    onDone: () -> Unit,
    /** The box's width (page units) dragged by its side handle: where its lines wrap. */
    onWidth: (Float) -> Unit,
) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    // Side handle: while it is dragged the box is exactly as wide as where it wraps.
    var widthDrag by remember { mutableStateOf(false) }
    var fieldWidth by remember { mutableFloatStateOf(0f) }
    val currentOnWidth by androidx.compose.runtime.rememberUpdatedState(onWidth)
    // Re-read on every view move (viewTick), so a pan/zoom/keyboard re-places the field.
    val st = remember(viewTick) { session.viewport.state }
    val ox = st.docToScreenX(session.doc.pageLeft(te.page) + te.x)
    val oy = st.docToScreenY(te.page.top + te.y)
    val note = te.sticky
    val fontPx = (if (note != null) note.textSize else tools.sizeOf(com.badnotes.ink.model.Tool.TEXT)) * st.scale
    val textColor = if (note != null) com.badnotes.ink.model.StickyItem.TEXT_COLOR else tools.color
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(te.page, te.original, note) { focus.requestFocus() }
    var fieldHeight by remember { mutableFloatStateOf(0f) }
    // Keep the box above the keyboard: when its bottom (it grows as lines are typed) is hidden
    // by the keyboard, scroll the page up by that much. Measured against the keyboard's final
    // height, not its height during the slide-in: scrolling on every animation frame, before
    // the field had moved, added up and pushed the box off the top of the screen.
    val view = androidx.compose.ui.platform.LocalView.current
    val imeTarget = androidx.compose.foundation.layout.WindowInsets.imeAnimationTarget.getBottom(density)
    var fieldBottom by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(imeTarget, fieldBottom) {
        if (fieldBottom <= 0f || imeTarget <= 0) return@LaunchedEffect
        val visibleBottom = (view.rootView.height - imeTarget).toFloat()
        val over = fieldBottom + with(density) { 24.dp.toPx() } - visibleBottom
        if (over > 1f) {
            session.viewport.panBy(0f, -over)
            session.view?.requestScene()
        }
    }
    androidx.activity.compose.BackHandler(onBack = onDone)
    Box(
        Modifier.fillMaxSize().pointerInput(te.page, te.original, note) {
            detectTapGestures { onDone() }
        },
    ) {
        if (note != null) {
            // The note's paper, growing with the text like the note will.
            val b = note.box
            val pad = (com.badnotes.ink.model.StickyItem.insetTop(b.width, note.style) + com.badnotes.ink.model.StickyItem.insetBottom(b.width, note.style)) / 2f * st.scale
            Box(
                Modifier
                    .offset {
                        androidx.compose.ui.unit.IntOffset(
                            st.docToScreenX(session.doc.pageLeft(te.page) + b.left).roundToInt(),
                            st.docToScreenY(te.page.top + b.top).roundToInt(),
                        )
                    }
                    .width(with(density) { (b.width * st.scale).toDp() })
                    .height(with(density) { maxOf(b.height * st.scale, fieldHeight + 2 * pad).toDp() })
                    .background(Color(note.color), RoundedCornerShape(2.dp))
                    // A tap on the paper keeps typing (doesn't finish).
                    .pointerInput(note) { detectTapGestures { focus.requestFocus() } },
            )
        }
        androidx.compose.foundation.text.BasicTextField(
            value = te.text,
            onValueChange = onChange,
            textStyle = run {
                // typed as it will look: the box's font, style and alignment
                val f = if (note == null) tools.textFormat else com.badnotes.ink.model.TextFormat()
                androidx.compose.ui.text.TextStyle(
                    color = Color(textColor),
                    fontSize = with(density) { fontPx.toSp() },
                    fontFamily = if (f.font != null) androidx.compose.ui.text.font.FontFamily(com.badnotes.ink.model.TextFonts.typeface(f.font, f.bold, f.italic)) else null,
                    fontWeight = if (f.bold && f.font == null) androidx.compose.ui.text.font.FontWeight.Bold else null,
                    fontStyle = if (f.italic && f.font == null) androidx.compose.ui.text.font.FontStyle.Italic else null,
                    textDecoration = androidx.compose.ui.text.style.TextDecoration.combine(
                        listOfNotNull(
                            if (f.underline) androidx.compose.ui.text.style.TextDecoration.Underline else null,
                            if (f.strike) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                        ),
                    ),
                    textAlign = when (f.align) {
                        com.badnotes.ink.model.TextFormat.ALIGN_CENTER -> androidx.compose.ui.text.style.TextAlign.Center
                        com.badnotes.ink.model.TextFormat.ALIGN_RIGHT -> androidx.compose.ui.text.style.TextAlign.End
                        else -> androidx.compose.ui.text.style.TextAlign.Start
                    },
                    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                )
            },
            cursorBrush = androidx.compose.ui.graphics.SolidColor(com.badnotes.ink.ui.theme.BnTheme.colors.accent),
            decorationBox = { inner ->
                // BadNotes' hint in an empty box
                Box {
                    if (te.text.isEmpty() && note == null) Text(
                        "Type something here",
                        style = androidx.compose.ui.text.TextStyle(
                            color = Color(0x88000000), fontSize = with(density) { fontPx.toSp() },
                            platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
                        ),
                        maxLines = 1, softWrap = false,
                    )
                    inner()
                }
            },
            modifier = Modifier
                .offset { androidx.compose.ui.unit.IntOffset(ox.roundToInt(), oy.roundToInt()) }
                .then(
                    if (note != null) {
                        // Fills the note's width, like its text on the page.
                        Modifier.width(with(density) { (te.width * st.scale).toDp() })
                    } else if (widthDrag) {
                        Modifier.width(with(density) { (te.width * st.scale).toDp() }).border(1.dp, com.badnotes.ink.ui.theme.BnTheme.colors.accent.copy(alpha = 0.5f))
                    } else {
                        // As wide as the text typed so far, up to where it wraps (same as on the page).
                        Modifier
                            .widthIn(min = with(density) { fontPx.toDp() }, max = with(density) { (te.width * st.scale).toDp() })
                    },
                )
                .onGloballyPositioned {
                    fieldBottom = it.boundsInWindow().bottom
                    fieldHeight = it.size.height.toFloat()
                    fieldWidth = it.size.width.toFloat()
                }
                .focusRequester(focus),
        )
        if (note == null && fieldWidth > 0f) {
            // Drag the box's right side: wider or narrower, the text wraps to it as it moves.
            val touch = with(density) { 32.dp.toPx() }
            val hx = ox + fieldWidth
            val hy = oy + fieldHeight / 2f
            val scale = st.scale
            Box(
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset((hx - touch / 2).roundToInt(), (hy - touch / 2).roundToInt()) }
                    .size(32.dp)
                    // A plain tap on the handle doesn't finish the text (the tap behind it would).
                    .pointerInput(Unit) { detectTapGestures { } }
                    .pointerInput(te.page, te.original) {
                        var w = 0f
                        detectDragGestures(
                            onDragStart = {
                                // From the width shown (the box hugs short text), not the wrap width.
                                w = fieldWidth / scale
                                widthDrag = true
                                currentOnWidth(w)
                            },
                            onDragEnd = { widthDrag = false },
                            onDragCancel = { widthDrag = false },
                        ) { change, drag ->
                            change.consume()
                            w += drag.x / scale
                            currentOnWidth(w)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(14.dp)
                        .background(Color.White, androidx.compose.foundation.shape.CircleShape)
                        .border(2.dp, com.badnotes.ink.ui.theme.BnTheme.colors.accent, androidx.compose.foundation.shape.CircleShape),
                )
            }
        }
    }
}

/** A point on a page and on screen (long press menu). */
data class PagePoint(val page: com.badnotes.ink.model.Page, val x: Float, val y: Float, val sx: Float, val sy: Float)

/** An area of a page and where to show its menu on screen. */
data class AreaPoint(
    val page: com.badnotes.ink.model.Page,
    val bounds: com.badnotes.ink.model.Bounds,
    val sx: Float,
    val sy: Float,
    val outline: FloatArray? = null,
)

/** Upright box around a loop (x, y interleaved). */
fun outlineBounds(o: FloatArray): com.badnotes.ink.model.Bounds {
    var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
    for (i in 0 until o.size / 2) {
        l = minOf(l, o[2 * i]); r = maxOf(r, o[2 * i]); t = minOf(t, o[2 * i + 1]); b = maxOf(b, o[2 * i + 1])
    }
    return com.badnotes.ink.model.Bounds(l, t, r, b)
}


/** The Pen button's pen, kept for the whole app session like BadNotes' (not per note). */
private object LastPen {
    var tool = com.badnotes.ink.model.Tool.FOUNTAIN
}

/** What the paste pill says after copying [sel]. */
private fun copiedSummary(sel: com.badnotes.ink.engine.Selection): String =
    com.badnotes.ink.engine.Clipboard.summary(
        sel.items.size, sel.objects.count { it is com.badnotes.ink.model.ShapeItem }, sel.objects.size,
    )

/** Pastes in the middle of the part of the current page that is on screen (BadNotes' paste pill). */
private fun pasteInView(session: EditorSession) {
    val st = session.viewport.state
    val page = session.doc.pages.getOrNull(session.viewport.currentPage()) ?: return
    val left = session.doc.pageLeft(page)
    val v = st.visibleDoc()
    val l = maxOf(v[0], left); val r = minOf(v[2], left + page.width)
    val t = maxOf(v[1], page.top); val b = minOf(v[3], page.top + page.height)
    val x = (if (r > l) (l + r) / 2f else left + page.width / 2f) - left
    val y = (if (b > t) (t + b) / 2f else page.top + page.height / 2f) - page.top
    session.editor.paste(page, x, y)
}

/**
 * Which note's editor has drawn its first frame of pages. Home stays over a note being opened
 * until then, so opening goes straight from the desk to the painted page (no blank frames).
 */
object EditorPaint {
    val shown = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    fun painted(noteId: String) { shown.value = noteId }
}
