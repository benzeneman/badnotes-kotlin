package com.badnotes.ink.ui.home

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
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
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.BnAppleMenu
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnMenuItem
import com.badnotes.ink.ui.components.BnPopover
import com.badnotes.ink.ui.components.BnPopoverCard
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
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Calendar
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The home tabs (BadNotes' dock: Desk, Recent, Favorites; Trash opens from the profile menu). */
private enum class HomeTab(val label: String, val icon: ImageVector?) {
    Desk("Desk", Lucide.House), Recent("Recent", Lucide.Clock), Favorites("Favorites", Lucide.Star), Boards("Whiteboards", Lucide.PenTool), Trash("Trash", null), Settings("Settings", null)
}

private enum class DeskFilter(val label: String) { All("All"), Folders("Folders"), Notebooks("Notebooks"), Favorites("Favorites"), Photos("Photos") }

/** BadNotes' home: the header, a tab's page, and the floating dock of tabs with New. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val repo = remember { NoteRepository(context) }
    val scope = rememberCoroutineScope()
    val c = BnTheme.colors
    var notes by remember { mutableStateOf<List<NoteInfo>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var newNotebook by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(HomeTab.Desk) }
    // the folder open on the desk ("" = the desk itself)
    var folder by rememberSaveable { mutableStateOf("") }
    var folderDialog by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    val selection = remember { HomeSelection() }
    LaunchedEffect(tab, folder) { selection.clear() }
    // notes that went away (trashed, deleted) leave the selection
    LaunchedEffect(notes) { notes?.let { l -> val ids = l.map { it.id }.toSet(); if (!selection.ids.all { it in ids }) selection.ids = selection.ids.filter { it in ids }.toSet() } }
    var editFolder by remember { mutableStateOf<Folder?>(null) }
    var deleteFolder by remember { mutableStateOf<Folder?>(null) }
    val folders by Folders.all.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    fun reload() { scope.launch { notes = repo.list() } }
    fun open(id: String) { Recents.opened(context, id); onOpen(id) }
    var newBoardStudio by remember { mutableStateOf(false) }
    fun newBoard() { newBoardStudio = true }

    LaunchedEffect(Unit) {
        Favorites.load(context); Recents.load(context); HomeView.load(context)
        NoteTags.load(context)
        Folders.load(context)
        notes = repo.list()
        // BadNotes clears old trash a moment after home opens
        kotlinx.coroutines.delay(5000)
        Trash.purgeOld(context)
    }
    BackHandler(enabled = tab != HomeTab.Desk && tab != HomeTab.Settings) { tab = HomeTab.Desk }
    BackHandler(enabled = selection.selecting) { selection.clear() }
    BackHandler(enabled = !selection.selecting && tab == HomeTab.Desk && folder.isNotEmpty()) { folder = folder.substringBeforeLast('/', "") }
    // a folder that was renamed or deleted: back to the desk
    LaunchedEffect(folders, folder) { if (folder.isNotEmpty() && folders.isNotEmpty() && folders.none { it.path == folder }) folder = "" }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val name = uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".pdf") ?: "PDF"
            runCatching { repo.importAny(uri, name).also { if (folder.isNotEmpty()) repo.setFolder(it, folder) } }
                .onSuccess(::open)
                .onFailure { error = "Could not open this file: ${it.message}" }
            busy = false
        }
    }

    val actions = NoteActions(
        open = ::open,
        trash = { n ->
            scope.launch {
                Trash.put(context, n.id)
                reload()
                val r = snackbar.showSnackbar("“${n.title}” moved to Trash", actionLabel = "Undo", withDismissAction = false)
                if (r == SnackbarResult.ActionPerformed) {
                    Trash.entries.value.firstOrNull { it.id == n.id }?.let { Trash.restore(context, it) }
                    reload()
                }
            }
        },
        rename = { n, title -> scope.launch { repo.rename(n.id, title); reload() } },
        duplicate = { n -> scope.launch { duplicate(context, n); reload() } },
        share = { n -> scope.launch { shareNote(context, n) } },
        move = { n, to -> scope.launch { repo.setFolder(n.id, to); reload() } },
        setCover = { list, cover -> scope.launch { for (n in list) repo.setCover(n.id, cover); reload() } },
        clearBoard = { n ->
            scope.launch {
                Trash.put(context, n.id)
                runCatching { repo.createBoard(n.title) }.onSuccess { id -> if (n.folder.isNotEmpty()) repo.setFolder(id, n.folder) }
                reload()
                snackbar.showSnackbar("“${n.title}” cleared. The old board is in the Trash.", withDismissAction = true)
            }
        },
        trashAll = { list ->
            scope.launch {
                for (n in list) Trash.put(context, n.id)
                reload()
                val r = snackbar.showSnackbar("${list.size} notebook${if (list.size == 1) "" else "s"} moved to Trash", actionLabel = "Undo", withDismissAction = false)
                if (r == SnackbarResult.ActionPerformed) {
                    val ids = list.map { it.id }.toSet()
                    for (e in Trash.entries.value.filter { it.id in ids }) Trash.restore(context, e)
                    reload()
                }
            }
        },
    )

    androidx.compose.runtime.CompositionLocalProvider(LocalOpenNote provides onOpen, LocalOpenSettings provides { tab = HomeTab.Settings }, LocalOpenSearch provides { searchOpen = true }, LocalSelection provides selection, LocalNewFromTemplate provides { i ->
        scope.launch {
            val paper = when (i) {
                0 -> com.badnotes.ink.model.Paper(pattern = com.badnotes.ink.model.PaperPattern.CORNELL)
                1 -> com.badnotes.ink.model.Paper(pattern = com.badnotes.ink.model.PaperPattern.WEEK)
                else -> com.badnotes.ink.model.Paper(pattern = com.badnotes.ink.model.PaperPattern.PLAIN, color = 0xFFFBF6EA.toInt())
            }
            runCatching { repo.createBlank(DeskTemplates[i].first, paper = paper).also { if (folder.isNotEmpty()) repo.setFolder(it, folder) } }
                .onSuccess(::open)
                .onFailure { error = "Could not create the notebook: ${it.message}" }
        }
    }) {
    Box(Modifier.fillMaxSize().background(c.desk)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val width = maxWidth
            val margin = when {
                width >= 1100.dp -> 48.dp
                width >= 600.dp -> 32.dp
                else -> 16.dp
            }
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
                        onNew = { newNotebook = true }, onImport = { pickFile.launch(ImportTypes) }, onTrash = { tab = HomeTab.Trash },
                        onNewFolder = { folderDialog = true }, onEditFolder = { editFolder = it }, onDeleteFolder = { deleteFolder = it },
                        onRestyleFolder = { f, st -> scope.launch { Folders.edit(context, f, f.name, st, repo); reload() } },
                    )
                    t == HomeTab.Recent -> RecentPage(list, margin, width, actions, onTrash = { tab = HomeTab.Trash })
                    t == HomeTab.Favorites -> FavoritesPage(list, margin, width, actions, onTrash = { tab = HomeTab.Trash })
                    t == HomeTab.Boards -> WhiteboardsPage(list.filter { it.board }, margin, width, actions, onNew = ::newBoard, onTrash = { tab = HomeTab.Trash })
                    t == HomeTab.Settings -> SettingsScreen(onBack = { tab = HomeTab.Desk }, onTrash = { tab = HomeTab.Trash })
                    else -> TrashPage(margin, onBack = { tab = HomeTab.Desk }, onRestored = ::reload)
                }
            }
        }
        val dockOn = tab != HomeTab.Trash && tab != HomeTab.Settings
        AnimatedVisibility(
            dockOn && selection.selecting, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp),
            enter = fadeIn(tween(BnMotion.FAST)) + androidx.compose.animation.slideInVertically(tween(BnMotion.FAST)) { it / 2 },
            exit = fadeOut(tween(BnMotion.FAST)) + androidx.compose.animation.slideOutVertically(tween(BnMotion.FAST)) { it / 2 },
        ) {
            SelectionBar(notes.orEmpty().filter { it.id in selection.ids }, actions, onDone = { selection.clear() })
        }
        if (dockOn && !selection.selecting) {
            HomeDock(
                tab, { tab = it },
                onNewNotebook = { newNotebook = true },
                onNewFolder = { tab = HomeTab.Desk; folderDialog = true },
                onNewBoard = ::newBoard,
                onImport = { pickFile.launch(ImportTypes) },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp),
            )
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp))
        if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center), color = c.accent)
    }
    }

    // BadNotes' Document Studio: a new notebook or whiteboard set up on one screen.
    if (newNotebook || newBoardStudio) DocumentStudio(
        board = newBoardStudio, folder = if (newBoardStudio) "" else folder,
        onDismiss = { newNotebook = false; newBoardStudio = false },
        onCreated = { id -> newNotebook = false; newBoardStudio = false; reload(); open(id) },
    )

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
        com.badnotes.ink.ui.components.BnDialog(
            visible = true, title = "Delete “${f.name}”?", onDismiss = { deleteFolder = null },
            message = "The folder goes away. Its notebooks move to the Trash for 30 days.",
            actions = listOf(
                com.badnotes.ink.ui.components.BnDialogAction("Cancel") { deleteFolder = null },
                com.badnotes.ink.ui.components.BnDialogAction("Delete folder", primary = true, destructive = true) {
                    deleteFolder = null
                    scope.launch {
                        if (folder == f.path || folder.startsWith(f.path + "/")) folder = f.parent
                        Folders.delete(context, f, repo); reload()
                    }
                },
            ),
        )
    }

    error?.let { msg ->
        com.badnotes.ink.ui.components.BnDialog(
            visible = true, title = "Something went wrong", onDismiss = { error = null }, message = msg,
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
    val setCover: (List<NoteInfo>, String) -> Unit = { _, _ -> },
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
    Row(Modifier.height(44.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BnLogo(30.dp)
        Spacer(Modifier.width(10.dp))
        Text("BadNotes", style = BnType.title.copy(color = c.text, letterSpacing = (-0.3).sp))
        val openSearch = LocalOpenSearch.current
        if (LocalConfiguration.current.screenWidthDp >= 760) {
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.width(420.dp).height(40.dp).clip(RoundedCornerShape(12.dp)).background(c.sunken)
                    .clickable(onClickLabel = "Search") { openSearch() }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.Search, null, Modifier.size(16.dp), tint = c.muted)
                Spacer(Modifier.width(10.dp))
                Text("Search notes, handwriting", maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
            }
            Spacer(Modifier.weight(1f))
        } else {
            Spacer(Modifier.weight(1f))
            BnIconButton(Lucide.Search, "Search", { openSearch() }, size = 40.dp, radius = 12.dp)
            Spacer(Modifier.width(6.dp))
        }
        Box(
            Modifier.bnAnchor(anchor).size(34.dp).clip(CircleShape).background(c.accentSoft).clickable(onClickLabel = "Settings") { menu = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Lucide.User, null, Modifier.size(17.dp), tint = c.accentStrong) }
    }
    BnPopover(menu, anchor, { menu = false }, width = 324.dp) {
        val openSettings = LocalOpenSettings.current
        ProfileMenu(onTrash = { menu = false; onTrash() }, onSettings = { menu = false; openSettings() })
    }
}

/** Opens Settings from any home page's profile menu. */
private val LocalOpenSettings = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }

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
private fun ProfileMenu(onTrash: () -> Unit, onSettings: () -> Unit) {
    val c = BnTheme.colors
    val trash by Trash.entries.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(Unit) { Trash.load(context) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(50.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Icon(Lucide.User, null, Modifier.size(22.dp), tint = c.accentStrong)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Not signed in", style = BnType.section.copy(color = c.text))
            Text("Notes stay on this device", style = BnType.caption.copy(color = c.muted))
        }
    }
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
    com.badnotes.ink.ui.components.BnMenuRow("Settings", onSettings, icon = Lucide.Settings)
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
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(c.divider))
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        BnLogo(22.dp)
        Spacer(Modifier.width(8.dp))
        Text("BadNotes", style = BnType.title.copy(color = c.text, letterSpacing = (-0.3).sp))
        Spacer(Modifier.weight(1f))
        val version = remember {
            runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
        }
        Text("Version $version", maxLines = 1, style = BnType.micro.copy(color = c.muted))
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
private fun HomeDock(tab: HomeTab, onTab: (HomeTab) -> Unit, onNewNotebook: () -> Unit, onNewFolder: () -> Unit, onNewBoard: () -> Unit, onImport: () -> Unit, modifier: Modifier) {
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
        onImportImage = null,
        onTakePhoto = null,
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

/** Columns of notebook covers for the screen's width (BadNotes' medium covers). */
/** Notebooks a row: by the cover size chosen (phones: small 3, medium 2, large 1; one more from 480 dp). */
private fun columnsFor(width: Dp, margin: Dp, size: Int = HomeView.coverSize.value): Int =
    if (width < 600.dp) (if (width >= 480.dp) 1 else 0) + when (size) { 0 -> 3; 2 -> 1; else -> 2 }
    else gridSpec(width - margin * 2, width, size).columns

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeskPage(
    notes: List<NoteInfo>, margin: Dp, width: Dp, actions: NoteActions,
    folder: String, folders: List<Folder>, onFolder: (String) -> Unit,
    onNew: () -> Unit, onImport: () -> Unit, onTrash: () -> Unit,
    onNewFolder: () -> Unit, onEditFolder: (Folder) -> Unit, onDeleteFolder: (Folder) -> Unit,
    onRestyleFolder: (Folder, FolderStyle) -> Unit = { _, _ -> },
) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val favorites by Favorites.ids.collectAsState()
    var filter by rememberSaveable { mutableStateOf(DeskFilter.All) }
    val sort by HomeView.sort.collectAsState()
    val listView by HomeView.list.collectAsState()
    val coverSize by HomeView.coverSize.collectAsState()
    val selection = LocalSelection.current
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val book by NoteTags.book.collectAsState()
    val wide = width >= 1100.dp
    val paths = folders.map { it.path }.toSet()
    // a note whose folder is gone shows on the desk
    fun home(n: NoteInfo) = if (n.folder in paths) n.folder else ""
    val here = notes.filter { home(it) == folder }
    val sub = folders.filter { it.parent == folder }
    val open = folders.firstOrNull { it.path == folder }
    fun countOf(f: Folder): Int = notes.count { home(it) == f.path } + folders.count { it.parent == f.path }
    val shownNotes = when (filter) {
        DeskFilter.Favorites -> here.filter { it.id in favorites }
        DeskFilter.Folders, DeskFilter.Photos -> emptyList()
        else -> here
    }.filter { n -> tag == null || tag in book.tagsOf(n.id) }
        .let { l -> HomeView.sorted(l, sort) }
    val shownFolders = if (filter == DeskFilter.All || filter == DeskFilter.Folders) sub else emptyList()
    val empty = folder.isEmpty() && notes.isEmpty() && folders.isEmpty()
    LazyVerticalGrid(
        columns = GridCells.Fixed(columnsFor(width, margin, coverSize)),
        contentPadding = PaddingValues(start = margin, end = margin, bottom = 126.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(top = 26.dp)) {
                HomeHeader(onTrash, shownNotes.map { it.id })
                if (open != null) {
                    Spacer(Modifier.height(22.dp))
                    Breadcrumbs(folder, onFolder)
                    Spacer(Modifier.height(14.dp))
                    val anchor = remember { BnAnchor() }
                    var menu by remember { mutableStateOf(false) }
                    HomeTitle(
                        open.name,
                        listOfNotNull(
                            sub.size.takeIf { it > 0 }?.let { "$it folder${if (it == 1) "" else "s"}" },
                            "${here.size} notebook${if (here.size == 1) "" else "s"}",
                        ).joinToString(" · "),
                        wide,
                        leading = { FolderGlyph(open.style, 52.dp) },
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                BnSegmented(DeskFilter.entries.map { BnSegment(it, it.label) }, filter, { filter = it }, Modifier.width(460.dp))
                                BnButton("Add here", onNew, kind = BnButtonKind.Primary, icon = Lucide.Plus)
                                Box(Modifier.bnAnchor(anchor)) { BnIconButton(Lucide.Ellipsis, "Folder options", { menu = true }) }
                            }
                        },
                    )
                    FolderMenu(menu, anchor, { menu = false }, onOpen = {}, onEdit = { onEditFolder(open) }, onDelete = { onDeleteFolder(open) }, showOpen = false)
                    Spacer(Modifier.height(2.dp))
                } else if (!empty) {
                    Spacer(Modifier.height(30.dp))
                    HomeTitle(
                        greeting(),
                        listOfNotNull(
                            "${notes.size} notebook${if (notes.size == 1) "" else "s"}",
                            folders.size.takeIf { it > 0 }?.let { "$it folder${if (it == 1) "" else "s"}" },
                            notes.maxOfOrNull { it.updated }?.let { "last edited ${homeAgo(it)}" },
                        ).joinToString(" · "),
                        wide,
                        trailing = {
                            BnSegmented(DeskFilter.entries.map { BnSegment(it, it.label) }, filter, { filter = it }, Modifier.width(460.dp))
                        },
                    )
                    Spacer(Modifier.height(2.dp))
                }
            }
        }
        if (empty) {
            item(span = { GridItemSpan(maxLineSpan) }) { EmptyDesk(onNew, onImport) }
            return@LazyVerticalGrid
        }
        if (open == null && filter == DeskFilter.All) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "revise") { RevisionDueCard(notes, actions) }
            item(span = { GridItemSpan(maxLineSpan) }, key = "quick") { QuickNotesStrip() }
        }
        if (shownFolders.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("Folders") }
            items(shownFolders, key = { "f:" + it.path }) { f ->
                val anchor = remember { BnAnchor() }
                var menu by remember { mutableStateOf(false) }
                val view = androidx.compose.ui.platform.LocalView.current
                val n = countOf(f)
                val tile: @Composable () -> Unit = {
                    FolderTile(
                        f.name, "$n item${if (n == 1) "" else "s"}", f.style,
                        peeks = notes.count { home(it) == f.path }, height = 150.dp,
                        onTap = { onFolder(f.path) },
                        onLongPress = { view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); menu = true },
                    )
                }
                Box(Modifier.bnAnchor(anchor)) { tile() }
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
                        lifted = tile,
                    )
                }
            }
        }
        if (shownNotes.isNotEmpty() || (tag != null && filter != DeskFilter.Photos && filter != DeskFilter.Folders)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { SectionLabel("Notebooks") }
                        // BadNotes' view button: the Sort & view popover.
                        val viewAnchor = remember { BnAnchor() }
                        var viewMenu by remember { mutableStateOf(false) }
                        Box(Modifier.bnAnchor(viewAnchor)) {
                            BnIconButton(if (listView) Lucide.List else Lucide.LayoutGrid, "View options", { viewMenu = true }, size = 34.dp, iconSize = 17.dp)
                        }
                        ViewOptionsPopover(viewMenu, viewAnchor, { viewMenu = false }, onSelectAll = { selection.ids = shownNotes.map { it.id }.toSet() })
                    }
                    if (book.tags.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            com.badnotes.ink.ui.components.BnChip("All", selected = tag == null, onTap = { tag = null })
                            for (t in book.tags) com.badnotes.ink.ui.components.BnChip(
                                t, selected = tag == t, leading = { TagDot(book.colors[t] ?: com.badnotes.ink.data.TagBook.GREY) },
                                onTap = { tag = if (tag == t) null else t },
                            )
                        }
                    }
                }
            }
            // inside a folder, PDFs have a section of their own
            val books = if (open != null) shownNotes.filter { !it.isPdf } else shownNotes
            if (listView) {
                if (books.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "list") { NotebookList(books, actions) }
            } else items(books, key = { it.id }) { n -> NotebookCard(n, actions) }
            val pdfs = if (open != null) shownNotes.filter { it.isPdf } else emptyList()
            if (pdfs.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("PDFs") }
                items(pdfs, key = { "pdf:" + it.id }, span = { GridItemSpan(minOf(2, maxLineSpan)) }) { n -> PdfCard(n, actions) }
            }
        }
        if (filter == DeskFilter.Photos) {
            item(span = { GridItemSpan(maxLineSpan) }) { PhotosGrid(width - margin * 2) { actions.open(it) } }
        } else if (shownNotes.isEmpty() && shownFolders.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(vertical = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (open != null && filter == DeskFilter.All) "This folder is empty" else "Nothing here for this filter.",
                        textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted),
                    )
                    if (open != null && filter == DeskFilter.All) {
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BnButton("New folder", onNewFolder, icon = Lucide.FolderPlus)
                            BnButton("New notebook", onNew, kind = BnButtonKind.Primary, icon = Lucide.Plus)
                        }
                    }
                }
            }
        }
    }
}

