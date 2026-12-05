package com.badnotes.ink.ui.home

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.badnotes.ink.data.Favorites
import com.badnotes.ink.data.NoteInfo
import com.badnotes.ink.data.Folder
import com.badnotes.ink.data.Folders
import com.badnotes.ink.data.FolderStyle
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.data.NoteTags
import com.badnotes.ink.data.Recents
import com.badnotes.ink.data.Trash
import com.badnotes.ink.data.TrashEntry
import com.badnotes.ink.data.LockMath
import com.badnotes.ink.ui.editor.ExportAction
import com.badnotes.ink.ui.editor.ExportFormat
import com.badnotes.ink.data.NoteLocks
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnPopover
import com.badnotes.ink.ui.components.BnSegment
import com.badnotes.ink.ui.components.BnSegmented
import com.badnotes.ink.ui.components.BnTextField
import com.badnotes.ink.ui.components.bnAnchor
import com.badnotes.ink.ui.editor.TagDot
import com.badnotes.ink.ui.editor.TagsDialog
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt

/** The home tabs (BadNotes' dock: Desk, Recent, Favorites; Trash opens from the profile menu). */
private enum class HomeTab(val label: String, val icon: ImageVector?) {
    Desk("Desk", Lucide.House), Recent("Recent", Lucide.Clock), Favorites("Favorites", Lucide.Star), Boards("Whiteboard", Lucide.Pencil), Trash("Trash", null), Settings("Settings", null)
}

private enum class DeskFilter(val label: String) { All("All"), Notebooks("Notebooks"), Folders("Folders"), Photos("Photos"), Favorites("Favorites") }

/** BadNotes' home: the header, a tab's page, and the floating dock of tabs with New. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val repo = remember { NoteRepository(context) }
    val scope = rememberCoroutineScope()
    val c = BnTheme.colors
    // the notes here, and (cloud sync) the ones still downloading: listed with them, in their folders
    var localNotes by remember { mutableStateOf<List<NoteInfo>?>(null) }
    val remoteNotes by com.badnotes.ink.sync.Placeholders.list.collectAsState()
    val notes = remember(localNotes, remoteNotes) {
        localNotes?.let { l ->
            if (remoteNotes.isEmpty()) l
            else { val here = l.mapTo(HashSet()) { it.id }; l + remoteNotes.filter { it.id !in here } }
        }
    }
    // each note's sync state, for the badges (collected here, read only inside them)
    val syncItems = com.badnotes.ink.sync.CloudSync.items.collectAsState()
    // a note still downloading that was opened: it opens when it's here
    var waitingFor by remember { mutableStateOf<NoteInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var newNotebook by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(HomeTab.Desk) }
    // the folder open on the desk ("" = the desk itself)
    var folder by rememberSaveable { mutableStateOf("") }
    var folderDialog by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    // the Settings part to open (profile menu rows), null = the first
    var settingsStart by remember { mutableStateOf<String?>(null) }
    // Lock notebook / Lock folder: the lock screen in front, and the set-lock card (key, name, change)
    var gate by remember { mutableStateOf<LockGate?>(null) }
    var setLock by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    val lockBook by NoteLocks.book.collectAsState()
    val unlockedKeys by NoteLocks.unlocked.collectAsState()
    // Share and Export: the notes on the card, the export's progress, the files waiting for Save
    var shareList by remember { mutableStateOf<List<NoteInfo>?>(null) }
    var exporting by remember { mutableStateOf<Triple<String, Int, Int>?>(null) }
    var pendingSave by remember { mutableStateOf<List<File>>(emptyList()) }
    val selection = remember { HomeSelection() }
    LaunchedEffect(tab, folder) { selection.clear() }
    // notes that went away (trashed, deleted) leave the selection
    LaunchedEffect(notes) { notes?.let { l -> val ids = l.map { it.id }.toSet(); if (!selection.ids.all { it in ids }) selection.ids = selection.ids.filter { it in ids }.toSet() } }
    var editFolder by remember { mutableStateOf<Folder?>(null) }
    var deleteFolder by remember { mutableStateOf<Folder?>(null) }
    val folders by Folders.all.collectAsState()
    // BadNotes' top banner (moveToTrashWithUndo), over everything
    val banner = remember { com.badnotes.ink.ui.components.BnBannerState() }
    fun reload() {
        // home changes notes (Trash, copies, moves...): cloud sync goes up after a short rest
        com.badnotes.ink.sync.CloudSync.localEdit(context)
        scope.launch { localNotes = repo.list() }
    }
    /** Opens the locks in front of [list] (outermost first), then runs [then]. */
    fun ensureUnlocked(list: List<NoteInfo>, then: () -> Unit) {
        val n = list.firstOrNull { NoteLocks.toOpenNote(it.id, it.folder) != null } ?: return then()
        gate = LockGate(LockMath.noteChain(n.id, n.folder), n.title, n.cover) { ensureUnlocked(list, then) }
    }
    fun open(id: String) {
        val n = notes?.firstOrNull { it.id == id }
        if (n != null && n.remote) {
            waitingFor = n
            com.badnotes.ink.sync.CloudSync.want(context, id)
            return
        }
        val go = { Recents.opened(context, id); onOpen(id) }
        if (n == null) go() else ensureUnlocked(listOf(n), go)
    }
    // the hold menus' lock rows: Lock …, or Remove lock / Change password after the password
    val locks = HomeLocks(
        toggle = { key, name ->
            if (NoteLocks.isLocked(key)) gate = LockGate(listOf(key), name, always = true) {
                scope.launch { NoteLocks.removeLock(context, key); banner.show("Lock removed", com.badnotes.ink.ui.components.BannerKind.Success, icon = Lucide.LockOpen) }
            } else if (com.badnotes.ink.pro.Pro.require(com.badnotes.ink.pro.ProFeature.NOTE_LOCK)) {
                // locking notes and folders is BadNotes Pro (removing or changing a lock never is)
                setLock = Triple(key, name, false)
            }
        },
        change = { key, name -> gate = LockGate(listOf(key), name, always = true) { setLock = Triple(key, name, true) } },
    )
    val saveOne = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val f = pendingSave.firstOrNull()
        pendingSave = emptyList()
        if (uri != null && f != null) scope.launch {
            runCatching { withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } } } }
                .onSuccess { banner.show("Saved", com.badnotes.ink.ui.components.BannerKind.Success, subtitle = f.name) }
                .onFailure { error = "Could not save: ${it.message}" }
        }
    }
    val saveMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val files = pendingSave
        pendingSave = emptyList()
        if (tree != null && files.isNotEmpty()) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
                    for (f in files) {
                        val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension) ?: "application/octet-stream"
                        val uri = android.provider.DocumentsContract.createDocument(context.contentResolver, dir, mime, f.name) ?: continue
                        context.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
                    }
                }
            }.onSuccess { banner.show("${files.size} files saved", com.badnotes.ink.ui.components.BannerKind.Success) }
                .onFailure { error = "Could not save: ${it.message}" }
        }
    }
    /** Makes [format] files of [list] and prints, saves or shares them; progress shows in the top pill. */
    fun runExport(list: List<NoteInfo>, format: ExportFormat, paper: Boolean, action: ExportAction) {
        if (exporting != null || list.isEmpty()) return
        scope.launch {
            try {
                val f = if (action == ExportAction.PRINT) ExportFormat.PDF else format
                exporting = Triple("Preparing", 0, 1)
                val files = exportNotes(context, repo, list, f, paper) { l, d, t -> exporting = Triple(l, d, t) }
                val mime = when (f) { ExportFormat.PDF -> "application/pdf"; ExportFormat.PNG -> "image/png"; ExportFormat.NOTE -> "application/octet-stream" }
                when (action) {
                    ExportAction.PRINT -> printPdfs(context, files)
                    ExportAction.SHARE -> shareFiles(context, files, mime)
                    ExportAction.SAVE -> { pendingSave = files; if (files.size == 1) saveOne.launch(files[0].name) else saveMany.launch(null) }
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                error = "Could not export: ${t.message ?: t.javaClass.simpleName}"
            } finally {
                exporting = null
            }
        }
    }
    var newBoardStudio by remember { mutableStateOf(false) }
    // a folder's "Add here": the New menu, for that folder
    var addHere by remember { mutableStateOf<Rect?>(null) }
    var quickNote by remember { mutableStateOf<BoardItem?>(null) }
    // BadNotes Pro's free limits: past them, the paywall opens instead (see pro.ProLimits)
    fun gated(vararg kinds: com.badnotes.ink.pro.NoteKind, then: () -> Unit) {
        scope.launch { if (com.badnotes.ink.pro.Pro.mayAdd(context, kinds.toList())) then() }
    }
    fun newBoard() = gated(com.badnotes.ink.pro.NoteKind.WHITEBOARD) { newBoardStudio = true }
    fun newNotebookStudio() = gated(com.badnotes.ink.pro.NoteKind.NOTEBOOK) { newNotebook = true }

    LaunchedEffect(Unit) {
        Favorites.load(context); Recents.load(context); HomeView.load(context)
        NoteLocks.load(context)
        NoteTags.load(context)
        Folders.load(context)
        localNotes = repo.list()
        // BadNotes clears old trash a moment after home opens
        kotlinx.coroutines.delay(5000)
        Trash.purgeOld(context)
    }
    // notes that cloud sync brought, changed or trashed show up (the first value is the current one)
    LaunchedEffect(Unit) {
        var first = true
        com.badnotes.ink.sync.CloudSync.localChanges.collect {
            if (first) { first = false; return@collect }
            localNotes = repo.list()
            Trash.load(context)
        }
    }
    // the note waited for arrived: open it
    LaunchedEffect(localNotes, waitingFor) {
        val w = waitingFor ?: return@LaunchedEffect
        if (localNotes.orEmpty().any { it.id == w.id }) { waitingFor = null; open(w.id) }
    }
    // the feature tour, once after a fresh install, when the desk is up
    com.badnotes.ink.ui.onboarding.AutoFeatureTour(notes)
    BackHandler(enabled = tab != HomeTab.Desk && tab != HomeTab.Settings) { tab = HomeTab.Desk }
    BackHandler(enabled = selection.selecting) { selection.clear() }
    BackHandler(enabled = !selection.selecting && tab == HomeTab.Desk && folder.isNotEmpty()) { folder = folder.substringBeforeLast('/', "") }
    // a folder that was renamed or deleted: back to the desk
    LaunchedEffect(folders, folder) { if (folder.isNotEmpty() && folders.isNotEmpty() && folders.none { it.path == folder }) folder = "" }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val name = repo.titleOf(uri) ?: untitledName(notes.orEmpty().map { it.title })
            if (!com.badnotes.ink.pro.Pro.mayImport(context, uri)) { busy = false; return@launch }
            runCatching { repo.importAny(uri, name).also { if (folder.isNotEmpty()) repo.setFolder(it, folder) } }
                .onSuccess { id -> if (com.badnotes.ink.pro.Pro.keepImported(context, id)) open(id) else reload() }
                .onFailure { error = "Could not open this file: ${it.message}" }
            busy = false
        }
    }

    // BadNotes _newFrom: Import image, Take photo and Scan documents make a notebook starting with the picture
    fun newFromImage(uri: Uri, crop: android.graphics.RectF? = null) {
        scope.launch {
            if (!com.badnotes.ink.pro.Pro.mayAdd(context, com.badnotes.ink.pro.NoteKind.NOTEBOOK)) return@launch
            busy = true
            runCatching { repo.createFromImage(uri, untitledName(notes.orEmpty().map { it.title }), crop).also { if (folder.isNotEmpty()) repo.setFolder(it, folder) } }
                .onSuccess { reload(); open(it) }
                .onFailure { error = "Could not use this picture: ${it.message}" }
            busy = false
        }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) newFromImage(uri) }
    // the camera's photo goes to cache/shared (the FileProvider's folder); a scan is cropped first
    var cameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var scanning by rememberSaveable { mutableStateOf(false) }
    var cropping by remember { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = cameraUri
        if (ok && u != null) { if (scanning) cropping = u else newFromImage(u) }
    }
    fun openCamera(scan: Boolean) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", File(dir, "camera-${System.currentTimeMillis()}.jpg"))
        cameraUri = uri
        scanning = scan
        try { takePhoto.launch(uri) } catch (_: android.content.ActivityNotFoundException) { error = "Could not open the camera" }
    }
    // Scan documents: ML Kit's scanner finds the page edges, flattens them and takes many pages; the
    // pages come back as one PDF, imported as a notebook. No Play services: the photo + crop fallback.
    val scanned = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val pdf = com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pdf?.uri
        if (r.resultCode == android.app.Activity.RESULT_OK && pdf != null) scope.launch {
            if (!com.badnotes.ink.pro.Pro.mayAddPdf(context)) return@launch
            busy = true
            runCatching { repo.importPdf(pdf, untitledName(notes.orEmpty().map { it.title })).also { if (folder.isNotEmpty()) repo.setFolder(it, folder) } }
                .onSuccess { reload(); open(it) }
                .onFailure { error = "Could not use this scan: ${it.message}" }
            busy = false
        }
    }
    fun scan() {
        var a: android.content.Context = context
        while (a !is android.app.Activity && a is android.content.ContextWrapper) a = a.baseContext
        val activity = a as? android.app.Activity ?: return openCamera(scan = true)
        val o = com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setResultFormats(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        com.google.mlkit.vision.documentscanner.GmsDocumentScanning.getClient(o).getStartScanIntent(activity)
            .addOnSuccessListener { scanned.launch(androidx.activity.result.IntentSenderRequest.Builder(it).build()) }
            .addOnFailureListener { openCamera(scan = true) }
    }
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    val actions = NoteActions(
        open = ::open,
        trash = { n ->
            scope.launch {
                Trash.put(context, n.id)
                reload()
                banner.show(
                    "Moved to Trash", com.badnotes.ink.ui.components.BannerKind.Error, subtitle = "Kept ${Trash.keptFor()}",
                    actionLabel = "Undo", icon = Lucide.Trash,
                    onAction = {
                        scope.launch {
                            Trash.entries.value.firstOrNull { it.id == n.id }?.let { Trash.restore(context, it) }
                            reload()
                        }
                    },
                )
            }
        },
        rename = { n, title ->
            scope.launch {
                repo.rename(n.id, title)
                // a cover page with the name on it is redrawn with the new name
                if (n.cover.isNotEmpty() && n.coverName) runCatching { CoverPages.apply(context, n.id, n.cover, true) }
                reload()
            }
        },
        duplicate = { n ->
            ensureUnlocked(listOf(n)) {
                scope.launch { if (com.badnotes.ink.pro.Pro.mayDuplicate(context, listOf(n.id))) { duplicate(context, n); reload() } }
            }
        },
        share = { n -> ensureUnlocked(listOf(n)) { shareList = listOf(n) } },
        shareAll = { list -> ensureUnlocked(list) { shareList = list } },
        exportPdf = { n -> ensureUnlocked(listOf(n)) { runExport(listOf(n), ExportFormat.PDF, defaultExportPaper(), ExportAction.SHARE) } },
        move = { n, to -> scope.launch { repo.setFolder(n.id, to); reload() } },
        setCover = { list, cover, name -> scope.launch { for (n in list) runCatching { CoverPages.apply(context, n.id, cover, name) }; reload() } },
        clearBoard = { n ->
            scope.launch {
                Trash.put(context, n.id)
                runCatching { repo.createBoard(n.title) }.onSuccess { id -> if (n.folder.isNotEmpty()) repo.setFolder(id, n.folder) }
                reload()
                banner.show("Moved to Trash", com.badnotes.ink.ui.components.BannerKind.Error, subtitle = "Kept ${Trash.keptFor()}", icon = Lucide.Trash)
            }
        },
        trashAll = { list ->
            scope.launch {
                for (n in list) Trash.put(context, n.id)
                reload()
                banner.show(
                    if (list.size == 1) "Moved to Trash" else "${list.size} notes moved to Trash",
                    com.badnotes.ink.ui.components.BannerKind.Error, subtitle = "Kept ${Trash.keptFor()}",
                    actionLabel = "Undo", icon = Lucide.Trash,
                    onAction = {
                        scope.launch {
                            val ids = list.map { it.id }.toSet()
                            for (e in Trash.entries.value.filter { it.id in ids }) Trash.restore(context, e)
                            reload()
                        }
                    },
                )
            }
        },
    )

    androidx.compose.runtime.CompositionLocalProvider(LocalSyncItems provides syncItems, LocalOpenNote provides ::open, LocalLocks provides locks, LocalOpenSettings provides { part -> settingsStart = part; tab = HomeTab.Settings }, LocalOpenSearch provides { searchOpen = true }, LocalSelection provides selection, LocalNewFromTemplate provides { i ->
        scope.launch {
            val paper = when (i) {
                0 -> com.badnotes.ink.model.Paper(pattern = com.badnotes.ink.model.PaperPattern.CORNELL)
                1 -> com.badnotes.ink.model.Paper(pattern = com.badnotes.ink.model.PaperPattern.WEEK)
                else -> com.badnotes.ink.model.Paper(pattern = com.badnotes.ink.model.PaperPattern.PLAIN, color = 0xFFFBF6EA.toInt())
            }
            if (!com.badnotes.ink.pro.Pro.mayAdd(context, com.badnotes.ink.pro.NoteKind.NOTEBOOK)) return@launch
            runCatching { repo.createBlank(DeskTemplates[i].first, paper = paper).also { if (folder.isNotEmpty()) repo.setFolder(it, folder) } }
                .onSuccess(::open)
                .onFailure { error = "Could not create the notebook: ${it.message}" }
        }
    }) {
    Box(Modifier.fillMaxSize().background(c.desk)) {
    DownloadingNoteDialog(waitingFor?.title, waitingFor?.id) { waitingFor = null }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = maxWidth
            val margin = HomeChrome.margin(width)
            AnimatedContent(
                tab, label = "homeTab",
                transitionSpec = { fadeIn(tween(BnMotion.FAST)) togetherWith fadeOut(tween(BnMotion.FAST)) },
            ) { t ->
                val list = notes
                when {
                    list == null -> Box(Modifier.fillMaxSize()) { CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accent) }
                    t == HomeTab.Desk -> DeskPage(
                        list.filter { !it.board }, margin, width, actions, folder, folders,
                        onFolder = { folder = it },
                        onNew = ::newNotebookStudio, onImport = { pickFile.launch(ImportTypes) }, onTrash = { tab = HomeTab.Trash },
                        onNewFolder = { folderDialog = true }, onEditFolder = { editFolder = it }, onDeleteFolder = { deleteFolder = it },
                        onRestyleFolder = { f, st -> scope.launch { Folders.edit(context, f, f.name, st, repo); reload() } },
                        onAddHere = { addHere = it },
                    )
                    t == HomeTab.Recent -> RecentPage(list, margin, width, actions, onTrash = { tab = HomeTab.Trash })
                    t == HomeTab.Favorites -> FavoritesPage(
                        list.filter { !it.board }, folders, margin, width, actions, onTrash = { tab = HomeTab.Trash },
                        onFolder = { tab = HomeTab.Desk; folder = it }, onEditFolder = { editFolder = it }, onDeleteFolder = { deleteFolder = it },
                        onRestyleFolder = { f, st -> scope.launch { Folders.edit(context, f, f.name, st, repo); reload() } },
                    )
                    t == HomeTab.Boards -> WhiteboardsPage(list.filter { it.board }, margin, width, actions, onNew = ::newBoard, onTrash = { tab = HomeTab.Trash })
                    t == HomeTab.Settings -> SettingsScreen(
                        onBack = { tab = HomeTab.Desk }, onTrash = { tab = HomeTab.Trash }, start = settingsStart,
                        header = { HomeHeader(onTrash = { tab = HomeTab.Trash }) },
                    )
                    else -> TrashPage(margin, width, onBack = { tab = HomeTab.Desk }, onRestored = ::reload)
                }
            }
        }
        val dockOn = tab != HomeTab.Trash
        AnimatedVisibility(
            dockOn && selection.selecting, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp),
            enter = fadeIn(tween(BnMotion.FAST)) + androidx.compose.animation.slideInVertically(tween(BnMotion.FAST)) { it / 2 },
            exit = fadeOut(tween(BnMotion.FAST)) + androidx.compose.animation.slideOutVertically(tween(BnMotion.FAST)) { it / 2 },
        ) {
            SelectionBar(notes.orEmpty().filter { it.id in selection.ids && !it.remote }, actions, onDone = { selection.clear() })
        }
        if (dockOn && !selection.selecting) {
            HomeDock(
                tab, { tab = it },
                onNewNotebook = ::newNotebookStudio,
                onNewFolder = { tab = HomeTab.Desk; folderDialog = true },
                onNewBoard = ::newBoard,
                onImport = { pickFile.launch(ImportTypes) },
                onImportImage = { gated(com.badnotes.ink.pro.NoteKind.NOTEBOOK) { pickImage.launch(imageOnly) } },
                onTakePhoto = { gated(com.badnotes.ink.pro.NoteKind.NOTEBOOK) { openCamera(scan = false) } },
                onScan = { gated(com.badnotes.ink.pro.NoteKind.PDF) { scan() } },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp),
            )
        }
        if (banner.current != null) androidx.compose.ui.window.Popup(
            alignment = Alignment.TopCenter,
            properties = androidx.compose.ui.window.PopupProperties(focusable = false, clippingEnabled = false),
        ) { Box(Modifier.width(460.dp)) { com.badnotes.ink.ui.components.BnBannerHost(banner) } }
        exporting?.let { (label, done, total) ->
            androidx.compose.ui.window.Popup(
                alignment = Alignment.TopCenter,
                properties = androidx.compose.ui.window.PopupProperties(focusable = false, clippingEnabled = false),
            ) { ExportProgressPill(label, done, total, Modifier.statusBarsPadding().padding(top = 12.dp)) }
        }
        if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accent)
        // a locked folder open on the desk: the lock screen stands in for its page (BadNotes browse)
        val folderKeys = LockMath.folderChain(folder).map(LockMath::folderKey)
        val shutKey = if (tab == HomeTab.Desk) LockMath.toOpen(folderKeys, lockBook.keys, unlockedKeys) else null
        val shut = remember(folder, shutKey != null) { shutKey?.let { LockGate(folderKeys) {} } }
        (gate ?: shut)?.let { g ->
            androidx.compose.runtime.key(g) {
                val fade = remember { androidx.compose.animation.core.Animatable(0f) }
                LaunchedEffect(Unit) { fade.animateTo(1f, tween(BnMotion.FAST, easing = BnMotion.Ease)) }
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }) {
                    LockScreen(
                        g, onDone = { if (g === gate) gate = null },
                        onClose = {
                            if (g === gate) gate = null
                            else shutKey?.let { folder = it.removePrefix("f:").substringBeforeLast('/', "") }
                        },
                    )
                }
            }
        }
    }
    }

    setLock?.let { (key, name, change) ->
        SetLockDialog(
            name, change, NoteLocks.usesBiometric(key),
            onSave = { pw, hint, fingerprint ->
                NoteLocks.setLock(context, key, pw, hint)
                NoteLocks.setBiometric(context, key, fingerprint)
                banner.show(if (change) "Password changed" else "“$name” is locked", com.badnotes.ink.ui.components.BannerKind.Success, icon = Lucide.Lock)
            },
            onDismiss = { setLock = null },
        )
    }
    shareList?.let { list ->
        HomeShareCard(
            list.size, list.sumOf { it.pageCount },
            onExport = { format, paper, action -> runExport(list, format, paper, action) },
            onDismiss = { shareList = null },
        )
    }

    // BadNotes' Document Studio: a new notebook or whiteboard set up on one screen.
    if (newNotebook || newBoardStudio) DocumentStudio(
        board = newBoardStudio, folder = if (newBoardStudio) "" else folder,
        onDismiss = { newNotebook = false; newBoardStudio = false },
        onCreated = { id -> newNotebook = false; newBoardStudio = false; reload(); open(id) },
    )

    addHere?.let { r ->
        CreateSomethingPopover(
            r, onDismiss = { addHere = null },
            onNotebook = ::newNotebookStudio,
            onQuickNote = { quickNote = QuickBoard.newItem() },
            onFolder = { folderDialog = true },
            onWhiteboard = ::newBoard,
            onImportPdf = { pickFile.launch(ImportTypes) },
            onImportImage = { gated(com.badnotes.ink.pro.NoteKind.NOTEBOOK) { pickImage.launch(imageOnly) } },
            onTakePhoto = { gated(com.badnotes.ink.pro.NoteKind.NOTEBOOK) { openCamera(scan = false) } },
            onScan = { gated(com.badnotes.ink.pro.NoteKind.PDF) { scan() } },
        )
    }
    cropping?.let { u ->
        ScanCropDialog(
            load = { repo.decodeUpright(u, 1600) },
            onDone = { rect -> cropping = null; newFromImage(u, rect) },
            onDismiss = { cropping = null },
        )
    }
    quickNote?.let { QuickNoteDialog(it, isNew = true) { quickNote = null } }

    if (searchOpen) HomeSearchDialog(
        onOpen = ::open,
        onFolder = { tab = HomeTab.Desk; folder = it },
        onDismiss = { searchOpen = false },
    )
    if (folderDialog || editFolder != null) {
        val e = editFolder
        val parent = e?.parent ?: folder
        FolderDialog(
            editing = e, exists = { Folders.exists("$parent/$it") },
            onDone = { name, style ->
                folderDialog = false; editFolder = null
                scope.launch {
                    if (e == null) Folders.create(context, parent, name, style)
                    else {
                        val wasOpen = folder == e.path || folder.startsWith(e.path + "/")
                        Folders.edit(context, e, name, style, repo)
                        if (wasOpen) folder = "${e.parent}/$name" + folder.removePrefix(e.path)
                        reload()
                    }
                }
            },
            onDismiss = { folderDialog = false; editFolder = null },
        )
    }
    deleteFolder?.let { f ->
        // BadNotes delete_folder_button: the folder by the red bin; with notes inside, a tick to say so first
        val inside = notes.orEmpty().count { it.folder == f.path || it.folder.startsWith(f.path + "/") }
        var sure by remember(f) { mutableStateOf(false) }
        TossDialog(
            title = "Delete “${f.name}”?",
            text = if (inside == 0) "The folder is empty."
            else "The folder and its $inside note${if (inside == 1) "" else "s"} go to Trash. You can bring them back ${Trash.backWithin()}.",
            actionLabel = "Delete",
            item = { FolderGlyph(f.style, 84.dp) },
            actionEnabled = inside == 0 || sure,
            extra = if (inside == 0) null else ({
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { sure = !sure }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SelectCheck(sure)
                    Spacer(Modifier.width(10.dp))
                    Text("Also delete all notes inside this folder", style = BnType.body.copy(color = c.text))
                }
            }),
            onConfirm = {
                scope.launch {
                    if (folder == f.path || folder.startsWith(f.path + "/")) folder = f.parent
                    Folders.delete(context, f, repo); reload()
                }
            },
            onDismiss = { deleteFolder = null },
        )
    }

    error?.let { msg ->
        com.badnotes.ink.ui.components.BnDialog(
            visible = true, title = "Something went wrong", onDismiss = { error = null }, message = msg,
            icon = Lucide.CircleAlert, iconDestructive = true,
            actions = listOf(com.badnotes.ink.ui.components.BnDialogAction("OK", primary = true) { error = null }),
        )
    }
}

