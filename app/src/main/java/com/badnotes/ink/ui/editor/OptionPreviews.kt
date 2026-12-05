package com.badnotes.ink.ui.editor

import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.ink.brush.InputToolType
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke as InkStroke
import com.badnotes.ink.engine.Brushes
import com.badnotes.ink.engine.PencilGrain
import com.badnotes.ink.engine.TapePatterns
import com.badnotes.ink.model.ArrowHead
import com.badnotes.ink.model.LineStyle
import com.badnotes.ink.model.PenSettings
import com.badnotes.ink.model.Tool
import com.badnotes.ink.model.ToolState
import com.badnotes.ink.ui.components.bnPath
import com.badnotes.ink.ui.theme.BnTheme
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * BadNotes' option previews (components/editor_ui/option_previews.dart): small drawings that
 * loop every 3.2 s in the settings panels, showing what an option does. Each is drawn in dp
 * units, like the Flutter painters, on the same paper with the same handwritten "hello".
 * Only the draw phase reads the clock, so nothing recomposes while they play.
 */

private val Paper = Color(0xFFFFFDF6)
private val Ink = Color(0xFF1C1C1E)
private val InkBlue = Color(0xFF2B4ACB)
private val NoteButter = Color(0xFFFFF4CC)
private val EaseInOut = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)

/** A handwritten "hello" in a 100 by 44 box: the word every preview writes. */
private val PreviewWord: Path by lazy {
    Path().apply {
        moveTo(8f, 34f)
        cubicTo(14f, 10f, 22f, 6f, 18f, 20f)
        cubicTo(15f, 32f, 14f, 38f, 18f, 34f)
        cubicTo(22f, 24f, 30f, 22f, 30f, 34f)
        cubicTo(34f, 26f, 44f, 24f, 42f, 30f)
        cubicTo(38f, 36f, 46f, 38f, 52f, 32f)
        cubicTo(60f, 14f, 62f, 6f, 58f, 20f)
        cubicTo(55f, 34f, 60f, 38f, 66f, 32f)
        cubicTo(74f, 14f, 76f, 6f, 72f, 20f)
        cubicTo(69f, 34f, 74f, 38f, 80f, 32f)
        cubicTo(84f, 24f, 94f, 26f, 90f, 34f)
        cubicTo(86f, 40f, 80f, 32f, 86f, 28f)
    }
}

/** The line under the word in the eraser and scribble previews. */
private val Underline: Path by lazy { Path().apply { moveTo(10f, 47f); cubicTo(36f, 45f, 64f, 46f, 92f, 46f) } }

private val Zigzag: Path by lazy {
    Path().apply { for (i in 0..14) { val x = 8f + i * 6f; val y = if (i % 2 == 0) 10f else 38f; if (i == 0) moveTo(x, y) else lineTo(x, y) } }
}

private const val LassoLoop = "M120 3c64-2 116 12 116 44s-52 46-116 46S4 80 4 48 54 3 126 5"
private const val LaserPath = "M16 44c20-30 40-30 56-8s36 22 54 0 36-26 58-10"
private const val RoughCircle = "M37 6c18-2 31 9 30 24s-17 26-33 24S5 42 7 27 20 7 39 8"
private const val RoughRect = "M8 10c20-3 44-2 64 1 2 14 1 30-1 44-20 2-42 1-62-1-2-14-1-30-1-44"
private const val CircleLoop = "M80 9c36 0 64 13 64 31s-28 31-64 31S16 58 16 40 46 9 86 11"

/** 0 until [t] reaches [a], 1 from [b] on, and in between in step. */
private fun span(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

private fun pen(width: Float = 2.4f) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)

private val measure = PathMeasure()

/** The first [t] (0 to 1) of [path], as if being written. */
private fun written(path: Path, t: Float): Path {
    val out = Path()
    if (t <= 0f) return out
    measure.setPath(path, false)
    measure.getSegment(0f, measure.length * t, out, true)
    return out
}

