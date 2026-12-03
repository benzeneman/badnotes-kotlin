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
import com.badnotes.ink.ui.components.BnPopoverCard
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
                if (picked != null) PickedChrome(picked, scale, dpScale, onChange = { change(it); commit() }, onUnpin = {
                    selected = null
                    live = null
                    scope.launch { QuickBoard.remove(context, picked.id) }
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
@Composable
private fun PickedChrome(item: BoardItem, scale: Float, dpScale: Float, onChange: (BoardItem) -> Unit, onUnpin: () -> Unit, onDone: () -> Unit) {
    val c = BnTheme.colors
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
    // 1 remind, 2 label, 3 link, 4 crop, 5 frame
    var panel by remember { mutableIntStateOf(0) }
    Row(
        Modifier
            .offset { IntOffset((center.x - barWidth / 2).roundToInt(), (lowest + 14f * density.density).roundToInt()) }
            .onSizeChanged { barWidth = it.width.toFloat() }
            .shadow(10.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp)).background(Color(0xF21C1C1E))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val decoNames = listOf("Nothing", "Pin", "Tape", "Clip")
        BarButton(Lucide.Pin, decoNames[item.deco.coerceIn(0, 3)]) { onChange(item.copy(deco = (item.deco + 1) % 4)) }
        if (!item.isPhoto) {
            val shapes = listOf("Square", "Rounded", "Torn", "Index card")
            BarButton(Lucide.Square, shapes[item.noteShape.coerceIn(0, 3)]) { onChange(item.copy(noteShape = (item.noteShape + 1) % 4)) }
            BarButton(Lucide.Palette, "Colour") { onChange(item.copy(color = (item.color + 1) % QuickBoard.colors.size)) }
        } else {
            BarButton(Lucide.Crop, "Crop") { panel = 4 }
            BarButton(Lucide.Square, "Frame") { panel = 5 }
        }
        BarButton(Lucide.AlarmClock, if (item.due != null) "Due" else "Remind") { panel = 1 }
        BarButton(Lucide.Tag, "Label") { panel = 2 }
        BarButton(Lucide.Link, "Link") { panel = 3 }
        BarButton(Lucide.RotateCcw, "Upright") { onChange(item.copy(angle = 0f)) }
        BarButton(Lucide.Trash2, "Unpin", tint = Color(0xFFFF6B6B)) { onUnpin() }
        BarButton(Lucide.Check, "Done") { onDone() }
    }
    when (panel) {
        1 -> QuickRemindDialog(item.due, { onChange(item.copy(due = it)) }) { panel = 0 }
        2 -> QuickLabelDialog(item.labels, boardLabels(QuickBoard.items.collectAsState().value), { onChange(item.copy(labels = it)) }) { panel = 0 }
        3 -> QuickLinkDialog(item.link, { onChange(item.copy(link = it)) }) { panel = 0 }
        4 -> QuickCropScreen(item, { crop, aspect ->
            // The box keeps its width; its height follows the part kept.
            val shown = if (aspect > 0f) aspect * crop.width / crop.height else 0f
            val bx = item.box!!
            val box = if (shown > 0f) Rect(bx.left, bx.top, bx.right, bx.top + bx.width / shown) else bx
            onChange(item.copy(crop = crop, aspect = aspect, box = box))
            panel = 0
        }) { panel = 0 }
        5 -> QuickFrameDialog(item, onChange) { panel = 0 }
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, Modifier.size(16.dp), tint = tint)
        Text(label, style = BnType.micro.copy(color = tint.copy(alpha = 0.85f)), maxLines = 1)
    }
}

/** − 100% + Fit, in a corner of the zoomable board. */
@Composable
private fun ZoomPill(zoom: Float, onOut: () -> Unit, onIn: () -> Unit, onActual: () -> Unit, onFit: () -> Unit, modifier: Modifier) {
    val c = BnTheme.colors
    Row(
        modifier.shadow(8.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(12.dp)).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BnIconButton(Lucide.Minus, "Zoom out", onOut, size = 32.dp, iconSize = 16.dp)
        Text(
            "${(zoom * 100).roundToInt()}%",
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onActual).padding(horizontal = 8.dp, vertical = 6.dp),
            style = BnType.caption.copy(color = c.text, fontWeight = FontWeight.SemiBold),
        )
        BnIconButton(Lucide.Plus, "Zoom in", onIn, size = 32.dp, iconSize = 16.dp)
        Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 18.dp).background(c.hairline))
        Text(
            "Fit", Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onFit).padding(horizontal = 10.dp, vertical = 6.dp),
            style = BnType.caption.copy(color = c.text, fontWeight = FontWeight.SemiBold),
        )
    }
}