private val ImportTypes = arrayOf("application/pdf", "application/zip", "application/octet-stream")

/** What a notebook card's menu can do. */
private class NoteActions(
    val open: (String) -> Unit,
    val trash: (NoteInfo) -> Unit,
    val rename: (NoteInfo, String) -> Unit,
    val duplicate: (NoteInfo) -> Unit,
    val share: (NoteInfo) -> Unit,
    val move: (NoteInfo, String) -> Unit,
    val trashAll: (List<NoteInfo>) -> Unit,
    val clearBoard: (NoteInfo) -> Unit = {},
    val shareAll: (List<NoteInfo>) -> Unit = {},
    val exportPdf: (NoteInfo) -> Unit = {},
    /** Notebooks, cover id ("" for none), whether the name is on it. */
    val setCover: (List<NoteInfo>, String, Boolean) -> Unit = { _, _, _ -> },
)

// ---- header ---------------------------------------------------------------------------------

/** BadNotes' mark: cream square, a dark wave and a yellow dot. */
@Composable
fun BnLogo(size: Dp = 30.dp) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(size * 0.22f)
    Canvas(Modifier.size(size).clip(shape).border(1.dp, c.hairline, shape)) {
        val k = this.size.minDimension / 100f
        drawRect(Color(0xFFF6F1E4))
        val p = androidx.compose.ui.graphics.Path().apply {
            moveTo(15 * k, 66 * k)
            cubicTo(21 * k, 34 * k, 36 * k, 29 * k, 40 * k, 50 * k)
            cubicTo(44 * k, 71 * k, 52 * k, 84 * k, 62 * k, 52 * k)
            cubicTo(72 * k, 20 * k, 74 * k, 28 * k, 84 * k, 42 * k)
        }
        drawPath(p, Color(0xFF1E1B2E), style = Stroke(10 * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawCircle(Color(0xFFF2A900), 7.5f * k, Offset(84 * k, 42 * k))
    }
}

/** The top of every home tab: the logo and name, and the account circle (its menu). */
@Composable
private fun HomeHeader(onTrash: () -> Unit, selectable: List<String> = emptyList()) {
    val c = BnTheme.colors
    val selection = LocalSelection.current
    if (selection.selecting) {
        SelectionTopBar(selection.ids.size, onCancel = { selection.clear() }, onSelectAll = { selection.ids = selectable.toSet() })
        return
    }
    val anchor = remember { BnAnchor() }
    var menu by remember { mutableStateOf(false) }
    val openSettings = LocalOpenSettings.current
    Row(Modifier.height(44.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BnLogo(30.dp)
        Spacer(Modifier.width(10.dp))
        Text("BadNotes", style = BnType.title.copy(color = c.text, letterSpacing = (-0.3).sp))
        val openSearch = LocalOpenSearch.current
        // BadNotes: the search box on wide screens, a search button on narrower ones
        if (HomeChrome.isWide(LocalConfiguration.current.screenWidthDp.dp)) {
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.width(420.dp).height(40.dp).clip(RoundedCornerShape(12.dp)).background(c.sunken)
                    .clickable(onClickLabel = "Search") { openSearch() }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.Search, null, Modifier.size(16.dp), tint = c.muted)
                Spacer(Modifier.width(10.dp))
                Text("Search notes, handwriting, photos", maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
            }
            Spacer(Modifier.weight(1f))
        } else {
            Spacer(Modifier.weight(1f))
            BnIconButton(Lucide.Search, "Search", { openSearch() }, size = 40.dp, radius = 12.dp)
        }
        Spacer(Modifier.width(6.dp))
        CloudStatusButton { openSettings("account") }
        Spacer(Modifier.width(6.dp))
        val email by com.badnotes.ink.sync.CloudSync.email.collectAsState()
        Box(
            Modifier.bnAnchor(anchor).size(34.dp).clip(CircleShape).background(c.accentSoft).clickable(onClickLabel = "Account and settings") { menu = true },
            contentAlignment = Alignment.Center,
        ) {
            val e = email
            if (e != null) Text(e.take(1).uppercase(), style = BnType.section.copy(color = c.accentStrong))
            else Icon(Lucide.User, null, Modifier.size(17.dp), tint = c.accentStrong)
        }
    }
    BnPopover(menu, anchor, { menu = false }, width = 324.dp) {
        ProfileMenu(
            onTrash = { menu = false; onTrash() }, onSettings = { part -> menu = false; openSettings(part) },
            onPro = { menu = false; com.badnotes.ink.pro.ProPaywall.show() },
        )
    }
}

/** Opens Settings from any home page's profile menu. */
/** The hold menus' lock rows: [toggle] locks, or removes the lock after its password; [change] sets a new one. */
private class HomeLocks(val toggle: (key: String, name: String) -> Unit, val change: (key: String, name: String) -> Unit)
private val LocalLocks = staticCompositionLocalOf { HomeLocks({ _, _ -> }, { _, _ -> }) }

private val LocalOpenSettings = androidx.compose.runtime.staticCompositionLocalOf<(String?) -> Unit> { {} }

/** The notebooks picked for the selection bar (BadNotes multi-select); empty when not selecting. */
private class HomeSelection {
    var ids by mutableStateOf<Set<String>>(emptySet())
    val selecting get() = ids.isNotEmpty()
    fun toggle(id: String) { ids = if (id in ids) ids - id else ids + id }
    fun clear() { ids = emptySet() }
}

private val LocalSelection = androidx.compose.runtime.staticCompositionLocalOf { HomeSelection() }

/** Opens the search across all notes from any home page's header. */
private val LocalOpenSearch = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }

