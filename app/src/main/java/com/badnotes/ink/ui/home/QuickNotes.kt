package com.badnotes.ink.ui.home

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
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
    /** Where it is on the board, in units of a board [PinBoardSize.WIDTH] wide; null until placed. */
    val box: androidx.compose.ui.geometry.Rect? = null,
    /** How far it's turned, radians. */
    val angle: Float = 0f,
    /** Drawn over the ones with a lower z. */
    val z: Int = 0,
    /** 0 nothing on it, 1 a pin, 2 a strip of tape, 3 a paper clip. */
    val deco: Int = 0,
    /** A note's paper: 0 square, 1 rounded, 2 torn edge, 3 index card. */
    val noteShape: Int = 0,
    /** The pin's, tape's or clip's colour; null for its own. */
    val decoColor: Int? = null,
    /** A photo's width over its height; 0 if not known. */
    val aspect: Float = 0f,
    /** The note written by hand on it: a one-page note (same editor as notebooks), or null. */
    val ink: String? = null,
    /** When it's due (ms since the epoch), shown on the card; red from that day on. */
    val due: Long? = null,
    /** Its labels, for the board's filter chips. */
    val labels: List<String> = emptyList(),
    /** A notebook it links to (note id), or null. */
    val link: String? = null,
    /** A photo's frame: 0 square, 1 rounded, 2 circle. */
    val shape: Int = 1,
    /** How round a rounded photo's corners are, 0 to 1. */
    val corners: Float = 0.12f,
    /** The part of the photo shown, as fractions of it. */
    val crop: androidx.compose.ui.geometry.Rect = FULL_CROP,
) {
    val isPhoto: Boolean get() = photo != null

    /** Due today or before. */
    val dueNow: Boolean get() = due?.let { it < startOfTomorrow() } ?: false

    companion object {
        val FULL_CROP = androidx.compose.ui.geometry.Rect(0f, 0f, 1f, 1f)
    }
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
                val bx = o.optJSONArray("box")
                BoardItem(
                    o.getString("id"), o.optString("text"),
                    List(cl.length()) { j -> cl.getJSONObject(j).let { BoardCheck(it.optString("t"), it.optBoolean("d")) } },
                    o.optInt("color"), o.optLong("created"), o.optLong("updated"),
                    o.optString("photo").ifEmpty { null },
                    box = if (bx != null && bx.length() == 4) androidx.compose.ui.geometry.Rect(
                        bx.optDouble(0).toFloat(), bx.optDouble(1).toFloat(), bx.optDouble(2).toFloat(), bx.optDouble(3).toFloat(),
                    ) else null,
                    angle = o.optDouble("angle", 0.0).toFloat(), z = o.optInt("z"), deco = o.optInt("deco"),
                    noteShape = o.optInt("noteShape"), decoColor = if (o.has("decoColor")) o.optInt("decoColor") else null,
                    aspect = o.optDouble("aspect", 0.0).toFloat(),
                    ink = o.optString("ink").ifEmpty { null },
                    due = if (o.has("due")) o.optLong("due") else null,
                    labels = o.optJSONArray("labels")?.let { la -> List(la.length()) { k -> la.optString(k) }.filter { it.isNotBlank() } } ?: emptyList(),
                    link = o.optString("link").ifEmpty { null },
                    shape = o.optInt("shape", 1), corners = o.optDouble("corners", 0.12).toFloat(),
                    crop = o.optJSONArray("crop")?.takeIf { it.length() == 4 }?.let { cr ->
                        androidx.compose.ui.geometry.Rect(cr.optDouble(0).toFloat(), cr.optDouble(1).toFloat(), cr.optDouble(2).toFloat(), cr.optDouble(3).toFloat())
                    } ?: BoardItem.FULL_CROP,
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
                .apply {
                    i.photo?.let { put("photo", it) }
                    i.box?.let { b -> put("box", JSONArray().put(b.left.toDouble()).put(b.top.toDouble()).put(b.right.toDouble()).put(b.bottom.toDouble())) }
                    put("angle", i.angle.toDouble()).put("z", i.z).put("deco", i.deco).put("noteShape", i.noteShape).put("aspect", i.aspect.toDouble())
                    i.decoColor?.let { put("decoColor", it) }
                    i.ink?.let { put("ink", it) }
                    i.due?.let { put("due", it) }
                    if (i.labels.isNotEmpty()) put("labels", JSONArray().apply { for (l in i.labels) put(l) })
                    i.link?.let { put("link", it) }
                    put("shape", i.shape).put("corners", i.corners.toDouble())
                    if (i.crop != BoardItem.FULL_CROP) put("crop", JSONArray().put(i.crop.left.toDouble()).put(i.crop.top.toDouble()).put(i.crop.right.toDouble()).put(i.crop.bottom.toDouble()))
                },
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

    /** Changes [item] where it is (its place, size, turn, look), without moving it in the list. */
    suspend fun update(c: Context, item: BoardItem) {
        load(c)
        save(c, _items.value.map { if (it.id == item.id) item else it })
    }

    /** Several at once (places given on the first showing, a tidy up). */
    suspend fun updateAll(c: Context, changed: List<BoardItem>) {
        if (changed.isEmpty()) return
        load(c)
        val byId = changed.associateBy { it.id }
        save(c, _items.value.map { byId[it.id] ?: it })
    }

    /** The highest z on the board. */
    val topZ: Int get() = _items.value.maxOfOrNull { it.z } ?: 0

    /** The places before the last Tidy up, to put back. */
    var untidy: Map<String, Pair<androidx.compose.ui.geometry.Rect?, Float>>? = null
        private set

    /** Everything back in neat rows, upright (each gets the first free place again). */
    suspend fun tidy(c: Context) {
        load(c)
        untidy = _items.value.associate { it.id to (it.box to it.angle) }
        save(c, _items.value.map { it.copy(box = null, angle = 0f) })
    }

    suspend fun undoTidy(c: Context) {
        val before = untidy ?: return
        untidy = null
        save(c, _items.value.map { i -> before[i.id]?.let { (b, a) -> i.copy(box = b, angle = a) } ?: i })
    }

    /** Unpins everything; the items come back with [restore] (their photos are kept until then). */
    suspend fun removeAll(c: Context): List<BoardItem> {
        load(c)
        val all = _items.value
        save(c, emptyList())
        return all
    }

    suspend fun restore(c: Context, items: List<BoardItem>) {
        load(c)
        val have = _items.value.map { it.id }.toSet()
        save(c, items.filter { it.id !in have } + _items.value)
    }

    /** Deletes the photo files of items unpinned for good. */
    suspend fun forget(c: Context, items: List<BoardItem>) = withContext(Dispatchers.IO) {
        for (i in items) {
            i.photo?.let { File(c.filesDir, it).delete() }
            i.ink?.let { File(File(c.filesDir, "notes"), it).deleteRecursively() }
        }
    }

    /** The board's look: pattern (0 none, 1 dots, 2 grid, 3 cork) and colour, kept on this device. */
    private val _pattern = MutableStateFlow(1)
    val pattern: StateFlow<Int> = _pattern
    private val _boardColor = MutableStateFlow(0xFFF3EEE4.toInt())
    val boardColor: StateFlow<Int> = _boardColor
    val boardColors = listOf(0xFFF3EEE4, 0xFFFFFFFF, 0xFFE9F1FB, 0xFFE2F3EC, 0xFFEEEAFC, 0xFFFDE7E1, 0xFF2B2B30).map { it.toInt() }
    private fun prefs(c: Context) = c.getSharedPreferences("quick_board", Context.MODE_PRIVATE)
    fun loadLook(c: Context) {
        _pattern.value = prefs(c).getInt("pattern", 1)
        _boardColor.value = prefs(c).getInt("color", 0xFFF3EEE4.toInt())
    }
    fun setLook(c: Context, pattern: Int = _pattern.value, color: Int = _boardColor.value) {
        _pattern.value = pattern
        _boardColor.value = color
        prefs(c).edit().putInt("pattern", pattern).putInt("color", color).apply()
    }

    suspend fun remove(c: Context, id: String) {
        load(c)
        _items.value.firstOrNull { it.id == id }?.let { forget(c, listOf(it)) }
        save(c, _items.value.filter { it.id != id })
    }

    /** Pins the picture at [uri] first on the board, made at most 1600 px on its long side. */
    suspend fun pinPhoto(c: Context, uri: android.net.Uri) {
        load(c)
        val item = newItem()
        val rel = "quick_board/${item.id}.jpg"
        var aspect = 0f
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val src = c.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it) }!!
                val k = minOf(1f, 1600f / maxOf(src.width, src.height))
                aspect = src.width.toFloat() / src.height
                val bmp = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(src, (src.width * k).toInt(), (src.height * k).toInt(), true) else src
                val f = File(c.filesDir, rel).apply { parentFile?.mkdirs() }
                f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
                true
            }.getOrDefault(false)
        }
        if (ok) save(c, listOf(item.copy(photo = rel, aspect = aspect)) + _items.value)
    }

    fun newItem(color: Int = 0): BoardItem {
        val now = System.currentTimeMillis()
        return BoardItem(UUID.randomUUID().toString(), "", emptyList(), color, now, now, z = topZ + 1)
    }

    /** Whether [q] (lower case) is in the note's words or checklist. */
    fun matches(i: BoardItem, q: String) = (!i.isPhoto && i.text.lowercase().contains(q)) ||
        i.checklist.any { it.text.lowercase().contains(q) } || i.labels.any { it.lowercase().contains(q) }
}

