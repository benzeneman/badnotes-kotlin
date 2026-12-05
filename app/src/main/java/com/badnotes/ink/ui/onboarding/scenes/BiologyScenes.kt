package com.badnotes.ink.ui.onboarding.scenes

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import com.badnotes.ink.ui.onboarding.Cam
import com.badnotes.ink.ui.onboarding.Drawn
import com.badnotes.ink.ui.onboarding.InkFill
import com.badnotes.ink.ui.onboarding.InkLine
import com.badnotes.ink.ui.onboarding.InkPage
import com.badnotes.ink.ui.onboarding.InkText
import com.badnotes.ink.ui.onboarding.Pen
import com.badnotes.ink.ui.onboarding.TourScene
import com.badnotes.ink.ui.onboarding.boundsOf
import com.badnotes.ink.ui.onboarding.circleSvg
import com.badnotes.ink.ui.onboarding.f
import com.badnotes.ink.ui.onboarding.label
import com.badnotes.ink.ui.onboarding.lay
import com.badnotes.ink.ui.onboarding.paced
import com.badnotes.ink.ui.onboarding.plotSvg
import com.badnotes.ink.ui.onboarding.smoothSvg
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ---------------------------------------------------------------------------
// DNA replication: a double helix with coloured base pairs
// ---------------------------------------------------------------------------

private val strand1 = Color(0xFF364FC7)
private val strand2 = Color(0xFFC2255C)
private val bases = mapOf('A' to Color(0xFF2FB344), 'T' to Color(0xFFF03E3E), 'G' to Color(0xFFF59F00), 'C' to Color(0xFF1C7ED6))
private val pairOf = mapOf('A' to 'T', 'T' to 'A', 'G' to 'C', 'C' to 'G')

private const val MID_Y = 246f
private const val AMP = 50f
private const val WAVE = 176f
private const val X0 = 66f
private const val X1 = 586f
private fun phase(x: Float) = 2 * PI.toFloat() * (x - X0) / WAVE
private fun y1(x: Float) = MID_Y + AMP * sin(phase(x))
private fun y2(x: Float) = MID_Y - AMP * sin(phase(x))

private const val DNA_MS = 13300

private val dnaInks: List<Drawn> by lazy {
    paced(DNA_MS) {
        // strand 1 left to right, strand 2 back the other way (antiparallel)
        val s1 = InkLine(plotSvg(::y1, X0, X1, step = 6f), pen = Pen.Brush, color = strand1, width = 4.2f)
        val s2Points = ArrayList<Offset>()
        var x = X1
        while (x >= X0 - 0.1f) { s2Points += Offset(x, y2(x)); x -= 6f }
        val s2 = InkLine(smoothSvg(s2Points), pen = Pen.Brush, color = strand2, width = 4.2f)

        // base pairs, each half in its base's colour, a gap for the H-bonds
        val sequence = "ATGCGTACCTAGGCATTGACGTCAGTTACGGATC"
        val rungs = ArrayList<InkLine>()
        var k = 0
        var rx = X0 + 8
        while (rx < X1 - 4) {
            val half = abs(y1(rx) - MID_Y)
            if (half >= 12) {
                val top = min(y1(rx), y2(rx))
                val bottom = max(y1(rx), y2(rx))
                val base = sequence[k++ % sequence.length]
                fun v(a: Float, b: Float) = "M${f(rx)} ${f(a)} L${f(rx)} ${f(b)}"
                rungs += InkLine(v(top + 5, MID_Y - 1.6f), pen = Pen.Ballpoint, color = bases.getValue(base), width = 3.4f)
                rungs += InkLine(v(MID_Y + 1.6f, bottom - 5), pen = Pen.Ballpoint, color = bases.getValue(pairOf.getValue(base)), width = 3.4f)
            }
            rx += 13f
        }

        val dna = InkText("DNA", Offset(34f, 54f), Color(0xFFE03E52), 46f, "Kalam", bold = true, pen = Pen.Fountain)
        val repl = InkText("Replication", Offset(136f, 64f), Color(0xFF1E3A8A), 36f, "Kalam", bold = true, pen = Pen.Fountain)
        val mark = repl.rectOf("Replication")
        val highlight = InkLine(
            "M${f(mark.left - 2)} ${f(mark.bottom - 12)} L${f(mark.right + 4)} ${f(mark.bottom - 14)}",
            pen = Pen.Highlighter, color = Color(0xFFFFD43B), width = 17f,
        )

        // a base pair and the backbone, pointed at
        val pairX = rungs[rungs.size - 9].tipAt(0f).x
        val ends = listOf<Drawn>(
            InkText("5'", Offset(40f, 214f), strand1, 22f, "Caveat"),
            InkText("3'", Offset(40f, 254f), strand2, 22f, "Caveat"),
            InkText("3'", Offset(596f, 214f), strand1, 22f, "Caveat"),
            InkText("5'", Offset(596f, 254f), strand2, 22f, "Caveat"),
        )
        val notes = label("base pair", Offset(470f, 128f), Offset(pairX, MID_Y - 14), Color(0xFFF59F00), size = 19f) +
            label("sugar-phosphate backbone", Offset(392f, 322f), Offset(368f, y2(368f) + 5), strand2, size = 17f)
        // the pairing rule, letters in their own colours
        fun letter(s: Char, x: Float, y: Float): Drawn = InkText(s.toString(), Offset(x, y), bases[s] ?: Color(0xFF495057), 24f, "Kalam", bold = true)
        val grey = Color(0xFF495057)
        val note = Color(0xFF6B7280)
        val legend = listOf(
            letter('A', 44f, 318f), InkText("=", Offset(66f, 320f), grey, 22f), letter('T', 84f, 318f),
            InkText("2 H-bonds", Offset(110f, 323f), note, 17f),
            letter('G', 44f, 350f), InkText("=", Offset(66f, 352f), grey, 22f), letter('C', 84f, 350f),
            InkText("3 H-bonds", Offset(110f, 355f), note, 17f),
        )

        lay(0.05f, 0.21f, listOf(s1)) +
            lay(0.215f, 0.35f, listOf(s2)) +
            lay(0.36f, 0.55f, rungs, gap = 4f) +
            lay(0.57f, 0.69f, listOf(dna, repl), gap = 30f) +
            lay(0.695f, 0.735f, listOf(highlight)) +
            lay(0.745f, 0.91f, ends + notes + legend, gap = 18f)
    }
}

