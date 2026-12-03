package com.badnotes.ink.ui.home

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnPopoverCard
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A line of a quick note's checklist. */
data class BoardCheck(val text: String, val done: Boolean = false)

/** A quick note pinned to the board (BadNotes `BoardItem`): words, a checklist and a paper colour. */
data class BoardItem(
    val id: String,
    val text: String,
    val checklist: List<BoardCheck>,
    val color: Int,
    val created: Long,
    val updated: Long,
    /** A pinned photo's file (in `files/quick_board/`), or null for a written note. */
    val photo: String? = null,
) {
    val isPhoto: Boolean get() = photo != null
    val paper: Color get() = QuickBoard.colors[color.coerceIn(0, QuickBoard.colors.lastIndex)]
}

/** The quick notes, kept in `files/quick_board.json`. */
object QuickBoard {
    /** Butter, peach, sky, lilac, mint, then white, rose and sand (BadNotes' order). */
    val colors = listOf(
        Color(0xFFFFF4CC), Color(0xFFFDE7E1), Color(0xFFE9F1FB), Color(0xFFEEEAFC), Color(0xFFE2F3EC),
        Color(0xFFFFFFFF), Color(0xFFF8DDE6), Color(0xFFF7ECCF),
    )

    private val _items = MutableStateFlow<List<BoardItem>>(emptyList())
    val items: StateFlow<List<BoardItem>> = _items
    private var loaded = false

    private fun file(c: Context) = File(c.filesDir, "quick_board.json")

    suspend fun load(c: Context) = withContext(Dispatchers.IO) {
        if (loaded) return@withContext
        loaded = true
        _items.value = runCatching {
            val a = JSONArray(file(c).readText())
            List(a.length()) { i ->
                val o = a.getJSONObject(i)
                val cl = o.optJSONArray("checklist") ?: JSONArray()
                BoardItem(
                    o.getString("id"), o.optString("text"),
                    List(cl.length()) { j -> cl.getJSONObject(j).let { BoardCheck(it.optString("t"), it.optBoolean("d")) } },
                    o.optInt("color"), o.optLong("created"), o.optLong("updated"),
                    o.optString("photo").ifEmpty { null },
                )
            }
        }.getOrDefault(emptyList())
    }

    private suspend fun save(c: Context, list: List<BoardItem>) = withContext(Dispatchers.IO) {
        _items.value = list
        val a = JSONArray()
        for (i in list) a.put(
            JSONObject().put("id", i.id).put("text", i.text).put("color", i.color).put("created", i.created).put("updated", i.updated)
                .put("checklist", JSONArray().apply { for (ch in i.checklist) put(JSONObject().put("t", ch.text).put("d", ch.done)) })
                .apply { i.photo?.let { put("photo", it) } },
        )
        val tmp = File(file(c).path + ".tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(file(c))
    }

    /** Pins a new note first, or puts back an edited one where it was. */
    suspend fun put(c: Context, item: BoardItem) {
        load(c)
        val list = _items.value
        save(c, if (list.any { it.id == item.id }) list.map { if (it.id == item.id) item else it } else listOf(item) + list)
    }

    suspend fun remove(c: Context, id: String) {
        load(c)
        _items.value.firstOrNull { it.id == id }?.photo?.let { withContext(Dispatchers.IO) { File(c.filesDir, it).delete() } }
        save(c, _items.value.filter { it.id != id })
    }

    /** Pins the picture at [uri] first on the board, made at most 1600 px on its long side. */
    suspend fun pinPhoto(c: Context, uri: android.net.Uri) {
        load(c)
        val item = newItem()
        val rel = "quick_board/${item.id}.jpg"
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val src = c.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it) }!!
                val k = minOf(1f, 1600f / maxOf(src.width, src.height))
                val bmp = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(src, (src.width * k).toInt(), (src.height * k).toInt(), true) else src
                val f = File(c.filesDir, rel).apply { parentFile?.mkdirs() }
                f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
                true
            }.getOrDefault(false)
        }
        if (ok) save(c, listOf(item.copy(photo = rel)) + _items.value)
    }

    fun newItem(color: Int = 0): BoardItem {
        val now = System.currentTimeMillis()
        return BoardItem(UUID.randomUUID().toString(), "", emptyList(), color, now, now)
    }

    /** Whether [q] (lower case) is in the note's words or checklist. */
    fun matches(i: BoardItem, q: String) = !i.isPhoto &&  i.text.lowercase().contains(q) || i.checklist.any { it.text.lowercase().contains(q) }
}

