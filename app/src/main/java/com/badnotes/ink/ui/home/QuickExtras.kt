package com.badnotes.ink.ui.home

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnChip
import com.badnotes.ink.ui.components.BnMenuRow
import com.badnotes.ink.ui.components.BnPopoverCard
import com.badnotes.ink.ui.components.BnSlider
import com.badnotes.ink.ui.components.BnTextField
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min

// ---------------------------------------------------------------- chips on a card

/** A linked notebook's title, read from its meta.json off the UI thread; null while unknown or gone. */
@Composable
fun linkedTitle(noteId: String?): String? {
    val context = LocalContext.current
    val title by produceState<String?>(null, noteId) {
        value = if (noteId == null) null else withContext(Dispatchers.IO) {
            runCatching { JSONObject(File(File(File(context.filesDir, "notes"), noteId), "meta.json").readText()).optString("title") }.getOrNull()
        }
    }
    return title
}

/** Due date, labels and the linked notebook, small along the bottom of a pinned card. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickChips(item: BoardItem, font: TextUnit, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    val open = LocalOpenNote.current
    val linkTitle = linkedTitle(item.link)
    if (item.due == null && item.labels.isEmpty() && item.link == null) return
    @Composable
    fun chip(text: String, bg: Color = Color(0x14000000), fg: Color = Color(0xFF55555C), onTap: (() -> Unit)? = null) {
        Text(
            text, maxLines = 1,
            modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(bg)
                .then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
                .padding(horizontal = 6.dp, vertical = 1.dp),
            style = BnType.micro.copy(fontSize = font, fontWeight = FontWeight.SemiBold, color = fg),
        )
    }
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        item.due?.let { d -> chip("Due ${dueLabel(d)}", bg = if (item.dueNow) c.danger else Color(0x14000000), fg = if (item.dueNow) Color.White else Color(0xFF55555C)) }
        for (l in item.labels) chip("#$l")
        item.link?.let { id -> chip("↗ ${linkTitle ?: "Notebook"}", onTap = { open(id) }) }
    }
}

// ---------------------------------------------------------------- remind

private fun at(daysAhead: Int, hour: Int): Long = Calendar.getInstance().apply {
    add(Calendar.DAY_OF_YEAR, daysAhead)
    set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** Later today: 18:00, or three hours from now when it's already late in the day. */
private fun laterToday(): Long {
    val six = at(0, 18)
    return if (System.currentTimeMillis() < six - 60 * 60 * 1000L) six else {
        Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 3); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
    }
}

