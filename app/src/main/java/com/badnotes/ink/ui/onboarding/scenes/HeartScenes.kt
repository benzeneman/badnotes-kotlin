package com.badnotes.ink.ui.onboarding.scenes

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.onboarding.Cam
import com.badnotes.ink.ui.onboarding.Curves
import com.badnotes.ink.ui.onboarding.Drawn
import com.badnotes.ink.ui.onboarding.HEADER_H
import com.badnotes.ink.ui.onboarding.InkFill
import com.badnotes.ink.ui.onboarding.InkLine
import com.badnotes.ink.ui.onboarding.InkPage
import com.badnotes.ink.ui.onboarding.InkText
import com.badnotes.ink.ui.onboarding.MiniToolbar
import com.badnotes.ink.ui.onboarding.Pen
import com.badnotes.ink.ui.onboarding.STAGE_H
import com.badnotes.ink.ui.onboarding.STAGE_W
import com.badnotes.ink.ui.onboarding.StageCanvas
import com.badnotes.ink.ui.onboarding.TourScene
import com.badnotes.ink.ui.onboarding.argb
import com.badnotes.ink.ui.onboarding.arrowSvg
import com.badnotes.ink.ui.onboarding.boundsOf
import com.badnotes.ink.ui.onboarding.drawInk
import com.badnotes.ink.ui.onboarding.drawStylus
import com.badnotes.ink.ui.onboarding.drawTap
import com.badnotes.ink.ui.onboarding.fitAll
import com.badnotes.ink.ui.onboarding.inkDark
import com.badnotes.ink.ui.onboarding.label
import com.badnotes.ink.ui.onboarding.loopFade
import com.badnotes.ink.ui.onboarding.span
import com.badnotes.ink.ui.theme.BnColors
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import com.badnotes.ink.ui.theme.LocalBnColors

// ---------------------------------------------------------------------------
// The heart, labelled: blue for deoxygenated blood, red for oxygenated
// ---------------------------------------------------------------------------

private val muscle = Color(0xFFF4B6B6)
private val muscleLine = Color(0xFFA61E4D)
private val blue = Color(0xFF4C6EF5)
private val blueLine = Color(0xFF364FC7)
private val blueBlood = Color(0xFF91A7FF)
private val red = Color(0xFFE03131)
private val redLine = Color(0xFFA51111)
private val redBlood = Color(0xFFFF8787)

private const val HEART_SVG = "M195 150 C 160 160 150 200 158 240 C 168 290 220 330 275 352 " +
    "C 330 320 372 270 372 215 C 372 180 352 152 320 148 C 290 145 270 150 255 152 C 235 150 215 146 195 150 Z"
private const val RA_SVG = "M175 165 C 165 185 168 220 185 235 C 205 245 232 238 240 222 " +
    "C 248 200 240 172 222 162 C 205 155 185 157 175 165 Z"
private const val RV_SVG = "M185 245 C 192 275 225 315 268 335 C 268 300 262 268 258 240 C 240 250 210 252 185 245 Z"
private const val LA_SVG = "M270 168 C 268 190 282 210 305 214 C 330 216 352 200 352 182 " +
    "C 352 165 335 156 312 157 C 295 158 278 160 270 168 Z"
private const val LV_SVG = "M266 228 C 272 268 276 305 280 334 C 318 310 350 270 356 225 " +
    "C 340 232 318 236 298 232 C 286 230 276 228 266 228 Z"
private const val SVC_SVG = "M180 72 L204 72 L206 168 L182 172 Z"
private const val IVC_SVG = "M164 206 C 152 240 148 272 152 300 L174 300 C 172 272 174 244 184 226 Z"
private const val AORTA_SVG = "M248 165 C 246 130 250 100 275 88 C 300 76 330 84 340 105 " +
    "C 345 118 345 135 342 150 L 322 150 C 324 135 324 120 318 110 C 310 98 292 98 282 106 C 272 116 270 138 272 165 Z"
private val branchesSvg = listOf("M262 92 L258 52 L270 52 L274 88 Z", "M286 84 L286 46 L298 46 L298 83 Z", "M310 86 L316 50 L328 52 L320 90 Z")
private const val PULMONARY_SVG = "M282 168 C 284 150 292 138 304 132 L 384 126 L 386 144 L 312 150 C 304 154 300 160 300 168 Z"
private val veinsSvg = listOf("M350 172 L394 166 L394 178 L351 184 Z", "M350 194 L394 194 L394 206 L348 204 Z")

private fun part(d: String, fill: Color, line: Color) = listOf<Drawn>(InkFill(d, fill), InkLine(d, pen = Pen.Fountain, color = line, width = 1.8f))

private class Heart(val inks: List<Drawn>, val taped: List<InkText>)

