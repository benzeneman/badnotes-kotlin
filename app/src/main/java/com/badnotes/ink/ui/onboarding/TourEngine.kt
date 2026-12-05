package com.badnotes.ink.ui.onboarding

import android.content.res.AssetManager
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Picture
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser
import com.badnotes.ink.data.AppPrefs
import com.badnotes.ink.ui.components.BnToolButton
import com.badnotes.ink.ui.components.BnToolIcons
import com.badnotes.ink.ui.theme.BnTheme
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * The feature tour's little films (BadNotes' tour_engine.dart): ink written stroke by stroke with
 * each pen's look, a camera gliding over the page, the stylus that writes, and the stage that
 * plays a scene over and over. Everything is drawn in stage units (640 × 400) on one Canvas,
 * whose drawing reads the clock: a playing scene redraws, it doesn't recompose.
 */

/** The size every scene is drawn at; the stage scales it to fit. */
const val STAGE_W = 640f
const val STAGE_H = 400f

typealias Ease = (Float) -> Float

object Curves {
    private fun bezier(x1: Float, y1: Float, x2: Float, y2: Float): Ease {
        val e = androidx.compose.animation.core.CubicBezierEasing(x1, y1, x2, y2)
        return { t -> e.transform(t) }
    }
    val linear: Ease = { it }
    val easeInOutCubic = bezier(0.645f, 0.045f, 0.355f, 1f)
    val easeInOutSine: Ease = { t -> (-(cos(PI * t) - 1) / 2).toFloat() }
    val easeOutCubic = bezier(0.215f, 0.61f, 0.355f, 1f)
    val easeOut = bezier(0.25f, 0.1f, 0.25f, 1f)
    val easeInOut = bezier(0.42f, 0f, 0.58f, 1f)
    val easeOutBack: Ease = { t -> val c1 = 1.70158f; val c3 = c1 + 1; val u = t - 1; 1 + c3 * u * u * u + c1 * u * u }
}

/** 0 before [a], 1 after [b], eased in between. */
fun span(t: Float, a: Float, b: Float, curve: Ease = Curves.easeInOutCubic): Float =
    curve(((t - a) / (b - a)).coerceIn(0f, 1f))

/** What a line is drawn with. Each has its own look, as in the editor. */
enum class Pen { Fountain, Ballpoint, Fineliner, Brush, Highlighter, Shape }

/** The ink colour for text and labels. */
val inkDark = Color(0xFF1F2430)

/** [c] as a dark page shows it (the editor's inversion: lightness turned over, hue kept). */
fun pageInk(c: Color, dark: Boolean): Color {
    if (!dark) return c
    val shift = 1f - max(c.red, max(c.green, c.blue)) - min(c.red, min(c.green, c.blue))
    return Color((c.red + shift).coerceIn(0f, 1f), (c.green + shift).coerceIn(0f, 1f), (c.blue + shift).coerceIn(0f, 1f), c.alpha)
}

/** Whether pages show dark, as the editor shows them in dark mode. */
@Composable
fun pagesDark(): Boolean {
    val invert by AppPrefs.invertPages.collectAsState()
    return BnTheme.colors.isDark && invert
}

internal fun Color.argb(alpha: Float): Int = copy(alpha = (this.alpha * alpha).coerceIn(0f, 1f)).toArgb()

/** A number for path data. */
fun f(v: Float): String = String.format(Locale.ROOT, "%.2f", v)
fun p(o: Offset): String = "${f(o.x)} ${f(o.y)}"

fun Rect.expand(o: Rect) = Rect(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))

/** A hand-authored SVG path, moved to [at] and scaled by [scale]. */
fun svgPath(d: String, at: Offset = Offset.Zero, scale: Float = 1f): Path {
    val path = PathParser.createPathFromPathData(d)
    if (at != Offset.Zero || scale != 1f) {
        path.transform(android.graphics.Matrix().apply { setScale(scale, scale); postTranslate(at.x, at.y) })
    }
    return path
}

fun Path.bounds(): Rect { val r = RectF(); computeBounds(r, true); return Rect(r.left, r.top, r.right, r.bottom) }

/** An arrow from [a] to [b] as path data: the shaft, then the head. */
fun arrowSvg(a: Offset, b: Offset, head: Float = 11f): String {
    val d = (b - a) / (b - a).getDistance()
    val n = Offset(-d.y, d.x)
    val h1 = b - d * head + n * head * 0.62f
    val h2 = b - d * head - n * head * 0.62f
    return "M${p(a)} L${p(b)} M${p(h1)} L${p(b)} L${p(h2)}"
}

