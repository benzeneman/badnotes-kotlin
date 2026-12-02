package com.badnotes.ink.ui.editor

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.badnotes.ink.model.ArrowHead
import com.badnotes.ink.model.LineStyle
import com.badnotes.ink.model.ShapeItem
import com.badnotes.ink.model.ShapeKind
import com.badnotes.ink.model.ShapeStyle
import com.badnotes.ink.model.ToolState
import com.badnotes.ink.ui.theme.Accent

/** Row of the Shape tool: which shape a drag draws, each drawn as a small picture. */
@Composable
fun ShapeKindRow(state: ToolState, onChange: (ToolState) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        for (k in ShapeKind.entries) {
            val selected = k == state.shapeKind
            IconButton(
                onClick = { onChange(state.copy(shapeKind = k)) },
                modifier = Modifier.clip(CircleShape).background(if (selected) Accent.copy(alpha = 0.16f) else Color.Transparent),
            ) {
                ShapeIcon(k, if (selected) Accent else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** A shape kind drawn as an icon (the real shape, so the picture always matches). */
@Composable
private fun ShapeIcon(kind: ShapeKind, tint: Color) {
    val argb = tint.toArgb()
    val style = ShapeStyle(argb, 1.6f, arrowEnd = if (kind == ShapeKind.ARROW) ArrowHead.FILLED else ArrowHead.NONE)
    Canvas(Modifier.size(24.dp)) {
        val k = size.width / 24f
        val item = if (kind == ShapeKind.CURVE) {
            val u = ShapeItem.outlineOf(kind)
            ShapeItem.fromPath(0, kind, FloatArray(u.size) { 3f + u[it] * 18f }, false, style)
        } else if (kind.isLine) ShapeItem.create(0, kind, 3f, 21f, 21f, 3f, style)
        else ShapeItem.create(0, kind, 3f, if (kind == ShapeKind.ROUNDED) 7f else 3f, 21f, if (kind == ShapeKind.ROUNDED) 17f else 21f, style)
        drawIntoCanvas { c ->
            c.nativeCanvas.save()
            c.nativeCanvas.scale(k, k)
            item.draw(c.nativeCanvas)
            c.nativeCanvas.restore()
        }
    }
}

/** Shape tool settings (tap the selected Shape tool again): outline, corners, arrowheads, fill. */
@Composable
fun ShapeSettingsPanel(state: ToolState, onChange: (ToolState) -> Unit) {
    Column(Modifier.width(380.dp).padding(bottom = 6.dp)) {
        Text("Stroke settings", style = MaterialTheme.typography.titleSmall, modifier = Modifier.align(Alignment.CenterHorizontally))
        ShapePreview(state)
        Text("LINE", style = MaterialTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in LineStyle.entries) FilterChip(selected = state.shapeLine == l, onClick = { onChange(state.copy(shapeLine = l)) }, label = { Text(l.label) })
        }
        SwitchRow("Rounded corners", state.shapeRounded) { onChange(state.copy(shapeRounded = it)) }
        Text("ARROWHEADS (lines)", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
        ArrowRow("Start", state.shapeArrowStart) { onChange(state.copy(shapeArrowStart = it)) }
        ArrowRow("End", state.shapeArrowEnd) { onChange(state.copy(shapeArrowEnd = it)) }
        SwitchRow("Snap to other shapes", state.shapeSnapOthers) { onChange(state.copy(shapeSnapOthers = it)) }
        SwitchRow("Fill color", state.shapeFill) { onChange(state.copy(shapeFill = it)) }
        if (state.shapeFill) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Opacity", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = state.shapeFillAlpha, onValueChange = { onChange(state.copy(shapeFillAlpha = it)) },
                    valueRange = 0.05f..1f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text("${(state.shapeFillAlpha * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun ArrowRow(label: String, value: ArrowHead, onPick: (ArrowHead) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(44.dp))
        for (h in ArrowHead.entries) FilterChip(selected = value == h, onClick = { onPick(h) }, label = { Text(h.label) })
    }
}

/** The current shape with the current settings. */
@Composable
private fun ShapePreview(state: ToolState) {
    Canvas(Modifier.fillMaxWidth().height(56.dp)) {
        val k = size.height / 56f
        val style = state.shapeStyle()
        val box = ShapeItem.create(0, ShapeKind.RECTANGLE, 20f, 10f, 120f, 46f, style)
        val line = ShapeItem.create(0, ShapeKind.LINE, 150f, 40f, 300f, 16f, style)
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            nc.save()
            nc.translate((size.width - 320f * k) / 2f, 0f)
            nc.scale(k, k)
            box.draw(nc)
            line.draw(nc)
            nc.restore()
        }
    }
}

/** Pen settings, "Draw and hold": hold the pen still at the end of a stroke and it snaps to a shape. */
@Composable
fun DrawHoldSettings(state: ToolState, onChange: (ToolState) -> Unit) {
    Column(Modifier.width(360.dp)) {
        androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp))
        SwitchRow("Draw and hold", state.shapeSnap) { onChange(state.copy(shapeSnap = it)) }
        if (state.shapeSnap) {
            Text(
                "Hold the pen still at the end of a stroke: it becomes a neat shape. Keep holding and move to resize and turn it.",
                style = MaterialTheme.typography.bodySmall, color = Color.Gray,
            )
            SwitchRow("Snap to other shapes", state.shapeSnapOthers) { onChange(state.copy(shapeSnapOthers = it)) }
            SwitchRow("Fill color", state.holdFill) { onChange(state.copy(holdFill = it)) }
        }
        Text("PEN GESTURES", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
        SwitchRow("Scribble to erase", state.scribbleErase) { onChange(state.copy(scribbleErase = it)) }
        if (state.scribbleErase) {
            SwitchRow("Erase shapes & highlighter too", state.scribbleAll) { onChange(state.copy(scribbleAll = it)) }
            Text(
                "Scribble over handwriting with any pen or the pencil to erase it.",
                style = MaterialTheme.typography.bodySmall, color = Color.Gray,
            )
        }
        SwitchRow("Circle to lasso", state.circleLasso) { onChange(state.copy(circleLasso = it)) }
        Text(
            "Circle to lasso: draw a loop round something, then hold the pen on the loop.",
            style = MaterialTheme.typography.bodySmall, color = Color.Gray,
        )
    }
}

/** Shape tool settings kept between notes. */
object ShapePrefs {
    private const val FILE = "shapes"

    fun load(context: Context, s: ToolState): ToolState {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return s.copy(
            shapeKind = ShapeKind.entries.firstOrNull { it.name == p.getString("kind", null) } ?: s.shapeKind,
            shapeLine = LineStyle.entries.firstOrNull { it.name == p.getString("line", null) } ?: s.shapeLine,
            shapeRounded = p.getBoolean("rounded", s.shapeRounded),
            shapeArrowStart = ArrowHead.entries.firstOrNull { it.name == p.getString("as", null) } ?: s.shapeArrowStart,
            shapeArrowEnd = ArrowHead.entries.firstOrNull { it.name == p.getString("ae", null) } ?: s.shapeArrowEnd,
            shapeFill = p.getBoolean("fill", s.shapeFill),
            shapeFillAlpha = p.getFloat("alpha", s.shapeFillAlpha),
            shapeSnapOthers = p.getBoolean("snap", s.shapeSnapOthers),
            holdFill = p.getBoolean("hfill", s.holdFill),
            shapeSnap = p.getBoolean("hold", s.shapeSnap),
            scribbleErase = p.getBoolean("scribble", s.scribbleErase),
            scribbleAll = p.getBoolean("scribbleAll", s.scribbleAll),
            circleLasso = p.getBoolean("loop", s.circleLasso),
        )
    }

    fun changed(a: ToolState, b: ToolState) =
        a.shapeKind != b.shapeKind || a.shapeLine != b.shapeLine || a.shapeRounded != b.shapeRounded ||
            a.shapeArrowStart != b.shapeArrowStart || a.shapeArrowEnd != b.shapeArrowEnd ||
            a.shapeFill != b.shapeFill || a.shapeFillAlpha != b.shapeFillAlpha || a.shapeSnapOthers != b.shapeSnapOthers ||
            a.holdFill != b.holdFill || a.shapeSnap != b.shapeSnap ||
            a.scribbleErase != b.scribbleErase || a.circleLasso != b.circleLasso || a.scribbleAll != b.scribbleAll

    fun save(context: Context, s: ToolState) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("kind", s.shapeKind.name).putString("line", s.shapeLine.name).putBoolean("rounded", s.shapeRounded)
            .putString("as", s.shapeArrowStart.name).putString("ae", s.shapeArrowEnd.name)
            .putBoolean("fill", s.shapeFill).putFloat("alpha", s.shapeFillAlpha).putBoolean("snap", s.shapeSnapOthers)
            .putBoolean("hfill", s.holdFill).putBoolean("hold", s.shapeSnap)
            .putBoolean("scribble", s.scribbleErase).putBoolean("loop", s.circleLasso)
            .putBoolean("scribbleAll", s.scribbleAll).apply()
    }
}