/** Where the pen is after writing [t] of [path]. */
private fun tip(path: Path, t: Float): Offset {
    measure.setPath(path, false)
    return measure.getPosition(measure.length * t)
}

private fun DrawScope.centerIn(w: Float, h: Float, bw: Float, bh: Float, block: DrawScope.() -> Unit) =
    translate((w - bw) / 2f, (h - bh) / 2f, block)

/**
 * One preview: the full width, 96 dp tall, on the paper (unless not [paper]); [draw] gets the
 * clock (0..1 every 3.2 s) and the size in dp. Still at [still] when animations are off.
 */
@Composable
private fun Looping(still: Float, paper: Boolean = true, draw: DrawScope.(t: Float, w: Float, h: Float) -> Unit) {
    val c = BnTheme.colors
    val moving = remember { android.animation.ValueAnimator.areAnimatorsEnabled() }
    val clock = rememberInfiniteTransition(label = "preview")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "clock")
    val shape = RoundedCornerShape(10.dp)
    val frame = if (paper) Modifier.clip(shape).background(Paper).border(1.dp, c.hairline, shape) else Modifier
    Canvas(Modifier.fillMaxWidth().height(96.dp).then(frame)) {
        val t = if (moving) clock.value else still
        val d = density
        scale(d, d, pivot = Offset.Zero) { draw(t, size.width / d, size.height / d) }
    }
}

/** A lasso's loop once it has picked: a faint fill and marching ants. */
private fun DrawScope.marchingAnts(loop: Path, primary: Color, t: Float) {
    drawPath(loop, primary.copy(alpha = 0.08f))
    drawPath(loop, Color.White, style = Stroke(2.4f))
    val phase = (t * 4f) % 1f
    drawPath(loop, primary, style = Stroke(1.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), (1f - phase) * 11f)))
}

// ---- lasso: what it picks ----

/** Handwriting, a photo, a shape, a text box and a sticky note; what the lasso takes shows picked. */
@Composable
fun LassoPreview(s: ToolState) {
    val primary = BnTheme.colors.accent
    val measurer = rememberTextMeasurer()
    val typed = remember(measurer) { measurer.measure("Typed", TextStyle(color = Ink, fontSize = 13.sp), density = Density(1f)) }
    Looping(0.8f) { t, w, h ->
        centerIn(w, h, 240f, 96f) {
            val done = t > 0.45f
            val halo = primary.copy(alpha = 0.22f)
            // handwriting
            translate(44f, 12f) {
                scale(0.55f, 0.55f, pivot = Offset.Zero) {
                    if (done && s.lassoInk) drawPath(PreviewWord, halo, style = pen(3.6f + 7f / 0.55f))
                    drawPath(PreviewWord, Ink, style = pen(3.6f))
                }
            }
            // a photo
            val photo = Rect(104f, 12f, 148f, 42f)
            if (done && s.lassoImages) drawRoundRect(halo, photo.topLeft, photo.size, CornerRadius(3f), style = pen(7f))
            val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(photo, CornerRadius(3f))) }
            clipPath(clip) {
                drawRect(Color(0xFFB9D3F2), photo.topLeft, photo.size)
                drawPath(
                    Path().apply {
                        moveTo(photo.left, photo.bottom); lineTo(photo.left + 14f, photo.top + 14f)
                        lineTo(photo.left + 24f, photo.top + 24f); lineTo(photo.left + 32f, photo.top + 16f)
                        lineTo(photo.right, photo.bottom); close()
                    },
                    Color(0x8C2B5C9E),
                )
                drawCircle(Color.White, 4f, Offset(photo.right - 9f, photo.top + 8f))
            }
            // a shape, as draw & hold snaps it
            val shape = Rect(160f, 18f, 194f, 42f)
            if (done && s.lassoShapes) drawRoundRect(halo, shape.topLeft, shape.size, CornerRadius(4f), style = pen(7f))
            drawRoundRect(InkBlue.copy(alpha = 0.15f), shape.topLeft, shape.size, CornerRadius(4f))
            drawRoundRect(InkBlue, shape.topLeft, shape.size, CornerRadius(4f), style = pen(2f))
            // a text box
            val at = Offset(52f, 54f)
            if (done && s.lassoText) {
                val box = Rect(at, Size(typed.size.width.toFloat(), typed.size.height.toFloat())).inflate(3f)
                drawRoundRect(halo, box.topLeft, box.size, CornerRadius(3f), style = pen(7f))
            }
            drawText(typed, topLeft = at)
            // a sticky note
            val sticky = Rect(120f, 50f, 150f, 78f)
            if (done && s.lassoSticky) drawRoundRect(halo, sticky.topLeft, sticky.size, CornerRadius(2f), style = pen(7f))
            drawRoundRect(NoteButter, sticky.topLeft, sticky.size, CornerRadius(2f))
            for (y in floatArrayOf(10f, 16f)) {
                drawLine(Ink.copy(alpha = 0.35f), Offset(sticky.left + 6f, sticky.top + y), Offset(sticky.right - 6f, sticky.top + y), 1.4f, StrokeCap.Round)
            }
            // the lasso: solid while it's drawn, then marching ants
            val loop = bnPath(LassoLoop)
            if (!done) {
                val drawn = span(t, 0.05f, 0.42f)
                if (drawn > 0f) drawPath(written(loop, drawn), primary, style = Stroke(1.6f))
            } else marchingAnts(loop, primary, t)
        }
    }
}

