package com.badnotes.ink.ui.editor

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.HighlightAlt
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.UnfoldMore
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.badnotes.ink.render.InkCanvasView
import kotlin.math.roundToInt

/** Editor settings kept between notes. */
object EditorPrefs {
    private const val FILE = "editor"

    /** Scrolling direction for notes that don't choose their own. */
    fun horizontal(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("horizontal", false)

    fun setHorizontal(context: Context, on: Boolean) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("horizontal", on).apply()

    /** Reading mode's auto-scroll speed, 0..1. */
    fun scrollSpeed(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getFloat("scrollSpeed", 0.25f)

    fun setScrollSpeed(context: Context, v: Float) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putFloat("scrollSpeed", v).apply()
}

/** Hides the status and navigation bars while [on] (a swipe from the edge shows them for a moment). */
@Composable
fun Immersive(on: Boolean) {
    val view = LocalView.current
    val activity = androidx.activity.compose.LocalActivity.current ?: return
    DisposableEffect(on) {
        val c = WindowCompat.getInsetsController(activity.window, view)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else c.show(WindowInsetsCompat.Type.systemBars())
        onDispose { c.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/**
 * Reading mode's tools (BadNotes), over the page; touches elsewhere go through to it:
 * a bar with Exit, page number, auto-scroll (with its speed) and the focus strip; and the strip
 * itself, a clear band across the dimmed screen that a handle moves.
 */
@Composable
fun ReadingTools(
    view: InkCanvasView?,
    barShown: Boolean,
    pageLabel: String,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var playing by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(EditorPrefs.scrollSpeed(context)) }
    var focus by remember { mutableStateOf(false) }
    var height by remember { mutableFloatStateOf(0f) }
    var bandCenter by remember { mutableFloatStateOf(-1f) }
    val density = LocalDensity.current
    val band = with(density) { 140.dp.toPx() }

    // Auto-scroll: 10..200 dp a second, frame by frame; stops at the end of the note.
    LaunchedEffect(playing, speed) {
        if (!playing) return@LaunchedEffect
        val pxPerSec = with(density) { (10f + (200f - 10f) * speed).dp.toPx() }
        var last = 0L
        while (playing) {
            withFrameNanos { now ->
                if (last != 0L) {
                    val d = pxPerSec * (now - last) / 1e9f
                    if (view?.autoScroll(d) == false) playing = false
                }
                last = now
            }
        }
    }

    Box(modifier.fillMaxSize().onSizeChanged { height = it.height.toFloat(); if (bandCenter < 0f) bandCenter = it.height * 0.4f }) {
        if (focus && height > 0f) {
            val top = (bandCenter - band / 2f).coerceAtLeast(0f)
            val bottom = (bandCenter + band / 2f).coerceAtMost(height)
            Canvas(Modifier.fillMaxSize()) {
                drawRect(Color(0x99000000), size = Size(size.width, top))
                drawRect(Color(0x99000000), topLeft = Offset(0f, bottom), size = Size(size.width, size.height - bottom))
            }
            // The handle at the left moves the strip.
            Box(
                Modifier
                    .offset { IntOffset(with(density) { 8.dp.roundToPx() }, (bandCenter - with(density) { 20.dp.toPx() }).roundToInt()) }
                    .size(40.dp).background(Color.White, CircleShape).border(1.dp, Color(0x33000000), CircleShape)
                    .pointerInput(Unit) {
                        detectVerticalDragGestures { change, dy ->
                            change.consume()
                            bandCenter = (bandCenter + dy).coerceIn(band / 2f, height - band / 2f)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.UnfoldMore, "Move the focus strip") }
        }
        if (barShown) {
            Surface(
                Modifier.align(Alignment.BottomStart).padding(16.dp),
                shape = RoundedCornerShape(28.dp), color = Color(0xE6202124), contentColor = Color.White, shadowElevation = 6.dp,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
                    IconButton(onClick = onExit) { Icon(Icons.Outlined.CloseFullscreen, "Exit reading mode") }
                    if (pageLabel.isNotEmpty()) Text(pageLabel, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 6.dp))
                    IconButton(onClick = { playing = !playing }) {
                        Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "Pause" else "Scroll by itself")
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        playing,
                        enter = androidx.compose.animation.expandHorizontally(androidx.compose.animation.core.tween(140)) +
                            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(140)),
                        exit = androidx.compose.animation.shrinkHorizontally(androidx.compose.animation.core.tween(110)) +
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90)),
                    ) {
                        SpeedSlider(speed, { speed = it; EditorPrefs.setScrollSpeed(context, it) })
                    }
                    IconButton(onClick = { focus = !focus }) {
                        Icon(Icons.Outlined.HighlightAlt, "Focus strip", tint = if (focus) Color(0xFF8AB4F8) else Color.White)
                    }
                }
            }
        }
    }
}

