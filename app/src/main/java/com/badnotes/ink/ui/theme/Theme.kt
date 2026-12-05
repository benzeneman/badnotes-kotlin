package com.badnotes.ink.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Older names some screens still use; now BadNotes' colours.
val Ink = Color(0xFF1C1C1E)
val Accent = Color(0xFF2D3260)
val Desk = Color(0xFFF6F6F4)

private fun schemeOf(c: BnColors) = if (c.isDark) darkColorScheme(
    primary = c.accent, onPrimary = Color.White, secondary = c.accentStrong,
    background = c.desk, onBackground = c.text, surface = c.surface, onSurface = c.text,
    surfaceVariant = c.sunken, onSurfaceVariant = c.text2, outline = c.hairline, outlineVariant = c.divider,
    error = c.danger, secondaryContainer = c.accentTint, onSecondaryContainer = c.accentStrong,
    surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerLow = c.surface,
) else lightColorScheme(
    primary = c.accent, onPrimary = Color.White, secondary = c.accentStrong,
    background = c.desk, onBackground = c.text, surface = c.surface, onSurface = c.text,
    surfaceVariant = c.sunken, onSurfaceVariant = c.text2, outline = c.hairline, outlineVariant = c.divider,
    error = c.danger, secondaryContainer = c.accentTint, onSecondaryContainer = c.accentStrong,
    surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerLow = c.surface,
)

/** Material's text styles in Inter at BadNotes' sizes, for the screens not restyled yet. */
private val typography = Typography().let { t ->
    fun TextStyle.inter() = copy(fontFamily = InterFamily)
    Typography(
        displayLarge = t.displayLarge.inter(), displayMedium = t.displayMedium.inter(), displaySmall = t.displaySmall.inter(),
        headlineLarge = t.headlineLarge.inter(), headlineMedium = t.headlineMedium.inter(), headlineSmall = t.headlineSmall.inter(),
        titleLarge = BnType.display.copy(fontSize = 22.sp), titleMedium = BnType.title, titleSmall = BnType.section,
        bodyLarge = BnType.bodyLarge.copy(fontWeight = FontWeight.Normal), bodyMedium = BnType.body.copy(fontWeight = FontWeight.Normal),
        bodySmall = BnType.caption,
        labelLarge = BnType.body.copy(fontWeight = FontWeight.SemiBold), labelMedium = BnType.caption.copy(fontWeight = FontWeight.Medium),
        labelSmall = BnType.micro,
    )
}

/** BadNotes' theme: follows the system's light or dark (BadNotes' default). */
@Composable
fun BadNotesTheme(systemDark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val choice by com.badnotes.ink.data.AppPrefs.theme.collectAsState()
    val dark = when (choice) { com.badnotes.ink.data.AppPrefs.THEME_LIGHT -> false; com.badnotes.ink.data.AppPrefs.THEME_DARK -> true; else -> systemDark }
    val colors = if (dark) BnColors.Dark else BnColors.Light
    // read by every BnMotion duration from here on (a plain flag: animations pick it up when they next start)
    val reduce by com.badnotes.ink.data.AppPrefs.reduceMotion.collectAsState()
    BnMotion.reduced = reduce
    CompositionLocalProvider(LocalBnColors provides colors) {
        MaterialTheme(colorScheme = schemeOf(colors), typography = typography, content = content)
    }
}
