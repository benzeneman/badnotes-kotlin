package com.badnotes.ink.ui.editor

import androidx.compose.animation.togetherWith
import androidx.compose.animation.using

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.PixelCopy
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Colorize
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.graphics.ColorUtils
import com.badnotes.ink.model.BarColors
import com.badnotes.ink.model.ToolState
import com.badnotes.ink.ui.components.BnAppleMenu
import com.badnotes.ink.ui.components.BnMenuItem
import com.badnotes.ink.ui.components.PanelSliderRow
import com.badnotes.ink.ui.components.PanelSwitchRow
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.suspendCancellableCoroutine

/*
 * Colours as BadNotes has them (bar_color_row.dart, color_panel.dart, color_wheel.dart,
 * screen_color_picker.dart): each tool's own row in the bar, which can be reordered and
 * trimmed, and a panel with presets, a grid of every hue, a wheel, a hex field and a pipette
 * that picks a colour off the note.
 */

private fun opaque(c: Int) = c or 0xFF000000.toInt()

private fun sameColor(a: Int, b: Int?) = b != null && (a and 0xFFFFFF) == (b and 0xFFFFFF)

// ---- the bar's row ---------------------------------------------------------------------------

/**
 * The tool's colours in the bar. Tapping the ringed one again opens "Change color" ([onChange]).
 * Held, a colour lifts: dragged, it moves along the row; let go where it was, it asks whether to
 * remove it.
 */
