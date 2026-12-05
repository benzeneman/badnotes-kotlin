package com.badnotes.ink.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlin.math.roundToInt

/*
 * The paper / line colour swatch and the one-row slider shared by the New notebook / New
 * whiteboard studio and the editor's Change template sheet.
 */

/**
 * An Apple-style colour swatch: a [size] disc in its real colour with a hairline that shows on
 * light and dark colours alike; chosen, a clean 2 dp accent ring outside it with a small gap. The
 * slot is [size] + 10 dp so the ring is never clipped. [label] draws on the disc ("A" for
 * automatic). [onLongPress] gets the swatch's window bounds (to anchor a menu).
 */
@Composable
fun BnSwatch(
    color: Color,
    selected: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    label: String? = null,
    onLongPress: ((Rect) -> Unit)? = null,
) {
    val c = BnTheme.colors
    val ring by animateFloatAsState(if (selected) 1f else 0f, BnMotion.fast(), label = "swatchRing")
    val accent = c.accent
    val light = color.luminance() > 0.55f
    // light colours get a darker edge, dark ones a lighter edge: white, cream and near-blacks all show
    val edge = if (light) Color(0x2E000000) else Color(0x33FFFFFF)
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onLongPress)
    val bounds = remember { floatArrayOf(0f, 0f, 0f, 0f) }
    val diameter = size
    Box(
        modifier.size(size + 10.dp)
            .onGloballyPositioned { val b = it.boundsInWindow(); bounds[0] = b.left; bounds[1] = b.top; bounds[2] = b.right; bounds[3] = b.bottom }
            .pointerInput(onLongPress != null) {
                detectTapGestures(
                    onTap = { tap() },
                    onLongPress = if (onLongPress == null) null else { _: Offset -> hold?.invoke(Rect(bounds[0], bounds[1], bounds[2], bounds[3])) },
                )
            }
            .drawBehind {
                val r = diameter.toPx() / 2f
                val center = this.center
                drawCircle(color, r, center)
                drawCircle(edge, r - 0.5.dp.toPx(), center, style = Stroke(1.dp.toPx()))
                if (ring > 0f) {
                    val w = 2.dp.toPx()
                    drawCircle(accent.copy(alpha = accent.alpha * ring), r + 2.5.dp.toPx() + w / 2f, center, style = Stroke(w))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (label != null) Text(label, style = BnType.micro.copy(color = if (light) Color(0xFF3A3A3F) else Color.White, fontWeight = FontWeight.Bold))
    }
}

/**
 * A slider on one row: [label] at the left ([labelWidth]), the track in the middle (4 dp, filled
 * with the accent up to a round white thumb with a soft shadow) and the value at the right
 * ([valueText], "140%" by default). Drawn in one draw pass: dragging redraws, it doesn't relayout.
 */
@Composable
fun BnSliderRow(
    label: String,
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    labelWidth: Dp = 104.dp,
    valueText: (Float) -> String = { "${(it * 100).roundToInt()}%" },
    onChangeEnd: ((Float) -> Unit)? = null,
) {
    val c = BnTheme.colors
    val change by rememberUpdatedState(onChange)
    val end by rememberUpdatedState(onChangeEnd)
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val frac = (value.coerceIn(range.start, range.endInclusive) - range.start) / span
    val track = c.text.copy(alpha = 0.12f)
    val fill = c.accent
    Row(modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label, Modifier.width(labelWidth), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = BnType.body.copy(color = c.text2, fontWeight = FontWeight.Medium),
        )
        Box(
            Modifier.weight(1f).height(32.dp)
                .pointerInput(range) {
                    val knob = 11.dp.toPx()
                    fun at(x: Float): Float {
                        val t = ((x - knob) / (size.width - 2 * knob).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        return range.start + t * span
                    }
                    detectTapGestures { o -> val v = at(o.x); change(v); end?.invoke(v) }
                }
                .pointerInput(range) {
                    val knob = 11.dp.toPx()
                    fun at(x: Float): Float {
                        val t = ((x - knob) / (size.width - 2 * knob).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        return range.start + t * span
                    }
                    var last = value
                    detectHorizontalDragGestures(
                        onDragStart = { o -> last = at(o.x); change(last) },
                        onDragEnd = { end?.invoke(last) },
                        onDragCancel = { end?.invoke(last) },
                    ) { ch, _ -> ch.consume(); last = at(ch.position.x); change(last) }
                }
                .drawBehind {
                    val knob = 11.dp.toPx()
                    val th = 4.dp.toPx()
                    val x0 = knob
                    val x1 = (size.width - knob).coerceAtLeast(x0)
                    val cy = size.height / 2f
                    val x = x0 + (x1 - x0) * frac
                    drawRoundRect(track, Offset(x0, cy - th / 2f), Size(x1 - x0, th), CornerRadius(th / 2f))
                    if (x > x0) drawRoundRect(fill, Offset(x0, cy - th / 2f), Size(x - x0, th), CornerRadius(th / 2f))
                    // the thumb: a soft shadow under a white disc with a hairline
                    drawCircle(Color(0x14000000), knob + 1.5.dp.toPx(), Offset(x, cy + 1.dp.toPx()))
                    drawCircle(Color(0x1F000000), knob + 0.5.dp.toPx(), Offset(x, cy + 0.5.dp.toPx()))
                    drawCircle(Color.White, knob, Offset(x, cy))
                    drawCircle(Color(0x14000000), knob, Offset(x, cy), style = Stroke(0.5.dp.toPx()))
                },
        )
        Text(
            valueText(value), Modifier.width(52.dp), maxLines = 1, textAlign = TextAlign.End,
            style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Medium),
        )
    }
}