/** What the board is drawn on: a colour with dots, a grid or cork (BadNotes `BoardBackground`). */
@Composable
fun BoardBackground(pattern: Int, color: Color, modifier: Modifier) {
    val density = LocalDensity.current.density
    Canvas(modifier) {
        val base = if (pattern == 3) Color(0xFFC9A57A) else color
        drawRect(base)
        val dark = base.luminance() < 0.3f
        val mark = if (dark) Color.White.copy(alpha = 0.12f) else lerp(base, Color.Black, 0.12f)
        when (pattern) {
            1 -> {
                val g = 18f * density
                val pts = ArrayList<Offset>()
                var y = g / 2
                while (y < size.height) {
                    var x = g / 2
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
                // Cork: specks of darker and lighter bark, the same every time.
                val rnd = java.util.Random(7)
                val n = (size.width * size.height / (90f * density * density)).toInt().coerceAtMost(20_000)
                val darkSpecks = ArrayList<Offset>(n / 2)
                val lightSpecks = ArrayList<Offset>(n / 2)
                repeat(n) {
                    val p = Offset(rnd.nextFloat() * size.width, rnd.nextFloat() * size.height)
                    if (rnd.nextBoolean()) darkSpecks += p else lightSpecks += p
                }
                drawPoints(darkSpecks, androidx.compose.ui.graphics.PointMode.Points, Color(0x40664422), strokeWidth = 2f * density, cap = StrokeCap.Round)
                drawPoints(lightSpecks, androidx.compose.ui.graphics.PointMode.Points, Color(0x30FFF0D8), strokeWidth = 1.6f * density, cap = StrokeCap.Round)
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
private fun PinnedCard(item: BoardItem, dpScale: Float, scale: Float) {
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
                val lines = (listOfNotNull(item.text.takeIf { it.isNotEmpty() }) + item.checklist.map { "${if (it.done) "☑" else "☐"} ${it.text}" }).joinToString("\n")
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

/** The board's menu: tidy up (and undo it), its background, unpin everything. */
@Composable
fun BoardMenu(onDismiss: () -> Unit, onBackground: () -> Unit, onUnpinAll: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by QuickBoard.items.collectAsState()
    androidx.compose.ui.window.Popup(
        alignment = Alignment.TopEnd, offset = IntOffset(0, 120), onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        BnPopoverCard(Modifier.width(230.dp), padding = PaddingValues(6.dp)) {
            BnMenuRow("Tidy up", { scope.launch { QuickBoard.tidy(context) }; onDismiss() }, icon = Lucide.LayoutGrid)
            if (QuickBoard.untidy != null) BnMenuRow("Undo tidy up", { scope.launch { QuickBoard.undoTidy(context) }; onDismiss() }, icon = Lucide.Undo2)
            BnMenuRow("Background…", { onDismiss(); onBackground() }, icon = Lucide.Image)
            if (items.isNotEmpty()) BnMenuRow("Unpin everything", { onDismiss(); onUnpinAll() }, icon = Lucide.Trash2, destructive = true)
        }
    }
}

/** The board's background: pattern and colour. */
@Composable
fun BoardBackgroundDialog(onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val pattern by QuickBoard.pattern.collectAsState()
    val color by QuickBoard.boardColor.collectAsState()
    Dialog(onDismissRequest = onDismiss) {
        BnPopoverCard(Modifier.width(360.dp), padding = PaddingValues(18.dp)) {
            Text("Board background", style = BnType.title.copy(color = c.text))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("None", "Dots", "Grid", "Cork").forEachIndexed { i, name ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        BoardBackground(
                            i, Color(color),
                            Modifier.size(64.dp, 48.dp).clip(RoundedCornerShape(10.dp))
                                .border(if (i == pattern) 2.dp else 1.dp, if (i == pattern) c.accent else c.hairline, RoundedCornerShape(10.dp))
                                .clickable { QuickBoard.setLook(context, pattern = i) },
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(name, style = BnType.micro.copy(color = if (i == pattern) c.accent else c.muted))
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (col in QuickBoard.boardColors) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(Color(col))
                            .border(if (col == color) 2.5.dp else 1.dp, if (col == color) c.accent else c.hairline, CircleShape)
                            .clickable { QuickBoard.setLook(context, color = col) },
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { BnButton("Done", onDismiss, kind = BnButtonKind.Primary) }
        }
    }
}

/** Unpin everything? */
@Composable
fun UnpinAllDialog(onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by QuickBoard.items.collectAsState()
    Dialog(onDismissRequest = onDismiss) {
        BnPopoverCard(Modifier.width(340.dp), padding = PaddingValues(18.dp)) {
            Text("Unpin everything?", style = BnType.title.copy(color = c.text))
            Spacer(Modifier.height(6.dp))
            Text("${items.size} ${if (items.size == 1) "item comes" else "items come"} off the board, photos too.", style = BnType.caption.copy(color = c.muted))
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                BnButton("Cancel", onDismiss)
                BnButton("Unpin all", {
                    scope.launch { val gone = QuickBoard.removeAll(context); QuickBoard.forget(context, gone) }
                    onDismiss()
                }, kind = BnButtonKind.Destructive)
            }
        }
    }
}

/** The "Due" filter chip's key (no label can be this: labels have no control characters). */
private const val DUE_FILTER = "\u0000due"

/** The board full screen, for more room: search, tidy up, background, a new note and a photo along the top. */
@Composable
fun PinBoardFull(onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val items by QuickBoard.items.collectAsState()
    var query by remember { mutableStateOf("") }
    /** The label chip chosen: null for all, [DUE_FILTER] for the ones with a date. */
    var label by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<BoardItem?>(null) }
    var viewing by remember { mutableStateOf<BoardItem?>(null) }
    var background by remember { mutableStateOf(false) }
    var unpinAll by remember { mutableStateOf(false) }
    val pickPhoto = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { QuickBoard.pinPhoto(context, uri) }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(c.desk)) {
            Row(
                Modifier.fillMaxWidth().background(c.surface).statusBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BnIconButton(Lucide.X, "Close", onDismiss, size = 36.dp, iconSize = 18.dp)
                Column(Modifier.padding(start = 6.dp)) {
                    Text("Quick notes", style = BnType.section.copy(color = c.text))
                    Text("${items.size} pinned", style = BnType.micro.copy(color = c.muted))
                }
                Spacer(Modifier.width(14.dp))
                Row(
                    Modifier.weight(1f).widthIn(max = 360.dp).height(36.dp).clip(RoundedCornerShape(10.dp)).background(c.sunkenSoft).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Lucide.Search, null, Modifier.size(15.dp), tint = c.muted)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("Search the board", style = BnType.body.copy(color = c.muted))
                        BasicTextField(query, { query = it }, singleLine = true, textStyle = BnType.body.copy(color = c.text), cursorBrush = SolidColor(c.accent), modifier = Modifier.fillMaxWidth())
                    }
                    if (query.isNotEmpty()) Icon(Lucide.X, "Clear", Modifier.size(15.dp).clickable { query = "" }, tint = c.muted)
                }
                Spacer(Modifier.width(8.dp))
                BnIconButton(Lucide.LayoutGrid, "Tidy up", { scope.launch { QuickBoard.tidy(context) } }, size = 36.dp, iconSize = 18.dp)
                if (QuickBoard.untidy != null) BnIconButton(Lucide.Undo2, "Undo tidy up", { scope.launch { QuickBoard.undoTidy(context) } }, size = 36.dp, iconSize = 18.dp)
                BnIconButton(Lucide.Image, "Board background", { background = true }, size = 36.dp, iconSize = 18.dp)
                BnIconButton(Lucide.ImagePlus, "Pin a photo", {
                    pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, size = 36.dp, iconSize = 18.dp)
                if (items.isNotEmpty()) BnIconButton(Lucide.Trash2, "Unpin everything", { unpinAll = true }, size = 36.dp, iconSize = 18.dp)
                Spacer(Modifier.width(6.dp))
                BnButton("Note", { editing = QuickBoard.newItem() }, kind = BnButtonKind.Primary, icon = Lucide.Plus, height = 36.dp)
            }
            val labels = boardLabels(items)
            if (labels.isNotEmpty() || items.any { it.due != null }) {
                Row(
                    Modifier.fillMaxWidth().background(c.surface).horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BnChip("All", selected = label?.takeIf { it == DUE_FILTER || it in labels } == null, onTap = { label = null })
                    for (l in labels) BnChip("#$l", selected = label == l, icon = Lucide.Tag, onTap = { label = if (label == l) null else l })
                    if (items.any { it.due != null }) BnChip("Due", selected = label == DUE_FILTER, icon = Lucide.AlarmClock, onTap = { label = if (label == DUE_FILTER) null else DUE_FILTER })
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
            val q = query.trim().lowercase()
            val lf = label?.takeIf { it == DUE_FILTER || it in labels }
            PinBoard(
                items, Modifier.weight(1f).fillMaxWidth(), zoomable = true,
                matches = if (q.isEmpty() && lf == null) null else ({ i: BoardItem ->
                    (q.isEmpty() || QuickBoard.matches(i, q)) && when (lf) {
                        null -> true
                        DUE_FILTER -> i.due != null
                        else -> lf in i.labels
                    }
                }),
                onOpen = { if (it.isPhoto) viewing = it else editing = it },
            )
        }
        editing?.let { e -> QuickNoteDialog(e, isNew = items.none { it.id == e.id }) { editing = null } }
        viewing?.let { v -> QuickPhotoDialog(v) { viewing = null } }
        if (background) BoardBackgroundDialog { background = false }
        if (unpinAll) UnpinAllDialog { unpinAll = false }
    }
}