/** A smooth curve through [points] (Catmull-Rom as cubic Béziers), as path data. */
fun smoothSvg(points: List<Offset>, closed: Boolean = false): String {
    val n = points.size
    fun at(i: Int) = if (closed) points[((i % n) + n) % n] else points[i.coerceIn(0, n - 1)]
    val b = StringBuilder("M${p(points.first())}")
    for (i in 0 until (if (closed) n else n - 1)) {
        val p0 = at(i - 1); val p1 = at(i); val p2 = at(i + 1); val p3 = at(i + 2)
        val c1 = p1 + (p2 - p0) / 6f
        val c2 = p2 - (p3 - p1) / 6f
        b.append(" C${p(c1)} ${p(c2)} ${p(p2)}")
    }
    if (closed) b.append(" Z")
    return b.toString()
}

/** A curve y = f(x) from [x0] to [x1] as path data, sampled every [step] and smoothed. */
fun plotSvg(fn: (Float) -> Float, x0: Float, x1: Float, step: Float = 8f): String {
    val n = ceil((x1 - x0) / step).toInt()
    return smoothSvg((0..n).map { i -> val x = x0 + (x1 - x0) * i / n; Offset(x, fn(x)) })
}

/** A circle as path data. */
fun circleSvg(c: Offset, r: Float): String =
    "M${f(c.x - r)} ${f(c.y)} A${f(r)} ${f(r)} 0 1 0 ${f(c.x + r)} ${f(c.y)} A${f(r)} ${f(r)} 0 1 0 ${f(c.x - r)} ${f(c.y)} Z"

// ---- fonts ----------------------------------------------------------------------------------

/** The handwriting fonts the tour writes with, from the app's assets. */
object TourFonts {
    @Volatile var assets: AssetManager? = null
    private val cache = HashMap<String, Typeface>()

    fun get(name: String): Typeface = synchronized(cache) {
        cache.getOrPut(name) {
            val a = assets ?: return@getOrPut Typeface.DEFAULT
            runCatching { Typeface.createFromAsset(a, "fonts/$name.ttf") }.getOrDefault(Typeface.DEFAULT)
        }
    }
}

// ---- ink ------------------------------------------------------------------------------------

/** Something written on the page over part of the loop. */
abstract class Drawn(val pen: Pen, val color: Color) {
    /** When it's written, as fractions of the loop. Equal: always there. */
    var a = 0f
    var b = 0f

    /** How long it takes to write, in stage units at the scene's pace. */
    abstract val cost: Float

    /** Fills under lines, lines, then highlighters over them. */
    open val layer: Int get() = if (pen == Pen.Highlighter) 2 else 1

    /** How much is written at [t], eased per stroke. */
    open fun progress(t: Float): Float = when {
        t >= b -> 1f
        t <= a -> 0f
        else -> Curves.easeInOutSine((t - a) / (b - a))
    }

    abstract fun paint(canvas: Canvas, p: Float, fade: Float, dark: Boolean)

    /** Where the pen is when [p] is written. */
    abstract fun tipAt(p: Float): Offset

    /** What it covers on the page once written. */
    abstract val bounds: Rect
}

fun boundsOf(items: Iterable<Drawn>): Rect = items.map { it.bounds }.reduce { x, y -> x.expand(y) }

/** How long the timeline [lay] is pacing strokes on is, in ms. */
private var layMs = 14000f

/** Builds a scene's ink with [lay] pacing it for a timeline [ms] long. */
fun <T> paced(ms: Int, build: () -> T): T {
    val before = layMs
    layMs = ms.toFloat()
    try { return build() } finally { layMs = before }
}

/**
 * Lays [items] one after the other between [from] and [to] at an even pace: each gets time for
 * its cost, plus [gap] units between, plus a natural pause of 60–150 ms (never more than a quarter
 * of the window).
 */
fun <T : Drawn> lay(from: Float, to: Float, items: List<T>, gap: Float = 24f): List<T> {
    val window = to - from
    val r = kotlin.random.Random(items.size * 31 + (from * 1000).roundToInt())
    val pauses = List(max(0, items.size - 1)) { (60 + 90 * r.nextFloat()) / layMs }
    val paused = pauses.sum()
    val k = if (paused > window * 0.25f) window * 0.25f / paused else 1f
    val writing = window - paused * k
    val total = items.fold(0f) { s, d -> s + d.cost + gap } - gap
    var at = from
    for ((i, d) in items.withIndex()) {
        val len = writing * d.cost / total
        d.a = at
        d.b = at + len
        if (i < pauses.size) at += len + writing * gap / total + pauses[i] * k
    }
    return items
}

private class Contour(val measure: PathMeasure, val full: Path, val xs: FloatArray, val ys: FloatArray, val pressure: FloatArray, val from: Float) {
    val length = measure.length
    val count get() = xs.size
}

private val tmpPos = FloatArray(2)
private val tmpTan = FloatArray(2)