/** The profile menu (design N10): the account, the theme, Settings, the Trash and the version. */
@Composable
private fun ProfileMenu(onTrash: () -> Unit, onSettings: (String?) -> Unit, onPro: () -> Unit) {
    val c = BnTheme.colors
    val trash by Trash.entries.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(Unit) { Trash.load(context) }
    // the Google account, from the same CloudSync state as the cloud button and Settings
    ProfileAccount(onAccount = { onSettings("account") })
    Spacer(Modifier.height(14.dp))
    Text("Theme", style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.Medium))
    Spacer(Modifier.height(6.dp))
    val theme by com.badnotes.ink.data.AppPrefs.theme.collectAsState()
    BnSegmented(
        listOf(
            BnSegment(com.badnotes.ink.data.AppPrefs.THEME_LIGHT, "Light"), BnSegment(com.badnotes.ink.data.AppPrefs.THEME_DARK, "Dark"),
            BnSegment(com.badnotes.ink.data.AppPrefs.THEME_AUTO, "Auto"),
        ),
        theme, { com.badnotes.ink.data.AppPrefs.setTheme(context, it) }, Modifier.fillMaxWidth(), height = 36.dp,
    )
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(c.divider))
    val pro by com.badnotes.ink.pro.Pro.isPro.collectAsState()
    if (!pro) com.badnotes.ink.ui.components.BnMenuRow("Get BadNotes Pro", onPro, icon = Lucide.Sparkles)
    com.badnotes.ink.ui.components.BnMenuRow("Settings", { onSettings(null) }, icon = Lucide.Settings)
    com.badnotes.ink.ui.components.BnMenuRow("Pen & stylus", { onSettings("writing") }, icon = Lucide.PencilLine)
    com.badnotes.ink.ui.components.BnMenuRow("Backup & export", { onSettings("backup") }, icon = Lucide.Download)
    com.badnotes.ink.ui.components.BnMenuRow(
        "Trash", onTrash, icon = Lucide.Trash2,
        trailing = if (trash.isEmpty()) null else ({
            Text(
                "${trash.size}",
                Modifier.clip(RoundedCornerShape(6.dp)).background(c.sunkenSoft).padding(horizontal = 7.dp, vertical = 2.dp),
                style = BnType.micro.copy(color = c.text2),
            )
        }),
    )
    com.badnotes.ink.ui.components.BnMenuRow("Help & about", { onSettings("about") }, icon = Lucide.CircleQuestionMark)
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(c.divider))
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BnLogo(22.dp)
        Spacer(Modifier.width(8.dp))
        Text("BadNotes", style = BnType.title.copy(color = c.text, letterSpacing = (-0.3).sp))
        Spacer(Modifier.weight(1f))
        // BadNotes: "v1.37.1 (137010)"
        val version = remember {
            runCatching {
                val i = context.packageManager.getPackageInfo(context.packageName, 0)
                "v${i.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(i)})"
            }.getOrNull().orEmpty()
        }
        Text(version, maxLines = 1, style = BnType.micro.copy(color = c.muted))
    }
}

/** A tab's big title and the line under it, with [trailing] beside it (wide) or under it. */
@Composable
private fun HomeTitle(title: String, caption: String?, wide: Boolean, leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    val c = BnTheme.colors
    val text = @Composable {
        Column {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = BnType.display.copy(color = c.text))
            if (caption != null) {
                Spacer(Modifier.height(6.dp))
                Text(caption, style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
            }
        }
    }
    val titled = @Composable {
        if (leading == null) text() else Row(verticalAlignment = Alignment.CenterVertically) { leading(); Spacer(Modifier.width(14.dp)); text() }
    }
    if (trailing == null) { titled(); return }
    if (!wide) {
        Column {
            titled()
            Spacer(Modifier.height(22.dp))
            Box(Modifier.horizontalScroll(rememberScrollState())) { trailing() }
        }
    } else {
        Row(verticalAlignment = Alignment.Bottom) {
            Box(Modifier.weight(1f)) { titled() }
            Spacer(Modifier.width(16.dp))
            // Never wider than this: a control that fills its width would leave the title no room.
            Box(Modifier.widthIn(max = 720.dp)) { trailing() }
        }
    }
}

/** "Good morning", "Good afternoon" or "Good evening", by the clock. */
private fun greeting(): String {
    val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return when {
        h < 5 -> "Good evening"
        h < 12 -> "Good morning"
        h < 17 -> "Good afternoon"
        else -> "Good evening"
    }
}

private val Months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** "12 Nov", with the year if it isn't this one (BadNotes `homeShortDate`). */
fun shortDate(t: Long): String {
    val d = Calendar.getInstance().apply { timeInMillis = t }
    val now = Calendar.getInstance()
    val s = "${d.get(Calendar.DAY_OF_MONTH)} ${Months[d.get(Calendar.MONTH)]}"
    return if (d.get(Calendar.YEAR) == now.get(Calendar.YEAR)) s else "$s ${d.get(Calendar.YEAR)}"
}

/** "1:51 PM". */
private fun clockTime(t: Long): String {
    val d = Calendar.getInstance().apply { timeInMillis = t }
    val h = d.get(Calendar.HOUR_OF_DAY)
    val h12 = if (h % 12 == 0) 12 else h % 12
    return "$h12:${d.get(Calendar.MINUTE).toString().padStart(2, '0')} ${if (h < 12) "AM" else "PM"}"
}

/** Whole days between [t]'s day and today. */
private fun daysAgo(t: Long): Int {
    fun day(ms: Long) = Calendar.getInstance().apply {
        timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    return Math.round((day(System.currentTimeMillis()) - day(t)) / 86_400_000.0).toInt()
}

/** "Today", "Yesterday", or "12 Nov"; with [withTime], ", 1:51 PM". */
private fun homeMeta(t: Long, withTime: Boolean = false): String {
    val label = when (daysAgo(t)) { 0 -> "Today"; 1 -> "Yesterday"; else -> shortDate(t) }
    return if (withTime) "$label, ${clockTime(t)}" else label
}

/** "2 min ago", "3 h ago", "yesterday", "12 Nov". */
private fun homeAgo(t: Long): String {
    val d = System.currentTimeMillis() - t
    return when {
        d < 60_000 -> "just now"
        d < 3_600_000 -> "${d / 60_000} min ago"
        d < 86_400_000 && daysAgo(t) == 0 -> "${d / 3_600_000} h ago"
        daysAgo(t) == 1 -> "yesterday"
        else -> shortDate(t)
    }
}

// ---- dock -----------------------------------------------------------------------------------

/** The floating dock of tabs, a divider, and New (BadNotes `BnHomeDock`). */
@Composable
private fun HomeDock(
    tab: HomeTab, onTab: (HomeTab) -> Unit, onNewNotebook: () -> Unit, onNewFolder: () -> Unit, onNewBoard: () -> Unit, onImport: () -> Unit,
    onImportImage: () -> Unit, onTakePhoto: () -> Unit, onScan: () -> Unit, modifier: Modifier,
) {
    val c = BnTheme.colors
    val widthDp = LocalConfiguration.current.screenWidthDp
    val phone = widthDp < 600
    val compact = widthDp < 900
    var newMenu by remember { mutableStateOf(false) }
    var newRect by remember { mutableStateOf(Rect.Zero) }
    var quickNote by remember { mutableStateOf<BoardItem?>(null) }
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier.padding(horizontal = 16.dp)
            .shadow(12.dp, shape, ambientColor = Color(0x24000000), spotColor = Color(0x24000000))
            .background(c.surface.copy(alpha = 0.96f), shape).border(1.dp, c.hairline, shape).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tabs = listOf(HomeTab.Desk, HomeTab.Recent, HomeTab.Favorites, HomeTab.Boards)
        tabs.forEachIndexed { i, t ->
            if (i > 0) Spacer(Modifier.width(2.dp))
            DockButton(t.label, t.icon!!, showLabel = !compact || (i == 0 && !phone), selected = t == tab) { onTab(t) }
        }
        Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(22.dp).background(c.divider))
        Box(Modifier.onGloballyPositioned { newRect = it.boundsInWindow() }) {
            DockButton("New", Lucide.Plus, showLabel = true, filled = true) { newMenu = true }
        }
    }
    if (newMenu) CreateSomethingPopover(
        newRect, onDismiss = { newMenu = false },
        onNotebook = onNewNotebook,
        onQuickNote = { quickNote = QuickBoard.newItem() },
        onFolder = onNewFolder,
        onWhiteboard = onNewBoard,
        onImportPdf = onImport,
        onImportImage = onImportImage,
        onTakePhoto = onTakePhoto,
        onScan = onScan,
    )
    quickNote?.let { QuickNoteDialog(it, isNew = true) { quickNote = null } }
}

@Composable
private fun DockButton(label: String, icon: ImageVector, showLabel: Boolean, selected: Boolean = false, filled: Boolean = false, onTap: () -> Unit) {
    val c = BnTheme.colors
    val bg by animateColorAsState(
        when { filled -> c.accent; selected -> c.accentTint; else -> c.surface.copy(alpha = 0f) }, BnMotion.fast(), label = "dockBg",
    )
    val fg = when { filled -> Color.White; selected -> c.accentStrong; else -> c.text2 }
    Row(
        Modifier.height(44.dp).clip(RoundedCornerShape(999.dp)).background(bg).clickable(onClickLabel = label, onClick = onTap)
            .padding(horizontal = if (showLabel) (if (filled) 18.dp else 16.dp) else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, label, Modifier.size(if (filled) 16.dp else 18.dp), tint = fg)
        if (showLabel) {
            Spacer(Modifier.width(8.dp))
            Text(label, style = BnType.body.copy(color = fg, fontWeight = if (selected || filled) FontWeight.SemiBold else FontWeight.Medium))
        }
    }
}

// ---- pages ----------------------------------------------------------------------------------

/** BadNotes' "All folders" sort (`_FolderSort`). */
private enum class FolderSort(val label: String) { Name("Name"), Recent("Recent"), Size("Size") }

/**
 * The desk (BadNotes `BrowsePage`): the header and title, then Folders and Notebooks, with the quick
 * notes board in a column of its own beside them on wide screens (All filter), or across the top on
 * narrower ones. A folder open shows its way back, its header and its notebooks.
 *
 * One lazy column. On wide screens the board and what starts beside it are one item ([DeskBeside]);
 * the rest follows at the full width, so the grid gets more columns below the board instead of
 * leaving an empty column there.
 */
