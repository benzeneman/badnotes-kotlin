package com.badnotes.ink.ui.components

import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.using
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlin.math.roundToInt

/*
 * BadNotes' tool panel (components/editor_ui/tool_panel.dart): a popover beside or under the
 * button that opened it (a bottom sheet on a phone) holding a stack of pages. The title stays,
 * the body scrolls; going into a page slides it in from the right with a back button.
 */

/** The panels' pop-in: a spring with a hint of overshoot (iOS popovers). */
private val PopIn = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.8f, stiffness = 700f)

/** One page of a tool panel. */
class PanelPage(
    val title: String,
    val width: Dp,
    val caption: String? = null,
    val trailing: (@Composable () -> Unit)? = null,
    val key: String = title,
    val body: @Composable ColumnScope.() -> Unit,
)

/** The page stack of an open panel: [push] goes deeper, [pop] back, [close] shuts it. */
@Stable
class PanelNav(internal val onClose: () -> Unit) {
    internal val stack = mutableStateListOf<PanelPage>()
    internal var forward by mutableStateOf(true)
    fun push(page: PanelPage) { forward = true; stack.add(page) }
    fun pop() { if (stack.size > 1) { forward = false; stack.removeAt(stack.lastIndex) } }
    fun close() = onClose()
}

/** The open panel's navigation, for rows that push pages or close it. */
val LocalPanelNav = staticCompositionLocalOf<PanelNav?> { null }

/**
 * Shows [root] as a tool panel at [anchor] while [visible]. Phones (< 600 dp) get a bottom
 * sheet (75 % high at most); tablets a popover 14 dp from the anchor, beside it when the
 * anchor is a tall bar or at a screen edge.
 */
