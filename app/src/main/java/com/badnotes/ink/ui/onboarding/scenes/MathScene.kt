package com.badnotes.ink.ui.onboarding.scenes

import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.editor.SelIcons
import com.badnotes.ink.ui.onboarding.Cam
import com.badnotes.ink.ui.onboarding.Curves
import com.badnotes.ink.ui.onboarding.Drawn
import com.badnotes.ink.ui.onboarding.InkFill
import com.badnotes.ink.ui.onboarding.InkLine
import com.badnotes.ink.ui.onboarding.InkPage
import com.badnotes.ink.ui.onboarding.InkText
import com.badnotes.ink.ui.onboarding.MiniToolbar
import com.badnotes.ink.ui.onboarding.Pen
import com.badnotes.ink.ui.onboarding.TourScene
import com.badnotes.ink.ui.onboarding.argb
import com.badnotes.ink.ui.onboarding.arrowSvg
import com.badnotes.ink.ui.onboarding.bounds
import com.badnotes.ink.ui.onboarding.boundsOf
import com.badnotes.ink.ui.onboarding.drawStylus
import com.badnotes.ink.ui.onboarding.expand
import com.badnotes.ink.ui.onboarding.f
import com.badnotes.ink.ui.onboarding.inkDark
import com.badnotes.ink.ui.onboarding.lay
import com.badnotes.ink.ui.onboarding.loopFade
import com.badnotes.ink.ui.onboarding.paced
import com.badnotes.ink.ui.onboarding.pageArea
import com.badnotes.ink.ui.onboarding.pagesDark
import com.badnotes.ink.ui.onboarding.plotSvg
import com.badnotes.ink.ui.onboarding.smoothSvg
import com.badnotes.ink.ui.onboarding.span
import com.badnotes.ink.ui.onboarding.svgPath
import com.badnotes.ink.ui.theme.BnTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Lasso: a sine/cosine graph and a worked integral; the integral is
// lassoed, moved, resized and recoloured
// ---------------------------------------------------------------------------

private val axis = Color(0xFF868E96)
private val sinColor = Color(0xFF1C7ED6)
private val cosColor = Color(0xFFE03131)
private val shade = Color(0x8CA5D8FF)
private val recolorTo = Color(0xFF4263EB)

private const val OX = 70f
private const val OY = 240f
private const val YS = 75f
private val XS = 300f / (2 * PI.toFloat())
private fun sinY(x: Float) = OY - YS * sin((x - OX) / XS)
private fun cosY(x: Float) = OY - YS * cos((x - OX) / XS)

private const val MS = 14000

private val graph: List<Drawn> by lazy {
    paced(MS) {
        val axes = listOf(
            InkLine(arrowSvg(Offset(50f, OY), Offset(402f, OY), head = 9f), pen = Pen.Shape, color = axis, width = 2f),
            InkLine(arrowSvg(Offset(OX, 352f), Offset(OX, 110f), head = 9f), pen = Pen.Shape, color = axis, width = 2f),
        )
        val grey = Color(0xFF6B7280)
        val ticks = (1..4).map { k -> InkLine("M${f(OX + 75 * k)} ${f(OY - 4)} L${f(OX + 75 * k)} ${f(OY + 4)}", pen = Pen.Fineliner, color = axis, width = 1.6f) } +
            listOf<Drawn>(InkLine("M${f(OX - 4)} 165 L${f(OX + 4)} 165 M${f(OX - 4)} 315 L${f(OX + 4)} 315", pen = Pen.Fineliner, color = axis, width = 1.6f)) +
            listOf("π/2", "π", "3π/2", "2π").mapIndexed { i, s -> InkText(s, Offset(OX + 75 * (i + 1) - s.length * 3.5f, OY + 6), grey, 16f) } +
            listOf(InkText("1", Offset(52f, 154f), grey, 16f), InkText("−1", Offset(42f, 304f), grey, 16f))
        val curves = listOf(
            InkLine(plotSvg(::sinY, OX, 370f, step = 5f), pen = Pen.Fountain, color = sinColor, width = 2.6f),
            InkLine(plotSvg(::cosY, OX, 370f, step = 5f), pen = Pen.Fountain, color = cosColor, width = 2.6f),
        )
        val fill = InkFill("${plotSvg(::sinY, OX, 220f, step = 5f)} L220 ${f(OY)} L${f(OX)} ${f(OY)} Z", shade)
        val names = listOf(
            InkText("sin x", Offset(152f, 128f), sinColor, 24f, "Kalam", bold = true),
            InkText("cos x", Offset(292f, 140f), cosColor, 24f, "Kalam", bold = true),
        )
        lay(0.03f, 0.09f, axes, gap = 30f) +
            lay(0.095f, 0.15f, ticks, gap = 4f) +
            lay(0.15f, 0.24f, listOf(curves[0])) +
            lay(0.245f, 0.33f, listOf(curves[1])) +
            lay(0.335f, 0.37f, listOf(fill)) +
            lay(0.375f, 0.41f, names, gap = 20f)
    }
}

