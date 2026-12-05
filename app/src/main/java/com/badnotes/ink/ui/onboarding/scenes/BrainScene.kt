package com.badnotes.ink.ui.onboarding.scenes

import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.onboarding.Cam
import com.badnotes.ink.ui.onboarding.Curves
import com.badnotes.ink.ui.onboarding.Drawn
import com.badnotes.ink.ui.onboarding.InkFill
import com.badnotes.ink.ui.onboarding.InkLine
import com.badnotes.ink.ui.onboarding.InkPage
import com.badnotes.ink.ui.onboarding.InkText
import com.badnotes.ink.ui.onboarding.Pen
import com.badnotes.ink.ui.onboarding.TourScene
import com.badnotes.ink.ui.onboarding.argb
import com.badnotes.ink.ui.onboarding.boundsOf
import com.badnotes.ink.ui.onboarding.f
import com.badnotes.ink.ui.onboarding.label
import com.badnotes.ink.ui.onboarding.lay
import com.badnotes.ink.ui.onboarding.paced
import com.badnotes.ink.ui.onboarding.span
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlin.math.floor

// ---------------------------------------------------------------------------
// Handwriting search: the lobes of the brain, then "cortex" found in the
// handwritten notes
// ---------------------------------------------------------------------------

// each lobe its own pastel, outlined in grey, folds in a deeper shade
private val frontal = Color(0xFFA5D8FF) to Color(0xFF1C7ED6)
private val parietal = Color(0xFFFFEC99) to Color(0xFFE67700)
private val temporal = Color(0xFFB2F2BB) to Color(0xFF2B8A3E)
private val occipital = Color(0xFFFCC2D7) to Color(0xFFC2255C)
private val cerebellum = Color(0xFFD0BFFF) to Color(0xFF6741D9)
private val stem = Color(0xFFDEE2E6) to Color(0xFF495057)
private val outline = Color(0xFF5C5F66)

private const val FRONTAL_SVG = "M240 83 C 190 80 130 92 100 128 C 78 155 74 195 88 214 " +
    "C 100 226 112 230 122 228 C 150 220 180 214 205 212 C 214 185 222 160 226 140 C 230 118 236 98 240 83 Z"
private const val PARIETAL_SVG = "M240 83 C 286 82 326 96 348 124 C 338 150 326 176 318 200 " +
    "C 300 200 285 200 270 200 C 248 204 226 208 205 212 C 214 185 222 160 226 140 C 230 118 236 98 240 83 Z"
private const val OCCIPITAL_SVG = "M348 124 C 364 142 374 166 372 188 C 370 208 362 222 350 232 " +
    "C 336 228 326 216 318 200 C 326 176 338 150 348 124 Z"
private const val TEMPORAL_SVG = "M122 228 C 150 220 180 214 205 212 C 226 208 248 204 270 200 " +
    "L 318 200 C 326 216 336 228 350 232 C 340 246 322 254 300 262 C 266 274 220 278 180 272 C 150 268 128 256 118 244 " +
    "C 114 236 116 230 122 228 Z"
private const val STEM_SVG = "M256 268 C 262 296 264 324 260 352 C 270 357 282 357 290 352 " +
    "C 286 326 286 300 290 282 C 280 276 268 271 256 268 Z"
private const val CEREBELLUM_SVG = "M300 262 C 322 254 340 246 350 232 C 368 240 378 256 372 274 " +
    "C 364 294 336 304 310 298 C 292 294 284 280 290 268 C 293 265 296 263 300 262 Z"

private const val QUERY = "cortex"
private const val MS = 14000

private class BrainParts(val inks: List<Drawn>, val lobes: List<Drawn>, val notes: List<InkText>, val matches: List<androidx.compose.ui.geometry.Rect>)

