package com.badnotes.ink.ui.editor

import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.text.font.FontWeight
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnCardSheet
import com.badnotes.ink.ui.components.BnSegmented
import com.badnotes.ink.ui.components.BnSheetLabel
import com.badnotes.ink.ui.components.BnSheetTitle
import com.badnotes.ink.ui.components.BnToggle
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.badnotes.ink.export.PresentMode
import com.badnotes.ink.model.Page
import com.badnotes.ink.ui.theme.Accent

enum class ExportFormat { PDF, PNG, NOTE }
enum class ExportPages { THIS_PAGE, ALL, CHOSEN }
enum class ExportAction { PRINT, SAVE, SHARE }

/**
 * Share and Export (BadNotes): a format, which pages, the paper or not, then Print, Save or
 * Share; presenting on a second screen below. [onChoosePages] picks the pages elsewhere.
 */
@Composable
fun ShareExportDialog(
    pageCount: Int,
    presenting: PresentMode?,
    /** Pages picked with Choose…, if any. */
    chosen: Int?,
    /** Format and paper as they were before Choose… */
    initial: Pair<ExportFormat, Boolean>?,
    onExport: (ExportFormat, ExportPages, withPaper: Boolean, ExportAction) -> Unit,
    onChoosePages: (ExportFormat, withPaper: Boolean) -> Unit,
    onPresent: (PresentMode) -> Unit,
    onDismiss: () -> Unit,
) {
    var format by remember { mutableStateOf(initial?.first ?: com.badnotes.ink.ui.home.defaultExportFormat()) }
    var pages by remember { mutableStateOf(if (chosen != null) ExportPages.CHOSEN else ExportPages.THIS_PAGE) }
    var withPaper by remember { mutableStateOf(initial?.second ?: com.badnotes.ink.ui.home.defaultExportPaper()) }
    val c = BnTheme.colors
    BnCardSheet(onDismiss = onDismiss, maxWidth = 460.dp) { close ->
        BnSheetTitle("Share and Export") {
            BnButton("Done", { close(null) }, kind = BnButtonKind.Quiet)
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
            BnSheetLabel("Format", Modifier.padding(top = 0.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile(Icons.Outlined.PictureAsPdf, "PDF", format == ExportFormat.PDF, Modifier.weight(1f)) { format = ExportFormat.PDF }
                Tile(Icons.Outlined.Image, "Image", format == ExportFormat.PNG, Modifier.weight(1f)) { format = ExportFormat.PNG }
                Tile(Icons.Outlined.Description, "BadNotes file", format == ExportFormat.NOTE, Modifier.weight(1f)) {
                    format = ExportFormat.NOTE
                    pages = ExportPages.ALL
                }
            }
            if (format != ExportFormat.NOTE) {
                BnSheetLabel("Pages")
                val options = listOf(ExportPages.THIS_PAGE, ExportPages.ALL, ExportPages.CHOSEN)
                BnSegmented(
                    listOf("This page", "All $pageCount", if (chosen != null) "$chosen chosen" else "Choose…"),
                    options.indexOf(pages),
                    { i -> if (options[i] == ExportPages.CHOSEN) close { onChoosePages(format, withPaper) } else pages = options[i] },
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(12.dp)).background(c.sunkenSoft)
                        .clickable { withPaper = !withPaper }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Include page paper (lines, colour)", Modifier.weight(1f), style = BnType.body.copy(color = c.text))
                    BnToggle(withPaper, { withPaper = it })
                }
            } else {
                Text(
                    "The whole note in one file: ink, pictures, PDF and recordings. Open it in BadNotes Ink on another device (Import).",
                    Modifier.padding(top = 10.dp), style = BnType.caption.copy(color = c.muted),
                )
            }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (format != ExportFormat.NOTE) BnButton("Print", { close { onExport(format, pages, withPaper, ExportAction.PRINT) } }, icon = Lucide.Printer)
                BnButton("Save", { close { onExport(format, pages, withPaper, ExportAction.SAVE) } }, icon = Lucide.Download)
                BnButton(
                    "Share", { close { onExport(format, pages, withPaper, ExportAction.SHARE) } },
                    Modifier.weight(1f), kind = BnButtonKind.Primary, icon = Lucide.Share, expand = true,
                )
            }
            BnSheetLabel("Present on another screen", Modifier.padding(top = 10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile(Icons.Outlined.Cast, "Everything", presenting == PresentMode.EVERYTHING, Modifier.weight(1f)) { close { onPresent(PresentMode.EVERYTHING) } }
                Tile(Icons.Outlined.Draw, "Ink only", presenting == PresentMode.INK_ONLY, Modifier.weight(1f)) { close { onPresent(PresentMode.INK_ONLY) } }
                Tile(Icons.Outlined.FitScreen, "Page focus", presenting == PresentMode.WHOLE_PAGE, Modifier.weight(1f)) { close { onPresent(PresentMode.WHOLE_PAGE) } }
            }
        }
    }
}