/** The worked integral in [ink]. */
private fun integral(ink: Color) = listOf(
    InkText("∫", Offset(432f, 106f), ink, 48f),
    InkText("π", Offset(452f, 106f), ink, 16f),
    InkText("0", Offset(444f, 152f), ink, 16f),
    InkText("sin x dx", Offset(468f, 124f), ink, 27f),
    InkText("= −cos π + cos 0", Offset(442f, 182f), ink, 23f),
    InkText("= 1 + 1 = 2", Offset(442f, 220f), ink, 25f),
)

private class Lasso(
    val work: List<InkText>, val workBlue: List<InkText>, val answer: InkLine, val inks: List<Drawn>,
    val picked: Rect, val loop: Path, val loopLength: Float, val cam: Cam,
)

/** Where the integral ends up: moved down and left, grown 10%. */
private val SHIFT = Offset(-14f, 46f)
private const val GROWN = 1.1f

private val lasso: Lasso by lazy {
    val work = paced(MS) { lay(0.42f, 0.55f, integral(inkDark), gap = 10f) }
    val workBlue = integral(recolorTo)
    val r = work.last().rectOf("= 2")
    val answer = InkLine("M${f(r.left - 2)} ${f(r.center.y + 3)} L${f(r.right + 4)} ${f(r.center.y + 2)}", pen = Pen.Highlighter, color = Color(0xFF69DB7C), width = 20f)
    val highlight = paced(MS) { lay(0.555f, 0.575f, listOf(answer)) }
    var pr = work.first().rectOf("∫")
    for (t in work) pr = pr.expand(t.rectOf(t.text))
    val picked = pr.inflate(12f)
    val c = picked.center
    val rx = picked.width / 2 + 20
    val ry = picked.height / 2 + 18
    val n = 26
    val loopPts = (0..n).map { i ->
        val a = -PI.toFloat() * 0.6f + 2.12f * PI.toFloat() * i / n
        val wob = 1 + 0.035f * sin(i * 1.7f)
        c + Offset(cos(a) * rx * wob, sin(a) * ry * wob)
    }
    val loop = svgPath(smoothSvg(loopPts))
    val loopLength = PathMeasure(loop, false).length
    val inks = graph + work + highlight
    val moved = Rect(picked.left + SHIFT.x, picked.top + SHIFT.y, picked.left + SHIFT.x + picked.width * GROWN, picked.top + SHIFT.y + picked.height * GROWN)
    val workArea = picked.expand(loop.bounds())
    val all = boundsOf(inks).expand(workArea).expand(moved.inflate(10f))
    val cam = Cam(listOf(0f to boundsOf(graph), 0.33f to boundsOf(graph), 0.42f to workArea, 0.56f to workArea, 0.62f to all))
    Lasso(work, workBlue, answer, inks, picked, loop, loopLength, cam)
}