private val heart: Heart by lazy {
    val taped = ArrayList<InkText>()
    fun tag(text: String, at: Offset, target: Offset, c: Color, tape: Boolean = false): List<Drawn> {
        val l = label(text, at, target, c)
        if (tape) taped += l.last() as InkText
        return l
    }
    val inks = part(HEART_SVG, muscle, muscleLine) + part(SVC_SVG, blue, blueLine) + part(IVC_SVG, blue, blueLine) +
        part(RA_SVG, blueBlood, blueLine) + part(RV_SVG, blueBlood, blueLine) + part(LA_SVG, redBlood, redLine) +
        part(LV_SVG, redBlood, redLine) + part(AORTA_SVG, red, redLine) + branchesSvg.flatMap { part(it, red, redLine) } +
        part(PULMONARY_SVG, blue, blueLine) + veinsSvg.flatMap { part(it, red, redLine) } +
        listOf<Drawn>(
            // the way the blood goes
            InkLine(arrowSvg(Offset(206f, 196f), Offset(214f, 262f), head = 7f), pen = Pen.Fineliner, color = Color.White, width = 1.8f),
            InkLine(arrowSvg(Offset(310f, 190f), Offset(300f, 266f), head = 7f), pen = Pen.Fineliner, color = Color.White, width = 1.8f),
        ) +
        tag("Superior vena cava", Offset(22f, 76f), Offset(186f, 104f), blueLine, tape = true) +
        tag("Right atrium", Offset(22f, 184f), Offset(196f, 200f), blueLine, tape = true) +
        tag("Inferior vena cava", Offset(22f, 272f), Offset(160f, 282f), blueLine) +
        tag("Right ventricle", Offset(22f, 330f), Offset(222f, 290f), blueLine, tape = true) +
        tag("Aorta", Offset(372f, 64f), Offset(340f, 100f), redLine, tape = true) +
        tag("Pulmonary artery", Offset(404f, 106f), Offset(378f, 135f), blueLine) +
        tag("Pulmonary veins", Offset(420f, 176f), Offset(396f, 188f), redLine) +
        tag("Left atrium", Offset(420f, 232f), Offset(325f, 205f), redLine, tape = true) +
        tag("Left ventricle", Offset(420f, 292f), Offset(322f, 282f), redLine, tape = true)
    Heart(inks, taped)
}

// ---------------------------------------------------------------------------
// Tape quiz
// ---------------------------------------------------------------------------

private val tapeColor = Color(0xFFFFB74D)

/** The diagonal stripes of a strip of tape over [r], as the editor stamps them. */
private fun stripes(r: Rect): Path {
    val out = Path()
    val width = r.height
    val spacing = width * 0.7f
    val reach = spacing * 0.25f + width * 0.25f
    val room = r.width - 2 * reach
    if (room < 0) return out
    val extra = room % spacing
    val half = width / 2
    val band = spacing * 0.25f
    var at = reach + extra / 2
    while (at <= r.width - reach) {
        val x = r.left + at
        val y = r.center.y
        out.moveTo(x - band - half * 0.5f, y + half)
        out.lineTo(x + band - half * 0.5f, y + half)
        out.lineTo(x + band + half * 0.5f, y - half)
        out.lineTo(x - band + half * 0.5f, y - half)
        out.close()
        at += spacing
    }
    return out
}

private val tapePaint = Paint(Paint.ANTI_ALIAS_FLAG)

/** A strip of tape over [r], laid [laid] of the way along and lifted [peeked]. */
private fun drawTape(canvas: Canvas, r: Rect, stripe: Path, laid: Float, peeked: Float, fade: Float) {
    if (laid <= 0f || fade <= 0f) return
    val right = r.left + r.width * laid
    val covered = 1 - peeked
    tapePaint.color = Color(0f, 0f, 0f, 0.12f * covered * fade).argb(1f)
    canvas.drawRect(r.left + 1.5f, r.top + 2.5f, right + 1.5f, r.bottom + 2.5f, tapePaint)
    val lifted = androidx.compose.ui.graphics.lerp(tapeColor, tapeColor.copy(alpha = 0.18f), peeked)
    tapePaint.color = lifted.argb((1 - 0.82f * peeked) * fade)
    canvas.drawRect(r.left, r.top, right, r.bottom, tapePaint)
    if (covered <= 0f) return
    canvas.save()
    canvas.clipRect(r.left, r.top, right, r.bottom)
    tapePaint.color = Color(1f, 1f, 1f, 0.35f * covered * fade).argb(1f)
    canvas.drawPath(stripe, tapePaint)
    canvas.restore()
}

