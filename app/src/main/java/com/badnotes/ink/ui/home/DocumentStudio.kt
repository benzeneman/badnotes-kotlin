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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.model.BOARD_SIDE
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.Paper
import com.badnotes.ink.model.PaperKind
import com.badnotes.ink.render.PageRenderer
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnChip
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnM3DropdownMenu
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

/** Covers offered in the row; the rest are in the cover library. */
private val QuickCovers: List<CoverDesign> by lazy {
    Covers.designs.take(4) + Covers.solids.take(3).map { Covers.solid(it) }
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

/** A whiteboard's sample: its colour with dots. */
@Composable
private fun BoardSample(color: Int, modifier: Modifier = Modifier) {
    Canvas(modifier.background(Color(color))) {
        val dark = Paper(color = color).dark
        val dot = if (dark) Color.White.copy(alpha = 0.25f) else Color(0x402196F3)
        val g = 14.dp.toPx()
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
    val allKinds = remember { PaperKind.sections.values.flatten() }

    var name by remember { mutableStateOf("") }
    var hasCover by remember { mutableStateOf(true) }
    var cover by remember { mutableStateOf(QuickCovers.first()) }
    var kind by remember {
        mutableStateOf(allKinds.firstOrNull { it.pattern == start.paper.pattern && it.gap == start.paper.gap } ?: PaperKind.essentials[1])
    }
    var section by remember { mutableStateOf(PaperKind.sections.entries.firstOrNull { kind in it.value }?.key ?: "Essentials") }
    var sizeName by remember { mutableStateOf(if (PaperKind.sizes.containsKey(start.size)) start.size else "A4") }
    var landscape by remember { mutableStateOf(start.landscape) }
    var colorName by remember {
        mutableStateOf(PaperKind.colors.entries.firstOrNull { it.value == start.paper.color }?.key ?: "White")
    }
    var boardColorName by remember { mutableStateOf("White") }
    var moreCovers by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    val color = PaperKind.colors[colorName] ?: Paper.WHITE
    val (pw, ph) = (PaperKind.sizes[sizeName] ?: (595f to 842f)).let { if (landscape) it.second to it.first else it }
    val paper = kind.paper(color, 0)
    val boardColor = BoardColors[boardColorName] ?: Paper.WHITE

    val summary = if (board) "Dots · $boardColorName"
    else "${kind.name} paper · $sizeName · ${if (landscape) "Landscape" else "Portrait"}"

    fun create() {
        if (busy) return
        busy = true
        scope.launch {
            val repo = NoteRepository(context)
            val title = name.trim().ifEmpty { if (board) "Untitled whiteboard" else "Untitled notebook" }
            val id = runCatching {
                val id = if (board) repo.createBlank(
                    title, pageCount = 1, paper = Paper.CLASSIC.copy(color = boardColor),
                    w = BOARD_SIDE.toDouble(), h = BOARD_SIDE.toDouble(),
                ) else repo.createBlank(title, paper = paper, w = pw.toDouble(), h = ph.toDouble())
                if (!board && hasCover) repo.setCover(id, cover.id)
                if (folder.isNotEmpty()) repo.setFolder(id, folder)
                id
            }.getOrNull()
            busy = false
            if (id != null) {
                if (!board) TemplatePrefs.save(context, TemplatePrefs.Default(paper, sizeName, landscape))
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
                        BoardSample(bc, Modifier.fillMaxSize())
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
            Text(label, Modifier.padding(bottom = 8.dp), style = BnType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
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

    /** A ring of white then accent round [content] when [selected]. */
    @Composable
    fun Ringed(selected: Boolean, shape: Shape, modifier: Modifier, onTap: () -> Unit, content: @Composable () -> Unit) {
        val ring by animateColorAsState(if (selected) c.accent else Color.Transparent, spring(1f, 700f), label = "ring")
        Box(modifier.border(2.dp, ring, shape).padding(3.dp)) {
            Box(Modifier.fillMaxSize().clip(shape).border(1.dp, c.hairline, shape).clickable(onClick = onTap)) { content() }
        }
    }

    @Composable
    fun Swatches(choices: Map<String, Int>, selected: String, onPick: (String) -> Unit) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for ((n, col) in choices) {
                val on = n == selected
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(Color(col))
                        .border(if (on) 2.5.dp else 1.dp, if (on) c.accent else c.hairline, CircleShape)
                        .clickable { onPick(n) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) Icon(Lucide.Check, n, Modifier.size(13.dp), tint = if (Paper(color = col).dark) Color.White else Color(0xFF1C1C1E))
                }
            }
        }
    }

    @Composable
    fun NotebookChoices() {
        Section("Cover") {
            val covers = if (cover in QuickCovers) QuickCovers else listOf(cover) + QuickCovers
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (d in covers) {
                    Ringed(hasCover && d.id == cover.id, CoverTileShape, Modifier.size(58.dp, 76.dp), onTap = { cover = d; hasCover = true }) {
                        CoverArt(d, "", Modifier.fillMaxSize(), showTitle = false)
                    }
                }
                Ringed(!hasCover, CoverTileShape, Modifier.size(58.dp, 76.dp), onTap = { hasCover = false }) {
                    Box(Modifier.fillMaxSize().background(c.surface), contentAlignment = Alignment.Center) {
                        Text("None", style = BnType.micro.copy(color = c.muted))
                    }
                }
                Box(Modifier.size(58.dp, 76.dp).padding(3.dp)) {
                    Box(
                        Modifier.fillMaxSize().clip(CoverTileShape).border(1.dp, c.hairline, CoverTileShape).clickable { moreCovers = true },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Lucide.LayoutGrid, "More covers", Modifier.size(20.dp), tint = c.text2) }
                }
            }
        }
        Section("Paper") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (s in PaperKind.sections.keys) BnChip(s, selected = s == section, onTap = { section = s })
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (k in PaperKind.sections[section].orEmpty()) {
                    val on = k == kind
                    Column(Modifier.width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Ringed(on, RoundedCornerShape(6.dp), Modifier.size(78.dp, 100.dp), onTap = { kind = k }) {
                            PaperSample(k.paper(color, 0), pw, ph, Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            k.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = BnType.caption.copy(color = c.text, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium),
                        )
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Column {
                Text("Size", Modifier.padding(bottom = 8.dp), style = BnType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (s in MainSizes) Pill(s, s == sizeName) { sizeName = s }
                    var open by remember { mutableStateOf(false) }
                    val other = sizeName !in MainSizes
                    Box {
                        Pill(if (other) sizeName else "More", other, trailing = true) { open = true }
                        BnM3DropdownMenu(open, { open = false }) {
                            for (s in PaperKind.sizes.keys.filter { it !in MainSizes }) DropdownMenuItem(
                                text = { Text(s, style = BnType.body.copy(color = if (s == sizeName) c.accentStrong else c.text)) },
                                onClick = { sizeName = s; open = false },
                                trailingIcon = if (s == sizeName) ({ Icon(Lucide.Check, null, Modifier.size(14.dp), tint = c.accent) }) else null,
                            )
                        }
                    }
                }
            }
            Column {
                Text("Orientation", Modifier.padding(bottom = 8.dp), style = BnType.caption.copy(color = c.text2, fontWeight = FontWeight.SemiBold))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("Portrait", !landscape) { landscape = false }
                    Pill("Landscape", landscape) { landscape = true }
                }
            }
        }
        Section("Paper color") { Swatches(PaperKind.colors, colorName) { colorName = it } }
    }

    @Composable
    fun WhiteboardChoices() {
        Section("Background") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Pill("Dots", true) {} }
        }
        Section("Color") { Swatches(BoardColors, boardColorName) { boardColorName = it } }
    }

    @Composable
    fun Options(wide: Boolean) {
        val side = if (wide) 30.dp else 20.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = side, end = side - 8.dp, top = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (board) "New whiteboard" else "New notebook", Modifier.weight(1f),
                    style = BnType.title.copy(color = c.text, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
                )
                BnIconButton(Lucide.X, "Close", onDismiss, size = 36.dp, iconSize = 20.dp)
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
            Row(
                Modifier.fillMaxWidth().padding(start = side, end = side, top = 8.dp, bottom = 22.dp).then(if (wide) Modifier else Modifier.navigationBarsPadding()),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                BnButton("Cancel", onDismiss)
                BnButton(
                    if (board) "Create whiteboard" else "Create notebook", if (busy) null else ({ create() }),
                    kind = BnButtonKind.Primary, icon = Lucide.Plus,
                )
            }
        }
    }

    val cfg = LocalConfiguration.current
    val wide = cfg.screenWidthDp >= 760 && cfg.screenHeightDp >= 560
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = !wide)) {
        if (wide) {
            val w = minOf(cfg.screenWidthDp - 48, 960).dp
            val h = minOf((cfg.screenHeightDp * 0.92f).toInt(), 632).dp
            val shape = RoundedCornerShape(28.dp)
            Row(Modifier.size(w, h).shadow(18.dp, shape).clip(shape).background(c.surface).border(1.dp, c.hairline, shape)) {
                BoxWithConstraints(Modifier.width(330.dp).fillMaxHeight().background(c.sunkenSoft).padding(16.dp), contentAlignment = Alignment.Center) {
                    // Scaled down to fit a short card, never up.
                    val k = (maxHeight.value / 420f).coerceAtMost(1f)
                    Box(Modifier.graphicsLayer { scaleX = k; scaleY = k }) { LivePreview() }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { Options(true) }
            }
        } else {
            Box(
                Modifier.fillMaxSize().padding(top = 10.dp)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(c.surface),
            ) { Options(false) }
        }
    }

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
