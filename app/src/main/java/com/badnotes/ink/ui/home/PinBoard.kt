package com.badnotes.ink.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import com.badnotes.ink.ui.components.bnAnchor
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.mutableIntStateOf
import com.badnotes.ink.ui.components.BnChip
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnMenuRow
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** The board's sizes, in units of a board [WIDTH] wide (BadNotes `PinBoard`). */
object PinBoardSize {
    const val WIDTH = 1000f

    /** The first free place for a [w]×[h] box on a board holding [taken]. */
    fun freeSpot(w0: Float, h: Float, taken: List<Rect>): Rect {
        val margin = 24f
        val step = 40f
        val w = w0.coerceAtMost(WIDTH - 2 * margin)
        var y = margin
        while (y < 200_000f) {
            var x = margin
            while (x + w <= WIDTH - margin) {
                val spot = Rect(x, y, x + w, y + h)
                if (taken.none { it.inflate(12f).overlaps(spot) }) return spot
                x += step
            }
            y += step
        }
        return Rect(margin, y, margin + w, y + h)
    }

    /** A new item's size on the board. */
    fun sizeOf(item: BoardItem): Size {
        if (!item.isPhoto) return Size(420f, 360f)
        val a = if (item.aspect > 0f) item.aspect else 4f / 3f
        return Size(440f, 440f / a)
    }

    /** Upright when close to it. */
    fun snap(angle: Float): Float {
        val a = atan2(sin(angle), cos(angle))
        return if (abs(a) < 4f * PI.toFloat() / 180f) 0f else a
    }
}

/** Every item with a place (the ones without one get the first free spot), and those just placed. */
private fun withPlaces(items: List<BoardItem>): Pair<List<BoardItem>, List<BoardItem>> {
    val taken = items.mapNotNull { it.box }.toMutableList()
    val placed = ArrayList<BoardItem>()
    val out = items.map { item ->
        if (item.box != null) item else {
            val s = PinBoardSize.sizeOf(item)
            val spot = PinBoardSize.freeSpot(s.width, s.height, taken)
            taken += spot
            item.copy(box = spot).also { placed += it }
        }
    }
    return out to placed
}

private enum class Grab { MOVE, RESIZE, TURN }

/**
 * The quick notes as a cork board (BadNotes `PinBoard`): each note and photo where it was put, at
 * its size and angle. Tap one to open it; hold it to pick it up, then drag, pinch and twist it, or
 * use its corner and turn handles and its bar. [zoomable]: pinch to zoom and pan every way (the
 * full-screen board); otherwise the board scrolls up and down.
 */
