package com.badnotes.ink.ui.components

import androidx.compose.ui.geometry.Size

import androidx.compose.ui.geometry.CornerRadius

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType

/*
 * The editor's tool dock and sub-bar pieces, from BadNotes' bn_docks.dart, bn_icons.dart and
 * bn_tool_panels.dart. Colours cross-fade (BadNotes' 150 ms selection fade, quicker here);
 * nothing animates its shadow or size while a pen is writing.
 */

/** The editor tools' own 24×24 line drawings (BadNotes `BnToolIcons`). */
object BnToolIcons {
    const val lasso = "M12 4.5c4.4 0 8 2.7 8 6s-3.6 6-8 6c-1.4 0-2.7-.3-3.8-.8M4 10.5c0-3 3.6-6 8-6M5.6 16.4L4 20l3.8-1"
    const val fountain = "M14.5 3.5l6 6-9.5 9.5H5v-6zM5 19l4.2-4.2M9.2 13.5a1.3 1.3 0 1 0 2.6 0a1.3 1.3 0 1 0-2.6 0"
    const val ballpoint = "M17 3.5l3.5 3.5L8 19.5 3.5 20.5 4.5 16zM14.5 6l3.5 3.5"
    const val brush = "M19.5 3.5c.9.9.4 2.8-1.6 4.8L12.5 13.7l-2.2-2.2 5.4-5.4c2-2 3.9-2.5 3.8-2.6zM10.3 11.5l2.2 2.2c-.4 3.6-3 6-6.8 6 0-3.8 1.9-6.9 4.6-8.2"
    const val calligraphy = "M15 3l6 6-8 8-6 1 1-6zM7 18l-3 3M11.5 10.5l2 2"
    const val highlighter = "M14 4l6 6-7.5 7.5h-6v-6zM6.5 17.5L4 20h6"
    const val pencil = "M16 4l4 4L8 20H4v-4zM4 16l4 4M13.5 6.5l4 4"
    const val drawShapes = "M3 14c2.2-6 4.6 6 7 0M13.5 6.5l7 1.2-1.4 8.6-7-1.2z"
    const val tape = "M3 9.5l17-3 1 5.5-17 3zM9 8.5l1 5.5M15 7.4l1 5.5"
    const val shapes = "M3.5 10h10v10h-10zM20.5 8.5a5 5 0 1 1-10 0a5 5 0 1 1 10 0"
    const val eraser = "M8.5 19.5L3.5 14.5 13.5 4.5l6 6-9 9zM8.5 9.5l6 6M8.5 19.5H20"
    /** A ring; the dock puts a red dot in it. */
    const val laser = "M5 12a7 7 0 1 0 14 0a7 7 0 1 0-14 0"
    const val logo = "M5 19l3.5-1L19 7.5 16.5 5 6 15.5z"
    /** Two pages side by side (BadNotes uses Material's two_pager here). */
    const val twoPages = "M3.5 5h7.5v14H3.5zM13 5h7.5v14H13z"
}

