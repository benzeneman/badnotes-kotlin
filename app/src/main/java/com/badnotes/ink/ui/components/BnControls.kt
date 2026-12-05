package com.badnotes.ink.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlin.math.roundToInt

/** One choice of a [BnSegmented]. */
class BnSegment<T>(val value: T, val label: String, val icon: ImageVector? = null)

/** BadNotes' segmented control: a sunken track; the chosen segment a white chip that slides. */
@Composable
fun <T> BnSegmented(
    segments: List<BnSegment<T>>,
    selected: T,
    onChanged: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 30.dp,
) {
    val c = BnTheme.colors
    val chosen = segments.indexOfFirst { it.value == selected }
    val n = segments.size
    val at by animateFloatAsState(chosen.coerceAtLeast(0).toFloat(), BnMotion.normal(), label = "segment")
    BoxWithConstraints(
        modifier.background(c.sunken, RoundedCornerShape(BnRadius.control)).padding(3.dp),
    ) {
        val w = maxWidth / n
        if (chosen >= 0) Box(
            Modifier.width(w).height(height)
                .graphicsLayer { translationX = at * w.toPx() }
                .shadow(1.dp, RoundedCornerShape(BnRadius.chip), clip = false)
                .background(c.surface, RoundedCornerShape(BnRadius.chip)),
        )
        Row(Modifier.fillMaxWidth()) {
            for (s in segments) {
                val on = s.value == selected
                val fg by animateColorAsState(if (on) c.text else c.text2, BnMotion.normal(), label = "segmentText")
                Row(
                    Modifier.weight(1f).height(height)
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onChanged(s.value) }
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    s.icon?.let { Icon(it, null, Modifier.size(15.dp), tint = fg) }
                    if (s.icon != null && s.label.isNotEmpty()) Spacer(Modifier.width(6.dp))
                    if (s.label.isNotEmpty()) Text(
                        s.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = BnType.caption.copy(fontWeight = FontWeight.SemiBold, color = fg),
                    )
                }
            }
        }
    }
}

/** BadNotes' toggle: 40×24, accent when on, a white knob that slides. */
@Composable
fun BnToggle(value: Boolean, onChanged: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    val enabled = onChanged != null
    val track by animateColorAsState(if (value) c.accent else c.toggleOff, BnMotion.fast(), label = "toggle")
    val knob by animateFloatAsState(if (value) 1f else 0f, BnMotion.fast(), label = "knob")
    Box(
        modifier.size(40.dp, 24.dp).alpha(if (enabled) 1f else 0.5f).clip(CircleShape).background(track)
            .clickable(remember { MutableInteractionSource() }, null, enabled = enabled, role = Role.Switch) { onChanged?.invoke(!value) }
            .padding(2.dp),
    ) {
        Box(
            Modifier.offset { IntOffset((knob * 16.dp.toPx()).roundToInt(), 0) }
                .size(20.dp).shadow(1.5.dp, CircleShape).background(Color.White, CircleShape),
        )
    }
}

/** A label (with an optional description and icon) and a [BnToggle]; the whole row toggles. */
@Composable
fun BnToggleRow(
    label: String,
    value: Boolean,
    onChanged: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    description: String? = null,
    icon: ImageVector? = null,
) {
    val c = BnTheme.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 42.dp)
            .clickable(remember { MutableInteractionSource() }, null, enabled = onChanged != null) { onChanged?.invoke(!value) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(16.dp), tint = c.text2)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, style = BnType.body.copy(color = c.text))
            if (description != null) Text(
                description, Modifier.padding(top = 2.dp, bottom = 4.dp),
                style = BnType.caption.copy(color = c.muted, lineHeight = BnType.caption.fontSize * 1.45f),
            )
        }
        Spacer(Modifier.width(12.dp))
        BnToggle(value, onChanged)
    }
}

/**
 * BadNotes' slider: a 4 dp hairline track filled with accent and a 20 dp white knob; an
 * optional label row above (label left, value right). Drawn here, no Material machinery.
 */
