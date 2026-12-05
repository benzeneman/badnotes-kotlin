package com.badnotes.ink.ui.onboarding.scenes

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import com.badnotes.ink.ui.onboarding.Cam
import com.badnotes.ink.ui.onboarding.Curves
import com.badnotes.ink.ui.onboarding.Drawn
import com.badnotes.ink.ui.onboarding.InkLine
import com.badnotes.ink.ui.onboarding.InkPage
import com.badnotes.ink.ui.onboarding.InkText
import com.badnotes.ink.ui.onboarding.Pen
import com.badnotes.ink.ui.onboarding.TourScene
import com.badnotes.ink.ui.onboarding.argb
import com.badnotes.ink.ui.onboarding.arrowSvg
import com.badnotes.ink.ui.onboarding.bounds
import com.badnotes.ink.ui.onboarding.boundsOf
import com.badnotes.ink.ui.onboarding.expand
import com.badnotes.ink.ui.onboarding.f
import com.badnotes.ink.ui.onboarding.inkDark
import com.badnotes.ink.ui.onboarding.lay
import com.badnotes.ink.ui.onboarding.p
import com.badnotes.ink.ui.onboarding.paced
import com.badnotes.ink.ui.onboarding.pageInk
import com.badnotes.ink.ui.onboarding.paintingT
import com.badnotes.ink.ui.onboarding.smoothSvg
import com.badnotes.ink.ui.onboarding.span
import com.badnotes.ink.ui.onboarding.svgPath
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Shapes: a free-body diagram drawn rough, held, and snapped clean
// ---------------------------------------------------------------------------

private val slate = Color(0xFF5C677D)
private val rampFill = Color(0xFFEDF0F4)
private val hatchColor = Color(0xFFB4BCC8)
private val blockColor = Color(0xFF1C7ED6)
private val blockFill = Color(0xFFD0EBFF)
private val weightColor = Color(0xFFE03131)
private val normalColor = Color(0xFF2F9E44)
private val frictionColor = Color(0xFFF76707)
private val angleColor = Color(0xFF7048E8)
private val holdColor = Color(0xFF4C6EF5)

/** A shape drawn by hand, held still, then snapped to its clean form, point for point. */
private class Snap(
    rough: String,
    clean: String,
    color: Color,
    a: Float,
    val written: Float,
    val held: Float,
    b: Float,
    val fill: Color? = null,
    /** Filled light with fine diagonal hatching once clean, as a ramp is. */
    val hatched: Boolean = false,
    val width: Float = 2.8f,
) : Drawn(Pen.Shape, color) {
    val rough: Path = svgPath(rough)
    val clean: Path = svgPath(clean)

    init { this.a = a; this.b = b }

    private val roughMeasure = PathMeasure(this.rough, false)
    private val from = sample(this.rough)
    private val to = sample(this.clean)

    private fun sample(path: Path): List<Offset> {
        val m = PathMeasure(path, false)
        val n = 220
        val pos = FloatArray(2)
        return List(n + 1) { i -> m.getPosTan(m.length * i / n, pos, null); Offset(pos[0], pos[1]) }
    }

    override val cost: Float get() = 0f

    override fun progress(t: Float): Float = when {
        t <= a -> 0f
        t >= written -> 1f
        else -> Curves.easeInOutSine((t - a) / (written - a))
    }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val part = Path()
    private val morph = Path()

    override fun paint(canvas: Canvas, p: Float, fade: Float, dark: Boolean) {
        if (p <= 0f || fade <= 0f) return
        line.color = pageInk(color, dark).argb(fade)
        val t = paintingT
        if (t >= b) {
            val k = span(t, b, b + 0.04f)
            if (fill != null) {
                fillPaint.style = Paint.Style.FILL
                fillPaint.color = pageInk(fill, dark).argb(k * fade)
                canvas.drawPath(clean, fillPaint)
            }
            if (hatched) {
                val r = clean.bounds()
                canvas.save()
                canvas.clipPath(clean)
                fillPaint.style = Paint.Style.STROKE
                fillPaint.strokeWidth = 1.2f
                fillPaint.color = pageInk(hatchColor, dark).argb(k * fade)
                var x = r.left - r.height
                while (x < r.right) { canvas.drawLine(x, r.bottom, x + r.height, r.top, fillPaint); x += 11f }
                canvas.restore()
            }
            line.strokeWidth = width + 0.3f
            canvas.drawPath(clean, line)
            return
        }
        if (t < held) {
            line.strokeWidth = width
            part.reset()
            roughMeasure.getSegment(0f, roughMeasure.length * p, part, true)
            canvas.drawPath(part, line)
            if (t >= written) {
                // the hold: a ring filling round the pen
                val k = span(t, written, held, Curves.linear)
                val end = tipAt(1f)
                fillPaint.style = Paint.Style.STROKE
                fillPaint.strokeWidth = 3f
                fillPaint.strokeCap = Paint.Cap.ROUND
                fillPaint.color = pageInk(holdColor, dark).argb(0.85f * fade)
                canvas.drawArc(end.x - 15, end.y - 15, end.x + 15, end.y + 15, -90f, 360f * k, false, fillPaint)
                fillPaint.strokeCap = Paint.Cap.BUTT
            }
            return
        }
        val k = Curves.easeOutBack(((t - held) / (b - held)).coerceIn(0f, 1f))
        morph.reset()
        morph.moveTo(from[0].x, from[0].y)
        for (i in 1 until from.size) {
            val q = lerp(from[i], to[i], k)
            morph.lineTo(q.x, q.y)
        }
        line.strokeWidth = width + 0.3f * k.coerceIn(0f, 1f)
        canvas.drawPath(morph, line)
    }

    override val bounds: Rect by lazy { this.rough.bounds().expand(this.clean.bounds()).inflate(4f) }

    override fun tipAt(p: Float): Offset {
        val pos = FloatArray(2)
        roughMeasure.getPosTan(roughMeasure.length * p.coerceIn(0f, 1f), pos, null)
        return Offset(pos[0], pos[1])
    }
}