/** The sub-bar's and panels' paths (BadNotes `BnToolPaths`). */
object BnToolPaths {
    const val fountain = "M12 3l5 8-5 7-5-7zM12 11v3M8 21h8"
    const val ball = "M17 3l4 4L8 20l-5 1 1-5zM14 6l4 4"
    const val brush = "M20 3c-4 3-8 7-10 10l2 2c3-2 7-6 10-10zM9 14c-3 0-5 2-5 6 3 0 6-2 6-5"
    const val calligraphy = "M5 19l4-12h6l4 12zM9 7l3-4 3 4M12 11v4"
    const val precision = "M4 20L16 8M14 4l1 2 2 1-2 1-1 2-1-2-2-1 2-1zM19 11l.5 1 1 .5-1 .5-.5 1-.5-1-1-.5 1-.5z"
    const val wholeStroke = "M4 16c3-8 6 4 9-4s5 2 7-2"
    const val laserLine = "M4 16c3-8 6 4 9-4s5 2 7-2"
    const val rectangleLasso = "M4 4h16v16H4z"
    const val tune = "M4 7h10M18 7h2M4 17h4M12 17h8M14 7a2 2 0 1 0 4 0a2 2 0 1 0-4 0M8 17a2 2 0 1 0 4 0a2 2 0 1 0-4 0"
    const val line = "M5 19L19 5"
    const val arrow = "M5 19L19 5M10 5h9v9"
    const val curve = "M5 19C5 11 10 6 18 6M14 3l4 3-4 3"
    const val elbow = "M5 19V9h12M13 5l4 4-4 4"
    const val rectangle = "M4 6h16v12H4z"
    const val rounded = "M8 6h8a4 4 0 0 1 4 4v4a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4v-4a4 4 0 0 1 4-4z"
    const val ellipse = "M12 4a8 8 0 1 0 0 16a8 8 0 1 0 0-16"
    const val triangle = "M12 4l9 16H3z"
    const val diamond = "M12 3l9 9-9 9-9-9z"
    const val pentagon = "M12 3l9 6.5-3.5 11h-11L3 9.5z"
    const val hexagon = "M7 4h10l5 8-5 8H7l-5-8z"
    const val star = "M12 4l2.5 5.2 5.5.8-4 3.9.9 5.6L12 16.9 7.1 19.5l.9-5.6-4-3.9 5.5-.8z"
    const val heart = "M12 20s-8-5-8-11a4.5 4.5 0 0 1 8-2.5A4.5 4.5 0 0 1 20 9c0 6-8 11-8 11z"
    const val pin = "M12 3a4 4 0 0 0-4 4c0 3 4 6 4 6s4-3 4-6a4 4 0 0 0-4-4zM12 13v8"
    const val photo = "M3 5h18v14H3zM8 10a1.5 1.5 0 1 0 0-.1M21 16l-5-5-9 8"
    const val camera = "M4 8h3l2-3h6l2 3h3v11H4zM8.5 13a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0"
    const val sticker = "M4 4h16v10l-6 6H4zM14 20v-6h6M9 10h.01M15 10h.01M9 14c1.5 1 3.5 1 5 0"
    const val stickyNote = "M4 4h16v11l-5 5H4zM15 20v-5h5"
    const val textBox = "M5 6V4h14v2M12 4v16M9 20h6"
    const val voice = "M9 4a3 3 0 0 1 6 0v7a3 3 0 0 1-6 0zM5 11a7 7 0 0 0 14 0M12 18v3"
}

private val pathCache = HashMap<String, Path>()

/** [d] parsed once for the whole app. */
fun bnPath(d: String): Path = pathCache.getOrPut(d) { PathParser().parsePathString(d).toPath() }

private val dashEffect = PathEffect.dashPathEffect(floatArrayOf(2.5f, 2.5f))

/** A line icon from 24×24 path data: round caps and joins, [stroke] on the 24 grid. */
@Composable
fun BnPathIcon(
    path: String,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    stroke: Float = 1.8f,
    dashed: Boolean = false,
) {
    Spacer(
        modifier.size(size).drawBehind {
            val k = this.size.minDimension / 24f
            val p = bnPath(path)
            val style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = if (dashed) dashEffect else null)
            scale(k, pivot = Offset.Zero) { drawPath(p, color, style = style) }
        },
    )
}

private val ShadowFloating = Color(0x24000000)

/** The dock's frame: surface at 97%, hairline, radius 16, the floating shadow; padding 5. */
fun Modifier.bnDockFrame(colors: com.badnotes.ink.ui.theme.BnColors, radius: Dp = BnRadius.dock): Modifier {
    val shape = RoundedCornerShape(radius)
    return shadow(6.dp, shape, ambientColor = ShadowFloating, spotColor = ShadowFloating)
        .background(colors.surface.copy(alpha = 0.97f), shape)
        .border(1.dp, colors.hairline, shape)
        .padding(5.dp)
}

/** The sub-bar's frame: opaque surface, hairline, radius 14; padding 5. */
fun Modifier.bnSubBarFrame(colors: com.badnotes.ink.ui.theme.BnColors): Modifier {
    val shape = RoundedCornerShape(BnRadius.card)
    return shadow(6.dp, shape, ambientColor = ShadowFloating, spotColor = ShadowFloating)
        .background(colors.surface, shape)
        .border(1.dp, colors.hairline, shape)
        .padding(5.dp)
}

/** Flex of a bar: a row, or a column on the side edges. */
@Composable
fun BnFlex(vertical: Boolean, modifier: Modifier = Modifier, spacing: Dp = 2.dp, content: @Composable () -> Unit) {
    if (vertical) Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing), horizontalAlignment = Alignment.CenterHorizontally) { content() }
    else Row(modifier, horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically) { content() }
}

/**
 * A dock tool (BadNotes `BnToolButton`): 42 dp, r12; chosen = tinted with an accent icon;
 * [filled] is the accent square (Insert). Pens show their ink under the icon ([inkColor]).
 */
