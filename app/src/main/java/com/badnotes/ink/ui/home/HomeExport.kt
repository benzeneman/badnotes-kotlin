package com.badnotes.ink.ui.home

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.badnotes.ink.data.NoteInfo
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.export.NoteExporter
import com.badnotes.ink.pdf.PdfEngine
import com.badnotes.ink.ui.editor.ExportAction
import com.badnotes.ink.ui.editor.ExportFormat
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * BadNotes' "Share and Export" card from home (380 wide): what to make (PDF, PNG pictures or the
 * BadNotes file), every page of [count] notes, the page paper on or off, then Print, Save, Share.
 */
@Composable
fun HomeShareCard(count: Int, pages: Int, onExport: (ExportFormat, Boolean, ExportAction) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    // Settings › Backup & restore › Export: the format and paper it starts with
    var format by remember { mutableStateOf(defaultExportFormat()) }
    var paper by remember { mutableStateOf(defaultExportPaper()) }
    HomeDialog(onDismiss, width = 380.dp, padding = 20.dp) { close ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            DialogTitle("Share and Export", Modifier.weight(1f), size = 22, icon = Lucide.Upload)
            RoundClose({ close {} })
        }
        Text(
            if (count == 1) "All $pages page${if (pages == 1) "" else "s"}" else "$count notes · $pages pages",
            Modifier.padding(top = 4.dp), style = BnType.caption.copy(color = c.muted),
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FormatTile(Lucide.FileText, "PDF", format == ExportFormat.PDF, Modifier.weight(1f)) { format = ExportFormat.PDF }
            FormatTile(Lucide.Image, "PNG", format == ExportFormat.PNG, Modifier.weight(1f)) { format = ExportFormat.PNG }
            FormatTile(Lucide.Save, "BadNotes file", format == ExportFormat.NOTE, Modifier.weight(1f)) { format = ExportFormat.NOTE }
        }
        Spacer(Modifier.height(14.dp))
        if (format != ExportFormat.NOTE) {
            Row(Modifier.height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Lucide.Layers, null, Modifier.size(18.dp), tint = c.text2)
                Spacer(Modifier.width(12.dp))
                Text("Include page paper", Modifier.weight(1f), style = BnType.body.copy(color = c.text))
                com.badnotes.ink.ui.components.BnToggle(paper, { paper = it })
            }
        } else {
            Text(
                "The whole note in one file: ink, pictures, PDF and recordings. Import it in BadNotes on another device.",
                style = BnType.caption.copy(color = c.muted),
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (format != ExportFormat.NOTE) PillButton("Print", { close { onExport(format, paper, ExportAction.PRINT) } }, Modifier.weight(1f), height = 44.dp, icon = Lucide.Printer)
            PillButton("Save", { close { onExport(format, paper, ExportAction.SAVE) } }, Modifier.weight(1f), height = 44.dp, icon = Lucide.Download)
            PillButton("Share", { close { onExport(format, paper, ExportAction.SHARE) } }, Modifier.weight(1f), kind = PillKind.Accent, height = 44.dp, icon = Lucide.Share)
        }
    }
}

@Composable
private fun FormatTile(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.height(76.dp).clip(shape).background(if (selected) c.accentTint else c.surface)
            .border(if (selected) 1.5.dp else 1.dp, if (selected) c.accent else c.hairline, shape)
            .clickable(onClick = onTap).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (selected) c.accent else c.text)
        Spacer(Modifier.height(6.dp))
        Text(label, maxLines = 1, textAlign = TextAlign.Center, style = BnType.caption.copy(color = c.text, fontWeight = FontWeight.Medium))
    }
}

/** The format Share and Export starts on (Settings › Backup & restore › Export). */
fun defaultExportFormat(): ExportFormat =
    if (com.badnotes.ink.data.AppPrefs.exportFormat.value == com.badnotes.ink.data.AppPrefs.EXPORT_PNG) ExportFormat.PNG else ExportFormat.PDF

/** Whether Share and Export starts with the page paper (Settings › Backup & restore › Export). */
fun defaultExportPaper(): Boolean = com.badnotes.ink.data.AppPrefs.exportPaper.value

/** The export's progress: a 300-wide pill at the top. */
@Composable
fun ExportProgressPill(label: String, done: Int, total: Int, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(50)
    Column(
        modifier.width(300.dp).shadow(10.dp, shape, ambientColor = ShadowFloat, spotColor = ShadowFloat)
            .background(c.surface, shape).border(1.dp, c.hairline, shape).padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Text(if (total > 1) "$label · ${done + 1} of $total" else label, maxLines = 1, style = BnType.caption.copy(color = c.text, fontWeight = FontWeight.Medium))
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                { if (total == 0) 0f else (done + 1f) / total }, Modifier.fillMaxWidth().height(4.dp).clip(shape),
                color = c.accent, trackColor = c.sunkenSoft,
            )
        }
    }
}

/**
 * Makes [format] files of [notes] (every page) with the notes' own exporter, reporting
 * (label, done, total) to [progress]. One file a note (PNG: one a page).
 */
suspend fun exportNotes(
    context: Context, repo: NoteRepository, notes: List<NoteInfo>, format: ExportFormat, withPaper: Boolean,
    progress: (String, Int, Int) -> Unit,
): List<File> {
    withContext(Dispatchers.IO) { File(context.cacheDir, "shared").listFiles()?.forEach { it.delete() } }
    val out = ArrayList<File>()
    for (n in notes) {
        val doc = repo.load(n.id)
        val pdf = withContext(Dispatchers.IO) { doc.pdfFile?.let { PdfEngine.open(context, it) } }
        try {
            val ex = NoteExporter(context, doc, pdf)
            when (format) {
                ExportFormat.NOTE -> { progress("Preparing ${n.title}", 0, 1); out += ex.noteFile() }
                ExportFormat.PDF -> out += ex.pdf(doc.pages, withPaper) { d, t -> progress("Making the PDF", d, t) }
                ExportFormat.PNG -> out += ex.pngs(doc.pages, withPaper) { d, t -> progress("Making the pictures", d, t) }
            }
        } finally {
            pdf?.close()
        }
    }
    return out
}

/** Hands [files] to the share sheet. */
fun shareFiles(context: Context, files: List<File>, mime: String) {
    val uris = files.map { androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", it) }
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    send.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Share"))
}

/** Prints each PDF in [files]. */
fun printPdfs(context: Context, files: List<File>) {
    val pm = context.getSystemService(Context.PRINT_SERVICE) as android.print.PrintManager
    for (f in files) pm.print(f.nameWithoutExtension, com.badnotes.ink.export.PdfFilePrintAdapter(f, f.nameWithoutExtension), null)
}
