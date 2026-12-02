package com.badnotes.ink.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnChip
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.launch
import kotlin.math.min

private enum class ShotHandle { TopLeft, TopRight, BottomLeft, BottomRight, Move }

/** The maths of dragging the screenshot's frame around (BadNotes `ScreenshotFrame`). */
private object ShotFrame {
    fun handleAt(f: Rect, p: Offset, reach: Float): ShotHandle? {
        val corners = listOf(
            ShotHandle.TopLeft to f.topLeft, ShotHandle.TopRight to f.topRight,
            ShotHandle.BottomLeft to f.bottomLeft, ShotHandle.BottomRight to f.bottomRight,
        )
        for ((h, c) in corners) if ((c - p).getDistance() <= reach) return h
        return if (f.contains(p)) ShotHandle.Move else null
    }

    fun drag(f: Rect, h: ShotHandle, d: Offset, bounds: Size, minSide: Float, ratio: Float?): Rect {
        if (h == ShotHandle.Move) {
            return f.translate(
                d.x.coerceIn(-f.left, bounds.width - f.right),
                d.y.coerceIn(-f.top, bounds.height - f.bottom),
            )
        }
        val right = h == ShotHandle.TopRight || h == ShotHandle.BottomRight
        val down = h == ShotHandle.BottomLeft || h == ShotHandle.BottomRight
        val anchor = Offset(if (right) f.left else f.right, if (down) f.top else f.bottom)
        val corner = Offset(if (right) f.right else f.left, if (down) f.bottom else f.top) + d
        val maxW = if (right) bounds.width - anchor.x else anchor.x
        val maxH = if (down) bounds.height - anchor.y else anchor.y
        var w = (if (right) corner.x - anchor.x else anchor.x - corner.x).coerceIn(min(minSide, maxW), maxW)
        var hh = (if (down) corner.y - anchor.y else anchor.y - corner.y).coerceIn(min(minSide, maxH), maxH)
        if (ratio != null) {
            hh = w / ratio
            if (hh > maxH) { hh = maxH; w = hh * ratio }
        }
        val other = anchor + Offset(if (right) w else -w, if (down) hh else -hh)
        return Rect(min(anchor.x, other.x), min(anchor.y, other.y), maxOf(anchor.x, other.x), maxOf(anchor.y, other.y))
    }
}

private val Ratios = listOf<Pair<String, Float?>>("Free" to null, "1:1" to 1f, "4:3" to 4f / 3f, "3:4" to 3f / 4f, "16:9" to 16f / 9f, "9:16" to 9f / 16f)
private val Qualities = listOf("Normal" to 1f, "High" to 2f, "Best" to 3f)

/**
 * BadNotes' Take Screenshot: frame part of the canvas on screen (drag corners, move it, or drag
 * out a new one), pick a shape and a quality, then Save or Share. Ink is drawn again at the
 * chosen quality, so it stays sharp. Any tap is a change of mind.
 */
