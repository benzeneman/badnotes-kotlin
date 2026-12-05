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
import androidx.compose.ui.text.withStyle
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
import androidx.compose.ui.draw.shadow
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
import com.badnotes.ink.ui.components.BnSlider
import com.badnotes.ink.ui.components.BnTextField
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
        com.badnotes.ink.ui.components.BnFrostedCard(Modifier.width(300.dp), padding = PaddingValues(8.dp)) {
            SmallDialogTitle("Remind", Lucide.AlarmClock, Modifier.padding(start = 6.dp, top = 6.dp, bottom = 8.dp))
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
        com.badnotes.ink.ui.components.BnFrostedCard(Modifier.width(340.dp), padding = PaddingValues(18.dp)) {
            SmallDialogTitle("Labels", Lucide.Tag)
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
                BnButton("Add", if (fresh.isBlank()) null else ({ add() }), icon = Lucide.Plus, radius = 999.dp)
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                BnButton("Cancel", onDismiss, radius = 999.dp)
                BnButton("Done", { add(); onDone(chosen.toList()); onDismiss() }, kind = BnButtonKind.Primary, icon = Lucide.Check, radius = 999.dp)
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
        com.badnotes.ink.ui.components.BnFrostedCard(Modifier.width(360.dp), padding = PaddingValues(14.dp)) {
            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                com.badnotes.ink.ui.components.BnIconBadge(Lucide.Link, size = 32.dp)
                Spacer(Modifier.width(10.dp))
                Text("Link to a notebook", style = BnType.title.copy(color = c.text))
            }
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
        com.badnotes.ink.ui.components.BnFrostedCard(Modifier.width(320.dp), padding = PaddingValues(18.dp)) {
            SmallDialogTitle("Frame", Lucide.Square)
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { BnButton("Done", onDismiss, kind = BnButtonKind.Primary, icon = Lucide.Check, radius = 999.dp) }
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
 * on the board's ground and what's on the screen as a frame. Tap or drag on it to go there.
 * Sizes in board px; the map fits 150 × 110 dp, in a 6 dp padded card.
 */
@Composable
fun BoardMiniMap(
    items: List<BoardItem>, scale: Float, boardW: Float, boardH: Float, viewW: Float, viewH: Float,
    zoom: Float, pan: Offset, onPan: (Offset) -> Unit, modifier: Modifier = Modifier,
) {
    val c = BnTheme.colors
    val density = LocalDensity.current.density
    val k = min(150f * density / boardW, 110f * density / boardH)
    val mapW = boardW * k
    val mapH = boardH * k
    fun goTo(p: Offset) {
        // [p] on the map → that board point in the middle of the screen.
        val board = Offset(p.x / k, p.y / k)
        onPan(Offset(viewW / 2f, viewH / 2f) - board * zoom)
    }
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.shadow(8.dp, shape, ambientColor = Color(0x24000000), spotColor = Color(0x24000000))
            .background(c.surface.copy(alpha = 0.92f), shape).border(1.dp, c.hairline, shape).padding(6.dp),
    ) {
        Canvas(
            Modifier.size((mapW / density).dp, (mapH / density).dp)
                .pointerInput(k, zoom) { detectTapGestures { goTo(it) } }
                .pointerInput(k, zoom) { detectDragGestures { change, _ -> change.consume(); goTo(change.position) } },
        ) {
            drawRoundRect(c.sunkenSoft, cornerRadius = androidx.compose.ui.geometry.CornerRadius(4f * density))
            for (i in items) {
                val b = i.box ?: continue
                val at = Offset(b.left * scale * k, b.top * scale * k)
                val sz = Size(max(2f, b.width * scale * k), max(2f, b.height * scale * k))
                drawRect(if (i.isPhoto) Color(0xFFB9BCC4) else i.paper, at, sz)
                drawRect(Color(0x33000000), at, sz, style = Stroke(0.6f * density))
            }
            // What's on the screen.
            val l = max(0f, -pan.x / zoom * k)
            val t = max(0f, -pan.y / zoom * k)
            val r = min(size.width, (-pan.x + viewW) / zoom * k)
            val btm = min(size.height, (-pan.y + viewH) / zoom * k)
            if (r > l && btm > t) drawRect(c.accent, Offset(l, t), Size(r - l, btm - t), style = Stroke(1.5f * density))
        }
    }
}

// ---------------------------------------------------------------- icons Lucide has here but the app set lacks

/** A few more Lucide icons, drawn like [Lucide]'s (1.8 stroke, round caps and joins). */
object QuickIcons {
    private fun icon(name: String, vararg paths: String): androidx.compose.ui.graphics.vector.ImageVector {
        val b = androidx.compose.ui.graphics.vector.ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (d in paths) b.addPath(
            androidx.compose.ui.graphics.vector.PathParser().parsePathString(d).toNodes(),
            stroke = androidx.compose.ui.graphics.SolidColor(Color.Black), strokeLineWidth = 1.8f,
            strokeLineCap = androidx.compose.ui.graphics.StrokeCap.Round, strokeLineJoin = androidx.compose.ui.graphics.StrokeJoin.Round,
        )
        return b.build()
    }

    /** Diagonal arrows out (Material `open_in_full`). */
    val Expand by lazy { icon("Maximize2", "M15 3h6v6", "m21 3-7 7", "m3 21 7-7", "M9 21H3v-6") }
    val BringToFront by lazy {
        icon(
            "BringToFront", "M10 8h4a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2h-4a2 2 0 0 1-2-2v-4a2 2 0 0 1 2-2z",
            "M4 10a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2", "M14 20a2 2 0 0 0 2 2h4a2 2 0 0 0 2-2v-4a2 2 0 0 0-2-2",
        )
    }
    val SendToBack by lazy {
        icon(
            "SendToBack", "M16 14h4a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2h-4a2 2 0 0 1-2-2v-4a2 2 0 0 1 2-2z",
            "M4 2h4a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z", "M7 14v1a2 2 0 0 0 2 2h1", "M14 7h1a2 2 0 0 1 2 2v1",
        )
    }
    /** Material `label_outline`, as a Lucide-style outline. */
    val Label by lazy { icon("Label", "M3 7a2 2 0 0 1 2-2h11l5 7-5 7H5a2 2 0 0 1-2-2z") }
}

// ---------------------------------------------------------------- banner and the dark bar

/** The quick notes' banner (BadNotes `showBanner`): "Note unpinned · Undo" and the like. */
object QuickBanner {
    val state = com.badnotes.ink.ui.components.BnBannerState()
    /** Outlives the screen that unpinned something, so Undo still works once it has closed. */
    val scope = kotlinx.coroutines.MainScope()
}

/** Where [QuickBanner] shows: at the top of the window, over everything under it. */
@Composable
fun QuickBannerHost() {
    if (QuickBanner.state.current == null) return
    // anchored to the window, not to the card it is called from: the same top spot as the home banners
    androidx.compose.ui.window.Popup(
        popupPositionProvider = TopOfWindow,
        properties = androidx.compose.ui.window.PopupProperties(focusable = false, clippingEnabled = false),
    ) {
        Box(Modifier.width(460.dp)) { com.badnotes.ink.ui.components.BnBannerHost(QuickBanner.state) }
    }
}

/** Top centre of the window, whatever the popup's parent is. */
private val TopOfWindow = object : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize,
    ) = androidx.compose.ui.unit.IntOffset((windowSize.width - popupContentSize.width) / 2, 0)
}

