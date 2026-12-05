package com.badnotes.ink.ui.home

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** A picture inside a note: its file, the note, the note's folder and how wide it is for its height. */
class NotePhoto(val file: File, val noteId: String, val title: String, val folder: String, val modified: Long, val aspect: Float, val pinned: Boolean = false)

/** The pictures put in notes (stickers left out), newest first, read off the main thread. */
suspend fun scanNotePhotos(c: Context): List<NotePhoto> = withContext(Dispatchers.IO) {
    val out = ArrayList<NotePhoto>()
    for (dir in File(c.filesDir, "notes").listFiles().orEmpty()) {
        val meta = runCatching { JSONObject(File(dir, "meta.json").readText()) }.getOrNull() ?: continue
        if (meta.optBoolean("quick")) continue
        val pages = meta.optJSONArray("pages")
        val live = pages?.length() ?: 0
        // a photo as a page's paper (Import image / Take photo / Scan make these) counts too
        for (i in 0 until live) {
            val pg = pages!!.optJSONObject(i) ?: continue
            val img = pg.optJSONObject("paper")?.optString("img").orEmpty()
            if (img.isEmpty()) continue
            val f = File(dir, img)
            if (!f.isFile) continue
            val w = pg.optDouble("w").toFloat()
            val h = pg.optDouble("h").toFloat()
            val aspect = if (w > 0f && h > 0f) (w / h).coerceIn(0.4f, 2.5f) else 1f
            out.add(NotePhoto(f, dir.name, meta.optString("title", "Untitled"), meta.optString("folder"), f.lastModified(), aspect))
        }
        val objs = meta.optJSONArray("objects") ?: meta.optJSONArray("images") ?: continue
        for (i in 0 until objs.length()) {
            val o = objs.optJSONObject(i) ?: continue
            if (o.optString("type", "image") != "image" || o.optBoolean("sticker")) continue
            if (o.optInt("page", 0) >= live) continue // on a page in the note's trash
            val f = File(dir, o.optString("file"))
            if (!f.isFile) continue
            val w = (o.optDouble("r") - o.optDouble("l")).toFloat()
            val h = (o.optDouble("b") - o.optDouble("t")).toFloat()
            val aspect = if (w > 0f && h > 0f) (w / h).coerceIn(0.4f, 2.5f) else 1f
            out.add(NotePhoto(f, dir.name, meta.optString("title", "Untitled"), meta.optString("folder"), f.lastModified(), aspect))
        }
    }
    out.sortedByDescending { it.modified }
}

/** The desk's Photos filter (BadNotes N23): pictures from notes in a masonry of columns. */
@Composable
fun PhotosGrid(width: Dp, onOpen: (String) -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val photos by produceState<List<NotePhoto>?>(null) {
        QuickBoard.load(context)
        // pinned photos first, then the ones in notes
        val pinned = withContext(Dispatchers.IO) { QuickBoard.items.value.filter { it.isPhoto }.mapNotNull { i ->
            val f = File(context.filesDir, i.photo!!)
            if (!f.isFile) return@mapNotNull null
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(f.path, o)
            val a = if (o.outWidth > 0 && o.outHeight > 0) (o.outWidth.toFloat() / o.outHeight).coerceIn(0.4f, 2.5f) else 1f
            NotePhoto(f, "", "Pinned photo", "", i.created, a, pinned = true)
        } }
        value = pinned + scanNotePhotos(context)
    }
    val list = photos ?: return
    if (list.isEmpty()) {
        Text(
            "Pictures you put in notes, or pin to your board, show here.", Modifier.fillMaxWidth().padding(vertical = 60.dp),
            textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted),
        )
        return
    }
    val columns = (width.value / 300f).toInt().coerceIn(2, 5)
    // each picture goes in the shortest column so far
    val cols = List(columns) { ArrayList<NotePhoto>() }
    val heights = FloatArray(columns)
    for (p in list) {
        val i = heights.indices.minBy { heights[it] }
        cols[i].add(p)
        heights[i] += 1f / p.aspect + 0.25f
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        for (col in cols) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                for (p in col) PhotoCard(p) { if (!p.pinned) onOpen(p.noteId) }
            }
        }
    }
}

@Composable
private fun PhotoCard(p: NotePhoto, onTap: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.hairline, shape).clickable(onClick = onTap)) {
        AsyncImage(
            model = ImageRequest.Builder(context).data(p.file).size(600).build(),
            contentDescription = p.title, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(p.aspect).background(c.sunkenSoft),
        )
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp)) {
            Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
            Text(
                if (p.pinned) "${photoDate(p.modified)} · on your board"
                else if (p.folder.isEmpty()) photoDate(p.modified)
                else "${p.folder.substringAfterLast('/')} folder",
                maxLines = 1, style = BnType.caption.copy(color = c.muted),
            )
        }
    }
}

private fun photoDate(t: Long): String = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(t))
