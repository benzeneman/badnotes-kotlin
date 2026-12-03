package com.badnotes.ink.ui.home

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.PathParser
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * BadNotes' notebook covers (lib/components/home/cover_designs.dart), drawn in code, number for
 * number. Every design paints on an android.graphics.Canvas in logical pixels (the caller scales
 * for the density), so 1 here is 1 dp, as in Flutter. Random patterns use [DartRandom], the Dart
 * VM's seeded generator, so the same seed scatters the same dots as BadNotes does.
 */

/** How a design paints itself: canvas, width, height (logical pixels). */
typealias CoverPaint = (Canvas, Float, Float) -> Unit

/** A notebook cover (BadNotes `CoverDesign`). [id] is what is saved; [label]: the notebook's name goes on it. */
class CoverDesign(
    val id: String,
    val name: String,
    val section: String,
    val label: Boolean = false,
    private val art: CoverPaint,
) {
    /** Whether the art is dark, so text on it should be light (BadNotes `coverIsDark`). */
    val dark: Boolean by lazy { coverIsDark(this) }

    /** Paints the cover (art, then the binding) into a [w] × [h] box. */
    fun paint(c: Canvas, w: Float, h: Float) {
        c.save()
        c.clipRect(0f, 0f, w, h)
        art(c, w, h)
        binding(c, w, h)
        c.restore()
    }

    override fun equals(other: Any?) = other is CoverDesign && other.id == id
    override fun hashCode() = id.hashCode()
}

/** The Dart VM's `Random(seed)` (multiply-with-carry, seed mixed by Thomas Wang's hash, cranked 4 times). */
class DartRandom(seed: Long) {
    private var lo: Long
    private var hi: Long

    init {
        var n = seed
        n = n.inv() + (n shl 21)
        n = n xor (n ushr 24)
        n *= 265
        n = n xor (n ushr 14)
        n *= 21
        n = n xor (n ushr 28)
        n += (n shl 31)
        if (n == 0L) n = 0x5a17
        lo = n and 0xFFFFFFFFL
        hi = n ushr 32
        repeat(4) { step() }
    }

    private fun step() {
        val s = 0xffffda61L * lo + hi
        lo = s and 0xFFFFFFFFL
        hi = s ushr 32
    }

    fun nextInt(max: Int): Int {
        if (max and -max == max) {
            step()
            return (lo and (max - 1).toLong()).toInt()
        }
        var rnd: Long
        var result: Long
        do {
            step()
            rnd = lo
            result = rnd % max
        } while (rnd - result + max > (1L shl 32))
        return result.toInt()
    }

    fun nextDouble(): Double = (nextInt(1 shl 26) * 134217728.0 + nextInt(1 shl 27)) / 9007199254740992.0

    /** [nextDouble] as a float, for drawing. */
    fun d(): Float = nextDouble().toFloat()
}

// --- helpers ---------------------------------------------------------------

private val TAU = (PI * 2).toFloat()
private val PIf = PI.toFloat()
private val DEG = (180.0 / PI).toFloat()

private fun C(v: Long): Int = v.toInt()

private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color
    style = Paint.Style.STROKE
    strokeWidth = width
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}

/** Flutter's MaskFilter.blur(normal, [sigma]) as an Android blur radius. */
private fun blur(sigma: Float) = BlurMaskFilter(max(0.01f, (sigma - 0.5f) / 0.57735f), BlurMaskFilter.Blur.NORMAL)

private fun alpha(color: Int, a: Float) = ((a * 255f).roundToInt().coerceIn(0, 255) shl 24) or (color and 0xFFFFFF)

/** Flutter's Color.lerp. */
private fun lerpColor(a: Int, b: Int, t: Float): Int {
    fun ch(x: Int, y: Int) = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
    return (ch(a ushr 24, b ushr 24) shl 24) or (ch((a shr 16) and 255, (b shr 16) and 255) shl 16) or
        (ch((a shr 8) and 255, (b shr 8) and 255) shl 8) or ch(a and 255, b and 255)
}

/** Flutter's Color.computeLuminance. */
fun luminance(argb: Int): Double {
    fun lin(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * lin((argb shr 16) and 255) + 0.7152 * lin((argb shr 8) and 255) + 0.0722 * lin(argb and 255)
}

private fun circle(cx: Float, cy: Float, r: Float) = RectF(cx - r, cy - r, cx + r, cy + r)
private fun centered(cx: Float, cy: Float, w: Float, h: Float) = RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)

/** A linear gradient over the whole cover; begin/end are Flutter Alignments (-1..1). */
private fun gradient(
    c: Canvas, w: Float, h: Float, colors: IntArray,
    bx: Float = 0f, by: Float = -1f, ex: Float = 0f, ey: Float = 1f, stops: FloatArray? = null,
) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = LinearGradient(w / 2 * (1 + bx), h / 2 * (1 + by), w / 2 * (1 + ex), h / 2 * (1 + ey), colors, stops, Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, w, h, p)
}

/** A linear gradient filling [r] (Flutter alignments relative to [r]). */
private fun rectShader(r: RectF, colors: IntArray, bx: Float, by: Float, ex: Float, ey: Float, stops: FloatArray? = null) =
    LinearGradient(
        r.centerX() + bx * r.width() / 2, r.centerY() + by * r.height() / 2,
        r.centerX() + ex * r.width() / 2, r.centerY() + ey * r.height() / 2,
        colors, stops, Shader.TileMode.CLAMP,
    )

/** A soft round glow of [color] fading out to nothing. */
private fun glow(c: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.shader = RadialGradient(cx, cy, radius, intArrayOf(color, color and 0xFFFFFF), null, Shader.TileMode.CLAMP)
    c.drawCircle(cx, cy, radius, p)
}

/** The shade of the spine and a little sheen, so every cover reads as a book. */
private fun binding(c: Canvas, w: Float, h: Float) {
    val spine = RectF(0f, 0f, w * 0.075f, h)
    c.drawRect(spine, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = rectShader(spine, intArrayOf(C(0x47000000), C(0x14000000), C(0x00000000)), -1f, 0f, 1f, 0f)
    })
    c.drawLine(w * 0.075f, 0f, w * 0.075f, h, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C(0x26FFFFFF)
        strokeWidth = max(1f, w * 0.006f)
    })
    c.drawRect(0f, 0f, w, h, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = rectShader(
            RectF(0f, 0f, w, h), intArrayOf(C(0x1AFFFFFF), C(0x00FFFFFF), C(0x12000000)), -1f, -1f, 1f, 1f,
            floatArrayOf(0f, 0.45f, 1f),
        )
    })
}

/** An elastic band down the right side. */
private fun band(c: Canvas, w: Float, h: Float, color: Int) {
    val x = w * 0.82f
    c.drawRect(x, 0f, x + w * 0.045f, h, fill(color))
    c.drawRect(x, 0f, x + w * 0.012f, h, fill(C(0x33000000)))
}

/** A dashed stitched border [inset] in from the edges. */
private fun stitches(c: Canvas, w: Float, h: Float, inset: Float, color: Int) {
    val u = w / 100
    val paint = stroke(color, u * 0.7f)
    val dash = u * 2.4f
    val gap = u * 1.6f
    fun along(fx: Float, fy: Float, tx: Float, ty: Float) {
        val dx = tx - fx
        val dy = ty - fy
        val length = sqrt(dx * dx + dy * dy)
        val sx = dx / length
        val sy = dy / length
        var d = 0f
        while (d < length) {
            val e = min(d + dash, length)
            c.drawLine(fx + sx * d, fy + sy * d, fx + sx * e, fy + sy * e, paint)
            d += dash + gap
        }
    }
    val l = inset + w * 0.075f
    val t = inset
    val r = w - inset
    val b = h - inset
    along(l, t, r, t)
    along(r, t, r, b)
    along(r, b, l, b)
    along(l, b, l, t)
}

/** A flower of [petals] round petals. */
private fun flower(c: Canvas, cx: Float, cy: Float, r: Float, petal: Int, middle: Int, petals: Int = 5, turn: Float = 0f) {
    val paint = fill(petal)
    c.save()
    c.translate(cx, cy)
    c.rotate(turn * DEG)
    for (i in 0 until petals) {
        c.save()
        c.rotate(i * TAU / petals * DEG)
        c.drawOval(centered(0f, -r * 0.52f, r * 0.62f, r * 1.04f), paint)
        c.restore()
    }
    c.drawCircle(0f, 0f, r * 0.3f, fill(middle))
    c.drawCircle(-r * 0.08f, -r * 0.08f, r * 0.1f, fill(alpha(C(0xFFFFFFFF), 0.45f)))
    c.restore()
}