/** "Scrolling Direction" (BadNotes): Vertical or Horizontal for this note, and optionally for new notes. */
@Composable
fun ScrollDirectionDialog(horizontal: Boolean, onPick: (horizontal: Boolean, forAll: Boolean) -> Unit, onDismiss: () -> Unit) {
    var pick by remember { mutableStateOf(horizontal) }
    var forAll by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Scrolling Direction") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DirectionCard("Vertical", Icons.Outlined.SwapVert, !pick, Modifier.weight(1f)) { pick = false }
                    DirectionCard("Horizontal", Icons.Outlined.SwapHoriz, pick, Modifier.weight(1f)) { pick = true }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    if (pick) "Pages side by side; a swipe turns one page." else "Pages one below the other, scrolled continuously.",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray,
                )
                Row(Modifier.fillMaxWidth().clickable { forAll = !forAll }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(forAll, onCheckedChange = { forAll = it })
                    Text("Use for new notes too", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(pick, forAll) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DirectionCard(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = if (selected) com.badnotes.ink.ui.theme.Accent else Color(0x33000000)
    Column(
        modifier.border(if (selected) 2.dp else 1.dp, c, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = if (selected) c else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(32.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * The auto-scroll speed, drawn like iOS' sliders: a slow and a fast glyph at the ends, a thin
 * rounded track filled up to a white knob with a soft shadow; drag or tap anywhere on it.
 */
@Composable
private fun SpeedSlider(value: Float, onChange: (Float) -> Unit) {
    val density = LocalDensity.current
    val knob = with(density) { 22.dp.toPx() }
    val track = with(density) { 4.dp.toPx() }
    var width by remember { mutableFloatStateOf(0f) }
    val latest = androidx.compose.runtime.rememberUpdatedState(onChange)
    fun at(x: Float) = if (width <= knob) 0f else ((x - knob / 2f) / (width - knob)).coerceIn(0f, 1f)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        Icon(Icons.Outlined.Speed, "Slower", Modifier.padding(end = 6.dp).size(14.dp), tint = Color.White.copy(alpha = 0.6f))
        Canvas(
            Modifier.width(140.dp).height(32.dp)
                .onSizeChanged { width = it.width.toFloat() }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        latest.value(at(down.position.x))
                        while (true) {
                            val e = awaitPointerEvent()
                            val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            ch.consume()
                            latest.value(at(ch.position.x))
                        }
                    }
                },
        ) {
            val cy = size.height / 2f
            val x0 = knob / 2f
            val x1 = size.width - knob / 2f
            val kx = x0 + (x1 - x0) * value
            val r = androidx.compose.ui.geometry.CornerRadius(track / 2f)
            drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(x0 - track / 2f, cy - track / 2f), Size(x1 - x0 + track, track), r)
            drawRoundRect(Color.White, Offset(x0 - track / 2f, cy - track / 2f), Size(kx - x0 + track / 2f, track), r)
            drawCircle(Color.Black.copy(alpha = 0.18f), knob / 2f + 1.5f, Offset(kx, cy + 1.5f))
            drawCircle(Color.Black.copy(alpha = 0.08f), knob / 2f + 3f, Offset(kx, cy + 2.5f))
            drawCircle(Color.White, knob / 2f, Offset(kx, cy))
        }
        Icon(Icons.Outlined.Speed, "Faster", Modifier.padding(start = 6.dp).size(20.dp), tint = Color.White)
    }
}
