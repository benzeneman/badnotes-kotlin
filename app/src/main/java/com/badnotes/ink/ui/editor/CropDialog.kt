package com.badnotes.ink.ui.editor

import androidx.compose.animation.slideInVertically
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.ImageItem
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Crop a picture, full screen like a photo editor: Cancel, a Rectangle / Freehand switch and
 * Reset + Done along the top; the picture fitted below with everything outside the crop dimmed.
 * Rectangle: drag the white corner brackets or side bars (or inside, to move it); a thirds grid
 * shows while dragging. Freehand: draw round the part to keep. Nothing is cut from the file, so
 * a crop can be widened again or reset. [onDone] gets the part (0..1 of the whole picture) and,
 * for freehand, the outline (0..1 of that part).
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
    val scope = rememberCoroutineScope()
    // asked to show once only: set on every recomposition it would undo close() at once
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    var closing by remember { mutableStateOf<(() -> Unit)?>(null) }
    // Closes with the fade-out, then runs [then].
    fun close(then: () -> Unit) { if (closing == null) { closing = then; shown.targetState = false } }
    LaunchedEffect(shown.currentState, shown.isIdle) {
        if (!shown.targetState && shown.isIdle) closing?.invoke()
    }
    val resetAnim = remember { Animatable(1f) }
    fun reset() {
        val from = rect
        outline = emptyList()
        freehand = false
        scope.launch {
            resetAnim.snapTo(0f)
            resetAnim.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 520f)) {
                val f = value
                rect = Bounds(
                    from.left + (0f - from.left) * f, from.top + (0f - from.top) * f,
                    from.right + (1f - from.right) * f, from.bottom + (1f - from.bottom) * f,
                )
            }
        }
    }
    val full = rect.left <= 0.001f && rect.top <= 0.001f && rect.right >= 0.999f && rect.bottom >= 0.999f && outline.isEmpty()

    Dialog(
        onDismissRequest = { close(onDismiss) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w -> LaunchedEffect(w) { w.setDimAmount(0f) } }
        AnimatedVisibility(
            shown,
            enter = fadeIn(tween(150, easing = com.badnotes.ink.ui.theme.BnMotion.Ease)) + slideInVertically(tween(150, easing = com.badnotes.ink.ui.theme.BnMotion.Ease)) { it / 24 },
            exit = fadeOut(tween(110)),
        ) {
            Column(Modifier.fillMaxSize().background(CropBg).windowInsetsPadding(WindowInsets.systemBars)) {
                // ---- top bar: Cancel · Rectangle | Freehand · Reset  Done ----
                Box(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 12.dp)) {
                    CropTextButton("Cancel", Modifier.align(Alignment.CenterStart)) { close(onDismiss) }
                    CropSegmented(freehand, { freehand = it }, Modifier.align(Alignment.Center))
                    Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                        CropTextButton("Reset", enabled = !full) { reset() }
                        Spacer(Modifier.width(6.dp))
                        Box(
                            Modifier.height(36.dp).clip(RoundedCornerShape(50)).background(CropDone)
                                .clickable {
                                    val free = if (freehand) freehandCrop(outline) else null
                                    close { if (free != null) onDone(free.first, free.second) else onDone(rect, null) }
                                }
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text("Done", style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)) }
                    }
                }
                if (bmp == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("The picture is still loading.", style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp))
                    }
                    return@Column
                }
                val image = remember(bmp) { bmp.asImageBitmap() }
                // Where the picture sits in the area (fitted, centred), updated on layout.
                var fit by remember { mutableStateOf(Rect.Zero) }
                var handle by remember { mutableIntStateOf(-1) }
                var drawing by remember { mutableStateOf(false) }
                val grid by animateFloatAsState(if (handle >= 0) 1f else 0f, tween(if (handle >= 0) 140 else 260), label = "thirds")
                Box(
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = 28.dp, vertical = 20.dp)
                        .pointerInput(freehand) {
                            if (freehand) {
                                detectDragGestures(
                                    onDragStart = { o -> drawing = true; outline = listOf(norm(o, fit)) },
                                    onDragEnd = { drawing = false },
                                    onDragCancel = { drawing = false },
                                    onDrag = { ch, _ -> outline = outline + norm(ch.position, fit) },
                                )
                            } else {
                                detectDragGestures(
                                    onDragStart = { o -> handle = cropHandle(o, rect, fit, 32.dp.toPx()) },
                                    onDragEnd = { handle = -1 },
                                    onDragCancel = { handle = -1 },
                                    onDrag = { ch, d ->
                                        if (handle >= 0 && fit.width > 0f) {
                                            ch.consume()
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
                        val dst = IntOffset(r.left.roundToInt(), r.top.roundToInt())
                        val dstSize = IntSize(w.roundToInt(), h.roundToInt())
                        drawImage(image, dstOffset = dst, dstSize = dstSize)
                        // What will show: the rest is dimmed.
                        val keep = Path()
                        if (freehand && outline.size >= 3) {
                            keep.moveTo(r.left + outline[0].x * w, r.top + outline[0].y * h)
                            for (p in outline.drop(1)) keep.lineTo(r.left + p.x * w, r.top + p.y * h)
                            keep.close()
                        } else if (!freehand) {
                            keep.addRect(Rect(r.left + rect.left * w, r.top + rect.top * h, r.left + rect.right * w, r.top + rect.bottom * h))
                        }
                        if (!freehand || outline.size >= 3) {
                            clipPath(keep, ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.58f), r.topLeft, r.size) }
                        }
                        if (freehand) {
                            if (outline.size >= 2) {
                                val line = Path()
                                line.moveTo(r.left + outline[0].x * w, r.top + outline[0].y * h)
                                for (p in outline.drop(1)) line.lineTo(r.left + p.x * w, r.top + p.y * h)
                                if (!drawing && outline.size >= 3) line.close()
                                drawPath(line, Color.Black.copy(alpha = 0.35f), style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                                drawPath(line, Color.White, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                        } else {
                            val cr = Rect(r.left + rect.left * w, r.top + rect.top * h, r.left + rect.right * w, r.top + rect.bottom * h)
                            // rule of thirds while dragging
                            if (grid > 0f) {
                                val g = Color.White.copy(alpha = 0.55f * grid)
                                val t = 1.dp.toPx()
                                for (i in 1..2) {
                                    val x = cr.left + cr.width * i / 3f
                                    val y = cr.top + cr.height * i / 3f
                                    drawLine(g, Offset(x, cr.top), Offset(x, cr.bottom), t)
                                    drawLine(g, Offset(cr.left, y), Offset(cr.right, y), t)
                                }
                            }
                            drawRect(Color.White.copy(alpha = 0.9f), cr.topLeft, cr.size, style = Stroke(1.dp.toPx()))
                            cropHandles(cr)
                        }
                    }
                }
                // ---- hint ----
                Box(Modifier.fillMaxWidth().padding(bottom = 18.dp), contentAlignment = Alignment.Center) {
                    AnimatedContent(
                        if (freehand) "Draw around the part to keep" else "Drag the corners or sides",
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "cropHint",
                    ) { hint ->
                        Text(
                            hint,
                            Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 7.dp),
                            style = TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        )
                    }
                }
            }
        }
    }
}