// ---- eraser type ----

/** The eraser going down through a word: Precision takes what it touches, Whole stroke the line. */
@Composable
fun EraserPreview(wholeStroke: Boolean) {
    Looping(0.6f) { t, w, h -> centerIn(w, h, 100f, 52f) { eraserFrame(t, wholeStroke) } }
}

private fun DrawScope.eraserFrame(t: Float, whole: Boolean) {
    val back = span(t, 0.85f, 1f)
    if (back > 0f) {
        drawPath(PreviewWord, Ink.copy(alpha = back), style = pen())
        drawPath(Underline, Ink, style = pen())
        return
    }
    val pass = span(t, 0.15f, 0.5f)
    val from = Offset(44f, -8f)
    val to = Offset(44f, -8f + 44f * pass)
    drawPath(Underline, Ink, style = pen())
    if (whole) {
        val gone = span(to.y, 16f, 22f)
        if (gone < 1f) drawPath(PreviewWord, Ink.copy(alpha = 1f - gone), style = pen())
    } else {
        drawIntoCanvas { it.saveLayer(Rect(-10f, -10f, 110f, 42f), Paint()) }
        drawPath(PreviewWord, Ink, style = pen())
        if (pass > 0f) drawLine(Color.Black, from, to, 14f, StrokeCap.Round, blendMode = BlendMode.Clear)
        drawIntoCanvas { it.restore() }
    }
    if (t < 0.1f || t > 0.62f) return
    drawCircle(Color(0x55FFFFFF), 7f, to)
    drawCircle(Color.White, 7f, to, style = pen(2f))
    drawCircle(Color(0xFF202124), 8.8f, to, style = pen(1.4f))
}

// ---- scribble to erase ----

/** A word, a zig-zag over it, and both are gone. */
@Composable
fun ScribblePreview() {
    Looping(0.45f) { t, w, h -> centerIn(w, h, 100f, 52f) { scribbleFrame(t) } }
}

private fun DrawScope.scribbleFrame(t: Float) {
    val back = span(t, 0.85f, 1f)
    if (back > 0f) { drawPath(PreviewWord, Ink.copy(alpha = back), style = pen()); return }
    val gone = span(t, 0.55f, 0.68f)
    if (gone == 1f) return
    drawPath(PreviewWord, Ink.copy(alpha = 1f - gone), style = pen())
    val drawn = span(t, 0.12f, 0.5f)
    if (drawn > 0f) drawPath(written(Zigzag, drawn), InkBlue.copy(alpha = 1f - gone), style = pen())
}