@Composable
fun BnToolPanel(visible: Boolean, anchor: BnAnchor, onDismiss: () -> Unit, root: () -> PanelPage) {
    // kept on screen while it animates out, then dropped (a fresh stack the next time)
    var mounted by remember { mutableStateOf(false) }
    if (visible) mounted = true
    if (!mounted) return
    val view = LocalView.current
    LaunchedEffect(Unit) { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
    // page bodies read live state themselves; the stack only holds which pages are open
    val nav = remember { PanelNav(onDismiss).also { it.stack.add(root()) } }
    val phone = LocalConfiguration.current.screenWidthDp < 600
    val shown = remember { MutableTransitionState(false) }.apply { targetState = visible }
    LaunchedEffect(shown.currentState, shown.isIdle, visible) {
        if (!visible && shown.isIdle && !shown.currentState) mounted = false
    }
    CompositionLocalProvider(LocalPanelNav provides nav) {
        if (phone) PhoneSheet(shown, nav, onDismiss) else TabletPopover(shown, nav, anchor, onDismiss)
    }
}

@Composable
private fun TabletPopover(shown: MutableTransitionState<Boolean>, nav: PanelNav, anchor: BnAnchor, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    // The anchor and the side are taken once, on open: the panel stays put while it is open, even
    // when a deeper page or a switch changes its height (no jumping from below to above).
    val a = remember { anchor.rect }
    var origin by remember { mutableStateOf(TransformOrigin(0.5f, 0f)) }
    var maxH by remember { mutableStateOf(600.dp) }
    val provider = remember {
        object : PopupPositionProvider {
            /** 0 beside, 1 top of the screen, 2 above, 3 below; fixed by the first measured size. */
            var side: Int? = null
            var besideY = 0f
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val px = { d: Float -> with(density) { d.dp.toPx() } }
                val m = px(8f)
                val gap = px(14f)
                val w = popupContentSize.width.toFloat()
                val h = popupContentSize.height.toFloat()
                val sw = windowSize.width.toFloat()
                val sh = windowSize.height.toFloat()
                val tall = a.height > 1.6f * a.width
                val atEdge = (a.left < px(80f) || sw - a.right < px(80f)) && a.top > px(120f)
                val below = sh - a.bottom - gap - m
                val above = a.top - gap - m
                val mode = side ?: when {
                    tall || atEdge -> 0
                    below < px(240f) && above < px(240f) -> 1
                    below < px(320f) && above > below -> 2
                    else -> 3
                }.also { if (h > 0f) { side = it; besideY = (a.top - px(40f)).coerceIn(m, (sh - m - h).coerceAtLeast(m)) } }
                if (mode == 0) {
                    val right = a.center.x < sw / 2
                    val x = if (right) a.right + gap else a.left - gap - w
                    // kept where it opened; only pushed up if it would run off the bottom
                    val y = besideY.coerceAtMost((sh - m - h).coerceAtLeast(m))
                    origin = TransformOrigin(if (right) 0f else 1f, ((a.center.y - y) / h.coerceAtLeast(1f)).coerceIn(0f, 1f))
                    maxH = with(density) { (sh - 2 * m).toDp() }
                    return IntOffset(x.roundToInt(), y.roundToInt())
                }
                val x = (a.center.x - w / 2).coerceIn(m, (sw - w - m).coerceAtLeast(m))
                val up = mode == 2
                val ox = ((a.center.x - x) / w.coerceAtLeast(1f)).coerceIn(0f, 1f)
                if (mode == 1) {
                    origin = TransformOrigin(ox, 0f)
                    maxH = with(density) { (sh - 2 * m).toDp() }
                    return IntOffset(x.roundToInt(), m.roundToInt())
                }
                origin = TransformOrigin(ox, if (up) 1f else 0f)
                maxH = with(density) { (if (up) above else below).toDp() }
                val y = if (up) a.top - gap - h else a.bottom + gap
                return IntOffset(x.roundToInt(), y.roundToInt())
            }
        }
    }
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        AnimatedVisibility(
            shown,
            // iOS-like: a spring from the button that opened it, a quick shrink and fade back
            enter = fadeIn(tween(140)) + scaleIn(PopIn, 0.86f, origin),
            exit = fadeOut(tween(120)) + scaleOut(tween(140, easing = BnMotion.Ease), 0.92f, origin),
        ) {
            val c = BnTheme.colors
            val shape = RoundedCornerShape(BnRadius.popover)
            Box(
                Modifier.heightIn(max = maxH)
                    .shadow(10.dp, shape, ambientColor = Color(0x2E000000), spotColor = Color(0x2E000000))
                    .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape),
            ) { PanelPages(nav, sheet = false) }
        }
    }
}

@Composable
private fun PhoneSheet(shown: MutableTransitionState<Boolean>, nav: PanelNav, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w -> LaunchedEffect(w) { w.setDimAmount(0f) } }
        val c = BnTheme.colors
        val maxH = (LocalConfiguration.current.screenHeightDp * 0.75f).dp
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(shown, enter = fadeIn(BnMotion.normal()), exit = fadeOut(BnMotion.fast())) {
                Box(Modifier.fillMaxSize().background(c.scrim).clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss))
            }
            AnimatedVisibility(
                shown, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(BnMotion.normal()) { it }, exit = slideOutVertically(BnMotion.fast()) { it },
            ) {
                val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
                Column(
                    Modifier.fillMaxWidth().heightIn(max = maxH).background(c.surface, shape)
                        .clickable(remember { MutableInteractionSource() }, null) {}
                        .navigationBarsPadding().imePadding(),
                ) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(36.dp, 4.dp).background(c.handle, RoundedCornerShape(2.dp)))
                    }
                    PanelPages(nav, sheet = true)
                }
            }
        }
    }
}