/** "Desk / College / Physics": each part opens that folder; the last is where you are. */
@Composable
private fun Breadcrumbs(path: String, onFolder: (String) -> Unit) {
    val c = BnTheme.colors
    val parts = path.split('/').drop(1)
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Desk", Modifier.clip(RoundedCornerShape(6.dp)).clickable { onFolder("") }.padding(horizontal = 4.dp, vertical = 2.dp),
            style = BnType.body.copy(color = c.accent, fontWeight = FontWeight.Medium),
        )
        parts.forEachIndexed { i, name ->
            Text("/", Modifier.padding(horizontal = 4.dp), style = BnType.body.copy(color = c.faint))
            val last = i == parts.lastIndex
            val to = "/" + parts.take(i + 1).joinToString("/")
            Text(
                name, Modifier.clip(RoundedCornerShape(6.dp)).clickable(enabled = !last) { onFolder(to) }.padding(horizontal = 4.dp, vertical = 2.dp),
                style = BnType.body.copy(color = if (last) c.text else c.accent, fontWeight = if (last) FontWeight.SemiBold else FontWeight.Medium),
            )
        }
    }
}

/** The Whiteboards tab (BadNotes N18): every whiteboard, and New whiteboard. */
@Composable
private fun WhiteboardsPage(boards: List<NoteInfo>, margin: Dp, width: Dp, actions: NoteActions, onNew: () -> Unit, onTrash: () -> Unit) {
    val c = BnTheme.colors
    val wide = width >= 1100.dp
    LazyVerticalGrid(
        columns = GridCells.Fixed((((width - margin * 2) + 24.dp) / (240.dp + 24.dp)).toInt().coerceIn(1, 6)),
        contentPadding = PaddingValues(start = margin, end = margin, bottom = 126.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(top = 26.dp)) {
                HomeHeader(onTrash, boards.map { it.id })
                Spacer(Modifier.height(30.dp))
                HomeTitle("Whiteboards", "Endless canvases for brainstorming, mind maps and sketches", wide, trailing = {
                    BnButton("New whiteboard", onNew, kind = BnButtonKind.Primary, icon = Lucide.Plus)
                })
            }
        }
        if (boards.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "No whiteboards yet. Start one: it goes on as far as you scroll.", Modifier.fillMaxWidth().padding(vertical = 60.dp),
                    textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted),
                )
            }
        } else items(boards, key = { it.id }) { b -> BoardCard(b, actions) }
    }
}

