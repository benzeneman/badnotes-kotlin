package com.badnotes.ink.ui.editor

import android.content.Context
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import androidx.ink.brush.InputToolType
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import com.badnotes.ink.engine.Brushes
import com.badnotes.ink.engine.PencilGrain
import com.badnotes.ink.model.PenSettings
import com.badnotes.ink.model.Tool
import kotlin.math.roundToInt
import kotlin.math.sin

/** Pens that have a settings panel (tap the selected pen again to open it). */
val PEN_TOOLS = setOf(Tool.FOUNTAIN, Tool.BALL, Tool.BRUSH, Tool.PENCIL, Tool.HIGHLIGHTER)

/** Settings of one pen, with a live sample line at the top. */
@Composable
fun PenSettingsPanel(tool: Tool, color: Int, size: Float, pen: PenSettings, onChange: (PenSettings) -> Unit) {
    Column(Modifier.width(360.dp).heightIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(bottom = 6.dp)) {
        Text(tool.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.align(Alignment.CenterHorizontally))
        PenPreview(tool, color, size, pen)
        when (tool) {
            Tool.FOUNTAIN -> {
                Setting("Tip sharpness", pen.sharpness, "Blunt", "Sharp") { onChange(pen.copy(sharpness = it)) }
                Setting("Pressure sensitivity", pen.pressure, "Off", "Max") { onChange(pen.copy(pressure = it)) }
                Setting("Tip flatness", pen.flatness, "Round", "Flat") { onChange(pen.copy(flatness = it)) }
                Setting("Speed thinning", pen.speedThin, "Off", "Strong") { onChange(pen.copy(speedThin = it)) }
                Setting("Pressure curve", pen.curve, "Soft", "Firm") { onChange(pen.copy(curve = it)) }
                Stabilization(pen, onChange)
            }
            Tool.BALL -> Stabilization(pen, onChange)
            Tool.BRUSH -> {
                Setting("Pressure sensitivity", pen.pressure, "Off", "Max") { onChange(pen.copy(pressure = it)) }
                Setting("Taper length", pen.taper, "None", "Long") { onChange(pen.copy(taper = it)) }
                Setting("Pressure curve", pen.curve, "Soft", "Firm") { onChange(pen.copy(curve = it)) }
                Stabilization(pen, onChange)
            }
            Tool.PENCIL -> {
                Setting("Pressure sensitivity", pen.pressure, "Off", "Max") { onChange(pen.copy(pressure = it)) }
                Setting("Graphite", pen.shade, "Light", "Dark") { onChange(pen.copy(shade = it)) }
                Setting("Pressure curve", pen.curve, "Soft", "Firm") { onChange(pen.copy(curve = it)) }
            }
            Tool.HIGHLIGHTER -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("TIP SHAPE", style = MaterialTheme.typography.labelMedium)
                    FilterChip(selected = !pen.chisel, onClick = { onChange(pen.copy(chisel = false)) }, label = { Text("Round") })
                    FilterChip(selected = pen.chisel, onClick = { onChange(pen.copy(chisel = true)) }, label = { Text("Chisel") })
                }
                Stabilization(pen, onChange)
            }
            else -> Unit
        }
    }
}

@Composable
private fun Stabilization(pen: PenSettings, onChange: (PenSettings) -> Unit) =
    Setting("Stroke stabilization", pen.stabilization, null, null) { onChange(pen.copy(stabilization = it)) }

/** One slider; the value shows as the end's name near either end, else as a percentage. */
@Composable
private fun Setting(label: String, value: Float, low: String?, high: String?, onValue: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label.uppercase(), style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            val text = when {
                low != null && value <= 0.02f -> low
                high != null && value >= 0.98f -> high
                else -> "${(value * 100).roundToInt()}%"
            }
            Text(text, style = MaterialTheme.typography.labelMedium, color = Color.Gray)
        }
        Slider(value = value, onValueChange = onValue, valueRange = 0f..1f, modifier = Modifier.height(32.dp))
    }
}