/** The lassoed box at [t]: moved, then grown from its top left. */
private fun boxAt(l: Lasso, t: Float): Rect {
    val move = span(t, 0.72f, 0.79f)
    val grow = 1 + (GROWN - 1) * span(t, 0.8f, 0.86f)
    val origin = l.picked.topLeft + SHIFT * move
    return Rect(origin.x, origin.y, origin.x + l.picked.width * grow, origin.y + l.picked.height * grow)
}

private val pickedPaint = Paint(Paint.ANTI_ALIAS_FLAG)
private val lassoPaint = Paint(Paint.ANTI_ALIAS_FLAG)

val lassoScene: TourScene by lazy {
    val l = lasso
    val graphInks = graph
    val measure = PathMeasure(l.loop, false)
    val part = Path()
    val shifted = Path()
    val pos = FloatArray(2)
    TourScene(MS, 0.93f) { time ->
        val accent = BnTheme.colors.accent
        val dark = pagesDark()
        val lassoBar by remember(time) { derivedStateOf { time() >= 0.585f } }
        val selected by remember(time) { derivedStateOf { time() >= 0.68f } }
        InkPage(
            time, l.inks, l.cam,
            inksAt = { t -> if (t >= 0.68f) graphInks else l.inks },
            over = { canvas, t ->
                val fade = loopFade(t)
                val sel = t >= 0.68f
                val move = span(t, 0.72f, 0.79f)
                val grow = 1 + (GROWN - 1) * span(t, 0.8f, 0.86f)
                val recolor = span(t, 0.88f, 0.91f)
                val box = boxAt(l, t)
                val origin = box.topLeft
                if (sel) {
                    canvas.save()
                    canvas.translate(origin.x, origin.y)
                    canvas.scale(grow, grow)
                    canvas.translate(-l.picked.left, -l.picked.top)
                    if ((move > 0f && move < 1f) || (grow > 1f && grow < GROWN)) {
                        // lifted while it moves
                        pickedPaint.style = Paint.Style.FILL
                        pickedPaint.color = 0x0F000000
                        val r = l.picked.inflate(2f)
                        canvas.drawRoundRect(r.left, r.top, r.right, r.bottom, 8f, 8f, pickedPaint)
                    }
                    l.answer.paint(canvas, 1f, fade, dark)
                    for (d in l.work) d.paint(canvas, 1f, fade * (1 - recolor), dark)
                    for (d in l.workBlue) d.paint(canvas, 1f, fade * recolor, dark)
                    canvas.restore()
                }
                val drawn = span(t, 0.6f, 0.68f, Curves.easeInOut)
                if (drawn > 0f && fade > 0f) {
                    lassoPaint.pathEffect = null
                    lassoPaint.strokeCap = Paint.Cap.ROUND
                    if (!sel) {
                        part.reset()
                        measure.getSegment(0f, l.loopLength * drawn, part, true)
                        lassoPaint.style = Paint.Style.STROKE
                        lassoPaint.strokeWidth = 1.8f
                        lassoPaint.color = accent.argb(fade)
                        canvas.drawPath(part, lassoPaint)
                        measure.getPosTan(l.loopLength * drawn, pos, null)
                        drawStylus(canvas, Offset(pos[0], pos[1]), accent, fade)
                    } else {
                        shifted.reset()
                        l.loop.offset(origin.x - l.picked.left, origin.y - l.picked.top, shifted)
                        lassoPaint.style = Paint.Style.FILL
                        lassoPaint.color = accent.argb(0.06f * fade)
                        canvas.drawPath(shifted, lassoPaint)
                        lassoPaint.style = Paint.Style.STROKE
                        lassoPaint.strokeCap = Paint.Cap.BUTT
                        lassoPaint.strokeWidth = 2.6f
                        lassoPaint.color = Color.White.argb(fade)
                        canvas.drawPath(shifted, lassoPaint)
                        lassoPaint.strokeWidth = 1.6f
                        lassoPaint.color = accent.argb(fade)
                        lassoPaint.pathEffect = DashPathEffect(floatArrayOf(6f, 5f), (1 - (t * 9) % 1) * 11)
                        canvas.drawPath(shifted, lassoPaint)
                        lassoPaint.pathEffect = null
                        lassoPaint.strokeWidth = 1.3f
                        canvas.drawRect(box.left, box.top, box.right, box.bottom, lassoPaint)
                        for (h in listOf(box.topLeft, box.topRight, box.bottomLeft, box.bottomRight)) {
                            pickedPaint.style = Paint.Style.FILL
                            pickedPaint.color = Color.White.argb(fade)
                            canvas.drawCircle(h.x, h.y, 5.5f, pickedPaint)
                            canvas.drawCircle(h.x, h.y, 5.5f, lassoPaint)
                        }
                        // the finger dragging, then the corner being pulled
                        val dragging = span(t, 0.7f, 0.72f) - span(t, 0.79f, 0.8f)
                        if (dragging > 0f) drawStylus(canvas, box.center, accent, dragging * fade)
                        val resizing = span(t, 0.795f, 0.8f) - span(t, 0.86f, 0.87f)
                        if (resizing > 0f) {
                            pickedPaint.color = accent.argb(0.2f * resizing * fade)
                            canvas.drawCircle(box.right, box.bottom, 14f, pickedPaint)
                            drawStylus(canvas, box.bottomRight, accent, resizing * fade)
                        }
                    }
                }
            },
            toolbar = if (lassoBar) ({
                MiniToolbar(null, inkDark, listOf(inkDark, sinColor, cosColor, recolorTo, Color(0xFF2F9E44)), lasso = true)
            }) else null,
            overlays = { if (selected) SelectionBarCopy(time, l) },
        )
    }
}