/** A whiteboard on its tab: a dotted card with its name and when it was edited. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BoardCard(n: NoteInfo, actions: NoteActions) {
    val c = BnTheme.colors
    val anchor = remember { BnAnchor() }
    var menu by remember { mutableStateOf(false) }
    val selection = LocalSelection.current
    val shape = RoundedCornerShape(14.dp)
    Column {
        Box(
            Modifier.bnAnchor(anchor).fillMaxWidth().aspectRatio(4f / 3f).clip(shape).background(c.surface).border(
                if (n.id in selection.ids) 3.dp else 1.dp, if (n.id in selection.ids) c.accent else c.hairline, shape,
            ).combinedClickable(
                onClick = { if (selection.selecting) selection.toggle(n.id) else actions.open(n.id) },
                onLongClick = { if (selection.selecting) selection.toggle(n.id) else menu = true },
            ),
        ) {
            val dot = c.faint
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val g = 14.dp.toPx()
                var y = g
                while (y < size.height) {
                    var x = g
                    while (x < size.width) { drawCircle(dot, 1.2.dp.toPx(), androidx.compose.ui.geometry.Offset(x, y)); x += g }
                    y += g
                }
            }
            if (n.thumb.exists()) {
                val context = LocalContext.current
                AsyncImage(
                    model = ImageRequest.Builder(context).data(n.thumb).memoryCacheKey("${n.id}-${n.updated}").build(),
                    contentDescription = n.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
            } else Icon(Lucide.PenTool, null, Modifier.align(Alignment.Center).size(28.dp), tint = c.muted)
        }
        Spacer(Modifier.height(10.dp))
        Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
        Text("Edited ${homeMeta(n.updated).lowercase()}", maxLines = 1, style = BnType.caption.copy(color = c.muted))
    }
    NotebookMenu(n, menu, anchor, { menu = false }, actions)
}

/** A PDF in a folder (BadNotes N15): a small PDF cover, its name and pages. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PdfCard(n: NoteInfo, actions: NoteActions) {
    val c = BnTheme.colors
    val anchor = remember { BnAnchor() }
    var menu by remember { mutableStateOf(false) }
    val selection = LocalSelection.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.bnAnchor(anchor).fillMaxWidth().height(64.dp).clip(shape).background(c.surface)
            .border(if (n.id in selection.ids) 2.dp else 1.dp, if (n.id in selection.ids) c.accent else c.hairline, shape)
            .combinedClickable(
                onClick = { if (selection.selecting) selection.toggle(n.id) else actions.open(n.id) },
                onLongClick = { if (selection.selecting) selection.toggle(n.id) else menu = true },
            ).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp, 40.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFFF8DDE6)), contentAlignment = Alignment.BottomCenter) {
            Text("PDF", Modifier.padding(bottom = 4.dp), style = BnType.micro.copy(fontSize = 8.sp, color = c.muted, fontWeight = FontWeight.Bold))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
            Text(if (n.pageCount == 1) "1 page" else "${n.pageCount} pages", style = BnType.caption.copy(color = c.muted))
        }
    }
    NotebookMenu(n, menu, anchor, { menu = false }, actions)
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, style = BnType.section.copy(color = BnTheme.colors.text))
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
        CoverFrame(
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

/** BadNotes' cover frame: the page picture in a 3:4 card with a hairline, the star when favourite. */
@Composable
private fun CoverFrame(
    n: NoteInfo, favorite: Boolean, modifier: Modifier = Modifier, small: Boolean = false,
    selecting: Boolean = false, selected: Boolean = false,
) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val shape = RoundedCornerShape(if (small) 4.dp else 8.dp)
    // the selection ring: a desk-coloured gap, then the accent
    val ring by animateColorAsState(if (selected) c.accent else Color.Transparent, BnMotion.fast(), label = "ring")
    Box(
        modifier.fillMaxWidth().aspectRatio(3f / 4f)
            .border(4.dp, ring, RoundedCornerShape(if (small) 6.dp else 11.dp)).padding(if (selected || selecting) 5.dp else 0.dp)
            .shadow(if (small) 1.dp else 4.dp, shape, ambientColor = Color(0x1F000000), spotColor = Color(0x1F000000))
            .clip(shape).background(Color.White).border(1.dp, c.hairline, shape),
    ) {
        val design = remember(n.cover) { Covers.of(n.cover) }
        if (design != null) CoverArt(design, n.title, Modifier.fillMaxSize(), showTitle = !small)
        else AsyncImage(
            model = ImageRequest.Builder(context).data(n.thumb).memoryCacheKey("${n.id}-${n.updated}").build(),
            contentDescription = n.title, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            modifier = Modifier.fillMaxSize(),
        )
        if (n.isPdf && !small) {
            Text(
                "PDF", Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFD93025)).padding(horizontal = 5.dp, vertical = 1.dp),
                style = BnType.micro.copy(color = Color.White, fontWeight = FontWeight.Bold),
            )
        }
        if (favorite && !small && !selecting) {
            Icon(Lucide.Star, "Starred", Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp), tint = Color(0xFFF2A900))
        }
        if (selecting && !small) Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { SelectCheck(selected) }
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
        SelectionButton("Move", Lucide.FolderInput) { moving = true }
        SelectionButton(if (allStarred) "Unstar" else "Star", Lucide.Star) {
            for (n in sel) if ((n.id in favorites) == allStarred) Favorites.toggle(context, n.id)
        }
        if (sel.size == 1) SelectionButton("Rename", Lucide.PencilLine) { renaming = true }
        if (sel.size == 1) SelectionButton("Tags", Lucide.Tag) { tags = true }
        SelectionButton("Duplicate", Lucide.Copy) { for (n in sel) actions.duplicate(n); onDone() }
        SelectionButton("Cover", Lucide.Palette) { covering = true }
        if (sel.size == 1) SelectionButton("Export", Lucide.Share) { actions.share(sel.single()) }
        Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(22.dp).background(c.divider))
        SelectionButton("Delete", Lucide.Trash2, destructive = true) { deleting = true }
    }
    if (moving) MoveDialog(
        if (sel.size == 1) sel.single().title else "${sel.size} notebooks",
        sel.map { it.folder }.distinct().singleOrNull() ?: "\u0000",
        onMove = { to -> moving = false; for (n in sel) actions.move(n, to); onDone() },
        onDismiss = { moving = false },
    )
    if (renaming && sel.size == 1) RenameDialog(sel.single().title, onDone = { t -> renaming = false; if (t.isNotBlank()) { actions.rename(sel.single(), t.trim()); onDone() } }, onDismiss = { renaming = false })
    if (covering) CoverPicker(
        if (sel.size == 1) sel.single().title else "Notebook", sel.map { it.cover }.distinct().singleOrNull().orEmpty(),
        onApply = { covering = false; actions.setCover(sel, it); onDone() }, onDismiss = { covering = false },
    )
    if (tags && sel.size == 1) TagsDialog(sel.single().id, sel.single().title) { tags = false }
    if (deleting) {
        com.badnotes.ink.ui.components.BnDialog(
            visible = true,
            title = if (sel.size == 1) "Move “${sel.single().title}” to Trash?" else "Move ${sel.size} notebooks to Trash?",
            onDismiss = { deleting = false },
            message = "They stay in the Trash for 30 days, then they’re gone for good.",
            actions = listOf(
                com.badnotes.ink.ui.components.BnDialogAction("Cancel") { deleting = false },
                com.badnotes.ink.ui.components.BnDialogAction("Move to Trash", primary = true, destructive = true) {
                    deleting = false; actions.trashAll(sel); onDone()
                },
            ),
        )
    }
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
private fun NotebookMenu(n: NoteInfo, visible: Boolean, anchor: BnAnchor, onDismiss: () -> Unit, actions: NoteActions) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val favorites by Favorites.ids.collectAsState()
    var renaming by remember { mutableStateOf(false) }
    var tags by remember { mutableStateOf(false) }
    var confirmTrash by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var covering by remember { mutableStateOf(false) }
    if (covering) CoverPicker(n.title, n.cover, onApply = { covering = false; actions.setCover(listOf(n), it) }, onDismiss = { covering = false })
    val selection = LocalSelection.current
    // BadNotes' lifted hold menu for notebooks; whiteboards keep the small popover (Clear board).
    if (!n.board && visible) {
        val bytes = remember(n.id, n.updated) { n.thumb.parentFile?.walk()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L }
        NotebookHoldMenu(
            anchor = anchor.rect,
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
            lifted = { CoverFrame(n, favorite = n.id in favorites) },
        )
    }
    BnPopover(visible && n.board, anchor, onDismiss, width = 280.dp, padding = PaddingValues(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val fav = n.id in favorites
            QuickAction(Lucide.Star, if (fav) "Starred" else "Star", fav, Modifier.weight(1f)) { Favorites.toggle(context, n.id) }
            QuickAction(Lucide.Share, "Share", false, Modifier.weight(1f)) { onDismiss(); actions.share(n) }
            QuickAction(Lucide.Copy, "Copy", false, Modifier.weight(1f)) { onDismiss(); actions.duplicate(n) }
            val selection = LocalSelection.current
            QuickAction(Lucide.CircleCheck, "Select", false, Modifier.weight(1f)) { onDismiss(); selection.ids = setOf(n.id) }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp, horizontal = 4.dp).height(1.dp).background(c.divider))
        com.badnotes.ink.ui.components.BnMenuRow("Open", { onDismiss(); actions.open(n.id) }, icon = Lucide.BookOpen)
        com.badnotes.ink.ui.components.BnMenuRow("Rename", { onDismiss(); renaming = true }, icon = Lucide.PencilLine)
        com.badnotes.ink.ui.components.BnMenuRow("Tags", { onDismiss(); tags = true }, icon = Lucide.Tag)
        com.badnotes.ink.ui.components.BnMenuRow("Move to…", { onDismiss(); moving = true }, icon = Lucide.FolderInput)
        if (!n.board) com.badnotes.ink.ui.components.BnMenuRow("Cover", { onDismiss(); covering = true }, icon = Lucide.Palette)
        if (n.board) com.badnotes.ink.ui.components.BnMenuRow("Clear board", { onDismiss(); clearing = true }, icon = Lucide.Eraser)
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 4.dp).height(1.dp).background(c.divider))
        com.badnotes.ink.ui.components.BnMenuRow("Move to Trash", { onDismiss(); confirmTrash = true }, icon = Lucide.Trash2, destructive = true)
        Text(
            "${n.pageCount} page${if (n.pageCount == 1) "" else "s"} · edited ${homeMeta(n.updated, withTime = true).lowercase()}",
            Modifier.padding(start = 10.dp, top = 8.dp, end = 10.dp, bottom = 4.dp),
            style = BnType.micro.copy(color = c.muted),
        )
    }
    if (renaming) RenameNoteDialog(n.title, onSave = { t -> renaming = false; if (t.isNotBlank() && t != n.title) actions.rename(n, t.trim()) }, onDismiss = { renaming = false })
    if (tags) TagsDialog(n.id, n.title) { tags = false }
    if (clearing) {
        com.badnotes.ink.ui.components.BnDialog(
            visible = true, title = "Clear “${n.title}”?", onDismiss = { clearing = false },
            message = "Everything on it goes to the Trash for 30 days; the board starts empty.",
            actions = listOf(
                com.badnotes.ink.ui.components.BnDialogAction("Cancel") { clearing = false },
                com.badnotes.ink.ui.components.BnDialogAction("Clear", primary = true, destructive = true) { clearing = false; actions.clearBoard(n) },
            ),
        )
    }
    if (moving) MoveToDialog(n.title, n.folder, onMove = { to -> moving = false; actions.move(n, to) }, onDismiss = { moving = false })
    if (confirmTrash) TossDialog(tossTitle(listOf(n.title)), onConfirm = { confirmTrash = false; actions.trash(n) }, onDismiss = { confirmTrash = false })
}