/** A line along a hand-authored path, written on at an even speed with [pen]'s look. */
class InkLine(
    val path: Path,
    pen: Pen = Pen.Fountain,
    color: Color,
    val width: Float = 3f,
) : Drawn(pen, color) {
    constructor(svg: String, pen: Pen = Pen.Fountain, color: Color, width: Float = 3f, at: Offset = Offset.Zero, scale: Float = 1f) :
        this(svgPath(svg, at, scale), pen, color, width)

    private val contours: List<Contour> by lazy {
        val out = ArrayList<Contour>()
        val m = PathMeasure(path, false)
        var from = 0f
        do {
            val len = m.length
            if (len <= 0f) continue
            val seg = Path()
            m.getSegment(0f, len, seg, true)
            val own = PathMeasure(seg, false)
            val n = max(2, ceil(len / 1.2f).toInt())
            val xs = FloatArray(n + 1); val ys = FloatArray(n + 1); val angles = FloatArray(n + 1)
            for (i in 0..n) {
                own.getPosTan(own.length * i / n, tmpPos, tmpTan)
                xs[i] = tmpPos[0]; ys[i] = tmpPos[1]
                angles[i] = atan2(tmpTan[1], tmpTan[0])
            }
            out += Contour(own, seg, xs, ys, pressures(angles), from)
            from += len
        } while (m.nextContour())
        out
    }

    private fun pressures(angles: FloatArray): FloatArray {
        val n = angles.size
        return when (pen) {
            Pen.Fountain -> {
                // a nib held at 45°: thin going up-right, full going down-right
                val raw = FloatArray(n) { 0.28f + 0.72f * abs(sin(angles[it] + PI.toFloat() / 4)) }
                FloatArray(n) { i ->
                    var s = 0f; var k = 0
                    for (j in max(0, i - 4)..min(n - 1, i + 4)) { s += raw[j]; k++ }
                    s / k
                }
            }
            Pen.Brush -> FloatArray(n) { i -> 0.3f + 0.7f * min(1f, min(i / (n * 0.18f + 1), (n - 1 - i) / (n * 0.22f + 1))) }
            else -> FloatArray(n) { 0.5f }
        }
    }

    override val cost: Float get() = contours.fold(0f) { s, c -> s + c.length }

    private val stroked get() = pen == Pen.Fineliner || pen == Pen.Shape || pen == Pen.Highlighter

    private fun options(complete: Boolean) = when (pen) {
        Pen.Fountain -> FreehandOptions(width * 1.3f, 0.7f, 0.62f, 0.12f, width * 3, width * 4, complete)
        Pen.Brush -> FreehandOptions(width * 1.2f, 0.55f, 0.7f, 0.1f, width * 5, width * 6, complete)
        else -> FreehandOptions(width, 0.06f, 0.5f, 0.1f, 0f, 0f, complete)
    }

    private fun outline(c: Contour, count: Int, complete: Boolean): Path {
        val pts = List(count) { FPoint(c.xs[it], c.ys[it], c.pressure[it]) }
        val poly = freehandOutline(pts, options(complete))
        val out = Path()
        if (poly.size >= 6) {
            out.moveTo(poly[0], poly[1])
            var i = 2
            while (i < poly.size) { out.lineTo(poly[i], poly[i + 1]); i += 2 }
            out.close()
        }
        return out
    }

    private val full: List<Path> by lazy { contours.map { if (stroked) it.full else outline(it, it.count, true) } }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun paintFor(fade: Float, dark: Boolean): Paint {
        val c = if (pen == Pen.Highlighter) color else pageInk(color, dark)
        paint.reset()
        paint.isAntiAlias = true
        when {
            pen == Pen.Highlighter -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = width
                paint.strokeCap = Paint.Cap.SQUARE
                paint.strokeJoin = Paint.Join.BEVEL
                paint.color = c.copy(alpha = (if (dark) 0.32f else 0.45f) * fade).toArgb()
                paint.blendMode = if (dark) BlendMode.SCREEN else BlendMode.MULTIPLY
            }
            stroked -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = width
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                paint.color = c.argb(fade)
            }
            else -> paint.color = c.argb(fade)
        }
        return paint
    }

    private val part = Path()

    override fun paint(canvas: Canvas, p: Float, fade: Float, dark: Boolean) {
        if (p <= 0f || fade <= 0f) return
        val pt = paintFor(fade, dark)
        val upTo = p * cost
        for ((i, c) in contours.withIndex()) {
            if (upTo <= c.from) break
            val left = upTo - c.from
            if (left >= c.length) canvas.drawPath(full[i], pt)
            else if (stroked) {
                part.reset()
                c.measure.getSegment(0f, left, part, true)
                canvas.drawPath(part, pt)
            } else {
                val n = (left / c.length * (c.count - 1)).roundToInt() + 1
                if (n >= 2) canvas.drawPath(outline(c, n, false), pt)
            }
        }
    }

    override fun tipAt(p: Float): Offset {
        val upTo = p * cost
        for (c in contours) {
            if (upTo <= c.from + c.length) {
                c.measure.getPosTan((upTo - c.from).coerceIn(0f, c.length), tmpPos, null)
                return Offset(tmpPos[0], tmpPos[1])
            }
        }
        val l = contours.last()
        return Offset(l.xs.last(), l.ys.last())
    }

    override val bounds: Rect by lazy { path.bounds().inflate(width) }

    /** Evenly spaced points along the line (its first part). */
    fun points(): List<Offset> = contours.first().let { c -> List(c.count) { Offset(c.xs[it], c.ys[it]) } }
}

