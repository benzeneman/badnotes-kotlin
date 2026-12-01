package com.badnotes.ink.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.ImageItem
import kotlin.math.roundToInt

/**
 * Crop a picture: drag the box's corners/sides (Rectangle) or draw an outline (Freehand). The
 * whole picture is always shown, dimmed outside what will show, so a crop can be widened again
 * or reset: nothing is cut from the file. [onDone] gets the part (0..1 of the whole picture)
 * and, for freehand, the outline (0..1 of that part).
 */
@Composable
fun CropDialog(img: ImageItem, onDone: (crop: Bounds, clip: FloatArray?) -> Unit, onDismiss: () -> Unit) {
    val bmp = img.bitmap
    // Everything 0..1 of the whole picture.
    var rect by remember { mutableStateOf(img.crop) }
    var outline by remember {
        mutableStateOf(
            img.clip?.let { c -> List(c.size / 2) { Offset(img.crop.left + c[2 * it] * img.crop.width, img.crop.top + c[2 * it + 1] * img.crop.height) } }
                ?: emptyList(),
        )
    }
    var freehand by remember { mutableStateOf(img.clip != null) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(24.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Crop", style = MaterialTheme.typography.titleMedium)
                    FilterChip(selected = !freehand, onClick = { freehand = false }, label = { Text("Rectangle") })
                    FilterChip(selected = freehand, onClick = { freehand = true }, label = { Text("Freehand") })
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { rect = ImageItem.FULL; outline = emptyList(); freehand = false }) { Text("Reset") }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(onClick = {
                        val free = if (freehand) freehandCrop(outline) else null
                        if (free != null) onDone(free.first, free.second) else onDone(rect, null)
                    }) { Text("Done") }
                }
                if (bmp == null) {
                    Text("The picture is still loading.", Modifier.padding(16.dp))
                    return@Column
                }
                val image = remember(bmp) { bmp.asImageBitmap() }
                // Where the picture sits in the area (fitted, centred), updated on layout.
                var fit by remember { mutableStateOf(Rect.Zero) }
                var handle by remember { mutableStateOf(-1) }
                Box(
                    Modifier.fillMaxWidth().weight(1f).background(Color(0xFF202124))
                        .pointerInput(freehand) {
                            if (freehand) {
                                detectDragGestures(
                                    onDragStart = { o -> outline = listOf(norm(o, fit)) },
                                    onDrag = { ch, _ -> outline = outline + norm(ch.position, fit) },
                                )
                            } else {
                                detectDragGestures(
                                    onDragStart = { o -> handle = cropHandle(o, rect, fit, 28.dp.toPx()) },
                                    onDragEnd = { handle = -1 },
                                    onDrag = { ch, d ->
                                        if (handle >= 0 && fit.width > 0f) {
                                            rect = dragCrop(rect, handle, d.x / fit.width, d.y / fit.height)
                                        }
                                    },
                                )
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val k = minOf(size.width / image.width, size.height / image.height)
                        val w = image.width * k
                        val h = image.height * k
                        val r = Rect(Offset((size.width - w) / 2, (size.height - h) / 2), Size(w, h))
                        if (r != fit) fit = r
                        drawImage(
                            image, dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()),
                            dstSize = IntSize(w.roundToInt(), h.roundToInt()), alpha = 0.35f,
                        )
                        // What will show: full strength inside the crop.
                        val shown = Path()
                        if (freehand && outline.size >= 3) {
                            shown.moveTo(r.left + outline[0].x * w, r.top + outline[0].y * h)
                            for (p in outline.drop(1)) shown.lineTo(r.left + p.x * w, r.top + p.y * h)
                            shown.close()
                        } else if (!freehand) {
                            shown.addRect(Rect(r.left + rect.left * w, r.top + rect.top * h, r.left + rect.right * w, r.top + rect.bottom * h))
                        }
                        clipPath(shown) {
                            drawImage(image, dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()))
                        }
                        if (freehand) {
                            if (outline.size >= 2) {
                                val line = Path()
                                line.moveTo(r.left + outline[0].x * w, r.top + outline[0].y * h)
                                for (p in outline.drop(1)) line.lineTo(r.left + p.x * w, r.top + p.y * h)
                                drawPath(line, Color.White, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))))
                            }
                        } else {
                            val cr = Rect(r.left + rect.left * w, r.top + rect.top * h, r.left + rect.right * w, r.top + rect.bottom * h)
                            drawRect(Color.White, cr.topLeft, cr.size, style = Stroke(2.dp.toPx()))
                            for (p in handlePoints(cr)) drawCircle(Color.White, 9.dp.toPx(), p)
                        }
                    }
                }
                Text(
                    if (freehand) "Draw around the part to keep." else "Drag the corners or sides.",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** A drawn outline → its box (0..1 of the picture) and the outline in 0..1 of that box; null if too small. */
private fun freehandCrop(outline: List<Offset>): Pair<Bounds, FloatArray>? {
    if (outline.size < 3) return null
    val l = outline.minOf { it.x }
    val t = outline.minOf { it.y }
    val r = outline.maxOf { it.x }
    val b = outline.maxOf { it.y }
    if (r - l < 0.01f || b - t < 0.01f) return null
    val clip = FloatArray(outline.size * 2)
    outline.forEachIndexed { i, p ->
        clip[2 * i] = (p.x - l) / (r - l)
        clip[2 * i + 1] = (p.y - t) / (b - t)
    }
    return Bounds(l, t, r, b) to clip
}

/** Screen point → 0..1 of the picture at [fit]. */
private fun norm(o: Offset, fit: Rect) =
    if (fit.width <= 0f) Offset.Zero else Offset(((o.x - fit.left) / fit.width).coerceIn(0f, 1f), ((o.y - fit.top) / fit.height).coerceIn(0f, 1f))

/** Corners TL TR BR BL, then side middles top, right, bottom, left. */
private fun handlePoints(r: Rect) = listOf(
    r.topLeft, r.topRight, r.bottomRight, r.bottomLeft,
    Offset(r.center.x, r.top), Offset(r.right, r.center.y), Offset(r.center.x, r.bottom), Offset(r.left, r.center.y),
)

/** Handle of the crop box under [o] (see [handlePoints]), 8 = inside (move it), or -1. */
private fun cropHandle(o: Offset, crop: Bounds, fit: Rect, reach: Float): Int {
    val cr = Rect(fit.left + crop.left * fit.width, fit.top + crop.top * fit.height, fit.left + crop.right * fit.width, fit.top + crop.bottom * fit.height)
    val pts = handlePoints(cr)
    val i = pts.indices.minByOrNull { (pts[it] - o).getDistance() } ?: return -1
    if ((pts[i] - o).getDistance() <= reach) return i
    return if (cr.contains(o)) 8 else -1
}

/** The crop box with handle [h] moved by (dx, dy) (0..1 of the picture), kept inside it. */
private fun dragCrop(c: Bounds, h: Int, dx: Float, dy: Float): Bounds {
    val min = 0.05f
    if (h == 8) {
        val mx = dx.coerceIn(-c.left, 1f - c.right)
        val my = dy.coerceIn(-c.top, 1f - c.bottom)
        return c.offset(mx, my)
    }
    var l = c.left; var t = c.top; var r = c.right; var b = c.bottom
    val left = h == 0 || h == 3 || h == 7
    val right = h == 1 || h == 2 || h == 5
    val top = h == 0 || h == 1 || h == 4
    val bottom = h == 2 || h == 3 || h == 6
    if (left) l = (l + dx).coerceIn(0f, r - min)
    if (right) r = (r + dx).coerceIn(l + min, 1f)
    if (top) t = (t + dy).coerceIn(0f, b - min)
    if (bottom) b = (b + dy).coerceIn(t + min, 1f)
    return Bounds(l, t, r, b)
}
