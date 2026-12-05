package com.badnotes.ink.ui.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import kotlin.math.roundToInt
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import com.badnotes.ink.ui.components.BnM3DropdownMenu as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.Paper
import com.badnotes.ink.model.PaperKind
import com.badnotes.ink.model.PaperPattern
import com.badnotes.ink.render.PageRenderer
import com.badnotes.ink.ui.theme.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The paper new notebooks start with ("Set as default"), with its page size. */
object TemplatePrefs {
    data class Default(val paper: Paper, val size: String, val landscape: Boolean)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("templates", 0)

    fun load(ctx: Context): Default {
        val p = prefs(ctx)
        val paper = p.getString("paper", null)?.let { json ->
            runCatching {
                val o = org.json.JSONObject(json)
                // A picture template is kept as its library path.
                Paper.fromJson(o, File("/")).copy(image = o.optString("abs").takeIf { it.isNotEmpty() && File(it).exists() })
            }.getOrNull()
        } ?: Paper.CLASSIC
        return Default(paper, p.getString("size", "A4") ?: "A4", p.getBoolean("landscape", false))
    }

    /** Papers last picked in the Add Page menu, newest first (picture papers are not kept). */
    fun recent(ctx: Context): List<Paper> = runCatching {
        val a = org.json.JSONArray(prefs(ctx).getString("recent", "[]"))
        List(a.length()) { Paper.fromJson(a.getJSONObject(it), File("/")) }
    }.getOrDefault(emptyList())