/** A pointed leaf [length] long, along [turn]. */
private fun leaf(c: Canvas, bx: Float, by: Float, length: Float, turn: Float, color: Int) {
    c.save()
    c.translate(bx, by)
    c.rotate(turn * DEG)
    val half = length * 0.28f
    val path = Path().apply {
        moveTo(0f, 0f)
        quadTo(half, -length * 0.5f, 0f, -length)
        quadTo(-half, -length * 0.5f, 0f, 0f)
    }
    c.drawPath(path, fill(color))
    c.drawLine(0f, 0f, 0f, -length * 0.9f, stroke(C(0x40FFFFFF), length * 0.03f))
    c.restore()
}

private fun polygon(pts: List<Pair<Float, Float>>) = Path().apply {
    pts.forEachIndexed { k, (x, y) -> if (k == 0) moveTo(x, y) else lineTo(x, y) }
    close()
}

// --- simple ----------------------------------------------------------------

private fun solidArt(color: Int): CoverPaint = { c, w, h ->
    gradient(c, w, h, intArrayOf(color, lerpColor(color, C(0xFF000000), 0.14f)), -1f, -1f, 1f, 1f)
}

private val ocean: CoverPaint = { c, w, h ->
    gradient(c, w, h, intArrayOf(C(0xFF45C3F7), C(0xFF1A8BE0)))
    band(c, w, h, C(0xFF0D64AA))
}

private val forest: CoverPaint = { c, w, h ->
    gradient(c, w, h, intArrayOf(C(0xFF34A06E), C(0xFF1B6545)))
    band(c, w, h, C(0xFF0F4430))
}

private val kraft: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFFD2AE82), C(0xFFB38657)))
    val random = DartRandom(7)
    val fibre = stroke(C(0x1A5B3A1A), u * 0.35f)
    repeat(70) {
        val x = random.d() * w
        val y = random.d() * h
        val a = random.d() * PIf
        val l = u * (1 + random.d() * 3)
        c.drawLine(x, y, x + cos(a) * l, y + sin(a) * l, fibre)
    }
    stitches(c, w, h, u * 6, C(0xCCFFF3E0))
}

private val linen: CoverPaint = { c, w, h ->
    val u = w / 100
    c.drawRect(0f, 0f, w, h, fill(C(0xFFF4EFE6)))
    val thread = stroke(C(0x10000000), u * 0.3f)
    var y = 0f
    while (y < h) { c.drawLine(0f, y, w, y, thread); y += u * 1.6f }
    var x = 0f
    while (x < w) { c.drawLine(x, 0f, x, h, thread); x += u * 1.6f }
    c.drawPath(
        polygon(listOf(u * 70 to 0f, u * 77 to 0f, u * 77 to h * 0.2f, u * 73.5f to h * 0.175f, u * 70 to h * 0.2f)),
        fill(C(0xFFD64545)),
    )
}

private val leather: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFF3B3B41), C(0xFF232327)))
    val random = DartRandom(3)
    val grain = fill(C(0x0DFFFFFF))
    repeat(260) {
        val x = random.d() * w
        val y = random.d() * h
        c.drawCircle(x, y, u * (0.2f + random.d() * 0.5f), grain)
    }
    stitches(c, w, h, u * 5, C(0x66FFFFFF))
    val brass = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = rectShader(RectF(0f, 0f, w, h), intArrayOf(C(0xFFE9C46A), C(0xFFA67C2E)), -1f, 0f, 1f, 0f)
    }
    val k = u * 16
    c.drawPath(polygon(listOf(w - k to 0f, w to 0f, w to k)), brass)
    c.drawPath(polygon(listOf(w - k to h, w to h, w to h - k)), brass)
}

// --- colorful --------------------------------------------------------------

private val sunset: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFF2B1055), C(0xFFB0357F), C(0xFFFF8E53)), stops = floatArrayOf(0f, 0.5f, 0.78f))
    val sx = u * 54
    val sy = h * 0.6f
    val sr = u * 30
    c.saveLayer(0f, 0f, w, h, null)
    val sunRect = circle(sx, sy, sr)
    c.drawCircle(sx, sy, sr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = rectShader(sunRect, intArrayOf(C(0xFFFFE66D), C(0xFFFF6B6B)), 0f, -1f, 0f, 1f)
    })
    val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    var y = sy
    for (i in 1..6) {
        val thickness = u * 0.7f * i
        c.drawRect(0f, y, w, y + thickness, cut)
        y += thickness + u * 3.2f
    }
    c.restore()
    val sea = RectF(0f, h * 0.8f, w, h)
    c.drawRect(sea, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = rectShader(sea, intArrayOf(C(0xFF3A1462), C(0xFF14062B)), 0f, -1f, 0f, 1f)
    })
    val shine = stroke(C(0x88FFB37B), u * 0.9f)
    for (i in 0 until 5) {
        val yy = h * 0.83f + i * u * 4
        val half = u * (22 - i * 3.5f)
        c.drawLine(sx - half, yy, sx + half, yy, shine)
    }
}

private val aurora: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFF07152E), C(0xFF0C3346)))
    val random = DartRandom(11)
    val star = fill(C(0xAAFFFFFF))
    repeat(40) {
        val x = random.d() * w
        val y = random.d() * h * 0.6f
        c.drawCircle(x, y, u * (0.25f + random.d() * 0.45f), star)
    }
    fun ribbon(y: Float, sway: Float, color: Int) {
        val path = Path().apply {
            moveTo(-u * 10, y)
            cubicTo(u * 25, y - sway, u * 60, y + sway, u * 110, y - sway * 0.6f)
            lineTo(u * 110, y - sway * 0.6f + u * 14)
            cubicTo(u * 60, y + sway + u * 14, u * 25, y - sway + u * 18, -u * 10, y + u * 16)
            close()
        }
        c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; maskFilter = blur(u * 4) })
    }
    ribbon(h * 0.22f, u * 14, C(0x8833C9FF))
    ribbon(h * 0.36f, u * 18, C(0x993CF2A5))
    ribbon(h * 0.5f, u * 12, C(0x77B06CFF))
    c.drawPath(Path().apply {
        moveTo(0f, h * 0.86f)
        quadTo(u * 40, h * 0.78f, w, h * 0.88f)
        lineTo(w, h)
        lineTo(0f, h)
        close()
    }, fill(C(0xFF041019)))
}

private val candy: CoverPaint = { c, w, h ->
    val u = w / 100
    val colors = intArrayOf(C(0xFFFF6F91), C(0xFFFFC75F), C(0xFFF9F871), C(0xFF00C9A7), C(0xFF4D8AF0), C(0xFF9B5DE5))
    c.save()
    c.translate(w / 2, h / 2)
    c.rotate(-45f)
    val reach = h * 1.2f
    var i = 0
    var x = -reach
    while (x < reach) {
        c.drawRect(x, -reach, x + u * 9, reach, fill(colors[i++ % colors.size]))
        x += u * 9
    }
    c.restore()
}

private val mesh: CoverPaint = { c, w, h ->
    val u = w / 100
    c.drawRect(0f, 0f, w, h, fill(C(0xFFFFE6F2)))
    glow(c, u * 15, h * 0.18f, u * 75, C(0xFFFF6FB5))
    glow(c, u * 95, h * 0.32f, u * 70, C(0xFF6FA8FF))
    glow(c, u * 35, h * 0.78f, u * 80, C(0xFFFFD36F))
    glow(c, u * 95, h * 0.95f, u * 60, C(0xFF9B6FFF))
    val sparkle = fill(C(0xCCFFFFFF))
    for ((x, y, r) in listOf(Triple(70f, 0.15f, 2.4f), Triple(25f, 0.5f, 1.6f), Triple(80f, 0.68f, 2.0f))) {
        val cx = u * x
        val cy = h * y
        val k = u * r
        c.drawPath(Path().apply {
            moveTo(cx, cy - k * 2)
            quadTo(cx, cy, cx + k * 2, cy)
            quadTo(cx, cy, cx, cy + k * 2)
            quadTo(cx, cy, cx - k * 2, cy)
            quadTo(cx, cy, cx, cy - k * 2)
        }, sparkle)
    }
}

private class CitrusSlice(val x: Float, val y: Float, val r: Float, val kind: Pair<Int, Int>)

private val citrus: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFFFFE680), C(0xFFFFC93C)))
    fun slice(cx: Float, cy: Float, r: Float, rind: Int, flesh: Int) {
        c.drawCircle(cx, cy, r, fill(rind))
        c.drawCircle(cx, cy, r * 0.88f, fill(C(0xFFFFFBEA)))
        c.drawCircle(cx, cy, r * 0.8f, fill(flesh))
        val pith = stroke(C(0xFFFFFBEA), r * 0.06f)
        for (i in 0 until 9) {
            val a = i * TAU / 9
            c.drawLine(cx, cy, cx + cos(a) * r * 0.8f, cy + sin(a) * r * 0.8f, pith)
        }
        c.drawCircle(cx, cy, r * 0.1f, fill(C(0xFFFFFBEA)))
    }
    val orange = C(0xFFFF8C1A) to C(0xFFFFB04A)
    val lime = C(0xFF4FA83A) to C(0xFFA8E063)
    val grapefruit = C(0xFFE8505B) to C(0xFFFF8A80)
    for (s in listOf<CitrusSlice>(
        CitrusSlice(18f, 0.12f, 20f, orange), CitrusSlice(82f, 0.26f, 16f, lime), CitrusSlice(40f, 0.44f, 13f, grapefruit),
        CitrusSlice(90f, 0.6f, 22f, orange), CitrusSlice(16f, 0.72f, 17f, lime), CitrusSlice(58f, 0.9f, 19f, grapefruit),
    )) {
        val cx = u * s.x
        val cy = h * s.y
        leaf(c, cx + u * s.r * 0.3f, cy - u * s.r * 0.7f, u * s.r * 0.9f, 0.7f, C(0xFF3E8E41))
        slice(cx, cy, u * s.r, s.kind.first, s.kind.second)
    }
}