@Composable
private fun DeskPage(
    notes: List<NoteInfo>, margin: Dp, width: Dp, actions: NoteActions,
    folder: String, folders: List<Folder>, onFolder: (String) -> Unit,
    onNew: () -> Unit, onImport: () -> Unit, onTrash: () -> Unit,
    onNewFolder: () -> Unit, onEditFolder: (Folder) -> Unit, onDeleteFolder: (Folder) -> Unit,
    onRestyleFolder: (Folder, FolderStyle) -> Unit = { _, _ -> },
    onAddHere: (Rect) -> Unit = {},
) {
    val context = LocalContext.current
    val favorites by Favorites.ids.collectAsState()
    var filter by rememberSaveable { mutableStateOf(DeskFilter.All) }
    var allFolders by rememberSaveable(folder) { mutableStateOf(false) }
    var folderSort by rememberSaveable { mutableStateOf(FolderSort.Name) }
    BackHandler(allFolders) { allFolders = false }
    val sort by HomeView.sort.collectAsState()
    val listView by HomeView.list.collectAsState()
    val showBoard by HomeView.showBoard.collectAsState()
    val separate by HomeView.separateFolders.collectAsState()
    val coverSize by HomeView.coverSize.collectAsState()
    val lockBook by NoteLocks.book.collectAsState()
    val selection = LocalSelection.current
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val book by NoteTags.book.collectAsState()
    val wide = HomeChrome.isWide(width)
    val phone = HomeChrome.isPhone(width)
    val paths = folders.map { it.path }.toSet()
    // a note whose folder is gone shows on the desk
    fun home(n: NoteInfo) = if (n.folder in paths) n.folder else ""
    val here = notes.filter { home(it) == folder }
    val sub = folders.filter { it.parent == folder }
    val open = folders.firstOrNull { it.path == folder }
    val atRoot = open == null
    fun countOf(f: Folder): Int = notes.count { home(it) == f.path } + folders.count { it.parent == f.path }
    fun newestIn(f: Folder): Long = notes.filter { home(it) == f.path || home(it).startsWith(f.path + "/") }.maxOfOrNull { it.updated } ?: 0L
    val favFolders = sub.filter { HomeChrome.folderFavKey(it.path) in favorites }
    val files = when (filter) {
        DeskFilter.Favorites -> here.filter { it.id in favorites }
        DeskFilter.Folders, DeskFilter.Photos -> emptyList()
        else -> here
    }
    val shownNotes = HomeView.sorted(files.filter { n -> tag == null || tag in book.tagsOf(n.id) }, sort)
    val shownFolders = when {
        allFolders -> when (folderSort) {
            FolderSort.Name -> sub.sortedBy { it.name.lowercase() }
            FolderSort.Recent -> sub.sortedByDescending { newestIn(it) }
            FolderSort.Size -> sub.sortedByDescending { countOf(it) }
        }
        filter == DeskFilter.Favorites -> favFolders
        filter == DeskFilter.All || filter == DeskFilter.Folders -> sub.sortedBy { it.name.lowercase() }
        else -> emptyList()
    }
    val showFolders = allFolders || filter == DeskFilter.All || filter == DeskFilter.Folders || filter == DeskFilter.Favorites
    val showNotebooks = !allFolders && filter != DeskFilter.Folders && filter != DeskFilter.Photos
    val empty = atRoot && notes.isEmpty() && folders.isEmpty()
    val board = showBoard && atRoot && !allFolders && filter == DeskFilter.All && !empty
    // the title's counts: only the Favorites filter narrows them (BadNotes)
    val capFiles = if (filter == DeskFilter.Favorites) files else here
    val capFolders = if (filter == DeskFilter.Favorites) favFolders else sub
    // folders and notebooks in one grid, when that's chosen (Settings > General)
    val together = !separate && showFolders && showNotebooks && !listView && !allFolders

    // the board beside the desk (wide screens): its column's covers, and the full width's below it
    val beside = board && wide
    val full = width - margin * 2
    val narrow = gridSpec(full - HomeChrome.boardColumn, width, coverSize)
    val spec = if (beside) widenSpec(full, narrow) else gridSpec(full, width, coverSize)
    val rowGap = if (phone) 18.dp else 22.dp

    val parts = buildList<DeskPart> {
        if (atRoot && filter == DeskFilter.All) add(DeskBlock("revision") { RevisionDueCard(notes, actions, Modifier.padding(bottom = 28.dp)) })
        if (showFolders && !together && shownFolders.isNotEmpty()) {
            val onDesk = atRoot && !allFolders && filter != DeskFilter.Folders
            val peeksOf = { f: Folder -> notes.filter { home(it) == f.path }.sortedByDescending { it.updated }.take(3) }
            val seeAll: (() -> Unit)? = if (onDesk) ({ allFolders = true }) else null
            if (!listView && (onDesk || (separate && filter != DeskFilter.Folders && !allFolders))) {
                // one row, or the row that scrolls sideways
                add(DeskBlock("folders") {
                    FoldersSection(
                        shownFolders, onDesk, phone, width, margin, false, ::countOf, peeksOf = peeksOf, seeAll = seeAll,
                        title = !allFolders, sideways = filter != DeskFilter.Folders,
                        onFolder = onFolder, onEditFolder = onEditFolder, onDeleteFolder = onDeleteFolder, onRestyleFolder = onRestyleFolder,
                    )
                })
            } else {
                // every folder: rows of tiles, or list rows
                if (!allFolders) add(DeskBlock("folders-head") { SectionHeader("Folders", if (seeAll != null) "See all" else null, seeAll) })
                add(DeskCells("folders", shownFolders.size, listView, rowGap = spec.gap + 12.dp, after = 28.dp) { i, s ->
                    val f = shownFolders[i]
                    if (listView) DeskFolder(f, countOf(f), FolderLook.Row, rowSize(coverSize).row, onFolder, onEditFolder, onDeleteFolder, onRestyleFolder)
                    else DeskFolder(f, countOf(f), FolderLook.Tile, s.tile * 0.78f, onFolder, onEditFolder, onDeleteFolder, onRestyleFolder, peeksOf(f))
                })
            }
        }
        if (showNotebooks) {
            add(DeskBlock("books-head") {
                Column {
                    SectionHeader(if (together) "Notebooks and folders" else "Notebooks") {
                        SortPill(HomeView.byName(sort)) { shownNotes.map { it.id } }
                    }
                    if (book.tags.isNotEmpty()) {
                        Row(Modifier.padding(bottom = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            com.badnotes.ink.ui.components.BnChip("All", selected = tag == null, onTap = { tag = null })
                            for (t in book.tags) com.badnotes.ink.ui.components.BnChip(
                                t, selected = tag == t, leading = { TagDot(book.colors[t] ?: com.badnotes.ink.data.TagBook.GREY) },
                                onTap = { tag = if (tag == t) null else t },
                            )
                        }
                    }
                }
            })
            // PDFs are cover tiles in the same grid, inside a folder as on the desk
            val books = shownNotes
            if (listView) add(DeskCells("books", books.size, list = true) { i, _ ->
                val n = books[i]
                NotebookRow(n, actions, if (com.badnotes.ink.engine.QuizStore.isDue(context, n.id)) "Time to revise" else "Edited ${homeMeta(n.updated, withTime = true)}")
            }) else {
                val mixed: List<Any> = if (together) mixedOrder(shownFolders, books, sort, ::newestIn) else books
                val withNew = !atRoot
                add(DeskCells("books", mixed.size + if (withNew) 1 else 0, list = false, rowGap = rowGap) { i, _ ->
                    when (val e = mixed.getOrNull(i)) {
                        null -> DashedAddTile("New notebook", onNew, Modifier.fillMaxWidth().aspectRatio(3f / 4f))
                        is Folder -> DeskFolder(e, countOf(e), FolderLook.Card, 0.dp, onFolder, onEditFolder, onDeleteFolder, onRestyleFolder)
                        else -> NotebookCard(e as NoteInfo, actions)
                    }
                })
            }
            if (filter == DeskFilter.Favorites) {
                val stacks = here.filter { !it.board && it.bookmarks.isNotEmpty() }
                if (stacks.isNotEmpty()) {
                    add(DeskBlock("stacks-head") { Column(Modifier.padding(top = 28.dp)) { SectionHeader("Bookmarked pages") } })
                    add(DeskCells("stacks", stacks.size, list = false, rowGap = rowGap) { i, _ ->
                        val n = stacks[i]
                        BookmarkStack(n, LockMath.noteChain(n.id, n.folder).any { it in lockBook }, actions)
                    })
                }
            }
            // a filter that leaves nothing would show a bare header
            if (files.none { tag == null || tag in book.tagsOf(it.id) } && shownFolders.isEmpty() && (filter != DeskFilter.All || tag != null) &&
                !(filter == DeskFilter.Favorites && here.any { !it.board && it.bookmarks.isNotEmpty() })
            ) add(DeskBlock("nothing") { NothingHere() })
        }
        if (filter == DeskFilter.Photos && !allFolders) add(DeskBlock("photos") { PhotosGrid(full) { actions.open(it) } })
        if (filter == DeskFilter.Folders && shownFolders.isEmpty()) add(DeskBlock("no-folders") { NothingHere() })
    }

    // where the board's column stops: part, and cell in it (packed); the rest goes full width
    var cut by rememberSaveable(folder, allFolders) { mutableStateOf(0L) }
    val listState = rememberSaveable(folder, allFolders, saver = LazyListState.Saver) { LazyListState() }
    LazyColumn(Modifier.fillMaxSize(), listState) {
        item("header") {
            Column(Modifier.statusBarsPadding().padding(start = margin, end = margin, top = if (selection.selecting) 14.dp else 26.dp)) {
                HomeHeader(onTrash, shownNotes.map { it.id })
            }
        }
        item("title") {
            Box(Modifier.padding(horizontal = margin)) {
                when {
                    allFolders -> Column(Modifier.padding(top = 30.dp, bottom = 24.dp)) {
                        val items = sub.sumOf { countOf(it) }
                        HomeTitle(
                            "All folders", "${sub.size} folder${if (sub.size == 1) "" else "s"} · $items items", wide,
                            leading = { BnIconButton(Lucide.ChevronLeft, "Back", { allFolders = false }) },
                            trailing = { HomeSegmented(FolderSort.entries.map { BnSegment(it, it.label) }, folderSort, { folderSort = it }) },
                        )
                    }
                    open != null -> FolderHeader(open, here.size, sub.size, notes.filter { home(it) == folder }.maxOfOrNull { it.updated }, onFolder, onAddHere, onEditFolder, onDeleteFolder, onRestyleFolder)
                    !empty -> Column(Modifier.padding(top = 30.dp, bottom = 26.dp)) {
                        HomeTitle(
                            greeting(),
                            if (filter == DeskFilter.Photos) "Photos from your notes and your board"
                            else listOfNotNull(
                                "${capFiles.size} notebook${if (capFiles.size == 1) "" else "s"}",
                                "${capFolders.size} folder${if (capFolders.size == 1) "" else "s"}",
                                capFiles.maxOfOrNull { it.updated }?.let { "last edited ${homeAgo(it)}" },
                            ).joinToString(" · "),
                            wide,
                            trailing = { HomeSegmented(DeskFilter.entries.map { BnSegment(it, it.label) }, filter, { filter = it }) },
                        )
                    }
                    else -> Spacer(Modifier.height(30.dp))
                }
            }
        }
        if (empty) {
            item("empty") { Box(Modifier.padding(horizontal = margin)) { EmptyDesk(onNew, onImport) } }
        } else {
            if (board && !wide) item("strip") { Box(Modifier.padding(start = margin, end = margin, bottom = 28.dp)) { QuickNotesStrip() } }
            if (beside) item("beside") { DeskBeside(parts, narrow, full - HomeChrome.boardColumn, margin) { if (cut != it) cut = it } }
            parts.forEachIndexed { index, part ->
                when (part) {
                    is DeskBlock -> item("part:${part.key}") {
                        // read here, so only the items move when the board's column grows or shrinks
                        val from = if (beside) cutPart(cut) else 0
                        if (index >= from) Box(Modifier.padding(horizontal = margin)) { part.content() }
                    }
                    is DeskCells -> {
                        val cols = part.columns(spec)
                        // as many rows as the part could take; the ones the board's column took stay empty
                        items((part.count + cols - 1) / cols, key = { "${part.key}:$it" }) { j ->
                            val cp = if (beside) cutPart(cut) else 0
                            val from = when {
                                index < cp -> part.count
                                index == cp && beside -> cutCell(cut)
                                else -> 0
                            }
                            val start = from + j * cols
                            if (start < part.count) {
                                val top = when {
                                    j > 0 -> if (part.list) 0.dp else part.rowGap
                                    from > 0 -> if (part.list) 22.dp else part.rowGap
                                    else -> 0.dp
                                }
                                DeskCellsRow(part, start, spec, first = j == 0, closed = false, top = top, modifier = Modifier.padding(horizontal = margin))
                            }
                        }
                    }
                }
            }
        }
        item("bottom") { Spacer(Modifier.height(HomeChrome.bottomRoom)) }
    }
}

@Composable
private fun NothingHere() {
    Text(
        "Nothing here for this filter.", Modifier.fillMaxWidth().padding(vertical = 60.dp),
        textAlign = TextAlign.Center, style = BnType.body.copy(color = BnTheme.colors.muted),
    )
}

/** A piece of the desk's scrolling content: one block, or cells laid out in rows. */
private sealed interface DeskPart { val key: String }

/** Drawn as it is, at whatever width it gets. */
private class DeskBlock(override val key: String, val content: @Composable () -> Unit) : DeskPart

/** [count] cells: covers in rows of a grid, or ([list]) one list row each in a card. */
private class DeskCells(
    override val key: String, val count: Int, val list: Boolean,
    val rowGap: Dp = 0.dp, val after: Dp = 0.dp,
    val cell: @Composable (Int, GridSpec) -> Unit,
) : DeskPart {
    fun columns(spec: GridSpec) = if (list) 1 else spec.columns
}

private fun cutOf(part: Int, cell: Int) = (part.toLong() shl 32) or cell.toLong()
private fun cutPart(cut: Long) = (cut ushr 32).toInt()
private fun cutCell(cut: Long) = (cut and 0xFFFFFFFFL).toInt()

/**
 * The full width's grid under the board: covers about as wide as the ones beside it (so the size
 * barely changes where the rows widen), as many as fill the width.
 */
private fun widenSpec(full: Dp, narrow: GridSpec): GridSpec {
    val g = narrow.gap.value
    val columns = ((full.value + g) / (narrow.tile.value + g)).roundToInt().coerceIn(narrow.columns, 14)
    return GridSpec(columns, ((full.value - g * (columns - 1)) / columns).coerceAtLeast(1f).dp, narrow.gap)
}

/**
 * One row of [part] from cell [start]: the grid's covers, or a list row. A list's rows are one card;
 * [first] rounds its top, the part's last row (or [closed]: the last one beside the board) its bottom.
 */
@Composable
private fun DeskCellsRow(part: DeskCells, start: Int, spec: GridSpec, first: Boolean, closed: Boolean, top: Dp, modifier: Modifier = Modifier) {
    val cols = part.columns(spec)
    val end = minOf(start + cols, part.count)
    val m = modifier.fillMaxWidth().padding(top = top, bottom = if (end == part.count) part.after else 0.dp)
    if (part.list) {
        val c = BnTheme.colors
        Box(m.listSegment(first, closed || end == part.count, c.surface, c.hairline, c.divider)) { part.cell(start, spec) }
    } else Row(m, horizontalArrangement = Arrangement.spacedBy(spec.gap)) {
        for (i in start until start + cols) Box(Modifier.weight(1f)) { if (i < end) part.cell(i, spec) }
    }
}

/**
 * The quick notes board (300 wide, 500 tall) at the right, and at its left the desk's [parts] that
 * start beside it, laid out at the narrower width. Reports through [onCut] where it stopped, so the
 * desk's lazy rows go on from there at the full width; measured before them, in the same pass.
 */
@Composable
private fun DeskBeside(parts: List<DeskPart>, spec: GridSpec, leftWidth: Dp, margin: Dp, onCut: (Long) -> Unit) {
    SubcomposeLayout(Modifier.fillMaxWidth()) { cs ->
        val card = subcompose("board") {
            QuickNotesCard(Modifier.padding(start = 32.dp, end = margin).width(300.dp), height = 500.dp)
        }.map { it.measure(Constraints()) }
        val cardW = card.maxOfOrNull { it.width } ?: 0
        val cardH = card.maxOfOrNull { it.height } ?: 0
        val leftW = leftWidth.roundToPx().coerceAtLeast(0)
        val fixed = Constraints(minWidth = leftW, maxWidth = leftW)
        val left = ArrayList<Pair<Placeable, Int>>()
        var y = 0
        fun put(ms: List<Measurable>) { for (m in ms) { val pl = m.measure(fixed); left += pl to y; y += pl.height } }
        var p = 0
        var o = 0
        while (p < parts.size && y < cardH) {
            when (val part = parts[p]) {
                // in a Box, as a lazy item lays out its content
                is DeskBlock -> { put(subcompose(part.key) { Box { part.content() } }); p++ }
                is DeskCells -> {
                    val cols = part.columns(spec)
                    while (o < part.count && y < cardH) {
                        val start = o
                        val top = if (start > 0 && !part.list) part.rowGap else 0.dp
                        val mark = left.size
                        val y0 = y
                        put(subcompose("${part.key}:$start") { DeskCellsRow(part, start, spec, first = start == 0, closed = false, top = top) })
                        o += cols
                        // a list cut short here: this row closes the card's slice beside the board
                        if (part.list && o < part.count && y >= cardH) {
                            while (left.size > mark) left.removeAt(left.lastIndex)
                            y = y0
                            put(subcompose("${part.key}:$start:end") { DeskCellsRow(part, start, spec, first = start == 0, closed = true, top = top) })
                        }
                    }
                    if (o >= part.count) { p++; o = 0 } else break
                }
            }
        }
        onCut(cutOf(p, o))
        layout(cs.maxWidth, maxOf(y, cardH)) {
            val x = margin.roundToPx()
            for ((pl, top) in left) pl.place(x, top)
            for (pl in card) pl.place(cs.maxWidth - cardW, 0)
        }
    }
}

/** Folders and notebooks in one order (BadNotes `mixedOrder`): by name, or by when each changed. */
private fun mixedOrder(folders: List<Folder>, books: List<NoteInfo>, sort: Int, newest: (Folder) -> Long): List<Any> {
    val all: List<Any> = folders + books
    fun name(e: Any) = if (e is Folder) e.name.lowercase() else (e as NoteInfo).title.lowercase()
    fun time(e: Any) = if (e is Folder) newest(e) else (e as NoteInfo).updated
    val byName = compareBy<Any>({ name(it) }, { if (it is Folder) 0 else 1 })
    return when (sort) {
        HomeView.NAME_AZ -> all.sortedWith(byName)
        HomeView.NAME_ZA -> all.sortedWith(byName.reversed())
        HomeView.RECENT_OLD -> all.sortedWith(compareBy<Any> { time(it) }.then(byName))
        else -> all.sortedWith(compareByDescending<Any> { time(it) }.then(byName))
    }
}

/** [count] cells, [columns] a row, as wide as they share (a non-lazy SliverGrid). */
@Composable
private fun TileGrid(count: Int, columns: Int, gap: Dp, rowGap: Dp, cell: @Composable (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
        for (start in 0 until count step columns) {
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (i in start until start + columns) Box(Modifier.weight(1f)) { if (i < count) cell(i) }
            }
        }
    }
}