/** [points] as a hand would draw them: corners a little off, edges a little bowed, the end overshooting. */
private fun rough(points: List<Offset>, seed: Int, wobble: Float = 5f): String {
    val r = kotlin.random.Random(seed)
    fun j() = (r.nextFloat() * 2 - 1) * wobble
    val out = ArrayList<Offset>()
    for (i in points.indices) {
        val a = points[i]; val b = points[(i + 1) % points.size]
        val n = Offset(-(b - a).y, (b - a).x) / (b - a).getDistance()
        out += a + Offset(j() * 0.5f, j() * 0.5f)
        out += lerp(a, b, 0.35f) + n * j()
        out += lerp(a, b, 0.7f) + n * j()
    }
    out += points.first() + Offset(wobble * 0.8f, wobble * 1.4f)
    return smoothSvg(out)
}

/** A clean polygon as path data, closed. */
private fun poly(points: List<Offset>): String = "M${p(points.first())} " + points.drop(1).joinToString(" ") { "L${p(it)}" } + " Z"

/** An arrow as one continuous stroke (shaft, then the head), so it can morph point for point. */
private fun arrowOne(a: Offset, b: Offset, head: Float = 12f): String {
    val d = (b - a) / (b - a).getDistance()
    val n = Offset(-d.y, d.x)
    return "M${p(a)} L${p(b)} L${p(b - d * head + n * head * 0.6f)} L${p(b)} L${p(b - d * head - n * head * 0.6f)}"
}

private fun arrowRough(a: Offset, b: Offset, seed: Int): String {
    val r = kotlin.random.Random(seed)
    val d = (b - a) / (b - a).getDistance()
    val n = Offset(-d.y, d.x)
    val shaft = smoothSvg(listOf(a, lerp(a, b, 0.4f) + n * (r.nextFloat() * 6 - 3), lerp(a, b, 0.75f) + n * (r.nextFloat() * 6 - 3), b + n * 2f))
    return "$shaft L${p(b - d * 14f + n * 9f)} L${p(b + n * 1.5f)} L${p(b - d * 13f - n * 8f)}"
}

/** θ, drawn: the font has no Greek. */
private fun theta(c: Offset, color: Color, h: Float = 9f) = InkLine(
    "M${f(c.x)} ${f(c.y - h)} C ${f(c.x + h * 0.8f)} ${f(c.y - h)} ${f(c.x + h * 0.8f)} ${f(c.y + h)} " +
        "${f(c.x)} ${f(c.y + h)} C ${f(c.x - h * 0.8f)} ${f(c.y + h)} ${f(c.x - h * 0.8f)} ${f(c.y - h)} " +
        "${f(c.x)} ${f(c.y - h)} M${f(c.x - h * 0.55f)} ${f(c.y)} L${f(c.x + h * 0.55f)} ${f(c.y)}",
    pen = Pen.Ballpoint, color = color, width = 2f,
)

private const val MS = 14700

private class PhysicsParts(val inks: List<Drawn>, val ramp: Snap, val ground: InkLine, val box: Snap, val mg: Snap, val diagram: List<Drawn>, val working: List<Drawn>)

