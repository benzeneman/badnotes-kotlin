package com.badnotes.ink.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnotes.ink.data.BoardKit
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.model.BOARD_SIDE
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.Paper
import com.badnotes.ink.model.PaperKind
import com.badnotes.ink.model.PaperPattern
import com.badnotes.ink.render.PageRenderer
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnChip
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnAppleMenu
import com.badnotes.ink.ui.components.BnMenuItem
import com.badnotes.ink.ui.components.BnTextField
import com.badnotes.ink.ui.editor.TemplatePrefs
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A whiteboard's colours (BadNotes `BoardPaper.colors`). */
private val BoardColors = linkedMapOf(
    "White" to 0xFFFFFFFF.toInt(),
    "Ivory" to 0xFFFFFCEE.toInt(),
    "Sky" to 0xFFE3F2FD.toInt(),
    "Mint" to 0xFFE8F5E9.toInt(),
    "Grey" to 0xFFECEFF1.toInt(),
    "Navy" to 0xFF1A237E.toInt(),
    "Chalkboard" to 0xFF1B5E20.toInt(),
    "Black" to 0xFF121212.toInt(),
)

private val MainSizes = listOf("A4", "A5", "Letter")

/** BadNotes' paper colours for a new notebook (`NewPageSheet.colors`). */
private val StudioColors = linkedMapOf(
    "White" to 0xFFFFFFFF.toInt(),
    "Ivory" to 0xFFFFFCEE.toInt(),
    "Black" to 0xFF121212.toInt(),
    "Peach" to 0xFFFFE0B2.toInt(),
    "Pink" to 0xFFF8BBD0.toInt(),
    "Lavender" to 0xFFE1BEE7.toInt(),
    "Sky" to 0xFFBBDEFB.toInt(),
    "Mint" to 0xFFC8E6C9.toInt(),
    "Grey" to 0xFFE0E0E0.toInt(),
    "Navy" to 0xFF1A237E.toInt(),
    "Chalkboard" to 0xFF1B5E20.toInt(),
)

/** BadNotes' paper tabs ("Mine" is the user's own pictures, listed apart). */
private val StudioSections: Map<String, List<PaperKind>> = linkedMapOf(
    "Essentials" to PaperKind.essentials.filter { it.name != "Ruled (classic)" && it.name != "Ruled" },
    "Writing papers" to PaperKind.writing.map { if (it.name == "Cornell") it.copy(name = "Study notes") else it },
    "Planner" to PaperKind.planner,
    "Music" to PaperKind.music,
)

/** Covers offered in the row (BadNotes: the 4 first solids, then the standard designs); the rest are in the library. */
private val QuickCovers: List<CoverDesign> by lazy {
    Covers.solidColors.take(4).map { Covers.solid(it) } +
        listOf("d:terrazzo2", "d:botanical", "d:arches", "d:mountains", "d:sunrise").mapNotNull { Covers.of(it) }
}

/** BadNotes' name for a notebook left unnamed: "26-12-03 Untitled", then "(2)", "(3)"… if taken. */
fun untitledName(taken: Collection<String>, now: Long = System.currentTimeMillis()): String {
    val base = java.text.SimpleDateFormat("yy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(now)) + " Untitled"
    if (base !in taken) return base
    var n = 2
    while ("$base ($n)" in taken) n++
    return "$base ($n)"
}

/** The preview's notebook shape: bound edge left, rounder on the right. */
private val PreviewShape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 16.dp, bottomEnd = 16.dp)
private val CoverTileShape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 10.dp, bottomEnd = 10.dp)

/** A picture of [paper] on a [w]×[h] page, made off the main thread. */
@Composable
private fun PaperSample(paper: Paper, w: Float, h: Float, modifier: Modifier = Modifier) {
    val img by produceState<ImageBitmap?>(null, paper, w, h) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val px = 240
                val k = px / w
                val bmp = Bitmap.createBitmap(px, (h * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                val c = AndroidCanvas(bmp)
                c.scale(k, k)
                val page = Page(-1, w, h, -1, paper)
                PageRenderer.drawPaper(c, page, page.pageBounds)
                bmp.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(modifier.background(Color(paper.color))) {
        img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter) }
    }
}