@Composable
fun PinBoard(
    items: List<BoardItem>,
    modifier: Modifier = Modifier,
    minHeight: androidx.compose.ui.unit.Dp = 300.dp,
    zoomable: Boolean = false,
    matches: ((BoardItem) -> Boolean)? = null,
    onOpen: (BoardItem) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val (placedItems, newlyPlaced) = remember(items) { withPlaces(items) }
    LaunchedEffect(newlyPlaced) { QuickBoard.updateAll(context, newlyPlaced) }
    var selected by remember { mutableStateOf<String?>(null) }
    var live by remember { mutableStateOf<BoardItem?>(null) }
    val shown = placedItems.map { if (live?.id == it.id) live!! else it }.sortedBy { it.z }
    val picked = selected?.let { id -> shown.firstOrNull { it.id == id } }

    fun commit() {
        val l = live ?: return
        scope.launch {
            QuickBoard.update(context, l.copy(updated = System.currentTimeMillis()))
            if (live?.id == l.id) live = null
        }
    }
    fun change(item: BoardItem) { live = item }
    fun pick(item: BoardItem) {
        commit()
        selected = item.id
        // Picked up: on top of the others.
        if (item.z < QuickBoard.topZ || shown.count { it.z == item.z } > 1) {
            live = item.copy(z = QuickBoard.topZ + 1)
            commit()
        }
    }
    fun drop() { commit(); selected = null }

    val pattern by QuickBoard.pattern.collectAsState()
    val boardColor by QuickBoard.boardColor.collectAsState()
    LaunchedEffect(Unit) { QuickBoard.loadLook(context) }

    BoxWithConstraints(modifier.clipToBounds()) {
        val widthPx = constraints.maxWidth.toFloat()
        val viewH = constraints.maxHeight.toFloat()
        val scale = widthPx / PinBoardSize.WIDTH // board px per unit
        val dpScale = maxWidth.value / PinBoardSize.WIDTH
        val minPx = with(density) { minHeight.toPx() }
        val bottom = shown.maxOfOrNull { it.box!!.bottom + 120f } ?: 0f
        val heightPx = max(minPx, max(bottom * scale, if (zoomable) constraints.maxHeight.toFloat() else 0f))
        val heightDp = with(density) { heightPx.toDp() }

        var zoom by remember { mutableFloatStateOf(1f) }
        var pan by remember { mutableStateOf(Offset.Zero) }

        val shownState = rememberUpdatedState(shown)
        val pickedState = rememberUpdatedState(picked)

        val board: @Composable () -> Unit = {
            Box(
                Modifier.requiredSize(maxWidth, heightDp)
                    // A picked-up item: moved, pinched and turned with the fingers, or by its handles.
                    .pointerInput(scale) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val item = pickedState.value ?: return@awaitEachGesture
                            if (item.box == null) return@awaitEachGesture
                            val handles = handlePoints(item, scale, density.density)
                            val reach = 22f * density.density
                            val grab = when {
                                (down.position - handles.first).getDistance() < reach -> Grab.RESIZE
                                (down.position - handles.second).getDistance() < reach -> Grab.TURN
                                inside(item, scale, down.position) -> Grab.MOVE
                                else -> return@awaitEachGesture
                            }
                            var cur = item
                            var moved = false
                            var travel = Offset.Zero
                            var pointer = down.position
                            while (true) {
                                val ev = awaitPointerEvent()
                                if (ev.changes.none { it.pressed }) break
                                val p = ev.calculatePan()
                                val z = ev.calculateZoom()
                                val r = ev.calculateRotation()
                                if (!moved) {
                                    travel += p
                                    if (travel.getDistance() > viewConfiguration.touchSlop || abs(z - 1f) > 0.02f || abs(r) > 2f) moved = true
                                }
                                pointer = ev.changes.firstOrNull { it.pressed }?.position ?: pointer
                                if (!moved) continue
                                val b = cur.box!!
                                cur = when (grab) {
                                    Grab.MOVE -> {
                                        val c = b.center + p / scale
                                        val nw = (b.width * z).coerceIn(80f, 2000f)
                                        val nh = b.height * nw / b.width
                                        cur.copy(
                                            box = Rect(c.x - nw / 2, c.y - nh / 2, c.x + nw / 2, c.y + nh / 2),
                                            angle = PinBoardSize.snap(cur.angle + r * PI.toFloat() / 180f),
                                        )
                                    }
                                    Grab.RESIZE -> {
                                        // Grows from its top-left corner, along its own turned sides.
                                        val cs = cos(-cur.angle)
                                        val sn = sin(-cur.angle)
                                        val dx = (p.x * cs - p.y * sn) / scale
                                        val dy = (p.x * sn + p.y * cs) / scale
                                        val w = max(80f, b.width + dx)
                                        val h = if (cur.isPhoto) w * b.height / b.width else max(60f, b.height + dy)
                                        cur.copy(box = Rect(b.left, b.top, b.left + w, b.top + h))
                                    }
                                    Grab.TURN -> {
                                        val cc = b.center * scale
                                        val a = atan2(pointer.y - cc.y, pointer.x - cc.x) + PI.toFloat() / 2f
                                        cur.copy(angle = PinBoardSize.snap(a))
                                    }
                                }
                                change(cur)
                                ev.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                            if (moved) commit()
                        }
                    },
            ) {
                // The board's own background: a tap on it puts the picked-up item down.
                BoardBackground(
                    pattern, Color(boardColor),
                    Modifier.fillMaxSize().pointerInput(zoomable) {
                        detectTapGestures(
                            onTap = { drop() },
                            onDoubleTap = if (zoomable) ({ at: Offset ->
                                val nz = if (zoom > 1.5f) 1f else 2f
                                val screen = at * zoom + pan
                                pan = screen - (screen - pan) * (nz / zoom)
                                zoom = nz
                            }) else null,
                        )
                    },
                )
                for (item in shown) key(item.id) {
                    val box = item.box!!
                    val isPicked = item.id == selected
                    val visible = matches?.invoke(item) ?: true
                    val alpha by animateFloatAsState(if (visible) 1f else 0.2f, spring(1f, 500f), label = "pinAlpha")
                    Box(
                        Modifier
                            .offset { IntOffset((box.left * scale).roundToInt(), (box.top * scale).roundToInt()) }
                            .requiredSize(with(density) { (box.width * scale).toDp() }, with(density) { (box.height * scale).toDp() })
                            .graphicsLayer {
                                rotationZ = item.angle * 180f / PI.toFloat()
                                this.alpha = alpha
                                val lift = if (isPicked) 1.02f else 1f
                                scaleX = lift; scaleY = lift
                            }
                            .pointerInput(item.id, isPicked, visible) {
                                if (!visible) return@pointerInput
                                detectTapGestures(
                                    onTap = { onOpen(item) },
                                    onLongPress = if (isPicked) null else ({ _: Offset -> pick(item) }),
                                )
                            },
                    ) { PinnedCard(item, dpScale, scale) }
                }
                // what of the board is on screen (board px): the bar stays inside it
                val viewLeft = if (zoomable) -pan.x / zoom else 0f
                val viewRight = if (zoomable) (widthPx - pan.x) / zoom else widthPx
                if (picked != null) PickedChrome(picked, scale, dpScale, viewLeft, viewRight, onChange = { change(it); commit() }, onUnpin = {
                    selected = null
                    live = null
                    unpinWithUndo(context, scope, listOf(picked), if (picked.isPhoto) "Photo unpinned" else "Note unpinned")
                }, onDone = { drop() })
            }
        }

        if (!zoomable) {
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState(), enabled = picked == null)) { board() }
        } else {
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTransformGestures { centroid, p, z, _ ->
                        val nz = (zoom * z).coerceIn(0.3f, 4f)
                        pan = centroid - (centroid - pan) * (nz / zoom) + p
                        zoom = nz
                    }
                },
            ) {
                Box(
                    Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = zoom; scaleY = zoom
                        translationX = pan.x; translationY = pan.y
                    },
                ) { board() }
                BoardMiniMap(
                    shown, scale, widthPx, heightPx, widthPx, viewH, zoom, pan, onPan = { pan = it },
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp).navigationBarsPadding(),
                )
                ZoomPill(
                    zoom,
                    onOut = { val c = Offset(widthPx / 2, viewH / 2f); val nz = (zoom / 1.25f).coerceAtLeast(0.3f); pan = c - (c - pan) * (nz / zoom); zoom = nz },
                    onIn = { val c = Offset(widthPx / 2, viewH / 2f); val nz = (zoom * 1.25f).coerceAtMost(4f); pan = c - (c - pan) * (nz / zoom); zoom = nz },
                    onActual = { zoom = 1f; pan = Offset.Zero },
                    onFit = {
                        val nz = (viewH / heightPx).coerceIn(0.3f, 1f)
                        zoom = nz
                        pan = Offset((widthPx - widthPx * nz) / 2f, 0f)
                    },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).navigationBarsPadding(),
                )
            }
        }
    }
}

