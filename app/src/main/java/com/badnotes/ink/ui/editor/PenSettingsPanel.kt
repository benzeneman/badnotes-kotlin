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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import com.badnotes.ink.model.ToolState
import kotlin.math.roundToInt
import kotlin.math.sin

/** Pens that have a settings panel (tap the selected pen again to open it). */
val PEN_TOOLS = setOf(Tool.FOUNTAIN, Tool.BALL, Tool.BRUSH, Tool.CALLIGRAPHY, Tool.PENCIL, Tool.HIGHLIGHTER)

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

@Composable
fun SwitchRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) =
    com.badnotes.ink.ui.components.BnToggleRow(label, checked, onChecked)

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

/** Each tool's three bar sizes, the chosen one, each slot's line style and the level lock. */
object SizePrefs {
    private const val FILE = "sizes"

    private fun floats(s: String?) = s?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }.orEmpty()

    fun load(context: android.content.Context, s: ToolState): ToolState {
        val p = context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE)
        val slots = HashMap<Tool, List<Float>>()
        val index = HashMap<Tool, Int>()
        val lines = HashMap<Tool, List<Int>>()
        for (t in Tool.entries) {
            floats(p.getString("slots_${t.name}", null)).takeIf { it.size == 3 }?.let { slots[t] = it.map { v -> com.badnotes.ink.model.SizePresets.clamp(t, v) } }
            if (p.contains("index_${t.name}")) index[t] = p.getInt("index_${t.name}", 1).coerceIn(0, 2)
            floats(p.getString("lines_${t.name}", null)).map { it.toInt() }.takeIf { it.size == 3 }?.let { lines[t] = it }
        }
        val fmt = p.getString("textfmt", null)?.let { runCatching { com.badnotes.ink.model.TextFormat.fromJson(org.json.JSONObject(it)) }.getOrNull() }
        val loaded = s.copy(
            sizeSlots = slots, slotIndex = index, slotLines = lines, highlightLevel = p.getBoolean("level", false),
            pinText = p.getBoolean("pintext", false),
            textFormat = fmt ?: s.textFormat,
        )
        val sizes = s.sizes.toMutableMap()
        for (t in Tool.entries) sizes[t] = loaded.slotsOf(t)[loaded.slotIndexOf(t)]
        return loaded.copy(sizes = sizes)
    }

    fun changed(a: ToolState, b: ToolState) =
        a.sizeSlots != b.sizeSlots || a.slotIndex != b.slotIndex || a.slotLines != b.slotLines || a.highlightLevel != b.highlightLevel ||
            a.textFormat != b.textFormat || a.pinText != b.pinText

    fun save(context: android.content.Context, s: ToolState) {
        val e = context.getSharedPreferences(FILE, android.content.Context.MODE_PRIVATE).edit()
        for ((t, v) in s.sizeSlots) e.putString("slots_${t.name}", v.joinToString(","))
        for ((t, v) in s.slotIndex) e.putInt("index_${t.name}", v)
        for ((t, v) in s.slotLines) e.putString("lines_${t.name}", v.joinToString(","))
        e.putBoolean("level", s.highlightLevel)
        e.putBoolean("pintext", s.pinText)
        e.putString("textfmt", s.textFormat.toJson().toString())
        e.apply()
    }
}
