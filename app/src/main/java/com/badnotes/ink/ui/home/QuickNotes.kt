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
import com.badnotes.ink.ui.components.bnAnchor
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.draw.shadow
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

    /**
     * The board's look (BadNotes `stows.boardPattern`, `boardColor`, `boardPhotoFade`): pattern 0
     * none, 1 dots, 2 grid, 3 cork, 4 the user's photo; the colour 0 is none (the pattern on the
     * desk); kept on this device.
     */
    private val _pattern = MutableStateFlow(1)
    val pattern: StateFlow<Int> = _pattern
    private val _boardColor = MutableStateFlow(0)
    val boardColor: StateFlow<Int> = _boardColor
    private val _photoFade = MutableStateFlow(0.3f)
    val photoFade: StateFlow<Float> = _photoFade
    /** Bumped when the background photo changes, to show the new one. */
    private val _backgroundVersion = MutableStateFlow(0)
    val backgroundVersion: StateFlow<Int> = _backgroundVersion
    val boardColors = listOf(0xFFF3EEE4, 0xFFFFFFFF, 0xFFE9F1FB, 0xFFE2F3EC, 0xFFEEEAFC, 0xFFFDE7E1, 0xFF2B2B30).map { it.toInt() }
    private fun prefs(c: Context) = c.getSharedPreferences("quick_board", Context.MODE_PRIVATE)
    private var lookLoaded = false
    fun loadLook(c: Context) {
        if (lookLoaded) return
        lookLoaded = true
        _pattern.value = prefs(c).getInt("pattern", 1)
        // the old default (a beige board) is now no colour, as in BadNotes
        _boardColor.value = prefs(c).getInt("color2", 0)
        _photoFade.value = prefs(c).getFloat("fade", 0.3f)
    }
    fun setLook(c: Context, pattern: Int = _pattern.value, color: Int = _boardColor.value, fade: Float = _photoFade.value) {
        _pattern.value = pattern
        _boardColor.value = color
        _photoFade.value = fade
        prefs(c).edit().putInt("pattern", pattern).putInt("color2", color).putFloat("fade", fade).apply()
    }

    /** The board's own photo, behind the notes. */
    fun backgroundFile(c: Context) = File(c.filesDir, "quick_board/background.jpg")

    /** Makes the picture at [uri] the board's background (at most 2400 px across); false if it isn't one. */
    suspend fun setBackgroundPhoto(c: Context, uri: android.net.Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val src = c.contentResolver.openInputStream(uri)!!.use { android.graphics.BitmapFactory.decodeStream(it) }!!
            val k = minOf(1f, 2400f / maxOf(src.width, src.height))
            val bmp = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(src, (src.width * k).toInt(), (src.height * k).toInt(), true) else src
            val f = backgroundFile(c).apply { parentFile?.mkdirs() }
            f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
            true
        }.getOrDefault(false).also { if (it) _backgroundVersion.value++ }
    }

    /** Takes [ids] off the board, keeping their photos and handwriting for [restore] (or [forget]). */
    suspend fun take(c: Context, ids: Set<String>) {
        load(c)
        save(c, _items.value.filter { it.id !in ids })
    }

    /** How many are due by the end of today. */
    fun dueToday(items: List<BoardItem>): Int {
        val end = startOfTomorrow()
        return items.count { (it.due ?: Long.MAX_VALUE) < end }
    }

    /** The lowest z on the board. */
    val bottomZ: Int get() = _items.value.minOfOrNull { it.z } ?: 0

    /** Pins [bmp] (a photo just taken) first on the board. */
    suspend fun pinBitmap(c: Context, bmp: android.graphics.Bitmap) {
        load(c)
        val item = newItem()
        val rel = "quick_board/${item.id}.jpg"
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(c.filesDir, rel).apply { parentFile?.mkdirs() }
                f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
                true
            }.getOrDefault(false)
        }
        if (ok) save(c, listOf(item.copy(photo = rel, aspect = bmp.width.toFloat() / bmp.height)) + _items.value)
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