/**
 * Takes [items] off the board with a moment to undo it: their photos and handwriting are deleted
 * only once the banner has gone without Undo.
 */
@Suppress("UNUSED_PARAMETER")
fun unpinWithUndo(c: Context, unused: kotlinx.coroutines.CoroutineScope, items: List<BoardItem>, message: String) {
    if (items.isEmpty()) return
    val context = c.applicationContext
    val scope = QuickBanner.scope
    scope.launch { QuickBoard.take(context, items.map { it.id }.toSet()) }
    var undone = false
    QuickBanner.state.show(
        message, actionLabel = "Undo",
        onAction = { undone = true; scope.launch { QuickBoard.restore(context, items) } },
        onGone = { if (!undone) scope.launch { QuickBoard.forget(context, items) } },
    )
}

/** BadNotes' dark pill bar (`_DarkBar`): #1F1F22, a faint white edge. */
@Composable
fun DarkBar(modifier: Modifier = Modifier, horizontal: Dp = 14.dp, vertical: Dp = 10.dp, content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier.shadow(12.dp, shape, ambientColor = Color(0x33000000), spotColor = Color(0x33000000))
            .background(Color(0xFF1F1F22), shape).border(1.dp, Color(0x1AFFFFFF), shape)
            .padding(horizontal = horizontal, vertical = vertical),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** One action on a [DarkBar]: an icon and its label, white (or soft red for [danger]). */
@Composable
fun DarkAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    label: String,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    horizontal: Dp = 12.dp,
    vertical: Dp = 10.dp,
    leading: (@Composable () -> Unit)? = null,
    showLabel: Boolean = true,
    onClick: () -> Unit,
) {
    val color = if (danger) Color(0xFFFF7A6E) else Color.White
    Row(
        modifier.clip(RoundedCornerShape(999.dp)).clickable(onClickLabel = label, onClick = onClick).padding(horizontal = horizontal, vertical = vertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) leading() else if (icon != null) androidx.compose.material3.Icon(icon, if (showLabel) null else label, Modifier.size(16.dp), tint = color)
        if (showLabel) {
            Spacer(Modifier.width(if (vertical < 10.dp) 6.dp else 8.dp))
            Text(label, maxLines = 1, style = BnType.body.copy(color = color, fontWeight = FontWeight.SemiBold))
        }
    }
}

/** A quick note's words as shown on the board and the desk card: the checklist ticked off is struck through. */
fun quickNoteText(item: BoardItem): androidx.compose.ui.text.AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    if (item.text.isNotEmpty()) append(item.text)
    item.checklist.forEach { ch ->
        if (length > 0) append('\n')
        append(if (ch.done) "☑ " else "☐ ")
        if (ch.done) withStyle(androidx.compose.ui.text.SpanStyle(textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough, color = Color(0x991C1C1E))) { append(ch.text) }
        else append(ch.text)
    }
}