/** BadNotes' handwriting face for quick notes. */
@Composable
fun handFont(): FontFamily {
    val context = LocalContext.current
    return remember { runCatching { FontFamily(Font("fonts/Caveat.ttf", context.assets)) }.getOrDefault(FontFamily.Cursive) }
}

/** The quick notes strip on the desk (BadNotes `QuickNotesCard(strip: true)`): header, then the notes in a row. */
@Composable
fun QuickNotesStrip() {
    val c = BnTheme.colors
    val context = LocalContext.current
    val items by QuickBoard.items.collectAsState()
    LaunchedEffect(Unit) { QuickBoard.load(context) }
    var editing by remember { mutableStateOf<BoardItem?>(null) }
    var viewing by remember { mutableStateOf<BoardItem?>(null) }
    val scope = rememberCoroutineScope()
    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { QuickBoard.pinPhoto(context, uri) }
    }
    val phone = LocalConfiguration.current.screenWidthDp < 600
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.hairline, shape).padding(if (phone) 12.dp else 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Quick notes", style = BnType.section.copy(color = c.text))
                if (items.isNotEmpty()) Text("${items.size} pinned", style = BnType.micro.copy(color = c.muted))
            }
            BnIconButton(Lucide.ImagePlus, "Pin a photo", {
                pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
            }, size = 34.dp, iconSize = 16.dp)
            Spacer(Modifier.width(6.dp))
            Row(
                Modifier.height(34.dp).clip(RoundedCornerShape(10.dp)).background(c.accent).clickable { editing = QuickBoard.newItem() }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.Plus, null, Modifier.size(14.dp), tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text("Note", style = BnType.body.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
            }
        }
        Spacer(Modifier.height(if (phone) 10.dp else 12.dp))
        if (items.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.Center) {
                Text("Pin anything here for quick access", style = BnType.caption.copy(color = c.muted))
            }
        } else {
            LazyRow(Modifier.fillMaxWidth().height(if (phone) 104.dp else 120.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.id }) { item ->
                    val m = Modifier.width(if (phone) 130.dp else 150.dp).fillMaxSize()
                    if (item.isPhoto) PhotoTile(item, m.clickable { viewing = item })
                    else NoteTile(item, m.clickable { editing = item })
                }
            }
        }
    }
    editing?.let { e -> QuickNoteDialog(e, isNew = items.none { it.id == e.id }) { editing = null } }
    viewing?.let { v -> QuickPhotoDialog(v) { viewing = null } }
}

@Composable
private fun PhotoTile(item: BoardItem, modifier: Modifier) {
    val context = LocalContext.current
    coil3.compose.AsyncImage(
        model = coil3.request.ImageRequest.Builder(context).data(File(context.filesDir, item.photo!!)).size(400).build(),
        contentDescription = "Pinned photo", contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFFEEEEEE)),
    )
}

/** A pinned photo, big, with Unpin. */
@Composable
private fun QuickPhotoDialog(item: BoardItem, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BnPopoverCard(Modifier.padding(16.dp).width(560.dp), padding = PaddingValues(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BnIconButton(Lucide.X, "Close", onDismiss, size = 32.dp, iconSize = 18.dp)
                Text("Pinned photo", Modifier.weight(1f).padding(start = 8.dp), style = BnType.title.copy(color = c.text))
                BnButton("Unpin", { scope.launch { QuickBoard.remove(context, item.id); onDismiss() } }, kind = BnButtonKind.Destructive, icon = Lucide.Trash2)
            }
            Spacer(Modifier.height(12.dp))
            coil3.compose.AsyncImage(
                model = File(context.filesDir, item.photo!!), contentDescription = "Pinned photo",
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).clip(RoundedCornerShape(12.dp)),
            )
        }
    }
}

