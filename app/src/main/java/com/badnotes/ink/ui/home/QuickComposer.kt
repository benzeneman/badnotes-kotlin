package com.badnotes.ink.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.doOnLayout
import com.badnotes.ink.BadNotesApp
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.engine.NoteEditor
import com.badnotes.ink.model.EraserMode
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.SizePresets
import com.badnotes.ink.model.Tool
import com.badnotes.ink.model.ToolState
import com.badnotes.ink.render.InkCanvasView
import com.badnotes.ink.render.PageThumbnails
import com.badnotes.ink.render.QualityGovernor
import com.badnotes.ink.render.SceneRenderer
import com.badnotes.ink.render.TileCache
import com.badnotes.ink.render.ViewState
import com.badnotes.ink.render.Viewport
import com.badnotes.ink.ui.components.bnFrosted
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnColorDot
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnPathIcon
import com.badnotes.ink.ui.components.BnPopover
import com.badnotes.ink.ui.components.BnSlider
import com.badnotes.ink.ui.components.BnToolIcons
import com.badnotes.ink.ui.components.bnAnchor
import com.badnotes.ink.ui.editor.ColorPanelBody
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The composer's tools (BadNotes `QuickTool`). */
private enum class QuickTool(val engine: Tool?) { Fountain(Tool.FOUNTAIN), Ball(Tool.BALL), Highlighter(Tool.HIGHLIGHTER), Eraser(Tool.ERASER), Text(null) }

private val PenColors = listOf(0xFF1C1C1E, 0xFF2A55B8, 0xFFD13A3A, 0xFF2F9E77, 0xFF7C4DCC, 0xFFE07B1A).map { it.toInt() }
private val HighlighterColors = listOf(0xFFFFD233, 0xFF7ED957, 0xFFFF8FC8, 0xFF6EC6FF).map { it.toInt() }

/** A checklist line while it is written: its words and whether it is ticked. */
private class CheckRow(val id: Long, text: String, done: Boolean) {
    var text by mutableStateOf(text)
    var done by mutableStateOf(done)
}

/** What the composer had last time (tool, sizes, ink colours and their rows, the paper), for the next one. */
private class QuickPrefs(context: android.content.Context) {
    private val p = context.getSharedPreferences("quick_composer", android.content.Context.MODE_PRIVATE)
    private fun ints(k: String): List<Int>? = p.getString(k, null)?.split(',')?.mapNotNull { it.toIntOrNull() }?.takeIf { it.isNotEmpty() }
    val tool: QuickTool? = p.getString("tool", null)?.let { n -> QuickTool.entries.firstOrNull { it.name == n } }
    val pen: Int? = if (p.contains("pen")) p.getInt("pen", 0) else null
    val highlighter: Int? = if (p.contains("hl")) p.getInt("hl", 0) else null
    val penRow: List<Int>? = ints("penRow")?.takeIf { it.size == PenColors.size }
    val hlRow: List<Int>? = ints("hlRow")?.takeIf { it.size == HighlighterColors.size }
    val pinned: List<Int> = ints("pinned") ?: emptyList()
    val paper: Int? = if (p.contains("paper")) p.getInt("paper", 0) else null
    fun size(t: Tool): Float? = if (p.contains("size." + t.name)) p.getFloat("size." + t.name, 0f) else null

    fun save(tool: QuickTool, pen: Int, hl: Int, penRow: List<Int>, hlRow: List<Int>, pinned: List<Int>, sizes: Map<Tool, Float>) {
        p.edit().apply {
            putString("tool", tool.name)
            putInt("pen", pen)
            putInt("hl", hl)
            putString("penRow", penRow.joinToString(","))
            putString("hlRow", hlRow.joinToString(","))
            putString("pinned", pinned.joinToString(","))
            for ((t, v) in sizes) putFloat("size." + t.name, v)
        }.apply()
    }
    fun savePaper(i: Int) = p.edit().putInt("paper", i).apply()
}

/**
 * The quick note's handwriting page, open in the notebook engine (the same view, pens and saving
 * as a notebook), but without the editor around it.
 */