@Composable
fun BnToolButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    path: String? = null,
    icon: ImageVector? = null,
    dashed: Boolean = false,
    selected: Boolean = false,
    filled: Boolean = false,
    size: Dp = 42.dp,
    inkColor: Color? = null,
    centerDot: Color? = null,
    enabled: Boolean = true,
) {
    val c = BnTheme.colors
    val bg by animateColorAsState(
        when {
            filled -> c.accent
            selected -> c.accentTint
            else -> c.accentTint.copy(alpha = 0f)
        },
        BnMotion.fast(), label = "toolBg",
    )
    val fg by animateColorAsState(
        when {
            filled -> Color.White
            selected -> c.accent
            else -> c.text2
        },
        BnMotion.fast(), label = "toolFg",
    )
    val shape = RoundedCornerShape(BnRadius.tool)
    Box(
        modifier.size(size).clip(shape).background(bg)
            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val iconSize = if (inkColor != null) 19.dp else 21.dp
        val glyphAlpha = if (enabled) 1f else 0.4f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                if (path != null) BnPathIcon(path, fg.copy(alpha = fg.alpha * glyphAlpha), size = iconSize, dashed = dashed)
                else if (icon != null) Icon(icon, null, Modifier.size(iconSize), tint = fg.copy(alpha = fg.alpha * glyphAlpha))
                if (centerDot != null) Box(Modifier.size(iconSize * 0.3f).background(centerDot, CircleShape))
            }
            if (inkColor != null) {
                Spacer(Modifier.height(3.dp))
                Box(
                    Modifier.size(16.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(inkColor)
                        .border(0.5.dp, c.hairline, RoundedCornerShape(2.dp)),
                )
            }
        }
    }
}

/** The six-dot handle to move the toolbar: 22×42 in a row, 42×22 in a column. */
@Composable
fun BnDragHandle(vertical: Boolean, modifier: Modifier = Modifier) {
    val color = BnTheme.colors.handle
    Spacer(
        modifier.size(if (vertical) 42.dp else 22.dp, if (vertical) 22.dp else 42.dp).drawBehind {
            val r = 1.4.dp.toPx()
            val a = 2.5.dp.toPx()
            val b = 5.dp.toPx()
            val cx = size.width / 2
            val cy = size.height / 2
            for (i in -1..1) for (j in listOf(-1, 1)) {
                val o = if (vertical) Offset(cx + i * b, cy + j * a) else Offset(cx + j * a, cy + i * b)
                drawCircle(color, r, o)
            }
        },
    )
}

/** The short line between a bar's groups, across the bar. */
@Composable
fun BnBarRule(vertical: Boolean, length: Dp = 18.dp) {
    val color = BnTheme.colors.hairline
    if (vertical) Box(Modifier.padding(vertical = 6.dp).size(length, 1.dp).background(color))
    else Box(Modifier.padding(horizontal = 6.dp).size(1.dp, length).background(color))
}

/** A sub-bar pill: h32, r9, optional path icon, label 12, optional chevron. */
@Composable
fun BnToolPill(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    path: String? = null,
    dashed: Boolean = false,
    selected: Boolean = true,
    chevron: Boolean = false,
    opensUp: Boolean = false,
    badge: Boolean = false,
) {
    val c = BnTheme.colors
    val bg by animateColorAsState(if (selected) c.accentTint else c.accentTint.copy(alpha = 0f), BnMotion.fast(), label = "pillBg")
    val fg by animateColorAsState(if (selected) c.accentStrong else c.text2, BnMotion.fast(), label = "pillFg")
    val shape = RoundedCornerShape(9.dp)
    Box {
        Row(
            modifier.height(32.dp).clip(shape).background(bg)
                .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (path != null) {
                BnPathIcon(path, fg, size = 18.dp, stroke = 2f, dashed = dashed)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                label, maxLines = 1,
                style = BnType.caption.copy(color = fg, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            )
            if (chevron) {
                Spacer(Modifier.width(6.dp))
                Icon(if (opensUp) Lucide.ChevronUp else Lucide.ChevronDown, null, Modifier.size(13.dp), tint = fg)
            }
        }
        if (badge) Box(
            Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 2.dp).size(8.dp)
                .background(Color(0xFFE8710A), CircleShape).border(1.5.dp, c.surface, CircleShape),
        )
    }
}

/**
 * A 30 dp sub-bar button: selected = sunken (or accent tint when [tinted]). Its content is a
 * path icon, or [content] (a size mark).
 */
