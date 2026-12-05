package com.badnotes.ink.ui.editor

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import com.badnotes.ink.ui.components.BnM3DropdownMenu as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The Zoom Window's bar, on top of its panel: ◀ ▶ (along the line), ↵ (next line), zoom − % +,
 * Auto-advance, and ✕.
 */
@Composable
fun ZoomBar(
    percent: Int,
    autoAdvance: Boolean,
    onLeft: () -> Unit,
    onRight: () -> Unit,
    onNextLine: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onAutoAdvance: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // BadNotes: the sunken grey, raised 12
    Surface(modifier, color = com.badnotes.ink.ui.theme.BnTheme.colors.sunken, shadowElevation = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onLeft) { Icon(Icons.Filled.ChevronLeft, "Move left") }
            IconButton(onClick = onRight) { Icon(Icons.Filled.ChevronRight, "Move right") }
            IconButton(onClick = onNextLine) { Icon(Icons.AutoMirrored.Filled.KeyboardReturn, "Next line") }
            FilterChip(autoAdvance, onClick = { onAutoAdvance(!autoAdvance) }, label = { Text("Auto-advance") }, modifier = Modifier.padding(start = 4.dp))
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onZoomOut) { Icon(Icons.Filled.Remove, "Zoom out") }
            Text("$percent%", style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = onZoomIn) { Icon(Icons.Filled.Add, "Zoom in") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
        }
    }
}

/** The ruler tapped twice: Set angle, Center on screen, units, Hide. */
@Composable
fun RulerMenu(
    at: Offset,
    inches: Boolean,
    onAngle: () -> Unit,
    onCenter: () -> Unit,
    onHide: () -> Unit,
    onUnits: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            DropdownMenuItem(text = { Text("Set angle…") }, onClick = onAngle)
            DropdownMenuItem(text = { Text("Center on screen") }, onClick = onCenter)
            DropdownMenuItem(text = { Text(if (inches) "Measure in cm" else "Measure in inches") }, onClick = onUnits)
            DropdownMenuItem(text = { Text("Hide ruler") }, onClick = onHide)
        }
    }
}

/**
 * BadNotes' page slider: a handle on the right edge (the bottom when pages run sideways) to drag
 * through the note; while dragging it turns accent and shows "N / M". A tap opens Go to page.
 * Hidden when the whole note fits on screen.
 */
@Composable
fun PageSlider(
    view: com.badnotes.ink.render.InkCanvasView?,
    viewTick: Int,
    page: Int,
    pageCount: Int,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val v = view ?: return
    if (viewTick < 0) return // re-read as the view moves
    val f = v.scrollFraction() ?: return
    val sideways = v.scrollsSideways
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    val density = androidx.compose.ui.platform.LocalDensity.current
    var dragging by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var track by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val margin = with(density) { 8.dp.toPx() }
    val handleLong = with(density) { 60.dp.toPx() }
    val room = (track - 2 * margin - handleLong).coerceAtLeast(1f)
    val at = margin + f * room
    Box(
        modifier.then(
            Modifier.fillMaxSize(),
        ).onSizeChanged { track = if (sideways) it.width else it.height },
    ) {
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
        Box(
            Modifier
                .align(if (sideways) Alignment.BottomStart else Alignment.TopEnd)
                .offset { if (sideways) IntOffset(at.roundToInt(), -2.dp.roundToPx()) else IntOffset(-2.dp.roundToPx(), at.roundToInt()) }
                .size(if (sideways) 60.dp else 28.dp, if (sideways) 28.dp else 60.dp)
                .shadow(if (dragging) 4.dp else 1.dp, shape)
                .background(if (dragging) c.accent else c.surface.copy(alpha = 0.85f), shape)
                .border(1.dp, if (dragging) c.accent else c.hairline, shape)
                .pointerInput(v, track) {
                    var pos = 0f
                    detectDragGestures(
                        onDragStart = { dragging = true; pos = at },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { ch, d ->
                        ch.consume()
                        pos = (pos + if (sideways) d.x else d.y).coerceIn(margin, margin + room)
                        v.scrollToFraction((pos - margin) / room)
                    }
                }
                .clickable(onClick = onTap),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.UnfoldMore, "Scroll through the note",
                Modifier.size(20.dp).rotate(if (sideways) 90f else 0f),
                tint = if (dragging) Color.White else c.muted,
            )
        }
        if (dragging) {
            Box(
                Modifier
                    .align(if (sideways) Alignment.BottomStart else Alignment.TopEnd)
                    .offset {
                        if (sideways) IntOffset(at.roundToInt(), -(28 + 14).dp.roundToPx())
                        else IntOffset(-(28 + 10).dp.roundToPx(), (at + 14.dp.toPx()).roundToInt())
                    }
                    .shadow(2.dp, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .background(c.surface, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) { Text("${page + 1} / $pageCount", style = com.badnotes.ink.ui.theme.BnType.body.copy(color = c.text)) }
        }
    }
}

/**
 * BadNotes' "pull to add a page" pill, at the end the note is pulled past: a ring fills as it is
 * pulled; once full, letting go adds a page.
 */
@Composable
fun AddPagePill(progress: Float, ready: Boolean, sideways: Boolean, modifier: Modifier = Modifier) {
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    androidx.compose.animation.AnimatedVisibility(
        progress > 0f, modifier,
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(com.badnotes.ink.ui.theme.BnMotion.FAST)),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(com.badnotes.ink.ui.theme.BnMotion.FAST)),
    ) {
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(999.dp)
        Row(
            Modifier.height(44.dp)
                .shadow(6.dp, shape, ambientColor = Color(0x29000000), spotColor = Color(0x29000000))
                .background(if (ready) c.accentTint else c.surface, shape)
                .border(1.dp, if (ready) c.accent.copy(alpha = 0.35f) else c.hairline, shape)
                .padding(start = 6.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Canvas(Modifier.size(32.dp)) {
                    val w = 2.5.dp.toPx()
                    drawCircle(c.hairline, size.minDimension / 2 - w / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                    drawArc(
                        c.accent, -90f, 360f * progress, false,
                        topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                        size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                    )
                }
                Icon(Icons.Filled.Add, null, Modifier.size(if (ready) 16.dp else 14.dp), tint = if (ready) c.accent else c.text2)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                if (ready) "Release to add a page" else if (sideways) "Pull left to add a page" else "Pull up to add a page",
                style = com.badnotes.ink.ui.theme.BnType.body.copy(color = c.text, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
            )
        }
    }
}