    fun addRecent(ctx: Context, paper: Paper) {
        if (paper.image != null) return
        val list = (listOf(paper) + recent(ctx).filter { it != paper }).take(RECENT_MAX)
        prefs(ctx).edit().putString("recent", org.json.JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    private const val RECENT_MAX = 6

    /** Settings › Editor: the page size and orientation new notebooks start with. */
    fun setSize(ctx: Context, size: String) = prefs(ctx).edit().putString("size", size).apply()
    fun setLandscape(ctx: Context, landscape: Boolean) = prefs(ctx).edit().putBoolean("landscape", landscape).apply()

    fun save(ctx: Context, d: Default) {
        val o = d.paper.toJson()
        d.paper.image?.let { o.put("abs", it) }
        prefs(ctx).edit().putString("paper", o.toString()).putString("size", d.size).putBoolean("landscape", d.landscape).apply()
    }
}

/** What the template panel was closed with. */
data class TemplateChoice(val paper: Paper, val allPages: Boolean, val size: String, val landscape: Boolean)

/** Small pictures of papers for the gallery, made once (off the main thread) and kept. */
internal object PaperPreviews {
    private val cache = object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun key(paper: Paper, w: Float, h: Float, px: Int) = "$paper|$w|$h|$px"

    fun cached(paper: Paper, w: Float, h: Float, px: Int = THUMB_PX): ImageBitmap? = cache.get(key(paper, w, h, px))

    /**
     * The paper [px] wide, made once and kept. At this size the page's own ruling (a 1.8 unit line
     * at 20 % opacity) all but vanishes, so a preview draws its ruling at least a pixel wide and
     * stronger, to show what the paper is.
     */
    fun make(paper: Paper, w: Float, h: Float, px: Int = THUMB_PX): ImageBitmap {
        cached(paper, w, h, px)?.let { return it }
        val scale = px / w
        val bmp = Bitmap.createBitmap(px, (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        val page = Page(-1, w, h, -1, paper)
        if (paper.image != null || paper.pattern == PaperPattern.CLASSIC || paper.pattern == PaperPattern.PLAIN) {
            // pictures and plain paper as they are; classic ruling drawn a pixel wide at least
            val boost = (1.1f / scale / 0.6f).coerceAtLeast(1f)
            PageRenderer.drawPaper(c, Page(-1, w, h, -1, paper.copy(weight = paper.weight * boost)), page.pageBounds)
        } else {
            c.drawColor(paper.color)
            val marks = com.badnotes.ink.model.PaperMarks.of(paper.pattern, w, h, paper.lineGap)
            val minW = 1.1f / scale
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            p.strokeWidth = maxOf(Paper.THICKNESS * paper.weight, minW)
            p.color = (paper.primary and 0x00FFFFFF) or (0x8C shl 24)
            if (marks.primaryLines.isNotEmpty()) c.drawLines(marks.primaryLines, p)
            if (marks.secondaryLines.isNotEmpty()) {
                p.color = (paper.secondary and 0x00FFFFFF) or (0x8C shl 24)
                c.drawLines(marks.secondaryLines, p)
            }
            if (marks.primaryDots.isNotEmpty()) {
                p.color = (paper.primary and 0x00FFFFFF) or (0xA6 shl 24)
                p.strokeWidth = maxOf(Paper.THICKNESS * paper.weight * 8f / 3f, minW * 2f)
                p.strokeCap = android.graphics.Paint.Cap.ROUND
                c.drawPoints(marks.primaryDots, p)
            }
        }
        val img = bmp.asImageBitmap()
        cache.put(key(paper, w, h, px), img)
        return img
    }

    const val THUMB_PX = 160
    const val BIG_PX = 360
}

/**
 * A paper's picture, rendered off the main thread once and cached. While a new one renders
 * (a slider moving) the last picture stays, so it never flashes blank; [settle] waits that long
 * after the last change before rendering, so dragging a slider doesn't render every step.
 */
@Composable
internal fun PaperPreview(paper: Paper, w: Float, h: Float, modifier: Modifier = Modifier, px: Int = PaperPreviews.THUMB_PX, settle: Long = 0L) {
    var img by remember { mutableStateOf(PaperPreviews.cached(paper, w, h, px)) }
    LaunchedEffect(paper, w, h, px) {
        PaperPreviews.cached(paper, w, h, px)?.let { img = it; return@LaunchedEffect }
        if (settle > 0) kotlinx.coroutines.delay(settle)
        img = withContext(Dispatchers.Default) { PaperPreviews.make(paper, w, h, px) }
    }
    Box(modifier.aspectRatio(w / h).background(Color(paper.color))) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
    }
}

/**
 * "Change template" (GoodNotes: More → Change Template), or the paper of a new notebook
 * ([newNotebook]): the paper, its colour, the ruling's colour and spacing, page size and
 * orientation (new notebooks only), and the user's own picture templates. [current] is
 * preselected. [onSavePage] (editor only) saves the page in view as a template. [addPage]: the
 * Add Page menu's "More from Templates", whose button adds a page with the paper instead.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TemplateSheet(
    current: Paper,
    newNotebook: Boolean,
    repo: NoteRepository,
    onSavePage: (suspend (String) -> File?)? = null,
    onApply: (TemplateChoice) -> Unit,
    onDismiss: () -> Unit,
    addPage: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val defaults = remember { TemplatePrefs.load(context) }
    var tab by remember { mutableIntStateOf(if (current.image != null) 1 else 0) }
    var section by remember {
        mutableStateOf(PaperKind.sections.entries.firstOrNull { (_, l) -> l.any { it.pattern == current.pattern } }?.key ?: "Essentials")
    }
    var kind by remember {
        mutableStateOf(
            PaperKind.sections.values.flatten().firstOrNull { it.pattern == current.pattern && it.gap == current.gap }
                ?: PaperKind.sections.values.flatten().firstOrNull { it.pattern == current.pattern }
                ?: PaperKind.essentials.first(),
        )
    }
    var color by remember { mutableIntStateOf(current.color) }
    var lines by remember { mutableIntStateOf(current.lines) }
    /** Spacing as a share of the paper's usual gap. */
    var spacing by remember {
        mutableFloatStateOf(
            run {
                val base = if (kind.gap > 0f) kind.gap else if (current.pattern == PaperPattern.CLASSIC) PageRenderer.RULE_GAP else Paper.DEFAULT_GAP
                if (current.gap > 0f) (current.gap / base).coerceIn(0.6f, 2f) else 1f
            },
        )
    }
    /** Ruling thickness / dot size, times the usual. */
    var weight by remember { mutableFloatStateOf(current.weight) }
    var image by remember { mutableStateOf(current.image) }
    var allPages by remember { mutableStateOf(false) }
    var sizeName by remember { mutableStateOf(defaults.size) }
    var landscape by remember { mutableStateOf(defaults.landscape) }
    var mine by remember { mutableStateOf<List<File>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<File?>(null) }
    var naming by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { mine = repo.myTemplates() }

    val (pw, ph) = (PaperKind.sizes[sizeName] ?: (595f to 842f)).let { if (newNotebook && landscape) it.second to it.first else it }
    val w = if (newNotebook) pw else 595f
    val h = if (newNotebook) ph else 842f

    fun paperOf(k: PaperKind): Paper {
        val base = if (k.gap > 0f) k.gap else if (k.pattern == PaperPattern.CLASSIC) PageRenderer.RULE_GAP else Paper.DEFAULT_GAP
        val gap = if (spacing == 1f) k.gap else base * spacing
        return Paper(k.pattern, color, lines, gap, weight = weight)
    }
    val chosen: Paper = if (tab == 1 && image != null) Paper(PaperPattern.PLAIN, Paper.WHITE, image = image) else paperOf(kind)

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri != null) scope.launch {
            busy = true
            runCatching { repo.addTemplateImage(uri, "Image") }
                .onSuccess { f -> mine = repo.myTemplates(); image = f.path }
                .onFailure { message = "Could not add this image: ${it.message}" }
            busy = false
        }
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) scope.launch {
            busy = true
            val name = repo.titleOf(uri) ?: "PDF"
            runCatching { repo.addTemplatePdf(uri, name) }
                .onSuccess { fs -> mine = repo.myTemplates(); fs.firstOrNull()?.let { image = it.path } }
                .onFailure { message = "Could not add this PDF: ${it.message}" }
            busy = false
        }
    }

    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    val canApply = !busy && (tab == 0 || image != null)
    com.badnotes.ink.ui.components.BnCardSheet(onDismiss = onDismiss, maxWidth = 900.dp) { close ->
        // Cancel | title | Apply
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.badnotes.ink.ui.components.BnButton("Cancel", { close(null) }, kind = com.badnotes.ink.ui.components.BnButtonKind.Quiet)
            Text(
                if (newNotebook) "New notebook" else if (addPage) "Add page" else "Change template",
                Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = com.badnotes.ink.ui.theme.BnType.body.copy(
                    color = c.text, fontSize = androidx.compose.ui.unit.TextUnit(17f, androidx.compose.ui.unit.TextUnitType.Sp),
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                ),
            )
            com.badnotes.ink.ui.components.BnButton(
                if (newNotebook) "Create" else if (addPage) "Add" else "Apply",
                if (canApply) ({
                    val choice = TemplateChoice(chosen, allPages, sizeName, landscape)
                    close { onApply(choice) }
                }) else null,
                kind = com.badnotes.ink.ui.components.BnButtonKind.Primary,
            )
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.hairline))

        // left: the paper, big, and where it goes; right: the papers and how they look
        val left: @Composable (Modifier) -> Unit = { mod ->
            Column(
                mod.background(c.sunken).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BigPaper(chosen, w, h)
                if (!newNotebook && !addPage) {
                    SideLabel("Apply to")
                    com.badnotes.ink.ui.components.BnSegmented(listOf("This page", "All pages"), if (allPages) 1 else 0, { allPages = it == 1 })
                }
                if (newNotebook) {
                    SideLabel("Page")
                    com.badnotes.ink.ui.components.BnSegmented(listOf("Portrait", "Landscape"), if (landscape) 1 else 0, { landscape = it == 1 })
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (name in PaperKind.sizes.keys) com.badnotes.ink.ui.components.BnChip(name, selected = sizeName == name, onTap = { sizeName = name })
                    }
                    if (tab == 0) com.badnotes.ink.ui.components.BnButton(
                        "Set as default", {
                            TemplatePrefs.save(context, TemplatePrefs.Default(chosen, sizeName, landscape))
                            message = "New notebooks will start with this paper"
                        },
                        kind = com.badnotes.ink.ui.components.BnButtonKind.Quiet,
                    )
                }
                if (busy) Text("Adding…", style = MaterialTheme.typography.bodySmall, color = c.accent)
            }
        }
        val right: @Composable (Modifier) -> Unit = { mod ->
            Column(mod.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 22.dp)) {
                com.badnotes.ink.ui.components.BnSegmented(listOf("Paper", "My templates"), tab, { tab = it })
                if (tab == 0) {
                    val names = remember { PaperKind.sections.keys.toList() }
                    Row(
                        Modifier.padding(top = 14.dp, bottom = 12.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (n in names) CategoryPill(n, n == section) { section = n }
                    }
                    ThumbGrid(PaperKind.sections[section].orEmpty()) { k ->
                        val on = k == kind
                        // the paper in its colours only: sliders move the big preview, not every card
                        val thumb = remember(k, color, lines) { Paper(k.pattern, color, lines, k.gap) }
                        Thumb(k.name, on, { kind = k; image = null }) {
                            PaperPreview(thumb, 595f, 842f, Modifier.fillMaxWidth())
                        }
                    }
                    // Customize
                    Column(
                        Modifier.padding(top = 18.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.sunken)
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    ) {
                        CustomRow("Paper colour", first = true) { Swatches(PaperKind.colors.values.toList(), color) { color = it } }
                        CustomRow("Line colour") { Swatches(PaperKind.lineColors.values.toList(), lines, auto = true) { lines = it } }
                        if (kind.pattern != PaperPattern.PLAIN) {
                            // one row each: label, slider, value (the New notebook studio's rows)
                            val dots = kind.pattern == PaperPattern.DOTS
                            Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.hairline))
                            com.badnotes.ink.ui.components.BnSliderRow(
                                if (dots) "Dot spacing" else "Line spacing", spacing, { spacing = (it * 20).roundToInt() / 20f },
                                Modifier.padding(vertical = 4.dp), range = 0.6f..2f, labelWidth = 96.dp,
                            )
                            Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.hairline))
                            com.badnotes.ink.ui.components.BnSliderRow(
                                if (dots) "Dot size" else "Line thickness", weight, { weight = (it * 20).roundToInt() / 20f },
                                Modifier.padding(vertical = 4.dp), range = 0.5f..3f, labelWidth = 96.dp,
                            )
                        }
                    }
                } else {
                    Row(Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        com.badnotes.ink.ui.components.BnChip("Import image", onTap = { if (com.badnotes.ink.pro.Pro.require(com.badnotes.ink.pro.ProFeature.TEMPLATES)) pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
                        com.badnotes.ink.ui.components.BnChip("Import PDF", onTap = { if (com.badnotes.ink.pro.Pro.require(com.badnotes.ink.pro.ProFeature.TEMPLATES)) pickPdf.launch(arrayOf("application/pdf")) })
                        if (onSavePage != null) com.badnotes.ink.ui.components.BnChip("Save this page", onTap = { naming = true })
                    }
                    if (mine.isEmpty()) {
                        Text(
                            "No templates yet. Import an image or a PDF (each page becomes a template)" +
                                (if (onSavePage != null) ", or save this page as one." else "."),
                            Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodySmall, color = c.muted,
                        )
                    }
                    ThumbGrid(mine, Modifier.padding(top = 12.dp)) { f ->
                        var menu by remember { mutableStateOf(false) }
                        val on = image == f.path || (image != null && File(image!!).name == "paper_${f.name}")
                        Box {
                            Thumb(f.name.substringBefore("__"), on, { image = f.path }, onLongClick = { menu = true }) {
                                coil3.compose.AsyncImage(
                                    model = f, contentDescription = null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(w / h),
                                )
                            }
                            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; renaming = f })
                                DropdownMenuItem(text = { Text("Set as default for new notebooks") }, onClick = {
                                    menu = false
                                    TemplatePrefs.save(context, TemplatePrefs.Default(Paper(PaperPattern.PLAIN, Paper.WHITE, image = f.path), sizeName, landscape))
                                    message = "New notebooks will use this template"
                                })
                                DropdownMenuItem(text = { Text("Delete") }, onClick = {
                                    menu = false
                                    scope.launch {
                                        repo.removeTemplate(f)
                                        if (image == f.path) image = null
                                        mine = repo.myTemplates()
                                    }
                                })
                            }
                        }
                    }
                }
            }
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f, fill = false)) {
            if (maxWidth >= 640.dp) {
                // the left column is as tall as the right one (or its own content, if taller)
                androidx.compose.ui.layout.Layout(content = {
                    left(Modifier.verticalScroll(rememberScrollState()))
                    right(Modifier.verticalScroll(rememberScrollState()))
                }) { ms, cons ->
                    val lw = 290.dp.roundToPx()
                    val rp = ms[1].measure(androidx.compose.ui.unit.Constraints(maxWidth = (cons.maxWidth - lw).coerceAtLeast(0), maxHeight = cons.maxHeight))
                    val lp = ms[0].measure(
                        androidx.compose.ui.unit.Constraints(lw, lw, rp.height.coerceAtMost(cons.maxHeight), cons.maxHeight),
                    )
                    layout(cons.maxWidth, maxOf(lp.height, rp.height)) {
                        lp.place(0, 0)
                        rp.place(lw, 0)
                    }
                }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    left(Modifier.fillMaxWidth())
                    right(Modifier.fillMaxWidth())
                }
            }
        }
    }

    message?.let { m ->
        AlertDialog(onDismissRequest = { message = null }, confirmButton = { TextButton(onClick = { message = null }) { Text("OK") } }, text = { Text(m) })
    }
    renaming?.let { f ->
        NameDialog("Rename template", f.name.substringBefore("__"), onDone = { name ->
            renaming = null
            scope.launch {
                val to = repo.renameTemplate(f, name)
                if (image == f.path) image = to.path
                mine = repo.myTemplates()
            }
        }, onDismiss = { renaming = null })
    }
    if (naming && onSavePage != null) {
        NameDialog("Save page as template", "My page", onDone = { name ->
            naming = false
            scope.launch {
                busy = true
                val f = onSavePage(name)
                mine = repo.myTemplates()
                if (f != null) image = f.path else message = "Could not save this page"
                busy = false
            }
        }, onDismiss = { naming = false })
    }
}