private val dnaCam: Cam by lazy {
    val left = Rect(X0 - 30, MID_Y - AMP - 10, 340f, MID_Y + AMP + 10)
    val right = Rect(312f, MID_Y - AMP - 10, X1 + 30, MID_Y + AMP + 10)
    val helix = Rect(X0 - 30, MID_Y - AMP - 10, X1 + 30, MID_Y + AMP + 10)
    Cam(listOf(0f to left, 0.06f to left, 0.21f to right, 0.35f to left, 0.45f to helix, 0.55f to helix, 0.64f to boundsOf(dnaInks)))
}

val dnaScene: TourScene by lazy {
    val inks = dnaInks
    val cam = dnaCam
    TourScene(DNA_MS, 0.92f) { time -> InkPage(time, inks, cam) }
}

// ---------------------------------------------------------------------------
// The neuron: dendrites, soma, nucleus, myelinated axon, terminals
// ---------------------------------------------------------------------------

private val nerve = Color(0xFF1971C2)
private val somaFill = Color(0xFFA5D8FF)
private val nucleus = Color(0xFF9775FA)
private val nucleusLine = Color(0xFF6741D9)
private val myelinFill = Color(0xFFFFC078)
private val myelinLine = Color(0xFFE8590C)
private val knob = Color(0xFFF783AC)

private const val AXON_SVG = "M226 232 C 300 224 380 246 520 236"
private const val NEURON_MS = 14700

private class NeuronParts(val inks: List<Drawn>, val dendrites: List<Drawn>, val soma: List<Drawn>, val axon: List<Drawn>, val terminals: List<Drawn>)