private class QuickPad(
    val id: String,
    val doc: NoteDocument,
    val tiles: TileCache,
    val editor: NoteEditor,
    val scene: SceneRenderer,
    val viewport: Viewport,
    val quality: QualityGovernor,
) {
    @Volatile var view: InkCanvasView? = null

    val hasInk: Boolean get() = doc.pages.first().let { it.inks.isNotEmpty() || it.objects.isNotEmpty() }

    /** Saves what is written (queued edits first), then frees the engine; [after] runs once saved. */
    suspend fun finish(after: suspend () -> Unit = {}) {
        withContext(editor.editDispatcher) {}
        editor.saveNow(force = true)
        editor.close()
        tiles.close()
        scene.thumbs.close()
        after()
        com.badnotes.ink.sync.OpenNotes.close(id)
    }

    /** The page as a picture (the paper too), to show while the dialog opens and closes. */
    fun snapshot(widthPx: Int): ImageBitmap? = runCatching {
        val page = doc.pages.first()
        val k = widthPx / page.width
        val b = android.graphics.Bitmap.createBitmap(widthPx, (page.height * k).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        val m = android.graphics.Matrix().apply { setScale(k, k) }
        com.badnotes.ink.render.PageRenderer.draw(android.graphics.Canvas(b), page, m, page.pageBounds, paperDrawn = false, ignorePlayback = true)
        b.asImageBitmap()
    }.getOrNull()

    companion object {
        suspend fun open(context: android.content.Context, id: String): QuickPad {
            val app = context.applicationContext as BadNotesApp
            val repo = NoteRepository(context)
            com.badnotes.ink.sync.OpenNotes.open(id)
            com.badnotes.ink.sync.OpenNotes.awaitStable(id)
            val doc = repo.load(id)
            val quality = QualityGovernor(context)
            lateinit var pad: QuickPad
            val tiles = TileCache(doc, { null }, 24 * 1024 * 1024) { pad.view?.requestScene() }
            val editor = NoteEditor(doc, tiles, repo, { null }, app.appScope) { pad.view?.requestScene() }
            val thumbs = PageThumbnails(doc, { null }, 2 * 1024 * 1024) { pad.view?.requestScene() }
            pad = QuickPad(id, doc, tiles, editor, SceneRenderer(doc, tiles, quality, thumbs), Viewport(doc), quality)
            return pad
        }
    }
}

/**
 * New quick note / Edit quick note (BadNotes `showQuickComposer`): close, the title, undo and redo
 * and Pin (Save when editing); the note on a grey stage, written on right there with the notebook
 * engine's pens; along the bottom the pens, eraser, type, checklist, camera and gallery, the ink
 * colours and size for a pen, and the paper colours. ✕ or back throws it away (a tap outside doesn't).
 * Phones: a page of its own.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickNoteDialog(start: BoardItem, isNew: Boolean, onSaved: () -> Unit = {}, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val app = context.applicationContext as BadNotesApp
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val phone = LocalConfiguration.current.screenWidthDp < 600
    val hand = handFont()
    val ink = Color(0xFF1C1C1E)

    val prefs = remember { QuickPrefs(context) }
    // BadNotes: a checklist note is its title, then one ticked-or-not item a line
    var checklist by remember { mutableStateOf(start.checklist.isNotEmpty()) }
    var text by remember { mutableStateOf(start.text) } // the words, or the checklist's title
    val rows = remember { mutableStateListOf<CheckRow>().apply { start.checklist.forEachIndexed { i, ch -> add(CheckRow(i.toLong(), ch.text, ch.done)) } } }
    var nextRow by remember { mutableStateOf(start.checklist.size.toLong()) }
    var color by remember { mutableIntStateOf(prefs.paper?.takeIf { isNew && it in QuickBoard.colors.indices } ?: start.color) }
    var tool by remember {
        mutableStateOf(if (!isNew && start.ink == null && (start.text.isNotEmpty() || start.checklist.isNotEmpty())) QuickTool.Text else prefs.tool ?: QuickTool.Fountain)
    }
    val penRow = remember { mutableStateListOf<Int>().apply { addAll(prefs.penRow ?: PenColors) } }
    val hlRow = remember { mutableStateListOf<Int>().apply { addAll(prefs.hlRow ?: HighlighterColors) } }
    var penColor by remember { mutableIntStateOf(prefs.pen?.takeIf { it in penRow } ?: penRow.first()) }
    var hlColor by remember { mutableIntStateOf(prefs.highlighter?.takeIf { it in hlRow } ?: hlRow.first()) }
    val sizes = remember { mutableStateOf(listOf(Tool.FOUNTAIN, Tool.BALL, Tool.HIGHLIGHTER).associateWith { prefs.size(it)?.let { v -> SizePresets.clamp(it, v) } ?: SizePresets.default(it) }) }
    var pinned by remember { mutableStateOf(prefs.pinned) }
    val focus = remember { FocusRequester() }
    // remembered for the next note
    LaunchedEffect(tool, penColor, hlColor, sizes.value, pinned, penRow.toList(), hlRow.toList()) {
        prefs.save(tool, penColor, hlColor, penRow.toList(), hlRow.toList(), pinned, sizes.value)
    }

    // ---- the checklist: a line each, Enter starts the next, Backspace on an empty one joins it up ----
    val rowFocus = remember { mutableMapOf<Long, FocusRequester>() }
    fun focusOf(id: Long) = rowFocus.getOrPut(id) { FocusRequester() }
    var focusTo by remember { mutableStateOf<Long?>(null) } // -1: the title
    LaunchedEffect(focusTo) {
        val id = focusTo ?: return@LaunchedEffect
        withFrameNanos { } // the new line is laid out first
        runCatching { if (id < 0) focus.requestFocus() else focusOf(id).requestFocus() }
        focusTo = null
    }
    fun newRow(at: Int, words: String = ""): CheckRow = CheckRow(nextRow++, words, false).also { rows.add(at.coerceIn(0, rows.size), it) }
    fun toggleChecklist() {
        if (!checklist) {
            // the lines typed so far: the first is the title, the rest the items
            val lines = text.split('\n')
            text = lines.first()
            rows.clear()
            lines.drop(1).filter { it.isNotBlank() }.forEach { newRow(rows.size, it.trim()) }
            if (rows.isEmpty()) newRow(0)
            checklist = true
            tool = QuickTool.Text
            focusTo = if (text.isEmpty()) -1L else rows.last().id
        } else {
            text = (listOf(text) + rows.map { it.text }).filter { it.isNotBlank() }.joinToString("\n")
            rows.clear()
            checklist = false
        }
    }

    // The page it is written on: a fresh quick-ink note, or a copy of the one it has (so Close
    // can throw the changes away). Opened in the engine once the dialog is up.
    var pad by remember { mutableStateOf<QuickPad?>(null) }
    var still by remember { mutableStateOf<ImageBitmap?>(null) }
    val idle = remember { kotlinx.coroutines.flow.MutableStateFlow(false) }
    val canUndo by (pad?.editor?.canUndo ?: idle).collectAsState()
    val canRedo by (pad?.editor?.canRedo ?: idle).collectAsState()
    LaunchedEffect(Unit) {
        val repo = NoteRepository(context)
        val argb = QuickBoard.colors[color].toArgb()
        val id = withContext(Dispatchers.IO) {
            val from = start.ink?.let { File(File(context.filesDir, "notes"), it) }?.takeIf { it.exists() }
            if (from != null) {
                val copy = UUID.randomUUID().toString()
                from.copyRecursively(File(from.parentFile, copy))
                copy
            } else null
        } ?: repo.createQuickInk(argb)
        repo.setQuickPaper(id, argb)
        pad = QuickPad.open(context, id)
    }
    var done by remember { mutableStateOf(false) }

    /** The paper takes a colour (the page's paper in the engine too). Not an edit: undo leaves it. */
    fun paper(i: Int) {
        color = i
        prefs.savePaper(i)
        val p = pad ?: return
        val argb = QuickBoard.colors[i].toArgb()
        scope.launch(p.editor.editDispatcher) {
            for (pg in p.doc.pages) {
                pg.setPaper(pg.paper.copy(color = argb))
                p.tiles.invalidatePage(pg)
            }
            p.editor.scheduleSave()
            p.view?.requestScene()
        }
    }

    // ---- open and close (BadNotes: fade and grow from 0.96, 200 ms) ----
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(200, easing = BnMotion.Ease)) }
    /** Leaves: the page turns into a picture (a SurfaceView can't fade), then it all fades out. */
    fun leave(then: () -> Unit) {
        if (done) return
        done = true
        pad?.let { still = it.snapshot(900) }
        scope.launch {
            shown.animateTo(0f, tween(150, easing = BnMotion.Ease))
            then()
            onDismiss()
        }
    }
    fun discard() = leave {
        val p = pad
        app.appScope.launch {
            if (p != null) p.finish { p.doc.dir.deleteRecursively() }
        }
    }
    fun pin() = leave {
        val p = pad
        val title = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        val checks = if (checklist) rows.filter { it.text.isNotBlank() }.map { BoardCheck(it.text.trim(), it.done) } else emptyList()
        val empty = title.isEmpty() && checks.isEmpty()
        if (!isNew) onSaved()
        app.appScope.launch {
            val hasInk = p?.hasInk == true
            p?.finish { if (!hasInk) p.doc.dir.deleteRecursively() }
            if (empty && !hasInk) {
                if (!isNew) QuickBoard.remove(context, start.id)
                return@launch
            }
            QuickBoard.put(context, start.copy(text = title, checklist = checks, color = color, ink = if (hasInk) p?.id else null, updated = System.currentTimeMillis()))
            // the page it had before is replaced by the copy just written on
            start.ink?.takeIf { it != p?.id }?.let { withContext(Dispatchers.IO) { File(File(context.filesDir, "notes"), it).deleteRecursively() } }
        }
    }
    // A photo is pinned as its own item; the note being written is let go.
    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { discard(); app.appScope.launch { QuickBoard.pinPhoto(context, uri) } }
    }
    var cameraUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val takePhoto = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraUri
        if (ok && uri != null) { discard(); app.appScope.launch { QuickBoard.pinPhoto(context, uri) } }
    }
    fun openCamera() {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", File(dir, "quick-${System.currentTimeMillis()}.jpg"))
        cameraUri = uri
        runCatching { takePhoto.launch(uri) }
    }

    fun toolState() = ToolState(
        tool = tool.engine ?: Tool.FOUNTAIN,
        colorNow = mapOf(Tool.FOUNTAIN.name to penColor, Tool.BALL.name to penColor, "pen" to penColor, "highlighter" to hlColor),
        sizes = Tool.entries.associateWith { SizePresets.default(it) } + sizes.value,
        eraserMode = EraserMode.STROKE,
        fingerDraws = true,
    )
    // the engine follows the bar
    LaunchedEffect(pad, tool, penColor, hlColor, sizes.value) {
        pad?.view?.let { v -> v.toolState = toolState(); v.readOnly = tool == QuickTool.Text }
    }

    // ---- the parts ----
    val header: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, top = 8.dp, end = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundClose({ discard() })
            Spacer(Modifier.width(10.dp))
            Text(if (isNew) "New quick note" else "Edit quick note", Modifier.weight(1f), maxLines = 1, style = BnType.title.copy(color = c.text))
            BnIconButton(Lucide.Undo2, "Undo", if (canUndo) ({ pad?.editor?.undo(); Unit }) else null)
            BnIconButton(Lucide.Redo2, "Redo", if (canRedo) ({ pad?.editor?.redo(); Unit }) else null)
            Spacer(Modifier.width(8.dp))
            BnButton(if (isNew) "Pin" else "Save", { pin() }, Modifier.width(80.dp), kind = BnButtonKind.Primary)
        }
    }

    val stage: @Composable ColumnScope.() -> Unit = {
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).background(c.sunkenSoft)) {
            val stageW = constraints.maxWidth
            val stageH = constraints.maxHeight
            val page = pad?.doc?.pages?.first()
            var vs by remember { mutableStateOf<ViewState?>(null) }
            var fitScale by remember { mutableFloatStateOf(1f) }
            val inset = with(density) { 48.dp.toPx() }
            /** The whole note in view, in the middle (BadNotes: room − 48, the note's own shape). */
            fun fit(v: InkCanvasView) {
                val p = v.viewport
                val pg = pad?.doc?.pages?.first() ?: return
                val st = p.state
                if (st.width <= 1) return
                val s = min((st.width - inset) / pg.width, (st.height - inset) / pg.height)
                p.setState(ViewState(s, (st.width - pg.width * s) / 2f - pg.left * s, (st.height - pg.height * s) / 2f - pg.top * s, st.width, st.height))
                fitScale = s
                vs = p.state
                v.requestScene()
            }
            // Where the paper is on the stage (px): the engine's page, or the same box worked out
            // here before it is open.
            val paperW = page?.let { pg -> min((stageW - inset) / pg.width, (stageH - inset) / pg.height) * pg.width }
                ?: min(stageW - inset, (stageH - inset) * (840f / 720f))
            val scale = vs?.scale ?: (page?.let { paperW / it.width } ?: 1f)
            val pageW = (page?.width ?: 840f) * scale
            val pageH = (page?.height ?: 720f) * scale
            val left = vs?.let { it.tx + (page?.left ?: 0f) * it.scale } ?: ((stageW - pageW) / 2f)
            val top = vs?.let { it.ty + (page?.top ?: 0f) * it.scale } ?: ((stageH - pageH) / 2f)
            val ready = pad != null && shown.value >= 1f && !done

            if (ready) {
                val p = pad!!
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        InkCanvasView(ctx, p.doc, p.editor, p.scene, p.viewport, p.quality).also { v ->
                            v.horizontalByDefault = true // one page, held in the middle of the stage
                            v.toolState = toolState()
                            v.readOnly = tool == QuickTool.Text
                            v.onViewportMoved = { _, _ -> vs = v.viewport.state }
                            v.onZoomChanged = { vs = v.viewport.state }
                            p.view = v
                            v.doOnLayout { fit(v) }
                        }
                    },
                    onRelease = { if (p.view === it) p.view = null },
                )
            } else {
                // opening / closing: the note as a picture where the page will be
                val pic = still
                Box(
                    Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                        .size(with(density) { pageW.toDp() }, with(density) { pageH.toDp() })
                        .shadow(2.dp, RoundedCornerShape(4.dp)).background(QuickBoard.colors[color]),
                ) {
                    if (pic != null) Image(pic, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    else start.ink?.let { QuickInk(it, Modifier.fillMaxSize()) }
                }
            }

            // BadNotes rounds the page's corners (r4): the engine draws a square page, so the
            // desk is drawn over its corners
            if (ready) {
                val desk = Color(com.badnotes.ink.render.deskColor())
                val r = with(density) { 4.dp.toPx() }
                Canvas(Modifier.fillMaxSize()) {
                    val rect = androidx.compose.ui.geometry.Rect(left, top, left + pageW, top + pageH)
                    val mask = androidx.compose.ui.graphics.Path().apply {
                        fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd
                        addRect(rect)
                        addRoundRect(androidx.compose.ui.geometry.RoundRect(rect, androidx.compose.ui.geometry.CornerRadius(r)))
                    }
                    drawPath(mask, desk)
                }
            }

            // the typing, over the paper; it takes touches only with Type (a pen writes over it)
            val wDp = with(density) { pageW.toDp() }
            val font = with(density) { (pageW * 0.06f).toSp() }
            val style = TextStyle(fontFamily = hand, fontSize = font, fontWeight = FontWeight.Bold, color = ink, lineHeight = font * 1.1f)
            val hint = style.copy(fontWeight = FontWeight.Normal, color = Color(0x661C1C1E))
            val typing = tool == QuickTool.Text
            Box(
                Modifier.offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                    .size(wDp, with(density) { pageH.toDp() }).padding(wDp * 0.05f),
            ) {
                if (typing) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                if (!checklist) {
                    if (typing) BasicTextField(text, { text = it }, Modifier.fillMaxSize().focusRequester(focus), textStyle = style, cursorBrush = SolidColor(ink))
                    else if (text.isNotEmpty()) Text(text, style = style)
                    if (text.isEmpty() && !canUndo && start.ink == null) Text("Write something…", style = hint)
                } else Column {
                    // the title: Enter goes on to the first item
                    Box {
                        if (typing) BasicTextField(
                            text,
                            { v ->
                                if ('\n' in v) {
                                    text = v.substringBefore('\n')
                                    val rest = v.substringAfter('\n').replace("\n", "")
                                    focusTo = (if (rest.isNotEmpty() || rows.isEmpty()) newRow(0, rest) else rows.first()).id
                                } else text = v
                            },
                            Modifier.fillMaxWidth().focusRequester(focus), textStyle = style, cursorBrush = SolidColor(ink),
                        ) else Text(text, style = style)
                        if (text.isEmpty()) Text("Title", style = hint)
                    }
                    val boxSize = with(density) { (pageW * 0.042f).toDp() }
                    for (row in rows) key(row.id) {
                        Row(Modifier.fillMaxWidth().padding(top = boxSize * 0.25f), verticalAlignment = Alignment.CenterVertically) {
                            // the tick box: a tap ticks it, whatever the tool
                            Box(
                                Modifier.size(boxSize * 1.6f).clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = if (row.done) "Untick" else "Tick") { row.done = !row.done },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.size(boxSize).clip(RoundedCornerShape(boxSize * 0.22f))
                                        .background(if (row.done) ink else Color.Transparent)
                                        .border(2.dp, ink, RoundedCornerShape(boxSize * 0.22f)),
                                    contentAlignment = Alignment.Center,
                                ) { if (row.done) Icon(Lucide.Check, null, Modifier.size(boxSize * 0.8f), tint = Color.White) }
                            }
                            Spacer(Modifier.width(boxSize * 0.4f))
                            val rowStyle = if (row.done) style.copy(color = Color(0x991C1C1E), textDecoration = TextDecoration.LineThrough) else style
                            Box(Modifier.weight(1f)) {
                                if (typing) BasicTextField(
                                    row.text,
                                    { v ->
                                        if ('\n' in v) {
                                            // Enter: the words after the cursor start the next item
                                            row.text = v.substringBefore('\n')
                                            focusTo = newRow(rows.indexOf(row) + 1, v.substringAfter('\n').replace("\n", "")).id
                                        } else row.text = v
                                    },
                                    Modifier.fillMaxWidth().focusRequester(focusOf(row.id)).onPreviewKeyEvent { e ->
                                        if (e.type == KeyEventType.KeyDown && e.key == Key.Backspace && row.text.isEmpty()) {
                                            val i = rows.indexOf(row)
                                            rows.remove(row)
                                            rowFocus.remove(row.id)
                                            focusTo = if (i > 0) rows[i - 1].id else -1L
                                            true
                                        } else false
                                    },
                                    textStyle = rowStyle, cursorBrush = SolidColor(ink),
                                ) else Text(row.text, style = rowStyle)
                                if (row.text.isEmpty()) Text("List item", style = hint)
                            }
                        }
                    }
                }
            }

            // the zoom; a tap fits the note again
            val pct = vs?.let { (it.scale / fitScale * 100f).roundToInt() } ?: 100
            Text(
                "$pct%",
                Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).clip(RoundedCornerShape(999.dp)).background(c.surface)
                    .border(1.dp, c.hairline, RoundedCornerShape(999.dp))
                    .clickable { pad?.view?.let { fit(it) } }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                style = BnType.micro.copy(color = c.text2),
            )
        }
    }

    val dock: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        FlowRow(
            Modifier.fillMaxWidth().background(c.surface).padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val mid = Modifier.align(Alignment.CenterVertically)
            DockTool("Fountain pen", tool == QuickTool.Fountain, mid, { tool = QuickTool.Fountain }) { BnPathIcon(BnToolIcons.fountain, c.text, size = 18.dp) }
            DockTool("Ballpoint pen", tool == QuickTool.Ball, mid, { tool = QuickTool.Ball }) { BnPathIcon(BnToolIcons.pencil, c.text, size = 18.dp) }
            DockTool("Highlighter", tool == QuickTool.Highlighter, mid, { tool = QuickTool.Highlighter }) { BnPathIcon(BnToolIcons.highlighter, c.text, size = 18.dp) }
            DockTool("Eraser", tool == QuickTool.Eraser, mid, { tool = QuickTool.Eraser }) { BnPathIcon(BnToolIcons.eraser, c.text, size = 18.dp) }
            DockTool("Type", tool == QuickTool.Text, mid, { tool = QuickTool.Text }) { Icon(Lucide.Type, null, Modifier.size(18.dp), tint = c.text) }
            DockTool("Checklist", checklist, mid, { toggleChecklist() }) { Icon(Lucide.ListChecks, null, Modifier.size(18.dp), tint = c.text) }
            if (isNew) {
                DockTool("Pin a photo from the camera", false, mid, { openCamera() }) { Icon(Lucide.Camera, null, Modifier.size(18.dp), tint = c.text) }
                DockTool("Pin a photo from the gallery", false, mid, {
                    pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Icon(Lucide.Image, null, Modifier.size(18.dp), tint = c.text) }
            }
            val hl = tool == QuickTool.Highlighter
            val engineTool = tool.engine
            if (engineTool != null && engineTool != Tool.ERASER) {
                DockDivider(mid)
                val row = if (hl) hlRow else penRow
                val now = if (hl) hlColor else penColor
                // as in the notebook's bar: a tap on the chosen colour changes that colour
                val anchor = remember { BnAnchor() }
                var replace by remember { mutableIntStateOf(-1) }
                row.forEachIndexed { i, col ->
                    val chosen = col == now
                    BnColorDot(
                        Color(col), chosen,
                        { if (chosen) replace = i else if (hl) hlColor = col else penColor = col },
                        if (chosen) mid.bnAnchor(anchor) else mid,
                        label = if (chosen) "Change colour" else "Ink colour",
                    )
                }
                BnPopover(replace >= 0, anchor, { replace = -1 }, width = 320.dp, preferAbove = true) {
                    Text("Change color", style = BnType.title.copy(color = c.text))
                    Spacer(Modifier.height(10.dp))
                    ColorPanelBody(
                        color = remember { now },
                        presets = if (hl) HighlighterColors else com.badnotes.ink.model.BarColors.presets,
                        pinned = pinned, setPinned = { pinned = it },
                        replacing = true,
                        onChanged = { v ->
                            val i = replace
                            if (i in row.indices) row[i] = v
                            if (hl) hlColor = v else penColor = v
                        },
                        fill = null,
                    )
                }
                DockDivider(mid)
                Icon(Lucide.SlidersHorizontal, null, mid.size(16.dp), tint = c.muted)
                val d = SizePresets.default(engineTool)
                BnSlider(
                    sizes.value[engineTool] ?: d,
                    { v -> sizes.value = sizes.value + (engineTool to v) },
                    mid.width(140.dp),
                    range = d * 0.4f..d * 3f,
                )
            }
            DockDivider(mid)
            QuickBoard.colors.forEachIndexed { i, col -> BnColorDot(col, i == color, { paper(i) }, mid, label = "Paper colour") }
        }
    }

    val body: @Composable ColumnScope.() -> Unit = {
        header()
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        stage()
        dock()
    }

    Dialog(
        onDismissRequest = { discard() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w -> LaunchedEffect(w) { w.setDimAmount(0f) } }
        DisposableEffect(Unit) { onDispose { if (!done) pad?.let { p -> app.appScope.launch { p.finish { p.doc.dir.deleteRecursively() } } } } }
        if (phone) {
            Column(
                Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.background(c.surface)
                    .statusBarsPadding().navigationBarsPadding().imePadding(),
                content = body,
            )
        } else {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // BadNotes: inset 12.5 % at the sides, 6 % at the top and 5 % at the bottom
                val h = maxHeight
                val sideIn = maxWidth * 0.125f
                val topIn = max(h.value * 0.06f, 36f).dp
                val bottomIn = max(h.value * 0.05f, 24f).dp
                Box(
                    // a tap outside does nothing: only ✕ (or back) closes it
                    Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.background(c.scrim)
                        .clickable(remember { MutableInteractionSource() }, null) {},
                )
                Column(
                    Modifier.padding(start = sideIn, top = topIn, end = sideIn, bottom = bottomIn).fillMaxSize().imePadding()
                        .graphicsLayer {
                            alpha = shown.value
                            val s = BnMotion.POPOVER_START_SCALE + (1f - BnMotion.POPOVER_START_SCALE) * shown.value
                            scaleX = s; scaleY = s
                        }
                        .bnFrosted(c, HomeCardShape)
                        .clickable(remember { MutableInteractionSource() }, null) {},
                    content = body,
                )
            }
        }
    }
}

/** A tool in the composer's dock (BadNotes `_DockTool`): 40 dp, r10, the chosen one on the accent tint. */
@Composable
private fun DockTool(description: String, selected: Boolean, modifier: Modifier, onTap: () -> Unit, icon: @Composable () -> Unit) {
    val c = BnTheme.colors
    Box(
        modifier.padding(end = 2.dp).size(40.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) c.accentTint else Color.Transparent)
            .clickable(onClickLabel = description, onClick = onTap),
        contentAlignment = Alignment.Center,
    ) { icon() }
}

@Composable
private fun DockDivider(modifier: Modifier) {
    Box(modifier.padding(horizontal = 6.dp).size(1.dp, 26.dp).background(BnTheme.colors.hairline))
}