/** The page stack: a fixed title row, the body scrolling under it; pages slide ±12 %. */
@Composable
private fun PanelPages(nav: PanelNav, sheet: Boolean) {
    val c = BnTheme.colors
    // the panel grows and shrinks on a soft spring (a pen with more sliders, a deeper page)
    Box(Modifier.animateContentSize(androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 520f), alignment = Alignment.TopCenter)) {
        AnimatedContent(
            targetState = nav.stack.size,
            transitionSpec = {
                val dir = if (nav.forward) 1 else -1
                (fadeIn(tween(170)) + slideInHorizontally(androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 650f)) { (it * 0.16f * dir).roundToInt() }) togetherWith
                    (fadeOut(tween(110)) + slideOutHorizontally(tween(150, easing = BnMotion.Ease)) { (-it * 0.16f * dir).roundToInt() }) using
                    androidx.compose.animation.SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 520f) }
            },
            contentAlignment = Alignment.TopCenter,
            label = "panelPage",
        ) { depth ->
            val page = nav.stack.getOrNull(depth - 1) ?: return@AnimatedContent
            Column(if (sheet) Modifier.fillMaxWidth() else Modifier.width(page.width)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, top = if (sheet) 0.dp else 16.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (depth > 1) {
                        BnSubButton("Back", { nav.pop() }, icon = Lucide.ChevronLeft, iconSize = 18.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(page.title, style = BnType.section.copy(color = c.text, letterSpacing = (-0.1).sp))
                        if (page.caption != null) Text(page.caption, Modifier.padding(top = 2.dp), style = BnType.caption.copy(color = c.muted))
                    }
                    page.trailing?.invoke()
                }
                if (depth > 1) BnDivider(Modifier.padding(horizontal = 16.dp)) else Spacer(Modifier.height(12.dp))
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    content = page.body,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Rows (tool_panel.dart Panel* and bn_tool_panels.dart)

/** A section label: 12/500 muted, 14 above and 8 below. */
@Composable
fun PanelSection(label: String, top: Dp = 14.dp, trailing: (@Composable () -> Unit)? = null) {
    val c = BnTheme.colors
    Row(Modifier.fillMaxWidth().padding(top = top, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.Medium))
        trailing?.invoke()
    }
}

/** A caption under a row: 12 muted, line height 1.45. */
@Composable
fun PanelCaption(text: String, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    Text(text, modifier.padding(bottom = 6.dp), style = BnType.caption.copy(color = c.muted, lineHeight = 12.sp * 1.45f))
}

/** A switch row; [caption] goes under it. */
@Composable
fun PanelSwitchRow(label: String, value: Boolean, onChanged: (Boolean) -> Unit, caption: String? = null, icon: ImageVector? = null) {
    BnToggleRow(label, value, onChanged, icon = icon)
    if (caption != null) PanelCaption(caption)
}

/** A row that opens something: icon, title, value, then a tick or a chevron. */
@Composable
fun PanelNavRow(
    title: String,
    onClick: (() -> Unit)?,
    icon: ImageVector? = null,
    value: String? = null,
    checked: Boolean = false,
    chevron: Boolean = true,
    destructive: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val c = BnTheme.colors
    val fg = when {
        onClick == null -> c.disabled
        destructive -> c.danger
        else -> c.text
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(BnRadius.control))
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(horizontal = if (icon != null || leading != null) 2.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) { leading(); Spacer(Modifier.width(12.dp)) }
        else if (icon != null) { Icon(icon, null, Modifier.size(16.dp), tint = if (destructive) c.danger else if (onClick == null) c.disabled else c.text2); Spacer(Modifier.width(12.dp)) }
        Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = fg))
        if (value != null) Text(value, Modifier.padding(start = 8.dp, end = 6.dp), style = BnType.caption.copy(color = c.muted))
        if (checked) Icon(Lucide.Check, null, Modifier.size(16.dp), tint = c.accent)
        else if (chevron && !destructive) Icon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = c.faint)
    }
}

/** A slider row: 14 above; the value shows as a percentage unless [valueText] says otherwise. */
@Composable
fun PanelSliderRow(
    label: String,
    value: Float,
    onChanged: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    divisions: Int = 0,
    valueText: String? = null,
    onChangeEnd: ((Float) -> Unit)? = null,
) {
    val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
    val text = valueText ?: "${(((value - range.start) / span) * 100).roundToInt()}%"
    BnSlider(
        value, onChanged, Modifier.padding(top = 14.dp), label = label, valueLabel = text, range = range,
        steps = if (divisions > 0) divisions - 1 else 0, onChangeEnd = onChangeEnd,
    )
}