// ---- laser: dot or line ----

/** The laser along a curve: a dot that follows the pen, or a line that fades after it lifts. */
@Composable
fun LaserPreview(dot: Boolean, color: Color, glow: Boolean) {
    val dotPaint = remember(color) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.toArgb(); maskFilter = BlurMaskFilter(3f, BlurMaskFilter.Blur.SOLID)
        }
    }
    Looping(0.55f) { t, w, h -> centerIn(w, h, 200f, 64f) { laserFrame(t, dot, color, glow, dotPaint) } }
}

private fun DrawScope.laserFrame(t: Float, dot: Boolean, color: Color, glow: Boolean, dotPaint: android.graphics.Paint) {
    val path = bnPath(LaserPath)
    val drawn = span(t, 0.05f, 0.55f)
    if (drawn == 0f) return
    if (dot) {
        if (t > 0.6f) return
        val p = tip(path, drawn)
        drawIntoCanvas { it.nativeCanvas.drawCircle(p.x, p.y, 5f, dotPaint) }
        drawCircle(Color(0xDDFFFFFF), 5f * 0.45f, p)
        return
    }
    val opacity = 1f - span(t, 0.65f, 0.85f)
    if (opacity == 0f) return
    val line = 5f
    val part = written(path, drawn)
    val layers = buildList {
        if (glow) { add(4.2f to 0.05f); add(3.0f to 0.08f); add(2.1f to 0.13f) }
        add(1.45f to 0.22f)
    }
    for ((width, alpha) in layers) drawPath(part, color.copy(alpha = alpha * opacity), style = pen(line * width))
    drawPath(part, color.copy(alpha = opacity), style = pen(line * 0.75f))
    drawPath(part, Color.White.copy(alpha = 0.85f * opacity), style = pen(line * 0.28f))
}

// ---- scrolling direction ----

/** Pages going by top to bottom, or side by side. */
@Composable
fun ScrollPreview(horizontal: Boolean) {
    val c = BnTheme.colors
    val desk = c.desk
    val hairline = c.hairline
    Looping(0.5f, paper = false) { t, w, h ->
        val frame = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, w, h, CornerRadius(10f))) }
        clipPath(frame) {
            drawRect(desk, Offset.Zero, Size(w, h))
            val page = if (horizontal) Size(48f, 64f) else Size(58f, 76f)
            val gap = 8f
            val step = (if (horizontal) page.width else page.height) + gap
            val moved = EaseInOut.transform(span(t, 0.2f, 0.8f)) * step
            for (i in -1 until 4) {
                val along = i * step - moved
                val tl = if (horizontal) Offset(16f + along, (h - page.height) / 2f) else Offset((w - page.width) / 2f, 6f + along)
                val r = Rect(tl, page)
                drawRoundRect(Paper, r.topLeft, r.size, CornerRadius(2f))
                drawRoundRect(hairline, r.topLeft, r.size, CornerRadius(2f), style = pen(1f))
                var y = r.top + 26f
                while (y < r.bottom - 4f) { drawLine(hairline, Offset(r.left + 5f, y), Offset(r.right - 5f, y), 1f, StrokeCap.Round); y += 8f }
                translate(r.left + 4f, r.top + 4f) { scale(0.4f, 0.4f, pivot = Offset.Zero) { drawPath(PreviewWord, Ink, style = pen(3.5f)) } }
            }
        }
    }
}

// ---- draw & hold: the snap ----

/** A rough circle (or rectangle); the pen holds still, a ring pulses, and it snaps neat. */
@Composable
fun SnapPreview(circle: Boolean, fill: Boolean) {
    val primary = BnTheme.colors.accent
    Looping(0.8f) { t, w, h ->
        centerIn(w, h, if (circle) 74f else 80f, if (circle) 60f else 64f) { snapFrame(t, circle, fill, primary) }
    }
}