/** A closed region filled by a brush sweeping across it, left to right. */
class InkFill(svg: String, color: Color, at: Offset = Offset.Zero, scale: Float = 1f) : Drawn(Pen.Brush, color) {
    val path: Path = svgPath(svg, at, scale)
    override val bounds: Rect by lazy { path.bounds() }
    override val layer: Int get() = 0
    override val cost: Float get() = bounds.width * 0.7f + 20
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun paint(canvas: Canvas, p: Float, fade: Float, dark: Boolean) {
        if (p <= 0f || fade <= 0f) return
        paint.color = pageInk(color, dark).argb(fade)
        if (p >= 1f) { canvas.drawPath(path, paint); return }
        canvas.save()
        canvas.clipRect(bounds.left - 1, bounds.top - 1, bounds.left + bounds.width * p, bounds.bottom + 1)
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    override fun tipAt(p: Float) = Offset(
        bounds.left + bounds.width * p,
        bounds.top + bounds.height * (0.5f + 0.34f * sin(p * PI.toFloat() * 7)),
    )
}

/** Handwritten words in a handwriting font, revealed left to right behind a soft edge as if written. */
class InkText(
    val text: String,
    val at: Offset,
    color: Color = inkDark,
    val size: Float = 18f,
    val font: String = "PatrickHand",
    val bold: Boolean = false,
    val angle: Float = 0f,
    /** A soft paper-coloured card behind it, so a label reads over colour. */
    val backing: Boolean = false,
    pen: Pen = Pen.Ballpoint,
) : Drawn(pen, color) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // Kalam has its own bold file; others take the weight if they can, else a faux bold
        typeface = TourFonts.get(if (bold && font == "Kalam") "Kalam-Bold" else font)
        textSize = size
        if (bold && font != "Kalam" && !trySetWeight("'wght' 700")) isFakeBoldText = true
    }

    private fun Paint.trySetWeight(s: String): Boolean = runCatching { setFontVariationSettings(s) }.getOrDefault(false)

    /** The line's box: Flutter's height 1.1, its baseline placed as Flutter places it. */
    private val lineH = size * 1.1f
    private val baseline: Float = paint.fontMetrics.let { fm ->
        val asc = -fm.ascent; val desc = fm.descent
        asc * lineH / (asc + desc)
    }
    val boxW: Float = paint.measureText(text)
    val boxH: Float get() = lineH

    /** Where [part] of the text is on the page. */
    fun rectOf(part: String): Rect {
        val i = text.indexOf(part)
        if (i < 0) return Rect.Zero
        val l = paint.measureText(text, 0, i)
        val r = paint.measureText(text, 0, i + part.length)
        return Rect(at.x + l, at.y, at.x + r, at.y + lineH)
    }

    override val bounds: Rect by lazy {
        val r = Rect(-4f, -1f, boxW + 4, lineH)
        if (angle == 0f) r.translate(at) else {
            val cs = cos(angle); val sn = sin(angle)
            val pts = listOf(r.topLeft, r.topRight, r.bottomLeft, r.bottomRight).map { at + Offset(it.x * cs - it.y * sn, it.x * sn + it.y * cs) }
            Rect(pts.minOf { it.x }, pts.minOf { it.y }, pts.maxOf { it.x }, pts.maxOf { it.y })
        }
    }

    override val cost: Float get() = boxW * 1.25f + 10

    private val back = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun paint(canvas: Canvas, p: Float, fade: Float, dark: Boolean) {
        if (p <= 0f || fade <= 0f) return
        val c = pageInk(color, dark)
        canvas.save()
        canvas.translate(at.x, at.y)
        if (angle != 0f) canvas.rotate(angle * 180f / PI.toFloat())
        if (backing) {
            back.color = pageInk(Color.White, dark).argb(0.85f * fade * min(1f, p * 4))
            canvas.drawRoundRect(-4f, -1f, boxW + 4, lineH, 5f, 5f, back)
        }
        if (p >= 1f) {
            paint.shader = null
            paint.color = c.argb(fade)
        } else {
            // a soft edge moving across: ink up to it, nothing past it
            val w = max(1f, boxW)
            val feather = 16f
            val edge = p * (w + feather)
            val shown = c.argb(fade)
            val none = c.copy(alpha = 0f).toArgb()
            val s1 = ((edge - feather) / w).coerceIn(0f, 1f)
            val s2 = (edge / w).coerceIn(s1, 1f)
            paint.color = shown
            paint.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(shown, shown, none, none), floatArrayOf(0f, s1, s2, 1f), Shader.TileMode.CLAMP)
        }
        canvas.drawText(text, 0f, baseline, paint)
        paint.shader = null
        canvas.restore()
    }

    override fun tipAt(p: Float): Offset {
        val local = Offset(boxW * p, lineH * 0.62f)
        if (angle == 0f) return at + local
        return at + Offset(local.x * cos(angle) - local.y * sin(angle), local.x * sin(angle) + local.y * cos(angle))
    }
}

