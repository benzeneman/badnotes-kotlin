package com.badnotes.ink.ui.editor

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.badnotes.ink.model.ToolState
import com.badnotes.ink.render.LaserPointer

/** The laser pointer's settings, kept between notes. */
object LaserPrefs {
    private const val FILE = "laser"

    fun load(context: Context, s: ToolState): ToolState {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return s.copy(
            laserDot = p.getBoolean("dot", s.laserDot),
            laserColor = p.getInt("color", s.laserColor),
            laserGlow = p.getBoolean("glow", s.laserGlow),
            laserHoldMs = p.getLong("hold", s.laserHoldMs),
        )
    }

    fun save(context: Context, s: ToolState) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean("dot", s.laserDot).putInt("color", s.laserColor)
            .putBoolean("glow", s.laserGlow).putLong("hold", s.laserHoldMs).apply()
    }

    fun changed(a: ToolState, b: ToolState) =
        a.laserDot != b.laserDot || a.laserColor != b.laserColor || a.laserGlow != b.laserGlow || a.laserHoldMs != b.laserHoldMs
}

/** Laser settings (tap the laser again): line or dot, how long lines stay, glow. */
@Composable
fun LaserSettingsPanel(state: ToolState, onChange: (ToolState) -> Unit) {
    Column(Modifier.width(360.dp).padding(bottom = 6.dp)) {
        Text("Laser pointer", style = MaterialTheme.typography.titleSmall, modifier = Modifier.align(Alignment.CenterHorizontally))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("MODE", style = MaterialTheme.typography.labelMedium)
            FilterChip(!state.laserDot, onClick = { onChange(state.copy(laserDot = false)) }, label = { Text("Line") })
            FilterChip(state.laserDot, onClick = { onChange(state.copy(laserDot = true)) }, label = { Text("Dot") })
        }
        if (!state.laserDot) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("STAYS FOR", style = MaterialTheme.typography.labelMedium)
                for (ms in LaserPointer.holds) {
                    val label = if (ms < 1000) "%.1f s".format(ms / 1000f) else "${ms / 1000} s"
                    FilterChip(state.laserHoldMs == ms, onClick = { onChange(state.copy(laserHoldMs = ms)) }, label = { Text(label) })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("GLOW", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.weight(1f))
            Switch(state.laserGlow, onCheckedChange = { onChange(state.copy(laserGlow = it)) })
        }
    }
}
