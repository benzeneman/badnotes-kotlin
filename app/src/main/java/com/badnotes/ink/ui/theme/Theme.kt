package com.badnotes.ink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Ink = Color(0xFF1F2A44)
val Accent = Color(0xFF5B6CFF)
val Desk = Color(0xFFE9E7E2)

private val scheme = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Ink,
    background = Desk,
    surface = Color(0xFFFBFAF7),
    surfaceVariant = Color(0xFFF1EFEA),
    onSurface = Ink,
)

@Composable
fun BadNotesTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