/** A section's title with a link ("See all") or a control at the right (BadNotes `BnSectionHeader`). */
@Composable
private fun SectionHeader(title: String, action: String? = null, onAction: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    val c = BnTheme.colors
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = BnType.section.copy(color = c.text))
        if (action != null) Text(
            action, Modifier.clip(RoundedCornerShape(6.dp)).clickable { onAction?.invoke() }.padding(horizontal = 2.dp),
            style = BnType.caption.copy(color = c.accent, fontWeight = FontWeight.Medium),
        )
        trailing?.invoke()
    }
}

/** "Name ⌄" / "Recent ⌄": opens Sort & view (BadNotes' notebooks header). */
@Composable
private fun SortPill(byName: Boolean, selectable: () -> List<String>) {
    val c = BnTheme.colors
    val selection = LocalSelection.current
    val anchor = remember { BnAnchor() }
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.bnAnchor(anchor).clip(RoundedCornerShape(6.dp)).clickable { open = true }.padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (byName) "Name" else "Recent", style = BnType.caption.copy(color = c.text2, fontWeight = FontWeight.Medium))
        Spacer(Modifier.width(4.dp))
        Icon(Lucide.ChevronDown, null, Modifier.size(14.dp), tint = c.muted)
    }
    ViewOptionsPopover(open, anchor, { open = false }, onSelectAll = { selection.ids = selectable().toSet() })
}

/** How a folder is drawn: a folder tile, a list row, or a card among notebooks' covers. */
private enum class FolderLook { Tile, Row, Card }

/**
 * The Folders section (BadNotes `_foldersSection`): on the desk one row and "See all" (phones: a row
 * that scrolls sideways); as wide as the covers under them; rows in the list view.
 */
@Composable
private fun FoldersSection(
    folders: List<Folder>, onDesk: Boolean, phone: Boolean, screen: Dp, margin: Dp, list: Boolean, countOf: (Folder) -> Int,
    peeksOf: (Folder) -> List<NoteInfo>,
    seeAll: (() -> Unit)?, title: Boolean,
    onFolder: (String) -> Unit, onEditFolder: (Folder) -> Unit, onDeleteFolder: (Folder) -> Unit, onRestyleFolder: (Folder, FolderStyle) -> Unit,
    sideways: Boolean = true,
) {
    val c = BnTheme.colors
    val size by HomeView.coverSize.collectAsState()
    // "Separate folders" on: every folder in one row that scrolls sideways ("See all" stays for sorting)
    val separate by HomeView.separateFolders.collectAsState()
    Column(Modifier.padding(bottom = 28.dp)) {
        if (title) SectionHeader("Folders", if (seeAll != null && folders.isNotEmpty()) "See all" else null, seeAll)
        when {
            onDesk && phone && !list -> LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(folders, key = { it.path }) { f -> Box(Modifier.width(148.dp)) { DeskFolder(f, countOf(f), FolderLook.Tile, 104.dp, onFolder, onEditFolder, onDeleteFolder, onRestyleFolder, peeksOf(f)) } }
            }
            separate && sideways && title && !list -> BoxWithConstraints(Modifier.fillMaxWidth()) {
                val spec = gridSpec(maxWidth, screen, size)
                val tile = if (phone) 148.dp else spec.tile
                // lazy: a long row of folders composes only the ones in view
                LazyRow(horizontalArrangement = Arrangement.spacedBy(spec.gap)) {
                    items(folders, key = { it.path }) { f ->
                        Box(Modifier.width(tile)) {
                            DeskFolder(f, countOf(f), FolderLook.Tile, if (phone) 104.dp else tile * 0.78f, onFolder, onEditFolder, onDeleteFolder, onRestyleFolder, peeksOf(f))
                        }
                    }
                }
            }
            list -> {
                val shape = RoundedCornerShape(BnRadius.card)
                Column(Modifier.fillMaxWidth().shadow(2.dp, shape, ambientColor = Color(0x14000000), spotColor = Color(0x14000000)).background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)) {
                    folders.forEachIndexed { i, f ->
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                        DeskFolder(f, countOf(f), FolderLook.Row, rowSize(size).row, onFolder, onEditFolder, onDeleteFolder, onRestyleFolder)
                    }
                }
            }
            else -> BoxWithConstraints(Modifier.fillMaxWidth()) {
                val spec = gridSpec(maxWidth, screen, size)
                val tile = spec.tile * 0.78f
                // on the desk, one row and "See all"
                val shown = if (onDesk) folders.take(spec.columns) else folders
                TileGrid(shown.size, spec.columns, spec.gap, spec.gap + 12.dp) { i ->
                    DeskFolder(shown[i], countOf(shown[i]), FolderLook.Tile, tile, onFolder, onEditFolder, onDeleteFolder, onRestyleFolder, peeksOf(shown[i]))
                }
            }
        }
    }
}

/** A folder on the desk, with BadNotes' lifted hold menu (and ⋯ on a row). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeskFolder(
    f: Folder, n: Int, look: FolderLook, height: Dp,
    onFolder: (String) -> Unit, onEditFolder: (Folder) -> Unit, onDeleteFolder: (Folder) -> Unit, onRestyleFolder: (Folder, FolderStyle) -> Unit,
    inside: List<NoteInfo> = emptyList(),
) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val favorites by Favorites.ids.collectAsState()
    val anchor = remember { BnAnchor() }
    val locks = LocalLocks.current
    val lockBook by NoteLocks.book.collectAsState()
    val lockKey = LockMath.folderKey(f.path)
    // the notebooks inside peek out with their real covers; a locked folder shows none
    val peeks: List<@Composable (Modifier) -> Unit> = if (lockKey in lockBook) emptyList()
    else inside.map { note -> @Composable { m: Modifier -> NotebookCover(note, false, m, small = true) } }
    var menu by remember { mutableStateOf(false) }
    val view = androidx.compose.ui.platform.LocalView.current
    val hold = { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); menu = true }
    val items = "$n item${if (n == 1) "" else "s"}"
    val tile: @Composable () -> Unit = {
        when (look) {
            FolderLook.Tile -> FolderTile(f.name, items, f.style, height = height, onTap = { onFolder(f.path) }, onLongPress = hold, peeks = peeks)
            FolderLook.Card -> Column(Modifier.combinedClickable(onClick = { onFolder(f.path) }, onLongClick = hold)) {
                StackFolder(f.style, Modifier.fillMaxWidth().aspectRatio(3f / 4f))
                Spacer(Modifier.height(10.dp))
                Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                Text(items, maxLines = 1, style = BnType.caption.copy(color = c.muted))
            }
            FolderLook.Row -> Row(
                Modifier.fillMaxWidth().height(rowSize(HomeView.coverSize.collectAsState().value).row).background(c.surface)
                    .combinedClickable(onClick = { onFolder(f.path) }, onLongClick = hold).padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // BadNotes desk.dart: a standing folder, bottom-aligned in the cover's box
                val rs = rowSize(HomeView.coverSize.collectAsState().value)
                Box(Modifier.size(rs.width, rs.height), contentAlignment = Alignment.BottomCenter) {
                    StandingFolder(f.style, Modifier.aspectRatio(1.08f / 1.12f))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                    Spacer(Modifier.height(2.dp))
                    Text(items, maxLines = 1, style = BnType.caption.copy(color = c.muted))
                }
                BnIconButton(Lucide.Ellipsis, "More", { menu = true })
            }
        }
    }
    // the lifted copy carries the name too; hide the tile underneath so the two don't double up
    Box(Modifier.bnAnchor(anchor).graphicsLayer { alpha = if (menu) 0f else 1f }) {
        tile()
        if (lockKey in lockBook) LockBadge(if (look == FolderLook.Row) 18.dp else 20.dp, Modifier.align(Alignment.TopEnd).padding(6.dp))
        if (look == FolderLook.Row) FolderSyncBadge(f.path, Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 6.dp), size = 18.dp)
        else FolderSyncBadge(f.path, Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = if (lockKey in lockBook) 32.dp else 6.dp))
    }
    if (menu) {
        val key = HomeChrome.folderFavKey(f.path)
        FolderHoldMenu(
            anchor = anchor.rect, name = f.name,
            summary = "$n notebook${if (n == 1) "" else "s"}", style = f.style,
            starred = key in favorites,
            onDismiss = { menu = false },
            onOpen = { onFolder(f.path) },
            onEdit = { onEditFolder(f) },
            onColor = { onRestyleFolder(f, f.style.copy(color = it, custom = null)) },
            onCustomColor = { onRestyleFolder(f, f.style.copy(custom = it)) },
            onStar = { Favorites.toggle(context, key) },
            onDelete = { onDeleteFolder(f) },
            onLock = { locks.toggle(lockKey, f.name) }, locked = lockKey in lockBook,
            onChangePassword = { locks.change(lockKey, f.name) },
            lifted = tile,
            outline = when (look) { FolderLook.Tile -> LiftOutline.FolderTile; FolderLook.Card -> LiftOutline.FolderCard; FolderLook.Row -> LiftOutline.Box },
        )
    }
}

/**
 * An open folder's top (BadNotes browse: the way back, then the folder): "‹ Desk / College", the
 * folder glyph, name and summary, and Star, Add here and ⋯.
 */
@Composable
private fun FolderHeader(
    open: Folder, books: Int, subs: Int, newest: Long?, onFolder: (String) -> Unit, onAddHere: (Rect) -> Unit,
    onEditFolder: (Folder) -> Unit, onDeleteFolder: (Folder) -> Unit, onRestyleFolder: (Folder, FolderStyle) -> Unit,
) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val favorites by Favorites.ids.collectAsState()
    val key = HomeChrome.folderFavKey(open.path)
    val starred = key in favorites
    val wide = HomeChrome.isWide(LocalConfiguration.current.screenWidthDp.dp)
    val more = remember { BnAnchor() }
    var menu by remember { mutableStateOf(false) }
    var addRect by remember { mutableStateOf(Rect.Zero) }
    val locks = LocalLocks.current
    val lockBook by NoteLocks.book.collectAsState()
    val lockKey = LockMath.folderKey(open.path)
    Column(Modifier.padding(top = 26.dp, bottom = 26.dp)) {
        Breadcrumbs(open.path, onFolder)
        Spacer(Modifier.height(16.dp))
        HomeTitle(
            open.name,
            listOfNotNull(
                "$books notebook${if (books == 1) "" else "s"}",
                subs.takeIf { it > 0 }?.let { "$it folder${if (it == 1) "" else "s"}" },
                newest?.let { "updated ${homeMeta(it).lowercase()}" },
            ).joinToString(" · "),
            wide,
            leading = { FolderGlyph(open.style, 52.dp) },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BnButton(if (starred) "Starred" else "Star", { Favorites.toggle(context, key) }, icon = Lucide.Star)
                    Box(Modifier.onGloballyPositioned { addRect = it.boundsInWindow() }) {
                        BnButton("Add here", { onAddHere(addRect) }, kind = BnButtonKind.Primary, icon = Lucide.Plus)
                    }
                    Box(
                        Modifier.bnAnchor(more).size(40.dp).clip(RoundedCornerShape(BnRadius.control)).background(c.surface)
                            .border(1.dp, c.hairline, RoundedCornerShape(BnRadius.control)).clickable(onClickLabel = "More") { menu = true },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Lucide.Ellipsis, "More", Modifier.size(18.dp), tint = c.text2) }
                }
            },
        )
        UnlockedFolderBanner(open.path)
    }
    if (menu) FolderHoldMenu(
        anchor = more.rect, name = open.name,
        summary = "$books notebook${if (books == 1) "" else "s"}", style = open.style,
        starred = starred,
        onDismiss = { menu = false },
        onOpen = {},
        onEdit = { onEditFolder(open) },
        onColor = { onRestyleFolder(open, open.style.copy(color = it, custom = null)) },
        onCustomColor = { onRestyleFolder(open, open.style.copy(custom = it)) },
        onStar = { Favorites.toggle(context, key) },
        onDelete = { onDeleteFolder(open) },
        onLock = { locks.toggle(lockKey, open.name) }, locked = lockKey in lockBook,
        onChangePassword = { locks.change(lockKey, open.name) },
    )
}

/** "‹ Desk / College / Physics": each part opens that folder; the last is where you are. */
@Composable
private fun Breadcrumbs(path: String, onFolder: (String) -> Unit) {
    val c = BnTheme.colors
    val parts = path.split('/').drop(1)
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        Icon(Lucide.ChevronLeft, "Back", Modifier.size(16.dp).clickable { onFolder(path.substringBeforeLast('/', "")) }, tint = c.accent)
        Spacer(Modifier.width(6.dp))
        Text("Desk", Modifier.clickable { onFolder("") }, style = BnType.body.copy(color = c.accent, fontWeight = FontWeight.Medium))
        parts.forEachIndexed { i, name ->
            Text("  /  ", style = BnType.body.copy(color = c.faint))
            val last = i == parts.lastIndex
            val to = "/" + parts.take(i + 1).joinToString("/")
            Text(
                name, Modifier.clickable(enabled = !last) { onFolder(to) },
                style = BnType.body.copy(color = if (last) c.text else c.accent, fontWeight = if (last) FontWeight.SemiBold else FontWeight.Medium),
            )
        }
    }
}

/** A home tab's scrolling page (BadNotes `HomePageFrame`): the header, the title, then [content]. */
@Composable
private fun HomePageFrame(
    margin: Dp, onTrash: () -> Unit, selectable: List<String>, title: String, caption: String?,
    trailing: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit,
) {
    val selection = LocalSelection.current
    val wide = HomeChrome.isWide(LocalConfiguration.current.screenWidthDp.dp)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()) {
        Column(Modifier.padding(start = margin, end = margin, top = if (selection.selecting) 14.dp else 26.dp)) {
            HomeHeader(onTrash, selectable)
        }
        Box(Modifier.padding(start = margin, end = margin, top = 30.dp, bottom = 22.dp)) { HomeTitle(title, caption, wide, trailing = trailing) }
        content()
        Spacer(Modifier.height(HomeChrome.bottomRoom))
    }
}

/** The Whiteboards tab (BadNotes `WhiteboardPage`, N18): landscape cards, then a dashed "Blank whiteboard". */
@Composable
private fun WhiteboardsPage(boards: List<NoteInfo>, margin: Dp, width: Dp, actions: NoteActions, onNew: () -> Unit, onTrash: () -> Unit) {
    HomePageFrame(
        margin, onTrash, boards.map { it.id }, "Whiteboards", "Endless canvases for brainstorming, mind maps and sketches",
        trailing = { BnButton("New whiteboard", onNew, kind = BnButtonKind.Primary, icon = Lucide.Plus) },
    ) {
        BoxWithConstraints(Modifier.padding(horizontal = margin).fillMaxWidth()) {
            // three a row on a landscape tablet (≈384 dp), fewer on narrower screens
            val gap = 24.dp
            val cols = ((maxWidth + gap) / (340.dp + gap)).toInt().coerceIn(1, 6)
            TileGrid(boards.size + 1, cols, gap, 24.dp) { i ->
                if (i < boards.size) BoardCard(boards[i], actions)
                else DashedAddTile("Blank whiteboard", onNew, Modifier.fillMaxWidth().aspectRatio(384f / 200f))
            }
        }
    }
}