@Composable
internal fun NameDialog(title: String, initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onDone(text) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A grid of thumbnails, about 112 dp a card or more (not lazy: it sits in the sheet's scroll). */
@Composable
private fun <T> ThumbGrid(items: List<T>, modifier: Modifier = Modifier, cell: @Composable (T) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
        val cols = (maxWidth / 124.dp).toInt().coerceIn(3, 5)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in items.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (t in row) Box(Modifier.weight(1f)) { cell(t) }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * The paper as it will be, big, on the sheet's left. It springs to its new shape when the page
 * turns between portrait and landscape (only its own box re-measures).
 */
@Composable
private fun BigPaper(paper: Paper, w: Float, h: Float) {
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    val spring = androidx.compose.animation.core.spring<androidx.compose.ui.unit.Dp>(dampingRatio = 0.72f, stiffness = 420f)
    val tall = h >= w
    val pw by androidx.compose.animation.core.animateDpAsState(if (tall) 320.dp * (w / h) else 250.dp, spring, label = "paperW")
    val ph by androidx.compose.animation.core.animateDpAsState(if (tall) 320.dp else 250.dp * (h / w), spring, label = "paperH")
    val shape = RoundedCornerShape(6.dp)
    Box(Modifier.fillMaxWidth().height(330.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(pw, ph).shadow(10.dp, shape).clip(shape).border(0.5.dp, c.hairline, shape)) {
            PaperPreview(paper, w, h, Modifier.fillMaxSize(), px = PaperPreviews.BIG_PX, settle = 60L)
        }
    }
}

@Composable
private fun SideLabel(text: String) {
    Text(
        text.uppercase(), Modifier.fillMaxWidth().padding(top = 2.dp),
        style = com.badnotes.ink.ui.theme.BnType.caption.copy(
            color = com.badnotes.ink.ui.theme.BnTheme.colors.muted,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            letterSpacing = androidx.compose.ui.unit.TextUnit(0.5f, androidx.compose.ui.unit.TextUnitType.Sp),
        ),
    )
}

/** A category: a rounded pill, navy when picked. */
@Composable
private fun CategoryPill(label: String, on: Boolean, onClick: () -> Unit) {
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    val bg by androidx.compose.animation.animateColorAsState(if (on) c.accent else c.accent.copy(alpha = 0f), androidx.compose.animation.core.tween(150), label = "pill")
    Box(
        Modifier.height(34.dp).clip(RoundedCornerShape(17.dp)).background(bg)
            .border(1.dp, if (on) c.accent else c.hairline, RoundedCornerShape(17.dp))
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = com.badnotes.ink.ui.theme.BnType.body.copy(color = if (on) Color.White else c.text, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
    }
}

/** A row of the Customize card: a label, then its control; hairlines between rows. */
@Composable
private fun CustomRow(label: String, first: Boolean = false, content: @Composable () -> Unit) {
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    if (!first) Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.hairline))
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(96.dp), style = com.badnotes.ink.ui.theme.BnType.body.copy(color = c.muted))
        Box(Modifier.weight(1f)) { content() }
    }
}