/** Board px: the corner (resize) handle and the turn knob of [item]. */
private fun handlePoints(item: BoardItem, scale: Float, d: Float): Pair<Offset, Offset> {
    val b = item.box!!
    val c = b.center * scale
    val hx = b.width * scale / 2
    val hy = b.height * scale / 2
    fun turned(x: Float, y: Float): Offset {
        val cs = cos(item.angle)
        val sn = sin(item.angle)
        return c + Offset(x * cs - y * sn, x * sn + y * cs)
    }
    return turned(hx + 6f * d, hy + 6f * d) to turned(0f, -hy - 34f * d)
}

/** Whether board px [p] is on [item] (its turned box). */
private fun inside(item: BoardItem, scale: Float, p: Offset): Boolean {
    val b = item.box!!
    val c = b.center * scale
    val v = p - c
    val cs = cos(-item.angle)
    val sn = sin(-item.angle)
    val x = v.x * cs - v.y * sn
    val y = v.x * sn + v.y * cs
    return abs(x) <= b.width * scale / 2 && abs(y) <= b.height * scale / 2
}

/** The picked-up item's handles (drawn; the board handles their touches) and its bar under it. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun PickedChrome(item: BoardItem, scale: Float, dpScale: Float, viewLeft: Float, viewRight: Float, onChange: (BoardItem) -> Unit, onUnpin: () -> Unit, onDone: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val (corner, knob) = handlePoints(item, scale, density.density)
    val b = item.box!!
    val center = b.center * scale
    // Outline of the turned box, and a line up to the knob.
    Canvas(Modifier.fillMaxSize()) {
        val hx = b.width * scale / 2
        val hy = b.height * scale / 2
        val cs = cos(item.angle)
        val sn = sin(item.angle)
        fun t(x: Float, y: Float) = center + Offset(x * cs - y * sn, x * sn + y * cs)
        val pts = listOf(t(-hx, -hy), t(hx, -hy), t(hx, hy), t(-hx, hy))
        val line = 1.5f * density.density
        for (i in 0 until 4) drawLine(c.accent, pts[i], pts[(i + 1) % 4], line)
        drawLine(c.accent, t(0f, -hy), knob, line)
        drawCircle(Color.White, 7f * density.density, corner)
        drawCircle(c.accent, 7f * density.density, corner, style = Stroke(2f * density.density))
        drawCircle(c.accent, 9f * density.density, knob)
        drawCircle(Color.White, 9f * density.density, knob, style = Stroke(2f * density.density))
    }
    // The bar under the item, level.
    val hx = b.width * scale / 2
    val hy = b.height * scale / 2
    val lowest = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f).maxOf { (sx, sy) ->
        center.y + (sx * hx) * sin(item.angle) + (sy * hy) * cos(item.angle)
    }
    var barWidth by remember { mutableFloatStateOf(0f) }
    // The bar with its words, as wide as it wants; when the board on screen has no room for
    // that, the icons only (they say their names to TalkBack). It stays inside the board.
    val margin = 8f * density.density
    val room = (viewRight - viewLeft - 2f * margin).coerceAtLeast(0f)
    var fullWidth by remember(item.id) { mutableFloatStateOf(0f) }
    val compact = fullWidth > room
    // 1 colour, 2 pin style, 3 shape, 4 remind, 5 label, 6 crop, 7 new label
    var panel by remember { mutableIntStateOf(0) }
    val anchors = remember { List(6) { com.badnotes.ink.ui.components.BnAnchor() } }
    val items by QuickBoard.items.collectAsState()
    DarkBar(
        Modifier
            .offset {
                val lo = viewLeft + margin
                val x = (center.x - barWidth / 2).coerceIn(lo, max(lo, viewRight - margin - barWidth))
                IntOffset(x.roundToInt(), (lowest + 14f * density.density).roundToInt())
            }
            .graphicsLayer { alpha = if (fullWidth > 0f) 1f else 0f } // hidden the one frame it is measured
            .onSizeChanged { barWidth = it.width.toFloat() }
            .widthIn(max = with(density) { room.toDp() }.coerceAtMost(760.dp))
            .layout { m, cons ->
                if (!compact) m.maxIntrinsicWidth(cons.maxHeight).toFloat().let { if (it != fullWidth) fullWidth = it }
                val pl = m.measure(cons)
                layout(pl.width, pl.height) { pl.place(0, 0) }
            }
            .horizontalScroll(rememberScrollState()),
        horizontal = 6.dp, vertical = 4.dp,
    ) {
        @Composable
        fun act(icon: ImageVector?, label: String, n: Int, danger: Boolean = false, leading: (@Composable () -> Unit)? = null, onTap: () -> Unit) {
            val m = if (n in 1..5) Modifier.bnAnchor(anchors[n]) else Modifier
            DarkAction(icon, label, m, danger = danger, horizontal = 10.dp, vertical = 9.dp, leading = leading, showLabel = !compact, onClick = onTap)
        }
        if (item.isPhoto) act(Lucide.Crop, "Crop", 0) { panel = 6 }
        else act(null, "Colour", 1, leading = {
            Box(Modifier.size(16.dp).clip(CircleShape).background(item.paper).border(1.5.dp, Color.White, CircleShape))
        }) { panel = 1 }
        act(Lucide.Pin, "Pin style", 2) { panel = 2 }
        act(Lucide.Square, "Shape", 3) { panel = 3 }
        act(Lucide.AlarmClock, "Remind", 4) { panel = 4 }
        act(QuickIcons.Label, "Label", 5) { panel = 5 }
        act(QuickIcons.BringToFront, "Front", 0) { onChange(item.copy(z = QuickBoard.topZ + 1)) }
        act(QuickIcons.SendToBack, "Back", 0) { onChange(item.copy(z = minOf(0, QuickBoard.bottomZ) - 1)) }
        act(Lucide.Trash2, "Unpin", 0, danger = true) { onUnpin() }
    }
    // the popovers: they show the item as it changes
    com.badnotes.ink.ui.components.BnPopover(panel == 1, anchors[1], { panel = 0 }, width = 300.dp) {
        androidx.compose.foundation.layout.FlowRow {
            QuickBoard.colors.forEachIndexed { i, paper ->
                com.badnotes.ink.ui.components.BnColorDot(paper, i == item.color, { onChange(item.copy(color = i)) })
            }
        }
    }
    com.badnotes.ink.ui.components.BnPopover(panel == 2, anchors[2], { panel = 0 }, width = 300.dp) {
        PanelTitle("On top")
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("None", "Pin", "Tape", "Clip").forEachIndexed { d, label ->
                BnChip(label, selected = item.deco == d, onTap = { onChange(item.copy(deco = d)) })
            }
        }
        if (item.deco != 0) {
            PanelTitle("Colour")
            androidx.compose.foundation.layout.FlowRow {
                for (dc in DecoColors) com.badnotes.ink.ui.components.BnColorDot(dc, item.decoColor == dc.toArgb(), { onChange(item.copy(decoColor = dc.toArgb())) })
            }
        }
    }
    com.badnotes.ink.ui.components.BnPopover(panel == 3, anchors[3], { panel = 0 }, width = 300.dp) {
        PanelTitle("Shape")
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (item.isPhoto) listOf("Square", "Rounded", "Circle").forEachIndexed { sh, label ->
                BnChip(label, selected = item.shape == sh, onTap = { onChange(if (sh == 2) toCircle(item) else item.copy(shape = sh)) })
            } else listOf("Square", "Rounded", "Torn edge", "Index card").forEachIndexed { sh, label ->
                BnChip(label, selected = item.noteShape == sh, onTap = { onChange(item.copy(noteShape = sh)) })
            }
        }
        if (item.isPhoto && item.shape == 1) {
            var corners by remember(item.id) { mutableFloatStateOf(item.corners) }
            com.badnotes.ink.ui.components.BnSlider(corners, { corners = it }, Modifier.fillMaxWidth(), onChangeEnd = { onChange(item.copy(corners = it)) })
        }
    }
    com.badnotes.ink.ui.components.BnAppleMenu(
        panel == 4, anchors[4].rect,
        buildList {
            val cal = { day: Int, hour: Int ->
                java.util.Calendar.getInstance().apply {
                    add(java.util.Calendar.DAY_OF_YEAR, day)
                    set(java.util.Calendar.HOUR_OF_DAY, hour); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                }.timeInMillis
            }
            add(com.badnotes.ink.ui.components.BnMenuItem("Today evening", Lucide.Sun) { onChange(item.copy(due = cal(0, 18))) })
            add(com.badnotes.ink.ui.components.BnMenuItem("Tomorrow 9 AM", Lucide.AlarmClock) { onChange(item.copy(due = cal(1, 9))) })
            add(com.badnotes.ink.ui.components.BnMenuItem("Pick a date…", Lucide.CalendarClock) { pickDateTime(context, item.due) { onChange(item.copy(due = it)) } })
            if (item.due != null) add(com.badnotes.ink.ui.components.BnMenuItem("No reminder", Lucide.X, destructive = true) { onChange(item.copy(due = null)) })
        },
        onDismiss = { if (panel == 4) panel = 0 },
    )
    com.badnotes.ink.ui.components.BnAppleMenu(
        panel == 5, anchors[5].rect,
        buildList {
            for (l in boardLabels(items)) add(
                com.badnotes.ink.ui.components.BnMenuItem(l, Lucide.Tag, checked = l in item.labels) {
                    onChange(item.copy(labels = if (l in item.labels) item.labels - l else item.labels + l))
                },
            )
            add(com.badnotes.ink.ui.components.BnMenuItem("New label…", Lucide.Plus) { panel = 7 })
        },
        onDismiss = { if (panel == 5) panel = 0 },
    )
    when (panel) {
        6 -> QuickCropScreen(item, { crop, aspect ->
            // The box keeps its width; its height follows the part kept.
            val shown = if (aspect > 0f) aspect * crop.width / crop.height else 0f
            val bx = item.box!!
            val box = if (shown > 0f) Rect(bx.left, bx.top, bx.right, bx.top + bx.width / shown) else bx
            onChange(item.copy(crop = crop, aspect = aspect, box = box))
            panel = 0
        }) { panel = 0 }
        7 -> NewLabelDialog({ l -> if (l !in item.labels) onChange(item.copy(labels = item.labels + l)) }) { panel = 0 }
    }
}

/** The colours a pin, tape or clip can be (BadNotes `decoColors`). */
private val DecoColors = listOf(Color(0xFFD93A2B), Color(0xFFFFD678), Color(0xFF2B4ACB), Color(0xFF2F9E77), Color(0xFF8E959E), Color(0xFF1C1C1E))