private fun DrawScope.snapFrame(t: Float, circle: Boolean, fill: Boolean, primary: Color) {
    val ink = if (circle) Ink else InkBlue
    val rough = bnPath(if (circle) RoughCircle else RoughRect)
    val drawn = span(t, 0.05f, 0.42f)
    val snapped = span(t, 0.62f, 0.7f)
    val fade = 1f - span(t, 0.9f, 1f)
    if (drawn == 0f || fade == 0f) return
    if (snapped < 1f) drawPath(written(rough, drawn), ink.copy(alpha = 1f - snapped), style = pen())
    if (t < 0.62f) {
        val p = tip(rough, drawn)
        drawCircle(primary, 3f, p)
        val pulse = span(t, 0.44f, 0.6f)
        if (pulse > 0f && pulse < 1f) drawCircle(primary.copy(alpha = 1f - pulse), 4f + 10f * pulse, p, style = pen(2f))
    }
    if (snapped == 0f) return
    val alpha = snapped * fade
    if (circle) {
        val m = Offset(37f, 30f)
        if (fill) drawCircle(ink.copy(alpha = 0.15f * alpha), 25f, m)
        drawCircle(ink.copy(alpha = alpha), 25f, m, style = pen())
    } else {
        if (fill) drawRoundRect(ink.copy(alpha = 0.15f * alpha), Offset(8f, 10f), Size(64f, 44f), CornerRadius(4f))
        drawRoundRect(ink.copy(alpha = alpha), Offset(8f, 10f), Size(64f, 44f), CornerRadius(4f), style = pen())
    }
}

// ---- circle to lasso ----

/** A loop drawn round a word with the pen, which then picks the word as the lasso does. */
@Composable
fun CircleLassoPreview() {
    val primary = BnTheme.colors.accent
    Looping(0.75f) { t, w, h ->
        centerIn(w, h, 160f, 80f) {
            val picked = t > 0.5f && t < 0.92f
            val k = 0.8f
            translate(40f, 22f) {
                scale(k, k, pivot = Offset.Zero) {
                    if (picked) drawPath(PreviewWord, primary.copy(alpha = 0.22f), style = pen(2.4f / k + 7f / k))
                    drawPath(PreviewWord, Ink, style = pen(2.4f / k))
                }
            }
            val loop = bnPath(CircleLoop)
            if (picked) marchingAnts(loop, primary, t)
            else {
                val drawn = span(t, 0.08f, 0.45f)
                if (drawn > 0f && t < 0.92f) drawPath(written(loop, drawn), Ink, style = pen())
            }
        }
    }
}

// ---- tape ----

/** Draws a strip of tape in [color] with [pattern] (TapePatterns index) into [r]. */
fun drawTapeSample(canvas: android.graphics.Canvas, r: android.graphics.RectF, color: Int, pattern: Int) {
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    canvas.drawRect(r, p)
    val bmp = TapePatterns.get(TapePatterns.id(pattern)) ?: return
    val shader = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    val k = r.height() / bmp.height
    shader.setLocalMatrix(android.graphics.Matrix().apply { setScale(k, k); postTranslate(r.left, r.top) })
    canvas.drawRect(r, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG).apply {
        this.shader = shader
        // a custom tape is its picture; a pattern shades the colour
        if (!TapePatterns.isPicture(pattern)) xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
    })
}

/** A word covered by a strip of tape in its colour and pattern; a tap peeks, and it covers again. */
@Composable
fun TapePreview(color: Int, pattern: Int) {
    val primary = BnTheme.colors.accent
    val shadow = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = 0x55000000; maskFilter = BlurMaskFilter(3f, BlurMaskFilter.Blur.NORMAL)
        }
    }
    Looping(0.4f) { t, w, h -> centerIn(w, h, 140f, 60f) { tapeFrame(t, Color(color), pattern, primary, shadow) } }
}

