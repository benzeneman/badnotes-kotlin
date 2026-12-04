package com.badnotes.ink.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.Paper
import com.badnotes.ink.model.PaperKind
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import kotlin.math.roundToInt

/** Where the Add Page menu puts the new page, from the page in view. */
enum class AddWhere(val label: String) { Before("Before"), After("After"), Last("Last Page") }

/** What was picked in the Add Page menu. */
sealed interface AddPick {
    /** A page with [paper]; null = a copy of the current page's paper ("Current Template"). */
    data class Template(val paper: Paper?) : AddPick
    data object MoreTemplates : AddPick
    data object Image : AddPick
    data object Scan : AddPick
    data object Photo : AddPick
    data object Import : AddPick
}

/** The papers the menu offers after "Current Template", by name. */
private val MenuPapers = listOf(
    "Dotted Paper" to PaperKind.essentials[3],
    "Squared Paper" to PaperKind.essentials[4],
    "Ruled" to PaperKind.essentials[2],
    "Wide Ruled" to PaperKind.essentials[6],
    "Blank" to PaperKind.essentials[1],
    "Classic Ruled" to PaperKind.essentials[0],
    "Cornell" to PaperKind.writing[0],
    "To-do List" to PaperKind.planner[0],
)

private fun nameOf(p: Paper): String =
    PaperKind.sections.values.flatten().firstOrNull { it.pattern == p.pattern && it.gap == p.gap }?.name ?: "Template"

/**
 * The nav bar's Add Page menu (GoodNotes): a frosted card under the icon with Before / After /
 * Last Page, the recent templates (they take the current page's paper colour and ruling colour),
 * then rows for the other ways to add a page. Nothing is added until something is picked;
 * tapping outside just closes it. [pick] runs at once and the card fades out.
 */