@Composable
fun BnSubButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    path: String? = null,
    icon: ImageVector? = null,
    dashed: Boolean = false,
    selected: Boolean = false,
    tinted: Boolean = false,
    enabled: Boolean = true,
    iconSize: Dp = 19.dp,
    content: (@Composable (Color) -> Unit)? = null,
) {
    val c = BnTheme.colors
    val bg by animateColorAsState(
        when {
            !selected -> c.sunkenSoft.copy(alpha = 0f)
            tinted -> c.accentTint
            else -> c.sunkenSoft
        },
        BnMotion.fast(), label = "subBg",
    )
    val fg = when {
        !enabled -> c.disabled
        selected && tinted -> c.accentStrong
        else -> c.text2
    }
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.size(30.dp).clip(shape).background(bg)
            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        when {
            content != null -> content(fg)
            path != null -> BnPathIcon(path, fg, size = iconSize, stroke = 2f, dashed = dashed)
            icon != null -> Icon(icon, null, Modifier.size(iconSize), tint = fg)
        }
    }
}

/** How a size button draws its size. */
enum class BnSizeMark { Line, Bar, Dot, Ring }

/** A size button: a mark that grows with [t] (0 thinnest … 1 thickest). */
@Composable
fun BnToolSize(
    t: Float,
    mark: BnSizeMark,
    selected: Boolean,
    onClick: () -> Unit,
    label: String = "Size",
    color: Color? = null,
    /** A pen's line: 0 solid, 1 dashed, 2 dotted (the mark shows it). */
    line: Int = 0,
) {
    val c = BnTheme.colors
    val ink = color ?: c.text
    val k = t.coerceIn(0f, 1f)
    BnSubButton(label, onClick, selected = selected) {
        when (mark) {
            BnSizeMark.Line -> if (line == 0) Box(Modifier.size(14.dp, (2 + 4 * k).dp).background(ink, RoundedCornerShape(3.dp)))
            else Spacer(
                Modifier.size(16.dp, (2 + 4 * k).dp).drawBehind {
                    val h = size.height
                    if (line == 1) {
                        var x = 0f
                        while (x < size.width) { drawRoundRect(ink, Offset(x, 0f), Size(minOf(h * 2f, size.width - x), h), CornerRadius(h / 2)); x += h * 3.2f }
                    } else {
                        var x = h / 2
                        while (x < size.width) { drawCircle(ink, h / 2, Offset(x, h / 2)); x += h * 2f }
                    }
                },
            )
            BnSizeMark.Bar -> Box(Modifier.size(18.dp, (3 + 9 * k).dp).background(ink, RoundedCornerShape(3.dp)))
            BnSizeMark.Dot -> Box(Modifier.size((5 + 9 * k).dp).background(ink, CircleShape))
            BnSizeMark.Ring -> Box(Modifier.size((10 + 16 * k).dp.coerceAtMost(26.dp)).border(2.dp, ink, CircleShape))
        }
    }
}

/**
 * A colour of the sub-bar: a 22 dp swatch in a 30 dp slot; chosen = a 2 dp surface ring and a
 * 1.5 dp accent ring around it. A swatch close to the surface's colour gets a hairline.
 */
@Composable
fun BnColorDot(color: Color, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, label: String = "Color", diameter: Dp = 22.dp) {
    val c = BnTheme.colors
    val ring by animateDpAsState(if (selected) 1.5.dp else 0.dp, BnMotion.fast(), label = "dotRing")
    val faint = kotlin.math.abs(color.luminance() - c.surface.luminance()) < 0.12f
    Box(
        modifier.size(diameter + 8.dp).clip(CircleShape)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val accent = c.accent
        val surface = c.surface
        Spacer(
            Modifier.size(diameter + 8.dp).drawBehind {
                val r = diameter.toPx() / 2f
                val ringPx = ring.toPx()
                if (ringPx > 0f) {
                    drawCircle(accent, r + 2.dp.toPx() + ringPx)
                    drawCircle(surface, r + 2.dp.toPx())
                }
                drawCircle(color, r)
                if (faint) drawCircle(c.hairline, r - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
            },
        )
    }
}

/** The dashed "+" dot that adds a colour to the row. */
@Composable
fun BnAddColorDot(onClick: () -> Unit) {
    val c = BnTheme.colors
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f)) }
    Box(
        Modifier.size(30.dp).clip(CircleShape)
            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "More colors" },
        contentAlignment = Alignment.Center,
    ) {
        val stroke = c.disabled
        Spacer(Modifier.size(22.dp).drawBehind { drawCircle(stroke, size.minDimension / 2 - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx(), pathEffect = dash)) })
        Icon(Lucide.Plus, null, Modifier.size(13.6.dp), tint = c.text2)
    }
}
