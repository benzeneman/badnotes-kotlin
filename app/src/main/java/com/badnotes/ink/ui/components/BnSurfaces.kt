package com.badnotes.ink.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType

/*
 * Shadows: BadNotes keeps them tight because wide blurred shadows cost every frame. Here they
 * are the platform's elevation shadows (drawn by the render thread, cached), with BadNotes'
 * light alphas.
 */
private val ShadowCard = Color(0x14000000)
private val ShadowPopover = Color(0x2E000000)

/** A white card with a hairline and a faint shadow (radius 14). */
@Composable
fun BnCard(
    modifier: Modifier = Modifier,
    radius: Dp = BnRadius.card,
    color: Color? = null,
    padding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(radius)
    Column(
        modifier.shadow(1.dp, shape, ambientColor = ShadowCard, spotColor = ShadowCard)
            .background(color ?: c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)
            .padding(padding),
        content = content,
    )
}

/** The popover card: radius 18, hairline, the popover shadow; 16 dp padding by default. */
@Composable
fun BnPopoverCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(16.dp),
    elevation: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(BnRadius.popover)
    Column(
        modifier.shadow(elevation, shape, ambientColor = ShadowPopover, spotColor = ShadowPopover)
            .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)
            .padding(padding),
        content = content,
    )
}

/** A popover's title (15/600) with an optional caption, back chevron and trailing part. */
@Composable
fun BnPopoverHeader(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    onBack: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = BnTheme.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            BnIconButton(Lucide.ChevronLeft, "Back", onBack, size = 28.dp, iconSize = 20.dp)
            Spacer(Modifier.width(4.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = BnType.section.copy(color = c.text, letterSpacing = (-0.1).sp))
            if (caption != null) Text(caption, Modifier.padding(top = 2.dp), style = BnType.caption.copy(color = c.muted))
        }
        trailing?.invoke()
    }
}

/** The well a panel shows its preview in. */
@Composable
fun BnPreviewWell(modifier: Modifier = Modifier, height: Dp = 80.dp, content: @Composable () -> Unit) {
    Box(
        modifier.fillMaxWidth().height(height).background(BnTheme.colors.previewBg, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** A 1 dp divider line between rows. */
@Composable
fun BnDivider(modifier: Modifier = Modifier, indent: Dp = 0.dp, vertical: Dp = 10.dp) {
    Box(modifier.padding(start = indent, top = vertical, bottom = vertical).fillMaxWidth().height(1.dp).background(BnTheme.colors.divider))
}

/** The short line between groups of a bar. */
@Composable
fun BnBarDivider(modifier: Modifier = Modifier, length: Dp = 18.dp, vertical: Boolean = false) {
    val color = BnTheme.colors.hairline
    if (vertical) Box(modifier.padding(vertical = 6.dp).size(length, 1.dp).background(color))
    else Box(modifier.padding(horizontal = 6.dp).size(1.dp, length).background(color))
}

/** A menu row: h40, r10, icon 16, label, optional trailing text or part. */
@Composable
fun BnMenuRow(
    label: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    trailingText: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    destructive: Boolean = false,
    selected: Boolean = false,
) {
    val c = BnTheme.colors
    val fg = when {
        destructive -> c.danger
        selected -> c.accentStrong
        onClick == null -> c.disabled
        else -> c.text
    }
    val iconColor = when {
        destructive -> c.danger
        selected -> c.accent
        else -> c.text2
    }
    val shape = RoundedCornerShape(BnRadius.control)
    Row(
        modifier.fillMaxWidth().height(40.dp).clip(shape)
            .background(if (selected) c.accentTint else Color.Transparent)
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(12.dp)) }
        if (icon != null) { Icon(icon, null, Modifier.size(16.dp), tint = iconColor); Spacer(Modifier.width(12.dp)) }
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = fg))
        if (trailingText != null) Text(trailingText, style = BnType.caption.copy(color = c.muted))
        trailing?.invoke()
    }
}

/** A list row inside a card: title 13/600, optional caption, divider under it. */
@Composable
fun BnListRow(
    title: String,
    modifier: Modifier = Modifier,
    caption: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    height: Dp = 64.dp,
    divider: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    val c = BnTheme.colors
    val line = c.divider
    Row(
        modifier.fillMaxWidth().height(height)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .then(
                if (divider) Modifier.drawBehind {
                    drawLine(line, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
                } else Modifier,
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
            if (caption != null) Text(
                caption, Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = BnType.caption.copy(color = c.muted),
            )
        }
        trailing?.invoke()
    }
}

/** A section's title (15/600) with an optional link ("See all") at the right. */
@Composable
fun BnSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = BnTheme.colors
    Row(modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = BnType.section.copy(color = c.text))
        if (action != null) Text(
            action, Modifier.clickable(enabled = onAction != null) { onAction?.invoke() },
            style = BnType.caption.copy(color = c.accent, fontWeight = FontWeight.Medium),
        )
        trailing?.invoke()
    }
}

/**
 * The icon at the head of a dialog or sheet: an 18 dp Lucide icon on a 36 dp soft-accent rounded
 * square (red-tinted when [destructive]).
 */
@Composable
fun BnIconBadge(icon: ImageVector, modifier: Modifier = Modifier, destructive: Boolean = false, size: Dp = 36.dp) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(size * 0.31f)
    Box(
        modifier.size(size).background(if (destructive) c.danger.copy(alpha = 0.12f) else c.accentTint, shape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(size / 2), tint = if (destructive) c.danger else c.accentStrong) }
}