@Composable
fun BarColorRow(state: ToolState, vertical: Boolean, set: (ToolState) -> Unit, onChange: () -> Unit, chosenAnchor: com.badnotes.ink.ui.components.BnAnchor) {
    val key = BarColors.key(state.tool)
    val colors = state.rowOf(key)
    val current = state.color
    val now = rememberUpdatedState(state)
    val setNow = rememberUpdatedState(set)
    val view = LocalView.current
    val density = LocalDensity.current
    val slot = with(density) { 30.dp.toPx() }
    var held by remember { mutableStateOf<Int?>(null) }
    var offset by remember { mutableStateOf(0f) }
    var asking by remember { mutableStateOf<Int?>(null) }
    val rects = remember { mutableStateMapOf<Int, Rect>() }
    val target = held?.let { h -> (h + (offset / slot).roundToInt()).coerceIn(0, colors.lastIndex) }
    val order = colors.toMutableList().also { l -> val h = held; if (h != null && target != null) l.add(target, l.removeAt(h)) }

    val screen = LocalConfiguration.current
    val room = ((if (vertical) screen.screenHeightDp else screen.screenWidthDp) * 0.4f).coerceIn(90f, 300f).dp
    val scroll = rememberScrollState()
    val body: @Composable () -> Unit = {
        for (c in order) {
            androidx.compose.runtime.key(c) {
                val index = colors.indexOf(c)
                val chosen = sameColor(c, current)
                val lifted = held != null && index == held
                val scale by animateFloatAsState(if (lifted) 1.3f else 1f, BnMotion.fast(), label = "lift")
                val shift = if (lifted && target != null) offset - (target - held!!) * slot else 0f
                val indexNow = rememberUpdatedState(index)
                val chosenNow = rememberUpdatedState(chosen)
                Box(
                    Modifier.size(30.dp)
                        .then(if (chosen) Modifier.onGloballyPositioned { chosenAnchor.rect = it.boundsInWindow() } else Modifier)
                        .onGloballyPositioned { rects[c] = it.boundsInWindow() }
                        .graphicsLayer {
                            if (vertical) translationY = shift else translationX = shift
                            scaleX = scale; scaleY = scale
                        }
                        .pointerInput(c) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                // a quick tap picks; held (quicker than the bar's own 280 ms hold) lifts
                                var early: Boolean? = null
                                withTimeoutOrNull(230) {
                                    while (early == null) {
                                        val ch = awaitPointerEvent().changes.first()
                                        if (!ch.pressed) early = true
                                        else if ((ch.position - down.position).getDistance() > viewConfiguration.touchSlop) early = false
                                    }
                                }
                                when (early) {
                                    true -> {
                                        val s = now.value
                                        if (chosenNow.value) onChange() else setNow.value(s.withColor(c))
                                    }
                                    false -> Unit // the row scrolls
                                    null -> {
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        held = indexNow.value
                                        offset = 0f
                                        var moved = false
                                        var last = target
                                        while (true) {
                                            val e = awaitPointerEvent()
                                            val ch = e.changes.first()
                                            if (!ch.pressed) break
                                            val d = ch.position - down.position
                                            offset = if (vertical) d.y else d.x
                                            if (abs(offset) > 8f) moved = true
                                            ch.consume()
                                            val t = held?.let { h -> (h + (offset / slot).roundToInt()).coerceIn(0, now.value.rowOf(key).lastIndex) }
                                            if (t != last) { last = t; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                                        }
                                        val h = held
                                        val row = now.value.rowOf(key)
                                        if (h != null && moved) {
                                            val t = (h + (offset / slot).roundToInt()).coerceIn(0, row.lastIndex)
                                            val l = row.toMutableList().also { it.add(t, it.removeAt(h)) }
                                            setNow.value(now.value.withRow(key, l))
                                        } else if (h != null) asking = h
                                        held = null
                                        offset = 0f
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { BarDot(Color(c), chosen) }
            }
        }
    }
    Box(if (vertical) Modifier.heightIn(max = room) else Modifier.widthIn(max = room)) {
        if (vertical) Column(Modifier.verticalScroll(scroll, enabled = held == null)) { body() }
        else Row(Modifier.horizontalScroll(scroll, enabled = held == null)) { body() }
    }
    val ask = asking
    val askColor = ask?.let { colors.getOrNull(it) }
    BnAppleMenu(
        visible = askColor != null,
        anchor = askColor?.let { rects[it] } ?: Rect.Zero,
        entries = listOf(
            BnMenuItem("Remove color", icon = Icons.Outlined.DeleteOutline, destructive = true, onTap = {
                val s = now.value
                // BadNotes: always allowed, even the last one; the tool keeps drawing in it
                setNow.value(s.withRow(key, s.rowOf(key).filterNot { it == askColor }))
            }),
        ),
        onDismiss = { asking = null },
    )
}

/** A dot of the bar's row (as BnColorDot): ringed in accent when chosen. */
@Composable
private fun BarDot(color: Color, chosen: Boolean) {
    val c = BnTheme.colors
    val ring by androidx.compose.animation.core.animateDpAsState(if (chosen) 1.5.dp else 0.dp, BnMotion.fast(), label = "dotRing")
    val faint = abs(color.luminance() - c.surface.luminance()) < 0.12f
    Spacer(
        Modifier.size(30.dp).drawBehind {
            val r = 11.dp.toPx()
            val ringPx = ring.toPx()
            if (ringPx > 0f) {
                drawCircle(c.accent, r + 2.dp.toPx() + ringPx)
                drawCircle(c.surface, r + 2.dp.toPx())
            }
            drawCircle(color, r)
            if (faint) drawCircle(c.hairline, r - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
        },
    )
}

// ---- the panel -------------------------------------------------------------------------------

private enum class ColorView { Presets, Grid, Wheel }

/** A shape's fill: shown under the colours for shapes. */
class FillControl(val on: Boolean, val opacity: Float, val setOn: (Boolean) -> Unit, val setOpacity: (Float) -> Unit)

/**
 * BadNotes' ColorPanel. Presets first, each a tap away, with a + that opens a grid of every hue
 * (or the wheel, or a colour picked off the note): a colour chosen there is added to the saved
 * colours. With [replacing] (from a colour already in the bar) every colour chosen applies at once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.ColorPanelBody(
    color: Int?,
    presets: List<Int>,
    pinned: List<Int>,
    setPinned: (List<Int>) -> Unit,
    replacing: Boolean,
    onChanged: (Int) -> Unit,
    fill: FillControl?,
) {
    val c = BnTheme.colors
    var view by remember { mutableStateOf(ColorView.Presets) }
    var chosen by remember { mutableStateOf(color) }
    var draft by remember { mutableStateOf<Int?>(null) }
    var hex by remember { mutableStateOf("") }
    var picking by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Int?>(null) }
    val dotRects = remember { mutableStateMapOf<Int, Rect>() }

    fun hexOf(v: Int?) = if (v == null) "" else "%06X".format(v and 0xFFFFFF)
    fun pick(v: Int) { chosen = v; onChanged(opaque(v)) }
    fun choose(v: Int, setHex: Boolean = true) {
        draft = opaque(v)
        if (setHex) hex = hexOf(v)
        if (replacing) { chosen = draft; onChanged(opaque(v)) }
    }
    fun openGrid() {
        view = ColorView.Grid
        draft = if (replacing) chosen?.let(::opaque) else null
        hex = if (replacing) hexOf(chosen) else ""
    }
    fun add() {
        val d = draft ?: return
        if (pinned.none { sameColor(it, d) }) setPinned(pinned + d)
        chosen = d
        draft = null
        view = ColorView.Presets
        onChanged(d)
    }

    // presets <-> grid / wheel: a crossfade with a little scale, the panel's size on a spring
    androidx.compose.animation.AnimatedContent(
        view,
        transitionSpec = {
            val deeper = targetState != ColorView.Presets && initialState == ColorView.Presets
            val back = targetState == ColorView.Presets
            (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(170, delayMillis = 40)) +
                androidx.compose.animation.scaleIn(androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 650f), if (deeper) 0.94f else if (back) 1.04f else 0.98f)) togetherWith
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90)) using
                androidx.compose.animation.SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 520f) }
        },
        contentAlignment = Alignment.TopCenter,
        label = "colorView",
    ) { shownView ->
    when (shownView) {
        ColorView.Presets -> FlowRow(Modifier.fillMaxWidth()) {
            for (p in presets) PanelDot(p, sameColor(p, chosen), onTap = { pick(p) })
            for (p in pinned) {
                Box(Modifier.onGloballyPositioned { dotRects[p] = it.boundsInWindow() }) {
                    PanelDot(p, sameColor(p, chosen), onTap = { pick(p) }, onLongPress = { removing = p })
                }
            }
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable { openGrid() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.AddCircleOutline, "More colors", Modifier.size(24.dp), tint = c.text2) }
        }
        else -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Disc("Back to presets", { view = ColorView.Presets }) { Icon(Icons.Outlined.ChevronLeft, null, tint = c.text2) }
                Spacer(Modifier.weight(1f))
                Disc("Pick a color from the note", { picking = true }) { Icon(Icons.Outlined.Colorize, null, Modifier.size(20.dp), tint = c.text2) }
            }
            val room = (LocalConfiguration.current.screenHeightDp * 0.35f).dp
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (shownView == ColorView.Grid) {
                    Spectrum(draft, Modifier.widthIn(max = room * 1.3f)) { choose(it) }
                } else {
                    ColorWheel(draft ?: chosen ?: 0xFF000000.toInt(), Modifier.widthIn(max = room).padding(horizontal = 16.dp)) { choose(it) }
                }
            }
            AddRow(
                draft = draft, chosen = chosen, replacing = replacing, wheel = shownView == ColorView.Wheel, hex = hex,
                onHex = { t ->
                    hex = t
                    val clean = t.replace("#", "").trim()
                    val v = if (clean.length == 6) clean.toIntOrNull(16) else null
                    if (v != null) choose(0xFF000000.toInt() or v, setHex = false)
                },
                onAdd = { add() },
                onToggle = { view = if (view == ColorView.Wheel) ColorView.Grid else ColorView.Wheel },
            )
        }
    }
    }
    if (fill != null) {
        Spacer(Modifier.height(12.dp))
        var on by remember { mutableStateOf(fill.on) }
        var opacity by remember { mutableStateOf(fill.opacity) }
        PanelSwitchRow("Fill Color", on, { v -> on = v; fill.setOn(v) })
        if (on) PanelSliderRow("Opacity", opacity, { v -> opacity = v; fill.setOpacity(v) })
    }

    val r = removing
    BnAppleMenu(
        visible = r != null,
        anchor = r?.let { dotRects[it] } ?: Rect.Zero,
        entries = listOf(BnMenuItem("Remove color", icon = Icons.Outlined.DeleteOutline, destructive = true, onTap = {
            setPinned(pinned.filterNot { it == r })
        })),
        onDismiss = { removing = null },
    )
    if (picking) EyeDropper(onPicked = { v -> picking = false; choose(v) }, onCancel = { picking = false })
}

/** A preset: 22 dp in a 36 dp slot; chosen sits on a soft 30 dp disc. */
@Composable
private fun PanelDot(color: Int, selected: Boolean, onTap: () -> Unit, onLongPress: (() -> Unit)? = null) {
    val c = BnTheme.colors
    val col = Color(opaque(color))
    Box(
        Modifier.size(36.dp).pointerInput(color, onLongPress != null) {
            detectTapGestures(
                onTap = { onTap() },
                onLongPress = onLongPress?.let { f -> { _: Offset -> f() } },
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(if (selected) 30.dp else 22.dp)
                .background(if (selected) c.sunkenSoft else Color.Transparent, CircleShape)
                .padding(if (selected) 4.dp else 0.dp),
        ) {
            Box(Modifier.fillMaxSize().background(col, CircleShape).border(0.8.dp, c.faint.copy(alpha = 0.5f), CircleShape))
        }
    }
}

/** A round button on a soft disc (back, pipette). */
@Composable
private fun Disc(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(BnTheme.colors.previewBg).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * Greys down the left, then 12 hues from dark to light. Drawn as one picture with each cell's
 * edges on whole pixels, so no thin dark seams show between rows (separate boxes of fractional
 * size let the panel show through).
 */
@Composable
private fun Spectrum(chosen: Int?, modifier: Modifier, onPick: (Int) -> Unit) {
    val rows = 10
    val cols = 13
    fun colorOf(r: Int, h: Int): Int =
        if (h < 0) ColorUtils.HSLToColor(floatArrayOf(0f, 0f, 1f - r / (rows - 1f)))
        else ColorUtils.HSLToColor(floatArrayOf(h * 30f, 0.85f, 0.12f + r / (rows - 1f) * 0.8f))
    Canvas(
        modifier.fillMaxWidth().aspectRatio(cols / rows.toFloat()).clip(RoundedCornerShape(10.dp))
            .pointerInput(Unit) {
                detectTapGestures { p ->
                    val c = (p.x / size.width * cols).toInt().coerceIn(0, cols - 1)
                    val r = (p.y / size.height * rows).toInt().coerceIn(0, rows - 1)
                    onPick(colorOf(r, c - 1))
                }
            },
    ) {
        fun edgeX(i: Int) = kotlin.math.round(size.width * i / cols)
        fun edgeY(i: Int) = kotlin.math.round(size.height * i / rows)
        var sel: androidx.compose.ui.geometry.Rect? = null
        for (r in 0 until rows) for (c in 0 until cols) {
            val v = colorOf(r, c - 1)
            val l = edgeX(c); val t = edgeY(r); val rr = edgeX(c + 1); val bb = edgeY(r + 1)
            // a hair wider and taller than the cell, so neighbours overlap instead of leaving a gap
            drawRect(Color(v), Offset(l, t), Size(rr - l + 0.5f, bb - t + 0.5f))
            if (sameColor(v, chosen)) sel = androidx.compose.ui.geometry.Rect(l, t, rr, bb)
        }
        sel?.let { cell ->
            val w = 2.5.dp.toPx()
            drawRoundRect(Color.White, Offset(cell.left + w / 2, cell.top + w / 2), Size(cell.width - w, cell.height - w), CornerRadius(3.dp.toPx()), style = Stroke(w))
            drawRect(Color.Black.copy(alpha = 0.38f), Offset(cell.left + w, cell.top + w), Size(cell.width - 2 * w, cell.height - 2 * w), style = Stroke(1.dp.toPx()))
        }
    }
}

/** The colour chosen with a + to add it, its hex, and the grid or wheel switch. */
@Composable
private fun AddRow(
    draft: Int?, chosen: Int?, replacing: Boolean, wheel: Boolean, hex: String,
    onHex: (String) -> Unit, onAdd: () -> Unit, onToggle: () -> Unit,
) {
    val c = BnTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                .clickable(enabled = draft != null && !replacing, onClick = onAdd).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(34.dp)) {
                Box(
                    Modifier.align(Alignment.BottomStart).size(30.dp)
                        .background(draft?.let { Color(it) } ?: c.previewBg, CircleShape)
                        .border(1.dp, c.faint.copy(alpha = 0.4f), CircleShape),
                )
                if (!replacing) Box(
                    Modifier.align(Alignment.TopEnd).offset(2.dp, (-2).dp).size(16.dp)
                        .background(c.accent, CircleShape).border(1.5.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Lucide.Plus, null, Modifier.size(11.dp), tint = Color.White) }
            }
            Text(
                if (replacing) "Changing this color" else "Add to Presets", maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = 14.sp, color = if (draft == null) c.muted else c.text),
            )
        }
        BasicTextField(
            hex, onHex, singleLine = true,
            textStyle = TextStyle(fontSize = 13.sp, color = c.text, textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            modifier = Modifier.width(108.dp),
            decorationBox = { field ->
                Box(Modifier.background(c.previewBg, RoundedCornerShape(20.dp)).padding(horizontal = 10.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                    if (hex.isEmpty()) Text("HEX", style = TextStyle(fontSize = 13.sp, color = c.muted))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (hex.isNotEmpty()) Text("HEX ", style = TextStyle(fontSize = 13.sp, color = c.muted))
                        field()
                    }
                }
            },
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.size(34.dp).clip(CircleShape).clickable(onClickLabel = if (wheel) "Color grid" else "Color wheel", onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            if (wheel) Icon(Icons.Rounded.GridView, null, tint = c.text2)
            else {
                val panel = c.surface
                val dot = Color(draft ?: chosen ?: 0xFF000000.toInt())
                Canvas(Modifier.size(34.dp)) {
                    drawCircle(Brush.sweepGradient(HueStops), size.minDimension / 2)
                    drawCircle(panel, size.minDimension / 2 - 3.5.dp.toPx())
                    drawCircle(dot, 6.5.dp.toPx())
                }
            }
        }
    }
}

private val HueStops = listOf(
    Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00), Color(0xFF00FFFF),
    Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
)

// ---- the wheel ---------------------------------------------------------------------------------

private val WheelStops = (0..36).map { Color(android.graphics.Color.HSVToColor(floatArrayOf((it * 10f) % 360f, 1f, 1f))) }

/** A hue ring round a saturation/brightness square; drags start on whichever part was touched. */
@Composable
private fun ColorWheel(color: Int, modifier: Modifier, onChanged: (Int) -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) } }
    var tick by remember { mutableStateOf(0) }
    var onRing by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(color) {
        val now = android.graphics.Color.HSVToColor(hsv)
        if (!sameColor(now, color)) { android.graphics.Color.colorToHSV(color, hsv); tick++ }
    }
    val view = LocalView.current
    val change = rememberUpdatedState(onChanged)
    val density = LocalDensity.current
    val ring = with(density) { 24.dp.toPx() }
    val gap = with(density) { 12.dp.toPx() }
    Canvas(
        modifier.aspectRatio(1f).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = minOf(size.width, size.height) / 2f
                fun touch(p: Offset) {
                    val d = p - center
                    if (onRing == true) {
                        hsv[0] = ((Math.toDegrees(atan2(d.y, d.x).toDouble()) + 360.0) % 360.0).toFloat()
                    } else {
                        val half = (radius - ring - gap) / sqrt(2f)
                        hsv[1] = ((d.x + half) / (2 * half)).coerceIn(0f, 1f)
                        hsv[2] = 1f - ((d.y + half) / (2 * half)).coerceIn(0f, 1f)
                    }
                    tick++
                    change.value(android.graphics.Color.HSVToColor(hsv))
                }
                onRing = (down.position - center).getDistance() > radius - ring - gap / 2
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                touch(down.position)
                down.consume()
                while (true) {
                    val ch = awaitPointerEvent().changes.first()
                    if (!ch.pressed) break
                    touch(ch.position)
                    ch.consume()
                }
                onRing = null
            }
        },
    ) {
        if (tick < 0) return@Canvas // redraws when the knobs move
        val center = this.center
        val radius = size.minDimension / 2
        val ringR = radius - ring / 2
        drawCircle(Color.Black.copy(alpha = 0.12f), ringR + 1.5f, center.copy(y = center.y + 1.5f), style = Stroke(ring + 2f))
        drawCircle(Brush.sweepGradient(WheelStops, center), ringR, center, style = Stroke(ring))
        val half = (radius - ring - gap) / sqrt(2f)
        val sq = Rect(center.x - half, center.y - half, center.x + half, center.y + half)
        val rr = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(sq, CornerRadius(12.dp.toPx()))) }
        drawRoundRect(Color.Black.copy(alpha = 0.12f), sq.topLeft + Offset(0f, 2f), sq.size, CornerRadius(12.dp.toPx()))
        val pure = Color(android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], 1f, 1f)))
        clipPath(rr) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, pure), sq.left, sq.right), sq.topLeft, sq.size)
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), sq.top, sq.bottom), sq.topLeft, sq.size)
        }
        fun knob(at: Offset, r: Float, col: Color, held: Boolean) {
            val k = if (held) r * 1.3f else r
            drawCircle(Color.Black.copy(alpha = 0.25f), k + 1f, at + Offset(0f, 1.5f))
            drawCircle(col, k, at)
            drawCircle(Color.White, k, at, style = Stroke(3.dp.toPx()))
        }
        val a = Math.toRadians(hsv[0].toDouble())
        knob(Offset(center.x + cos(a).toFloat() * ringR, center.y + sin(a).toFloat() * ringR), ring / 2 - 2.dp.toPx(), pure, onRing == true)
        knob(Offset(sq.left + hsv[1] * sq.width, sq.top + (1 - hsv[2]) * sq.height), 10.dp.toPx(), Color(android.graphics.Color.HSVToColor(hsv)), onRing == false)
    }
}