/** One of the menu's top buttons: an icon over a label in a soft tile. */
@Composable
private fun QuickAction(icon: ImageVector, label: String, active: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val c = BnTheme.colors
    Column(
        modifier.height(58.dp).clip(RoundedCornerShape(12.dp)).background(if (active) c.accentTint else c.sunkenSoft).clickable(onClick = onTap),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (active) c.accentStrong else c.text)
        Spacer(Modifier.height(4.dp))
        Text(label, style = BnType.micro.copy(color = if (active) c.accentStrong else c.text2, fontWeight = FontWeight.Medium))
    }
}

@Composable
private fun RenameDialog(current: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    com.badnotes.ink.ui.components.BnDialog(
        visible = true, title = "Rename notebook", onDismiss = onDismiss,
        actions = listOf(
            com.badnotes.ink.ui.components.BnDialogAction("Cancel") { onDismiss() },
            com.badnotes.ink.ui.components.BnDialogAction("Rename", primary = true) { onDone(text) },
        ),
    ) {
        BnTextField(text, { text = it }, Modifier.fillMaxWidth(), autofocus = true, onSubmit = { onDone(text) })
    }
}

/** Which recent notes to show. */
private enum class Period(val label: String, val days: Int) { Today("Today", 0), Week("This week", 6), Month("This month", 30), All("All", Int.MAX_VALUE) }