/** A whiteboard on its tab: a dotted landscape card with ⋯, its name and when it was edited. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BoardCard(n: NoteInfo, actions: NoteActions) {
    val c = BnTheme.colors
    val anchor = remember { BnAnchor() }
    var menu by remember { mutableStateOf(false) }
    val selection = LocalSelection.current
    val shape = RoundedCornerShape(16.dp)
    Column {
        Box(
            Modifier.bnAnchor(anchor).fillMaxWidth().aspectRatio(384f / 200f).clip(shape).background(Color.White).border(
                if (n.id in selection.ids) 3.dp else 1.dp, if (n.id in selection.ids) c.accent else c.hairline, shape,
            ).combinedClickable(
                onClick = { if (selection.selecting) selection.toggle(n.id) else actions.open(n.id) },
                onLongClick = { if (selection.selecting) selection.toggle(n.id) else menu = true },
            ),
        ) {
            DotGrid(Color(0xFFDADAD6), 14.dp, Modifier.fillMaxSize())
            if (n.thumb.exists()) {
                val context = LocalContext.current
                AsyncImage(
                    model = ImageRequest.Builder(context).data(n.thumb).memoryCacheKey("${n.id}-${n.updated}").build(),
                    contentDescription = n.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
            }
            NoteSyncBadge(n.id, n.remote, Modifier.align(Alignment.BottomStart).padding(10.dp))
            Box(
                Modifier.align(Alignment.TopEnd).padding(10.dp).size(32.dp)
                    .shadow(4.dp, CircleShape, ambientColor = Color(0x29000000), spotColor = Color(0x29000000))
                    .background(Color.White, CircleShape).clickable(onClickLabel = "More") { menu = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Lucide.Ellipsis, "More", Modifier.size(16.dp), tint = Color(0xFF3A3A3F)) }
        }
        Spacer(Modifier.height(10.dp))
        Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
        Text("Edited ${homeMeta(n.updated).lowercase()}", maxLines = 1, style = BnType.caption.copy(color = c.muted))
    }
    NotebookMenu(n, menu, anchor, { menu = false }, actions)
}

/** The desk with nothing on it yet (BadNotes `EmptyDesk`): a picture, Create / Import, and three templates. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyDesk(onNew: () -> Unit, onImport: () -> Unit) {
    val c = BnTheme.colors
    val onTemplate = LocalNewFromTemplate.current
    Column(Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(200.dp, 160.dp)) {
            Box(Modifier.offset(18.dp, 10.dp).size(108.dp, 144.dp).rotate(-5.7f).shadow(6.dp, RoundedCornerShape(8.dp)).background(Color(0xFFE6DEFB), RoundedCornerShape(8.dp)))
            Box(Modifier.offset(74.dp, 6.dp).size(108.dp, 144.dp).rotate(4f).shadow(6.dp, RoundedCornerShape(8.dp)).background(Color(0xFFFBE3DA), RoundedCornerShape(8.dp)))
        }
        Spacer(Modifier.height(26.dp))
        Text("Your desk is empty", textAlign = TextAlign.Center, style = BnType.display.copy(color = c.text))
        Spacer(Modifier.height(10.dp))
        Text(
            "Create your first notebook, or bring in a PDF to start writing on it.", Modifier.widthIn(max = 420.dp),
            textAlign = TextAlign.Center, style = BnType.bodyLarge.copy(color = c.muted, fontWeight = FontWeight.Normal, fontSize = 15.sp),
        )
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BnButton("Create notebook", onNew, kind = BnButtonKind.Primary, icon = Lucide.Plus)
            BnButton("Import PDF", onImport, icon = Lucide.FileText)
        }
        Spacer(Modifier.height(46.dp))
        Text("Or start from a template", style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.SemiBold))
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for ((i, t) in DeskTemplates.withIndex()) {
                val shape = RoundedCornerShape(14.dp)
                Row(
                    Modifier.width(240.dp).clip(shape).background(c.surface).border(1.dp, c.hairline, shape).clickable { onTemplate(i) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(44.dp, 58.dp).shadow(2.dp, RoundedCornerShape(4.dp)).background(t.third, RoundedCornerShape(4.dp)))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(t.first, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                        Spacer(Modifier.height(2.dp))
                        Text(t.second, style = BnType.caption.copy(color = c.muted))
                    }
                }
            }
        }
    }
}

/** The empty desk's templates: name, caption, cover colour. */
private val DeskTemplates = listOf(
    Triple("Lecture notes", "Cornell layout", Color(0xFFDCE8FB)),
    Triple("Daily planner", "Week + to-dos", Color(0xFFFBE3DA)),
    Triple("Sketchbook", "Blank cream paper", Color(0xFFF7ECCF)),
)

/** Starts a notebook from template [i] of [DeskTemplates]. */
private val LocalNewFromTemplate = androidx.compose.runtime.staticCompositionLocalOf<(Int) -> Unit> { {} }

/** A notebook on the desk: its cover (the first page), name, tag dots and when it was edited. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotebookCard(n: NoteInfo, actions: NoteActions) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val favorites by Favorites.ids.collectAsState()
    val anchor = remember { BnAnchor() }
    var menu by remember { mutableStateOf(false) }
    val view = androidx.compose.ui.platform.LocalView.current
    val selection = LocalSelection.current
    Column {
        NotebookCover(
            n, favorite = n.id in favorites, selecting = selection.selecting, selected = n.id in selection.ids,
            modifier = Modifier.bnAnchor(anchor).combinedClickable(
                onClick = { if (selection.selecting) selection.toggle(n.id) else actions.open(n.id) },
                onLongClick = {
                    if (selection.selecting) selection.toggle(n.id)
                    else { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); menu = true }
                },
            ),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(n.title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
            TagDots(n.id)
        }
        Text(
            if (com.badnotes.ink.engine.QuizStore.isDue(context, n.id)) "Time to revise" else homeMeta(n.updated),
            maxLines = 1, style = BnType.caption.copy(color = if (com.badnotes.ink.engine.QuizStore.isDue(context, n.id)) c.danger else c.muted),
        )
    }
    NotebookMenu(n, menu, anchor, { menu = false }, actions)
}

/** The dots of a note's tags, beside its name. */
@Composable
private fun TagDots(id: String) {
    val book by NoteTags.book.collectAsState()
    val tags = book.tagsOf(id)
    if (tags.isEmpty()) return
    Row(Modifier.padding(start = 6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (t in tags.take(4)) TagDot(book.colors[t] ?: com.badnotes.ink.data.TagBook.GREY)
    }
}

/** A notebook's cover as BadNotes draws it (`NotebookCoverView`): its design, else the first page; 3:4. */
@Composable
private fun NotebookCover(
    n: NoteInfo, favorite: Boolean, modifier: Modifier = Modifier, small: Boolean = false,
    selecting: Boolean = false, selected: Boolean = false,
) {
    val lockBook by NoteLocks.book.collectAsState()
    val unlocked by NoteLocks.unlocked.collectAsState()
    val ownLock = LockMath.noteKey(n.id) in lockBook
    // a locked notebook, or one in a shut locked folder: no page shows
    val hidePage = ownLock || LockMath.toOpen(LockMath.noteChain(n.id, n.folder), lockBook.keys, unlocked) != null
    NotebookCoverView(
        n.cover, n.title, (if (small) modifier else modifier.fillMaxWidth().aspectRatio(3f / 4f)),
        thumb = if (hidePage) null else n.thumb, thumbKey = "${n.id}-${n.updated}", asRow = small,
        showName = n.coverName, favorite = favorite, selected = selected, selecting = selecting && !small,
    ) {
        if (ownLock) LockBadge(if (small) 14.dp else 22.dp, Modifier.align(Alignment.TopEnd).padding(4.dp))
        NoteSyncBadge(n.id, n.remote, Modifier.align(Alignment.BottomStart).padding(if (small) 2.dp else 6.dp), size = if (small) 16.dp else 22.dp)
        if (n.isPdf && !small) {
            Text(
                "PDF", Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFD93025)).padding(horizontal = 5.dp, vertical = 1.dp),
                style = BnType.micro.copy(color = Color.White, fontWeight = FontWeight.Bold),
            )
        }
    }
}

/** The round check of multi-select: empty while selecting, the accent with a tick when picked. */
@Composable
private fun SelectCheck(selected: Boolean) {
    val c = BnTheme.colors
    val bg by animateColorAsState(if (selected) c.accent else Color.White.copy(alpha = 0.85f), BnMotion.fast(), label = "checkBg")
    Box(
        Modifier.size(24.dp).clip(CircleShape).background(bg)
            .border(if (selected) 2.dp else 1.5.dp, if (selected) Color.White else c.faint, CircleShape),
        contentAlignment = Alignment.Center,
    ) { if (selected) Icon(Lucide.Check, "Selected", Modifier.size(14.dp), tint = Color.White) }
}

/** The top while picking (BadNotes `SelectionTopBar`): Cancel, "N selected", Select all. */
@Composable
private fun SelectionTopBar(count: Int, onCancel: () -> Unit, onSelectAll: () -> Unit) {
    val c = BnTheme.colors
    Row(Modifier.height(44.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Cancel", Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onCancel).padding(vertical = 10.dp, horizontal = 2.dp), style = BnType.bodyLarge.copy(color = c.text, fontSize = 15.sp))
        Text("$count selected", Modifier.weight(1f), textAlign = TextAlign.Center, style = BnType.section.copy(color = c.text))
        Text("Select all", Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onSelectAll).padding(vertical = 10.dp, horizontal = 2.dp), style = BnType.body.copy(color = c.accent, fontWeight = FontWeight.Medium))
    }
    Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(1.dp).background(c.hairline))
}

/** What to do with the picked notebooks (BadNotes `NotebookSelectionBar`), in place of the dock. */
@Composable
private fun SelectionBar(picked: List<NoteInfo>, actions: NoteActions, onDone: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val favorites by Favorites.ids.collectAsState()
    var moving by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var tags by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var covering by remember { mutableStateOf(false) }
    // the bar fades out after the selection is cleared: keep showing the last notes' actions
    var last by remember { mutableStateOf(picked) }
    if (picked.isNotEmpty()) last = picked
    val sel = last
    val allStarred = sel.isNotEmpty() && sel.all { it.id in favorites }
    val shape = RoundedCornerShape(999.dp)
    Row(
        Modifier.padding(horizontal = 12.dp)
            .shadow(12.dp, shape, ambientColor = Color(0x24000000), spotColor = Color(0x24000000))
            .background(c.surface, shape).border(1.dp, c.hairline, shape).padding(6.dp)
            .horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectionButton("Move note", Lucide.FolderInput) { moving = true }
        SelectionButton(if (allStarred) "Unstar" else "Star", Lucide.Star) {
            for (n in sel) if ((n.id in favorites) == allStarred) Favorites.toggle(context, n.id)
        }
        if (sel.size == 1) SelectionButton("Rename", Lucide.PencilLine) { renaming = true }
        if (sel.size == 1) SelectionButton("Tags", Lucide.Tag) { tags = true }
        SelectionButton("Duplicate", Lucide.Copy) { for (n in sel) actions.duplicate(n); onDone() }
        SelectionButton("Cover", Lucide.Palette) { covering = true }
        SelectionButton("Export", Lucide.Share) { actions.shareAll(sel) }
        Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(22.dp).background(c.divider))
        SelectionButton("Delete", Lucide.Trash2, destructive = true) { deleting = true }
    }
    if (moving) MoveToDialog(
        if (sel.size == 1) sel.single().title else "${sel.size} notebooks",
        sel.map { it.folder }.distinct().singleOrNull() ?: "",
        onMove = { to -> moving = false; for (n in sel) actions.move(n, to); onDone() },
        onDismiss = { moving = false },
    )
    if (renaming && sel.size == 1) RenameNoteDialog(sel.single().title, onSave = { t -> renaming = false; if (t.isNotBlank()) { actions.rename(sel.single(), t.trim()); onDone() } }, onDismiss = { renaming = false })
    if (covering) CoverPicker(
        if (sel.size == 1) sel.single().title else "Notebook", sel.map { it.cover }.distinct().singleOrNull().orEmpty(),
        onApply = {}, onDismiss = { covering = false },
        showName = sel.all { it.coverName },
        onApplyName = { id, name -> covering = false; actions.setCover(sel, id, name); onDone() },
    )
    if (tags && sel.size == 1) TagsDialog(sel.single().id, sel.single().title) { tags = false }
    if (deleting) TossDialog(
        tossTitle(sel.map { it.title }),
        onConfirm = { actions.trashAll(sel); onDone() },
        onDismiss = { deleting = false },
        text = if (sel.size == 1) "It goes to Trash with all its pages. You can bring it back anytime ${Trash.backWithin()}."
        else "They go to Trash with all their pages. You can bring them back anytime ${Trash.backWithin()}.",
    )
}

@Composable
private fun SelectionButton(label: String, icon: ImageVector, destructive: Boolean = false, onTap: () -> Unit) {
    val c = BnTheme.colors
    val fg = if (destructive) c.danger else c.text2
    Row(
        Modifier.height(44.dp).clip(RoundedCornerShape(999.dp)).clickable(onClick = onTap).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = fg)
        Spacer(Modifier.width(8.dp))
        Text(label, style = BnType.body.copy(color = fg, fontWeight = FontWeight.Medium))
    }
}

/** The notebook's menu (BadNotes `_NotebookMenu`): Star / Share / Copy, then Open, Rename, Tags, Move to Trash. */
@Composable
private fun NotebookMenu(
    n: NoteInfo, visible: Boolean, anchor: BnAnchor, onDismiss: () -> Unit, actions: NoteActions,
    /** The cover to lift when [anchor] is something else (a list row's ⋯); [smallCover]: a row's small cover. */
    coverAnchor: BnAnchor? = null, smallCover: Boolean = false,
) {
    // a note still downloading has no menu yet
    if (n.remote) return
    val c = BnTheme.colors
    val context = LocalContext.current
    val favorites by Favorites.ids.collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var tags by remember { mutableStateOf(false) }
    var confirmTrash by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var covering by remember { mutableStateOf(false) }
    if (covering) CoverPicker(
        n.title, n.cover, onApply = {}, onDismiss = { covering = false }, showName = n.coverName,
        onApplyName = { id, name -> covering = false; actions.setCover(listOf(n), id, name) },
    )
    val selection = LocalSelection.current
    val locks = LocalLocks.current
    val lockBook by NoteLocks.book.collectAsState()
    val lockKey = LockMath.noteKey(n.id)
    // BadNotes' lifted hold menu for notebooks; whiteboards keep the small popover (Clear board).
    if (!n.board && visible) {
        val bytes = remember(n.id, n.updated) { n.thumb.parentFile?.walk()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L }
        NotebookHoldMenu(
            anchor = (coverAnchor ?: anchor).rect,
            starred = n.id in favorites,
            footer = "${noteSizeLabel(bytes)} · edited ${homeMeta(n.updated, withTime = true).lowercase()}",
            onDismiss = onDismiss,
            onStar = { Favorites.toggle(context, n.id) },
            onShare = { actions.share(n) },
            onCopy = { actions.duplicate(n) },
            onSelect = { selection.ids = setOf(n.id) },
            onOpen = { actions.open(n.id) },
            onRename = { renaming = true },
            onChangeCover = { covering = true },
            onMove = { moving = true },
            onTrash = { confirmTrash = true },
            onTags = { tags = true },
            onLock = { locks.toggle(lockKey, n.title) }, locked = lockKey in lockBook,
            onChangePassword = { locks.change(lockKey, n.title) },
            onExportPdf = { actions.exportPdf(n) },
            lifted = {
                if (smallCover) NotebookCover(n, favorite = false, small = true, modifier = Modifier.fillMaxSize())
                else NotebookCover(n, favorite = n.id in favorites)
            },
        )
    }
    // BadNotes whiteboard.dart: a board's simple menu; the Quick whiteboard can only be cleared
    val quick = n.title.equals("Quick whiteboard", ignoreCase = true)
    BnPopover(visible && n.board, anchor, onDismiss, width = 240.dp, padding = PaddingValues(8.dp)) {
        if (quick) com.badnotes.ink.ui.components.BnMenuRow("Clear board", { onDismiss(); clearing = true }, icon = Lucide.Eraser)
        else {
            com.badnotes.ink.ui.components.BnMenuRow("Rename", { onDismiss(); renaming = true }, icon = Lucide.PencilLine)
            com.badnotes.ink.ui.components.BnMenuRow("Duplicate", { onDismiss(); actions.duplicate(n) }, icon = Lucide.Copy)
            com.badnotes.ink.ui.components.BnMenuRow("Delete", { onDismiss(); confirmTrash = true }, icon = Lucide.Trash2, destructive = true)
        }
    }
    if (renaming) RenameNoteDialog(n.title, onSave = { t -> renaming = false; if (t.isNotBlank() && t != n.title) actions.rename(n, t.trim()) }, onDismiss = { renaming = false })
    if (tags) TagsDialog(n.id, n.title) { tags = false }
    if (clearing) {
        com.badnotes.ink.ui.components.BnDialog(
            visible = true, title = "Clear the Quick whiteboard?", onDismiss = { clearing = false },
            icon = Lucide.Eraser, iconDestructive = true,
            message = "Everything on it goes to the Trash ${Trash.keptFor()}; the board starts empty.",
            actions = listOf(
                com.badnotes.ink.ui.components.BnDialogAction("Cancel") { clearing = false },
                com.badnotes.ink.ui.components.BnDialogAction("Clear", primary = true, destructive = true) { clearing = false; actions.clearBoard(n) },
            ),
        )
    }
    if (moving) MoveToDialog(n.title, n.folder, onMove = { to -> moving = false; actions.move(n, to) }, onDismiss = { moving = false })
    if (confirmTrash) TossDialog(tossTitle(listOf(n.title)), onConfirm = { confirmTrash = false; actions.trash(n) }, onDismiss = { confirmTrash = false })
}