/**
 * What the quick notes have open over the home screen: a note being written, a note or photo
 * shown big, the board full screen, its menu and its background.
 */
@androidx.compose.runtime.Stable
class QuickUi {
    var editing by mutableStateOf<BoardItem?>(null)
    var focus by mutableStateOf<String?>(null)
    var photo by mutableStateOf<String?>(null)
    var full by mutableStateOf(false)
    var menu by mutableStateOf(false)
    var background by mutableStateOf(false)
    /** The ⋯ button: the menu and the background popover hang from it. */
    val anchor = com.badnotes.ink.ui.components.BnAnchor()

    fun open(item: BoardItem) { if (item.isPhoto) photo = item.id else focus = item.id }
    fun compose() { editing = QuickBoard.newItem() }
}

/** Everything [ui] has open. */
@Composable
fun QuickUiHost(ui: QuickUi, inFull: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by QuickBoard.items.collectAsState()
    ui.editing?.let { e -> QuickNoteDialog(e, isNew = items.none { it.id == e.id }) { ui.editing = null } }
    ui.focus?.let { id -> QuickFocus(id, onEdit = { ui.editing = it }) { ui.focus = null } }
    ui.photo?.let { id -> QuickPhotoDialog(id) { ui.photo = null } }
    if (ui.full && !inFull) PinBoardFull { ui.full = false }
    com.badnotes.ink.ui.components.BnAppleMenu(
        ui.menu, ui.anchor.rect,
        buildList {
            add(com.badnotes.ink.ui.components.BnMenuItem("Tidy up", Lucide.LayoutGrid) { tidyWithUndo(context, scope) })
            if (QuickBoard.untidy != null) add(com.badnotes.ink.ui.components.BnMenuItem("Undo tidy up", Lucide.Undo2) { scope.launch { QuickBoard.undoTidy(context) } })
            add(com.badnotes.ink.ui.components.BnMenuItem("Background…", Lucide.Image) { ui.background = true })
            if (items.isNotEmpty()) add(
                com.badnotes.ink.ui.components.BnMenuItem("Unpin everything", Lucide.Trash2, destructive = true) {
                    val all = items
                    unpinWithUndo(context, scope, all, "Unpinned ${all.size} ${if (all.size == 1) "item" else "items"}")
                },
            )
        },
        onDismiss = { ui.menu = false },
    )
    BoardBackgroundPopover(ui.background, ui.anchor) { ui.background = false }
    QuickBannerHost()
}

/** Tidies the board, with a moment to undo it. */
@Suppress("UNUSED_PARAMETER")
fun tidyWithUndo(c: Context, unused: kotlinx.coroutines.CoroutineScope) {
    val scope = QuickBanner.scope
    val context = c.applicationContext
    scope.launch { QuickBoard.tidy(context) }
    QuickBanner.state.show("Tidied up", actionLabel = "Undo", onAction = { scope.launch { QuickBoard.undoTidy(context) } })
}

/** A small square button in the board's header: white, a hairline, r10 (BadNotes `_HeaderButton`). */
@Composable
private fun HeaderButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier.size(34.dp).clip(shape).background(c.surface).border(1.dp, c.hairline, shape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, Modifier.size(16.dp), tint = c.text2) }
}

/** "+ Note": a new quick note (BadNotes `_AddNoteButton`). */
@Composable
private fun AddNoteButton(onClick: () -> Unit) {
    val c = BnTheme.colors
    Row(
        Modifier.height(34.dp).clip(RoundedCornerShape(10.dp)).background(c.accent).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.Plus, "New quick note", Modifier.size(15.dp), tint = Color.White)
        Spacer(Modifier.width(6.dp))
        Text("Note", style = BnType.body.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
    }
}