@Composable
private fun RecentPage(notes: List<NoteInfo>, margin: Dp, width: Dp, actions: NoteActions, onTrash: () -> Unit) {
    val c = BnTheme.colors
    val opened by Recents.opened.collectAsState()
    var period by rememberSaveable { mutableStateOf(Period.Week) }
    val wide = width >= 1100.dp
    // opened or edited, whichever was later
    val times = notes.associate { it.id to maxOf(it.updated, opened[it.id] ?: 0L) }
    val shown = notes.filter { daysAgo(times[it.id]!!) <= period.days }.sortedByDescending { times[it.id] }
    val groups = shown.groupBy {
        when (val d = daysAgo(times[it.id]!!)) {
            in Int.MIN_VALUE..0 -> "Today"
            1 -> "Yesterday"
            in 2..6 -> "Earlier this week"
            in 7..30 -> "Earlier this month"
            else -> if (d < 0) "Today" else "Older"
        }
    }
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = margin, end = margin, bottom = 126.dp),
    ) {
        item {
            Column(Modifier.padding(top = 26.dp, bottom = 26.dp)) {
                HomeHeader(onTrash, shown.map { it.id })
                Spacer(Modifier.height(30.dp))
                HomeTitle("Recent", "Everything you opened or edited lately", wide, trailing = {
                    BnSegmented(Period.entries.map { BnSegment(it, it.label) }, period, { period = it }, Modifier.width(400.dp))
                })
                Spacer(Modifier.height(20.dp))
                RevisionDueCard(notes, actions)
            }
        }
        if (shown.isEmpty()) item {
            Text(
                if (notes.isEmpty()) "Notebooks you open will show here." else "Nothing in this period.",
                Modifier.fillMaxWidth().padding(vertical = 60.dp), textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted),
            )
        }
        for ((group, list) in groups) {
            item(key = "g$group") {
                Text(group, Modifier.padding(start = 4.dp, top = 14.dp, bottom = 8.dp), style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.SemiBold))
            }
            item(key = "c$group") {
                val shape = RoundedCornerShape(BnRadius.card)
                Column(Modifier.fillMaxWidth().shadow(2.dp, shape, ambientColor = Color(0x14000000), spotColor = Color(0x14000000)).background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)) {
                    list.forEachIndexed { i, n ->
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                        NotebookRow(n, actions, "Edited ${whenLabel(times[n.id]!!)}")
                    }
                }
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
            NotebookRow(n, actions, if (com.badnotes.ink.engine.QuizStore.isDue(context, n.id)) "Time to revise" else homeMeta(n.updated))
        }
    }
}