private val physics: PhysicsParts by lazy {
    // the ramp: right angle bottom left, θ at the bottom right
    val rampA = Offset(80f, 150f); val rampB = Offset(80f, 340f); val rampC = Offset(560f, 340f)
    val u = (rampC - rampA) / (rampC - rampA).getDistance() // down the slope
    val n = Offset(u.y, -u.x) // out of the slope
    val base = rampA + u * 250f
    val corners = listOf(base - u * 46f, base + u * 46f, base + u * 46f + n * 62f, base - u * 46f + n * 62f)
    val g = base + n * 31f

    val ramp = Snap(rough(listOf(rampA, rampB, rampC), 3, 6f), poly(listOf(rampA, rampB, rampC)), slate, 0.04f, 0.13f, 0.17f, 0.21f, rampFill, hatched = true, width = 3.2f)
    val ticks = StringBuilder()
    var tx = rampB.x - 22
    while (tx < rampC.x + 40) { ticks.append(" M${f(tx)} ${f(rampB.y + 2)} L${f(tx - 9)} ${f(rampB.y + 11)}"); tx += 22f }
    val ground = InkLine("M${f(rampB.x - 30)} ${f(rampB.y)} L${f(rampC.x + 40)} ${f(rampC.y)}$ticks", pen = Pen.Fineliner, color = slate, width = 1.8f)
    val box = Snap(rough(corners, 11, 4f), poly(corners), blockColor, 0.24f, 0.31f, 0.35f, 0.39f, blockFill)
    val mg = Snap(arrowRough(g, g + Offset(0f, 98f), 5), arrowOne(g, g + Offset(0f, 98f)), weightColor, 0.44f, 0.49f, 0.53f, 0.565f)

    paced(MS) {
        val arrows = listOf(
            InkLine(arrowSvg(g, g + n * 92f), pen = Pen.Shape, color = normalColor, width = 3f),
            InkLine(arrowSvg(g, g - u * 92f), pen = Pen.Shape, color = frictionColor, width = 3f),
        )
        val alpha = atan2(rampC.y - rampA.y, rampC.x - rampA.x)
        val pi = PI.toFloat()
        val arcEnd = rampC + Offset(cos(pi + alpha), sin(pi + alpha)) * 56f
        val thetaAt = rampC + Offset(cos(pi + alpha / 2), sin(pi + alpha / 2)) * 78f
        fun force(s: String, at: Offset, c: Color): Drawn = InkText(s, at, c, 24f, "Kalam", bold = true)
        val labels = listOf(
            force("mg", g + Offset(10f, 72f), weightColor),
            force("N", g + n * 92f + Offset(8f, -14f), normalColor),
            force("f", g - u * 92f + Offset(-20f, -30f), frictionColor),
            InkLine("M${p(rampC - Offset(56f, 0f))} A56 56 0 0 1 ${p(arcEnd)}", pen = Pen.Fineliner, color = angleColor, width = 2f),
            theta(thetaAt, angleColor, h = 8f),
        )
        val title = InkText("Inclined plane", Offset(22f, 58f), Color(0xFF343A40), 28f, "Kalam", bold = true, pen = Pen.Fountain)
        val fma = InkText("F = ma", Offset(440f, 62f), Color(0xFF1E3A8A), 32f, "Kalam", bold = true, pen = Pen.Fountain)
        val r = fma.rectOf("F = ma")
        val mark = InkLine("M${f(r.left - 3)} ${f(r.bottom - 12)} L${f(r.right + 5)} ${f(r.bottom - 13)}", pen = Pen.Highlighter, color = Color(0xFF8CE99A), width = 17f)
        val lineAt = 446f
        val l1 = InkText("f = μN", Offset(lineAt, 112f), size = 21f)
        val l2 = InkText("N = mg cos", Offset(lineAt, 142f), size = 21f)
        val l3a = InkText("mg sin", Offset(lineAt, 172f), size = 21f)
        val l3b = InkText("− f = ma", Offset(lineAt + l3a.boxW + 18, 172f), size = 21f)
        val work = listOf<Drawn>(
            l1, l2,
            theta(Offset(lineAt + l2.boxW + 9, 142 + l2.boxH * 0.52f), inkDark, h = 6.5f),
            l3a,
            theta(Offset(lineAt + l3a.boxW + 9, 172 + l3a.boxH * 0.52f), inkDark, h = 6.5f),
            l3b,
        )
        val inks = listOf<Drawn>(ramp) +
            lay(0.212f, 0.232f, listOf(ground)) +
            listOf<Drawn>(box, mg) +
            lay(0.585f, 0.65f, arrows, gap = 20f) +
            lay(0.655f, 0.76f, labels, gap = 16f) +
            lay(0.77f, 0.81f, listOf(title)) +
            lay(0.815f, 0.85f, listOf(fma)) +
            lay(0.852f, 0.866f, listOf(mark)) +
            lay(0.87f, 0.92f, work, gap = 12f)
        PhysicsParts(inks, ramp, ground, box, mg, listOf<Drawn>(ramp, ground, box, mg) + arrows + labels, listOf<Drawn>(fma, mark) + work)
    }
}

val physicsScene: TourScene by lazy {
    val ph = physics
    val ramp = boundsOf(listOf(ph.ramp, ph.ground))
    val box = boundsOf(listOf(ph.box))
    val forces = boundsOf(listOf(ph.box, ph.mg))
    val diagram = boundsOf(ph.diagram)
    val all = boundsOf(ph.inks)
    val working = boundsOf(ph.working)
    val cam = Cam(
        listOf(
            0f to ramp, 0.21f to ramp, 0.25f to box, 0.4f to box, 0.45f to forces, 0.57f to forces,
            0.66f to diagram, 0.77f to all, 0.86f to working, 0.92f to working, 0.96f to all,
        ),
    )
    TourScene(MS, 0.97f) { time -> InkPage(time, ph.inks, cam) }
}
