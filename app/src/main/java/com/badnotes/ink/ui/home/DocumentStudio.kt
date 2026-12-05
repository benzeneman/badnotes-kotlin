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
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.outlined.DeleteOutline
import com.badnotes.ink.ui.components.BnMenuItem
import com.badnotes.ink.ui.components.BnTextField
import com.badnotes.ink.ui.components.bnFrosted
import com.badnotes.ink.ui.editor.ColorPanelBody
import com.badnotes.ink.ui.editor.TemplatePrefs
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** A whiteboard's colours: soft lights (cream first, the default), then calm darks. */
private val BoardColors = linkedMapOf(
    "Cream" to PaperKind.DEFAULT_COLOR,
    "White" to 0xFFFFFFFF.toInt(),
    "Mist" to 0xFFEBF1F8.toInt(),
    "Sage" to 0xFFEDF3EC.toInt(),
    "Blush" to 0xFFFBECEC.toInt(),
    "Slate" to 0xFF2A2E35.toInt(),
    "Midnight" to 0xFF1B2233.toInt(),
    "Chalkboard" to 0xFF1F3A30.toInt(),
)

private val MainSizes = listOf("A4", "A5", "Letter")

/** A whiteboard's usual dot gap (the renderer's), for the spacing slider. */
private const val BOARD_GAP = 28f

/**
 * What the studio last made a notebook or whiteboard with (paper and line colour, line spacing and
 * thickness) and the user's own colours, so the next one starts the same.
 */
private object StudioPrefs {
    private fun p(c: android.content.Context) = c.getSharedPreferences("studio", 0)
    private fun ints(s: String?) = s?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()

    fun paperColor(c: android.content.Context) = p(c).getInt("paper", PaperKind.DEFAULT_COLOR)
    fun lineColor(c: android.content.Context) = p(c).getInt("lines", 0)
    fun spacing(c: android.content.Context, board: Boolean) = p(c).getFloat(if (board) "boardSpacing" else "spacing", 1f)
    fun weight(c: android.content.Context, board: Boolean) = p(c).getFloat(if (board) "boardWeight" else "weight", 1f)
    fun boardColor(c: android.content.Context) = p(c).getInt("board", PaperKind.DEFAULT_COLOR)
    fun custom(c: android.content.Context, key: String): List<Int> = ints(p(c).getString(key, null))
    fun setCustom(c: android.content.Context, key: String, list: List<Int>) = p(c).edit().putString(key, list.joinToString(",")).apply()

    fun saveNotebook(c: android.content.Context, paper: Int, lines: Int, spacing: Float, weight: Float) =
        p(c).edit().putInt("paper", paper).putInt("lines", lines).putFloat("spacing", spacing).putFloat("weight", weight).apply()

    fun saveBoard(c: android.content.Context, color: Int, spacing: Float, weight: Float) =
        p(c).edit().putInt("board", color).putFloat("boardSpacing", spacing).putFloat("boardWeight", weight).apply()
}

/** The gap [kind] gets at [spacing] times its usual one (1: its own, saved as is). */
private fun gapOf(kind: PaperKind, spacing: Float): Float {
    if (spacing == 1f) return kind.gap
    val base = if (kind.gap > 0f) kind.gap else if (kind.pattern == PaperPattern.CLASSIC) PageRenderer.RULE_GAP else Paper.DEFAULT_GAP
    return base * spacing
}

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