private val neuron: NeuronParts by lazy {
    paced(NEURON_MS) {
        fun dendrite(d: String, w: Float = 2.6f) = InkLine(d, pen = Pen.Fountain, color = nerve, width = w)
        val dendrites = listOf(
            dendrite("M162 202 C 140 180 120 168 96 150"),
            dendrite("M120 168 C 112 150 110 135 112 116", 2.1f),
            dendrite("M96 150 C 82 146 70 140 58 126", 1.8f),
            dendrite("M96 150 C 86 160 72 162 58 166", 1.8f),
            dendrite("M150 222 C 126 222 104 226 80 232"),
            dendrite("M104 226 C 92 214 80 206 64 202", 1.9f),
            dendrite("M80 232 C 70 240 60 248 48 252", 1.8f),
            dendrite("M160 252 C 140 272 124 290 108 312"),
            dendrite("M124 290 C 108 290 94 296 80 302", 1.9f),
            dendrite("M108 312 C 104 326 100 338 92 352", 1.8f),
            dendrite("M182 194 C 176 170 172 150 176 124"),
            dendrite("M176 150 C 190 138 196 126 200 112", 1.9f),
            dendrite("M198 262 C 202 285 198 305 188 326"),
            dendrite("M199 290 C 212 300 220 314 222 330", 1.8f),
        )
        val somaSvg = "M160 200 C 172 186 196 184 210 196 C 224 206 230 222 226 238 " +
            "C 222 254 204 264 186 262 C 166 260 150 248 148 230 C 146 218 150 208 160 200 Z"
        val soma = listOf(
            InkFill(somaSvg, somaFill),
            InkLine(somaSvg, pen = Pen.Fountain, color = nerve, width = 2.4f),
            InkFill(circleSvg(Offset(188f, 226f), 12.5f), nucleus),
            InkLine(circleSvg(Offset(188f, 226f), 12.5f), pen = Pen.Fineliner, color = nucleusLine, width = 1.6f),
            InkFill(circleSvg(Offset(191f, 223f), 3.6f), nucleusLine),
        )
        val axon = InkLine(AXON_SVG, pen = Pen.Brush, color = nerve, width = 3.2f)

        // the sheath: capsules on the axon, gaps between them (nodes of Ranvier)
        val along = axon.points()
        fun axonY(x: Float) = along.minBy { abs(it.x - x) }.y
        val myelin = ArrayList<Drawn>()
        for (x in listOf(262f, 312f, 362f, 412f, 462f)) {
            val y = axonY(x)
            val d = "M${f(x - 12)} ${f(y - 8.5f)} L${f(x + 12)} ${f(y - 8.5f)} " +
                "A8.5 8.5 0 0 1 ${f(x + 12)} ${f(y + 8.5f)} L${f(x - 12)} ${f(y + 8.5f)} " +
                "A8.5 8.5 0 0 1 ${f(x - 12)} ${f(y - 8.5f)} Z"
            myelin += InkFill(d, myelinFill)
            myelin += InkLine(d, pen = Pen.Fineliner, color = myelinLine, width = 1.6f)
        }

        val terminals = listOf<Drawn>(
            InkLine("M520 236 C 545 230 560 214 575 200", color = nerve, width = 2.3f),
            InkLine("M520 236 C 548 236 566 238 588 240", color = nerve, width = 2.3f),
            InkLine("M520 236 C 545 244 558 262 572 276", color = nerve, width = 2.3f),
            InkFill(circleSvg(Offset(577f, 198f), 6f), knob),
            InkFill(circleSvg(Offset(591f, 240f), 6f), knob),
            InkFill(circleSvg(Offset(574f, 279f), 6f), knob),
        )

        val labels = label("Dendrites", Offset(28f, 86f), Offset(108f, 138f), nerve, size = 18f) +
            label("Nucleus", Offset(246f, 160f), Offset(196f, 220f), nucleusLine, size = 18f) +
            label("Soma", Offset(240f, 286f), Offset(214f, 252f), nerve, size = 18f) +
            label("Myelin sheath", Offset(318f, 178f), Offset(362f, 222f), myelinLine, size = 18f) +
            label("Axon", Offset(300f, 270f), Offset(337f, 240f), nerve, size = 18f) +
            label("Node of Ranvier", Offset(400f, 296f), Offset(437f, 241f), myelinLine, size = 17f) +
            label("Axon terminals", Offset(500f, 318f), Offset(572f, 286f), Color(0xFFD6336C), size = 17f)

        val heading = InkText("Neuron", Offset(452f, 60f), nerve, 40f, "Kalam", bold = true, pen = Pen.Fountain)
        val r = heading.rectOf("Neuron")
        val mark = InkLine("M${f(r.left)} ${f(r.bottom - 11)} L${f(r.right + 4)} ${f(r.bottom - 13)}", pen = Pen.Highlighter, color = Color(0xFFFCC2D7), width = 16f)
        val sub = InkText("nerve cell", Offset(466f, 106f), Color(0xFF6B7280), 22f, "Caveat")

        val inks = lay(0.04f, 0.2f, dendrites, gap = 10f) +
            lay(0.2f, 0.3f, soma, gap = 10f) +
            lay(0.3f, 0.355f, listOf(axon)) +
            lay(0.36f, 0.49f, myelin, gap = 6f) +
            lay(0.5f, 0.58f, terminals, gap = 8f) +
            lay(0.6f, 0.83f, labels, gap = 14f) +
            lay(0.84f, 0.885f, listOf(heading)) +
            lay(0.888f, 0.91f, listOf(mark)) +
            lay(0.912f, 0.93f, listOf(sub))
        NeuronParts(inks, dendrites, soma, listOf(axon) + myelin, terminals)
    }
}

val neuronScene: TourScene by lazy {
    val n = neuron
    val all = boundsOf(n.inks)
    val cell = boundsOf(n.dendrites + n.soma)
    val axon = boundsOf(n.soma + n.axon)
    val end = boundsOf(n.axon + n.terminals)
    val cam = Cam(
        listOf(
            0f to boundsOf(n.dendrites), 0.2f to boundsOf(n.dendrites), 0.3f to cell, 0.36f to axon,
            0.49f to axon, 0.58f to end, 0.66f to all,
        ),
    )
    TourScene(NEURON_MS, 0.94f) { time -> InkPage(time, n.inks, cam) }
}