private fun DrawScope.tapeFrame(t: Float, color: Color, pattern: Int, primary: Color, shadow: android.graphics.Paint) {
    translate(20f, 8f) { drawPath(PreviewWord, Ink, style = pen()) }
    val laid = span(t, 0.08f, 0.3f)
    val gone = span(t, 0.92f, 1f)
    if (laid > 0f && gone < 1f) {
        val r = android.graphics.RectF(10f, 18f, 10f + 120f * laid, 42f)
        val peeked = t > 0.52f && t < 0.8f
        drawIntoCanvas { cv ->
            val nc = cv.nativeCanvas
            if (gone > 0f) nc.saveLayerAlpha(null, ((1f - gone) * 255).toInt())
            if (peeked) {
                nc.drawRect(r, android.graphics.Paint().apply { this.color = color.copy(alpha = 0.2f).toArgb() })
            } else {
                val s = android.graphics.RectF(r).apply { offset(1.5f, 3f); inset(-1f, -1f) }
                nc.drawRect(s, shadow)
                val edge = android.graphics.RectF(r).apply { inset(-1.5f, -1.5f) }
                nc.drawRect(edge, android.graphics.Paint().apply { this.color = lerp(color, Color.Black, 0.4f).toArgb() })
                nc.save()
                nc.clipRect(r)
                // laid along the whole strip, so the pattern doesn't slide as it's laid
                drawTapeSample(nc, android.graphics.RectF(10f, 18f, 130f, 42f), color.toArgb(), pattern)
                nc.restore()
            }
            if (gone > 0f) nc.restore()
        }
    }
    val tap = span(t, 0.46f, 0.6f)
    if (tap > 0f && tap < 1f) {
        val at = Offset(70f, 30f)
        drawCircle(primary.copy(alpha = 0.35f * (1f - tap)), 6f, at)
        drawCircle(primary.copy(alpha = 1f - tap), 6f + 12f * tap, at, style = pen(2f))
    }
}

// ---- a shape's stroke ----

/** A shape and a line in the stroke settings: the fill and corners on one, arrowheads on the other. */
@Composable
fun ShapeStylePreview(
    line: LineStyle,
    rounded: Boolean,
    start: ArrowHead,
    end: ArrowHead,
    color: Color,
    width: Float,
    fill: Color?,
) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Canvas(Modifier.fillMaxWidth().height(96.dp).clip(shape).background(Paper).border(1.dp, c.hairline, shape)) {
        val d = density
        val w = width.coerceIn(1.5f, 8f)
        scale(d, d, pivot = Offset.Zero) {
            val mid = Offset(size.width / d / 2f, size.height / d / 2f)
            val box = Rect(mid.x - 102f, mid.y - 28f, mid.x - 18f, mid.y + 28f)
            val rr = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(box, CornerRadius(if (rounded) w * 2f else 0f))) }
            styledPath(rr, line, rounded, ArrowHead.NONE, ArrowHead.NONE, color, w, fill, closed = true)
            val curve = Path().apply {
                moveTo(mid.x + 14f, mid.y + 20f)
                quadraticTo(mid.x + 50f, mid.y - 34f, mid.x + 104f, mid.y - 6f)
            }
            styledPath(curve, line, rounded, start, end, color, w, null, closed = false)
        }
    }
}