/**
 * A reminder of what's due for revision (BadNotes RevisionDueCard): the notes whose tape quiz is
 * due; one opens it, several list them. Takes no room when nothing is due.
 */
@Composable
private fun RevisionDueCard(notes: List<NoteInfo>, actions: NoteActions) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val due = remember(notes) { notes.filter { com.badnotes.ink.engine.QuizStore.isDue(context, it.id) } }
    if (due.isEmpty()) return
    var list by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(BnRadius.card)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(c.accentTint).border(1.dp, c.accentTintBorder, shape)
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
        com.badnotes.ink.ui.components.BnPopoverCard(Modifier.width(400.dp), padding = PaddingValues(8.dp)) {
            Text("Due for revision", Modifier.padding(start = 10.dp, top = 10.dp, bottom = 8.dp), style = BnType.section.copy(color = c.text))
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
    var menu by remember { mutableStateOf(false) }
    val selection = LocalSelection.current
    Row(
        Modifier.fillMaxWidth().height(maxOf(64.dp, rowSize(coverSize).row)).combinedClickable(
            onClick = { if (selection.selecting) selection.toggle(n.id) else actions.open(n.id) },
            onLongClick = { if (selection.selecting) selection.toggle(n.id) else menu = true },
        ).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selection.selecting) {
            SelectCheck(n.id in selection.ids)
            Spacer(Modifier.width(12.dp))
        }
        Box(Modifier.width(rowSize(coverSize).width)) { CoverFrame(n, false, small = true) }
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
    NotebookMenu(n, menu, anchor, { menu = false }, actions)
}