/** Labels are never smaller than this. */
const val MIN_LABEL = 16f

/**
 * A label in dark ink on a soft paper card, with a leader line in [color] ending in a dot on
 * [target]. The line leaves from whichever end of the label faces it.
 */
fun label(text: String, at: Offset, target: Offset, color: Color, size: Float = 17f, font: String = "PatrickHand", ink: Color = inkDark): List<Drawn> {
    val words = InkText(text, at, ink, max(size, MIN_LABEL), font, backing = true)
    val fromLeft = target.x < at.x + words.boxW / 2
    val start = Offset(if (fromLeft) at.x - 6 else at.x + words.boxW + 6, at.y + words.boxH * 0.55f)
    val d = Offset(1.2f, 0f)
    val leader = InkLine(
        "M${p(start)} L${p(target)} M${p(target - d)} A1.2 1.2 0 1 0 ${p(target + d)} A1.2 1.2 0 1 0 ${p(target - d)}",
        pen = Pen.Fineliner, color = color, width = 1.8f,
    )
    return listOf(leader, words)
}

// ---- camera and page ------------------------------------------------------------------------

/** The strip at the top of the stage that holds the toolbar (or a search field, a mode switch). */
const val HEADER_H = 46f

/** Where the page shows under the header strip. */
val pageArea = Rect(0f, HEADER_H, STAGE_W, STAGE_H)

const val CAM_MARGIN = 16f
const val MAX_ZOOM = 1.25f

/**
 * Camera moves: (time, what to frame) keys. Each key's rectangle is shown whole in the view, as
 * large as fits up to [MAX_ZOOM]; the camera glides gently from one to the next.
 */
class Cam(val keys: List<Pair<Float, Rect>>) {
    private fun frame(r: Rect, view: Rect): Pair<Offset, Float> {
        val m = r.inflate(CAM_MARGIN)
        val z = min(MAX_ZOOM, min(view.width / m.width, view.height / m.height))
        return m.center to z
    }

    fun at(t: Float, view: Rect): Pair<Offset, Float> {
        if (keys.size == 1 || t <= keys.first().first) return frame(keys.first().second, view)
        for (i in 0 until keys.size - 1) {
            val (t0, r0) = keys[i]
            val (t1, r1) = keys[i + 1]
            if (t <= t1) {
                val k = span(t, t0, t1, Curves.easeInOutSine)
                val (c0, z0) = frame(r0, view)
                val (c1, z1) = frame(r1, view)
                return lerp(c0, c1, k) to z0 + (z1 - z0) * k
            }
        }
        return frame(keys.last().second, view)
    }

    /** Page to stage at [t]. */
    fun apply(canvas: Canvas, t: Float, view: Rect) {
        val (c, z) = at(t, view)
        canvas.translate(view.center.x, view.center.y)
        canvas.scale(z, z)
        canvas.translate(-c.x, -c.y)
    }

    fun toStage(pt: Offset, t: Float, view: Rect): Offset {
        val (c, z) = at(t, view)
        return (pt - c) * z + view.center
    }

    fun rectToStage(r: Rect, t: Float, view: Rect): Rect {
        val a = toStage(r.topLeft, t, view); val b = toStage(r.bottomRight, t, view)
        return Rect(a, b)
    }
}

/** A still camera on all of [inks]. */
fun fitAll(inks: List<Drawn>) = Cam(listOf(0f to boundsOf(inks)))

private val papers = HashMap<Pair<Boolean, Int>, Picture>()

/** The editor's dotted paper, recorded once, reaching well past the stage. */
fun paper(dark: Boolean, dots: Color): Picture = papers.getOrPut(dark to dots.toArgb()) {
    val pic = Picture()
    val c = pic.beginRecording(1272, 792)
    c.translate(-312f, -192f)
    c.drawColor(pageInk(Color.White, dark).toArgb())
    val pts = ArrayList<Float>()
    var y = 48f
    while (y <= 792f) { var x = 0f; while (x <= 1272f) { pts += x; pts += y; x += 24f }; y += 24f }
    c.drawPoints(pts.toFloatArray(), Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = dots.copy(alpha = 0.2f).toArgb(); strokeWidth = 8f / 3f; strokeCap = Paint.Cap.ROUND
    })
    pic.endRecording()
    pic
}

