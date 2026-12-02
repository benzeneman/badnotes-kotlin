package com.badnotes.ink.ui.editor

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.badnotes.ink.data.NoteVersion
import com.badnotes.ink.data.NoteVersions
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnPopoverCard
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** BadNotes' Version history: the kept versions of the note; restore one, or open it as a copy. */
@Composable
fun VersionHistoryDialog(
    noteId: String,
    title: String,
    onRestore: (NoteVersion) -> Unit,
    onOpenCopy: (NoteVersion) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val c = BnTheme.colors
    val versions by produceState<List<NoteVersion>?>(null, noteId) { value = NoteVersions.list(context, noteId) }
    var selected by remember { mutableStateOf<NoteVersion?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss) {
        BnPopoverCard(Modifier.width(400.dp)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("Version history") }
                    append(" · $title")
                },
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = BnType.bodyLarge.copy(color = c.text, fontWeight = FontWeight.Normal),
            )
            Spacer(Modifier.height(2.dp))
            Text("Kept automatically while you work", style = BnType.caption.copy(color = c.muted))
            Spacer(Modifier.height(12.dp))
            val list = versions
            when {
                list == null -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = c.accent)
                }
                list.isEmpty() -> Text(
                    "No versions yet. One is kept when you close a note you changed.",
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted),
                )
                else -> {
                    val now = remember { System.currentTimeMillis() }
                    LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(list, key = { it.time }) { v ->
                            VersionRow(v, now, v == selected) { selected = v }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            val pick = if (busy) null else selected
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BnButton("Open as a copy", pick?.let { v -> { busy = true; onOpenCopy(v) } })
                BnButton("Restore this version", pick?.let { { confirming = true } }, kind = BnButtonKind.Primary)
            }
        }
    }
    if (confirming) {
        Dialog(onDismissRequest = { confirming = false }) {
            BnPopoverCard(Modifier.width(340.dp), padding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
                Text("Restore this version?", style = BnType.title.copy(color = c.text))
                Spacer(Modifier.height(8.dp))
                Text("The note as it is now is kept as a version too, so nothing is lost.", style = BnType.body.copy(color = c.text2))
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    BnButton("Cancel", { confirming = false })
                    BnButton("Restore", {
                        confirming = false
                        val v = selected ?: return@BnButton
                        busy = true
                        onRestore(v)
                    }, kind = BnButtonKind.Primary)
                }
            }
        }
    }
}

@Composable
private fun VersionRow(v: NoteVersion, now: Long, selected: Boolean, onTap: () -> Unit) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(BnRadius.card)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (selected) c.accentTint else Color.Transparent)
            .border(1.5.dp, if (selected) c.accent else Color.Transparent, shape)
            .clickable(onClick = onTap).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(v)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(NoteVersions.label(v.time, now), style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
            if (v.pages > 0) Text(if (v.pages == 1) "1 page" else "${v.pages} pages", style = BnType.caption.copy(color = c.muted))
        }
    }
}

/** The version's first page, or lined paper when there's no picture. */
@Composable
private fun Thumbnail(v: NoteVersion) {
    val c = BnTheme.colors
    var bmp by remember(v.time) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(v.time) {
        bmp = v.thumbnail?.let { f ->
            withContext(Dispatchers.IO) {
                runCatching {
                    val o = BitmapFactory.Options().apply { inSampleSize = 4 }
                    BitmapFactory.decodeFile(f.path, o)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    val shape = RoundedCornerShape(4.dp)
    Box(Modifier.size(44.dp, 56.dp).clip(shape).background(c.surface).border(1.dp, c.hairline, shape)) {
        val b = bmp
        if (b != null) Image(b, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.matchParentSize())
        else Column(Modifier.matchParentSize().padding(horizontal = 4.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceEvenly) {
            repeat(6) { Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider)) }
        }
    }
}