/** The system's date picker, then its time picker; [onPicked] gets the moment chosen. */
fun pickDateTime(context: Context, start: Long?, onPicked: (Long) -> Unit) {
    val cal = Calendar.getInstance().apply {
        if (start != null) timeInMillis = start else { add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0) }
    }
    android.app.DatePickerDialog(context, { _, y, m, d ->
        android.app.TimePickerDialog(context, { _, h, min ->
            cal.set(y, m, d, h, min, 0)
            onPicked(cal.timeInMillis)
        }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
}

/** Remind: later today, tomorrow, next week, a date and time of your own, or none. */
@Composable
fun QuickRemindDialog(current: Long?, onPick: (Long?) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    Dialog(onDismissRequest = onDismiss) {
        BnPopoverCard(Modifier.width(300.dp), padding = PaddingValues(8.dp)) {
            Text("Remind", Modifier.padding(start = 10.dp, top = 6.dp, bottom = 6.dp), style = BnType.section.copy(color = c.text))
            if (current != null) Text("Due ${dueLabel(current)}", Modifier.padding(start = 10.dp, bottom = 6.dp), style = BnType.caption.copy(color = c.muted))
            BnMenuRow("Later today", { onPick(laterToday()); onDismiss() }, icon = Lucide.Clock, trailingText = dueLabel(laterToday()).substringAfter(' '))
            BnMenuRow("Tomorrow", { onPick(at(1, 9)); onDismiss() }, icon = Lucide.Sun, trailingText = "9:00")
            BnMenuRow("Next week", { onPick(at(7, 9)); onDismiss() }, icon = Lucide.CalendarClock, trailingText = dueLabel(at(7, 9)).substringBeforeLast(' '))
            BnMenuRow("Pick a date and time…", { onDismiss(); pickDateTime(context, current) { onPick(it) } }, icon = Lucide.AlarmClock)
            if (current != null) BnMenuRow("No reminder", { onPick(null); onDismiss() }, icon = Lucide.X, destructive = true)
        }
    }
}

// ---------------------------------------------------------------- labels

/** Labels: the board's labels to tick, and a new one to add. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickLabelDialog(current: List<String>, all: List<String>, onDone: (List<String>) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val chosen = remember { mutableStateListOf<String>().apply { addAll(current) } }
    val known = remember { mutableStateListOf<String>().apply { addAll((all + current).distinct()) } }
    var fresh by remember { mutableStateOf("") }
    fun add() {
        val l = fresh.trim().removePrefix("#").trim()
        if (l.isEmpty()) return
        if (l !in known) known += l
        if (l !in chosen) chosen += l
        fresh = ""
    }
    Dialog(onDismissRequest = onDismiss) {
        BnPopoverCard(Modifier.width(340.dp), padding = PaddingValues(18.dp)) {
            Text("Labels", style = BnType.title.copy(color = c.text))
            Spacer(Modifier.height(12.dp))
            if (known.isEmpty()) Text("No labels yet. Add one below.", style = BnType.caption.copy(color = c.muted))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (l in known) {
                    val on = l in chosen
                    BnChip("#$l", selected = on, onTap = { if (on) chosen.remove(l) else chosen.add(l) })
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BnTextField(fresh, { fresh = it }, Modifier.weight(1f), hint = "New label", onSubmit = { add() })
                Spacer(Modifier.width(8.dp))
                BnButton("Add", if (fresh.isBlank()) null else ({ add() }))
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                BnButton("Cancel", onDismiss)
                BnButton("Done", { add(); onDone(chosen.toList()); onDismiss() }, kind = BnButtonKind.Primary)
            }
        }
    }
}

// ---------------------------------------------------------------- link

/** Link to a notebook: the notebooks and whiteboards, searchable; or no link. */
@Composable
fun QuickLinkDialog(current: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    val notes by produceState<List<com.badnotes.ink.data.NoteInfo>>(emptyList()) {
        value = runCatching { com.badnotes.ink.data.NoteRepository(context).list() }.getOrDefault(emptyList())
    }
    Dialog(onDismissRequest = onDismiss) {
        BnPopoverCard(Modifier.width(360.dp), padding = PaddingValues(14.dp)) {
            Text("Link to a notebook", Modifier.padding(start = 4.dp), style = BnType.title.copy(color = c.text))
            Spacer(Modifier.height(10.dp))
            BnTextField(query, { query = it }, Modifier.fillMaxWidth(), hint = "Search notebooks")
            Spacer(Modifier.height(8.dp))
            val q = query.trim().lowercase()
            val shown = notes.filter { q.isEmpty() || it.title.lowercase().contains(q) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
                items(shown, key = { it.id }) { n ->
                    BnMenuRow(
                        n.title.ifBlank { "Untitled" }, { onPick(n.id); onDismiss() },
                        icon = if (n.board) Lucide.PenTool else Lucide.Notebook, selected = n.id == current,
                    )
                }
            }
            if (shown.isEmpty()) Text("No notebooks", Modifier.padding(8.dp), style = BnType.caption.copy(color = c.muted))
            if (current != null) BnMenuRow("Remove link", { onPick(null); onDismiss() }, icon = Lucide.X, destructive = true)
        }
    }
}

// ---------------------------------------------------------------- photo frame and crop

/** An oval filling its box: a photo in a round frame. */
val OvalShape: Shape = GenericShape { size, _ -> addOval(Rect(0f, 0f, size.width, size.height)) }

/** A pinned photo's frame: square, rounded (with how round) or circle. */
fun photoShape(item: BoardItem, sidePx: Float, density: Float): Shape = when (item.shape) {
    0 -> RectangleShape
    2 -> OvalShape
    else -> RoundedCornerShape((item.corners * sidePx / 2f / density).dp)
}

/** Frame: square, rounded or circle, and how round. */
@Composable
fun QuickFrameDialog(item: BoardItem, onChange: (BoardItem) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    var shape by remember { mutableIntStateOf(item.shape) }
    var corners by remember { mutableFloatStateOf(item.corners) }
    Dialog(onDismissRequest = onDismiss) {
        BnPopoverCard(Modifier.width(320.dp), padding = PaddingValues(18.dp)) {
            Text("Frame", style = BnType.title.copy(color = c.text))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("Square", "Rounded", "Circle").forEachIndexed { i, name ->
                    val s: Shape = when (i) { 0 -> RectangleShape; 2 -> OvalShape; else -> RoundedCornerShape(12.dp) }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable {
                        shape = i
                        onChange(item.copy(shape = i, corners = corners))
                    }) {
                        Box(
                            Modifier.size(64.dp, 52.dp).clip(s).background(c.sunkenSoft)
                                .border(if (i == shape) 2.dp else 1.dp, if (i == shape) c.accent else c.hairline, s),
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(name, style = BnType.micro.copy(color = if (i == shape) c.accent else c.muted))
                    }
                }
            }
            if (shape == 1) {
                Spacer(Modifier.height(14.dp))
                BnSlider(
                    corners, { corners = it }, Modifier.fillMaxWidth(), label = "Corners", valueLabel = "${(corners * 100).toInt()}%",
                    range = 0.02f..1f, onChangeEnd = { onChange(item.copy(shape = 1, corners = it)) },
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { BnButton("Done", onDismiss, kind = BnButtonKind.Primary) }
        }
    }
}

/** A photo's pixel size, read from its file without decoding it. */
private fun photoSize(file: File): Size? = runCatching {
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(file.path, o)
    if (o.outWidth > 0 && o.outHeight > 0) Size(o.outWidth.toFloat(), o.outHeight.toFloat()) else null
}.getOrNull()

private enum class CropGrab { TL, TR, BL, BR, MOVE }

/**
 * The photo with a frame to crop it by its corners (BadNotes `showPhotoCrop`); Done keeps it. The
 * whole photo stays, so it can be cropped again. [onDone] gets the part kept (fractions) and the
 * photo's full aspect.
 */
@Composable
fun QuickCropScreen(item: BoardItem, onDone: (Rect, Float) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val file = remember(item.photo) { File(context.filesDir, item.photo!!) }
    val px by produceState<Size?>(null, file) { value = withContext(Dispatchers.IO) { photoSize(file) } }
    var crop by remember { mutableStateOf(item.crop) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color(0xFF111113))) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Cancel", Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(10.dp), style = BnType.body.copy(color = Color.White))
                Text("Crop", Modifier.weight(1f), style = BnType.section.copy(color = Color.White), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Text("Reset", Modifier.clip(RoundedCornerShape(8.dp)).clickable { crop = BoardItem.FULL_CROP }.padding(10.dp), style = BnType.body.copy(color = Color.White.copy(alpha = 0.8f)))
                Spacer(Modifier.width(6.dp))
                Text(
                    "Done",
                    Modifier.clip(RoundedCornerShape(8.dp)).background(BnTheme.colors.accent).clickable {
                        val s = px
                        onDone(crop, if (s != null) s.width / s.height else item.aspect)
                    }.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = BnType.body.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                )
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(24.dp).navigationBarsPadding(), contentAlignment = Alignment.Center) {
                val s = px ?: return@BoxWithConstraints
                val boxW = constraints.maxWidth.toFloat()
                val boxH = constraints.maxHeight.toFloat()
                val k = min(boxW / s.width, boxH / s.height)
                val iw = s.width * k
                val ih = s.height * k
                Box(Modifier.size((iw / density).dp, (ih / density).dp)) {
                    coil3.compose.AsyncImage(
                        model = coil3.request.ImageRequest.Builder(context).data(file).size(1600).build(),
                        contentDescription = "Photo", contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Canvas(
                        Modifier.fillMaxSize().pointerInput(iw, ih) {
                            var grab = CropGrab.MOVE
                            detectDragGestures(
                                onDragStart = { p ->
                                    val r = Rect(crop.left * iw, crop.top * ih, crop.right * iw, crop.bottom * ih)
                                    val reach = 36f * density
                                    grab = listOf(
                                        CropGrab.TL to r.topLeft, CropGrab.TR to r.topRight,
                                        CropGrab.BL to r.bottomLeft, CropGrab.BR to r.bottomRight,
                                    ).minBy { (it.second - p).getDistance() }.let { (g, at) -> if ((at - p).getDistance() < reach) g else CropGrab.MOVE }
                                },
                                onDrag = { change, d ->
                                    change.consume()
                                    val dx = d.x / iw
                                    val dy = d.y / ih
                                    val minW = 0.08f
                                    val cr = crop
                                    crop = when (grab) {
                                        CropGrab.TL -> Rect((cr.left + dx).coerceIn(0f, cr.right - minW), (cr.top + dy).coerceIn(0f, cr.bottom - minW), cr.right, cr.bottom)
                                        CropGrab.TR -> Rect(cr.left, (cr.top + dy).coerceIn(0f, cr.bottom - minW), (cr.right + dx).coerceIn(cr.left + minW, 1f), cr.bottom)
                                        CropGrab.BL -> Rect((cr.left + dx).coerceIn(0f, cr.right - minW), cr.top, cr.right, (cr.bottom + dy).coerceIn(cr.top + minW, 1f))
                                        CropGrab.BR -> Rect(cr.left, cr.top, (cr.right + dx).coerceIn(cr.left + minW, 1f), (cr.bottom + dy).coerceIn(cr.top + minW, 1f))
                                        CropGrab.MOVE -> {
                                            val mx = dx.coerceIn(-cr.left, 1f - cr.right)
                                            val my = dy.coerceIn(-cr.top, 1f - cr.bottom)
                                            Rect(cr.left + mx, cr.top + my, cr.right + mx, cr.bottom + my)
                                        }
                                    }
                                },
                            )
                        },
                    ) {
                        val r = Rect(crop.left * size.width, crop.top * size.height, crop.right * size.width, crop.bottom * size.height)
                        // The part cut away, shaded.
                        val hole = Path().apply { addRect(r) }
                        clipPath(hole, ClipOp.Difference) { drawRect(Color(0x99000000)) }
                        drawRect(Color.White, r.topLeft, r.size, style = Stroke(1.5f * density))
                        // Thirds.
                        for (i in 1..2) {
                            val x = r.left + r.width * i / 3
                            val y = r.top + r.height * i / 3
                            drawLine(Color(0x66FFFFFF), Offset(x, r.top), Offset(x, r.bottom), density)
                            drawLine(Color(0x66FFFFFF), Offset(r.left, y), Offset(r.right, y), density)
                        }
                        val len = 18f * density
                        val w = 3.5f * density
                        for ((p, sx, sy) in listOf(Triple(r.topLeft, 1f, 1f), Triple(r.topRight, -1f, 1f), Triple(r.bottomLeft, 1f, -1f), Triple(r.bottomRight, -1f, -1f))) {
                            drawLine(Color.White, p, p + Offset(len * sx, 0f), w)
                            drawLine(Color.White, p, p + Offset(0f, len * sy), w)
                        }
                    }
                }
            }
        }
    }
}

/** The part [crop] of a photo shown in a box: the whole photo laid out bigger, shifted, clipped by the caller. */
@Composable
fun CroppedPhoto(file: File, crop: Rect, decodePx: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    BoxWithConstraints(modifier) {
        val fullW: Dp = maxWidth / crop.width
        val fullH: Dp = maxHeight / crop.height
        coil3.compose.AsyncImage(
            model = coil3.request.ImageRequest.Builder(context).data(file).size((decodePx / crop.width).toInt().coerceAtMost(2048)).build(),
            contentDescription = "Pinned photo", contentScale = androidx.compose.ui.layout.ContentScale.FillBounds,
            modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(x = -fullW * crop.left, y = -fullH * crop.top).size(fullW, fullH),
        )
    }
}

// ---------------------------------------------------------------- mini-map

/**
 * A small map of the whole board in a corner (BadNotes `_MiniMap`): the notes as coloured boxes
 * and what's on the screen as a frame. Tap or drag on it to go there. Sizes in board px.
 */
@Composable
fun BoardMiniMap(
    items: List<BoardItem>, scale: Float, boardW: Float, boardH: Float, viewW: Float, viewH: Float,
    zoom: Float, pan: Offset, onPan: (Offset) -> Unit, modifier: Modifier = Modifier,
) {
    val c = BnTheme.colors
    val density = LocalDensity.current.density
    val mapW = 132f * density
    val mapH = min(mapW * boardH / boardW, 170f * density)
    val k = min(mapW / boardW, mapH / boardH)
    fun goTo(p: Offset) {
        // [p] on the map → that board point in the middle of the screen.
        val board = Offset(p.x / k, p.y / k)
        onPan(Offset(viewW / 2f, viewH / 2f) - board * zoom)
    }
    Canvas(
        modifier.size((mapW / density).dp, (mapH / density).dp)
            .clip(RoundedCornerShape(10.dp)).background(c.surface.copy(alpha = 0.92f)).border(1.dp, c.hairline, RoundedCornerShape(10.dp))
            .pointerInput(k, zoom) { detectTapGestures { goTo(it) } }
            .pointerInput(k, zoom) { detectDragGestures { change, _ -> change.consume(); goTo(change.position) } },
    ) {
        for (i in items) {
            val b = i.box ?: continue
            drawRect(
                if (i.isPhoto) Color(0xFFB8BCC4) else i.paper.let { p -> if (p == Color.White) Color(0xFFE4E4E8) else p },
                Offset(b.left * scale * k, b.top * scale * k), Size(max(2f, b.width * scale * k), max(2f, b.height * scale * k)),
            )
        }
        // What's on the screen.
        val l = -pan.x / zoom * k
        val t = -pan.y / zoom * k
        val w = viewW / zoom * k
        val h = viewH / zoom * k
        drawRect(c.accent, Offset(l, t), Size(w, h), style = Stroke(1.5f * density))
        drawRect(c.accent.copy(alpha = 0.08f), Offset(l, t), Size(w, h))
    }
}