/** One template: its picture (a navy ring when picked, on a tinted card) over its name. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thumb(label: String, on: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, picture: @Composable () -> Unit) {
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.95f else 1f, androidx.compose.animation.core.tween(120), label = "thumb")
    Column(
        Modifier.fillMaxWidth().graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp)).background(if (on) c.accentTint else Color.Transparent)
            .combinedClickable(press, null, onClick = onClick, onLongClick = onLongClick).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth()
                .border(2.5.dp, if (on) c.accent else Color.Transparent, RoundedCornerShape(8.dp)).padding(3.5.dp)
                .shadow(2.dp, RoundedCornerShape(5.dp)).clip(RoundedCornerShape(5.dp)).border(0.5.dp, c.hairline, RoundedCornerShape(5.dp)),
        ) { picture() }
        Text(
            label, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = com.badnotes.ink.ui.theme.BnType.caption.copy(
                color = if (on) c.accent else c.text,
                fontWeight = if (on) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Medium,
            ),
        )
    }
}

/** Colour swatches that wrap (the studio's [com.badnotes.ink.ui.components.BnSwatch]); [auto] makes a 0 value "automatic". */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Swatches(colors: List<Int>, selected: Int, auto: Boolean = false, onPick: (Int) -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (col in colors) {
            val a = auto && col == 0
            com.badnotes.ink.ui.components.BnSwatch(
                if (a) Color(0xFFBDBDBD) else Color(col), col == selected, { onPick(col) }, label = if (a) "A" else null,
            )
        }
    }
}