@Composable
fun AddPageMenu(
    anchor: Rect,
    current: Page?,
    previews: PagePreviews,
    hasScan: Boolean,
    pick: (AddWhere, AddPick) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    var where by remember { mutableStateOf(AddWhere.After) }
    fun close(p: AddPick? = null) { p?.let { pick(where, it) }; shown.targetState = false }
    LaunchedEffect(shown.currentState, shown.isIdle) {
        if (!shown.targetState && shown.isIdle && !shown.currentState) onDismiss()
    }
    var up by remember { mutableStateOf(false) }
    val provider = remember(anchor) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val m = with(density) { 8.dp.toPx() }
                var y = anchor.bottom + m
                up = false
                if (y + popupContentSize.height > windowSize.height - m && anchor.top - popupContentSize.height - m > m) {
                    y = anchor.top - popupContentSize.height - m; up = true
                }
                val x = (anchor.center.x - popupContentSize.width / 2f).coerceIn(m, maxOf(m, windowSize.width - popupContentSize.width - m))
                return IntOffset(x.roundToInt(), y.coerceIn(m, maxOf(m, windowSize.height - popupContentSize.height - m)).roundToInt())
            }
        }
    }
    // Papers take the current page's colours; a PDF or picture page gives white paper.
    val base = current?.paper?.takeIf { current.pdfPageIndex < 0 && it.image == null }
    val papers = remember(base) {
        fun of(k: PaperKind) = Paper(k.pattern, base?.color ?: Paper.WHITE, base?.lines ?: 0, k.gap)
        val recent = TemplatePrefs.recent(context).map { (base?.let { b -> it.copy(color = b.color, lines = b.lines) } ?: it) to nameOf(it) }
        (recent + MenuPapers.map { (n, k) -> of(k) to n }).distinctBy { it.first }
    }
    val maxH = LocalConfiguration.current.screenHeightDp.dp - 96.dp

    Popup(popupPositionProvider = provider, onDismissRequest = { close() }, properties = PopupProperties(focusable = true)) {
        AnimatedVisibility(
            shown,
            enter = fadeIn(tween(150, easing = BnMotion.Ease)) + slideInVertically(tween(150, easing = BnMotion.Ease)) { h -> (if (up) h else -h) / 14 },
            exit = fadeOut(tween(100)),
        ) {
            val shape = RoundedCornerShape(20.dp)
            Column(
                Modifier.width(340.dp)
                    .shadow(22.dp, shape, ambientColor = Color(0x29000000), spotColor = Color(0x40000000))
                    .background(c.surface.copy(alpha = if (c.isDark) 0.96f else 0.94f), shape)
                    .border(0.5.dp, c.hairline, shape).clip(shape)
                    .heightIn(max = maxH)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Add Page", Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp),
                    style = TextStyle(color = c.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
                )
                Segments(where, { where = it }, Modifier.padding(horizontal = 14.dp))
                Text(
                    "Recent templates", Modifier.padding(start = 16.dp, top = 14.dp),
                    style = TextStyle(color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                )
                Text(
                    "Templates shown here inherit current page attributes whenever possible.",
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp),
                    style = TextStyle(color = c.muted, fontSize = 11.sp, lineHeight = 14.sp),
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (current != null) Tile("Current Template", { close(AddPick.Template(null)) }) {
                        val img by produceState(previews.cached(current), current.uid, current.version) { value = previews.get(current) ?: value }
                        Box(Modifier.aspectRatio(current.width / current.height).background(Color.White)) {
                            img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
                        }
                    }
                    val w = current?.width ?: 595f
                    val h = current?.height ?: 842f
                    for ((paper, name) in papers) Tile(name, { close(AddPick.Template(paper)) }) {
                        PaperPreview(paper, w, h)
                    }
                }
                Hairline(0.dp)
                MenuRow(Lucide.FileText, "More from Templates…") { close(AddPick.MoreTemplates) }
                Hairline(48.dp)
                MenuRow(Lucide.Image, "Image") { close(AddPick.Image) }
                if (hasScan) {
                    Hairline(48.dp)
                    MenuRow(Lucide.ScanLine, "Scan Documents") { close(AddPick.Scan) }
                }
                Hairline(48.dp)
                MenuRow(Lucide.Camera, "Take Photo") { close(AddPick.Photo) }
                Hairline(48.dp)
                MenuRow(Lucide.Download, "Import") { close(AddPick.Import) }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/** Before | After | Last Page, the picked one on a raised pill that glides over. */
@Composable
private fun Segments(value: AddWhere, onPick: (AddWhere) -> Unit, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    val all = AddWhere.entries
    BoxWithConstraints(
        modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(9.dp)).background(c.sunkenSoft).padding(2.dp),
    ) {
        val seg = maxWidth / all.size
        val x by animateDpAsState(seg * value.ordinal, tween(150, easing = BnMotion.Ease), label = "addWhere")
        Box(
            Modifier.offset(x = x).width(seg).fillMaxHeight()
                .shadow(2.dp, RoundedCornerShape(7.dp)).background(c.surface, RoundedCornerShape(7.dp)),
        )
        Row(Modifier.fillMaxSize()) {
            for (w in all) Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(7.dp)).clickable { onPick(w) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    w.label,
                    style = TextStyle(
                        color = if (w == value) c.text else c.text2, fontSize = 12.5.sp,
                        fontWeight = if (w == value) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                )
            }
        }
    }
}

/** A template: its picture over its name. */
@Composable
private fun Tile(label: String, onClick: () -> Unit, picture: @Composable () -> Unit) {
    val c = BnTheme.colors
    Column(
        Modifier.width(84.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(104.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.clip(RoundedCornerShape(4.dp)).border(0.5.dp, c.hairline, RoundedCornerShape(4.dp))) { picture() }
        }
        Text(
            label, Modifier.padding(top = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = c.text2, fontSize = 11.sp, textAlign = TextAlign.Center),
        )
    }
}

@Composable
private fun Hairline(indent: Dp) {
    Box(Modifier.padding(start = indent).fillMaxWidth().height(0.5.dp).background(BnTheme.colors.divider))
}

/** An iOS row: icon, then the label. */
@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().height(44.dp).clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = c.text)
        Spacer(Modifier.width(12.dp))
        Text(label, style = TextStyle(color = c.text, fontSize = 15.sp))
    }
}