// ---- the pipette -------------------------------------------------------------------------------

private tailrec fun Context.activity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** A still of the app's window (the note as it looks now), or null. */
private suspend fun capture(activity: android.app.Activity): Bitmap? = suspendCancellableCoroutine { k ->
    val window = activity.window
    val v = window.decorView
    if (v.width <= 0 || v.height <= 0) { k.resume(null); return@suspendCancellableCoroutine }
    val bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
    try {
        PixelCopy.request(window, bmp, { r -> k.resume(if (r == PixelCopy.SUCCESS) bmp else null) }, Handler(Looper.getMainLooper()))
    } catch (_: IllegalArgumentException) {
        k.resume(null)
    }
}

/**
 * BadNotes' ScreenColorPicker: the note held still, a loupe over the finger magnifying the
 * pixels under it, and a pill at the top; lifting the finger picks the colour.
 */
@Composable
private fun EyeDropper(onPicked: (Int) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(Unit) {
        val a = context.activity()
        val b = a?.let { capture(it) }
        if (b == null) onCancel() else shot = b
    }
    val bmp = shot ?: return
    val image = remember(bmp) { bmp.asImageBitmap() }
    Dialog(onCancel, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w -> LaunchedEffect(w) { w.setDimAmount(0f) } }
        val view = LocalView.current
        val density = LocalDensity.current
        var box by remember { mutableStateOf(IntSize.Zero) }
        var at by remember { mutableStateOf<Offset?>(null) }
        var picked by remember { mutableStateOf<Int?>(null) }
        fun colorAt(p: Offset): Int? {
            if (box.width == 0 || box.height == 0) return null
            val x = (p.x * bmp.width / box.width).toInt().coerceIn(0, bmp.width - 1)
            val y = (p.y * bmp.height / box.height).toInt().coerceIn(0, bmp.height - 1)
            return bmp.getPixel(x, y)
        }
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.54f)).onSizeChanged { box = it }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        fun move(p: Offset) {
                            at = p
                            val v = colorAt(p)
                            if (v != null && v != picked) { picked = v; view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
                        }
                        move(down.position)
                        while (true) {
                            val ch = awaitPointerEvent().changes.first()
                            if (!ch.pressed) break
                            move(ch.position)
                            ch.consume()
                        }
                        picked?.let(onPicked)
                    }
                },
        ) {
            androidx.compose.foundation.Image(image, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds)
            val p = at
            val col = picked
            if (p != null && col != null) {
                val loupe = with(density) { 112.dp.toPx() }
                val above = with(density) { 36.dp.toPx() }
                val cy = if (p.y - above - loupe > 0) p.y - above - loupe / 2 else p.y + above + loupe / 2
                val cx = p.x.coerceIn(loupe / 2, box.width - loupe / 2)
                Canvas(Modifier.fillMaxSize()) {
                    val centre = Offset(cx, cy)
                    val r = loupe / 2
                    drawCircle(Color.Black.copy(alpha = 0.38f), r + 3.dp.toPx(), centre + Offset(0f, 2.dp.toPx()))
                    val zoom = 6f * bmp.width / box.width.coerceAtLeast(1)
                    val sx = p.x * bmp.width / box.width
                    val sy = p.y * bmp.height / box.height
                    clipPath(Path().apply { addOval(Rect(centre, r)) }) {
                        drawRect(Color.White, Offset(cx - r, cy - r), Size(loupe, loupe))
                        drawIntoCanvas { cv ->
                            val nc = cv.nativeCanvas
                            nc.save()
                            nc.translate(cx, cy)
                            nc.scale(zoom * box.width / bmp.width, zoom * box.width / bmp.width)
                            nc.translate(-sx - 0.5f, -sy - 0.5f)
                            nc.drawBitmap(bmp, 0f, 0f, android.graphics.Paint().apply { isFilterBitmap = false })
                            nc.restore()
                        }
                        val cell = 10.dp.toPx()
                        val light = Color(col).luminance() > 0.5f
                        drawRect(if (light) Color.Black else Color.White, Offset(cx - cell / 2, cy - cell / 2), Size(cell, cell), style = Stroke(1.dp.toPx()))
                    }
                    drawCircle(Color(col), r - 4.dp.toPx(), centre, style = Stroke(8.dp.toPx()))
                    drawCircle(Color.White, r, centre, style = Stroke(2.dp.toPx()))
                }
            }
            Row(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 12.dp)
                    .background(Color.Black.copy(alpha = 0.87f), RoundedCornerShape(24.dp))
                    .padding(start = 16.dp, top = 8.dp, end = 6.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(18.dp).background(col?.let { Color(it) } ?: Color.Transparent, CircleShape).border(1.5.dp, Color.White, CircleShape))
                Spacer(Modifier.width(10.dp))
                Text("Drag to a color, then lift", style = TextStyle(color = Color.White, fontSize = 13.sp))
                Spacer(Modifier.width(4.dp))
                Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Cancel", onClick = onCancel),
                    contentAlignment = Alignment.Center,
                ) { Icon(Lucide.X, null, Modifier.size(18.dp), tint = Color.White) }
            }
        }
    }
}

