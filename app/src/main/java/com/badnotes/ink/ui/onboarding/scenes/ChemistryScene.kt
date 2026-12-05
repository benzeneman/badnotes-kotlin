package com.badnotes.ink.ui.onboarding.scenes

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.components.BnSegment
import com.badnotes.ink.ui.components.BnSegmented
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.onboarding.Curves
import com.badnotes.ink.ui.onboarding.Drawn
import com.badnotes.ink.ui.onboarding.HEADER_H
import com.badnotes.ink.ui.onboarding.InkLine
import com.badnotes.ink.ui.onboarding.InkText
import com.badnotes.ink.ui.onboarding.Pen
import com.badnotes.ink.ui.onboarding.STAGE_H
import com.badnotes.ink.ui.onboarding.STAGE_W
import com.badnotes.ink.ui.onboarding.StageCanvas
import com.badnotes.ink.ui.onboarding.StageHeader
import com.badnotes.ink.ui.onboarding.TourScene
import com.badnotes.ink.ui.onboarding.arrowSvg
import com.badnotes.ink.ui.onboarding.drawInk
import com.badnotes.ink.ui.onboarding.drawTap
import com.badnotes.ink.ui.onboarding.f
import com.badnotes.ink.ui.onboarding.fitAll
import com.badnotes.ink.ui.onboarding.lay
import com.badnotes.ink.ui.onboarding.loopFade
import com.badnotes.ink.ui.onboarding.p
import com.badnotes.ink.ui.onboarding.paced
import com.badnotes.ink.ui.onboarding.pagesDark
import com.badnotes.ink.ui.onboarding.span
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Recording: the nitration of benzene plays back in Real-time reveal, then
// in Spotlight
// ---------------------------------------------------------------------------

private val bond = Color(0xFF343A40)
private val doubleBond = Color(0xFF1C7ED6)
private val oxygen = Color(0xFFE03131) // CPK red
private val nitric = Color(0xFFC92A2A)
private val catalyst = Color(0xFF7048E8)
private val arrowColor = Color(0xFF2F9E44)
private val water = Color(0xFF1971C2)
private val titleColor = Color(0xFF0C8599)

private fun hex(c: Offset, r: Float) = List(6) { k ->
    val a = -PI.toFloat() / 2 + k * PI.toFloat() / 3
    c + Offset(cos(a), sin(a)) * r
}

/** A benzene ring: the hexagon in one stroke, then the three double bonds inside it. */
private fun benzene(c: Offset, r: Float): List<Drawn> {
    val v = hex(c, r)
    val inner = v.map { c + (it - c) * 0.76f }
    return listOf<Drawn>(
        InkLine("M${p(v[0])} " + v.drop(1).joinToString(" ") { "L${p(it)}" } + " Z", pen = Pen.Fountain, color = bond, width = 2.3f),
    ) + listOf(0, 2, 4).map { i ->
        InkLine("M${p(lerp(inner[i], inner[i + 1], 0.14f))} L${p(lerp(inner[i], inner[i + 1], 0.86f))}", pen = Pen.Ballpoint, color = doubleBond, width = 2.4f)
    }
}

/** The ink's own clock is one playback: it is laid out for that long. */
private const val PLAY_MS = 6400

private val chemInks: List<Drawn> by lazy {
    paced(PLAY_MS) {
        val heading = InkText("Nitration of benzene", Offset(28f, 56f), titleColor, 32f, "Kalam", bold = true, pen = Pen.Fountain)
        val hr = heading.rectOf(heading.text)
        fun chem(s: String, at: Offset, c: Color, size: Float = 34f): Drawn = InkText(s, at, c, size, "Caveat", bold = true)
        val reactant = Offset(108f, 214f)
        val product = Offset(474f, 222f)
        lay(
            0f, 0.97f,
            listOf<Drawn>(
                heading,
                InkLine("M${f(hr.left)} ${f(hr.bottom - 10)} L${f(hr.right + 4)} ${f(hr.bottom - 12)}", pen = Pen.Highlighter, color = Color(0xFF99E9F2), width = 17f),
            ) + benzene(reactant, 54f) + listOf(
                chem("+", Offset(176f, 190f), bond),
                chem("HNO₃", Offset(200f, 192f), nitric),
                InkLine(arrowSvg(Offset(300f, 216f), Offset(398f, 216f), head = 12f), pen = Pen.Shape, color = arrowColor, width = 2.8f),
                chem("H₂SO₄", Offset(310f, 170f), catalyst, size = 27f),
                chem("50 °C", Offset(318f, 224f), Color(0xFF6B7280), size = 25f),
            ) + benzene(product, 54f) + listOf(
                InkLine("M${p(product - Offset(0f, 54f))} L${p(product - Offset(0f, 84f))}", pen = Pen.Ballpoint, color = bond, width = 2.6f),
                chem("NO₂", product + Offset(-25f, -124f), oxygen),
                chem("+ H₂O", Offset(536f, 204f), water, size = 31f),
                InkText("Electrophilic substitution", Offset(60f, 300f), size = 23f),
                InkLine("M60 334 C 150 330 240 336 322 331", pen = Pen.Fineliner, color = titleColor, width = 1.8f),
            ),
            gap = 30f,
        )
    }
}