/** Midnight at the start of tomorrow, local time. */
fun startOfTomorrow(): Long {
    val cal = java.util.Calendar.getInstance()
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
    cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
    return cal.timeInMillis
}

/** "Today 18:00", "Tomorrow 9:00" or "12 Mar 9:00" (BadNotes `dueLabel`). */
fun dueLabel(due: Long): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = due }
    val time = "${cal.get(java.util.Calendar.HOUR_OF_DAY)}:${cal.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')}"
    val tomorrow = startOfTomorrow()
    val day = 24L * 60 * 60 * 1000
    val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    return when {
        due >= tomorrow - day && due < tomorrow -> "Today $time"
        due >= tomorrow && due < tomorrow + day -> "Tomorrow $time"
        due >= tomorrow - 2 * day && due < tomorrow - day -> "Yesterday $time"
        else -> "${cal.get(java.util.Calendar.DAY_OF_MONTH)} ${months[cal.get(java.util.Calendar.MONTH)]} $time"
    }
}

/** Every label used on the board, in first-seen order. */
fun boardLabels(items: List<BoardItem>): List<String> = items.flatMap { it.labels }.distinct()

/** Opens a note in the editor (the home screen's); a quick note's handwriting opens through it. */
val LocalOpenNote = androidx.compose.runtime.staticCompositionLocalOf<(String) -> Unit> { {} }