@Composable
private fun PanelTitle(text: String) {
    Text(text, Modifier.padding(top = 4.dp, bottom = 8.dp), style = BnType.caption.copy(color = BnTheme.colors.muted, fontWeight = FontWeight.SemiBold))
}

/** A round frame: the middle square of what's shown, in a square box (BadNotes `_toCircle`). */
private fun toCircle(i: BoardItem): BoardItem {
    val box = i.box ?: return i.copy(shape = 2)
    val side = minOf(box.width, box.height)
    var crop = i.crop
    if (i.aspect > 0f) {
        val w = crop.width * i.aspect
        val h = crop.height
        val sq = minOf(w, h)
        crop = Rect(crop.center.x - sq / i.aspect / 2, crop.center.y - sq / 2, crop.center.x + sq / i.aspect / 2, crop.center.y + sq / 2)
    }
    return i.copy(shape = 2, crop = crop, box = Rect(box.center.x - side / 2, box.center.y - side / 2, box.center.x + side / 2, box.center.y + side / 2))
}

/** New label: a name, Add. */
@Composable
private fun NewLabelDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    var name by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        com.badnotes.ink.ui.components.BnFrostedCard(Modifier.width(340.dp), padding = PaddingValues(18.dp)) {
            SmallDialogTitle("New label", Lucide.Tag)
            Spacer(Modifier.height(12.dp))
            com.badnotes.ink.ui.components.BnTextField(name, { name = it }, Modifier.fillMaxWidth(), hint = "e.g. Work", autofocus = true)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                BnButton("Cancel", onDismiss, radius = 999.dp)
                BnButton("Add", if (name.isBlank()) null else ({ onAdd(name.trim()); onDismiss() }), kind = BnButtonKind.Primary, icon = Lucide.Plus, radius = 999.dp)
            }
        }
    }
}

