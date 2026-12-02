package com.badnotes.ink.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import com.badnotes.ink.ui.components.BnM3DropdownMenu as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The Zoom Window's bar, on top of its panel: ◀ ▶ (along the line), ↵ (next line), zoom − % +,
 * Auto-advance, and ✕.
 */
@Composable
fun ZoomBar(
    percent: Int,
    autoAdvance: Boolean,
    onLeft: () -> Unit,
    onRight: () -> Unit,
    onNextLine: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onAutoAdvance: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // BadNotes: the sunken grey, raised 12
    Surface(modifier, color = com.badnotes.ink.ui.theme.BnTheme.colors.sunken, shadowElevation = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onLeft) { Icon(Icons.Filled.ChevronLeft, "Move left") }
            IconButton(onClick = onRight) { Icon(Icons.Filled.ChevronRight, "Move right") }
            IconButton(onClick = onNextLine) { Icon(Icons.AutoMirrored.Filled.KeyboardReturn, "Next line") }
            FilterChip(autoAdvance, onClick = { onAutoAdvance(!autoAdvance) }, label = { Text("Auto-advance") }, modifier = Modifier.padding(start = 4.dp))
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onZoomOut) { Icon(Icons.Filled.Remove, "Zoom out") }
            Text("$percent%", style = MaterialTheme.typography.labelLarge)
            IconButton(onClick = onZoomIn) { Icon(Icons.Filled.Add, "Zoom in") }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
        }
    }
}

/** The ruler tapped twice: Set angle, Center on screen, units, Hide. */
@Composable
fun RulerMenu(
    at: Offset,
    inches: Boolean,
    onAngle: () -> Unit,
    onCenter: () -> Unit,
    onHide: () -> Unit,
    onUnits: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            DropdownMenuItem(text = { Text("Set angle…") }, onClick = onAngle)
            DropdownMenuItem(text = { Text("Center on screen") }, onClick = onCenter)
            DropdownMenuItem(text = { Text(if (inches) "Measure in cm" else "Measure in inches") }, onClick = onUnits)
            DropdownMenuItem(text = { Text("Hide ruler") }, onClick = onHide)
        }
    }
}