private val arches: CoverPaint = { c, w, h ->
    val u = w / 100
    c.drawRect(0f, 0f, w, h, fill(C(0xFFF7DCCB)))
    c.drawCircle(u * 76, h * 0.2f, u * 10, fill(C(0xFFF28F3B)))
    val colors = intArrayOf(C(0xFFC8553D), C(0xFFF28F3B), C(0xFFF6BD60), C(0xFF84A98C), C(0xFF52796F))
    val cx = u * 50
    val cy = h * 0.96f
    for (i in colors.indices) {
        val r = u * (46 - i * 8.5f)
        c.drawArc(circle(cx, cy, r), 180f, 180f, false, stroke(colors[i], u * 7).apply { strokeCap = Paint.Cap.BUTT })
    }
    val dot = fill(C(0x66C8553D))
    val random = DartRandom(5)
    repeat(24) {
        val x = u * (10 + random.d() * 85)
        val y = h * (0.05f + random.d() * 0.38f)
        c.drawCircle(x, y, u * 0.9f, dot)
    }
}

// --- patterns --------------------------------------------------------------

private val bloom: CoverPaint = { c, w, h ->
    val u = w / 100
    c.drawRect(0f, 0f, w, h, fill(C(0xFFFFF7EA)))
    val petals = intArrayOf(C(0xFFFF7A90), C(0xFFFFB347), C(0xFF7EC8E3), C(0xFFB388EB), C(0xFFFF6F61), C(0xFFFFD23F))
    val random = DartRandom(42)
    val rows = ceil(h / (u * 22)).toInt() + 1
    for (row in 0 until rows) {
        for (col in 0 until 5) {
            val x = u * (col * 24 + (if (row % 2 == 1) 12 else 0) + random.d() * 8 - 4)
            val y = row * u * 22 + random.d() * u * 8 - u * 4
            val r = u * (7 + random.d() * 5)
            val turn = random.d() * TAU
            leaf(c, x, y, r * 1.5f, turn, C(0xFF4CAF7A))
            leaf(c, x, y, r * 1.3f, turn + 2.4f, C(0xFF2E8B57))
            val petal = petals[random.nextInt(petals.size)]
            val middle = if (petal == C(0xFFFFD23F)) C(0xFFE85D04) else C(0xFFFFD23F)
            flower(c, x, y, r, petal, middle, petals = 5 + random.nextInt(3), turn = turn)
        }
    }
}

private val terrazzo: CoverPaint = { c, w, h ->
    val u = w / 100
    c.drawRect(0f, 0f, w, h, fill(C(0xFFF3EDE5)))
    val colors = intArrayOf(C(0xFFE76F51), C(0xFF2A9D8F), C(0xFFF4A261), C(0xFF264653), C(0xFFE9C46A), C(0xFFD8A7B1))
    val random = DartRandom(9)
    val count = (h / w * 55).roundToInt()
    repeat(count) {
        val cx = random.d() * w
        val cy = random.d() * h
        val sides = 4 + random.nextInt(3)
        val r = u * (1.4f + random.d() * 3.6f)
        val path = Path()
        for (k in 0 until sides) {
            val a = k * TAU / sides + random.d() * 0.8f
            val d = r * (0.6f + random.d() * 0.5f)
            val px = cx + cos(a) * d
            val py = cy + sin(a) * d
            if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        c.drawPath(path, fill(colors[random.nextInt(colors.size)]))
    }
}

private val confetti: CoverPaint = { c, w, h ->
    val u = w / 100
    c.drawRect(0f, 0f, w, h, fill(C(0xFFF6F8FF)))
    val colors = intArrayOf(C(0xFF5B8DEF), C(0xFFFF7EB6), C(0xFFFFC542), C(0xFF3DD9B3), C(0xFFA78BFA))
    val random = DartRandom(21)
    val count = (h / w * 42).roundToInt()
    repeat(count) {
        val px = random.d() * w
        val py = random.d() * h
        val a = random.d() * PIf
        val l = u * (5 + random.d() * 6)
        val paint = stroke(colors[random.nextInt(colors.size)], u * 2.2f)
        if (random.nextInt(4) == 0) {
            c.drawCircle(px, py, u * 1.6f, paint.apply { style = Paint.Style.FILL })
        } else {
            c.drawLine(px, py, px + cos(a) * l, py + sin(a) * l, paint)
        }
    }
}

private val polka: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFFF2557A), C(0xFFD62850)))
    val dot = fill(C(0xF2FFF4F6))
    var row = 0
    var y = u * 4
    while (y < h + u * 6) {
        var x = if (row % 2 == 1) u * 10 else u * 4
        while (x < w + u * 6) { c.drawCircle(x, y, u * 2.6f, dot); x += u * 12 }
        y += u * 10
        row++
    }
}

private val waves: CoverPaint = { c, w, h ->
    val u = w / 100
    val r = u * 11
    val bg = C(0xFF15325E)
    c.drawRect(0f, 0f, w, h, fill(bg))
    val f = fill(bg)
    val lines = listOf(stroke(C(0xFFFFFFFF), u * 0.9f), stroke(C(0xFF7FB3E6), u * 0.9f), stroke(C(0xFF4B86C5), u * 0.9f))
    var row = 0
    var y = 0f
    while (y < h + r * 2) {
        var x = if (row % 2 == 1) r else 0f
        while (x < w + r * 2) {
            c.drawCircle(x, y, r, f)
            for (k in 0 until 3) c.drawCircle(x, y, r * (0.95f - k * 0.28f), lines[k])
            x += r * 2
        }
        y += r * 0.5f
        row++
    }
}

private val memphis: CoverPaint = { c, w, h ->
    val u = w / 100
    c.drawRect(0f, 0f, w, h, fill(C(0xFFFFD93D)))
    val ink = C(0xFF2D3047)
    val random = DartRandom(13)
    val count = (h / w * 18).roundToInt()
    for (i in 0 until count) {
        val px = random.d() * w
        val py = random.d() * h
        val size = u * (4 + random.d() * 5)
        when (i % 5) {
            0 -> {
                val path = Path().apply { moveTo(px, py) }
                for (k in 1..4) path.lineTo(px + k * size * 0.5f, py + (if (k % 2 == 1) -size * 0.5f else 0f))
                c.drawPath(path, stroke(ink, u * 1.4f))
            }
            1 -> c.drawCircle(px, py, size * 0.6f, fill(C(0xFFFF6B6B)))
            2 -> c.drawCircle(px, py, size * 0.55f, stroke(C(0xFF2BB5A8), u * 1.4f))
            3 -> c.drawPath(
                polygon(listOf(px to py - size * 0.6f, px + size * 0.6f to py + size * 0.5f, px - size * 0.6f to py + size * 0.5f)),
                fill(C(0xFF6A4C93)),
            )
            else -> {
                val path = Path().apply {
                    moveTo(px, py)
                    cubicTo(px + size * 0.4f, py - size * 0.6f, px + size * 0.8f, py + size * 0.6f, px + size * 1.4f, py)
                }
                c.drawPath(path, stroke(C(0xFF3A86FF), u * 1.4f))
            }
        }
    }
    val dot = fill(ink)
    repeat(count * 2) {
        val x = random.d() * w
        val y = random.d() * h
        c.drawCircle(x, y, u * 0.8f, dot)
    }
}

private val honey: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFFFFBF3C), C(0xFFFF8F00)))
    val r = u * 8
    val cw = sqrt(3f) * r
    val line = stroke(C(0x66FFFFFF), u * 0.9f)
    val filled = fill(C(0x33FFFFFF))
    val random = DartRandom(17)
    var row = 0
    var y = 0f
    while (y < h + r) {
        var x = if (row % 2 == 1) cw / 2 else 0f
        while (x < w + cw) {
            val path = Path()
            for (k in 0 until 6) {
                val a = PIf / 6 + k * PIf / 3
                val px = x + cos(a) * r
                val py = y + sin(a) * r
                if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close()
            if (random.nextInt(5) == 0) c.drawPath(path, filled)
            c.drawPath(path, line)
            x += cw
        }
        y += r * 1.5f
        row++
    }
}