/** An S-shaped sample stroke with rising and falling pressure, drawn with the pen as set. */
@Composable
private fun PenPreview(tool: Tool, color: Int, size: Float, pen: PenSettings) {
    val renderer = remember { CanvasStrokeRenderer.create(PencilGrain) }
    val stroke = remember(tool, color, size, pen) {
        val batch = MutableStrokeInputBatch()
        val n = 60
        for (i in 0..n) {
            val f = i / n.toFloat()
            val x = 10f + f * 180f
            val y = 30f - 14f * sin(f * 2f * Math.PI.toFloat())
            val pressure = 0.25f + 0.7f * sin(f * Math.PI.toFloat())
            batch.add(InputToolType.STYLUS, x, y, (f * 700).toLong(), Brushes.STROKE_UNIT_CM, pressure)
        }
        Stroke(Brushes.create(tool, color, size, pen = pen), batch)
    }
    Canvas(Modifier.fillMaxWidth().height(64.dp)) {
        // Fit the 200 x 60 sample box (page units) into the preview.
        val k = minOf(this.size.width / 200f, this.size.height / 60f)
        val m = Matrix().apply {
            setScale(k, k)
            postTranslate((this@Canvas.size.width - 200f * k) / 2f, 0f)
        }
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            nc.save()
            nc.concat(m)
            renderer.draw(nc, stroke, m)
            nc.restore()
        }
    }
}

/** Pen settings kept between notes and app starts. */
object PenPrefs {
    private const val FILE = "pens"

    fun load(context: Context): Map<Tool, PenSettings> {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return (PEN_TOOLS + Tool.TAPE).mapNotNull { t ->
            val v = prefs.getString(t.name, null) ?: return@mapNotNull null
            runCatching { t to PenSettings.fromFloats(v.split(',').map { it.toFloat() }.toFloatArray()) }.getOrNull()
        }.toMap()
    }

    fun save(context: Context, pens: Map<Tool, PenSettings>) {
        val e = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        for ((t, p) in pens) e.putString(t.name, p.toFloats().joinToString(","))
        e.apply()
    }
}

/** Eraser settings (tap the selected eraser again): erase only some kinds of ink, and more. */
@Composable
fun EraserSettingsPanel(
    state: com.badnotes.ink.model.ToolState,
    onChange: (com.badnotes.ink.model.ToolState) -> Unit,
    onClearPage: () -> Unit,
) {
    Column(Modifier.width(360.dp).padding(bottom = 6.dp)) {
        val all = state.erasePen && state.erasePencil && state.eraseHighlighter && state.eraseTape
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Erase only", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            androidx.compose.material3.TextButton(onClick = {
                val v = !all
                onChange(state.copy(erasePen = v, erasePencil = v, eraseHighlighter = v, eraseTape = v))
            }) { Text(if (all) "Deselect all" else "Select all") }
        }
        SwitchRow("Pen", state.erasePen) { onChange(state.copy(erasePen = it)) }
        SwitchRow("Pencil", state.erasePencil) { onChange(state.copy(erasePencil = it)) }
        SwitchRow("Highlighter", state.eraseHighlighter) { onChange(state.copy(eraseHighlighter = it)) }
        SwitchRow("Tape", state.eraseTape) { onChange(state.copy(eraseTape = it)) }
        androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp))
        SwitchRow("Back to last tool after erasing", state.eraserBack) { onChange(state.copy(eraserBack = it)) }
        androidx.compose.material3.TextButton(onClick = onClearPage) {
            Text("Clear page", color = Color(0xFFD93025))
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(44.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.weight(1f))
        androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChecked)
    }
}

/** Eraser settings kept between notes. */
object EraserPrefs {
    private const val FILE = "eraser"

    fun load(context: Context, s: com.badnotes.ink.model.ToolState): com.badnotes.ink.model.ToolState {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return s.copy(
            erasePen = p.getBoolean("pen", true), erasePencil = p.getBoolean("pencil", true),
            eraseHighlighter = p.getBoolean("highlighter", true), eraseTape = p.getBoolean("tape", true),
            eraserBack = p.getBoolean("back", false),
        )
    }

    fun save(context: Context, s: com.badnotes.ink.model.ToolState) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("pen", s.erasePen).putBoolean("pencil", s.erasePencil)
            .putBoolean("highlighter", s.eraseHighlighter).putBoolean("tape", s.eraseTape)
            .putBoolean("back", s.eraserBack).apply()
    }
}