/** A still copy of the editor's selection bar, under the lassoed box (above it if there's no room). */
@Composable
private fun SelectionBarCopy(time: () -> Float, l: Lasso) {
    val c = BnTheme.colors
    val size = remember { IntArray(2) }
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .onSizeChanged { s: IntSize -> size[0] = s.width; size[1] = s.height }
            .offset {
                val t = time()
                val k = density
                val r = l.cam.rectToStage(boxAt(l, t).inflate(10f), t, pageArea)
                val w = size[0] / k
                val h = size[1] / k
                var top = r.bottom + 66
                if (top + h > 400 - 8) {
                    top = r.top - h - 12
                    if (top < 64) top = 400 - h - 24
                }
                val left = (r.center.x - w / 2).coerceIn(8f, maxOf(8f, 640 - w - 8))
                IntOffset((left * k).roundToInt(), (top.coerceIn(8f, maxOf(8f, 400 - h - 8)) * k).roundToInt())
            }
            .graphicsLayer { alpha = span(time(), 0.69f, 0.72f) * loopFade(time()) }
            .shadow(16.dp, shape, ambientColor = Color(0x26000000), spotColor = Color(0x38000000))
            .background(c.surface, shape)
            .border(0.5.dp, c.hairline, shape)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val recolor by remember(time) { derivedStateOf { span(time(), 0.88f, 0.91f) } }
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(30.dp).background(c.surface, CircleShape).border(0.5.dp, c.hairline, CircleShape))
            Box(Modifier.size(24.dp).background(lerp(inkDark, recolorTo, recolor), CircleShape))
        }
        Divider()
        BarIcon(SelIcons.Expand)
        Divider()
        BarIcon(SelIcons.Cut)
        BarIcon(SelIcons.Copy)
        BarIcon(SelIcons.Duplicate)
        BarIcon(SelIcons.Screenshot)
        BarIcon(SelIcons.Trash, c.danger)
        Divider()
        BarIcon(SelIcons.More)
    }
}

@Composable
private fun BarIcon(icon: ImageVector, tint: Color? = null) {
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint ?: BnTheme.colors.text)
    }
}

@Composable
private fun Divider() {
    Box(Modifier.padding(horizontal = 5.dp).size(1.dp, 24.dp).background(BnTheme.colors.hairline))
}