/** − 100% + | Fit, in a corner of the zoomable board (BadNotes `_ZoomPill`). */
@Composable
private fun ZoomPill(zoom: Float, onOut: () -> Unit, onIn: () -> Unit, onActual: () -> Unit, onFit: () -> Unit, modifier: Modifier) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier.shadow(8.dp, shape, ambientColor = Color(0x24000000), spotColor = Color(0x24000000)).background(c.surface.copy(alpha = 0.95f), shape)
            .border(1.dp, c.hairline, shape).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BnIconButton(Lucide.Minus, "Zoom out", if (zoom > 0.31f) onOut else null, size = 34.dp, iconSize = 18.dp, radius = 999.dp)
        Text(
            "${(zoom * 100).roundToInt()}%",
            Modifier.width(50.dp).clickable(onClick = onActual), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = BnType.caption.copy(color = c.text, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        )
        BnIconButton(Lucide.Plus, "Zoom in", if (zoom < 3.99f) onIn else null, size = 34.dp, iconSize = 18.dp, radius = 999.dp)
        Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 20.dp).background(c.hairline))
        Box(Modifier.height(34.dp).widthIn(min = 44.dp).clip(shape).clickable(onClick = onFit).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            Text("Fit", style = BnType.caption.copy(color = c.text, fontWeight = FontWeight.SemiBold))
        }
    }
}

/**
 * What the board is drawn on (BadNotes `BoardBackground`): a colour (none: the desk shows) with
 * dots, a grid or cork, or the user's own photo, faded a little so the notes stay easy to read.
 */