/** A thin rule: 1 dp divider, 14 above, 4 below. */
@Composable
fun PanelRule() {
    Box(Modifier.padding(top = 14.dp, bottom = 4.dp).fillMaxWidth().height(1.dp).background(BnTheme.colors.divider))
}

/** A small accent link (e.g. "Select all"). */
@Composable
fun PanelLink(text: String, onClick: () -> Unit) {
    val c = BnTheme.colors
    Text(
        text, Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(vertical = 6.dp, horizontal = 2.dp),
        style = BnType.caption.copy(color = c.accent, fontWeight = FontWeight.Bold),
    )
}

/** One card of [PanelChoiceCards]: an icon drawn by [icon] in the colour it is given. */
class PanelChoice<T>(val value: T, val label: String, val icon: @Composable (Color) -> Unit)

/**
 * Equal cards in a row (BadNotes `BnTypeCards`): chosen = accent tint. The tint is one piece that
 * glides to the picked card on a soft spring (like iOS's segmented control) instead of fading
 * out here and in there.
 */
@Composable
fun <T> PanelChoiceCards(choices: List<PanelChoice<T>>, selected: T, onPick: (T) -> Unit, gap: Dp = 4.dp, height: Dp = 64.dp) {
    val c = BnTheme.colors
    val index = choices.indexOfFirst { it.value == selected }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(height)) {
        val n = choices.size.coerceAtLeast(1)
        val cardW = (maxWidth - gap * (n - 1)) / n
        val x by androidx.compose.animation.core.animateDpAsState(
            (cardW + gap) * index.coerceAtLeast(0),
            androidx.compose.animation.core.spring(dampingRatio = 0.86f, stiffness = 520f), label = "cardX",
        )
        val shown by androidx.compose.animation.core.animateFloatAsState(if (index >= 0) 1f else 0f, BnMotion.fast(), label = "cardOn")
        Box(
            Modifier.offset(x = x).width(cardW).fillMaxHeight()
                .graphicsLayer { alpha = shown }
                .background(c.accentTint, RoundedCornerShape(BnRadius.tool)),
        )
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            for (ch in choices) {
                val on = ch.value == selected
                val fg by animateColorAsState(if (on) c.accentStrong else c.text2, androidx.compose.animation.core.tween(220), label = "cardFg")
                val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
                val down by press.collectIsPressedAsState()
                val k by androidx.compose.animation.core.animateFloatAsState(
                    if (down) 0.94f else 1f, androidx.compose.animation.core.spring(dampingRatio = 0.6f, stiffness = 900f), label = "cardPress",
                )
                Column(
                    Modifier.weight(1f).fillMaxHeight().graphicsLayer { scaleX = k; scaleY = k }.clip(RoundedCornerShape(BnRadius.tool))
                        .clickable(interactionSource = press, indication = null) { onPick(ch.value) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    ch.icon(fg)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        ch.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = BnType.caption.copy(color = fg, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium),
                    )
                }
            }
        }
    }
}

/** "<value> <unit> <title>" with − / + in a sunken pill. */
@Composable
fun PanelStepperRow(text: String, onLess: (() -> Unit)?, onMore: (() -> Unit)?) {
    val c = BnTheme.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = BnType.body.copy(color = c.text))
        Row(
            Modifier.background(c.sunkenSoft, RoundedCornerShape(10.dp)).padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BnSubButton("Less", { onLess?.invoke() }, icon = Lucide.Minus, iconSize = 16.dp, enabled = onLess != null)
            Box(Modifier.size(1.dp, 16.dp).background(c.hairline))
            BnSubButton("More", { onMore?.invoke() }, icon = Lucide.Plus, iconSize = 16.dp, enabled = onMore != null)
        }
    }
}