val tapeScene: TourScene by lazy {
    val h = heart
    val rects = h.taped.map { it.rectOf(it.text).inflate(5f) }
    val stripePaths = rects.map { stripes(it) }
    fun near(i: Int) = Rect(rects[i].center.x - 200, rects[i].center.y - 125, rects[i].center.x + 200, rects[i].center.y + 125)
    val all = boundsOf(h.inks)
    val cam = Cam(listOf(0f to all, 0.4f to all, 0.46f to near(2), 0.56f to near(2), 0.62f to near(3), 0.7f to near(5), 0.76f to near(5), 0.84f to all))
    // taps on the right ventricle, the aorta, the left ventricle
    val taps = mapOf(2 to 0.46f, 3 to 0.6f, 5 to 0.74f)
    TourScene(12600, 0.88f) { time ->
        val accent = BnTheme.colors.accent
        InkPage(
            time, h.inks, cam,
            toolbar = {
                MiniToolbar(null, tapeColor, listOf(tapeColor, Color(0xFFFF8A65), Color(0xFFEF5350), Color(0xFFEC407A)), tape = true)
            },
            over = { canvas, t ->
                val fade = loopFade(t)
                for (i in rects.indices) {
                    val laid = span(t, 0.06f + 0.055f * i, 0.1f + 0.055f * i, Curves.easeInOut)
                    val tap = taps[i]
                    val peek = if (tap == null) 0f else span(t, tap + 0.02f, tap + 0.06f)
                    drawTape(canvas, rects[i], stripePaths[i], laid, peek, fade)
                    if (laid > 0f && laid < 1f) drawStylus(canvas, Offset(rects[i].left + rects[i].width * laid, rects[i].center.y), tapeColor)
                    if (tap != null) drawTap(canvas, rects[i].center, span(t, tap, tap + 0.08f, Curves.easeOut), accent)
                }
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Dark pages and the toolbar: floating, docked
// ---------------------------------------------------------------------------

/** The light/dark switch in the header. */
private val toggleAt = Offset(585f, HEADER_H / 2)

/** Where the page shows in the dark mode scene: under the header and the band the floating toolbar hovers in. */
private val darkView = Rect(0f, HEADER_H + 52, STAGE_W, STAGE_H)

private fun docked(t: Float) = span(t, 0.1f, 0.24f) - span(t, 0.7f, 0.82f)
private fun wipe(t: Float) = span(t, 0.38f, 0.58f) - span(t, 0.86f, 0.97f)

@Composable
private fun DarkEditor(time: () -> Float, inks: List<Drawn>, cam: Cam, dark: Boolean) {
    val c = BnTheme.colors
    val dots = c.accent
    Box(Modifier.fillMaxSize()) {
        StageCanvas { drawInk(it, 1f, inks, dots, cam, darkView, dark, stylus = false) }
        Row(
            Modifier.fillMaxWidth().height(HEADER_H.dp).background(c.surface)
                .drawBehind { drawLine(c.hairline, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx()) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(10.dp))
            Icon(Lucide.ChevronLeft, null, Modifier.size(20.dp), tint = c.text2)
            Spacer(Modifier.width(4.dp))
            Text("Heart anatomy", style = BnType.title.copy(color = c.text))
            Spacer(Modifier.weight(1f))
            Icon(Lucide.Search, null, Modifier.size(17.dp), tint = c.text2)
            Spacer(Modifier.width(16.dp))
            Icon(if (dark) Lucide.Moon else Lucide.Sun, null, Modifier.size(18.dp), tint = c.text2)
            Spacer(Modifier.width(16.dp))
            Icon(Lucide.Ellipsis, null, Modifier.size(18.dp), tint = c.text2)
            Spacer(Modifier.width(12.dp))
        }
        // floating just under the header, over empty paper; docked, in the header between the title and the icons
        Box(
            Modifier.align(Alignment.TopCenter).graphicsLayer {
                val d = docked(time())
                translationY = (HEADER_H + 6 - (HEADER_H + 6 - 3) * d).dp.toPx()
                translationX = (25f * d).dp.toPx()
                val s = 1 - 0.1f * d
                scaleX = s; scaleY = s
            },
        ) {
            MiniToolbar(
                Pen.Fountain, Color(0xFFE03131),
                listOf(inkDark, Color(0xFFE03131), Color(0xFF4C6EF5), Color(0xFF2F9E44), Color(0xFFF59F00)),
                docked = { docked(time()) },
            )
        }
    }
}

val darkScene: TourScene by lazy {
    val h = heart
    val cam = fitAll(h.inks)
    TourScene(12600, 0.98f) { time ->
        val accent = BnTheme.colors.accent
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBnColors provides BnColors.Light) { DarkEditor(time, h.inks, cam, false) }
            Box(
                Modifier.fillMaxSize().drawWithContent {
                    val w = wipe(time())
                    if (w > 0f) {
                        val k = size.width / STAGE_W
                        val circle = androidx.compose.ui.graphics.Path().apply {
                            addOval(Rect(Offset(toggleAt.x * k, toggleAt.y * k), 760f * w * k))
                        }
                        clipPath(circle) { this@drawWithContent.drawContent() }
                    }
                },
            ) {
                CompositionLocalProvider(LocalBnColors provides BnColors.Dark) { DarkEditor(time, h.inks, cam, true) }
            }
            StageCanvas { canvas ->
                val tap = span(time(), 0.33f, 0.41f, Curves.easeOut)
                if (tap > 0f && tap < 1f) drawTap(canvas, toggleAt, tap, accent)
            }
        }
    }
}