private val leaves: CoverPaint = { c, w, h ->
    val u = w / 100
    c.drawRect(0f, 0f, w, h, fill(C(0xFF1C4A37)))
    val colors = intArrayOf(C(0xFF2E7D57), C(0xFF3FA66B), C(0xFF7BC67E), C(0xFFB5E48C), C(0xFF145C3F))
    val random = DartRandom(31)
    val count = (h / w * 30).roundToInt()
    repeat(count) {
        val x = random.d() * w
        val y = random.d() * h * 1.1f
        val length = u * (14 + random.d() * 14)
        val turn = random.d() * TAU
        leaf(c, x, y, length, turn, colors[random.nextInt(colors.size)])
    }
}

private val graph: CoverPaint = { c, w, h ->
    val u = w / 100
    c.drawRect(0f, 0f, w, h, fill(C(0xFFB9F0D3)))
    val line = stroke(C(0x8CFFFFFF), u * 0.4f)
    var x = u * 6
    while (x < w) { c.drawLine(x, 0f, x, h, line); x += u * 6 }
    var y = u * 6
    while (y < h) { c.drawLine(0f, y, w, y, line); y += u * 6 }
    val ink = C(0xFF1B4D3E)
    val pen = stroke(ink, u * 1.2f)
    val star = Path()
    val scx = u * 30
    val scy = h * 0.2f
    for (k in 0 until 10) {
        val a = -PIf / 2 + k * PIf / 5
        val d = if (k % 2 == 0) u * 9 else u * 4
        val px = scx + cos(a) * d
        val py = scy + sin(a) * d
        if (k == 0) star.moveTo(px, py) else star.lineTo(px, py)
    }
    star.close()
    c.drawPath(star, pen)
    val hx = u * 72
    val hy = h * 0.46f
    c.drawPath(Path().apply {
        moveTo(hx, hy + u * 8)
        cubicTo(hx - u * 14, hy - u * 2, hx - u * 6, hy - u * 12, hx, hy - u * 4)
        cubicTo(hx + u * 6, hy - u * 12, hx + u * 14, hy - u * 2, hx, hy + u * 8)
    }, fill(C(0xFFFF7B9C)))
    val spiral = Path()
    val pcx = u * 34
    val pcy = h * 0.74f
    var a = 0.0
    while (a < TAU * 2.6) {
        val px = pcx + cos(a).toFloat() * (u * 0.9f * a.toFloat())
        val py = pcy + sin(a).toFloat() * (u * 0.9f * a.toFloat())
        if (a == 0.0) spiral.moveTo(px, py) else spiral.lineTo(px, py)
        a += 0.2
    }
    c.drawPath(spiral, pen)
    val squiggle = Path().apply { moveTo(u * 60, h * 0.86f) }
    for (k in 0 until 4) {
        val sx = u * (60 + k * 7)
        squiggle.quadTo(sx + u * 3.5f, h * 0.86f + (if (k % 2 == 0) -u * 3 else u * 3), sx + u * 7, h * 0.86f)
    }
    c.drawPath(squiggle, pen)
}

// --- dark ------------------------------------------------------------------

private val galaxy: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFF0B0A2A), C(0xFF2A1458), C(0xFF4B1D6B)))
    glow(c, u * 20, h * 0.7f, u * 55, C(0x55FF4FA3))
    glow(c, u * 85, h * 0.55f, u * 45, C(0x4433D6FF))
    val random = DartRandom(2)
    repeat(110) {
        val x = random.d() * w
        val y = random.d() * h
        val r = u * (0.15f + random.d() * 0.55f)
        c.drawCircle(x, y, r, fill(alpha(C(0xFFFFFFFF), 0.3f + random.d() * 0.7f)))
    }
    val px = u * 64
    val py = h * 0.3f
    val r = u * 14
    val ring = stroke(C(0xCCFFE1B0), u * 1.6f)
    val ringRect = centered(0f, 0f, r * 3.4f, r * 0.9f)
    c.save()
    c.translate(px, py)
    c.rotate(-0.35f * DEG)
    c.drawArc(ringRect, 180f, 180f, false, ring)
    c.restore()
    c.drawCircle(px, py, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = rectShader(circle(px, py, r), intArrayOf(C(0xFFFFC27A), C(0xFFE8577E), C(0xFF6B2A7A)), -1f, -1f, 1f, 1f)
    })
    c.save()
    c.translate(px, py)
    c.rotate(-0.35f * DEG)
    c.drawArc(ringRect, 0f, 180f, false, ring)
    c.restore()
}

private val midnight: CoverPaint = { c, w, h ->
    val u = w / 100
    c.drawRect(0f, 0f, w, h, fill(C(0xFF141416)))
    val random = DartRandom(8)
    for (i in 0 until 9) {
        val cx = u * (i * 13 + random.d() * 6)
        val cy = h * (0.68f + random.d() * 0.3f)
        val r = u * (10 + random.d() * 6)
        val turn = random.d()
        flower(c, cx, cy, r, C(0xFFF4F4F6), C(0xFF3AB0FF), petals = 6, turn = turn)
    }
    val dot = fill(C(0xFF3AB0FF))
    repeat(14) {
        val x = random.d() * w
        val y = h * (0.55f + random.d() * 0.12f)
        c.drawCircle(x, y, u * 0.9f, dot)
    }
}

private val neon: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFF0D0221), C(0xFF1B0B45)))
    fun neon(path: Path, color: Int) {
        c.drawPath(path, stroke(alpha(color, 0.6f), u * 3).apply { maskFilter = blur(u * 1.6f) })
        c.drawPath(path, stroke(lerpColor(color, C(0xFFFFFFFF), 0.35f), u * 0.9f))
    }
    val horizon = h * 0.66f
    val floor = stroke(C(0x99B14CFF), u * 0.5f)
    for (k in -6..6) c.drawLine(u * 50 + k * u * 4, horizon, u * 50 + k * u * 26, h, floor)
    for (k in 0 until 7) {
        val y = horizon + (h - horizon) * (k / 6.0).pow(1.7).toFloat()
        c.drawLine(0f, y, w, y, floor)
    }
    neon(Path().apply { addOval(circle(u * 50, h * 0.42f, u * 22), Path.Direction.CW) }, C(0xFFFF2E97))
    neon(polygon(listOf(u * 26 to h * 0.3f, u * 40 to h * 0.12f, u * 54 to h * 0.3f)), C(0xFF00F0FF))
    val zig = Path().apply { moveTo(u * 58, h * 0.16f) }
    for (k in 1..5) zig.lineTo(u * (58 + k * 6), h * 0.16f + (if (k % 2 == 1) u * 6 else 0f))
    neon(zig, C(0xFFFFE600))
}

private val marble: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFF222225), C(0xFF0E0E10)), -1f, -1f, 1f, 1f)
    val random = DartRandom(4)
    for (i in 0 until 7) {
        val y = h * random.d()
        val path = Path().apply { moveTo(-u * 5, y) }
        var x = -u * 5
        var yy = y
        while (x < w + u * 10) {
            val nx = x + u * (12 + random.d() * 16)
            val ny = yy + u * (random.d() * 26 - 10)
            val qx = (x + nx) / 2 + u * 4
            val qy = yy + u * (random.d() * 12 - 6)
            path.quadTo(qx, qy, nx, ny)
            x = nx
            yy = ny
        }
        val gold = i % 2 == 0
        if (gold) c.drawPath(path, stroke(C(0x55D4AF37), u * 2.4f).apply { maskFilter = blur(u * 1.2f) })
        c.drawPath(path, stroke(if (gold) C(0xFFE6C463) else C(0x40FFFFFF), u * (if (gold) 0.7f else 0.4f) + u * random.d() * 0.5f))
    }
}

private val peaks: CoverPaint = { c, w, h ->
    val u = w / 100
    gradient(c, w, h, intArrayOf(C(0xFF0F2027), C(0xFF203A43), C(0xFF2C5364)))
    val random = DartRandom(6)
    repeat(50) {
        val x = random.d() * w
        val y = random.d() * h * 0.5f
        c.drawCircle(x, y, u * (0.2f + random.d() * 0.4f), fill(C(0xBBFFFFFF)))
    }
    val mx = u * 72
    val my = h * 0.2f
    glow(c, mx, my, u * 22, C(0x55FFF4D6))
    c.drawCircle(mx, my, u * 8, fill(C(0xFFFFF4D6)))
    fun range(base: Float, jag: Float, color: Int, seed: Long) {
        val rnd = DartRandom(seed)
        val path = Path().apply { moveTo(0f, h); lineTo(0f, base) }
        var x = 0f
        while (x < w) {
            val peak = x + u * (8 + rnd.d() * 10)
            val next = peak + u * (8 + rnd.d() * 10)
            path.lineTo(peak, base - u * jag * (0.4f + rnd.d() * 0.8f))
            path.lineTo(next, base - u * rnd.d() * 4)
            x = next
        }
        path.lineTo(w, h)
        path.close()
        c.drawPath(path, fill(color))
    }
    range(h * 0.58f, 22f, C(0xFF3E5C76), 1)
    range(h * 0.7f, 18f, C(0xFF2B4257), 2)
    range(h * 0.84f, 14f, C(0xFF16232F), 3)
}