@Composable
fun BoardBackground(pattern: Int, color: Color, modifier: Modifier) {
    if (pattern == 4) {
        val context = LocalContext.current
        val version by QuickBoard.backgroundVersion.collectAsState()
        val fade by QuickBoard.photoFade.collectAsState()
        val file = QuickBoard.backgroundFile(context)
        if (file.exists()) {
            Box(modifier) {
                coil3.compose.AsyncImage(
                    model = coil3.request.ImageRequest.Builder(context).data(file).memoryCacheKey("board-bg-$version").diskCacheKey("board-bg-$version").size(1600).build(),
                    contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = fade.coerceIn(0f, 0.9f))))
            }
            return
        }
    }
    val density = LocalDensity.current.density
    Canvas(modifier) {
        val base = if (pattern == 3) Color(0xFFC9A57A) else color
        val clear = base.alpha == 0f
        if (!clear) drawRect(base)
        val dark = base.luminance() < 0.3f
        val mark = when {
            // no fill: a grey that shows on a light or a dark desk
            clear -> Color(0x33808080)
            dark -> Color.White.copy(alpha = 0.12f)
            else -> lerp(base, Color.Black, 0.12f)
        }
        when (pattern) {
            1 -> {
                val g = 18f * density
                val pts = ArrayList<Offset>()
                var y = 9f * density
                while (y < size.height) {
                    var x = 9f * density
                    while (x < size.width) { pts += Offset(x, y); x += g }
                    y += g
                }
                drawPoints(pts, androidx.compose.ui.graphics.PointMode.Points, mark, strokeWidth = 2.2f * density, cap = StrokeCap.Round)
            }
            2 -> {
                val g = 22f * density
                var x = 0f
                while (x < size.width) { drawLine(mark, Offset(x, 0f), Offset(x, size.height), density); x += g }
                var y = 0f
                while (y < size.height) { drawLine(mark, Offset(0f, y), Offset(size.width, y), density); y += g }
            }
            3 -> {
                // a speckle that looks the same each time, in three sizes of speck
                var seed = 7L
                fun next(): Float {
                    seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
                    return seed.toFloat() / 0x7fffffff.toFloat()
                }
                val specks = listOf(ArrayList<Offset>(), ArrayList<Offset>(), ArrayList<Offset>())
                val step = 6f * density
                var y = 0f
                while (y < size.height) {
                    var x = 0f
                    while (x < size.width) {
                        if (next() < 0.45f) {
                            val px = x + next() * 5f * density
                            val py = y + next() * 5f * density
                            specks[(next() * 3).toInt().coerceIn(0, 2)] += Offset(px, py)
                        }
                        x += step
                    }
                    y += step
                }
                specks.forEachIndexed { i, pts ->
                    drawPoints(pts, androidx.compose.ui.graphics.PointMode.Points, Color(0xFFB48D60), strokeWidth = 2f * (0.75f + i * 0.3f) * density, cap = StrokeCap.Round)
                }
            }
        }
    }
}

/** A note's bottom edge torn off a pad. */
private val TornEdge: Shape = GenericShape { size, _ ->
    val tooth = size.height * 0.03f + 4f
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, size.height - tooth)
    val n = 14
    for (i in n downTo 0) {
        val x = size.width * i / n
        lineTo(x, if (i % 2 == 0) size.height - tooth else size.height)
    }
    close()
}

/** A note or photo as pinned: its paper or picture, a shadow, and a pin, tape or clip. */
@Composable
internal fun PinnedCard(item: BoardItem, dpScale: Float, scale: Float) {
    val density = LocalDensity.current
    val deco = dpScale.coerceIn(0.35f, 1.5f)
    val box = item.box!!
    val side = minOf(box.width, box.height) * scale
    val shape: Shape = when {
        item.isPhoto -> photoShape(item, side, density.density)
        item.noteShape == 2 -> TornEdge
        item.noteShape == 1 -> RoundedCornerShape((18f * dpScale).dp)
        else -> RoundedCornerShape(4.dp)
    }
    val dc = item.decoColor?.let { Color(it) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().shadow((6f * deco).dp, shape).clip(shape).background(if (item.isPhoto) Color(0xFFDDDDDD) else item.paper)) {
            if (item.isPhoto) {
                val context = LocalContext.current
                val decode = (((box.width * scale * 1.5f).coerceIn(200f, 900f) / 256f).toInt() + 1) * 256
                // Not cropped, or its shape not known yet: fill the frame.
                if (item.crop == BoardItem.FULL_CROP || item.aspect == 0f) coil3.compose.AsyncImage(
                    model = coil3.request.ImageRequest.Builder(context).data(File(context.filesDir, item.photo!!)).size(decode).build(),
                    contentDescription = "Pinned photo", contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                ) else CroppedPhoto(File(context.filesDir, item.photo!!), item.crop, decode, Modifier.fillMaxSize())
            } else {
                if (item.noteShape == 3) IndexLines()
                item.ink?.let { QuickInk(it, Modifier.fillMaxSize()) }
                val lines = quickNoteText(item)
                val font = with(density) { (46f * scale).toSp() }
                Text(
                    lines, Modifier.padding((28f * dpScale).dp), overflow = TextOverflow.Clip,
                    style = TextStyle(fontFamily = handFont(), fontSize = font, fontWeight = FontWeight.Bold, lineHeight = font * 1.05f, color = Color(0xFF1C1C1E)),
                )
            }
        }
        QuickChips(
            item, (20f * dpScale).coerceIn(8f, 14f).sp,
            Modifier.align(Alignment.BottomStart).padding(start = (10f * deco).dp, end = (10f * deco).dp, bottom = ((if (item.noteShape == 2 && !item.isPhoto) 18f else 10f) * deco).dp),
        )
        when (item.deco) {
            1 -> Box(
                Modifier.align(Alignment.TopCenter).offset(y = (-7f * deco).dp).size((16f * deco).dp)
                    .shadow(2.dp, CircleShape).clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            if (dc == null) listOf(Color(0xFFFF8A80), Color(0xFFD93A2B)) else listOf(lerp(dc, Color.White, 0.45f), dc),
                        ),
                    ),
            )
            2 -> Box(
                Modifier.align(Alignment.TopCenter).offset(y = (-11f * deco).dp).graphicsLayer { rotationZ = -4f }
                    .size((78f * deco).dp, (22f * deco).dp).background((dc ?: Color(0xFFFFD678)).copy(alpha = 0.72f)),
            )
            3 -> Canvas(Modifier.align(Alignment.TopStart).offset(x = (22f * deco).dp, y = (-16f * deco).dp).size((18f * deco).dp, (48f * deco).dp)) {
                paperClip(dc ?: Color(0xFF8E959E))
            }
        }
    }
}