@Composable
private fun NoteTile(item: BoardItem, modifier: Modifier) {
    val lines = (listOfNotNull(item.text.takeIf { it.isNotEmpty() }) + item.checklist.map { "${if (it.done) "☑" else "☐"} ${it.text}" }).joinToString("\n")
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(item.paper).border(1.dp, Color(0x0F000000), RoundedCornerShape(10.dp)).padding(12.dp)) {
        Text(
            lines, maxLines = 4, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = handFont(), fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp, color = Color(0xFF1C1C1E)),
        )
    }
}

/** New quick note / Edit quick note: the words on the paper, a checklist, the colour; Pin or Save, Delete. */
@Composable
fun QuickNoteDialog(start: BoardItem, isNew: Boolean, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(start.text) }
    var color by remember { mutableIntStateOf(start.color) }
    val checks = remember { mutableStateListOf<BoardCheck>().apply { addAll(start.checklist) } }
    val hand = handFont()
    val ink = Color(0xFF1C1C1E)
    val empty = text.isBlank() && checks.none { it.text.isNotBlank() }
    fun save() {
        val item = start.copy(text = text.trim(), checklist = checks.filter { it.text.isNotBlank() }, color = color, updated = System.currentTimeMillis())
        scope.launch { if (empty) { if (!isNew) QuickBoard.remove(context, start.id) } else QuickBoard.put(context, item); onDismiss() }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BnPopoverCard(Modifier.padding(16.dp).width(460.dp), padding = PaddingValues(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BnIconButton(Lucide.X, "Close", onDismiss, size = 32.dp, iconSize = 18.dp)
                Text(if (isNew) "New quick note" else "Edit quick note", Modifier.weight(1f).padding(start = 8.dp), style = BnType.title.copy(color = c.text))
                if (!isNew) BnIconButton(Lucide.Trash2, "Delete", { scope.launch { QuickBoard.remove(context, start.id); onDismiss() } }, size = 32.dp, iconSize = 18.dp, tint = c.danger)
            }
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 420.dp).clip(RoundedCornerShape(12.dp)).background(QuickBoard.colors[color])
                    .border(1.dp, Color(0x14000000), RoundedCornerShape(12.dp)).verticalScroll(rememberScrollState()).padding(16.dp),
            ) {
                Box {
                    if (text.isEmpty()) Text("Write something…", style = TextStyle(fontFamily = hand, fontSize = 26.sp, color = ink.copy(alpha = 0.35f)))
                    BasicTextField(
                        text, { text = it }, Modifier.fillMaxWidth(),
                        textStyle = TextStyle(fontFamily = hand, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = ink, lineHeight = 28.sp),
                        cursorBrush = SolidColor(ink),
                    )
                }
                checks.forEachIndexed { i, ch ->
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(if (ch.done) ink else Color.Transparent)
                                .border(1.5.dp, ink, RoundedCornerShape(5.dp)).clickable { checks[i] = ch.copy(done = !ch.done) },
                            contentAlignment = Alignment.Center,
                        ) { if (ch.done) Icon(Lucide.Check, null, Modifier.size(14.dp), tint = Color.White) }
                        Spacer(Modifier.width(10.dp))
                        BasicTextField(
                            ch.text, { checks[i] = ch.copy(text = it) }, Modifier.weight(1f), singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = hand, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (ch.done) ink.copy(alpha = 0.45f) else ink,
                                textDecoration = if (ch.done) TextDecoration.LineThrough else null,
                            ),
                            cursorBrush = SolidColor(ink),
                        )
                        Icon(Lucide.X, "Remove", Modifier.size(16.dp).clickable { checks.removeAt(i) }, tint = ink.copy(alpha = 0.45f))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(c.sunkenSoft).clickable { checks.add(BoardCheck("")) }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Lucide.ListChecks, null, Modifier.size(16.dp), tint = c.text2)
                    Spacer(Modifier.width(6.dp))
                    Text("Checklist", style = BnType.body.copy(color = c.text2, fontWeight = FontWeight.Medium))
                }
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickBoard.colors.forEachIndexed { i, col ->
                        Box(
                            Modifier.size(22.dp).clip(CircleShape).background(col)
                                .border(if (i == color) 2.5.dp else 1.dp, if (i == color) c.accent else c.hairline, CircleShape)
                                .clickable { color = i },
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                BnButton("Cancel", onDismiss)
                BnButton(if (isNew) "Pin" else "Save", if (isNew && empty) null else ({ save() }), kind = BnButtonKind.Primary)
            }
        }
    }
}