@Composable
private fun FavoritesPage(notes: List<NoteInfo>, margin: Dp, width: Dp, actions: NoteActions, onTrash: () -> Unit) {
    val c = BnTheme.colors
    val favorites by Favorites.ids.collectAsState()
    val sort by HomeView.sort.collectAsState()
    val listView by HomeView.list.collectAsState()
    val coverSize by HomeView.coverSize.collectAsState()
    val selection = LocalSelection.current
    val starred = HomeView.sorted(notes.filter { it.id in favorites }, sort)
    val wide = width >= 1100.dp
    LazyVerticalGrid(
        columns = GridCells.Fixed(columnsFor(width, margin, coverSize)),
        contentPadding = PaddingValues(start = margin, end = margin, bottom = 126.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(top = 26.dp)) {
                HomeHeader(onTrash, starred.map { it.id })
                Spacer(Modifier.height(30.dp))
                HomeTitle("Favorites", "Your favourite notebooks, folders and bookmarked pages", wide)
            }
        }
        if (starred.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(vertical = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Lucide.Star, null, Modifier.size(36.dp), tint = c.faint)
                    Spacer(Modifier.height(12.dp))
                    Text("Nothing starred yet", style = BnType.title.copy(color = c.text))
                    Spacer(Modifier.height(6.dp))
                    Text("Long-press a notebook or folder and tap Star to keep it here.", textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
                }
            }
        } else {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionLabel("Notebooks") }
                    val viewAnchor = remember { BnAnchor() }
                    var viewMenu by remember { mutableStateOf(false) }
                    Box(Modifier.bnAnchor(viewAnchor)) {
                        BnIconButton(if (listView) Lucide.List else Lucide.LayoutGrid, "View options", { viewMenu = true }, size = 34.dp, iconSize = 17.dp)
                    }
                    ViewOptionsPopover(viewMenu, viewAnchor, { viewMenu = false }, onSelectAll = { selection.ids = starred.map { it.id }.toSet() })
                }
            }
            if (listView) item(span = { GridItemSpan(maxLineSpan) }, key = "list") { NotebookList(starred, actions) }
            else items(starred, key = { it.id }) { n -> NotebookCard(n, actions) }
        }
    }
}