@Composable
fun BnSlider(
    value: Float,
    onChanged: ((Float) -> Unit)?,
    modifier: Modifier = Modifier,
    label: String? = null,
    valueLabel: String? = null,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onChangeEnd: ((Float) -> Unit)? = null,
) {
    val c = BnTheme.colors
    val change by rememberUpdatedState(onChanged)
    val end by rememberUpdatedState(onChangeEnd)
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val f = ((value.coerceIn(range) - range.start) / span)
    Column(modifier) {
        if (label != null || valueLabel != null) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            val st = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.Medium)
            Text(label.orEmpty(), Modifier.weight(1f), style = st)
            if (valueLabel != null) Text(valueLabel, style = st)
        }
        val widthPx = remember { floatArrayOf(1f) }
        fun valueAt(x: Float): Float {
            var t = (x / widthPx[0]).coerceIn(0f, 1f)
            if (steps > 0) t = (t * (steps + 1)).roundToInt() / (steps + 1).toFloat()
            return range.start + t * span
        }
        Box(
            Modifier.fillMaxWidth().height(22.dp).padding(horizontal = 10.dp)
                .onSizeChanged { widthPx[0] = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(onChanged != null, range, steps) {
                    if (change == null) return@pointerInput
                    detectTapGestures { o -> val v = valueAt(o.x); change?.invoke(v); end?.invoke(v) }
                }
                .pointerInput(onChanged != null, range, steps) {
                    if (change == null) return@pointerInput
                    var last = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { o -> last = valueAt(o.x); change?.invoke(last) },
                        onDragEnd = { end?.invoke(last) },
                        onDragCancel = { end?.invoke(last) },
                    ) { ch, _ -> ch.consume(); last = valueAt(ch.position.x); change?.invoke(last) }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(4.dp).background(c.hairline, CircleShape))
            Box(Modifier.fillMaxWidth(f).height(4.dp).background(c.accent, CircleShape))
            Box(
                Modifier.fillMaxWidth().fillMaxHeight(),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    Modifier.offset { IntOffset((f * widthPx[0] - 10.dp.toPx()).roundToInt(), 0) }
                        .size(20.dp).shadow(2.dp, CircleShape).background(Color.White, CircleShape),
                )
            }
        }
    }
}

/** BadNotes' chip: h30 r8 hairline; selected = accent tint with strong accent text. */
@Composable
fun BnChip(
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    onTap: (() -> Unit)? = null,
) {
    val c = BnTheme.colors
    val fg by animateColorAsState(if (selected) c.accentStrong else c.text2, BnMotion.fast(), label = "chipFg")
    val bg by animateColorAsState(if (selected) c.accentTint else c.surface, BnMotion.fast(), label = "chipBg")
    val line by animateColorAsState(if (selected) c.accentTintBorder else c.hairline, BnMotion.fast(), label = "chipLine")
    val shape = RoundedCornerShape(BnRadius.chip)
    Row(
        modifier.height(30.dp).clip(shape).background(bg).border(1.dp, line, shape)
            .clickable(enabled = onTap != null, role = Role.Button) { onTap?.invoke() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(6.dp)) }
        if (icon != null) { Icon(icon, null, Modifier.size(14.dp), tint = fg); Spacer(Modifier.width(6.dp)) }
        Text(label, style = BnType.caption.copy(color = fg, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium))
    }
}

enum class BnButtonKind { Primary, Secondary, Destructive, Quiet }

/** BadNotes' button: h40 r10; primary accent with white text, secondary white with a hairline. */
@Composable
fun BnButton(
    label: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    kind: BnButtonKind = BnButtonKind.Secondary,
    icon: ImageVector? = null,
    expand: Boolean = false,
    height: Dp = 40.dp,
    radius: Dp = BnRadius.control,
) {
    val c = BnTheme.colors
    val (bg, fg, line) = when (kind) {
        BnButtonKind.Primary -> Triple(c.accent, Color.White, c.accent)
        BnButtonKind.Secondary -> Triple(c.surface, c.text, c.hairline)
        BnButtonKind.Destructive -> Triple(c.surface, c.danger, c.hairline)
        BnButtonKind.Quiet -> Triple(Color.Transparent, c.text2, Color.Transparent)
    }
    val shape = RoundedCornerShape(radius)
    Row(
        modifier.then(if (expand) Modifier.fillMaxWidth() else Modifier).height(height)
            .alpha(if (onClick != null) 1f else 0.45f)
            .clip(shape).background(bg).border(1.dp, line, shape)
            .clickable(enabled = onClick != null, role = Role.Button) { onClick?.invoke() }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(16.dp), tint = fg); Spacer(Modifier.width(8.dp)) }
        Text(
            label, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = BnType.body.copy(color = fg, fontWeight = if (kind == BnButtonKind.Primary) FontWeight.SemiBold else FontWeight.Medium),
        )
    }
}

/** BadNotes' icon button: a 38 dp square, r10; selected = accent tint. */
@Composable
fun BnIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 20.dp,
    radius: Dp = BnRadius.control,
    selected: Boolean = false,
    tint: Color? = null,
) {
    val c = BnTheme.colors
    // one colour for pressed and chosen, faded once: a ripple on top of the chosen tint fading out
    // flashed twice when a tap closed what the button had opened
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val bg by animateColorAsState(
        when {
            selected -> c.accentTint
            pressed -> c.sunkenSoft
            else -> c.sunkenSoft.copy(alpha = 0f)
        },
        BnMotion.fast(), label = "iconBtn",
    )
    val shape = RoundedCornerShape(radius)
    Box(
        modifier.size(size).clip(shape).background(bg)
            .clickable(source, null, enabled = onClick != null, role = Role.Button) { onClick?.invoke() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription, Modifier.size(iconSize),
            tint = when {
                onClick == null -> c.disabled
                tint != null -> tint
                selected -> c.accent
                else -> c.text2
            },
        )
    }
}
