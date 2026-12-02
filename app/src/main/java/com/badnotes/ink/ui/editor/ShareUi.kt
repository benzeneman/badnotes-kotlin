package com.badnotes.ink.ui.editor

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
    var format by remember { mutableStateOf(initial?.first ?: ExportFormat.PDF) }
    var pages by remember { mutableStateOf(if (chosen != null) ExportPages.CHOSEN else ExportPages.THIS_PAGE) }
    var withPaper by remember { mutableStateOf(initial?.second ?: true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Share and Export") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Label("Format")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tile(Icons.Outlined.PictureAsPdf, "PDF", format == ExportFormat.PDF, Modifier.weight(1f)) { format = ExportFormat.PDF }
                    Tile(Icons.Outlined.Image, "Image (PNG)", format == ExportFormat.PNG, Modifier.weight(1f)) { format = ExportFormat.PNG }
                    Tile(Icons.Outlined.Description, "BadNotes file", format == ExportFormat.NOTE, Modifier.weight(1f)) {
                        format = ExportFormat.NOTE
                        pages = ExportPages.ALL
                    }
                }
                if (format != ExportFormat.NOTE) {
                    Label("Pages")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        val options = listOf(ExportPages.THIS_PAGE to "This page", ExportPages.ALL to "All $pageCount", ExportPages.CHOSEN to (if (chosen != null) "$chosen chosen" else "Choose…"))
                        for ((i, o) in options.withIndex()) {
                            SegmentedButton(
                                selected = pages == o.first,
                                onClick = {
                                    if (o.first == ExportPages.CHOSEN) onChoosePages(format, withPaper) else pages = o.first
                                },
                                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                            ) { Text(o.second, maxLines = 1) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Include page paper (lines, colour)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(withPaper, onCheckedChange = { withPaper = it })
                    }
                } else {
                    Text(
                        "The whole note in one file: ink, pictures, PDF and recordings. Open it in BadNotes Ink on another device (Import).",
                        Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = Color.Gray,
                    )
                }
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (format != ExportFormat.NOTE) OutlinedButton(onClick = { onExport(format, pages, withPaper, ExportAction.PRINT) }) {
                        Icon(Icons.Outlined.Print, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Print")
                    }
                    OutlinedButton(onClick = { onExport(format, pages, withPaper, ExportAction.SAVE) }) {
                        Icon(Icons.Outlined.SaveAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Save")
                    }
                    Button(onClick = { onExport(format, pages, withPaper, ExportAction.SHARE) }, Modifier.weight(1f)) {
                        Icon(Icons.Outlined.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text("Share")
                    }
                }
                Label("Present")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tile(Icons.Outlined.Cast, "Everything live", presenting == PresentMode.EVERYTHING, Modifier.weight(1f)) { onPresent(PresentMode.EVERYTHING) }
                    Tile(Icons.Outlined.Draw, "Ink only", presenting == PresentMode.INK_ONLY, Modifier.weight(1f)) { onPresent(PresentMode.INK_ONLY) }
                    Tile(Icons.Outlined.FitScreen, "Full page focus", presenting == PresentMode.WHOLE_PAGE, Modifier.weight(1f)) { onPresent(PresentMode.WHOLE_PAGE) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun Label(text: String) {
    Text(
        text.uppercase(), Modifier.padding(top = 14.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelSmall, color = Color.Gray,
    )
}

@Composable
private fun Tile(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .background(if (selected) Accent.copy(alpha = 0.12f) else Color.Transparent, shape)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) Accent else Color(0x33000000), shape)
            .clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = if (selected) Accent else MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

/** Picks the pages to export: every page as a picture, tap to tick. */
@Composable
fun ChoosePagesDialog(pages: List<Page>, previews: PagePreviews, onDone: (List<Page>) -> Unit, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf(emptySet<Int>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (picked.isEmpty()) "Choose pages" else "${picked.size} chosen") },
        text = {
            LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.heightIn(max = 460.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(pages, key = { it.uid }) { page ->
                    val on = page.uid in picked
                    var bmp by remember(page.uid) { mutableStateOf<ImageBitmap?>(previews.cached(page)) }
                    LaunchedEffect(page.uid) { if (bmp == null) bmp = previews.get(page) }
                    Column(
                        Modifier.clickable { picked = if (on) picked - page.uid else picked + page.uid },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(page.width / page.height)
                                .border(if (on) 2.dp else 1.dp, if (on) Accent else Color(0x33000000), RoundedCornerShape(6.dp))
                                .background(Color.White, RoundedCornerShape(6.dp)),
                        ) {
                            bmp?.let { Image(it, null, Modifier.fillMaxWidth().aspectRatio(page.width / page.height)) }
                            if (on) Icon(Icons.Outlined.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(4.dp), tint = Accent)
                        }
                        Text("${page.index + 1}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = picked.isNotEmpty(), onClick = { onDone(pages.filter { it.uid in picked }) }) { Text("Export") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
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