/** The card's header: title and count, full screen, ⋯ (not on the strip), + Note. */
@Composable
private fun QuickHeader(ui: QuickUi, count: Int, strip: Boolean) {
    val c = BnTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Quick notes", style = BnType.section.copy(color = c.text))
            if (count > 0) Text("$count pinned", style = BnType.micro.copy(color = c.muted))
        }
        HeaderButton(QuickIcons.Expand, "Open the board full screen") { ui.full = true }
        Spacer(Modifier.width(6.dp))
        if (!strip) {
            HeaderButton(Lucide.Ellipsis, "Board", Modifier.bnAnchor(ui.anchor)) { ui.menu = true }
            Spacer(Modifier.width(6.dp))
        }
        AddNoteButton { ui.compose() }
    }
}

/**
 * The quick notes card on the desk (BadNotes `QuickNotesCard`, design M_Home): [height] tall
 * (500 on the desk), the header, then the board with every note where it was put.
 */
@Composable
fun QuickNotesCard(modifier: Modifier = Modifier, height: androidx.compose.ui.unit.Dp = 500.dp) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val items by QuickBoard.items.collectAsState()
    LaunchedEffect(Unit) { QuickBoard.load(context) }
    val ui = remember { QuickUi() }
    com.badnotes.ink.ui.components.BnCard(modifier.height(height), padding = PaddingValues(16.dp)) {
        QuickHeader(ui, items.size, strip = false)
        Spacer(Modifier.height(12.dp))
        // the notes and photos pinned anywhere, any size and angle
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(14.dp))) {
            PinBoard(items, Modifier.fillMaxSize(), minHeight = height - 80.dp, onOpen = { ui.open(it) })
            if (items.isEmpty()) Text(
                "Pin anything here for quick access", Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
                style = BnType.caption.copy(color = c.muted),
            )
        }
    }
    QuickUiHost(ui)
}

/**
 * The quick notes as a strip across the desk on narrower screens (BadNotes `QuickNotesCard(strip:
 * true)`, design M_Portrait): the header, then the notes in a row. Phones get smaller notes and
 * no empty box when nothing is pinned.
 */
@Composable
fun QuickNotesStrip() {
    val c = BnTheme.colors
    val context = LocalContext.current
    val items by QuickBoard.items.collectAsState()
    LaunchedEffect(Unit) { QuickBoard.load(context) }
    val ui = remember { QuickUi() }
    val phone = LocalConfiguration.current.screenWidthDp < 600
    com.badnotes.ink.ui.components.BnCard(Modifier.fillMaxWidth(), padding = PaddingValues(if (phone) 12.dp else 16.dp)) {
        QuickHeader(ui, items.size, strip = true)
        Spacer(Modifier.height(if (phone) 10.dp else 12.dp))
        Box(Modifier.fillMaxWidth().height(if (phone) (if (items.isEmpty()) 36.dp else 104.dp) else 120.dp)) {
            if (items.isEmpty()) Text("Pin anything here for quick access", Modifier.align(Alignment.Center), style = BnType.caption.copy(color = c.muted))
            else LazyRow(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.id }) { item ->
                    val m = Modifier.width(if (phone) 130.dp else 150.dp).fillMaxSize().clickable { ui.open(item) }
                    if (item.isPhoto) PhotoTile(item, m) else NoteTile(item, m)
                }
            }
        }
    }
    QuickUiHost(ui)
}

@Composable
private fun PhotoTile(item: BoardItem, modifier: Modifier) {
    val context = LocalContext.current
    coil3.compose.AsyncImage(
        model = coil3.request.ImageRequest.Builder(context).data(File(context.filesDir, item.photo!!)).size(320).build(),
        contentDescription = "Pinned photo", contentScale = androidx.compose.ui.layout.ContentScale.Crop,
        modifier = modifier.clip(RoundedCornerShape(10.dp)).background(BnTheme.colors.sunkenSoft),
    )
}