private val CropBg = Color(0xFF111113)
private val CropDone = Color(0xFF2D3260)

/** iOS Photos' crop handles: thick white corner brackets and short side bars, with a soft shadow. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.cropHandles(cr: Rect) {
    val len = minOf(22.dp.toPx(), cr.width / 3f, cr.height / 3f)
    val thick = 3.5.dp.toPx()
    val bar = minOf(24.dp.toPx(), cr.width / 4f, cr.height / 4f)
    val o = thick / 2f
    val p = Path()
    // corners, drawn just outside the box line
    p.moveTo(cr.left - o, cr.top - o + len); p.lineTo(cr.left - o, cr.top - o); p.lineTo(cr.left - o + len, cr.top - o)
    p.moveTo(cr.right + o - len, cr.top - o); p.lineTo(cr.right + o, cr.top - o); p.lineTo(cr.right + o, cr.top - o + len)
    p.moveTo(cr.right + o, cr.bottom + o - len); p.lineTo(cr.right + o, cr.bottom + o); p.lineTo(cr.right + o - len, cr.bottom + o)
    p.moveTo(cr.left - o + len, cr.bottom + o); p.lineTo(cr.left - o, cr.bottom + o); p.lineTo(cr.left - o, cr.bottom + o - len)
    // side bars
    p.moveTo(cr.center.x - bar / 2, cr.top - o); p.lineTo(cr.center.x + bar / 2, cr.top - o)
    p.moveTo(cr.center.x - bar / 2, cr.bottom + o); p.lineTo(cr.center.x + bar / 2, cr.bottom + o)
    p.moveTo(cr.left - o, cr.center.y - bar / 2); p.lineTo(cr.left - o, cr.center.y + bar / 2)
    p.moveTo(cr.right + o, cr.center.y - bar / 2); p.lineTo(cr.right + o, cr.center.y + bar / 2)
    drawPath(p, Color.Black.copy(alpha = 0.28f), style = Stroke(thick + 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(p, Color.White, style = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A plain white text button of the crop bar. */
@Composable
private fun CropTextButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val a by animateFloatAsState(if (enabled) 1f else 0.38f, tween(160), label = "cropBtn")
    Box(
        modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, Modifier.graphicsLayer { alpha = a }, style = TextStyle(color = Color.White, fontSize = 16.sp)) }
}

/** Rectangle | Freehand: a dark track with a white chip that slides on a spring. */
@Composable
private fun CropSegmented(freehand: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val seg = 112.dp
    val x by animateDpAsState(if (freehand) seg else 0.dp, spring(dampingRatio = 0.82f, stiffness = 700f), label = "cropSeg")
    Box(modifier.width(seg * 2 + 6.dp).height(36.dp).clip(RoundedCornerShape(11.dp)).background(Color.White.copy(alpha = 0.14f)).padding(3.dp)) {
        Box(Modifier.offset(x = x).width(seg).fillMaxHeight().shadow(2.dp, RoundedCornerShape(8.dp)).background(Color.White, RoundedCornerShape(8.dp)))
        Row(Modifier.fillMaxSize()) {
            for ((i, label) in listOf("Rectangle", "Freehand").withIndex()) {
                val on = (i == 1) == freehand
                Box(
                    Modifier.width(seg).fillMaxHeight().clip(RoundedCornerShape(8.dp)).clickable { onChange(i == 1) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = TextStyle(
                            color = if (on) Color(0xFF1C1C1E) else Color.White.copy(alpha = 0.85f),
                            fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                    )
                }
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