// --- pastel: drawn on a 300 × 400 board scaled to cover the size ("xMidYMid slice") ---

private fun board(c: Canvas, w: Float, h: Float, background: Int, draw: (Canvas) -> Unit) {
    c.drawRect(0f, 0f, w, h, fill(background))
    val scale = max(w / 300f, h / 400f)
    c.save()
    c.translate((w - 300 * scale) / 2, (h - 400 * scale) / 2)
    c.scale(scale, scale)
    draw(c)
    c.restore()
}

private val svgPaths = HashMap<String, Path>()

private fun svg(data: String): Path = synchronized(svgPaths) {
    svgPaths.getOrPut(data) { PathParser.createPathFromPathData(data) }
}

private val mountains: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFE8E1FB)) { c ->
        c.drawCircle(210f, 120f, 34f, fill(C(0xFFFFF1C9)))
        c.drawPath(svg("M0 300l80-110 60 70 50-60 110 130v70H0z"), fill(C(0xFFB9A8F2)))
        c.drawPath(svg("M0 330l70-60 70 50 60-40 100 70v50H0z"), fill(C(0xFF8F79E0)))
    }
}

private val tide: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFE3EDFB)) { c ->
        val colors = intArrayOf(C(0xFFBFD9F4), C(0xFF99C2EC), C(0xFF6FA6DE), C(0xFF4C88C9))
        for (i in colors.indices) {
            val y = 200 + i * 50
            c.drawPath(svg("M0 ${y}c50-24 100 24 150 0s100-24 150 0V400H0z"), fill(colors[i]))
        }
    }
}

private val sunrise: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFFDF1EC)) { c ->
        val bands = intArrayOf(C(0xFFFBE3DA), C(0xFFF7CDBE), C(0xFFF2B7A2), C(0xFFEC9F86), C(0xFFE58A6E))
        for (i in bands.indices) c.drawRect(0f, 200f + i * 40, 300f, 240f + i * 40, fill(bands[i]))
        c.drawCircle(150f, 200f, 60f, fill(C(0xFFFFF1C9)))
    }
}

private val bauhaus: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFFAF7F2)) { c ->
        c.drawCircle(90f, 110f, 60f, fill(C(0xFFF2C2B1)))
        c.drawRect(150f, 160f, 260f, 270f, fill(C(0xFFCFC2F5)))
        c.drawPath(svg("M40 360l80-140 80 140z"), fill(C(0xFFEBD69F)))
        c.drawCircle(215f, 215f, 28f, fill(C(0xFFFBE3DA)))
    }
}

private val blobs: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFFFFFFF)) { c ->
        c.drawPath(svg("M40 120c0-60 80-90 120-50s100 10 100 70-60 80-110 60S40 180 40 120z"), fill(C(0xFFE6DEFB)))
        c.drawPath(svg("M60 300c10-50 80-60 120-40s80 20 70 70-90 60-130 50-70-30-60-80z"), fill(C(0xFFDCEFE9)))
    }
}

private val roseRings: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFF8DDE6)) { c ->
        val ring = C(0xFFEFC1D0)
        c.drawCircle(150f, 200f, 110f, stroke(ring, 2f))
        c.drawCircle(150f, 200f, 80f, stroke(ring, 2f))
        c.drawCircle(150f, 200f, 50f, fill(ring))
    }
}

private val botanical: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFDCEFE9)) { c ->
        val leaves = svg(
            "M150 330c-40-10-70-40-80-80 40 5 70 35 80 80zM150 270c40-10 70-40 " +
                "80-80-40 5-70 35-80 80zM150 210c-30-10-50-35-55-65 30 5 50 30 55 " +
                "65zM150 160c25-12 40-35 40-60-25 8-38 30-40 60z",
        )
        c.drawPath(leaves, fill(C(0xFFA8D5C4)))
        val s = stroke(C(0xFF2F7D65), 3f)
        c.drawLine(150f, 400f, 150f, 150f, s)
        c.drawPath(leaves, s)
    }
}

private val softLinen: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFF4EEDF)) { c ->
        val paint = stroke(C(0xFFE6DDC8), 0.8f).apply { strokeCap = Paint.Cap.BUTT }
        var x = 3f
        while (x < 300) { c.drawLine(x, 0f, x, 400f, paint); x += 6 }
        var y = 3f
        while (y < 400) { c.drawLine(0f, y, 300f, y, paint); y += 6 }
    }
}

private val sketchGrid: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFF7F8FB)) { c ->
        val paint = stroke(C(0xFFD8DCE8), 1f).apply { strokeCap = Paint.Cap.BUTT }
        var x = 0f
        while (x <= 300) { c.drawLine(x, 0f, x, 400f, paint); x += 20 }
        var y = 0f
        while (y <= 400) { c.drawLine(0f, y, 300f, y, paint); y += 20 }
    }
}

private class Chip(val x: Float, val y: Float, val rx: Float, val ry: Float, val turn: Float, val color: Int)

private val pastelTerrazzo: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFF6F3EE)) { c ->
        val chips = listOf(
            Chip(50f, 60f, 14f, 8f, 20f, C(0xFFF2C2B1)),
            Chip(140f, 40f, 10f, 6f, -30f, C(0xFFB5DDD0)),
            Chip(230f, 90f, 16f, 9f, 45f, C(0xFFCFC2F5)),
            Chip(80f, 160f, 9f, 6f, 10f, C(0xFFEBD69F)),
            Chip(190f, 190f, 13f, 7f, -15f, C(0xFFF2C2B1)),
            Chip(40f, 260f, 12f, 8f, 60f, C(0xFFCFC2F5)),
            Chip(140f, 300f, 15f, 8f, -40f, C(0xFFB5DDD0)),
            Chip(250f, 290f, 9f, 6f, 25f, C(0xFFEBD69F)),
            Chip(100f, 370f, 13f, 7f, 5f, C(0xFFCFC2F5)),
            Chip(220f, 370f, 10f, 6f, -60f, C(0xFFF2C2B1)),
        )
        for (k in chips) {
            c.save()
            c.translate(k.x, k.y)
            c.rotate(k.turn)
            c.drawOval(centered(0f, 0f, k.rx * 2, k.ry * 2), fill(k.color))
            c.restore()
        }
    }
}

private val charcoal: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFF2B2B30)) { c ->
        c.drawLine(0f, 340f, 300f, 340f, stroke(C(0xFF3A3A40), 2f))
        c.drawCircle(240f, 70f, 6f, fill(C(0xFF6E56CF)))
    }
}

private val night: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFF24305E)) { c ->
        val moon = C(0xFFF3EBD2)
        c.drawCircle(200f, 110f, 40f, fill(moon))
        c.drawCircle(216f, 98f, 36f, fill(C(0xFF24305E)))
        val stars = listOf(
            Triple(60f, 80f, 2.0f), Triple(110f, 150f, 1.5f), Triple(40f, 220f, 2.2f), Triple(240f, 240f, 1.6f),
            Triple(150f, 60f, 1.4f), Triple(90f, 300f, 2.0f), Triple(220f, 330f, 1.8f), Triple(260f, 180f, 1.2f),
            Triple(170f, 260f, 1.5f),
        )
        for ((x, y, r) in stars) c.drawCircle(x, y, r, fill(moon))
    }
}

private val dunes: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFFDF1EC)) { c ->
        c.drawCircle(210f, 120f, 30f, fill(C(0xFFFFF1C9)))
        c.drawPath(svg("M0 250C80 200 170 230 300 210V400H0z"), fill(C(0xFFF7D9C4)))
        c.drawPath(svg("M0 300C90 260 200 300 300 270V400H0z"), fill(C(0xFFEFBFA3)))
        c.drawPath(svg("M0 350C100 320 190 360 300 330V400H0z"), fill(C(0xFFE3A283)))
    }
}

private val clouds: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFDCE8FB)) { c ->
        c.drawCircle(225f, 80f, 26f, fill(C(0xFFFFF1C9)))
        fun cloud(puffs: List<Triple<Float, Float, Float>>, base: RectF, color: Int) {
            val paint = fill(color)
            for ((x, y, r) in puffs) c.drawCircle(x, y, r, paint)
            c.drawRoundRect(base, base.height() / 2, base.height() / 2, paint)
        }
        val white = C(0xFFFFFFFF)
        cloud(listOf(Triple(70f, 160f, 26f), Triple(100f, 148f, 32f), Triple(132f, 162f, 24f)), RectF(60f, 160f, 144f, 186f), white)
        cloud(listOf(Triple(180f, 270f, 30f), Triple(216f, 256f, 36f), Triple(252f, 274f, 26f)), RectF(166f, 270f, 270f, 300f), white)
        cloud(listOf(Triple(50f, 340f, 18f), Triple(74f, 332f, 22f)), RectF(40f, 340f, 96f, 358f), C(0xFFF4F8FE))
    }
}