@Composable
private fun NoteTile(item: BoardItem, modifier: Modifier) {
    val lines = (listOfNotNull(item.text.takeIf { it.isNotEmpty() }) + item.checklist.map { "${if (it.done) "☑" else "☐"} ${it.text}" }).joinToString("\n")
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(item.paper)) {
        Box(Modifier.padding(12.dp)) {
            Text(
                lines, maxLines = 4, overflow = TextOverflow.Clip,
                style = TextStyle(fontFamily = handFont(), fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 20.sp, color = Color(0xFF1C1C1E)),
            )
        }
        item.ink?.let { QuickInk(it, Modifier.matchParentSize()) }
    }
}

/** The 48 dp white round button over a big note or photo (BadNotes `_RoundButton`). */
@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(48.dp).shadow(2.dp, CircleShape).clip(CircleShape).background(Color.White).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, Modifier.size(22.dp), tint = Color(0xFF1C1C1E)) }
}

/**
 * A quick note, big (BadNotes `_BigNote`, design N12): turned a little on a dark scrim; tick its
 * list, change its colour, edit or unpin it.
 */
@Composable
fun QuickFocus(id: String, onEdit: (BoardItem) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by QuickBoard.items.collectAsState()
    val item = items.firstOrNull { it.id == id }
    if (item == null) { LaunchedEffect(Unit) { onDismiss() }; return }
    val hand = handFont()
    val ink = Color(0xFF1C1C1E)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        androidx.compose.foundation.layout.BoxWithConstraints(
            Modifier.fillMaxSize().background(Color(0x8C16161A))
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onDismiss),
        ) {
            val side = minOf(480.dp, minOf(maxWidth - 48.dp, maxHeight - 220.dp))
            var zoom by remember { mutableStateOf(1f) }
            Box(Modifier.align(Alignment.Center).padding(bottom = 120.dp)) {
                Box(
                    Modifier
                        .graphicsLayer { rotationZ = -2f; scaleX = zoom; scaleY = zoom }
                        .pointerInput(Unit) { detectTransformGestures { _, _, z, _ -> zoom = (zoom * z).coerceIn(1f, 4f) } }
                        .size(side, side * 0.94f)
                        .shadow(16.dp, RectangleShape, ambientColor = Color(0x40000000), spotColor = Color(0x40000000))
                        .background(item.paper)
                        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {},
                ) {
                    Column(Modifier.fillMaxSize().padding(start = side * 0.1f, top = side * 0.18f, end = 30.dp, bottom = 24.dp)) {
                        Text("Pinned ${shortDate(item.created)}", style = BnType.caption.copy(color = Color(0xFF3C3C43), fontWeight = FontWeight.Medium))
                        Spacer(Modifier.height(16.dp))
                        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                            if (item.text.isNotEmpty()) Text(
                                item.text,
                                style = TextStyle(fontFamily = hand, fontSize = 46.sp, fontWeight = FontWeight.Bold, lineHeight = 48.sp, color = ink),
                            )
                            Spacer(Modifier.height(16.dp))
                            item.checklist.forEachIndexed { i, ch ->
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        scope.launch { QuickBoard.update(context, item.copy(checklist = item.checklist.toMutableList().also { it[i] = ch.copy(done = !ch.done) })) }
                                    }.padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier.size(26.dp).clip(RoundedCornerShape(5.dp)).background(if (ch.done) ink else Color.Transparent)
                                            .border(2.dp, ink, RoundedCornerShape(5.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) { if (ch.done) Icon(Lucide.Check, null, Modifier.size(16.dp), tint = Color.White) }
                                    Spacer(Modifier.width(14.dp))
                                    Text(
                                        ch.text,
                                        style = TextStyle(
                                            fontFamily = hand, fontSize = 30.sp, fontWeight = FontWeight.Bold,
                                            color = if (ch.done) Color(0xFF8E8E93) else ink,
                                            textDecoration = if (ch.done) TextDecoration.LineThrough else null,
                                        ),
                                    )
                                }
                            }
                        }
                    }
                    item.ink?.let { QuickInk(it, Modifier.matchParentSize()) }
                }
            }
            RoundButton(Lucide.X, "Close", Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 30.dp, end = 36.dp), onDismiss)
            DarkBar(
                Modifier.align(Alignment.BottomCenter).padding(start = 16.dp, end = 16.dp, bottom = 150.dp)
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {},
            ) {
                DarkAction(Lucide.Pencil, "Edit") { onEdit(item); onDismiss() }
                QuickBoard.colors.forEachIndexed { i, paper ->
                    Box(
                        Modifier.padding(horizontal = 3.dp).size(24.dp).clip(CircleShape).background(paper)
                            .border(2.dp, if (i == item.color) Color.White else Color.Transparent, CircleShape)
                            .clickable { scope.launch { QuickBoard.update(context, item.copy(color = i)) } },
                    )
                }
                DarkAction(Lucide.Pin, "Unpin") {
                    onDismiss()
                    unpinWithUndo(context, scope, listOf(item), "Note unpinned")
                }
            }
        }
    }
}

