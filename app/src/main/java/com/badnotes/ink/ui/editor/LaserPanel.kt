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