private val brain: BrainParts by lazy {
    val heading = InkText("The Brain", Offset(22f, 50f), Color(0xFF5F3DC4), 30f, "Kalam", bold = true, pen = Pen.Fountain)
    val notes = listOf(
        InkText("Cortex = outer grey matter", Offset(418f, 150f), size = 19f),
        InkText("· motor cortex - frontal", Offset(424f, 180f), size = 17f),
        InkText("· visual cortex - occipital", Offset(424f, 206f), size = 17f),
        InkText("· auditory cortex - temporal", Offset(424f, 232f), size = 17f),
    )
    val matches = notes.map { n -> (if ("Cortex" in n.text) n.rectOf("Cortex") else n.rectOf(QUERY)).inflate(2f) }
    paced(MS) {
        fun lobe(d: String, c: Pair<Color, Color>) = listOf<Drawn>(InkFill(d, c.first), InkLine(d, pen = Pen.Fountain, color = outline, width = 1.7f))
        fun fold(d: String, c: Color) = InkLine(d, pen = Pen.Fineliner, color = c, width = 1.3f)
        val r = heading.rectOf("The Brain")
        val lobes = lobe(FRONTAL_SVG, frontal) + lobe(PARIETAL_SVG, parietal) + lobe(OCCIPITAL_SVG, occipital) +
            lobe(TEMPORAL_SVG, temporal) + lobe(STEM_SVG, stem) + lobe(CEREBELLUM_SVG, cerebellum)
        val inks = lay(0.03f, 0.34f, lobes, gap = 10f) +
            lay(
                0.345f, 0.42f,
                listOf(
                    fold("M118 128 C 136 140 150 130 168 146", frontal.second),
                    fold("M100 168 C 124 160 142 178 170 172", frontal.second),
                    fold("M110 200 C 130 192 150 204 178 196", frontal.second),
                    fold("M182 100 C 192 120 186 140 200 160", frontal.second),
                    fold("M262 104 C 276 122 296 112 316 130", parietal.second),
                    fold("M248 160 C 270 150 290 168 318 160", parietal.second),
                    fold("M342 150 C 352 166 348 186 358 204", occipital.second),
                    fold("M146 244 C 184 236 226 248 270 236", temporal.second),
                    fold("M170 262 C 206 256 240 264 290 252", temporal.second),
                    fold("M302 270 C 322 262 344 262 362 268", cerebellum.second),
                    fold("M300 282 C 322 276 346 278 366 284", cerebellum.second),
                    fold("M306 294 C 326 290 346 292 360 296", cerebellum.second),
                ),
                gap = 4f,
            ) +
            lay(
                0.425f, 0.58f,
                label("Frontal lobe", Offset(14f, 100f), Offset(122f, 150f), frontal.second) +
                    label("Parietal lobe", Offset(332f, 62f), Offset(290f, 120f), parietal.second) +
                    label("Occipital lobe", Offset(388f, 112f), Offset(356f, 178f), occipital.second) +
                    label("Temporal lobe", Offset(92f, 298f), Offset(190f, 258f), temporal.second) +
                    label("Cerebellum", Offset(386f, 300f), Offset(344f, 282f), cerebellum.second) +
                    label("Brain stem", Offset(168f, 350f), Offset(270f, 330f), stem.second),
                gap = 12f,
            ) +
            lay(0.585f, 0.61f, listOf(heading)) +
            lay(0.612f, 0.625f, listOf(InkLine("M${f(r.left)} ${f(r.bottom - 10)} L${f(r.right + 4)} ${f(r.bottom - 12)}", pen = Pen.Highlighter, color = Color(0xFFE5DBFF), width = 15f))) +
            lay(0.63f, 0.71f, notes, gap = 10f)
        BrainParts(inks, lobes, notes, matches)
    }
}

private val matchPaint = Paint(Paint.ANTI_ALIAS_FLAG)

val searchScene: TourScene by lazy {
    val b = brain
    val all = boundsOf(b.inks)
    val lobes = boundsOf(b.lobes)
    val notes = boundsOf(b.notes)
    val cam = Cam(listOf(0f to lobes, 0.34f to lobes, 0.43f to all, 0.79f to all, 0.85f to notes, 0.93f to notes, 0.97f to all))
    fun current(t: Float) = if (t < 0.86f) 0 else if (t < 0.9f) 1 else 2
    TourScene(MS, 0.98f) { time ->
        val searching by remember(time) { derivedStateOf { time() >= 0.715f } }
        val typed by remember(time) { derivedStateOf { floor(QUERY.length * span(time(), 0.72f, 0.78f, Curves.linear)).toInt() } }
        val caret by remember(time) { derivedStateOf { floor(time() * 14).toInt() % 2 == 0 || typed < QUERY.length } }
        val found by remember(time) { derivedStateOf { if (span(time(), 0.79f, 0.83f) > 0f) current(time()) + 1 else 0 } }
        InkPage(
            time, b.inks, cam,
            under = { canvas, t ->
                val k = span(t, 0.79f, 0.83f)
                if (k > 0f) {
                    // as the editor marks matches: amber, the current one stronger
                    val cur = current(t)
                    for ((i, m) in b.matches.withIndex()) {
                        matchPaint.color = Color(0xFFFFC107).argb((if (i == cur) 0.7f else 0.4f) * k)
                        canvas.drawRoundRect(m.left, m.top, m.right, m.bottom, 3f, 3f, matchPaint)
                    }
                }
            },
            toolbar = if (searching) ({ SearchBar(QUERY.substring(0, typed), caret, found, b.matches.size) }) else null,
        )
    }
}

@Composable
private fun SearchBar(text: String, caret: Boolean, found: Int, total: Int) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(BnRadius.dock)
    Row(
        Modifier.width(320.dp).height(36.dp).background(c.surface, shape).border(1.dp, c.hairline, shape).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.Search, null, Modifier.size(16.dp), tint = c.muted)
        Spacer(Modifier.width(8.dp))
        if (text.isEmpty()) Text("Search this note", style = BnType.body.copy(color = c.faint))
        else Text(text, style = BnType.bodyLarge.copy(color = c.text))
        if (caret && text.isNotEmpty()) Box(Modifier.padding(start = 1.dp).size(1.5.dp, 16.dp).background(c.accent))
        Spacer(Modifier.weight(1f))
        if (found > 0) {
            Text("$found of $total", style = BnType.caption.copy(color = c.muted))
            Spacer(Modifier.width(8.dp))
            Icon(Lucide.ChevronUp, null, Modifier.size(16.dp), tint = c.text2)
            Spacer(Modifier.width(4.dp))
            Icon(Lucide.ChevronDown, null, Modifier.size(16.dp), tint = c.text2)
        }
    }
}
