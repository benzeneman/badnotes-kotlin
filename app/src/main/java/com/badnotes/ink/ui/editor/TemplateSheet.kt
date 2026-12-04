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
    private val cache = object : LruCache<String, ImageBitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun key(paper: Paper, w: Float, h: Float) = "$paper|$w|$h"

    fun cached(paper: Paper, w: Float, h: Float): ImageBitmap? = cache.get(key(paper, w, h))

    fun make(paper: Paper, w: Float, h: Float): ImageBitmap {
        cached(paper, w, h)?.let { return it }
        val px = 150
        val scale = px / w
        val bmp = Bitmap.createBitmap(px, (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        val page = Page(-1, w, h, -1, paper)
        PageRenderer.drawPaper(c, page, page.pageBounds)
        val img = bmp.asImageBitmap()
        cache.put(key(paper, w, h), img)
        return img
    }
}

@Composable
internal fun PaperPreview(paper: Paper, w: Float, h: Float, modifier: Modifier = Modifier) {
    val img by produceState(PaperPreviews.cached(paper, w, h), paper, w, h) {
        value = withContext(Dispatchers.Default) { PaperPreviews.make(paper, w, h) }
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
    com.badnotes.ink.ui.components.BnCardSheet(onDismiss = onDismiss, maxWidth = 660.dp) { close ->
        com.badnotes.ink.ui.components.BnSheetTitle(
            if (newNotebook) "New notebook" else if (addPage) "Add page" else "Change template",
        ) {
            com.badnotes.ink.ui.components.BnButton("Cancel", { close(null) }, kind = com.badnotes.ink.ui.components.BnButtonKind.Quiet)
            Spacer(Modifier.width(6.dp))
            com.badnotes.ink.ui.components.BnButton(
                if (newNotebook) "Create" else if (addPage) "Add" else "Apply",
                if (!busy && (tab == 0 || image != null)) ({
                    val choice = TemplateChoice(chosen, allPages, sizeName, landscape)
                    close { onApply(choice) }
                }) else null,
                kind = com.badnotes.ink.ui.components.BnButtonKind.Primary,
            )
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
            // the paper as it will be, with the tabs beside it
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.height(132.dp).width(132.dp), contentAlignment = Alignment.Center) {
                    PaperPreview(
                        chosen, w, h,
                        Modifier.height(128.dp).shadow(3.dp, RoundedCornerShape(4.dp)).clip(RoundedCornerShape(4.dp))
                            .border(0.5.dp, c.hairline, RoundedCornerShape(4.dp)),
                    )
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    com.badnotes.ink.ui.components.BnSegmented(listOf("Paper", "My templates"), tab, { tab = it })
                    if (!newNotebook && !addPage) {
                        com.badnotes.ink.ui.components.BnSheetLabel("Apply to")
                        com.badnotes.ink.ui.components.BnSegmented(listOf("This page", "All pages"), if (allPages) 1 else 0, { allPages = it == 1 })
                    } else if (newNotebook && tab == 0) {
                        com.badnotes.ink.ui.components.BnButton(
                            "Set as default", {
                                TemplatePrefs.save(context, TemplatePrefs.Default(chosen, sizeName, landscape))
                                message = "New notebooks will start with this paper"
                            },
                            Modifier.padding(top = 10.dp), kind = com.badnotes.ink.ui.components.BnButtonKind.Quiet,
                        )
                    }
                    if (busy) Text("Adding…", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = c.accent)
                }
            }
            if (tab == 0) {
                Row(Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (name in PaperKind.sections.keys) com.badnotes.ink.ui.components.BnChip(name, selected = section == name, onTap = { section = name })
                }
                ThumbGrid(PaperKind.sections[section].orEmpty(), Modifier.padding(top = 10.dp)) { k ->
                    val on = k == kind
                    Thumb(k.name, on, { kind = k; image = null }) {
                        PaperPreview(paperOf(k), w, h, Modifier.fillMaxWidth())
                    }
                }
                com.badnotes.ink.ui.components.BnSheetLabel("Paper colour")
                Swatches(PaperKind.colors.values.toList(), color) { color = it }
                com.badnotes.ink.ui.components.BnSheetLabel("Template colour")
                Swatches(PaperKind.lineColors.values.toList(), lines, auto = true) { lines = it }
                if (kind.pattern != PaperPattern.PLAIN) {
                    com.badnotes.ink.ui.components.BnSheetLabel("Template size")
                    com.badnotes.ink.ui.components.BnSlider(
                        spacing, { spacing = (it * 20).toInt() / 20f },
                        label = "Spacing", valueLabel = "${(spacing * 100).toInt()}%", range = 0.6f..2f,
                    )
                    com.badnotes.ink.ui.components.BnSlider(
                        weight, { weight = (it * 20).toInt() / 20f },
                        Modifier.padding(top = 6.dp),
                        label = if (kind.pattern == PaperPattern.DOTS) "Dot size" else "Line thickness",
                        valueLabel = "${(weight * 100).toInt()}%", range = 0.5f..3f,
                    )
                }
            } else {
                Row(Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    com.badnotes.ink.ui.components.BnChip("Import image", onTap = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
                    com.badnotes.ink.ui.components.BnChip("Import PDF", onTap = { pickPdf.launch(arrayOf("application/pdf")) })
                    if (onSavePage != null) com.badnotes.ink.ui.components.BnChip("Save this page", onTap = { naming = true })
                }
                if (mine.isEmpty()) {
                    Text(
                        "No templates yet. Import an image or a PDF (each page becomes a template)" +
                            (if (onSavePage != null) ", or save this page as one." else "."),
                        Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.bodySmall, color = c.muted,
                    )
                }
                ThumbGrid(mine, Modifier.padding(top = 10.dp)) { f ->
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
            if (newNotebook) {
                com.badnotes.ink.ui.components.BnSheetLabel("Page size")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (name in PaperKind.sizes.keys) com.badnotes.ink.ui.components.BnChip(name, selected = sizeName == name, onTap = { sizeName = name })
                }
                com.badnotes.ink.ui.components.BnSegmented(
                    listOf("Portrait", "Landscape"), if (landscape) 1 else 0, { landscape = it == 1 },
                    Modifier.padding(top = 10.dp).width(260.dp),
                )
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

/** A grid of thumbnails, five across on a wide sheet (not lazy: it sits in the sheet's scroll). */
@Composable
private fun <T> ThumbGrid(items: List<T>, modifier: Modifier = Modifier, cell: @Composable (T) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth()) {
        val cols = (maxWidth / 104.dp).toInt().coerceIn(3, 6)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in items.chunked(cols)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (t in row) Box(Modifier.weight(1f)) { cell(t) }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** One template: its picture (ringed in the accent when picked) over its name. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Thumb(label: String, on: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, picture: @Composable () -> Unit) {
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    val ring by androidx.compose.animation.animateColorAsState(if (on) c.accent else c.hairline, com.badnotes.ink.ui.theme.BnMotion.fast(), label = "thumbRing")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = onClick, onLongClick = onLongClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth().border(if (on) 2.dp else 0.5.dp, ring, RoundedCornerShape(6.dp)).padding(if (on) 3.dp else 0.dp)
                .clip(RoundedCornerShape(4.dp)),
        ) { picture() }
        Text(
            label, Modifier.padding(top = 5.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall, color = if (on) c.accent else c.text2,
        )
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Color.Gray,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
    )
}

/** Colour dots; [auto] makes a 0 value "automatic" (shown as a split dot). */
@Composable
private fun Swatches(colors: List<Int>, selected: Int, auto: Boolean = false, onPick: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (c in colors) {
            val on = c == selected
            Box(
                Modifier.size(30.dp).clip(CircleShape)
                    .background(if (auto && c == 0) Color(0xFFBDBDBD) else Color(c))
                    .border(if (on) 3.dp else 1.dp, if (on) com.badnotes.ink.ui.theme.BnTheme.colors.accent else Color(0x33000000), CircleShape)
                    .clickable { onPick(c) },
                contentAlignment = Alignment.Center,
            ) {
                if (auto && c == 0) Text("A", style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }
    }
}