/** An index card's lines: a red one at the top, blue ones under it. */
@Composable
private fun IndexLines() {
    Canvas(Modifier.fillMaxSize()) {
        val top = size.height * 0.2f
        drawLine(Color(0x99E57373), Offset(0f, top), Offset(size.width, top), size.height * 0.006f + 1f)
        val gap = size.height * 0.11f
        var y = top + gap
        while (y < size.height) {
            drawLine(Color(0x5564B5F6), Offset(0f, y), Offset(size.width, y), size.height * 0.004f + 0.8f)
            y += gap
        }
    }
}

/** A paper clip, upright, filling the draw area. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.paperClip(color: Color) {
    val w = size.width
    val h = size.height
    val sw = w * 0.13f
    val p = androidx.compose.ui.graphics.Path().apply {
        moveTo(w * 0.3f, h * 0.7f)
        lineTo(w * 0.3f, h * 0.2f)
        cubicTo(w * 0.3f, h * 0.02f, w * 0.7f, h * 0.02f, w * 0.7f, h * 0.2f)
        lineTo(w * 0.7f, h * 0.85f)
        cubicTo(w * 0.7f, h * 1.0f, w * 0.12f, h * 1.0f, w * 0.12f, h * 0.85f)
        lineTo(w * 0.12f, h * 0.3f)
    }
    drawPath(p, color, style = Stroke(sw, cap = StrokeCap.Round))
}

/** The board's background (BadNotes `showBoardBackground`): pattern, colour, your photo, remove. */
@Composable
fun BoardBackgroundPopover(visible: Boolean, anchor: com.badnotes.ink.ui.components.BnAnchor, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { QuickBoard.loadLook(context) }
    val pattern by QuickBoard.pattern.collectAsState()
    val color by QuickBoard.boardColor.collectAsState()
    val fade by QuickBoard.photoFade.collectAsState()
    val version by QuickBoard.backgroundVersion.collectAsState()
    var busy by remember { mutableStateOf(false) }
    val hasPhoto = remember(version, visible) { QuickBoard.backgroundFile(context).exists() }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val ok = QuickBoard.setBackgroundPhoto(context, uri)
            busy = false
            if (ok) QuickBoard.setLook(context, pattern = 4)
        }
    }
    fun choose() = pick.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
    com.badnotes.ink.ui.components.BnPopover(visible, anchor, onDismiss, width = 360.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.badnotes.ink.ui.components.BnIconBadge(Lucide.Image, size = 32.dp)
            Spacer(Modifier.width(10.dp))
            Text("Board background", style = BnType.section.copy(color = c.text, fontWeight = FontWeight.Bold))
        }
        PanelSection("Pattern")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("None", "Dots", "Grid", "Cork", "Photo").forEachIndexed { i, name ->
                val selected = i == pattern
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {
                        if (i == 4 && !hasPhoto) choose() else QuickBoard.setLook(context, pattern = i)
                    },
                ) {
                    val shape = RoundedCornerShape(12.dp)
                    Box(
                        Modifier.size(54.dp).clip(shape).border(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.hairline, shape),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            i == 0 -> Icon(Lucide.X, null, Modifier.size(18.dp), tint = c.faint)
                            i == 4 && hasPhoto -> BoardBackground(4, Color(color), Modifier.fillMaxSize())
                            i == 4 -> Icon(Lucide.Image, null, Modifier.size(18.dp), tint = c.muted)
                            else -> BoardBackground(i, Color(color), Modifier.fillMaxSize())
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(name, style = BnType.micro.copy(color = if (selected) c.accentStrong else c.text2, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium))
                }
            }
        }
        if (pattern != 4) {
            PanelSection("Colour")
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // none: just the pattern on the desk
                Box(contentAlignment = Alignment.Center) {
                    com.badnotes.ink.ui.components.BnColorDot(c.surface, color == 0, { QuickBoard.setLook(context, color = 0) }, label = "Transparent", diameter = 26.dp)
                    Icon(Lucide.X, null, Modifier.size(14.dp), tint = c.faint)
                }
                for (col in QuickBoard.boardColors) com.badnotes.ink.ui.components.BnColorDot(Color(col), col == color, { QuickBoard.setLook(context, color = col) }, diameter = 26.dp)
            }
        }
        PanelSection("Your photo")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (hasPhoto) "Fills the board, cropped to fit" else "Put a photo of your own behind the notes",
                Modifier.weight(1f), style = BnType.caption.copy(color = c.muted),
            )
            Spacer(Modifier.width(10.dp))
            BnButton(if (hasPhoto) "Change" else "Choose", if (busy) null else ({ choose() }), height = 34.dp)
        }
        if (pattern == 4) {
            Spacer(Modifier.height(10.dp))
            var f by remember { mutableFloatStateOf(fade) }
            com.badnotes.ink.ui.components.BnSlider(
                f, { f = it }, Modifier.fillMaxWidth(), label = "Fade photo", valueLabel = "${(f * 100).roundToInt()}%",
                range = 0f..0.9f, onChangeEnd = { QuickBoard.setLook(context, fade = it) },
            )
            Spacer(Modifier.height(4.dp))
            Text("A little fade keeps the notes easy to read on a busy photo.", style = BnType.micro.copy(color = c.faint))
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
        Spacer(Modifier.height(12.dp))
        BnButton("Remove background", { QuickBoard.setLook(context, pattern = 0, color = c.surface.toArgb()) }, kind = BnButtonKind.Destructive, expand = true)
    }
}