@Composable
fun ScreenshotOverlay(
    initial: Rect?,
    render: suspend (frame: Rect, quality: Float) -> Bitmap?,
    onDone: (message: String?) -> Unit,
    vm: EditorViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = BnTheme.colors
    val density = LocalDensity.current
    val minSide = with(density) { 48.dp.toPx() }
    val reach = with(density) { 32.dp.toPx() }
    var bounds by remember { mutableStateOf(Size.Zero) }
    var frame by remember { mutableStateOf(Rect.Zero) }
    var ratio by remember { mutableStateOf("Free") }
    var quality by remember { mutableStateOf("High") }
    var busy by remember { mutableStateOf(false) }
    val accent = c.accent

    fun ratioOf() = Ratios.first { it.first == ratio }.second
    fun withRatio(f: Rect) = ShotFrame.drag(f, ShotHandle.BottomRight, Offset.Zero, bounds, minSide, ratioOf())

    fun finish(share: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            val q = Qualities.first { it.first == quality }.second
            val bmp = runCatching { render(frame, q) }.getOrNull()
            if (bmp == null) { onDone("Could not take the screenshot"); return@launch }
            if (share) {
                runCatching {
                    val f = vm.sharePng(bmp)
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", f)
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("image/png")
                        .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(android.content.Intent.createChooser(send, "Share screenshot"))
                }
                onDone(null)
            } else {
                onDone(if (vm.saveToGallery(bmp)) "Screenshot saved" else "Could not save the screenshot")
            }
        }
    }

    val busyNow by rememberUpdatedState(busy)
    Column(Modifier.fillMaxSize()) {
        Box(
            Modifier.weight(1f).fillMaxWidth()
                .onSizeChanged {
                    val b = Size(it.width.toFloat(), it.height.toFloat())
                    if (b != bounds) {
                        // first layout, or the screen turned
                        bounds = b
                        val start = initial?.inflate(with(density) { 12.dp.toPx() })?.intersect(Rect(Offset.Zero, b))
                        frame = if (start != null && start.minDimension >= minSide) start
                        else withRatio(Rect(Offset.Zero, b).deflate(b.minDimension * 0.1f))
                    }
                }
                .pointerInput(Unit) { detectTapGestures { if (!busyNow) onDone(null) } }
                .pointerInput(Unit) {
                    var handle: ShotHandle? = null
                    var from: Offset? = null
                    var before = Rect.Zero
                    detectDragGestures(
                        onDragStart = { p ->
                            handle = ShotFrame.handleAt(frame, p, reach)
                            from = if (handle == null) p else null
                            before = frame
                        },
                        onDragEnd = {
                            handle = null; from = null
                            if (frame.minDimension < minSide) frame = before
                        },
                        onDragCancel = { handle = null; from = null; frame = before },
                    ) { ch, d ->
                        ch.consume()
                        if (busyNow) return@detectDragGestures
                        val f0 = from
                        if (f0 != null) {
                            if (ratioOf() != null) return@detectDragGestures
                            val to = Offset(ch.position.x.coerceIn(0f, bounds.width), ch.position.y.coerceIn(0f, bounds.height))
                            frame = Rect(min(f0.x, to.x), min(f0.y, to.y), maxOf(f0.x, to.x), maxOf(f0.y, to.y))
                            return@detectDragGestures
                        }
                        val h = handle ?: return@detectDragGestures
                        frame = ShotFrame.drag(frame, h, d, bounds, minSide, ratioOf())
                    }
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val f = frame
                val shade = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(Offset.Zero, size))
                    addRect(f)
                }
                drawPath(shade, Color(0x88000000))
                drawRect(accent, f.topLeft, f.size, style = Stroke(2.dp.toPx()))
                for (p in listOf(f.topLeft, f.topRight, f.bottomLeft, f.bottomRight)) {
                    drawCircle(Color.White, 9.dp.toPx(), p)
                    drawCircle(accent, 6.dp.toPx(), p)
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().background(c.surface).navigationBarsPadding().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Choices("Shape", Ratios.map { it.first }, ratio) { ratio = it; frame = withRatio(frame) }
            Choices("Quality", Qualities.map { it.first }, quality) { quality = it }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = c.accent, strokeWidth = 2.dp)
                BnButton("Cancel", if (busy) null else ({ onDone(null) }), kind = BnButtonKind.Quiet)
                BnButton("Share", if (busy) null else ({ finish(true) }), kind = BnButtonKind.Secondary)
                BnButton("Save", if (busy) null else ({ finish(false) }), kind = BnButtonKind.Primary)
            }
        }
    }
}

@Composable
private fun Choices(label: String, options: List<String>, selected: String, onSelected: (String) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = BnType.body.copy(color = BnTheme.colors.text))
        Spacer(Modifier.size(2.dp))
        for (o in options) BnChip(o, selected = o == selected, onTap = { onSelected(o) })
    }
}
