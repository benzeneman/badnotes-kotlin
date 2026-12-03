package com.badnotes.ink.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnPopoverCard
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlin.math.max

/** A notebook cover (BadNotes `CoverDesign`): its saved id, name, picker row, whether the name goes on it, dark or not. */
class CoverDesign(val id: String, val name: String, val section: String, val dark: Boolean, val paint: DrawScope.() -> Unit)

private fun DrawScope.gradient(a: Color, b: Color) =
    drawRect(Brush.linearGradient(listOf(a, b), Offset.Zero, Offset(size.width, size.height)))

private fun DrawScope.verticalGradient(a: Color, b: Color, c: Color) =
    drawRect(Brush.verticalGradient(listOf(a, b, c)))

/** An elastic band down the right side. */
private fun DrawScope.band(color: Color) {
    val x = size.width * 0.82f
    drawRect(color, Offset(x, 0f), Size(size.width * 0.045f, size.height))
    drawRect(Color(0x33000000), Offset(x, 0f), Size(size.width * 0.012f, size.height))
}

/** The spine's shade and the cover's soft light, on every cover. */
private fun DrawScope.binding() {
    val w = size.width
    drawRect(Brush.horizontalGradient(listOf(Color(0x47000000), Color(0x14000000), Color(0x00000000)), 0f, w * 0.075f), Offset.Zero, Size(w * 0.075f, size.height))
    drawLine(Color(0x26FFFFFF), Offset(w * 0.075f, 0f), Offset(w * 0.075f, size.height), max(1f, w * 0.006f))
    drawRect(Brush.linearGradient(0f to Color(0x1AFFFFFF), 0.45f to Color(0x00FFFFFF), 1f to Color(0x12000000), start = Offset.Zero, end = Offset(w, size.height)))
}

object Covers {
    /** The plain covers: four light, four dark (BadNotes `solidColors`). */
    val solids = listOf(0xFFE8E1FB, 0xFFFBE3DA, 0xFFDCEFE9, 0xFFDCE8FB, 0xFF1E3A5F, 0xFF3C3C43, 0xFF2E5E4E, 0xFF4B3B6E).map { Color(it) }

    /** A plain cover; its id is the colour in ARGB hex, as BadNotes saves it. */
    fun solid(color: Color): CoverDesign {
        val argb = (color.value shr 32).toLong() and 0xFFFFFFFFL
        val lum = 0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
        return CoverDesign(argb.toString(16), "Color", "Solid colors", lum < 0.45f) { gradient(color, lerp(color, Color.Black, 0.14f)) }
    }

    val designs: List<CoverDesign> = listOf(
        CoverDesign("d:ocean", "Ocean", "Simple", true) { gradient(Color(0xFF45C3F7), Color(0xFF1A8BE0)); band(Color(0xFF0D64AA)) },
        CoverDesign("d:forest", "Forest", "Simple", true) { gradient(Color(0xFF34A06E), Color(0xFF1B6545)); band(Color(0xFF0F4430)) },
        CoverDesign("d:kraft", "Kraft", "Simple", false) {
            gradient(Color(0xFFD2AE82), Color(0xFFB38657))
            val u = size.width / 100f
            drawRoundRect(Color(0x26000000), Offset(u * 14f, u * 6f), Size(size.width - u * 22f, size.height - u * 12f), style = Stroke(u * 0.7f))
        },
        CoverDesign("d:linen", "Linen", "Simple", false) {
            drawRect(Color(0xFFF4EFE6))
            val u = size.width / 100f
            var y = 0f
            while (y < size.height) { drawLine(Color(0x10000000), Offset(0f, y), Offset(size.width, y), u * 0.3f); y += u * 1.6f }
        },
        CoverDesign("d:leather", "Leather", "Simple", true) { gradient(Color(0xFF3B3B41), Color(0xFF232327)); band(Color(0xFF151518)) },
        CoverDesign("d:sunset", "Sunset", "Colorful", false) {
            verticalGradient(Color(0xFFFFB36B), Color(0xFFFF7E8A), Color(0xFF8E6BD8))
            drawCircle(Color(0xFFFFE08A), size.width * 0.2f, Offset(size.width * 0.58f, size.height * 0.62f))
            drawRect(Color(0x553A2A6E), Offset(0f, size.height * 0.7f), Size(size.width, size.height * 0.3f))
        },
        CoverDesign("d:aurora", "Aurora", "Colorful", true) {
            gradient(Color(0xFF07152E), Color(0xFF0C3346))
            val r = java.util.Random(11)
            repeat(40) { drawCircle(Color(0xAAFFFFFF), size.width * 0.006f * (1 + r.nextInt(2)), Offset(r.nextFloat() * size.width, r.nextFloat() * size.height * 0.6f)) }
            drawRect(Brush.verticalGradient(listOf(Color(0x0040E0A0), Color(0x6640E0A0), Color(0x00409BE0)), size.height * 0.25f, size.height * 0.8f))
        },
        CoverDesign("d:candy", "Candy", "Colorful", false) {
            val cols = listOf(Color(0xFFFF6F91), Color(0xFFFFC75F), Color(0xFF6FD6C2), Color(0xFF8E9BFF))
            val w = size.width / 6f
            var i = 0
            var x = -size.height
            while (x < size.width) {
                val p = androidx.compose.ui.graphics.Path().apply { moveTo(x, size.height); lineTo(x + w, size.height); lineTo(x + w + size.height, 0f); lineTo(x + size.height, 0f); close() }
                drawPath(p, cols[i++ % cols.size]); x += w
            }
        },
        CoverDesign("d:midgrid", "Midnight Grid", "Dark", true) {
            drawRect(Color(0xFF141B2D))
            val g = size.width / 10f
            var x = g; while (x < size.width) { drawLine(Color(0x22FFFFFF), Offset(x, 0f), Offset(x, size.height), 1f); x += g }
            var y = g; while (y < size.height) { drawLine(Color(0x22FFFFFF), Offset(0f, y), Offset(size.width, y), 1f); y += g }
        },
        CoverDesign("d:graphdots", "Graphite Dots", "Dark", true) {
            drawRect(Color(0xFF2A2A2E))
            val g = size.width / 12f
            var y = g; while (y < size.height) { var x = g; while (x < size.width) { drawCircle(Color(0x33FFFFFF), size.width * 0.008f, Offset(x, y)); x += g }; y += g }
        },
    )