/** A soft rounded tile: icon over a word; accent tint and ring when picked. */
@Composable
private fun Tile(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(14.dp)
    val bg by animateColorAsState(if (selected) c.accentTint else c.sunkenSoft, BnMotion.fast(), label = "tileBg")
    val ring by animateColorAsState(if (selected) c.accent else Color.Transparent, BnMotion.fast(), label = "tileRing")
    Column(
        modifier.height(68.dp).clip(shape).background(bg).border(1.5.dp, ring, shape).clickable(onClick = onClick).padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (selected) c.accent else c.text)
        Spacer(Modifier.height(5.dp))
        Text(
            label, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            style = BnType.caption.copy(color = if (selected) c.accentStrong else c.text, fontWeight = FontWeight.Medium),
        )
    }
}

/** Picks the pages to export: every page as a picture, tap to tick. */
@Composable
fun ChoosePagesDialog(pages: List<Page>, previews: PagePreviews, onDone: (List<Page>) -> Unit, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf(emptySet<Int>()) }
    val c = BnTheme.colors
    BnCardSheet(onDismiss = onDismiss, maxWidth = 620.dp) { close ->
        BnSheetTitle(if (picked.isEmpty()) "Choose pages" else "${picked.size} chosen") {
            BnButton("Cancel", { close(null) }, kind = BnButtonKind.Quiet)
            Spacer(Modifier.width(6.dp))
            BnButton(
                "Export", if (picked.isNotEmpty()) ({ val list = pages.filter { it.uid in picked }; close { onDone(list) } }) else null,
                kind = BnButtonKind.Primary,
            )
        }
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.weight(1f, fill = false).heightIn(max = 520.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(pages, key = { it.uid }) { page ->
                val on = page.uid in picked
                var bmp by remember(page.uid) { mutableStateOf<ImageBitmap?>(previews.cached(page)) }
                LaunchedEffect(page.uid) { if (bmp == null) bmp = previews.get(page) }
                val ring by animateColorAsState(if (on) c.accent else c.hairline, BnMotion.fast(), label = "pickRing")
                Column(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable { picked = if (on) picked - page.uid else picked + page.uid },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(page.width / page.height)
                            .border(if (on) 2.dp else 0.5.dp, ring, RoundedCornerShape(6.dp))
                            .padding(if (on) 3.dp else 0.dp).clip(RoundedCornerShape(4.dp)).background(Color.White),
                    ) {
                        bmp?.let { Image(it, null, Modifier.fillMaxSize()) }
                        if (on) Icon(Icons.Outlined.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(4.dp), tint = c.accent)
                    }
                    Text("${page.index + 1}", Modifier.padding(top = 4.dp), style = BnType.caption.copy(color = if (on) c.accent else c.text2))
                }
            }
        }
    }
}

/** Shown while an export is made. */
@Composable
fun ExportProgressDialog(label: String, done: Int, total: Int) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(label) },
        text = {
            Column {
                LinearProgressIndicator(progress = { if (total == 0) 0f else done / total.toFloat() }, modifier = Modifier.fillMaxWidth())
                if (total > 1) Text("Page ${minOf(done + 1, total)} of $total", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {},
    )
}

/** No second screen yet: how to connect one. */
@Composable
fun ConnectScreenDialog(mode: PresentMode, onCast: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(mode.title) },
        text = {
            Column {
                Text(mode.description, style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (mode == PresentMode.EVERYTHING) "Cast or mirror your screen to a TV or projector; everything on the tablet shows there."
                    else "Connect a TV or projector (a cable, or cast to it). It starts by itself as soon as the screen is connected.",
                    Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = Color.Gray,
                )
            }
        },
        confirmButton = { TextButton(onClick = onCast) { Text("Cast screen") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (mode == PresentMode.EVERYTHING) "Close" else "Cancel") } },
    )
}

/** While presenting: which way, switch it, or stop. */
@Composable
fun PresentingPill(mode: PresentMode, onSwitch: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(50), color = Color(0xFFD93025), contentColor = Color.White, shadowElevation = 6.dp) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Cast, null, Modifier.size(16.dp))
            Text(
                "Presenting · ${mode.title}", Modifier.padding(horizontal = 8.dp).clickable(onClick = onSwitch),
                style = MaterialTheme.typography.labelLarge,
            )
            TextButton(onClick = onStop) { Text("Stop", color = Color.White) }
        }
    }
}