private fun clock(s: Int) = "${s / 60}:${(s % 60).toString().padStart(2, '0')}"

/** The playback bar's strip at the bottom of the stage. */
private const val FOOTER_H = 58f
private val playView = Rect(0f, HEADER_H, STAGE_W, STAGE_H - FOOTER_H)

/** Where the Spotlight segment of the mode switch is on the stage. */
private val spotlightAt = Offset(390f, HEADER_H / 2)

// Once in Real-time reveal, a tap on Spotlight, then once in Spotlight.
private const val REVEAL_A = 0.02f
private const val REVEAL_B = 0.42f
private const val TAP = 0.445f
private const val SWITCH = 0.47f
private const val DIM_A = 0.47f
private const val DIM_B = 0.51f
private const val SPOT_A = 0.53f
private const val SPOT_B = 0.93f

private fun played(t: Float) = if (t >= SWITCH) span(t, SPOT_A, SPOT_B, Curves.linear) else span(t, REVEAL_A, REVEAL_B, Curves.linear)

val recordingScene: TourScene by lazy {
    val inks = chemInks
    val cam = fitAll(inks)
    TourScene(16000, 0.95f) { time ->
        val c = BnTheme.colors
        val dark = pagesDark()
        val dots = c.accent
        val accent = c.accent
        val spotlight by remember(time) { derivedStateOf { time() >= SWITCH } }
        val seconds by remember(time) { derivedStateOf { (played(time()) * 94).roundToInt() } }
        Box(Modifier.fillMaxSize()) {
            StageCanvas { canvas ->
                val t = time()
                val k = played(t)
                when {
                    t < SWITCH -> drawInk(canvas, k, inks, dots, cam, playView, dark, loopFade(t), stylus = false)
                    // switching: the written page fades down to its faint ghost
                    t < DIM_B -> drawInk(canvas, 1f, inks, dots, cam, playView, dark, 1 - 0.75f * span(t, DIM_A, DIM_B), stylus = false)
                    else -> drawInk(canvas, k, inks, dots, cam, playView, dark, spotlight = 0.25f)
                }
                if (t > TAP && t < TAP + 0.05f) drawTap(canvas, spotlightAt, span(t, TAP, TAP + 0.05f, Curves.easeOut), accent)
            }
            StageHeader {
                BnSegmented(
                    listOf(BnSegment("reveal", "Real-time reveal"), BnSegment("spotlight", "Spotlight")),
                    if (spotlight) "spotlight" else "reveal", {}, Modifier.width(280.dp), height = 32.dp,
                )
            }
            // the playback bar
            Row(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().height(FOOTER_H.dp).background(c.surface)
                    .drawBehind { drawLine(c.hairline, Offset(0f, 0.5f), Offset(size.width, 0.5f), 1.dp.toPx()) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(34.dp).background(c.text, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Lucide.Pause, null, Modifier.size(18.dp), tint = c.surface)
                }
                Spacer(Modifier.width(10.dp))
                Text(clock(seconds), style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"))
                Spacer(Modifier.width(10.dp))
                Spacer(
                    Modifier.weight(1f).height(30.dp).drawBehind {
                        // the recording's waveform, played up to where it is
                        val k = played(time())
                        val n = 64
                        val w = size.width / n
                        val sw = max(1.5f.dp.toPx(), w * 0.55f)
                        for (i in 0 until n) {
                            val a = 0.25f + 0.75f * abs(0.5f + 0.5f * sin(i * 0.9f) * cos(i * 0.37f)) * (0.6f + 0.4f * sin(i * 0.21f + 1))
                            val h = size.height * a * 0.9f
                            val x = w * (i + 0.5f)
                            drawLine(
                                if (i / n.toFloat() <= k) accent else c.hairline,
                                Offset(x, size.height / 2 - h / 2), Offset(x, size.height / 2 + h / 2), sw, cap = StrokeCap.Round,
                            )
                        }
                    },
                )
                Spacer(Modifier.width(10.dp))
                Text(clock(94), style = BnType.body.copy(color = c.muted))
                Spacer(Modifier.width(12.dp))
                // the mode playing, as a chip
                val chip by animateColorAsState(if (spotlight) c.accent else c.text2, label = "modeChip")
                Row(
                    Modifier.background(chip.copy(alpha = 0.12f), RoundedCornerShape(BnRadius.control)).padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (spotlight) Lucide.Highlighter else Lucide.Play, null, Modifier.size(16.dp), tint = chip)
                    Spacer(Modifier.width(4.dp))
                    Text(if (spotlight) "Spotlight" else "Real-time reveal", style = BnType.caption.copy(color = chip, fontWeight = FontWeight.Bold))
                }
            }
        }
    }
}