/** Which recent notes to show. */
private enum class Period(val label: String, val days: Int) { Today("Today", 0), Week("This week", 6), Month("This month", 30), All("All", Int.MAX_VALUE) }

/** The Recent tab (BadNotes `RecentNotesPage`): by day, with "Pages you were on" beside it on wide screens. */
@Composable
private fun RecentPage(notes: List<NoteInfo>, margin: Dp, width: Dp, actions: NoteActions, onTrash: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val opened by Recents.opened.collectAsState()
    val lastPages by com.badnotes.ink.data.LastPages.pages.collectAsState()
    LaunchedEffect(Unit) { com.badnotes.ink.data.LastPages.load(context) }
    var period by rememberSaveable { mutableStateOf(Period.All) }
    val wide = HomeChrome.isWide(width)
    // opened or edited, whichever was later
    val times = notes.associate { it.id to maxOf(it.updated, opened[it.id] ?: 0L) }
    val shown = notes.filter { daysAgo(times[it.id]!!) <= period.days }.sortedByDescending { times[it.id] }
    val groups = shown.groupBy {
        when (daysAgo(times[it.id]!!)) {
            in Int.MIN_VALUE..0 -> "Today"
            1 -> "Yesterday"
            in 2..6 -> "Earlier this week"
            in 7..30 -> "Earlier this month"
            else -> "Older"
        }
    }
    HomePageFrame(
        margin, onTrash, shown.map { it.id }, "Recent", "Everything you opened or edited lately",
        trailing = { HomeSegmented(Period.entries.map { BnSegment(it, it.label) }, period, { period = it }) },
    ) {
        val main = @Composable { right: Dp ->
            Column(Modifier.padding(start = margin, end = right)) {
                RevisionDueCard(notes, actions, Modifier.padding(bottom = 20.dp))
                if (shown.isEmpty()) Text(
                    if (notes.isEmpty()) "Notebooks you open will show here." else "Nothing in this period.",
                    Modifier.fillMaxWidth().padding(vertical = 60.dp), textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted),
                )
                for ((group, list) in groups) {
                    Text(group, Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp), style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.SemiBold))
                    val shape = RoundedCornerShape(BnRadius.card)
                    Column(Modifier.fillMaxWidth().shadow(2.dp, shape, ambientColor = Color(0x14000000), spotColor = Color(0x14000000)).background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)) {
                        list.forEachIndexed { i, n ->
                            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                            NotebookRow(n, actions, listOfNotNull("Edited ${whenLabel(times[n.id]!!)}", if (n.board) null else "page ${(lastPages[n.id] ?: 0) + 1}", whereLabel(n.folder)).joinToString(" · "))
                        }
                    }
                }
            }
        }
        if (!wide) main(margin)
        else {
            // BadNotes stretches the pages card down beside the list
            val lockBook by NoteLocks.book.collectAsState()
            val pages = shown.filter { n -> !n.board && LockMath.noteChain(n.id, n.folder).none { it in lockBook } }.take(6)
            androidx.compose.ui.layout.Layout({
                main(0.dp)
                PagesYouWereOn(pages.map { it to (lastPages[it.id] ?: 0) }, actions, Modifier.padding(start = 32.dp, end = margin).width(300.dp))
            }) { ms, cs ->
                val side = (332.dp + margin).roundToPx()
                val left = ms[0].measure(cs.copy(minWidth = 0, maxWidth = (cs.maxWidth - side).coerceAtLeast(0)))
                val right = ms[1].measure(androidx.compose.ui.unit.Constraints(minWidth = side, maxWidth = side, minHeight = left.height))
                layout(cs.maxWidth, maxOf(left.height, right.height)) {
                    left.place(0, 0)
                    right.place(cs.maxWidth - side, 0)
                }
            }
        }
    }
}

/** Where a note lives, for its caption: "On the desk", or its folder's name. */
private fun whereLabel(folder: String) = if (folder.isEmpty()) "On the desk" else folder.substringAfterLast('/')

/** BadNotes' "Pages you were on": the page each latest notebook was left on, two a row, in a card. */
@Composable
private fun PagesYouWereOn(list: List<Pair<NoteInfo, Int>>, actions: NoteActions, modifier: Modifier) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.background(c.surface, shape).border(1.dp, c.hairline, shape).padding(16.dp)) {
        Text("Pages you were on", style = BnType.section.copy(color = c.text))
        Spacer(Modifier.height(14.dp))
        if (list.isEmpty()) Text("Pages you write on show here.", style = BnType.caption.copy(color = c.muted))
        TileGrid(list.size, 2, 12.dp, 14.dp) { i ->
            val (n, page) = list[i]
            PageTile(n, page, "${n.title} · p.${page + 1}", bookmark = false, locked = false, actions = actions)
        }
    }
}

/**
 * A page of a note as it is (PDF, paper, ink and everything on it), drawn off the main thread
 * and faded in over lined paper with its number; a locked note's page only shows a lock.
 */
@Composable
private fun PagePicture(n: NoteInfo, page: Int, locked: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(4.dp)
    Box(modifier.clip(shape).background(Color.White).border(1.dp, BnTheme.colors.hairline, shape)) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val step = 11.dp.toPx()
            var y = 14.dp.toPx()
            while (y < size.height) { drawLine(Color(0xFFE3E8F3), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), 1f); y += step }
        }
        if (locked) Icon(Lucide.Lock, null, Modifier.align(Alignment.Center).size(22.dp), tint = Color(0x661C1C1E))
        else {
            Text("${page + 1}", Modifier.align(Alignment.Center), style = BnType.display.copy(color = Color(0x331C1C1E)))
            val file by androidx.compose.runtime.produceState<java.io.File?>(null, n.id, page, n.updated) {
                value = NoteRepository(context).pagePicture(n, page)
            }
            file?.let { f ->
                AsyncImage(
                    model = ImageRequest.Builder(context).data(f).memoryCacheKey("${n.id}-p$page-${n.updated}").crossfade(180).build(),
                    contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/** A page tile (BadNotes `PageTile`): the page, a ribbon on bookmarked ones, a caption; tapping opens the note there. */
@Composable
private fun PageTile(n: NoteInfo, page: Int, label: String, bookmark: Boolean, locked: Boolean, actions: NoteActions, onOpen: () -> Unit = {}) {
    val c = BnTheme.colors
    val context = LocalContext.current
    Column(Modifier.clickable { onOpen(); com.badnotes.ink.data.LastPages.set(context, n.id, page); actions.open(n.id) }) {
        Box {
            PagePicture(n, page, locked, Modifier.fillMaxWidth().aspectRatio(3f / 4f))
            if (bookmark) Ribbon(c.accent, Modifier.align(Alignment.TopEnd).padding(end = 10.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            label, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = BnType.caption.copy(color = if (bookmark) c.text else c.muted, fontWeight = if (bookmark) FontWeight.SemiBold else FontWeight.Normal),
        )
    }
}

@Composable
private fun Ribbon(color: Color, modifier: Modifier) = androidx.compose.foundation.Canvas(modifier.size(13.dp, 20.dp)) {
    drawPath(androidx.compose.ui.graphics.Path().apply {
        moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height); lineTo(size.width / 2, size.height * 0.72f); lineTo(0f, size.height); close()
    }, color)
}

/**
 * "Bookmarked pages" (Favorites, and the desk's Favorites filter): one stack per notebook, sized
 * like the covers. The front sheet is its first bookmarked page, one or two more fan out behind;
 * one page opens at once, more open a popover of them.
 */
@Composable
private fun BookmarkStacks(notes: List<NoteInfo>, screen: Dp, actions: NoteActions) {
    val books = notes.filter { !it.board && !it.remote && it.bookmarks.isNotEmpty() }
    if (books.isEmpty()) return
    val lockBook by NoteLocks.book.collectAsState()
    val coverSize by HomeView.coverSize.collectAsState()
    SectionHeader("Bookmarked pages")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val spec = gridSpec(maxWidth, screen, coverSize)
        TileGrid(books.size, spec.columns, spec.gap, if (HomeChrome.isPhone(screen)) 18.dp else 22.dp) { i ->
            val n = books[i]
            BookmarkStack(n, LockMath.noteChain(n.id, n.folder).any { it in lockBook }, actions)
        }
    }
}

@Composable
private fun BookmarkStack(n: NoteInfo, locked: Boolean, actions: NoteActions) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val count = n.bookmarks.size
    val anchor = remember { BnAnchor() }
    var open by remember { mutableStateOf(false) }
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        if (pressed || open) 0.97f else 1f,
        androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow), label = "stack",
    )
    Column(
        Modifier.bnAnchor(anchor).clickable(press, null) {
            if (count == 1) { com.badnotes.ink.data.LastPages.set(context, n.id, n.bookmarks[0]); actions.open(n.id) } else open = true
        },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).graphicsLayer { scaleX = scale; scaleY = scale }) {
            // the sheets behind: plain paper, fanned a little to the right
            for (k in minOf(count - 1, 2) downTo 1) {
                val shape = RoundedCornerShape(4.dp)
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        rotationZ = 2.5f * k
                        translationX = 5.dp.toPx() * k
                        translationY = -2.dp.toPx() * k
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                    }.shadow(1.dp, shape).background(Color(if (k == 1) 0xFFF7F7F5 else 0xFFEFEFEC), shape).border(1.dp, c.hairline, shape),
                )
            }
            PagePicture(n, n.bookmarks[0], locked, Modifier.fillMaxSize())
            Ribbon(c.accent, Modifier.align(Alignment.TopEnd).padding(end = 10.dp))
            if (count > 1) Text(
                "$count pages",
                Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(50)).background(Color(0xCC1C1C1E))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                style = BnType.caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
        Text(if (count == 1) "page ${n.bookmarks[0] + 1}" else "$count bookmarked pages", maxLines = 1, style = BnType.caption.copy(color = c.muted))
    }
    com.badnotes.ink.ui.components.BnPopover(open, anchor, { open = false }, width = 372.dp, padding = PaddingValues(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.badnotes.ink.ui.components.BnIconBadge(Lucide.Bookmark, size = 32.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.section.copy(color = c.text))
                Text("$count bookmarked pages", maxLines = 1, style = BnType.caption.copy(color = c.muted))
            }
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            TileGrid(count, 3, 12.dp, 14.dp) { i ->
                val page = n.bookmarks[i]
                PageTile(n, page, "page ${page + 1}", bookmark = true, locked = locked, actions = actions, onOpen = { open = false })
            }
        }
    }
}

/** "1:51 PM", "yesterday 1:51 PM", "Mon", or "12 Nov". */
private fun whenLabel(t: Long): String {
    val d = daysAgo(t)
    val wd = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    return when {
        d <= 0 -> clockTime(t)
        d == 1 -> "yesterday ${clockTime(t)}"
        d < 7 -> wd[Calendar.getInstance().apply { timeInMillis = t }.get(Calendar.DAY_OF_WEEK) - 1]
        else -> shortDate(t)
    }
}

/** The notebooks in the List view: one card of rows with lines between them. */
@Composable
private fun NotebookList(books: List<NoteInfo>, actions: NoteActions) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val shape = RoundedCornerShape(BnRadius.card)
    Column(Modifier.fillMaxWidth().shadow(2.dp, shape, ambientColor = Color(0x14000000), spotColor = Color(0x14000000)).background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)) {
        books.forEachIndexed { i, n ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
            NotebookRow(n, actions, if (com.badnotes.ink.engine.QuizStore.isDue(context, n.id)) "Time to revise" else "Edited ${homeMeta(n.updated, withTime = true)}")
        }
    }
}

/**
 * A reminder of what's due for revision (BadNotes RevisionDueCard): the notes whose tape quiz is
 * due; one opens it, several list them. Takes no room when nothing is due.
 */
@Composable
private fun RevisionDueCard(notes: List<NoteInfo>, actions: NoteActions, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val due = remember(notes) { notes.filter { com.badnotes.ink.engine.QuizStore.isDue(context, it.id) } }
    if (due.isEmpty()) return
    var list by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(BnRadius.card)
    Row(
        modifier.fillMaxWidth().clip(shape).background(c.accentTint).border(1.dp, c.accentTintBorder, shape)
            .clickable { if (due.size == 1) actions.open(due.first().id) else list = true }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(BnRadius.control)).background(c.surface), contentAlignment = Alignment.Center) {
            Icon(Lucide.Timer, null, Modifier.size(18.dp), tint = c.accent)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (due.size == 1) "A note is due for revision" else "${due.size} notes are due for revision",
                style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
            )
            Spacer(Modifier.height(2.dp))
            Text(due.joinToString(" · ") { it.title } + " — tape quiz", maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.caption.copy(color = c.muted))
        }
        Icon(Lucide.ChevronRight, null, Modifier.size(18.dp), tint = c.muted)
    }
    if (list) androidx.compose.ui.window.Dialog(onDismissRequest = { list = false }) {
        com.badnotes.ink.ui.components.BnFrostedCard(Modifier.width(400.dp), padding = PaddingValues(8.dp)) {
            SmallDialogTitle("Due for revision", Lucide.GraduationCap, Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp))
            for (n in due) com.badnotes.ink.ui.components.BnMenuRow(n.title, { list = false; actions.open(n.id) }, icon = Lucide.Notebook, trailingText = "Open it, then ⋯, Tape quiz")
        }
    }
}

