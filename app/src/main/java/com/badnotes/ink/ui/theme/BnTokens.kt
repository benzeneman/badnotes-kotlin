package com.badnotes.ink.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.badnotes.ink.R

/**
 * BadNotes' design tokens, taken from its code (badnotes_tokens.dart, badnotes_theme.dart).
 * Widgets read colours through [BnTheme.colors] so light and dark both work.
 */
@Immutable
data class BnColors(
    val desk: Color,
    val surface: Color,
    val sunken: Color,
    val sunkenSoft: Color,
    val previewBg: Color,
    val hairline: Color,
    val divider: Color,
    val rowHover: Color,
    val text: Color,
    val text2: Color,
    val muted: Color,
    val faint: Color,
    val handle: Color,
    val disabled: Color,
    val toggleOff: Color,
    val accent: Color,
    val accentStrong: Color,
    val accentTint: Color,
    val accentTintBorder: Color,
    val accentSoft: Color,
    val highlightText: Color,
    val danger: Color,
    val success: Color,
    val successTint: Color,
    val scrim: Color,
    val editorHeader: Color,
    val editorHeaderTab: Color,
    val folder: Color,
    val folderTab: Color,
    val pageShadow: Color,
    val isDark: Boolean,
) {
    companion object {
        val Light = BnColors(
            desk = Color(0xFFF6F6F4), surface = Color(0xFFFFFFFF), sunken = Color(0xFFEDEDEA),
            sunkenSoft = Color(0xFFF2F2EF), previewBg = Color(0xFFF6F6F4), hairline = Color(0xFFE7E6E1),
            divider = Color(0xFFEFEEEA), rowHover = Color(0xFFF4F4F1), text = Color(0xFF1C1C1E),
            text2 = Color(0xFF3A3A3F), muted = Color(0xFF6B6B70), faint = Color(0xFF8A8A90),
            handle = Color(0xFFA4A4AA), disabled = Color(0xFFB4B4B8), toggleOff = Color(0xFFE2E1DC),
            accent = Color(0xFF2D3260), accentStrong = Color(0xFF1E2247), accentTint = Color(0xFFEEF0F8),
            accentTintBorder = Color(0xFFDCE0F0), accentSoft = Color(0xFFFBE9B0), highlightText = Color(0xFF5C4100),
            danger = Color(0xFFD93A2B), success = Color(0xFF2A7660), successTint = Color(0xFFE2F3EC),
            scrim = Color(0x47141416), editorHeader = Color(0xFFFFFFFF), editorHeaderTab = Color(0xFFF2F2EF),
            folder = Color(0xFFE6DEFB), folderTab = Color(0xFFCFC2F5), pageShadow = Color(0x14000000),
            isDark = false,
        )
        val Dark = BnColors(
            desk = Color(0xFF111113), surface = Color(0xFF1C1C1F), sunken = Color(0xFF26262A),
            sunkenSoft = Color(0xFF232327), previewBg = Color(0xFF151517), hairline = Color(0xFF2E2E32),
            divider = Color(0xFF2A2A2E), rowHover = Color(0xFF26262A), text = Color(0xFFEDEDEF),
            text2 = Color(0xFFC7C7CC), muted = Color(0xFF8E8E93), faint = Color(0xFF6E6E74),
            handle = Color(0xFF5E5E64), disabled = Color(0xFF4A4A50), toggleOff = Color(0xFF3A3A3F),
            accent = Color(0xFF6572BD), accentStrong = Color(0xFFB8C0F0), accentTint = Color(0xFF23263A),
            accentTintBorder = Color(0xFF343958), accentSoft = Color(0xFF4A3E17), highlightText = Color(0xFFFFE08A),
            danger = Color(0xFFFF6B5E), success = Color(0xFF6FCFAE), successTint = Color(0xFF1B3A30),
            scrim = Color(0x80000000), editorHeader = Color(0xFF1C1C1F), editorHeaderTab = Color(0xFF26262A),
            // pastel folders are artwork: the same in dark mode
            folder = Color(0xFFE6DEFB), folderTab = Color(0xFFCFC2F5), pageShadow = Color(0x66000000),
            isDark = true,
        )
    }
}