@Composable
private fun PanelSection(text: String) {
    Text(text, Modifier.padding(top = 14.dp, bottom = 8.dp), style = BnType.caption.copy(color = BnTheme.colors.muted, fontWeight = FontWeight.SemiBold))
}

/** The "Due" filter chip's key (no label can be this: labels have no control characters). */
private const val DUE_FILTER = "\u0000due"

/**
 * The board full screen, for more room (BadNotes `_FullBoard`): back, title and counts, search,
 * Board, Tidy up, Undo tidy up (after a tidy), ⋯ and + Note along the top, the label chips under them, then the board to pan
 * and zoom with its mini-map and zoom pill.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PinBoardFull(onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by QuickBoard.items.collectAsState()
    var query by remember { mutableStateOf("") }
    /** The label chip chosen: null for all, [DUE_FILTER] for the ones with a date. */
    var label by remember { mutableStateOf<String?>(null) }
    val ui = remember { QuickUi() }
    val bgAnchor = remember { com.badnotes.ink.ui.components.BnAnchor() }
    var bgOpen by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().background(c.surface)) {
            val wide = maxWidth >= 760.dp
            Column(Modifier.fillMaxSize()) {
                val labels = boardLabels(items)
                if (label != null && label != DUE_FILTER && label !in labels) label = null
                val search: @Composable (Modifier) -> Unit = { m ->
                    Row(
                        m.height(38.dp).clip(RoundedCornerShape(10.dp)).background(c.sunkenSoft).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Lucide.Search, null, Modifier.size(16.dp), tint = c.muted)
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) Text("Search the board", style = BnType.body.copy(color = c.muted))
                            BasicTextField(query, { query = it }, singleLine = true, textStyle = BnType.body.copy(color = c.text), cursorBrush = SolidColor(c.accent), modifier = Modifier.fillMaxWidth())
                        }
                        if (query.isNotEmpty()) Icon(Lucide.X, "Clear", Modifier.size(14.dp).clickable { query = "" }, tint = c.muted)
                    }
                }
                val chips: @Composable () -> Unit = {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BnChip("All", selected = label == null, onTap = { label = null })
                        for (l in labels) BnChip(l, selected = label == l, icon = QuickIcons.Label, onTap = { label = if (label == l) null else l })
                        BnChip("Due", selected = label == DUE_FILTER, icon = Lucide.AlarmClock, onTap = { label = if (label == DUE_FILTER) null else DUE_FILTER })
                    }
                }
                Column(
                    Modifier.fillMaxWidth().background(c.surface).statusBarsPadding().padding(start = 4.dp, top = 6.dp, end = 16.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BnIconButton(Lucide.ArrowLeft, "Back", onDismiss, size = 48.dp, iconSize = 24.dp, tint = c.text, radius = 999.dp)
                        Column(Modifier.weight(1f)) {
                            Text("Quick notes", style = BnType.title.copy(color = c.text, fontWeight = FontWeight.Bold))
                            Text("${items.size} pinned · ${QuickBoard.dueToday(items)} due today", style = BnType.caption.copy(color = c.muted))
                        }
                        val canUntidy = QuickBoard.untidy != null
                        val untidy = { scope.launch { QuickBoard.undoTidy(context) }; Unit }
                        if (wide) {
                            search(Modifier.width(260.dp))
                            BnButton("Board", { bgOpen = true }, Modifier.bnAnchor(bgAnchor), icon = Lucide.Image, height = 38.dp)
                            BnButton("Tidy up", { tidyWithUndo(context, scope) }, icon = Lucide.LayoutGrid, height = 38.dp)
                            if (canUntidy) BnButton("Undo tidy up", untidy, icon = Lucide.Undo2, height = 38.dp)
                        } else {
                            BnIconButton(Lucide.Image, "Board background", { bgOpen = true }, Modifier.bnAnchor(bgAnchor))
                            BnIconButton(Lucide.LayoutGrid, "Tidy up", { tidyWithUndo(context, scope) })
                            if (canUntidy) BnIconButton(Lucide.Undo2, "Undo tidy up", untidy)
                        }
                        // the ⋯ menu now only holds "Unpin everything"
                        if (items.isNotEmpty()) BnIconButton(Lucide.Ellipsis, "More", { ui.menu = true }, Modifier.bnAnchor(ui.anchor))
                        BnButton("Note", { ui.compose() }, kind = BnButtonKind.Primary, icon = Lucide.Plus, height = 38.dp)
                    }
                    Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!wide) search(Modifier.fillMaxWidth())
                        chips()
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
                val q = query.trim().lowercase()
                PinBoard(
                    items, Modifier.weight(1f).fillMaxWidth(), zoomable = true,
                    matches = if (q.isEmpty() && label == null) null else ({ i: BoardItem ->
                        (q.isEmpty() || QuickBoard.matches(i, q)) && when (label) {
                            null -> true
                            DUE_FILTER -> i.due != null
                            else -> label in i.labels
                        }
                    }),
                    onOpen = { ui.open(it) },
                )
            }
        }
        BoardBackgroundPopover(bgOpen, bgAnchor) { bgOpen = false }
        QuickUiHost(ui, inFull = true)
    }
}