/** The ink in use at [t]: the line being written, or the next one about to be. */
fun activeInk(inks: List<Drawn>, t: Float): Drawn? {
    var best: Drawn? = null
    for (d in inks) {
        if (d.a == d.b) continue
        if (d.a - 0.03f <= t && (best == null || d.a >= best.a)) best = d
    }
    return best
}

/** Where the pen is at [t] and its colour: on the line being written, or gliding between two. */
fun penAt(inks: List<Drawn>, t: Float): Pair<Offset, Color>? {
    var prev: Drawn? = null
    var next: Drawn? = null
    for (d in inks) {
        if (d.a == d.b) continue
        if (t >= d.a && t < d.b) return d.tipAt(d.progress(t)) to d.color
        if (d.b <= t && (prev == null || d.b > prev.b)) prev = d
        if (d.a > t && (next == null || d.a < next.a)) next = d
    }
    if (prev != null && next != null && next.a - prev.b < 0.06f) {
        val k = Curves.easeInOut((t - prev.b) / (next.a - prev.b))
        return lerp(prev.tipAt(1f), next.tipAt(0f), k) to next.color
    }
    return null
}

private val stylusPaint = Paint(Paint.ANTI_ALIAS_FLAG)
private val nibPath = Path().apply { moveTo(0f, 0f); lineTo(7f, -2.3f); lineTo(7f, 2.3f); close() }

/** A slim stylus resting on [tip]: a thin two-tone barrel, a small nib with a dot of [ink], a soft shadow. */
fun drawStylus(canvas: Canvas, tip: Offset, ink: Color, opacity: Float = 1f) {
    if (opacity <= 0f) return
    val pt = stylusPaint
    fun shape(barrel: Int, top: Int?, nib: Int) {
        canvas.rotate(-180f / 3.4f)
        pt.color = nib; canvas.drawPath(nibPath, pt)
        pt.color = barrel; canvas.drawRoundRect(7f, -2.6f, 36f, 2.6f, 2.6f, 2.6f, pt)
        if (top != null) {
            canvas.save()
            canvas.clipRect(7f, -2.6f, 36f, 0f)
            pt.color = top; canvas.drawRoundRect(7f, -2.6f, 36f, 2.6f, 2.6f, 2.6f, pt)
            canvas.restore()
        }
    }
    canvas.save()
    canvas.translate(tip.x + 3, tip.y + 4)
    val shadow = Color(0f, 0f, 0f, 0.1f * opacity).toArgb()
    shape(shadow, null, shadow)
    canvas.restore()
    canvas.save()
    canvas.translate(tip.x, tip.y)
    shape(Color(44, 49, 59).argb(opacity), Color(78, 85, 99).argb(opacity), Color(201, 205, 212).argb(opacity))
    pt.color = ink.argb(opacity)
    canvas.drawCircle(0.8f, 0f, 1.2f, pt)
    canvas.drawRect(8.5f, -2.6f, 10.3f, 2.6f, pt)
    canvas.restore()
}

private val tapPaint = Paint(Paint.ANTI_ALIAS_FLAG)

/** A tap: a ring growing and fading at [at], [k] of the way through. */
fun drawTap(canvas: Canvas, at: Offset, k: Float, color: Color) {
    if (k <= 0f || k >= 1f) return
    tapPaint.style = Paint.Style.STROKE
    tapPaint.strokeWidth = 2.5f
    tapPaint.color = color.argb(0.5f * (1 - k))
    canvas.drawCircle(at.x, at.y, 10 + 18 * k, tapPaint)
    tapPaint.style = Paint.Style.FILL
    tapPaint.color = color.argb(0.18f * (1 - k))
    canvas.drawCircle(at.x, at.y, 11f, tapPaint)
}

/** Fades the ink in at the very start of a pass. */
fun loopFade(t: Float) = span(t, 0f, 0.02f)

/** The time of the frame being painted, for ink that moves on the scene's clock (shapes snapping). */
var paintingT = 0f

/**
 * Paints a page: the paper, [inks] up to [t] through the camera framed in [view], then [over] in
 * page units and the stylus on top.
 */