/**
 * A pinned photo, big (BadNotes `_BigPhoto`, design N13) on a near-black scrim, with the others
 * before and after it; share or save it, or delete it.
 */
@Composable
internal fun QuickPhotoDialog(first: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by QuickBoard.items.collectAsState()
    val photos = items.filter { it.isPhoto }
    var shown by remember { mutableStateOf(first) }
    val index = photos.indexOfFirst { it.id == shown }
    if (index < 0) { LaunchedEffect(Unit) { onDismiss() }; return }
    val item = photos[index]
    fun go(by: Int) { shown = photos[((index + by) % photos.size + photos.size) % photos.size].id }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xE6121214))) {
            var zoom by remember(item.id) { mutableStateOf(1f) }
            coil3.compose.AsyncImage(
                model = coil3.request.ImageRequest.Builder(context).data(File(context.filesDir, item.photo!!)).size(2400).build(),
                contentDescription = "Pinned photo", contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(start = 90.dp, top = 80.dp, end = 90.dp, bottom = 140.dp)
                    .graphicsLayer { scaleX = zoom; scaleY = zoom }
                    .pointerInput(item.id) { detectTransformGestures { _, _, z, _ -> zoom = (zoom * z).coerceIn(1f, 5f) } },
            )
            RoundButton(Lucide.X, "Close", Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 30.dp, end = 36.dp), onDismiss)
            if (photos.size > 1) {
                RoundButton(Lucide.ChevronLeft, "Previous", Modifier.align(Alignment.CenterStart).padding(start = 24.dp)) { go(-1) }
                RoundButton(Lucide.ChevronRight, "Next", Modifier.align(Alignment.CenterEnd).padding(end = 24.dp)) { go(1) }
            }
            DarkBar(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 40.dp)) {
                DarkAction(Lucide.Share, "Share / save") {
                    runCatching {
                        val f = File(context.filesDir, item.photo!!)
                        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", f)
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/jpeg")
                            .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(android.content.Intent.createChooser(send, "Quick photo"))
                    }
                }
                DarkAction(Lucide.Trash2, "Delete", danger = true) {
                    if (photos.size == 1) onDismiss() else go(1)
                    unpinWithUndo(context, scope, listOf(item), "Photo unpinned")
                }
            }
        }
    }
}

/** A snapshot of the composer, for undo and redo. */
private data class Draft(val text: String, val checks: List<BoardCheck>, val color: Int)

