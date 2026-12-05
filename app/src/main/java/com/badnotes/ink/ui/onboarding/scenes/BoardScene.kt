package com.badnotes.ink.ui.onboarding.scenes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.home.BoardBackground
import com.badnotes.ink.ui.home.BoardCheck
import com.badnotes.ink.ui.home.BoardItem
import com.badnotes.ink.ui.home.PinnedCard
import com.badnotes.ink.ui.home.QuickBoard
import com.badnotes.ink.ui.onboarding.Curves
import com.badnotes.ink.ui.onboarding.STAGE_W
import com.badnotes.ink.ui.onboarding.TourScene
import com.badnotes.ink.ui.onboarding.span
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Pin board: a formula card, a to-do list, a sketch and a reminder land on
// the desk's real board
// ---------------------------------------------------------------------------

/** The board is 1000 units wide on the 640-wide stage. */
private const val BOARD_W = 1000f

/** One stroke of the sketch: points as fractions of the note's width, and its width the same way. */
private class SketchStroke(val color: Color, val points: List<Offset>, val width: Float)

/** A little double helix in ink, on a note 300 units wide. */
private val sketch: List<SketchStroke> by lazy {
    val w = 300f
    fun strand(phase: Float): List<Offset> {
        val out = ArrayList<Offset>()
        var x = 40f
        while (x <= 260f) { out += Offset(x / w, (150 + 34 * sin((x - 40) / 30 + phase)) / w); x += 6f }
        return out
    }
    val colors = listOf(Color(0xFF2FB344), Color(0xFFF59F00), Color(0xFFF03E3E), Color(0xFF1C7ED6))
    val rungs = ArrayList<SketchStroke>()
    var x = 52f
    var i = 0
    while (x < 256f) {
        val s = abs(sin((x - 40) / 30))
        if (s > 0.3f) rungs += SketchStroke(colors[i % 4], listOf(Offset(x / w, (150 - 30 * s) / w), Offset(x / w, (150 + 30 * s) / w)), 3 / w)
        x += 15f
        i++
    }
    rungs + SketchStroke(Color(0xFF364FC7), strand(0f), 4 / w) + SketchStroke(Color(0xFFC2255C), strand(PI.toFloat()), 4 / w)
}

private fun note(
    id: String, box: Rect, text: String = "", checklist: List<BoardCheck> = emptyList(), color: Int = 0, angle: Float = 0f,
    deco: Int = 1, shape: Int = 0, z: Int = 0, labels: List<String> = emptyList(), decoColor: Int? = null,
) = BoardItem(
    id = id, text = text, checklist = checklist, color = color, created = 0L, updated = 0L, box = box, angle = angle,
    z = z, deco = deco, noteShape = shape, decoColor = decoColor, labels = labels,
)

/** Where a card lies, and how it moves there over the scene (dropped from above, slid across). */
private class Placed(val item: BoardItem, val motion: (Float) -> Offset, val turn: (Float) -> Float, val sketch: Boolean = false)

private fun drop(at: Float): (Float) -> Offset = { t -> Offset(0f, -620f * (1 - span(t, at, at + 0.1f, Curves.easeOutBack))) }

private val cards: List<Placed> by lazy {
    // the board is 1000 wide on a 640 × 400 stage: 625 tall shows
    val from = Rect(600f, 392f, 890f, 582f)
    val to = Rect(120f, 392f, 410f, 582f)
    listOf(
        Placed(
            note("formulas", Rect(36f, 80f, 296f, 330f), text = "E = mc²\nF = ma\nPV = nRT\na² + b² = c²", shape = 3, angle = -0.03f, decoColor = 0xFFE03131.toInt(), labels = listOf("physics")),
            drop(0f), { -0.03f },
        ),
        Placed(note("sketch", Rect(322f, 62f, 662f, 372f), color = 5, angle = 0.02f, deco = 2), drop(0.07f), { 0.02f }, sketch = true),
        Placed(
            note(
                "todo", Rect(688f, 80f, 972f, 370f), text = "This week",
                checklist = listOf(BoardCheck("Heart labels", done = true), BoardCheck("Krebs cycle"), BoardCheck("Lab report")),
                color = 2, shape = 2, angle = 0.025f, deco = 3,
            ),
            drop(0.14f), { 0.025f },
        ),
        Placed(
            note("exam", from, text = "Anatomy exam\nFri 9:00, Room 204", color = 6, shape = 1, angle = 0.1f, z = 5, decoColor = 0xFF4C6EF5.toInt()),
            { t ->
                val move = span(t, 0.5f, 0.68f)
                drop(0.24f)(t) + (to.topLeft - from.topLeft) * move
            },
            { t -> 0.1f - 0.13f * span(t, 0.5f, 0.68f) },
        ),
    )
}

/** The cards land one by one (the first right away), and the reminder slides over. */
val boardScene: TourScene by lazy {
    val placed = cards
    TourScene(11200, 0.72f) { time ->
        val context = LocalContext.current
        val density = LocalDensity.current
        LaunchedEffect(Unit) { QuickBoard.loadLook(context) }
        val pattern by QuickBoard.pattern.collectAsState()
        val boardColor by QuickBoard.boardColor.collectAsState()
        val k = STAGE_W / BOARD_W // dp per board unit
        val px = k * density.density
        Box(Modifier.fillMaxSize().clipToBounds()) {
            BoardBackground(pattern, Color(boardColor), Modifier.fillMaxSize())
            for (pl in placed) {
                val b = pl.item.box!!
                Box(
                    Modifier
                        .offset((b.left * k).dp, (b.top * k).dp)
                        .requiredSize((b.width * k).dp, (b.height * k).dp)
                        .graphicsLayer {
                            val t = time()
                            val m = pl.motion(t)
                            translationX = m.x * px
                            translationY = m.y * px
                            rotationZ = pl.turn(t) * 180f / PI.toFloat()
                        },
                ) {
                    PinnedCard(pl.item, k, px)
                    if (pl.sketch) Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        for (s in sketch) {
                            val path = Path().apply {
                                moveTo(s.points[0].x * w, s.points[0].y * w)
                                for (q in s.points.drop(1)) lineTo(q.x * w, q.y * w)
                            }
                            drawPath(path, s.color, style = Stroke(s.width * w, cap = StrokeCap.Round, join = StrokeJoin.Round))
                        }
                    }
                }
            }
        }
    }
}