fun drawInk(
    canvas: Canvas,
    t: Float,
    inks: List<Drawn>,
    dots: Color,
    cam: Cam,
    view: Rect = pageArea,
    dark: Boolean = false,
    fade: Float = 1f,
    under: ((Canvas) -> Unit)? = null,
    over: ((Canvas) -> Unit)? = null,
    stylus: Boolean = true,
    clip: Path? = null,
    spotlight: Float? = null,
) {
    paintingT = t
    canvas.save()
    if (clip != null) canvas.clipPath(clip)
    canvas.save()
    cam.apply(canvas, t, view)
    canvas.drawPicture(paper(dark, dots))
    under?.invoke(canvas)
    for (layer in 0..2) {
        for (d in inks) {
            if (d.layer != layer) continue
            if (spotlight != null) {
                val on = if (d.a == d.b) 1f else span(t, d.a, d.a + 0.012f, Curves.easeOut)
                if (on < 1f) d.paint(canvas, 1f, fade * spotlight * (1 - on), dark)
                if (on > 0f) d.paint(canvas, 1f, fade * on, dark)
            } else d.paint(canvas, d.progress(t), fade, dark)
        }
    }
    over?.invoke(canvas)
    canvas.restore()
    if (stylus && spotlight == null && fade > 0f) {
        penAt(inks, t)?.let { (at, c) -> drawStylus(canvas, cam.toStage(at, t, view), pageInk(c, dark), fade) }
    }
    canvas.restore()
}

/** A layer of the stage drawn on a native canvas in stage units; [draw] reads the clock. */
@Composable
fun StageCanvas(modifier: Modifier = Modifier, draw: (Canvas) -> Unit) {
    Spacer(
        modifier.fillMaxSize().drawBehind {
            drawIntoCanvas {
                val nc = it.nativeCanvas
                nc.save()
                nc.scale(size.width / STAGE_W, size.height / STAGE_H)
                draw(nc)
                nc.restore()
            }
        },
    )
}

// ---- scenes and the stage -------------------------------------------------------------------

/** How long a finished page is held before the next pass starts. */
const val HOLD_MS = 1500L

/** How long the held page takes to fade out over the next pass. */
const val CARRY_MS = 900f

/** A scene: what plays on the stage for one page of the tour. [content] is given the scene time. */
class TourScene(
    val durationMs: Int,
    /** When everything is written: the frame held at the end of each pass. */
    val done: Float = 0.92f,
    val content: @Composable (time: () -> Float) -> Unit,
)

private fun animationsOff(context: android.content.Context): Boolean =
    runCatching { android.provider.Settings.Global.getFloat(context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
        .getOrDefault(false)

/**
 * Plays [scene] over and over while [playing]. A page always comes in from the start of its
 * scene; a page going out keeps the frame it was on. After each pass the finished page is held,
 * then fades out over the next pass.
 */
@Composable
fun TourStage(scene: TourScene, playing: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val still = remember { animationsOff(context) }
    val clock = remember { mutableFloatStateOf(if (still) 1f else 0f) }
    val laps = remember { mutableIntStateOf(0) }
    val passMs = scene.durationMs * scene.done
    LaunchedEffect(playing) {
        if (!playing || still) return@LaunchedEffect
        clock.floatValue = 0f
        laps.intValue = 0
        while (true) {
            val start = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                val k = ((now - start) / 1_000_000f / passMs).coerceIn(0f, 1f)
                clock.floatValue = k
                if (k >= 1f) break
            }
            delay(HOLD_MS)
            laps.intValue++
            clock.floatValue = 0f
        }
    }
    val time = remember(scene) { { clock.floatValue * scene.done } }
    val heldTime = remember(scene) { { scene.done } }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val k = min(maxWidth.value / STAGE_W, maxHeight.value / STAGE_H)
        Box(
            Modifier.requiredSize(STAGE_W.dp, STAGE_H.dp).graphicsLayer { scaleX = k; scaleY = k },
        ) {
            scene.content(time)
            if (laps.intValue > 0 && !still) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        alpha = 1f - span(clock.floatValue * passMs, 0f, CARRY_MS, Curves.easeInOutSine)
                    },
                ) { scene.content(heldTime) }
            }
        }
    }
}

/** The colours a scene's toolbar offers: its inks' first few. */
fun paletteOf(inks: List<Drawn>, count: Int = 6): List<Color> {
    val out = ArrayList<Color>()
    for (d in inks) {
        if (d.pen == Pen.Highlighter || d is InkFill) continue
        if (d.color !in out) out += d.color
        if (out.size == count) break
    }
    return out
}

