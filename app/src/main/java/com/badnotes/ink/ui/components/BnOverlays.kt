package com.badnotes.ink.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlin.math.roundToInt

/** Keeps an overlay composed while it animates out after [visible] turns false. */
@Composable
private fun rememberShown(visible: Boolean): MutableTransitionState<Boolean> {
    val state = remember { MutableTransitionState(false) }
    LaunchedEffect(visible) { state.targetState = visible }
    return state
}

private val MutableTransitionState<Boolean>.gone get() = !currentState && !targetState && isIdle

/** Where a widget is on the window, for anchoring a popover to it: `Modifier.bnAnchor(anchor)`. */
class BnAnchor {
    var rect by mutableStateOf(Rect.Zero)
}

fun Modifier.bnAnchor(anchor: BnAnchor): Modifier = onGloballyPositioned { anchor.rect = it.boundsInWindow() }

/**
 * A popover anchored to [anchor] (BadNotes `showBnPopover`): under it if there is room,
 * otherwise above, kept 12 dp inside the screen. Fades in and grows from 0.96 out of the
 * anchor; tapping outside closes it ([onDismiss]).
 */
@Composable
fun BnPopover(
    visible: Boolean,
    anchor: BnAnchor,
    onDismiss: () -> Unit,
    width: Dp = 320.dp,
    gap: Dp = 8.dp,
    preferAbove: Boolean = false,
    padding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shown = rememberShown(visible)
    if (shown.gone) return
    val density = LocalDensity.current
    val margin = with(density) { 12.dp.roundToPx() }
    val gapPx = with(density) { gap.roundToPx() }
    // The anchor and the side are taken once, on open: the popover stays put while it is open,
    // even when what's behind it relayouts or its content changes height.
    val a = remember { anchor.rect }
    var above by remember { mutableStateOf(preferAbove) }
    val provider = remember(gapPx, preferAbove) {
        object : PopupPositionProvider {
            var side: Boolean? = null
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val below = windowSize.height - a.bottom - gapPx - margin
                val up = a.top - gapPx - margin
                val goAbove = side ?: ((preferAbove && up >= popupContentSize.height) || (below < popupContentSize.height && up > below))
                    .also { if (popupContentSize.height > 0) side = it }
                above = goAbove
                val x = (a.center.x - popupContentSize.width / 2f).roundToInt()
                    .coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin))
                val y = (if (goAbove) a.top - gapPx - popupContentSize.height else a.bottom + gapPx).roundToInt()
                    .coerceIn(margin, (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin))
                return IntOffset(x, y)
            }
        }
    }
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        val origin = TransformOrigin(0.5f, if (above) 1f else 0f)
        AnimatedVisibility(
            shown,
            enter = fadeIn(BnMotion.normal()) + scaleIn(BnMotion.normal(), BnMotion.POPOVER_START_SCALE, origin),
            exit = fadeOut(BnMotion.fast()) + scaleOut(BnMotion.fast(), BnMotion.POPOVER_START_SCALE, origin),
        ) {
            BnFrostedCard(Modifier.width(width).heightIn(max = screenH - 24.dp), padding = padding, content = content)
        }
    }
}

/** One button of a [BnDialog]. */
class BnDialogAction(
    val label: String,
    val primary: Boolean = false,
    val destructive: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * A dialog in the popover style over the scrim (BadNotes `showBnDialog`): title, optional
 * [message] or [content], buttons at the bottom right. Pops in from 0.96.
 */
@Composable
fun BnDialog(
    visible: Boolean,
    title: String,
    onDismiss: () -> Unit,
    message: String? = null,
    actions: List<BnDialogAction> = emptyList(),
    width: Dp = 400.dp,
    dismissible: Boolean = true,
    /** An icon badge before the title (home dialogs); none by default. */
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    iconDestructive: Boolean = false,
    /** Round-ended buttons (the home dialogs' look); on with an icon unless said otherwise. */
    pills: Boolean = icon != null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    BnModal(visible, onDismiss, dismissible, Alignment.Center) { shown ->
        AnimatedVisibility(
            shown,
            enter = fadeIn(BnMotion.normal()) + scaleIn(BnMotion.normal(), BnMotion.POPOVER_START_SCALE),
            exit = fadeOut(BnMotion.fast()) + scaleOut(BnMotion.fast(), BnMotion.POPOVER_START_SCALE),
        ) {
            val c = BnTheme.colors
            BnFrostedCard(Modifier.padding(24.dp).widthIn(max = width).fillMaxWidth(), padding = PaddingValues(20.dp)) {
                if (icon != null) androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
                    BnIconBadge(icon, destructive = iconDestructive)
                    androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
                    Text(title, Modifier.weight(1f), style = BnType.title.copy(color = c.text))
                } else Text(title, style = BnType.title.copy(color = c.text))
                if (message != null) Text(
                    message, Modifier.padding(top = 8.dp),
                    style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal, lineHeight = BnType.body.fontSize * 1.45f),
                )
                if (content != null) Box(Modifier.padding(top = 14.dp)) { androidx.compose.foundation.layout.Column(content = content) }
                if (actions.isNotEmpty()) FlowRow(
                    Modifier.fillMaxWidth().padding(top = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (a in actions) BnButton(
                        a.label, a.onClick,
                        height = if (pills) 44.dp else 40.dp,
                        radius = if (pills) 999.dp else com.badnotes.ink.ui.theme.BnRadius.control,
                        kind = when {
                            a.destructive -> BnButtonKind.Destructive
                            a.primary -> BnButtonKind.Primary
                            else -> BnButtonKind.Secondary
                        },
                    )
                }
            }
        }
    }
}