/**
 * What was written by hand on a quick note: its page drawn without paper (the card shows the
 * note's own), stretched over the card; drawn again when the ink file changes.
 */
@Composable
fun QuickInk(noteId: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val stamp = remember(noteId) { File(File(File(context.filesDir, "notes"), noteId), "ink.bin").lastModified() }
    val bmp by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, noteId, stamp) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val doc = com.badnotes.ink.data.NoteRepository(context).load(noteId)
                val page = doc.pages.first()
                if (page.inks.isEmpty() && page.objects.isEmpty()) return@runCatching null
                val w = 600
                val k = w / page.width
                val h = (page.height * k).toInt().coerceAtLeast(1)
                val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                val m = android.graphics.Matrix().apply { setScale(k, k) }
                com.badnotes.ink.render.PageRenderer.draw(android.graphics.Canvas(b), page, m, page.pageBounds, paperDrawn = true, ignorePlayback = true)
                b.asImageBitmap()
            }.getOrNull()
        }
    }
    bmp?.let { androidx.compose.foundation.Image(it, "Handwriting", modifier, contentScale = androidx.compose.ui.layout.ContentScale.FillBounds) }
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
    var full by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var background by remember { mutableStateOf(false) }
    var unpinAll by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(c.surface).border(1.dp, c.hairline, shape).padding(if (phone) 12.dp else 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Quick notes", style = BnType.section.copy(color = c.text))
                if (items.isNotEmpty()) Text("${items.size} pinned", style = BnType.micro.copy(color = c.muted))
            }
            BnIconButton(Lucide.Maximize, "Open the board full screen", { full = true }, size = 34.dp, iconSize = 16.dp)
            Spacer(Modifier.width(6.dp))
            if (!phone) {
                BnIconButton(Lucide.Ellipsis, "Board", { menu = true }, size = 34.dp, iconSize = 16.dp)
                Spacer(Modifier.width(6.dp))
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
        if (!phone) {
            // The notes and photos pinned anywhere, any size and angle.
            Box(Modifier.fillMaxWidth().height(440.dp).clip(RoundedCornerShape(14.dp))) {
                PinBoard(items, Modifier.fillMaxSize(), minHeight = 440.dp, onOpen = { if (it.isPhoto) viewing = it else editing = it })
                if (items.isEmpty()) Text(
                    "Pin anything here for quick access", Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
                    style = BnType.caption.copy(color = c.muted),
                )
            }
        } else if (items.isEmpty()) {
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
    if (full) PinBoardFull { full = false }
    if (menu) BoardMenu(onDismiss = { menu = false }, onBackground = { background = true }, onUnpinAll = { unpinAll = true })
    if (background) BoardBackgroundDialog { background = false }
    if (unpinAll) UnpinAllDialog { unpinAll = false }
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
internal fun QuickPhotoDialog(item: BoardItem, onDismiss: () -> Unit) {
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
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(item.paper).border(1.dp, Color(0x0F000000), RoundedCornerShape(10.dp))) {
        item.ink?.let { QuickInk(it, Modifier.matchParentSize()) }
        Box(Modifier.padding(12.dp)) {
        Text(
            lines, maxLines = 4, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = handFont(), fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp, color = Color(0xFF1C1C1E)),
        )
        }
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
    var due by remember { mutableStateOf(start.due) }
    var labels by remember { mutableStateOf(start.labels) }
    var link by remember { mutableStateOf(start.link) }
    // 1 remind, 2 labels, 3 link
    var panel by remember { mutableIntStateOf(0) }
    val phone = LocalConfiguration.current.screenWidthDp < 600
    val linkTitle = linkedTitle(link)
    val hand = handFont()
    val ink = Color(0xFF1C1C1E)
    val empty = text.isBlank() && checks.none { it.text.isNotBlank() } && start.ink == null
    val openNote = LocalOpenNote.current
    /** Write by hand on it: its page opens in the notebook editor (same pens, same engine). */
    fun draw() {
        scope.launch {
            val repo = com.badnotes.ink.data.NoteRepository(context)
            val argb = QuickBoard.colors[color].toArgb()
            val id = start.ink ?: repo.createQuickInk(argb)
            repo.setQuickPaper(id, argb)
            QuickBoard.put(context, start.copy(text = text.trim(), checklist = checks.filter { it.text.isNotBlank() }, color = color, ink = id, due = due, labels = labels, link = link, updated = System.currentTimeMillis()))
            onDismiss()
            openNote(id)
        }
    }
    fun save() {
        val item = start.copy(text = text.trim(), checklist = checks.filter { it.text.isNotBlank() }, color = color, due = due, labels = labels, link = link, updated = System.currentTimeMillis())
        scope.launch { if (empty) { if (!isNew) QuickBoard.remove(context, start.id) } else QuickBoard.put(context, item); onDismiss() }
    }
    // Phones: a page of its own; wide screens: a centred dialog (BadNotes' quick composer).
    val body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BnIconButton(Lucide.X, "Close", onDismiss, size = 32.dp, iconSize = 18.dp)
                Text(if (isNew) "New quick note" else "Edit quick note", Modifier.weight(1f).padding(start = 8.dp), style = BnType.title.copy(color = c.text))
                if (!isNew) BnIconButton(Lucide.Trash2, "Delete", { scope.launch { QuickBoard.remove(context, start.id); onDismiss() } }, size = 32.dp, iconSize = 18.dp, tint = c.danger)
            }
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier.fillMaxWidth().then(if (phone) Modifier.weight(1f) else Modifier.heightIn(min = 220.dp, max = 420.dp))
                    .clip(RoundedCornerShape(12.dp)).background(QuickBoard.colors[color])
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
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(c.sunkenSoft).clickable { draw() }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Lucide.PenTool, null, Modifier.size(16.dp), tint = c.text2)
                    Spacer(Modifier.width(6.dp))
                    Text(if (start.ink == null) "Draw" else "Edit drawing", style = BnType.body.copy(color = c.text2, fontWeight = FontWeight.Medium))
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
            Spacer(Modifier.height(10.dp))
            // Remind, labels and a linked notebook.
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ComposerChip(Lucide.AlarmClock, due?.let { "Due ${dueLabel(it)}" } ?: "Remind", due != null) { panel = 1 }
                ComposerChip(Lucide.Tag, if (labels.isEmpty()) "Label" else labels.joinToString(" ") { "#$it" }, labels.isNotEmpty()) { panel = 2 }
                ComposerChip(Lucide.Link, if (link == null) "Link a notebook" else (linkTitle ?: "Notebook"), link != null) { panel = 3 }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                BnButton("Cancel", onDismiss)
                BnButton(if (isNew) "Pin" else "Save", if (isNew && empty) null else ({ save() }), kind = BnButtonKind.Primary)
            }
    }
    if (phone) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Column(
                Modifier.fillMaxSize().background(c.surface).statusBarsPadding().navigationBarsPadding().imePadding().padding(16.dp),
                content = body,
            )
        }
    } else {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            BnPopoverCard(Modifier.padding(16.dp).width(460.dp), padding = PaddingValues(20.dp), content = body)
        }
    }
    when (panel) {
        1 -> QuickRemindDialog(due, { due = it }) { panel = 0 }
        2 -> QuickLabelDialog(labels, boardLabels(QuickBoard.items.collectAsState().value), { labels = it }) { panel = 0 }
        3 -> QuickLinkDialog(link, { link = it }) { panel = 0 }
    }
}

/** A small rounded button under the composer's paper: what it sets, and its value when set. */
@Composable
private fun ComposerChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, set: Boolean, onClick: () -> Unit) {
    val c = BnTheme.colors
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(if (set) c.accentTint else c.sunkenSoft).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = if (set) c.accent else c.text2)
        Spacer(Modifier.width(6.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = if (set) c.accentStrong else c.text2, fontWeight = FontWeight.Medium))
    }
}