// ---- kept between notes -------------------------------------------------------------------------

/** The bar's colour rows, each row's colour in use, and the saved colours. */
object ColorPrefs {
    private const val FILE = "colors"
    private val keys = listOf("pen", "highlighter", "pencil", "shapes", "tape", "text", "sticky") + com.badnotes.ink.model.PEN_KINDS.map { it.name }

    private fun ints(s: String?) = s?.split(',')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()

    fun load(context: Context, s: ToolState): ToolState {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val rows = keys.mapNotNull { k -> ints(p.getString("row_$k", null)).takeIf { it.isNotEmpty() }?.let { k to it } }.toMap()
        val now = keys.mapNotNull { k -> if (p.contains("now_$k")) k to p.getInt("now_$k", 0) else null }.toMap()
        return s.copy(colorRows = rows, colorNow = now, pinnedColors = ints(p.getString("pinned", null)))
    }

    fun changed(a: ToolState, b: ToolState) = a.colorRows != b.colorRows || a.colorNow != b.colorNow || a.pinnedColors != b.pinnedColors

    fun save(context: Context, s: ToolState) {
        val e = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        for ((k, v) in s.colorRows) e.putString("row_$k", v.joinToString(","))
        for ((k, v) in s.colorNow) e.putInt("now_$k", v)
        e.putString("pinned", s.pinnedColors.joinToString(","))
        e.apply()
    }
}