/**
 * New quick note / Edit quick note (BadNotes `showQuickComposer`): a header with close, undo and
 * redo and Pin; the paper on a grey stage; along the bottom the pens (they open the note's own
 * page in the notebook editor: same pens, same engine), text, a checklist, a photo, and the
 * paper colours. Phones: a page of its own.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun QuickNoteDialog(start: BoardItem, isNew: Boolean, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(start.text) }
    var color by remember { mutableIntStateOf(start.color) }
    val checks = remember { mutableStateListOf<BoardCheck>().apply { addAll(start.checklist) } }
    val phone = LocalConfiguration.current.screenWidthDp < 600
    val hand = handFont()
    val ink = Color(0xFF1C1C1E)
    val empty = text.isBlank() && checks.none { it.text.isNotBlank() } && start.ink == null
    val openNote = LocalOpenNote.current
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }

    // undo / redo: a snapshot after each change (typing: once it pauses)
    val past = remember { mutableStateListOf(Draft(start.text, start.checklist, start.color)) }
    val future = remember { mutableStateListOf<Draft>() }
    fun now() = Draft(text, checks.toList(), color)
    fun record() {
        val d = now()
        if (past.lastOrNull() != d) { past.add(d); future.clear() }
    }
    LaunchedEffect(text) { kotlinx.coroutines.delay(600); record() }
    fun apply(d: Draft) { text = d.text; color = d.color; checks.clear(); checks.addAll(d.checks) }
    fun undo() { record(); if (past.size > 1) { future.add(past.removeAt(past.lastIndex)); apply(past.last()) } }
    fun redo() { if (future.isNotEmpty()) { val d = future.removeAt(future.lastIndex); past.add(d); apply(d) } }

    fun item() = start.copy(text = text.trim(), checklist = checks.filter { it.text.isNotBlank() }, color = color, updated = System.currentTimeMillis())
    /** Write by hand on it: its page opens in the notebook editor (same pens, same engine). */
    fun draw() {
        scope.launch {
            val repo = com.badnotes.ink.data.NoteRepository(context)
            val argb = QuickBoard.colors[color].toArgb()
            val id = start.ink ?: repo.createQuickInk(argb)
            repo.setQuickPaper(id, argb)
            QuickBoard.put(context, item().copy(ink = id))
            onDismiss()
            openNote(id)
        }
    }
    fun save() {
        scope.launch { if (empty) { if (!isNew) QuickBoard.remove(context, start.id) } else QuickBoard.put(context, item()); onDismiss() }
    }
    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { QuickBoard.pinPhoto(context, uri); onDismiss() }
    }
    val takePhoto = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) scope.launch { QuickBoard.pinBitmap(context, bmp); onDismiss() }
    }

    val body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        // header
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            BnIconButton(Lucide.X, "Close", { save() }, size = 40.dp, iconSize = 22.dp, tint = c.text)
            Text(if (isNew) "New quick note" else "Edit quick note", Modifier.weight(1f).padding(start = 8.dp), style = BnType.title.copy(color = c.text))
            BnIconButton(Lucide.Undo2, "Undo", if (past.size > 1 || now() != past.last()) ({ undo() }) else null, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(4.dp))
            BnIconButton(Lucide.Redo2, "Redo", if (future.isNotEmpty()) ({ redo() }) else null, size = 40.dp, iconSize = 20.dp)
            Spacer(Modifier.width(12.dp))
            BnButton(if (isNew) "Pin" else "Done", if (isNew && empty) null else ({ save() }), kind = BnButtonKind.Primary, icon = Lucide.Pin, height = 40.dp)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        // the stage, and the paper on it
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).background(c.sunkenSoft)) {
            val room = maxWidth - 48.dp
            val roomH = maxHeight - 48.dp
            val w = minOf(room, roomH * (840f / 720f))
            Column(
                Modifier.align(Alignment.Center).size(w, w * (720f / 840f)).background(QuickBoard.colors[color])
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { focus.requestFocus() },
            ) {
                Box(Modifier.fillMaxSize()) {
                    start.ink?.let { QuickInk(it, Modifier.matchParentSize()) }
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = w * 0.075f, top = w * 0.07f, end = 24.dp, bottom = 24.dp)) {
                        Box {
                            if (text.isEmpty()) Text("Write something...", style = TextStyle(fontFamily = hand, fontSize = 34.sp, color = ink.copy(alpha = 0.4f)))
                            BasicTextField(
                                text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus),
                                textStyle = TextStyle(fontFamily = hand, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = ink, lineHeight = 36.sp),
                                cursorBrush = SolidColor(ink),
                            )
                        }
                        checks.forEachIndexed { i, ch ->
                            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(24.dp).clip(RoundedCornerShape(5.dp)).background(if (ch.done) ink else Color.Transparent)
                                        .border(2.dp, ink, RoundedCornerShape(5.dp)).clickable { checks[i] = ch.copy(done = !ch.done); record() },
                                    contentAlignment = Alignment.Center,
                                ) { if (ch.done) Icon(Lucide.Check, null, Modifier.size(15.dp), tint = Color.White) }
                                Spacer(Modifier.width(12.dp))
                                BasicTextField(
                                    ch.text, { checks[i] = ch.copy(text = it) }, Modifier.weight(1f), singleLine = true,
                                    textStyle = TextStyle(
                                        fontFamily = hand, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = if (ch.done) ink.copy(alpha = 0.45f) else ink,
                                        textDecoration = if (ch.done) TextDecoration.LineThrough else null,
                                    ),
                                    cursorBrush = SolidColor(ink),
                                )
                                Icon(Lucide.X, "Remove", Modifier.size(18.dp).clickable { checks.removeAt(i); record() }, tint = ink.copy(alpha = 0.45f))
                            }
                        }
                    }
                }
            }
            Text(
                "100%",
                Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 10.dp).clip(RoundedCornerShape(999.dp)).background(c.surface)
                    .border(1.dp, c.hairline, RoundedCornerShape(999.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                style = BnType.caption.copy(color = c.text),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        // the tools and the paper colours
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth().background(c.surface).padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ComposerTool(Lucide.PenTool, "Fountain pen", selected = true) { draw() }
            ComposerTool(Lucide.Pencil, "Pencil") { draw() }
            ComposerTool(Lucide.Highlighter, "Highlighter") { draw() }
            ComposerTool(Lucide.Eraser, "Eraser") { draw() }
            ComposerTool(Lucide.Type, "Text") { focus.requestFocus() }
            ComposerTool(Lucide.ListChecks, "Checklist") { checks.add(BoardCheck("")); record() }
            ComposerTool(Lucide.Camera, "Take a photo") { takePhoto.launch(null) }
            ComposerTool(Lucide.Image, "Photo") {
                pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            Box(Modifier.padding(horizontal = 8.dp).size(1.dp, 34.dp).align(Alignment.CenterVertically).background(c.hairline))
            QuickBoard.colors.forEachIndexed { i, col ->
                Box(Modifier.size(30.dp).align(Alignment.CenterVertically), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).border(if (i == color) 2.5.dp else 0.dp, if (i == color) c.accent else Color.Transparent, CircleShape)
                            .padding(if (i == color) 4.dp else 3.dp).clip(CircleShape).background(col)
                            .border(1.dp, if (col == Color.White) c.hairline else Color.Transparent, CircleShape)
                            .clickable { color = i; record() },
                    )
                }
            }
        }
    }
    if (phone) {
        Dialog(onDismissRequest = { save() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Column(Modifier.fillMaxSize().background(c.surface).statusBarsPadding().navigationBarsPadding().imePadding(), content = body)
        }
    } else {
        Dialog(onDismissRequest = { save() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().imePadding(), contentAlignment = Alignment.Center) {
                val w = minOf(maxWidth - 32.dp, 960.dp)
                val h = minOf(maxHeight - 32.dp, 710.dp)
                Column(
                    Modifier.size(w, h).shadow(24.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)).background(c.surface),
                    content = body,
                )
            }
        }
    }
}

/** A tool in the composer's bar: 42 dp, r12; the chosen one on the accent tint. */
@Composable
private fun ComposerTool(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, selected: Boolean = false, onClick: () -> Unit) {
    val c = BnTheme.colors
    Box(
        Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(if (selected) c.accentTint else Color.Transparent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, Modifier.size(20.dp), tint = c.text) }
}