@Composable
private fun TrashPage(margin: Dp, onBack: () -> Unit, onRestored: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val entries by Trash.entries.collectAsState()
    var confirmEmpty by remember { mutableStateOf(false) }
    var forever by remember { mutableStateOf<TrashEntry?>(null) }
    val phone = LocalConfiguration.current.screenWidthDp < 600
    LaunchedEffect(Unit) { Trash.load(context) }
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = margin, end = margin, top = 26.dp, bottom = 40.dp),
    ) {
        item {
            Column(Modifier.padding(bottom = 26.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BnIconButton(Lucide.ChevronLeft, "Back", onBack)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Trash", style = BnType.display.copy(color = c.text))
                        Spacer(Modifier.height(6.dp))
                        Text("Items stay here for 30 days, then they’re gone for good", style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
                    }
                    if (entries.isNotEmpty()) BnButton("Empty trash", { confirmEmpty = true }, kind = BnButtonKind.Destructive, icon = Lucide.Trash2)
                }
            }
        }
        if (entries.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Lucide.Trash2, null, Modifier.size(36.dp), tint = c.faint)
                Spacer(Modifier.height(12.dp))
                Text("The trash is empty", style = BnType.title.copy(color = c.text))
                Spacer(Modifier.height(6.dp))
                Text("Notes you delete wait here for 30 days.", style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
            }
        } else item {
            val shape = RoundedCornerShape(BnRadius.card)
            Column(Modifier.fillMaxWidth().background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)) {
                entries.forEachIndexed { i, e ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                    val days = ((e.expires - System.currentTimeMillis()) / 86_400_000L).toInt().coerceIn(0, 30)
                    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(34.dp, 44.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).border(1.dp, c.hairline, RoundedCornerShape(4.dp))) {
                            AsyncImage(e.thumb, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                            Spacer(Modifier.height(2.dp))
                            Text("Notebook · deleted ${shortDate(e.deletedAt)}", maxLines = 1, style = BnType.caption.copy(color = c.muted))
                        }
                        if (!phone) {
                            Text("Deleted forever in $days day${if (days == 1) "" else "s"}", Modifier.width(140.dp), style = BnType.caption.copy(color = c.muted))
                            Spacer(Modifier.width(14.dp))
                            BnButton("Restore", { scope.launch { Trash.restore(context, e); onRestored() } }, height = 32.dp)
                            Spacer(Modifier.width(14.dp))
                            BnButton("Delete forever", { forever = e }, kind = BnButtonKind.Destructive, height = 32.dp)
                            Spacer(Modifier.width(8.dp))
                        } else {
                            BnIconButton(Lucide.RotateCcw, "Restore", { scope.launch { Trash.restore(context, e); onRestored() } })
                            BnIconButton(Lucide.Trash2, "Delete forever", { forever = e }, tint = c.danger)
                        }
                    }
                }
            }
        }
    }
    if (confirmEmpty) {
        val n = entries.size
        com.badnotes.ink.ui.components.BnDialog(
            visible = true, title = "Empty Trash?", onDismiss = { confirmEmpty = false },
            message = "$n item${if (n == 1) " is" else "s are"} deleted forever. This can't be undone.",
            actions = listOf(
                com.badnotes.ink.ui.components.BnDialogAction("Cancel") { confirmEmpty = false },
                com.badnotes.ink.ui.components.BnDialogAction("Empty Trash", primary = true, destructive = true) {
                    confirmEmpty = false; scope.launch { Trash.empty(context) }
                },
            ),
        )
    }
    forever?.let { e ->
        com.badnotes.ink.ui.components.BnDialog(
            visible = true, title = "Delete “${e.name}” forever?", onDismiss = { forever = null },
            message = "This can't be undone.",
            actions = listOf(
                com.badnotes.ink.ui.components.BnDialogAction("Cancel") { forever = null },
                com.badnotes.ink.ui.components.BnDialogAction("Delete forever", primary = true, destructive = true) {
                    forever = null; scope.launch { Trash.deleteForever(context, e) }
                },
            ),
        )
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
private suspend fun shareNote(context: android.content.Context, n: NoteInfo) {
    val file = withContext(Dispatchers.IO) {
        val out = File(context.cacheDir, "shared").apply { mkdirs() }
        out.listFiles()?.forEach { it.delete() }
        val safe = n.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "Note" }
        val file = File(out, "$safe.${com.badnotes.ink.export.NoteExporter.NOTE_EXT}")
        val root = File(File(context.filesDir, "notes"), n.id).canonicalFile
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            root.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") && it.name != "ocr.json" }.forEach { f ->
                zip.putNextEntry(ZipEntry(f.canonicalFile.relativeTo(root).invariantSeparatorsPath))
                FileInputStream(f).use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        file
    }
    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType("application/octet-stream")
        .putExtra(android.content.Intent.EXTRA_STREAM, uri)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(android.content.Intent.createChooser(send, "Share notebook"))
}