/** A compact copy of the editor's floating toolbar, showing [pen] and [color] picked from [palette]. */
@Composable
fun MiniToolbar(
    pen: Pen?,
    color: Color,
    palette: List<Color>,
    lasso: Boolean = false,
    tape: Boolean = false,
    /** 0 floating, 1 docked in the header (no frame of its own). */
    docked: () -> Float = { 1f },
) {
    val c = BnTheme.colors
    val mapped = if (pen == Pen.Fineliner) Pen.Ballpoint else pen
    val hl = if (pen == Pen.Highlighter) color else Color(0xFFFFD54F)
    val penOn = !lasso && !tape
    @Composable
    fun tool(path: String, label: String, on: Boolean, ink: Color? = null, dashed: Boolean = false) =
        BnToolButton(label, {}, path = path, size = 32.dp, dashed = dashed, selected = on, inkColor = ink)
    Row(
        Modifier
            .drawBehind {
                val frame = 1f - docked()
                if (frame > 0f) {
                    val r = CornerRadius(16.dp.toPx())
                    drawRoundRect(Color.Black.copy(alpha = 0.08f * frame), topLeft = Offset(0f, 3.dp.toPx()), size = size, cornerRadius = r)
                    drawRoundRect(c.surface.copy(alpha = 0.97f * frame), size = size, cornerRadius = r)
                    drawRoundRect(c.hairline.copy(alpha = frame), size = size, cornerRadius = r, style = Stroke(1.dp.toPx()))
                }
            }
            .padding(horizontal = 5.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tool(BnToolIcons.lasso, "Lasso", lasso, dashed = true)
        tool(BnToolIcons.fountain, "Fountain pen", penOn && mapped == Pen.Fountain, if (mapped == Pen.Fountain) color else inkDark)
        tool(BnToolIcons.ballpoint, "Ballpoint", penOn && mapped == Pen.Ballpoint, if (mapped == Pen.Ballpoint) color else inkDark)
        tool(BnToolIcons.brush, "Brush", penOn && mapped == Pen.Brush, if (mapped == Pen.Brush) color else Color(0xFF3B82F6))
        tool(BnToolIcons.highlighter, "Highlighter", penOn && mapped == Pen.Highlighter, hl)
        tool(BnToolIcons.drawShapes, "Draw shapes", penOn && mapped == Pen.Shape)
        tool(BnToolIcons.tape, "Tape", tape)
        Box(Modifier.padding(horizontal = 5.dp).size(1.dp, 20.dp).background(c.hairline))
        for (pc in palette) {
            val on = pc == color && penOn
            Box(
                Modifier.padding(horizontal = 2.5.dp).size(20.dp).drawBehind {
                    if (on) {
                        drawCircle(pc, radius = size.minDimension / 2 - 1.dp.toPx(), style = Stroke(2.dp.toPx()))
                        drawCircle(pc, radius = size.minDimension / 2 - 4.5.dp.toPx())
                    } else drawCircle(pc)
                },
            )
        }
        Spacer(Modifier.width(3.dp))
    }
}

/** The header strip at the top of the stage, holding [content] centred. */
@Composable
fun StageHeader(content: (@Composable () -> Unit)?) {
    val c = BnTheme.colors
    Box(
        Modifier.fillMaxWidth().height(HEADER_H.dp).background(c.surface).drawBehind {
            drawLine(c.hairline, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
        },
        contentAlignment = Alignment.Center,
    ) { content?.invoke() }
}

/**
 * A page scene: the header strip with the toolbar (or [toolbar]), then paper, ink and camera
 * under it, with [overlays] (stage-space UI) on top.
 */
@Composable
fun InkPage(
    time: () -> Float,
    inks: List<Drawn>,
    cam: Cam,
    dark: Boolean? = null,
    fade: ((Float) -> Float)? = null,
    under: ((Canvas, Float) -> Unit)? = null,
    over: ((Canvas, Float) -> Unit)? = null,
    /** Paints only [inksAt] of the time (e.g. the lasso scene's picked ink taken off the page). */
    inksAt: ((Float) -> List<Drawn>)? = null,
    toolbar: (@Composable () -> Unit)? = null,
    autoToolbar: Boolean = true,
    overlays: @Composable BoxScope.() -> Unit = {},
) {
    val c = BnTheme.colors
    val isDark = dark ?: pagesDark()
    val dots = c.accent
    Box(Modifier.fillMaxSize()) {
        StageCanvas {
            val t = time()
            val fd = fade?.invoke(t) ?: loopFade(t)
            drawInk(
                it, t, inksAt?.invoke(t) ?: inks, dots, cam, dark = isDark, fade = fd,
                under = under?.let { u -> { cv: Canvas -> u(cv, t) } },
                over = over?.let { o -> { cv: Canvas -> o(cv, t) } },
            )
        }
        overlays()
        val auto: @Composable () -> Unit = {
            val palette = remember(inks) { paletteOf(inks) }
            val now by remember(inks, time) { derivedStateOf { activeInk(inks, time()) } }
            MiniToolbar(now?.pen ?: Pen.Fountain, now?.color ?: inkDark, palette)
        }
        StageHeader(toolbar ?: if (autoToolbar) auto else null)
    }
}

/** A round dot (for the tour's little UI copies). */
@Composable
internal fun Dot(color: Color, size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size).background(color, CircleShape))
}