private val sageHills: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFEEF6F1)) { c ->
        c.drawCircle(90f, 130f, 32f, fill(C(0xFFFFF1C9)))
        c.drawPath(svg("M0 260C60 220 120 230 170 255S260 270 300 240V400H0z"), fill(C(0xFFCDE8DC)))
        c.drawPath(svg("M0 310C70 280 140 300 200 290S270 280 300 295V400H0z"), fill(C(0xFFA8D5C4)))
        c.drawPath(svg("M0 355C80 335 160 360 220 345S280 335 300 345V400H0z"), fill(C(0xFF7FBFA8)))
    }
}

private val blossom: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFF8DDE6)) { c ->
        val petal = fill(C(0xFFFFFFFF))
        val middle = fill(C(0xFFF6D365))
        val petals = listOf(0f to -13f, 12.4f to -4f, 7.6f to 10.5f, -7.6f to 10.5f, -12.4f to -4f)
        val flowers = listOf(70f to 80f, 220f to 120f, 140f to 200f, 60f to 300f, 230f to 320f)
        for ((x, y) in flowers) {
            for ((dx, dy) in petals) c.drawCircle(x + dx, y + dy, 11f, petal)
            c.drawCircle(x, y, 6f, middle)
        }
        val dot = fill(C(0xFFF2B7C7))
        for ((x, y) in listOf(180f to 50f, 40f to 190f, 250f to 220f, 140f to 360f)) c.drawCircle(x, y, 5f, dot)
    }
}

private val moonrise: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFE8E1FB)) { c ->
        c.drawCircle(190f, 120f, 44f, fill(C(0xFFFFF1C9)))
        c.drawCircle(210f, 106f, 40f, fill(C(0xFFE8E1FB)))
        val star = fill(C(0xFFFFFFFF))
        for ((x, y, r) in listOf(
            Triple(70f, 80f, 3.0f), Triple(110f, 160f, 2.4f), Triple(250f, 200f, 2.6f), Triple(60f, 210f, 2.0f), Triple(150f, 60f, 2.2f),
        )) c.drawCircle(x, y, r, star)
        c.drawPath(svg("M0 320C70 290 150 300 210 315S280 320 300 310V400H0z"), fill(C(0xFFCFC2F5)))
        c.drawPath(svg("M0 360C90 340 170 355 300 345V400H0z"), fill(C(0xFFB9A8F2)))
    }
}

private val ribbons: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFF6F3EE)) { c ->
        val colors = intArrayOf(C(0xFFCFC2F5), C(0xFFF2C2B1), C(0xFFB5DDD0), C(0xFFEBD69F), C(0xFFCFC2F5))
        for (i in colors.indices) {
            val y = 80 + i * 70
            c.drawPath(svg("M-10 ${y}c40-30 80 30 120 0s80-30 120 0 80 30 120 0"), stroke(colors[i], 8f))
        }
    }
}

private val window: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFFBE3DA)) { c ->
        val arch = svg("M70 360V180a80 80 0 0 1 160 0v180z")
        c.drawPath(arch, fill(C(0xFFF7CDBE)))
        c.save()
        c.clipPath(arch)
        c.drawCircle(150f, 220f, 36f, fill(C(0xFFFFF1C9)))
        c.drawPath(svg("M60 300c40-30 80-20 100 0s60 20 90-10v80H60z"), fill(C(0xFFEC9F86)))
        c.restore()
    }
}

private val pebbles: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFE3EDFB)) { c ->
        val stones = listOf(
            listOf(330f, 80f, 30f) to C(0xFF99C2EC),
            listOf(275f, 62f, 26f) to C(0xFFB5DDD0),
            listOf(226f, 46f, 22f) to C(0xFFEBD69F),
            listOf(186f, 32f, 18f) to C(0xFFF2C2B1),
            listOf(154f, 20f, 13f) to C(0xFFCFC2F5),
        )
        for ((s, color) in stones) c.drawOval(centered(150f, s[0], s[1] * 2, s[2] * 2), fill(color))
    }
}

private val tulips: CoverPaint = { c0, w, h ->
    board(c0, w, h, C(0xFFDCEFE9)) { c ->
        val leafPaths = listOf(
            svg("M150 320c-20-10-35-30-38-50 20 5 34 25 38 50z"),
            svg("M210 340c18-10 30-28 32-46-18 5-30 22-32 46z"),
        )
        val stem = stroke(C(0xFF2F7D65), 3f).apply { strokeCap = Paint.Cap.BUTT }
        c.drawLine(90f, 400f, 90f, 230f, stem)
        c.drawLine(150f, 400f, 150f, 180f, stem)
        c.drawLine(210f, 400f, 210f, 250f, stem)
        for (l in leafPaths) {
            c.drawPath(l, stem)
            c.drawPath(l, fill(C(0xFFA8D5C4)))
        }
        for ((data, color) in listOf(
            "M70 230q0-40 20-40t20 40q-20 14-40 0z" to C(0xFFF2B7C7),
            "M130 180q0-40 20-40t20 40q-20 14-40 0z" to C(0xFFCFC2F5),
            "M190 250q0-40 20-40t20 40q-20 14-40 0z" to C(0xFFF2C27B),
        )) c.drawPath(svg(data), fill(color))
    }
}

// --- dark patterns, same 300 × 400 board ------------------------------------

/** [board] on a dark [background], with a darker [spine] strip under the binding's shading. */
private fun darkBoard(c: Canvas, w: Float, h: Float, background: Int, spine: Int, draw: (Canvas) -> Unit) {
    board(c, w, h, background, draw)
    c.drawRect(0f, 0f, w * 0.075f, h, fill(spine))
}

private val midnightGrid: CoverPaint = { c0, w, h ->
    darkBoard(c0, w, h, C(0xFF141A33), C(0xFF0B0F22)) { c ->
        val minor = stroke(C(0x993B4A7A), 1f).apply { strokeCap = Paint.Cap.BUTT }
        val major = stroke(C(0xFF3B4A7A), 1f).apply { strokeCap = Paint.Cap.BUTT }
        var x = 0
        while (x <= 300) { c.drawLine(x.toFloat(), 0f, x.toFloat(), 400f, if (x % 100 == 0) major else minor); x += 20 }
        var y = 0
        while (y <= 400) { c.drawLine(0f, y.toFloat(), 300f, y.toFloat(), if (y % 100 == 0) major else minor); y += 20 }
        c.drawCircle(210f, 120f, 46f, stroke(C(0xB38FA6FF), 2f))
        c.drawCircle(210f, 120f, 2.5f, fill(C(0xB38FA6FF)))
    }
}

private val constellation: CoverPaint = { c0, w, h ->
    darkBoard(c0, w, h, C(0xFF0F1426), C(0xFF090C19)) { c ->
        c.drawPath(svg("M60 60L120 90L200 50L250 140M90 180L170 220L230 300"), stroke(C(0x8CC9B6FF), 1f))
        val star = fill(C(0xFFFFFFFF))
        val halo = fill(C(0x1FFFFFFF))
        for ((x, y, r) in listOf(
            Triple(60f, 60f, 1.6f), Triple(120f, 90f, 1.2f), Triple(200f, 50f, 2.0f), Triple(250f, 140f, 1.3f),
            Triple(90f, 180f, 1.8f), Triple(170f, 220f, 1.1f), Triple(230f, 300f, 1.7f), Triple(70f, 320f, 1.2f),
            Triple(150f, 360f, 1.5f), Triple(260f, 370f, 1.0f),
        )) {
            if (r >= 1.5f) c.drawCircle(x, y, r * 2.6f, halo)
            c.drawCircle(x, y, r, star)
        }
        val moon = Path().apply {
            op(
                Path().apply { addOval(circle(230f, 95f, 26f), Path.Direction.CW) },
                Path().apply { addOval(circle(240f, 88f, 24f), Path.Direction.CW) },
                Path.Op.DIFFERENCE,
            )
        }
        c.drawPath(moon, fill(C(0xE6F4E2A8)))
    }
}

private val charcoalTerrazzo: CoverPaint = { c0, w, h ->
    darkBoard(c0, w, h, C(0xFF25262B), C(0xFF18191D)) { c ->
        val random = DartRandom(17)
        val grit = fill(C(0x26F2EFE8))
        repeat(40) {
            val x = 30 + random.d() * 265
            val y = random.d() * 400
            c.drawCircle(x, y, 0.6f + random.d() * 0.9f, grit)
        }
        for ((data, color) in listOf(
            "M40 60l14 6-6 12-12-4z" to C(0xE6E0785B),
            "M200 40l18 4-4 14-16-6z" to C(0xE6E8C26A),
            "M120 150l12 8-8 10-10-8z" to C(0xE67FB8A8),
            "M240 200l16 2-2 16-14-4z" to C(0xE6E0785B),
            "M70 260l10 10-10 8-8-10z" to C(0xE6F2EFE8),
            "M180 300l14 6-6 12-12-6z" to C(0xE67FB8A8),
            "M90 110l12 2-2 12-10-4z" to C(0xE6E8C26A),
            "M260 330l10 8-8 8-8-8z" to C(0xE6F2EFE8),
        )) c.drawPath(svg(data), fill(color))
        c.drawCircle(150f, 90f, 4f, fill(C(0xE6F2EFE8)))
        c.drawCircle(40f, 200f, 3f, fill(C(0xE6E8C26A)))
        c.drawCircle(210f, 120f, 3f, fill(C(0xE6E0785B)))
    }
}

