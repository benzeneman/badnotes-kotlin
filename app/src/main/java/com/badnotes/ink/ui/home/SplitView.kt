package com.badnotes.ink.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.badnotes.ink.data.NoteInfo
import com.badnotes.ink.data.NoteRepository

/** Picks a note to open beside the one open (Split View); [exclude] is that one. */
@Composable
fun NotePickerDialog(exclude: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var notes by remember { mutableStateOf<List<NoteInfo>?>(null) }
    LaunchedEffect(Unit) { notes = NoteRepository(context).list().filter { it.id != exclude }.sortedByDescending { it.updated } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open beside this note") },
        text = {
            val list = notes
            when {
                list == null -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                list.isEmpty() -> Text("No other notes yet.")
                else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.id }) { n ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(n.id) }.padding(vertical = 10.dp, horizontal = 4.dp)) {
                            Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text("${n.pageCount} pages${if (n.isPdf) " · PDF" else ""}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Two things side by side (Split View): [start] and [end], with a handle between them that
 * drags to share the width (from a fifth to four fifths each side).
 *
 * While the handle moves only it moves (placed in the layout pass, nothing recomposed), over a
 * plain veil of both panes; the panes take their new widths once, when it is let go, and the
 * veil fades off them. Resizing the notes' canvases on every frame of the drag flickered.
 */
@Composable
fun SplitPanes(start: @Composable () -> Unit, end: @Composable () -> Unit) {
    var fraction by remember { mutableFloatStateOf(0.5f) }
    val live = remember { mutableFloatStateOf(0.5f) }
    var dragging by remember { mutableStateOf(false) }
    // starts covered: the panes open under it and it fades off them (also after a resize)
    val veil = remember { androidx.compose.animation.core.Animatable(1f) }
    var settle by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(dragging, settle) {
        if (dragging) veil.animateTo(1f, androidx.compose.animation.core.tween(90))
        else {
            // the panes lay out and draw at their new size under the veil first
            repeat(3) { androidx.compose.runtime.withFrameNanos { } }
            veil.animateTo(0f, androidx.compose.animation.core.tween(180))
        }
    }
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    val density = LocalDensity.current
    val handle = with(density) { 12.dp.roundToPx() }
    // the panes' shared width, from the last measure (not state: read by draw and drag only)
    val availBox = remember { floatArrayOf(1f) }
    androidx.compose.ui.layout.Layout(
        content = {
            Box { start() }
            Box { end() }
            androidx.compose.foundation.Canvas(Modifier) {
                val a = veil.value
                if (a <= 0f) return@Canvas
                val x = availBox[0] * live.floatValue
                val hw = handle.toFloat()
                val inset = 18.dp.toPx()
                val r = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx())
                fun pane(l: Float, rr: Float) {
                    if (rr - l < 1f) return
                    drawRect(c.desk.copy(alpha = a), androidx.compose.ui.geometry.Offset(l, 0f), androidx.compose.ui.geometry.Size(rr - l, size.height))
                    val w = (rr - l - 2 * inset).coerceAtLeast(0f)
                    drawRoundRect(
                        c.surface.copy(alpha = a), androidx.compose.ui.geometry.Offset(l + inset, inset),
                        androidx.compose.ui.geometry.Size(w, size.height - 2 * inset), r,
                    )
                    drawRoundRect(
                        c.hairline.copy(alpha = a), androidx.compose.ui.geometry.Offset(l + inset, inset),
                        androidx.compose.ui.geometry.Size(w, size.height - 2 * inset), r,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
                    )
                }
                pane(0f, x)
                pane(x + hw, size.width)
            }
            Box(
                Modifier.background(c.sunken)
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { live.floatValue = fraction; dragging = true },
                            onDragEnd = { fraction = live.floatValue; dragging = false; settle++ },
                            onDragCancel = { fraction = live.floatValue; dragging = false; settle++ },
                        ) { change, dx ->
                            change.consume()
                            live.floatValue = (live.floatValue + dx / availBox[0]).coerceIn(0.2f, 0.8f)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(4.dp, 36.dp).background(c.hairline, RoundedCornerShape(2.dp)))
            }
        },
        modifier = Modifier.fillMaxSize().background(c.sunken),
    ) { ms, cons ->
        val w = cons.maxWidth
        val h = cons.maxHeight
        val room = (w - handle).coerceAtLeast(0)
        availBox[0] = room.toFloat()
        val sw = (room * fraction).toInt()
        val fixed = { pw: Int -> androidx.compose.ui.unit.Constraints.fixed(pw.coerceAtLeast(0), h) }
        val sp = ms[0].measure(fixed(sw))
        val ep = ms[1].measure(fixed(room - sw))
        val vp = ms[2].measure(fixed(w))
        val hp = ms[3].measure(fixed(handle))
        layout(w, h) {
            sp.place(0, 0)
            ep.place(sw + handle, 0)
            vp.place(0, 0)
            // read here (placement only): the handle follows the finger without a re-measure
            hp.place((room * (if (dragging) live.floatValue else fraction)).toInt(), 0)
        }
    }
}