    /** The cover saved as [id], or null (show the first page). */
    fun of(id: String): CoverDesign? {
        if (id.isEmpty()) return null
        designs.firstOrNull { it.id == id }?.let { return it }
        return id.toLongOrNull(16)?.let { solid(Color(it.toInt())) }
    }
}

/** A cover's art with the binding and, on covers made for it, the notebook's name on a label. */
@Composable
fun CoverArt(design: CoverDesign, title: String, modifier: Modifier = Modifier, showTitle: Boolean = true) {
    BoxWithConstraints(modifier) {
        Canvas(Modifier.fillMaxSize()) { design.paint(this); binding() }
        if (showTitle && title.isNotEmpty()) {
            val w = maxWidth
            Text(
                title, Modifier.align(Alignment.BottomStart).padding(start = w * 0.136f, end = w * 0.08f, bottom = w * 0.09f),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    fontSize = (w.value * 0.09f).coerceIn(8f, 13f).sp, fontWeight = FontWeight.SemiBold, lineHeight = (w.value * 0.11f).coerceIn(10f, 16f).sp,
                    color = if (design.dark) Color(0xCCFFFFFF) else Color(0xBF1C1C1E),
                ),
            )
        }
    }
}

/** Choose a cover (BadNotes' cover picker): no cover, the solid colours, then the designs by row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoverPicker(title: String, current: String, onApply: (String) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    var chosen by remember { mutableStateOf(current) }
    Dialog(onDismissRequest = onDismiss) {
        BnPopoverCard(Modifier.width(520.dp), padding = PaddingValues(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Cover", Modifier.weight(1f), style = BnType.title.copy(color = c.text))
                BnIconButton(Lucide.X, "Close", onDismiss, size = 32.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                val rows = listOf("Solid colors" to Covers.solids.map { Covers.solid(it) }) +
                    Covers.designs.groupBy { it.section }.toList()
                for ((section, list) in rows) {
                    Text(section, Modifier.padding(top = 8.dp, bottom = 8.dp), style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.SemiBold))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (d in list) {
                            val sel = d.id == chosen
                            Box(
                                Modifier.width(64.dp).aspectRatio(3f / 4f).clip(RoundedCornerShape(6.dp))
                                    .border(if (sel) 3.dp else 1.dp, if (sel) c.accent else c.hairline, RoundedCornerShape(6.dp))
                                    .clickable { chosen = d.id },
                            ) { CoverArt(d, title, Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "No cover (show first page)", Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { onApply("") }.padding(vertical = 8.dp),
                    style = BnType.body.copy(color = c.accent, fontWeight = FontWeight.Medium),
                )
                BnButton("Cancel", onDismiss)
                BnButton("Apply", { onApply(chosen) }, kind = BnButtonKind.Primary)
            }
        }
    }
}