/**
 * A sheet (BadNotes `showBnSheet`): from the right on a tablet (a tall popover card, 380 wide,
 * sliding in a little as it fades), from the bottom on a phone.
 */
@Composable
fun BnSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    width: Dp = 380.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    // BadNotes `bnIsWide`: a side sheet from 700 dp
    val wide = LocalConfiguration.current.screenWidthDp >= 700
    BnModal(visible, onDismiss, true, if (wide) Alignment.CenterEnd else Alignment.BottomCenter) { shown ->
        if (wide) AnimatedVisibility(
            shown,
            enter = fadeIn(BnMotion.normal()) + slideInHorizontally(BnMotion.normal()) { (it * 0.06f).roundToInt() },
            exit = fadeOut(BnMotion.fast()) + slideOutHorizontally(BnMotion.fast()) { (it * 0.06f).roundToInt() },
        ) {
            BnFrostedCard(Modifier.padding(12.dp).width(width).fillMaxHeight(), padding = PaddingValues(0.dp), content = content)
        } else AnimatedVisibility(
            shown,
            enter = slideInVertically(BnMotion.normal()) { it },
            exit = slideOutVertically(BnMotion.fast()) { it },
        ) {
            // a Material bottom sheet: top corners 18, the 36×4 drag handle
            val c = BnTheme.colors
            val shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.9f).dp)
                    .background(c.surface, shape),
            ) {
                Box(Modifier.fillMaxWidth().padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(36.dp).height(4.dp).background(c.handle, androidx.compose.foundation.shape.RoundedCornerShape(2.dp)))
                }
                content()
            }
        }
    }
}

/**
 * A full-window modal layer with BadNotes' scrim (fading with the content), placed at [align]
 * above the keyboard. The window's own dimming is off: the scrim is ours.
 */
@Composable
internal fun BnModal(
    visible: Boolean,
    onDismiss: () -> Unit,
    dismissible: Boolean,
    align: Alignment,
    content: @Composable (MutableTransitionState<Boolean>) -> Unit,
) {
    val shown = rememberShown(visible)
    if (shown.gone) return
    Dialog(
        onDismissRequest = { if (dismissible) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w ->
            LaunchedEffect(w) { w.setDimAmount(0f) }
        }
        val c = BnTheme.colors
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(shown, enter = fadeIn(BnMotion.normal()), exit = fadeOut(BnMotion.fast())) {
                Box(
                    Modifier.fillMaxSize().background(c.scrim)
                        .clickable(remember { MutableInteractionSource() }, null, enabled = dismissible, onClick = onDismiss),
                )
            }
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = align) {
                Box(Modifier.clickable(remember { MutableInteractionSource() }, null) {}) { content(shown) }
            }
        }
    }
}

/**
 * A bar that slides down a little and fades while not [visible], and back while it is (the
 * dock and the selection bar trade places this way). It stays laid out, so nothing around it
 * jumps, and takes no taps while hidden.
 */
@Composable
fun BnSlideFade(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val t by androidx.compose.animation.core.animateFloatAsState(if (visible) 1f else 0f, BnMotion.normal(), label = "slideFade")
    Box(
        modifier.graphicsLayer {
            alpha = t
            translationY = (1f - t) * size.height * 0.6f
        },
    ) {
        content()
        // hidden: a layer over it takes the taps
        if (!visible) Box(Modifier.matchParentSize().clickable(remember { MutableInteractionSource() }, null) {})
    }
}