/**
 * A whiteboard's backgrounds (BadNotes `BoardPaper.all`): pattern and gap in page units. BadNotes'
 * 40 is our 28 (the board's usual dot gap), so its other gaps scale by 0.7.
 */
private val BoardBackgrounds = linkedMapOf(
    "Blank" to (PaperPattern.PLAIN to 0f),
    "Dots" to (PaperPattern.CLASSIC to 0f),
    "Fine dots" to (PaperPattern.DOTS to 14f),
    "Squares" to (PaperPattern.GRID to 28f),
    "Small squares" to (PaperPattern.GRID to 14f),
    "Big squares" to (PaperPattern.GRID to 56f),
    "Lines" to (PaperPattern.LINED to 28f),
    "Wide lines" to (PaperPattern.LINED to 49f),
)

/** Kit pictures already drawn, by name: the rails redraw nothing when they scroll back. */
private val KitThumbs = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()

/** A picture of [kit], drawn off the main thread once. */
@Composable
private fun KitPicture(kit: BoardKit, modifier: Modifier = Modifier) {
    val img by produceState<ImageBitmap?>(KitThumbs[kit.name], kit) {
        if (value == null) value = withContext(Dispatchers.Default) {
            runCatching { kit.bitmap(360f / maxOf(kit.w, kit.h)).asImageBitmap() }.getOrNull()?.also { KitThumbs[kit.name] = it }
        }
    }
    Box(modifier) { img?.let { Image(it, kit.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } }
}

/** A whiteboard's sample: its colour with its background. */
@Composable
private fun BoardSample(color: Int, modifier: Modifier = Modifier, background: String = "Dots") {
    val (pattern, gap) = BoardBackgrounds[background] ?: (PaperPattern.CLASSIC to 0f)
    Canvas(modifier.background(Color(color))) {
        val dark = Paper(color = color).dark
        val dot = if (dark) Color.White.copy(alpha = 0.25f) else Color(0x402196F3)
        val g = 14.dp.toPx() * (if (gap > 0f) gap / 28f else 1f)
        if (pattern == PaperPattern.PLAIN) return@Canvas
        if (pattern == PaperPattern.GRID || pattern == PaperPattern.LINED) {
            var ly = g / 2
            while (ly < size.height) { drawLine(dot, Offset(0f, ly), Offset(size.width, ly), 1.dp.toPx()); ly += g }
            if (pattern == PaperPattern.GRID) {
                var lx = g / 2
                while (lx < size.width) { drawLine(dot, Offset(lx, 0f), Offset(lx, size.height), 1.dp.toPx()); lx += g }
            }
            return@Canvas
        }
        val pts = ArrayList<Offset>()
        var y = g / 2
        while (y < size.height) {
            var x = g / 2
            while (x < size.width) { pts += Offset(x, y); x += g }
            y += g
        }
        drawPoints(pts, androidx.compose.ui.graphics.PointMode.Points, dot, strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
    }
}

/**
 * Sets up a new notebook or whiteboard on one screen (BadNotes' Document Studio, design N04): a
 * live preview on the left, the choices on the right (above each other on narrow screens). Makes
 * the note (in [folder]) and hands its id to [onCreated].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentStudio(board: Boolean, folder: String, onDismiss: () -> Unit, onCreated: (String) -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val start = remember { TemplatePrefs.load(context) }
    val allKinds = remember { StudioSections.values.flatten() }

    var name by remember { mutableStateOf("") }
    var hasCover by remember { mutableStateOf(true) }
    var cover by remember { mutableStateOf(QuickCovers.first()) }
    var kind by remember {
        mutableStateOf(allKinds.firstOrNull { it.pattern == start.paper.pattern && it.gap == start.paper.gap } ?: StudioSections.getValue("Essentials")[1])
    }
    var section by remember { mutableStateOf(StudioSections.entries.firstOrNull { kind in it.value }?.key ?: "Essentials") }
    // a picture of the user's own as the paper ("Mine", or the Import tile)
    var image by remember { mutableStateOf<java.io.File?>(null) }
    var mine by remember { mutableStateOf<List<java.io.File>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(Unit) { mine = runCatching { NoteRepository(context).myTemplates() }.getOrDefault(emptyList()) }
    var languages by remember { mutableStateOf(false) }
    val langs = remember(languages) { com.badnotes.ink.search.HandwritingLanguages.chosen(context) }
    var sizeName by remember { mutableStateOf(if (PaperKind.sizes.containsKey(start.size)) start.size else "A4") }
    var landscape by remember { mutableStateOf(start.landscape) }
    var colorName by remember {
        mutableStateOf(StudioColors.entries.firstOrNull { it.value == start.paper.color }?.key ?: "White")
    }
    var boardColorName by remember { mutableStateOf("White") }
    var boardBg by remember { mutableStateOf("Dots") }
    // BadNotes' whiteboard layout (a kit) or a picture of the user's own, and the row it was imported in
    var kit by remember { mutableStateOf<BoardKit?>(null) }
    var boardImport by remember { mutableStateOf<android.net.Uri?>(null) }
    var importName by remember { mutableStateOf<String?>(null) }
    var importRow by remember { mutableStateOf<String?>(null) }
    // a notebook made from a whole PDF (every page), as BadNotes' Import does
    var pdf by remember { mutableStateOf<android.net.Uri?>(null) }
    var pickingRow by remember { mutableStateOf("") }
    var moreCovers by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val color = StudioColors[colorName] ?: Paper.WHITE
    val (pw, ph) = (PaperKind.sizes[sizeName] ?: (595f to 842f)).let { if (landscape) it.second to it.first else it }
    val paper = image?.let { kind.paper(color, 0).copy(image = it.path) } ?: kind.paper(color, 0)
    val imageName = image?.name?.substringBefore("__")
    val boardColor = BoardColors[boardColorName] ?: Paper.WHITE

    val summary = if (board) "${kit?.name ?: importName?.takeIf { boardImport != null } ?: boardBg} · $boardColorName"
    else "${(if (pdf != null) importName else null) ?: imageName ?: "${kind.name} paper"} · $sizeName · ${if (landscape) "Landscape" else "Portrait"}"

    fun nameOf(uri: android.net.Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                if (cur.moveToFirst()) cur.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Imported"

    val importPaper = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val repo = NoteRepository(context)
            val nm = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Paper"
            if (context.contentResolver.getType(uri) == "application/pdf") {
                // the whole PDF becomes the notebook (every page), made on Create
                pdf = uri; importName = nameOf(uri); importRow = section
                return@launch
            }
            runCatching { repo.addTemplateImage(uri, nm) }.getOrNull()?.let { f ->
                mine = repo.myTemplates(); image = f; section = "Mine"; pdf = null
            }
        }
    }

    val importBoard = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { boardImport = uri; importName = nameOf(uri); importRow = pickingRow; kit = null }
    }

    fun create() {
        if (busy) return
        busy = true
        scope.launch {
            val repo = NoteRepository(context)
            val title = name.trim().ifEmpty { untitledName(runCatching { repo.list().map { it.title } }.getOrDefault(emptyList())) }
            val id = runCatching {
                val made = pdf
                val id = if (!board && made != null) repo.importPdf(made, title)
                else if (board) repo.createBlank(
                    title, pageCount = 1,
                    paper = (BoardBackgrounds[boardBg] ?: (PaperPattern.CLASSIC to 0f)).let { (pt, gp) -> Paper(pattern = pt, color = boardColor, gap = gp) },
                    w = BOARD_SIDE.toDouble(), h = BOARD_SIDE.toDouble(),
                ) else repo.createBlank(title, paper = paper, w = pw.toDouble(), h = ph.toDouble())
                if (board) {
                    kit?.let { runCatching { repo.addBoardKit(id, it) } }
                    if (kit == null) boardImport?.let { runCatching { repo.addBoardImage(id, it) } }
                }
                if (!board && hasCover) repo.setCover(id, cover.id)
                if (folder.isNotEmpty()) repo.setFolder(id, folder)
                id
            }.getOrNull()
            busy = false
            if (id != null) {
                if (!board && pdf == null) TemplatePrefs.save(context, TemplatePrefs.Default(paper, sizeName, landscape))
                onCreated(id)
            }
        }
    }

    val springFast = spring<Float>(dampingRatio = 0.86f, stiffness = 700f)

    @Composable
    fun LivePreview() {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "LIVE PREVIEW",
                style = BnType.micro.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp, color = c.accent),
            )
            Spacer(Modifier.height(26.dp))
            if (board) {
                Box(
                    Modifier.size(250.dp, 170.dp).shadow(6.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                        .border(1.dp, c.hairline, RoundedCornerShape(14.dp)),
                ) {
                    AnimatedContent(boardColor, transitionSpec = { fadeIn(springFast) togetherWith fadeOut(springFast) }, label = "boardPreview") { bc ->
                        BoardSample(bc, Modifier.fillMaxSize(), boardBg)
                    }
                    AnimatedContent(kit, transitionSpec = { fadeIn(springFast) togetherWith fadeOut(springFast) }, label = "kitPreview") { k ->
                        if (k != null) KitPicture(k, Modifier.fillMaxSize().padding(14.dp))
                    }
                }
            } else {
                Box(Modifier.size(230.dp, 282.dp)) {
                    // The paper peeking out from behind the cover.
                    Box(
                        Modifier.offset(28.dp, 10.dp).size(192.dp, 262.dp).graphicsLayer { rotationZ = 6f }
                            .clip(RoundedCornerShape(6.dp)).border(1.dp, c.hairline, RoundedCornerShape(6.dp)),
                    ) { PaperSample(paper, pw, ph, Modifier.fillMaxSize()) }
                    Box(Modifier.size(200.dp, 272.dp).shadow(6.dp, PreviewShape).clip(PreviewShape).border(1.dp, c.hairline, PreviewShape)) {
                        AnimatedContent(
                            if (hasCover) cover.id else "",
                            transitionSpec = { (fadeIn(springFast) + scaleIn(springFast, initialScale = 0.97f)) togetherWith fadeOut(springFast) },
                            label = "coverPreview",
                        ) { id ->
                            val d = Covers.of(id)
                            if (d != null) {
                                Box(Modifier.fillMaxSize()) {
                                    CoverArt(d, name.trim(), Modifier.fillMaxSize())
                                    Box(Modifier.fillMaxHeight().width(16.dp).background(Color(0x2916161A)))
                                }
                            } else PaperSample(paper, pw, ph, Modifier.fillMaxSize())
                        }
                    }
                }
            }
            Spacer(Modifier.height(26.dp))
            Text(summary, textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
        }
    }

    @Composable
    fun Section(label: String, content: @Composable () -> Unit) {
        Column(Modifier.fillMaxWidth()) {
            FieldLabel(label)
            content()
        }
    }

    /** The round-ended choice chip of the studio. */
    @Composable
    fun Pill(label: String, selected: Boolean, trailing: Boolean = false, onTap: () -> Unit) {
        val bg by animateColorAsState(if (selected) c.accentTint else c.surface, spring(1f, 700f), label = "pillBg")
        val fg by animateColorAsState(if (selected) c.accentStrong else c.text2, spring(1f, 700f), label = "pillFg")
        Row(
            Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(bg).border(1.dp, c.hairline, RoundedCornerShape(50))
                .clickable(onClick = onTap).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = BnType.body.copy(color = fg, fontWeight = FontWeight.SemiBold))
            if (trailing) { Spacer(Modifier.width(6.dp)); Icon(Lucide.ChevronDown, null, Modifier.size(14.dp), tint = c.text2) }
        }
    }

    /** BadNotes' tile ring: a hairline, then (chosen) a 2 dp surface gap and a 2 dp accent ring outside the tile. */
    @Composable
    fun Ringed(selected: Boolean, shape: Shape, modifier: Modifier, onTap: () -> Unit, content: @Composable () -> Unit) {
        val ring by animateColorAsState(if (selected) c.accent else Color.Transparent, spring(1f, 700f), label = "ring")
        Box(
            modifier.drawBehind {
                val o = shape.createOutline(size, layoutDirection, this)
                fun grow(d: Float) = androidx.compose.ui.geometry.Rect(-d, -d, size.width + d, size.height + d)
                val r = (o as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect
                if (r != null) {
                    val k4 = 4.dp.toPx(); val k2 = 2.dp.toPx()
                    fun rr(d: Float) = androidx.compose.ui.geometry.RoundRect(
                        grow(d), r.topLeftCornerRadius.let { androidx.compose.ui.geometry.CornerRadius(it.x + d, it.y + d) },
                        r.topRightCornerRadius.let { androidx.compose.ui.geometry.CornerRadius(it.x + d, it.y + d) },
                        r.bottomRightCornerRadius.let { androidx.compose.ui.geometry.CornerRadius(it.x + d, it.y + d) },
                        r.bottomLeftCornerRadius.let { androidx.compose.ui.geometry.CornerRadius(it.x + d, it.y + d) },
                    )
                    drawPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(rr(k4)) }, ring)
                    if (selected) drawPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(rr(k2)) }, c.surface)
                }
            }.clip(shape).border(1.dp, c.hairline, shape).clickable(onClick = onTap),
        ) { content() }
    }

    @Composable
    fun Swatches(choices: Map<String, Int>, selected: String, onPick: (String) -> Unit) {
        FlowRow(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((n, col) in choices) SwatchDot(Color(col), n == selected, 26.dp) { onPick(n) }
        }
    }

    /** A dashed tile (BadNotes `BnDashedBox`): "more covers", "Import". */
    @Composable
    fun Dashed(modifier: Modifier, shape: Shape, onTap: () -> Unit, content: @Composable () -> Unit) {
        Box(
            modifier.clip(shape).clickable(onClick = onTap).drawBehind {
                val o = shape.createOutline(size, layoutDirection, this)
                val path = androidx.compose.ui.graphics.Path().apply {
                    when (o) {
                        is androidx.compose.ui.graphics.Outline.Rounded -> addRoundRect(o.roundRect)
                        else -> addRect(o.bounds)
                    }
                }
                drawPath(
                    path, c.disabled,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                    ),
                )
            },
            contentAlignment = Alignment.Center,
        ) { content() }
    }

    /** BadNotes' language chip: "T EN, HI ⌄", full width; opens Handwriting languages. */
    @Composable
    fun LanguageChip() {
        Row(
            Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(50)).border(1.dp, c.hairline, RoundedCornerShape(50))
                .clickable { languages = true }.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Lucide.Type, null, Modifier.size(14.dp), tint = c.text2)
            Spacer(Modifier.width(8.dp))
            Text(langs.joinToString(", ") { it.uppercase(java.util.Locale.ROOT) }, Modifier.weight(1f), style = BnType.body.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
            Icon(Lucide.ChevronDown, null, Modifier.size(14.dp), tint = c.text2)
        }
    }

    /** BadNotes' Import tile: dashed, a tick and the file's name once chosen. */
    @Composable
    fun ImportTile(chosen: Boolean, onTap: () -> Unit) {
        Column(Modifier.width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Dashed(Modifier.size(72.dp, 94.dp), RoundedCornerShape(6.dp), onTap = onTap) {
                AnimatedContent(chosen, transitionSpec = { fadeIn(springFast) togetherWith fadeOut(springFast) }, label = "importTick") { on ->
                    Icon(if (on) Lucide.Check else Lucide.Download, "Import", Modifier.size(20.dp), tint = c.text2)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (chosen) importName ?: "Import" else "Import", maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = BnType.caption.copy(color = c.text, fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium),
            )
        }
    }

    @Composable
    fun NotebookChoices() {
        Section("Cover") {
            val covers = if (QuickCovers.any { it.id == cover.id }) QuickCovers else listOf(cover) + QuickCovers
            FlowRow(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (d in covers) {
                    Ringed(hasCover && d.id == cover.id, CoverTileShape, Modifier.size(52.dp, 70.dp), onTap = { cover = d; hasCover = true }) {
                        CoverArt(d, "", Modifier.fillMaxSize(), showTitle = false)
                    }
                }
                Ringed(!hasCover, CoverTileShape, Modifier.size(52.dp, 70.dp), onTap = { hasCover = false }) {
                    Box(Modifier.fillMaxSize().background(c.surface), contentAlignment = Alignment.Center) {
                        Text("None", style = BnType.micro.copy(color = c.muted))
                    }
                }
                Dashed(Modifier.size(52.dp, 70.dp), CoverTileShape, onTap = { moreCovers = true }) {
                    Icon(Lucide.LayoutGrid, "More covers", Modifier.size(20.dp), tint = c.text2)
                }
            }
        }
        Section("Paper") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (s in listOf("Mine") + StudioSections.keys) BnChip(s, selected = s == section, onTap = { section = s })
            }
            Spacer(Modifier.height(10.dp))
            @Composable
            fun Tile(label: String, on: Boolean, onTap: () -> Unit, art: @Composable () -> Unit) {
                Column(Modifier.width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Ringed(on, RoundedCornerShape(6.dp), Modifier.size(72.dp, 94.dp), onTap = onTap) { art() }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = BnType.caption.copy(color = c.text, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium),
                    )
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (section == "Mine") {
                    for (f in mine) Tile(f.name.substringBefore("__"), pdf == null && image == f, { image = f; pdf = null }) {
                        PaperSample(kind.paper(color, 0).copy(image = f.path), pw, ph, Modifier.fillMaxSize())
                    }
                } else for (k in StudioSections[section].orEmpty()) {
                    Tile(k.name, pdf == null && image == null && k == kind, { kind = k; image = null; pdf = null }) {
                        PaperSample(k.paper(color, 0), pw, ph, Modifier.fillMaxSize())
                    }
                }
                // BadNotes' Import tile: a picture or PDF of your own as the paper
                ImportTile(pdf != null && importRow == section) { importPaper.launch(arrayOf("image/png", "image/jpeg", "image/webp", "application/pdf")) }
            }
        }
        Section("Size") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (sz in MainSizes) Pill(sz, sz == sizeName) { sizeName = sz }
                var open by remember { mutableStateOf(false) }
                var at by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
                val other = sizeName !in MainSizes
                Box(Modifier.onGloballyPositioned { at = it.boundsInWindow() }) {
                    Pill(if (other) sizeName else "More", other, trailing = true) { open = true }
                }
                BnAppleMenu(
                    open, at,
                    PaperKind.sizes.keys.filter { it !in MainSizes }.map { sz -> BnMenuItem(sz, checked = sz == sizeName, onTap = { sizeName = sz; open = false }) },
                    onDismiss = { open = false },
                )
            }
        }
        Section("Orientation") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("Portrait", !landscape) { landscape = false }
                Pill("Landscape", landscape) { landscape = true }
            }
        }
        Section("Handwriting language") { LanguageChip() }
        Section("Paper color") { Swatches(StudioColors, colorName) { colorName = it } }
    }

    @Composable
    fun WhiteboardChoices() {
        Section("Background") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (bg in BoardBackgrounds.keys) Pill(bg, bg == boardBg) { boardBg = bg }
            }
        }
        Section("Color") { Swatches(BoardColors, boardColorName) { boardColorName = it } }
        Section("Handwriting language") { LanguageChip() }
        // BadNotes' layouts, a rail per kind, each ending with Import (a picture of your own)
        for ((row, kits) in BoardKit.sections) Section(row) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (k in kits) {
                    val on = k == kit
                    Column(Modifier.width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Ringed(on, RoundedCornerShape(6.dp), Modifier.size(72.dp, 94.dp), onTap = {
                            kit = if (on) null else k; boardImport = null; importRow = null
                        }) { KitPicture(k, Modifier.fillMaxSize().background(Color.White).padding(6.dp)) }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            k.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = BnType.caption.copy(color = c.text, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium),
                        )
                    }
                }
                ImportTile(boardImport != null && importRow == row) { pickingRow = row; importBoard.launch(arrayOf("image/png", "image/jpeg", "image/webp")) }
            }
        }
    }

    @Composable
    fun Options(wide: Boolean, close: (() -> Unit) -> Unit) {
        val side = if (wide) 30.dp else 20.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = side, end = side - 8.dp, top = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                DialogTitle(if (board) "New whiteboard" else "New notebook", Modifier.weight(1f), size = 28)
                RoundClose({ close {} })
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = side, end = side, top = 18.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (!wide) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LivePreview() }
                Section("Name") {
                    BnTextField(name, { name = it }, hint = if (board) "Untitled whiteboard" else "Untitled notebook", onSubmit = { create() })
                }
                if (board) WhiteboardChoices() else NotebookChoices()
            }
            StackedButtons(
                if (board) "Create whiteboard" else "Create notebook", if (busy) null else ({ create() }), { close {} }, icon = Lucide.Plus,
                modifier = Modifier.padding(start = side, end = side, top = 8.dp, bottom = 22.dp).then(if (wide) Modifier else Modifier.navigationBarsPadding()),
            )
        }
    }

    val cfg = LocalConfiguration.current
    val wide = cfg.screenWidthDp >= 760 && cfg.screenHeightDp >= 560
    // BadNotes showAppleDialog + BnAboveKeyboard: our scrim, a pop-in from 0.96, and the card
    // kept above the keyboard (it shrinks as the keyboard glides up; the preview scales down)
    HomeModal(onDismiss, edge = if (wide) 24.dp else 0.dp) { close, progress ->
        if (wide) {
            val shape = RoundedCornerShape(28.dp)
            Row(
                Modifier.widthIn(max = 960.dp).fillMaxWidth().heightIn(max = 632.dp).fillMaxHeight()
                    .modalPop(progress).shadow(18.dp, shape).clip(shape).background(c.surface).border(1.dp, c.hairline, shape)
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {},
            ) {
                BoxWithConstraints(Modifier.width(330.dp).fillMaxHeight().background(c.sunkenSoft).padding(16.dp), contentAlignment = Alignment.Center) {
                    // Scaled down to fit a short card, never up.
                    val k = (maxHeight.value / 420f).coerceAtMost(1f)
                    Box(Modifier.graphicsLayer { scaleX = k; scaleY = k }) { LivePreview() }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { Options(true, close) }
            }
        } else {
            Box(
                Modifier.fillMaxSize().padding(top = 10.dp).modalPop(progress)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(c.surface)
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {},
            ) { Options(false, close) }
        }
    }

    if (languages) HandwritingLanguagesCard { languages = false }

    if (moreCovers) CoverPicker(
        name.trim(), if (hasCover) cover.id else "",
        onApply = { id ->
            moreCovers = false
            val d = Covers.of(id)
            if (d == null) hasCover = false else { cover = d; hasCover = true }
        },
        onDismiss = { moreCovers = false },
    )
}