private fun DrawScope.styledPath(
    path: Path, line: LineStyle, rounded: Boolean, start: ArrowHead, end: ArrowHead,
    color: Color, width: Float, fill: Color?, closed: Boolean,
) {
    if (closed && fill != null) drawPath(path, fill)
    val cap = if (rounded) StrokeCap.Round else StrokeCap.Butt
    val join = if (rounded) StrokeJoin.Round else StrokeJoin.Miter
    when (line) {
        LineStyle.NONE -> return
        LineStyle.SOLID -> drawPath(path, color, style = Stroke(width, cap = cap, join = join))
        LineStyle.DASHED -> drawPath(path, color, style = Stroke(width, cap = cap, join = join, pathEffect = PathEffect.dashPathEffect(floatArrayOf(width * 4f, width * 2.5f))))
        LineStyle.DOTTED -> drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = join, pathEffect = PathEffect.dashPathEffect(floatArrayOf(0.01f, width * 2f))))
    }
    if (closed) return
    measure.setPath(path, false)
    val len = measure.length
    if (len <= 0f) return
    val reach = max(width * 3.5f, 10f)
    fun head(kind: ArrowHead, tipAt: Offset, from: Offset) {
        if (kind == ArrowHead.NONE || tipAt == from) return
        val dx = tipAt.x - from.x
        val dy = tipAt.y - from.y
        val l = sqrt(dx * dx + dy * dy)
        val ux = dx / l
        val uy = dy / l
        val back = Offset(tipAt.x - ux * reach, tipAt.y - uy * reach)
        val n = Offset(-uy, ux) * (reach * 0.55f)
        val mark = Path().apply { moveTo(back.x + n.x, back.y + n.y); lineTo(tipAt.x, tipAt.y); lineTo(back.x - n.x, back.y - n.y) }
        if (kind == ArrowHead.FILLED) { mark.close(); drawPath(mark, color) }
        else drawPath(mark, color, style = pen(width))
    }
    head(start, measure.getPosition(0f), measure.getPosition(minOf(reach, len)))
    head(end, measure.getPosition(len), measure.getPosition(max(len - reach, 0f)))
}

// ---- the pen ----

/**
 * BadNotes' pen sample: a dot grid on the preview well and a wave pressed light, hard, then
 * light, drawn with the real brush so tip and pressure settings show.
 */
@Composable
fun PenSample(tool: Tool, color: Int, size: Float, pen: PenSettings) {
    val c = BnTheme.colors
    val renderer = remember { CanvasStrokeRenderer.create(PencilGrain) }
    val shape = RoundedCornerShape(12.dp)
    val bg = c.previewBg
    val dark = bg.luminance() < 0.5f
    val dot = (if (dark) Color.White else Color.Black).copy(alpha = 0.14f)
    // the stroke is rebuilt only when the pen or the size changes (not state: set while drawing)
    val cache = remember { arrayOfNulls<Any>(2) }
    Canvas(Modifier.fillMaxWidth().height(76.dp).clip(shape).background(bg)) {
        val d = density
        val w = this.size.width / d
        val h = this.size.height / d
        scale(d, d, pivot = Offset.Zero) {
            var x = 9f
            while (x < w) { var y = 9f; while (y < h) { drawCircle(dot, 1f, Offset(x, y)); y += 18f }; x += 18f }
        }
        val key = listOf(tool, color, size, pen, w, h)
        val stroke = (if (cache[0] == key) cache[1] as? InkStroke else null) ?: run {
            val batch = MutableStrokeInputBatch()
            val margin = size + 16f
            val amp = max(h / 2f - margin, 6f)
            val n = 80
            for (i in 0..n) {
                val f = i / n.toFloat()
                val px = margin + (w - 2 * margin) * f
                val py = h / 2f + sin(f * 3f * PI.toFloat()) * amp
                val s = sin(f * PI.toFloat())
                batch.add(InputToolType.STYLUS, px, py, (f * 700).toLong(), Brushes.STROKE_UNIT_CM, 0.08f + 0.9f * s * s)
            }
            InkStroke(Brushes.create(tool, color, size, pen = pen), batch).also { cache[0] = key; cache[1] = it }
        }
        val m = android.graphics.Matrix().apply { setScale(d, d) }
        drawIntoCanvas { cv ->
            val nc = cv.nativeCanvas
            nc.save()
            nc.concat(m)
            renderer.draw(nc, stroke, m)
            nc.restore()
        }
    }
}