/** Settings › Editor › Name on the cover: what a new notebook's "Show notebook name" starts as. */
private fun coverNameByDefault(): Boolean = com.badnotes.ink.data.AppPrefs.coverNameDefault.value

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
private fun BoardSample(color: Int, modifier: Modifier = Modifier, background: String = "Dots", spacing: Float = 1f, weight: Float = 1f) {
    val (pattern, gap) = BoardBackgrounds[background] ?: (PaperPattern.CLASSIC to 0f)
    Canvas(modifier.background(Color(color))) {
        val dark = Paper(color = color).dark
        val dot = if (dark) Color.White.copy(alpha = 0.25f) else Color(0x402196F3)
        val g = 14.dp.toPx() * (if (gap > 0f) gap / BOARD_GAP else 1f) * spacing
        if (pattern == PaperPattern.PLAIN) return@Canvas
        if (pattern == PaperPattern.GRID || pattern == PaperPattern.LINED) {
            val lw = 1.dp.toPx() * weight
            var ly = g / 2
            while (ly < size.height) { drawLine(dot, Offset(0f, ly), Offset(size.width, ly), lw); ly += g }
            if (pattern == PaperPattern.GRID) {
                var lx = g / 2
                while (lx < size.width) { drawLine(dot, Offset(lx, 0f), Offset(lx, size.height), lw); lx += g }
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
        drawPoints(pts, androidx.compose.ui.graphics.PointMode.Points, dot, strokeWidth = 2.2.dp.toPx() * weight, cap = StrokeCap.Round)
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
    // "Show notebook name" on the cover: Settings › Editor › Name on new covers (off by default)
    var showName by remember { mutableStateOf(coverNameByDefault()) }
    var kind by remember {
        mutableStateOf(
            allKinds.firstOrNull { it.pattern == start.paper.pattern && it.gap == start.paper.gap }
                ?: allKinds.firstOrNull { it.pattern == start.paper.pattern } // its spacing was changed
                ?: StudioSections.getValue("Essentials")[1],
        )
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
    // paper and line colours, line spacing and thickness: as the last notebook was made
    var color by remember { mutableStateOf(StudioPrefs.paperColor(context)) }
    var lines by remember { mutableStateOf(StudioPrefs.lineColor(context)) }
    var spacing by remember { mutableStateOf(StudioPrefs.spacing(context, board)) }
    var weight by remember { mutableStateOf(StudioPrefs.weight(context, board)) }
    var customPaper by remember { mutableStateOf(StudioPrefs.custom(context, "customPaper")) }
    var customLines by remember { mutableStateOf(StudioPrefs.custom(context, "customLines")) }
    // which colour the custom picker is for: "paper", "lines" or "board"
    var picking by remember { mutableStateOf<String?>(null) }
    var boardColor by remember { mutableStateOf(StudioPrefs.boardColor(context)) }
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

    val (pw, ph) = (PaperKind.sizes[sizeName] ?: (595f to 842f)).let { if (landscape) it.second to it.first else it }
    val ruled = Paper(kind.pattern, color, lines, gapOf(kind, spacing), weight = weight)
    val paper = image?.let { ruled.copy(image = it.path) } ?: ruled
    val imageName = image?.name?.substringBefore("__")
    val boardColorName = BoardColors.entries.firstOrNull { it.value == boardColor }?.key ?: "Custom"
    val boardPaper = (BoardBackgrounds[boardBg] ?: (PaperPattern.CLASSIC to 0f)).let { (pt, gp) ->
        Paper(pattern = pt, color = boardColor, gap = if (spacing == 1f) gp else (if (gp > 0f) gp else BOARD_GAP) * spacing, weight = weight)
    }

    val summary = if (board) "${kit?.name ?: importName?.takeIf { boardImport != null } ?: boardBg} · $boardColorName"
    else "${(if (pdf != null) importName else null) ?: imageName ?: "${kind.name} paper"} · $sizeName · ${if (landscape) "Landscape" else "Portrait"}"

    fun nameOf(uri: android.net.Uri): String = NoteRepository(context).displayName(uri) ?: "Imported"

    val importPaper = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val repo = NoteRepository(context)
            val nm = repo.titleOf(uri) ?: "Paper"
            if (context.contentResolver.getType(uri) == "application/pdf") {
                // the whole PDF becomes the notebook (every page), made on Create
                pdf = uri; importName = nameOf(uri); importRow = section
                return@launch
            }
            // a picture kept as one of My templates: BadNotes Pro
            if (!com.badnotes.ink.pro.Pro.require(com.badnotes.ink.pro.ProFeature.TEMPLATES)) return@launch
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
            // BadNotes Pro's free limits (the paywall says which); a Pro cover needs Pro too
            val made = pdf
            val allowed = when {
                board -> com.badnotes.ink.pro.Pro.mayAdd(context, com.badnotes.ink.pro.NoteKind.WHITEBOARD)
                made != null -> com.badnotes.ink.pro.Pro.mayImport(context, made)
                else -> com.badnotes.ink.pro.Pro.mayAdd(context, com.badnotes.ink.pro.NoteKind.NOTEBOOK)
            } && (board || !hasCover || com.badnotes.ink.ui.pro.ProCovers.mayChoose(cover.id))
            if (!allowed) { busy = false; return@launch }
            val title = name.trim().ifEmpty { untitledName(runCatching { repo.list().map { it.title } }.getOrDefault(emptyList())) }
            val id = runCatching {
                val made = pdf
                val id = if (!board && made != null) repo.importPdf(made, title)
                else if (board) repo.createBlank(
                    title, pageCount = 1, paper = boardPaper,
                    w = BOARD_SIDE.toDouble(), h = BOARD_SIDE.toDouble(),
                ) else repo.createBlank(title, pageCount = 1, paper = paper, w = pw.toDouble(), h = ph.toDouble())
                if (board) {
                    kit?.let { runCatching { repo.addBoardKit(id, it) } }
                    if (kit == null) boardImport?.let { runCatching { repo.addBoardImage(id, it) } }
                }
                // GoodNotes: a notebook with a cover opens on its cover page
                if (!board && hasCover) runCatching { CoverPages.apply(context, id, cover.id, showName) }
                if (folder.isNotEmpty()) repo.setFolder(id, folder)
                id
            }.getOrNull()
            busy = false
            // a free PDF over the page limit is taken back, the paywall says why
            if (id != null && !board && made != null && !com.badnotes.ink.pro.Pro.keepImported(context, id)) return@launch
            if (id != null) {
                // Settings › Editor › Start like the last one: off keeps the saved choices as they are
                if (com.badnotes.ink.data.AppPrefs.rememberNewNotebook.value) {
                    if (!board && pdf == null) TemplatePrefs.save(context, TemplatePrefs.Default(paper, sizeName, landscape))
                    if (board) StudioPrefs.saveBoard(context, boardColor, spacing, weight)
                    else StudioPrefs.saveNotebook(context, color, lines, spacing, weight)
                }
                onCreated(id)
            }
        }
    }

    val springFast = spring<Float>(dampingRatio = 0.86f, stiffness = 700f)

    // the preview notebook opening (tap the cover) to show its paper: one value read only in
    // graphics layers, so the frames redraw the layers and recompose nothing
    var bookOpen by remember { mutableStateOf(false) }
    val opening = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(hasCover) { if (!hasCover) bookOpen = false }
    androidx.compose.runtime.LaunchedEffect(bookOpen) {
        opening.animateTo(if (bookOpen) 1f else 0f, androidx.compose.animation.core.tween(360, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }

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
                        BoardSample(bc, Modifier.fillMaxSize(), boardBg, spacing, weight)
                    }
                    AnimatedContent(kit, transitionSpec = { fadeIn(springFast) togetherWith fadeOut(springFast) }, label = "kitPreview") { k ->
                        if (k != null) KitPicture(k, Modifier.fillMaxSize().padding(14.dp))
                    }
                }
            } else {
                Box(
                    Modifier.size(230.dp, 282.dp)
                        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, enabled = hasCover) { bookOpen = !bookOpen }
                        .graphicsLayer {
                            // opened, the spread is twice as wide: shrink it and put the spine in the middle
                            val p = opening.value
                            val k = 1f - 0.3f * p
                            scaleX = k; scaleY = k
                            translationX = 115.dp.toPx() * k * p
                        },
                ) {
                    // The paper: peeking out from behind the cover, square under it once opened.
                    Box(
                        Modifier.size(200.dp, 272.dp)
                            .graphicsLayer {
                                val q = 1f - opening.value
                                translationX = 28.dp.toPx() * q; translationY = 10.dp.toPx() * q
                                rotationZ = 6f * q
                                scaleX = 1f - 0.04f * q; scaleY = scaleX
                            }
                            .clip(RoundedCornerShape(6.dp)).border(1.dp, c.hairline, RoundedCornerShape(6.dp)),
                    ) { com.badnotes.ink.ui.editor.PaperPreview(paper, pw, ph, Modifier.fillMaxSize(), px = 360, settle = 60L) }
                    // The cover, turning on its spine.
                    Box(
                        Modifier.size(200.dp, 272.dp).graphicsLayer {
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                            rotationY = -180f * opening.value
                            cameraDistance = 14f * density
                        },
                    ) {
                        Box(
                            Modifier.fillMaxSize().graphicsLayer { alpha = if (opening.value <= 0.5f) 1f else 0f }
                                .shadow(6.dp, PreviewShape).clip(PreviewShape).border(1.dp, c.hairline, PreviewShape),
                        ) {
                            AnimatedContent(
                                if (hasCover) cover.id else "",
                                transitionSpec = { (fadeIn(springFast) + scaleIn(springFast, initialScale = 0.97f)) togetherWith fadeOut(springFast) },
                                label = "coverPreview",
                            ) { id ->
                                val d = Covers.of(id)
                                if (d != null) {
                                    Box(Modifier.fillMaxSize()) {
                                        CoverArt(d, name.trim(), Modifier.fillMaxSize(), showTitle = showName)
                                        Box(Modifier.fillMaxHeight().width(16.dp).background(Color(0x2916161A)))
                                    }
                                } else com.badnotes.ink.ui.editor.PaperPreview(paper, pw, ph, Modifier.fillMaxSize(), px = 360, settle = 60L)
                            }
                        }
                        // the inside of the cover, seen once it has turned past upright
                        if (hasCover) Box(
                            Modifier.fillMaxSize().graphicsLayer { alpha = if (opening.value > 0.5f) 1f else 0f }
                                .shadow(4.dp, PreviewShape).clip(PreviewShape)
                                .background(Color(coverColor(cover)).copy(alpha = 0.35f).compositeOver(c.surface))
                                .border(1.dp, c.hairline, PreviewShape),
                        )
                    }
                }
            }
            if (!board && hasCover) {
                Spacer(Modifier.height(10.dp))
                Text(
                    if (bookOpen) "Tap to close" else "Tap the cover to look inside",
                    style = BnType.micro.copy(color = c.muted, fontWeight = FontWeight.Medium),
                )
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

    /**
     * A colour row: the [palette], the user's [custom] colours (hold one for the editor's
     * "Remove color" menu), a dashed + for any colour (the editor's grid and wheel) and a reset to
     * [reset]. [auto]: 0 is "automatic". Every item sits in the same 38 dp slot.
     */
    @Composable
    fun ColorChoices(
        palette: Collection<Int>, custom: List<Int>, selected: Int, reset: Int,
        onPick: (Int) -> Unit, onRemove: (Int) -> Unit, onCustom: () -> Unit, auto: Boolean = false,
    ) {
        var asking by remember { mutableStateOf<Pair<Int, androidx.compose.ui.geometry.Rect>?>(null) }
        Column {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                for (col in palette) com.badnotes.ink.ui.components.BnSwatch(
                    if (auto && col == 0) Color(0xFFBDBDBD) else Color(col), col == selected, { onPick(col) },
                    label = if (auto && col == 0) "A" else null,
                )
                for (col in custom) com.badnotes.ink.ui.components.BnSwatch(
                    Color(col), col == selected, { onPick(col) }, onLongPress = { at -> asking = col to at },
                )
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) { DashedAddDot(28.dp) { onCustom() } }
                Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(c.sunkenSoft).clickable(enabled = selected != reset) { onPick(reset) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Lucide.RotateCcw, "Reset colour", Modifier.size(14.dp), tint = if (selected != reset) c.text2 else c.disabled) }
                }
            }
            if (custom.isNotEmpty()) Text(
                "Hold one of your colours for options", Modifier.padding(start = 4.dp, top = 2.dp),
                style = BnType.micro.copy(color = c.muted, fontWeight = FontWeight.Normal),
            )
        }
        // the editor colour panel's hold menu: removal only once "Remove color" is picked
        val ask = asking
        BnAppleMenu(
            visible = ask != null,
            anchor = ask?.second ?: androidx.compose.ui.geometry.Rect.Zero,
            entries = listOf(
                BnMenuItem("Remove color", icon = androidx.compose.material.icons.Icons.Outlined.DeleteOutline, destructive = true, onTap = {
                    ask?.let { onRemove(it.first) }
                }),
            ),
            onDismiss = { asking = null },
        )
    }

    /** Line thickness and line spacing (dot size and spacing for dots), one compact row each. */
    @Composable
    fun LineSliders(dots: Boolean) {
        Section("Lines") {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.sunkenSoft).padding(horizontal = 14.dp, vertical = 2.dp),
            ) {
                com.badnotes.ink.ui.components.BnSliderRow(
                    if (dots) "Dot size" else "Line thickness", weight, { weight = (it * 20).roundToInt() / 20f }, range = 0.5f..3f,
                )
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.hairline))
                com.badnotes.ink.ui.components.BnSliderRow(
                    if (dots) "Dot spacing" else "Line spacing", spacing, { spacing = (it * 20).roundToInt() / 20f }, range = 0.6f..2f,
                )
            }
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
                    Ringed(
                        hasCover && d.id == cover.id, CoverTileShape, Modifier.size(52.dp, 70.dp),
                        onTap = { if (com.badnotes.ink.ui.pro.ProCovers.mayChoose(d.id)) { cover = d; hasCover = true } },
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            CoverArt(d, "", Modifier.fillMaxSize(), showTitle = false)
                            if (!com.badnotes.ink.ui.pro.ProCovers.isFree(d.id)) {
                                com.badnotes.ink.ui.pro.ProLockBadge(Modifier.align(Alignment.TopEnd).padding(3.dp), size = 9.dp)
                            }
                        }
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
                        PaperSample(kind.paper(color, lines).copy(image = f.path), pw, ph, Modifier.fillMaxSize())
                    }
                } else for (k in StudioSections[section].orEmpty()) {
                    Tile(k.name, pdf == null && image == null && k == kind, { kind = k; image = null; pdf = null }) {
                        PaperSample(k.paper(color, lines), pw, ph, Modifier.fillMaxSize())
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
        Section("Paper color") {
            ColorChoices(
                PaperKind.colors.values, customPaper, color, PaperKind.DEFAULT_COLOR, onPick = { color = it },
                onRemove = { v -> customPaper = customPaper - v; StudioPrefs.setCustom(context, "customPaper", customPaper) },
                onCustom = { picking = "paper" },
            )
        }
        if (image == null && pdf == null && kind.pattern != PaperPattern.PLAIN) {
            Section("Line color") {
                ColorChoices(
                    PaperKind.lineColors.values, customLines, lines, 0, onPick = { lines = it },
                    onRemove = { v -> customLines = customLines - v; StudioPrefs.setCustom(context, "customLines", customLines) },
                    onCustom = { picking = "lines" }, auto = true,
                )
            }
            LineSliders(kind.pattern == PaperPattern.DOTS)
        }
    }

    @Composable
    fun WhiteboardChoices() {
        Section("Background") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (bg in BoardBackgrounds.keys) Pill(bg, bg == boardBg) { boardBg = bg }
            }
        }
        Section("Color") {
            ColorChoices(
                BoardColors.values, customPaper, boardColor, PaperKind.DEFAULT_COLOR, onPick = { boardColor = it },
                onRemove = { v -> customPaper = customPaper - v; StudioPrefs.setCustom(context, "customPaper", customPaper) },
                onCustom = { picking = "board" },
            )
        }
        if (boardBg != "Blank") LineSliders(BoardBackgrounds[boardBg]?.first.let { it == PaperPattern.CLASSIC || it == PaperPattern.DOTS })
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
            Row(
                Modifier.widthIn(max = 960.dp).fillMaxWidth().heightIn(max = 632.dp).fillMaxHeight()
                    .modalPop(progress).bnFrosted(c, HomeCardShape)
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
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(com.badnotes.ink.ui.components.bnFrostFill(c))
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {},
            ) { Options(false, close) }
        }
    }

    if (languages) HandwritingLanguagesCard { languages = false }

    if (moreCovers) CoverPicker(
        name.trim(), if (hasCover) cover.id else "",
        onApply = {}, onDismiss = { moreCovers = false }, showName = showName,
        onApplyName = { id, shown ->
            moreCovers = false
            showName = shown
            val d = Covers.of(id)
            if (d == null) hasCover = false else { cover = d; hasCover = true }
        },
    )

    // any colour: the editor's grid and wheel; a colour added there is kept with the user's own
    picking?.let { which ->
        val lineColour = which == "lines"
        HomeDialog({ picking = null }, width = 420.dp) { close ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                DialogTitle(if (lineColour) "Line color" else if (which == "board") "Board color" else "Paper color", Modifier.weight(1f), size = 20)
                RoundClose({ close {} })
            }
            Spacer(Modifier.height(14.dp))
            ColorPanelBody(
                color = when (which) { "lines" -> lines; "board" -> boardColor; else -> color },
                presets = (if (lineColour) PaperKind.lineColors.values.filter { it != 0 } else if (which == "board") BoardColors.values.toList() else PaperKind.colors.values.toList()),
                pinned = if (lineColour) customLines else customPaper,
                setPinned = { list ->
                    if (lineColour) { customLines = list; StudioPrefs.setCustom(context, "customLines", list) }
                    else { customPaper = list; StudioPrefs.setCustom(context, "customPaper", list) }
                },
                replacing = false,
                onChanged = { v ->
                    when (which) { "lines" -> lines = v; "board" -> boardColor = v; else -> color = v }
                    close {}
                },
                fill = null,
                startInGrid = true,
            )
        }
    }
}