/** A notebook as a row: a small cover, name and tag dots, a caption, its star and ⋯. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotebookRow(n: NoteInfo, actions: NoteActions, caption: String) {
    val c = BnTheme.colors
    val coverSize by HomeView.coverSize.collectAsState()
    val context = LocalContext.current
    val favorites by Favorites.ids.collectAsState()
    val anchor = remember { BnAnchor() }
    val coverAnchor = remember { BnAnchor() }
    var menu by remember { mutableStateOf(false) }
    val selection = LocalSelection.current
    Row(
        Modifier.fillMaxWidth().height(rowSize(coverSize).row).combinedClickable(
            onClick = { if (selection.selecting) selection.toggle(n.id) else actions.open(n.id) },
            onLongClick = { if (selection.selecting) selection.toggle(n.id) else menu = true },
        ).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selection.selecting) {
            SelectCheck(n.id in selection.ids)
            Spacer(Modifier.width(12.dp))
        }
        NotebookCover(n, favorite = false, small = true, modifier = Modifier.bnAnchor(coverAnchor).size(rowSize(coverSize).width, rowSize(coverSize).height))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(n.title, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                TagDots(n.id)
            }
            Spacer(Modifier.height(2.dp))
            Text(caption, maxLines = 1, style = BnType.caption.copy(color = c.muted))
        }
        val fav = n.id in favorites
        BnIconButton(Lucide.Star, if (fav) "Unstar" else "Star", { Favorites.toggle(context, n.id) }, tint = if (fav) Color(0xFFF2A900) else c.faint)
        Box(Modifier.bnAnchor(anchor)) { BnIconButton(Lucide.Ellipsis, "More", { menu = true }) }
    }
    // the hold menu lifts the row's own small cover (the ⋯ is only where a board's popover opens)
    NotebookMenu(n, menu, anchor, { menu = false }, actions, coverAnchor = coverAnchor, smallCover = true)
}

private enum class FavShow(val label: String) { All("All"), Notebooks("Notebooks"), Folders("Folders"), Pages("Pages") }

/** The Favorites tab (BadNotes `FavoritesPage`): starred folders and notebooks. */
@Composable
private fun FavoritesPage(
    notes: List<NoteInfo>, folders: List<Folder>, margin: Dp, width: Dp, actions: NoteActions, onTrash: () -> Unit,
    onFolder: (String) -> Unit, onEditFolder: (Folder) -> Unit, onDeleteFolder: (Folder) -> Unit, onRestyleFolder: (Folder, FolderStyle) -> Unit,
) {
    val c = BnTheme.colors
    val favorites by Favorites.ids.collectAsState()
    val sort by HomeView.sort.collectAsState()
    val listView by HomeView.list.collectAsState()
    val coverSize by HomeView.coverSize.collectAsState()
    var show by rememberSaveable { mutableStateOf(FavShow.All) }
    val starred = if (show == FavShow.Folders || show == FavShow.Pages) emptyList() else HomeView.sorted(notes.filter { it.id in favorites }, sort)
    val starredFolders = if (show == FavShow.Notebooks || show == FavShow.Pages) emptyList() else folders.filter { HomeChrome.folderFavKey(it.path) in favorites }.sortedBy { it.name.lowercase() }
    fun countOf(f: Folder) = notes.count { it.folder == f.path } + folders.count { it.parent == f.path }
    HomePageFrame(
        margin, onTrash, starred.map { it.id }, "Favorites", "Your favourite notebooks, folders and bookmarked pages",
        trailing = { HomeSegmented(FavShow.entries.map { BnSegment(it, it.label) }, show, { show = it }) },
    ) {
        val bookmarked = if (show == FavShow.All || show == FavShow.Pages) notes.filter { !it.board }.flatMap { n -> n.bookmarks.map { n to it } } else emptyList()
        Column(Modifier.padding(horizontal = margin)) {
            if (starred.isEmpty() && starredFolders.isEmpty() && bookmarked.isEmpty() && show != FavShow.All) Text(
                "Nothing here for this filter.", Modifier.fillMaxWidth().padding(vertical = 60.dp), textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted),
            ) else if (starred.isEmpty() && starredFolders.isEmpty() && bookmarked.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(56.dp).clip(CircleShape).background(c.accentTint), contentAlignment = Alignment.Center) {
                        Icon(Lucide.Star, null, Modifier.size(24.dp), tint = c.accent)
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("Nothing starred yet", style = BnType.title.copy(color = c.text))
                    Spacer(Modifier.height(6.dp))
                    Text("Long-press a notebook or folder and tap Star to keep it here.", textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
                }
            }
            // Settings › "Separate folders and notebooks" off: one mixed grid, as on the desk
            val separate by HomeView.separateFolders.collectAsState()
            val together = !separate && !listView && show == FavShow.All && starredFolders.isNotEmpty()
            if (together) {
                SectionHeader("Notebooks and folders") { SortPill(HomeView.byName(sort)) { starred.map { it.id } } }
                val newest = { f: Folder -> notes.filter { it.folder == f.path }.maxOfOrNull { it.updated } ?: 0L }
                val mixed = mixedOrder(starredFolders, starred, sort, newest)
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val spec = gridSpec(maxWidth, width, coverSize)
                    TileGrid(mixed.size, spec.columns, spec.gap, if (HomeChrome.isPhone(width)) 18.dp else 22.dp) { i ->
                        when (val e = mixed[i]) {
                            is Folder -> DeskFolder(
                                e, countOf(e), FolderLook.Card, 0.dp, onFolder, onEditFolder, onDeleteFolder, onRestyleFolder,
                                inside = notes.filter { it.folder == e.path }.sortedByDescending { it.updated }.take(3),
                            )
                            else -> NotebookCard(e as NoteInfo, actions)
                        }
                    }
                }
            }
            if (!together && starredFolders.isNotEmpty()) FoldersSection(
                starredFolders, onDesk = false, phone = HomeChrome.isPhone(width), screen = width, margin = margin, list = listView, countOf = ::countOf,
                peeksOf = { f -> notes.filter { it.folder == f.path }.sortedByDescending { it.updated }.take(3) },
                seeAll = null, title = true, onFolder = onFolder, onEditFolder = onEditFolder, onDeleteFolder = onDeleteFolder, onRestyleFolder = onRestyleFolder,
                sideways = show != FavShow.Folders,
            )
            if (!together && starred.isNotEmpty()) {
                SectionHeader("Notebooks") { SortPill(HomeView.byName(sort)) { starred.map { it.id } } }
                if (listView) NotebookList(starred, actions)
                else BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val spec = gridSpec(maxWidth, width, coverSize)
                    TileGrid(starred.size, spec.columns, spec.gap, if (HomeChrome.isPhone(width)) 18.dp else 22.dp) { i -> NotebookCard(starred[i], actions) }
                }
            }
            if (bookmarked.isNotEmpty()) {
                if (starred.isNotEmpty() || starredFolders.isNotEmpty()) Spacer(Modifier.height(28.dp))
                BookmarkStacks(notes, width, actions)
            }
        }
    }
}

/**
 * The Trash (BadNotes `TrashPage`, N20): the home header and title, then the deleted notebooks as
 * the desk shows notebooks (List or Grid, cover size from the view settings) with their real
 * covers and the days left. Restore brings one back; Delete forever and Empty trash ask first.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrashPage(margin: Dp, width: Dp, onBack: () -> Unit, onRestored: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by Trash.entries.collectAsState()
    val listView by HomeView.list.collectAsState()
    val coverSize by HomeView.coverSize.collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var forever by remember { mutableStateOf<TrashEntry?>(null) }
    // entries on their way out: they fade and fold shut, then go
    var leaving by remember { mutableStateOf(emptySet<java.io.File>()) }
    val phone = HomeChrome.isPhone(width)
    val wide = HomeChrome.isWide(width)
    LaunchedEffect(Unit) { Trash.load(context) }
    BackHandler(onBack = onBack)
    val repo = remember { NoteRepository(context) }
    val infos = remember(entries) { entries.associate { it.dir to repo.infoOf(it.dir) } }
    fun leave(e: TrashEntry, go: suspend () -> Unit) {
        if (e.dir in leaving) return
        leaving = leaving + e.dir
        scope.launch {
            kotlinx.coroutines.delay(BnMotion.FAST.toLong())
            try { go() } finally { leaving = leaving - e.dir }
        }
    }
    fun restore(e: TrashEntry) = leave(e) { Trash.restore(context, e); onRestored() }
    val trashDays by com.badnotes.ink.data.AppPrefs.trashDays.collectAsState()
    val keepsAll = trashDays <= 0
    fun daysLeft(e: TrashEntry) = ((e.expires - System.currentTimeMillis()) / 86_400_000L).coerceIn(0L, trashDays.toLong()).toInt()
    fun daysText(e: TrashEntry) = if (keepsAll) "kept" else daysLeft(e).let { d -> "$d day${if (d == 1) "" else "s"} left" }
    /** The note as the desk knows it, for its cover; a plain one when its info can't be read. */
    fun noteOf(e: TrashEntry) = infos[e.dir] ?: NoteInfo(e.id, e.name, e.deletedAt, 0, false, e.thumb)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()) {
        Column(Modifier.padding(start = margin, end = margin, top = 26.dp)) { HomeHeader(onTrash = {}) }
        Box(Modifier.padding(start = margin, end = margin, top = 30.dp, bottom = 22.dp)) {
            HomeTitle(
                "Trash", if (keepsAll) "Items stay here until you delete them" else "Items stay here ${Trash.keptFor()}, then they’re gone for good", wide,
                leading = { BnIconButton(Lucide.ChevronLeft, "Back", onBack) },
                trailing = if (entries.isEmpty()) null else ({ BnButton("Empty trash", { confirmEmpty = true }, kind = BnButtonKind.Destructive, icon = Lucide.Trash2) }),
            )
        }
        Column(Modifier.padding(horizontal = margin)) {
            if (entries.isEmpty()) Column(Modifier.fillMaxWidth().padding(vertical = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Lucide.Trash2, null, Modifier.size(36.dp), tint = c.faint)
                Spacer(Modifier.height(12.dp))
                Text("The trash is empty", style = BnType.title.copy(color = c.text))
                Spacer(Modifier.height(6.dp))
                Text("Notes you delete wait here ${Trash.keptFor()}.", style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
            } else if (listView) {
                val shape = RoundedCornerShape(BnRadius.card)
                Column(
                    Modifier.fillMaxWidth().shadow(2.dp, shape, ambientColor = Color(0x14000000), spotColor = Color(0x14000000))
                        .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape),
                ) {
                    entries.forEachIndexed { i, e ->
                        androidx.compose.runtime.key(e.dir) {
                            androidx.compose.animation.AnimatedVisibility(
                                e.dir !in leaving,
                                enter = androidx.compose.animation.fadeIn(BnMotion.fast()),
                                exit = androidx.compose.animation.fadeOut(BnMotion.fast()) + androidx.compose.animation.shrinkVertically(BnMotion.fast()),
                            ) {
                                Column {
                                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                                    val rs = rowSize(coverSize)
                                    Row(Modifier.fillMaxWidth().height(rs.row).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        NotebookCover(noteOf(e), favorite = false, small = true, modifier = Modifier.size(rs.width, rs.height))
                                        Spacer(Modifier.width(14.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                "Notebook · deleted ${shortDate(e.deletedAt)}" + if (phone) " · ${daysText(e)}" else "",
                                                maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.caption.copy(color = c.muted),
                                            )
                                        }
                                        if (!phone) {
                                            val d = daysLeft(e)
                                            Text(if (keepsAll) "Kept until deleted" else "Deleted forever in $d day${if (d == 1) "" else "s"}", Modifier.width(140.dp), style = BnType.caption.copy(color = c.muted))
                                            Spacer(Modifier.width(14.dp))
                                            BnButton("Restore", { restore(e) }, height = 32.dp, icon = Lucide.RotateCcw)
                                            Spacer(Modifier.width(10.dp))
                                            BnButton("Delete forever", { forever = e }, kind = BnButtonKind.Destructive, height = 32.dp)
                                            Spacer(Modifier.width(8.dp))
                                        } else {
                                            BnIconButton(Lucide.RotateCcw, "Restore", { restore(e) })
                                            BnIconButton(Lucide.Trash2, "Delete forever", { forever = e }, tint = c.danger)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else BoxWithConstraints(Modifier.fillMaxWidth()) {
                val spec = gridSpec(maxWidth, width, coverSize)
                TileGrid(entries.size, spec.columns, spec.gap, if (phone) 18.dp else 22.dp) { i ->
                    val e = entries[i]
                    androidx.compose.runtime.key(e.dir) { TrashTile(e, noteOf(e), daysText(e), e.dir in leaving, onRestore = { restore(e) }, onDelete = { forever = e }) }
                }
            }
        }
        Spacer(Modifier.height(HomeChrome.bottomRoom))
    }
    if (confirmEmpty) {
        val n = entries.size
        TossDialog(
            "Empty Trash?", onConfirm = { confirmEmpty = false; scope.launch { Trash.empty(context) } }, onDismiss = { confirmEmpty = false },
            text = "$n item${if (n == 1) " is" else "s are"} deleted forever. This can't be undone.",
            actionLabel = "Empty Trash", cancelLabel = "Cancel",
        )
    }
    forever?.let { e ->
        TossDialog(
            "Delete “${e.name}” forever?", onConfirm = { forever = null; leave(e) { Trash.deleteForever(context, e) } }, onDismiss = { forever = null },
            text = "This can't be undone.", actionLabel = "Delete forever", cancelLabel = "Cancel",
            item = { NotebookCover(noteOf(e), favorite = false, small = true, modifier = Modifier.size(74.dp, 100.dp)) },
        )
    }
}

/** A deleted notebook in the Grid view: its cover, name and days left; tap or hold for Restore / Delete forever. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TrashTile(e: TrashEntry, n: NoteInfo, days: String, leaving: Boolean, onRestore: () -> Unit, onDelete: () -> Unit) {
    val c = BnTheme.colors
    val anchor = remember { BnAnchor() }
    var menu by remember { mutableStateOf(false) }
    val view = androidx.compose.ui.platform.LocalView.current
    val gone by androidx.compose.animation.core.animateFloatAsState(if (leaving) 1f else 0f, BnMotion.fast(), label = "leave")
    Column(Modifier.graphicsLayer { alpha = 1f - gone; scaleX = 1f - 0.08f * gone; scaleY = 1f - 0.08f * gone }) {
        NotebookCover(
            n, favorite = false,
            modifier = Modifier.bnAnchor(anchor).combinedClickable(
                onClick = { menu = true },
                onLongClick = { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); menu = true },
            ),
        )
        Spacer(Modifier.height(10.dp))
        Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
        Text(days, maxLines = 1, style = BnType.caption.copy(color = c.muted))
    }
    com.badnotes.ink.ui.components.BnPopover(menu, anchor, { menu = false }, width = 240.dp, padding = PaddingValues(6.dp)) {
        com.badnotes.ink.ui.components.BnMenuRow("Restore", { menu = false; onRestore() }, icon = Lucide.RotateCcw)
        com.badnotes.ink.ui.components.BnMenuRow("Delete forever", { menu = false; onDelete() }, icon = Lucide.Trash2, destructive = true)
    }
}

// ---- actions --------------------------------------------------------------------------------

/** Copies a note with everything in it, as "<name> copy". */
private suspend fun duplicate(context: android.content.Context, n: NoteInfo) = withContext(Dispatchers.IO) {
    val notes = File(context.filesDir, "notes")
    val from = File(notes, n.id)
    val to = File(notes, java.util.UUID.randomUUID().toString())
    from.listFiles().orEmpty().forEach { f -> if (!f.name.endsWith(".tmp")) f.copyRecursively(File(to, f.name), overwrite = true) }
    val meta = File(to, NoteRepository.META)
    val j = org.json.JSONObject(meta.readText())
    j.put("title", "${n.title} copy").put("updated", System.currentTimeMillis()).put("created", System.currentTimeMillis())
    meta.writeText(j.toString())
}

/** Shares the whole note as a BadNotes file. */