private val forestNight: CoverPaint = { c0, w, h ->
    darkBoard(c0, w, h, C(0xFF12261F), C(0xFF0B1914)) { c ->
        val stem = stroke(C(0xFF3F7F63), 2f)
        c.drawPath(svg("M40 380C80 300 60 220 120 160"), stem)
        c.drawPath(svg("M200 400C230 320 200 250 250 190"), stem)
        val vein = stroke(C(0x33FFFFFF), 1f)
        for ((data, color, v) in listOf(
            Triple("M120 160c-30-10-40-30-30-50 20 10 30 30 30 50z", C(0xFF2F6B52), floatArrayOf(120f, 160f, 92f, 114f)),
            Triple("M95 260c-30 0-45-15-45-35 25 0 40 15 45 35z", C(0xFF3F8A68), floatArrayOf(95f, 260f, 54f, 228f)),
            Triple("M250 190c25-5 40 5 40 25-25 5-38-5-40-25z", C(0xFF5AA585), floatArrayOf(250f, 190f, 286f, 213f)),
            Triple("M225 300c20-10 40-5 45 15-20 10-40 5-45-15z", C(0xFF2F6B52), floatArrayOf(225f, 300f, 266f, 314f)),
        )) {
            c.drawPath(svg(data), fill(color))
            c.drawLine(v[0], v[1], v[2], v[3], vein)
        }
    }
}

private val plumWaves: CoverPaint = { c0, w, h ->
    darkBoard(c0, w, h, C(0xFF2A1730), C(0xFF1D0F21)) { c ->
        val colors = intArrayOf(C(0xFF7A4A8A), C(0xFF9A5FA8), C(0xFFC07FC4), C(0xFF9A5FA8), C(0xFF7A4A8A))
        for (i in colors.indices) {
            val y = 120 + i * 50
            c.drawPath(svg("M0 ${y}q37-25 75 0t75 0 75 0 75 0"), stroke(colors[i], 3f))
        }
    }
}

private val inkMarble: CoverPaint = { c0, w, h ->
    darkBoard(c0, w, h, C(0xFF1A1D22), C(0xFF111317)) { c ->
        val vein = stroke(C(0xE65D6676), 1.2f)
        for (data in listOf(
            "M-10 80c60-30 120 40 180 0s120-30 140-10",
            "M-10 160c80 20 120-40 200 0s90 20 120 0",
            "M-10 250c50-20 110 30 170 0s120-20 150 10",
            "M-10 330c70 30 130-30 200 0s100 10 120-10",
        )) c.drawPath(svg(data), vein)
        c.drawPath(svg("M-10 200c60-25 140 35 200 5s100-25 120-5"), stroke(C(0xFFC8A96A), 2f))
    }
}

private val tealGeometry: CoverPaint = { c0, w, h ->
    darkBoard(c0, w, h, C(0xFF0E2A2E), C(0xFF08191B)) { c ->
        val outline = stroke(C(0xFF1F5A5F), 2f)
        for ((x, y) in listOf(50f to 40f, 150f to 40f, 250f to 40f, 100f to 150f, 50f to 260f, 150f to 260f, 250f to 260f)) {
            c.drawPath(svg("M$x ${y}l40 70h-80z"), outline)
        }
        c.drawPath(svg("M200 150l40 70h-80z"), fill(C(0xE6E8B04A)))
    }
}

private val gridDots: FloatArray by lazy {
    val pts = ArrayList<Float>()
    var y = 9f
    while (y < 400) {
        var x = 9f
        while (x < 300) { pts += x; pts += y; x += 18 }
        y += 18
    }
    pts.toFloatArray()
}

private val graphiteDots: CoverPaint = { c0, w, h ->
    darkBoard(c0, w, h, C(0xFF202226), C(0xFF16171A)) { c ->
        c.drawPoints(gridDots, stroke(C(0xFF4A4D55), 4f))
        val label = RectF(60f, 150f, 240f, 250f)
        c.drawRoundRect(label, 12f, 12f, fill(C(0xFF202226)))
        c.drawRoundRect(label, 12f, 12f, stroke(C(0xFFE2E2E6), 1.5f))
    }
}

private val nightCity: CoverPaint = { c0, w, h ->
    darkBoard(c0, w, h, C(0xFF141428), C(0xFF0C0C1A)) { c ->
        val star = fill(C(0x99FFFFFF))
        for ((x, y, r) in listOf(
            Triple(60f, 50f, 1.2f), Triple(120f, 110f, 1.0f), Triple(150f, 40f, 1.4f), Triple(270f, 140f, 1.0f), Triple(40f, 160f, 1.1f),
        )) c.drawCircle(x, y, r, star)
        c.drawCircle(210f, 90f, 30f, fill(C(0xFFF6D27A)))
        val building = fill(C(0xFF2C2C5E))
        for ((x, y, bw) in listOf(
            Triple(20f, 230f, 40f), Triple(65f, 190f, 50f), Triple(120f, 260f, 35f),
            Triple(160f, 210f, 45f), Triple(210f, 250f, 40f), Triple(255f, 180f, 45f),
        )) c.drawRect(x, y, x + bw, 400f, building)
        val win = fill(C(0xCCF6D27A))
        for ((x, y) in listOf(75f to 210f, 95f to 240f, 170f to 230f, 185f to 270f, 265f to 200f, 280f to 250f)) {
            c.drawRect(x, y, x + 6, y + 6, win)
        }
    }
}

private val auroraLines: CoverPaint = { c0, w, h ->
    darkBoard(c0, w, h, C(0xFF0F1720), C(0xFF090E14)) { c ->
        val star = fill(C(0xB3FFFFFF))
        for ((x, y, r) in listOf(
            Triple(50f, 60f, 1.3f), Triple(140f, 40f, 1.0f), Triple(230f, 80f, 1.5f), Triple(100f, 130f, 1.0f), Triple(260f, 150f, 1.2f),
        )) c.drawCircle(x, y, r, star)
        for ((data, color) in listOf(
            "M0 300C80 220 160 330 300 230" to C(0xF23CCF9E),
            "M0 320C90 250 170 350 300 260" to C(0xC238A3D6),
            "M0 340C100 280 180 370 300 290" to C(0xAA8A6BD8),
        )) c.drawPath(svg(data), stroke(color, 3f))
    }
}

// --- the catalogue ---------------------------------------------------------

/** Every cover (BadNotes `CoverDesign.all` and the retired ones), and how to find one by its saved id. */
object Covers {
    /** The plain covers the picker offers: four light, four dark. */
    val solidColors: List<Int> = listOf(
        C(0xFFE8E1FB), C(0xFFFBE3DA), C(0xFFDCEFE9), C(0xFFDCE8FB), // lavender, blush, mint, sky
        C(0xFF1E3A5F), C(0xFF3C3C43), C(0xFF2E5E4E), C(0xFF4B3B6E), // navy, charcoal, forest, plum
    )

    /** The design's soft cover colours: lavender, blush, mint, sand, sky, rose and paper white. */
    val pastelColors: List<Int> = listOf(
        C(0xFFE8E1FB), C(0xFFFBE3DA), C(0xFFDCEFE9), C(0xFFF7ECCF), C(0xFFDCE8FB), C(0xFFF8DDE6), C(0xFFFFFFFF),
    )

    /** [solidColors] as Compose colours (the old API). */
    val solids: List<androidx.compose.ui.graphics.Color> = solidColors.map { androidx.compose.ui.graphics.Color(it) }

    /** A plain coloured cover; its id is the colour in ARGB hex, which BadNotes saves. */
    fun solid(argb: Int): CoverDesign =
        CoverDesign((argb.toLong() and 0xFFFFFFFFL).toString(16), "Color", "Solid colors", label = true, art = solidArt(argb))

    fun solid(color: androidx.compose.ui.graphics.Color): CoverDesign = solid(color.toArgbInt())

    private fun androidx.compose.ui.graphics.Color.toArgbInt(): Int =
        ((alpha * 255 + 0.5f).toInt() shl 24) or ((red * 255 + 0.5f).toInt() shl 16) or
            ((green * 255 + 0.5f).toInt() shl 8) or (blue * 255 + 0.5f).toInt()