/** Fixed artwork colours (covers, quick notes, default inks): the same in both themes. */
object BnArt {
    val lavender = Color(0xFFE8E1FB)
    val blush = Color(0xFFFBE3DA)
    val mint = Color(0xFFDCEFE9)
    val sand = Color(0xFFF7ECCF)
    val sky = Color(0xFFDCE8FB)
    val rose = Color(0xFFF8DDE6)
    val charcoal = Color(0xFF2B2B30)

    val noteButter = Color(0xFFFFF4CC)
    val notePeach = Color(0xFFFDE7E1)
    val noteSky = Color(0xFFE9F1FB)
    val noteLilac = Color(0xFFEEEAFC)
    val noteMint = Color(0xFFE2F3EC)

    val inkBlack = Color(0xFF1C1C1E)
    val inkBlue = Color(0xFF2B4ACB)
    val inkRed = Color(0xFFE03131)
    val inkGreen = Color(0xFF2F9E77)
}

/** A folder's shades: back panel and tab, front panel, icon ink. */
enum class BnFolderColor(val key: String, val back: Color, val front: Color, val ink: Color) {
    Lavender("lavender", Color(0xFFCFC2F5), Color(0xFFE6DEFB), Color(0xFF5A43B8)),
    Peach("peach", Color(0xFFF2C2B1), Color(0xFFFBE3DA), Color(0xFFA9502F)),
    Mint("mint", Color(0xFFB5DDD0), Color(0xFFDCEFE9), Color(0xFF2A7660)),
    Sand("sand", Color(0xFFEBD69F), Color(0xFFF7ECCF), Color(0xFF7E611A)),
    Sky("sky", Color(0xFFB9D3F2), Color(0xFFE3EDFB), Color(0xFF2B5C9E)),
    Rose("rose", Color(0xFFEFC1D0), Color(0xFFF8DDE6), Color(0xFF9E3E5E));

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key || (key == "lav" && it == Lavender) } ?: Lavender
    }
}

object BnRadius {
    val chip = 8.dp
    val control = 10.dp // inputs, buttons, segmented track
    val tool = 12.dp
    val card = 14.dp // cards, sub-bar
    val dock = 16.dp // editor tool dock
    val popover = 18.dp // popovers, sheets, dialogs
    val cover = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp)
}

/** Inter, as in BadNotes. */
val InterFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

object BnType {
    val display = TextStyle(fontFamily = InterFamily, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.8).sp, lineHeight = 1.15.em)
    val title = TextStyle(fontFamily = InterFamily, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val section = TextStyle(fontFamily = InterFamily, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontFamily = InterFamily, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    val bodyLarge = TextStyle(fontFamily = InterFamily, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    val caption = TextStyle(fontFamily = InterFamily, fontSize = 12.sp, fontWeight = FontWeight.Normal)
    val micro = TextStyle(fontFamily = InterFamily, fontSize = 11.sp, fontWeight = FontWeight.Medium)
}

/**
 * Motion: BadNotes' ease-out cubic, quicker than its 150/200 ms so nothing waits on an
 * animation. Only alpha, scale and position animate (cheap on the GPU).
 */
object BnMotion {
    /** Settings › Reduce motion: the chrome's fades and slides take no time (set by the theme). */
    @Volatile var reduced = false
    val FAST: Int get() = if (reduced) 0 else 100
    val NORMAL: Int get() = if (reduced) 0 else 130
    val Ease = CubicBezierEasing(0.33f, 1f, 0.68f, 1f) // easeOutCubic
    const val POPOVER_START_SCALE = 0.96f
    fun <T> fast(): FiniteAnimationSpec<T> = tween(FAST, easing = Ease)
    fun <T> normal(): FiniteAnimationSpec<T> = tween(NORMAL, easing = Ease)
}

object BnSpace {
    val marginLandscape = 40.dp
    val marginPortrait = 28.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

internal val LocalBnColors = staticCompositionLocalOf { BnColors.Light }

object BnTheme {
    val colors: BnColors
        @Composable @ReadOnlyComposable get() = LocalBnColors.current
}