    /** The designed covers the picker offers, in BadNotes' order (no solid colours). */
    val designs: List<CoverDesign> = listOf(
        CoverDesign("d:botanical", "Botanical", "Simple", true, botanical),
        CoverDesign("d:arches", "Arches", "Colorful", false, arches),
        CoverDesign("d:mountains", "Mountains", "Colorful", false, mountains),
        CoverDesign("d:sunrise", "Sunrise", "Colorful", false, sunrise),
        CoverDesign("d:waves2", "Tide", "Colorful", false, tide),
        CoverDesign("d:rose", "Rose Rings", "Colorful", false, roseRings),
        CoverDesign("d:terrazzo", "Terrazzo", "Patterns", false, terrazzo),
        CoverDesign("d:confetti", "Confetti", "Patterns", false, confetti),
        CoverDesign("d:leaves", "Leaves", "Patterns", false, leaves),
        CoverDesign("d:graph", "Mint Graph", "Patterns", false, graph),
        CoverDesign("d:terrazzo2", "Pastel Terrazzo", "Patterns", false, pastelTerrazzo),
        CoverDesign("d:dunes", "Dunes", "Colorful", false, dunes),
        CoverDesign("d:clouds", "Clouds", "Colorful", false, clouds),
        CoverDesign("d:hills", "Sage Hills", "Colorful", false, sageHills),
        CoverDesign("d:moonrise", "Moonrise", "Colorful", false, moonrise),
        CoverDesign("d:window", "Window", "Colorful", false, window),
        CoverDesign("d:pebbles", "Pebbles", "Colorful", false, pebbles),
        CoverDesign("d:tulips", "Tulips", "Simple", false, tulips),
        CoverDesign("d:blossom", "Blossom", "Patterns", false, blossom),
        CoverDesign("d:ribbons", "Ribbons", "Patterns", false, ribbons),
        CoverDesign("d:midgrid", "Midnight Grid", "Dark", true, midnightGrid),
        CoverDesign("d:constellation", "Constellation", "Dark", true, constellation),
        CoverDesign("d:charterrazzo", "Charcoal Terrazzo", "Dark", true, charcoalTerrazzo),
        CoverDesign("d:forestnight", "Forest Night", "Dark", true, forestNight),
        CoverDesign("d:plumwaves", "Plum Waves", "Dark", true, plumWaves),
        CoverDesign("d:inkmarble", "Ink Marble", "Dark", true, inkMarble),
        CoverDesign("d:tealgeo", "Teal Geometry", "Dark", true, tealGeometry),
        CoverDesign("d:graphdots", "Graphite Dots", "Dark", true, graphiteDots),
        CoverDesign("d:nightcity", "Night City", "Dark", true, nightCity),
        CoverDesign("d:auroralines", "Aurora Lines", "Dark", true, auroraLines),
    )

    /** What the picker offers: [designs], then the solid colours (BadNotes `CoverDesign.all`). */
    val all: List<CoverDesign> = designs + solidColors.map { solid(it) }

    /** Covers no longer offered, still drawn for notebooks that have them. */
    val retired: List<CoverDesign> = listOf(
        CoverDesign("d:ocean", "Ocean", "Simple", true, ocean),
        CoverDesign("d:forest", "Forest", "Simple", true, forest),
        CoverDesign("d:kraft", "Kraft", "Simple", true, kraft),
        CoverDesign("d:linen", "Linen", "Simple", true, linen),
        CoverDesign("d:leather", "Leather", "Simple", true, leather),
        CoverDesign("d:sunset", "Sunset", "Colorful", false, sunset),
        CoverDesign("d:aurora", "Aurora", "Colorful", false, aurora),
        CoverDesign("d:candy", "Candy", "Colorful", false, candy),
        CoverDesign("d:mesh", "Dream", "Colorful", false, mesh),
        CoverDesign("d:citrus", "Citrus", "Colorful", false, citrus),
        CoverDesign("d:bloom", "Bloom", "Patterns", false, bloom),
        CoverDesign("d:polka", "Polka", "Patterns", false, polka),
        CoverDesign("d:waves", "Waves", "Patterns", false, waves),
        CoverDesign("d:memphis", "Memphis", "Patterns", false, memphis),
        CoverDesign("d:honey", "Honey", "Patterns", false, honey),
        CoverDesign("d:galaxy", "Galaxy", "Dark", false, galaxy),
        CoverDesign("d:midnight", "Midnight Bloom", "Dark", false, midnight),
        CoverDesign("d:neon", "Neon", "Dark", false, neon),
        CoverDesign("d:marble", "Marble", "Dark", false, marble),
        CoverDesign("d:peaks", "Night Peaks", "Dark", false, peaks),
        CoverDesign("d:linen2", "Soft Linen", "Simple", true, softLinen),
        CoverDesign("d:grid", "Sketch Grid", "Simple", true, sketchGrid),
        CoverDesign("d:bauhaus", "Bauhaus", "Colorful", false, bauhaus),
        CoverDesign("d:blobs", "Blobs", "Colorful", false, blobs),
        CoverDesign("d:charcoal", "Charcoal", "Dark", true, charcoal),
        CoverDesign("d:night", "Night", "Dark", true, night),
    )

    private val byId: Map<String, CoverDesign> = (all + retired).associateBy { it.id }

    /** The cover saved as [id], or null (no cover: the first page shows). */
    fun of(id: String): CoverDesign? {
        if (id.isEmpty()) return null
        byId[id]?.let { return it }
        return id.toLongOrNull(16)?.let { solid(it.toInt()) }
    }

    /** The cover new notebooks get (BadNotes `CoverDesign.standard`). */
    val standard: CoverDesign get() = of("d:terrazzo2")!!

    /** The picker's sections in the design's order (N28). */
    val sectionOrder = listOf("Solid colors", "Simple", "Colorful", "Patterns", "Dark")

    /** [all] by section, sections in [sectionOrder]. */
    val sections: List<Pair<String, List<CoverDesign>>> by lazy {
        val grouped = LinkedHashMap<String, MutableList<CoverDesign>>()
        for (d in all) grouped.getOrPut(d.section) { mutableListOf() }.add(d)
        sectionOrder.mapNotNull { s -> grouped[s]?.let { s to it.toList() } } +
            grouped.filterKeys { it !in sectionOrder }.map { it.key to it.value.toList() }
    }
}

/** Whether [design]'s art is dark, so text on it should be light. */
fun coverIsDark(design: CoverDesign): Boolean {
    if (design.section == "Dark") return true
    if (design.id in setOf("d:ocean", "d:forest", "d:leather")) return true
    if (design.section == "Solid colors") {
        val argb = design.id.toLongOrNull(16) ?: return false
        return luminance(argb.toInt()) < 0.3
    }
    return false
}

/** Covers whose art is busy enough that the name needs a pill behind it. */
val busyCovers = setOf("d:botanical", "d:grid", "d:linen", "d:linen2")

private val designColors = mapOf(
    "d:ocean" to C(0xFF2F6FB0), "d:forest" to C(0xFF2E6B4F), "d:kraft" to C(0xFFC49A6C), "d:linen" to C(0xFFEDE6DA),
    "d:leather" to C(0xFF7A4A2E), "d:sunset" to C(0xFFF08A5D), "d:aurora" to C(0xFF6BC5B8), "d:candy" to C(0xFFF6A6C1),
    "d:mesh" to C(0xFFB9A7F5), "d:citrus" to C(0xFFF7C948), "d:arches" to C(0xFFE9A07A), "d:bloom" to C(0xFFF4D4DC),
    "d:terrazzo" to C(0xFFF1EBE3), "d:confetti" to C(0xFFFFF4E0), "d:polka" to C(0xFFFDE2E4), "d:waves" to C(0xFFBFE0F2),
    "d:memphis" to C(0xFFFFE9A8), "d:honey" to C(0xFFF6C453), "d:leaves" to C(0xFFDCEFE9), "d:graph" to C(0xFFDCEFE9),
    "d:galaxy" to C(0xFF2B2550), "d:midnight" to C(0xFF1E2140), "d:neon" to C(0xFF1C1C2E), "d:marble" to C(0xFF2E2E33),
    "d:peaks" to C(0xFF23314F), "d:midgrid" to C(0xFF141A33), "d:constellation" to C(0xFF0F1426),
    "d:charterrazzo" to C(0xFF25262B), "d:forestnight" to C(0xFF12261F), "d:plumwaves" to C(0xFF2A1730),
    "d:inkmarble" to C(0xFF1A1D22), "d:tealgeo" to C(0xFF0E2A2E), "d:graphdots" to C(0xFF202226),
    "d:nightcity" to C(0xFF141428), "d:auroralines" to C(0xFF0F1720),
)

/** A colour standing for a cover (BadNotes `coverColor`): white for none, lavender if unknown. */
fun coverColor(design: CoverDesign?): Int {
    if (design == null) return C(0xFFFFFFFF)
    design.id.toLongOrNull(16)?.let { return it.toInt() }
    return designColors[design.id] ?: C(0xFFE8E1FB)
}
