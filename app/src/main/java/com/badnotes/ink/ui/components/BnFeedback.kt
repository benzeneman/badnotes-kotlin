package com.badnotes.ink.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * BadNotes' feedback pieces (components/theming/apple_ui.dart, badnotes_theme.dart):
 * the themed Material dialog, the banner at the top, and the small popup menu.
 */

// ---------------------------------------------------------------------------------------------
// Dialog: BadNotes' AlertDialog theme opened with showAppleDialog

/** A text button of a dialog: accentStrong 13/500, h40 r10. Never red, as in BadNotes. */
@Composable
fun BnTextButton(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    val c = BnTheme.colors
    Box(
        Modifier.height(40.dp).widthIn(min = 64.dp).clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = BnType.body.copy(color = if (enabled) c.accentStrong else c.disabled, fontWeight = FontWeight.Medium))
    }
}

/**
 * BadNotes' Material dialog: radius 18, hairline, over the scrim, growing from 0.96. Title
 * 17/600, text 13 text2 (line height 1.45), text buttons at the end.
 */
@Composable
fun BnAlertDialog(
    onDismiss: () -> Unit,
    title: String,
    confirmLabel: String?,
    onConfirm: () -> Unit,
    text: String? = null,
    dismissLabel: String? = "Cancel",
    /** What the dismiss button does, if not just [onDismiss]. */
    onDismissButton: (() -> Unit)? = null,
    confirmEnabled: Boolean = true,
    dismissible: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    BnPlainModal(onDismiss, dismissible) {
        val c = BnTheme.colors
        val shape = RoundedCornerShape(BnRadius.popover)
        Column(
            Modifier.padding(horizontal = 40.dp, vertical = 24.dp).widthIn(min = 280.dp, max = 560.dp)
                .shadow(16.dp, shape, ambientColor = Color(0x42000000), spotColor = Color(0x42000000))
                .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)
                .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 18.dp),
        ) {
            Text(title, style = BnType.title.copy(color = c.text))
            if (text != null) Text(
                text, Modifier.padding(top = 16.dp),
                style = BnType.body.copy(color = c.text2, fontWeight = FontWeight.Normal, lineHeight = 13.sp * 1.45f),
            )
            if (content != null) Column(Modifier.padding(top = 16.dp).heightIn(max = 520.dp).verticalScroll(rememberScrollState()), content = content)
            Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (dismissLabel != null) BnTextButton(dismissLabel, onDismissButton ?: onDismiss)
                if (confirmLabel != null) BnTextButton(confirmLabel, onConfirm, confirmEnabled)
            }
        }
    }
}

/** A filled text field in BadNotes' dialog style: hairline, radius 10, accent outline when focused. */
@Composable
fun BnTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    autofocus: Boolean = false,
    number: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    onSubmit: (() -> Unit)? = null,
    singleLine: Boolean = true,
    textStyle: TextStyle = BnType.bodyLarge,
) {
    val c = BnTheme.colors
    var focused by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    if (autofocus) LaunchedEffect(Unit) { focus.requestFocus() }
    val shape = RoundedCornerShape(10.dp)
    BasicTextField(
        value, onValueChange,
        modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused },
        singleLine = singleLine,
        textStyle = textStyle.copy(color = c.text),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text, imeAction = imeAction),
        keyboardActions = KeyboardActions(onAny = { onSubmit?.invoke() }),
        decorationBox = { inner ->
            Box(
                Modifier.background(c.surface, shape)
                    .border(if (focused) 1.5.dp else 1.dp, if (focused) c.accent else c.hairline, shape)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
            ) {
                if (value.isEmpty() && hint != null) Text(hint, style = BnType.body.copy(color = c.faint, fontWeight = FontWeight.Normal))
                inner()
            }
        },
    )
}

/** A check row as in BadNotes' dialogs: label, checkbox at the end (accent, radius 5). */
@Composable
fun BnCheckRow(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { onChecked(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = BnType.bodyLarge.copy(color = c.text))
        Checkbox(
            checked, onChecked,
            colors = CheckboxDefaults.colors(checkedColor = c.accent, uncheckedColor = c.faint, checkmarkColor = Color.White),
        )
    }
}

/** A window over everything with the scrim, the content growing in from 0.96 at the centre. */
@Composable
private fun BnPlainModal(onDismiss: () -> Unit, dismissible: Boolean, content: @Composable () -> Unit) {
    val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
    Dialog(
        onDismissRequest = { if (dismissible) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w -> LaunchedEffect(w) { w.setDimAmount(0f) } }
        val c = BnTheme.colors
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(shown, enter = fadeIn(BnMotion.normal()), exit = fadeOut(BnMotion.fast())) {
                Box(Modifier.fillMaxSize().background(c.scrim).clickable(remember { MutableInteractionSource() }, null, enabled = dismissible, onClick = onDismiss))
            }
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
                AnimatedVisibility(
                    shown,
                    enter = fadeIn(BnMotion.normal()) + scaleIn(BnMotion.normal(), BnMotion.POPOVER_START_SCALE),
                    exit = fadeOut(BnMotion.fast()) + scaleOut(BnMotion.fast(), BnMotion.POPOVER_START_SCALE),
                ) {
                    Box(Modifier.clickable(remember { MutableInteractionSource() }, null) {}) { content() }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Banner: BadNotes' showBanner (the editor never uses snackbars)

enum class BannerKind { Info, Success, Error, Warning }

class BnBannerData(
    val message: String,
    val kind: BannerKind,
    val subtitle: String?,
    val actionLabel: String?,
    val onAction: (() -> Unit)?,
    val icon: ImageVector?,
    val id: Long,
    val onGone: (() -> Unit)? = null,
)

/** Holds the banner showing; a new one replaces it. */
@Stable
class BnBannerState {
    var current by mutableStateOf<BnBannerData?>(null)
        private set
    private var next = 0L

    fun show(
        message: String,
        kind: BannerKind = BannerKind.Info,
        subtitle: String? = null,
        actionLabel: String? = null,
        icon: ImageVector? = null,
        onAction: (() -> Unit)? = null,
        onGone: (() -> Unit)? = null,
    ) {
        current?.onGone?.invoke()
        current = BnBannerData(message, kind, subtitle, actionLabel, onAction, icon, ++next, onGone)
    }

    fun dismiss(id: Long) {
        val b = current
        if (b?.id == id) { current = null; b.onGone?.invoke() }
    }

    /**
     * The snackbar call the screens already make, shown as a banner. Messages that report a
     * failure ("Could not …") show as errors.
     */
    suspend fun showSnackbar(
        message: String,
        actionLabel: String? = null,
        withDismissAction: Boolean = false,
        duration: androidx.compose.material3.SnackbarDuration = androidx.compose.material3.SnackbarDuration.Short,
    ): androidx.compose.material3.SnackbarResult {
        val done = kotlinx.coroutines.CompletableDeferred<androidx.compose.material3.SnackbarResult>()
        val kind = if (message.startsWith("Could not") || message.startsWith("Couldn't")) BannerKind.Error else BannerKind.Info
        show(
            message, kind, actionLabel = actionLabel,
            onAction = { done.complete(androidx.compose.material3.SnackbarResult.ActionPerformed) },
            onGone = { done.complete(androidx.compose.material3.SnackbarResult.Dismissed) },
        )
        return done.await()
    }
}

/** Where the banners show: put it over the whole screen (it lays out at the top). */
@Composable
fun BnBannerHost(state: BnBannerState) {
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 14.dp, top = 8.dp, end = 14.dp), contentAlignment = Alignment.TopCenter) {
        AnimatedContent(
            targetState = state.current,
            transitionSpec = {
                (fadeIn(BnMotion.normal()) + slideInVertically(BnMotion.normal()) { -it / 2 }) togetherWith
                    (fadeOut(BnMotion.fast()) + slideOutVertically(BnMotion.fast()) { -it / 2 })
            },
            contentKey = { it?.id },
            label = "banner",
        ) { b ->
            if (b != null) BannerCard(b) { state.dismiss(b.id) } else Spacer(Modifier.size(0.dp))
        }
    }
}

@Composable
private fun BannerCard(b: BnBannerData, onGone: () -> Unit) {
    val c = BnTheme.colors
    val (tone, tint, icon) = when (b.kind) {
        BannerKind.Info -> Triple(c.accent, c.accentTint, Lucide.Info)
        BannerKind.Success -> Triple(c.success, c.successTint, Lucide.Check)
        BannerKind.Error -> Triple(c.danger, c.danger.copy(alpha = 0.14f).compositeOver(c.surface), Lucide.CircleAlert)
        BannerKind.Warning -> if (c.isDark) Triple(Color(0xFFF2B861), Color(0xFF3A2E17), Lucide.TriangleAlert)
        else Triple(Color(0xFFB7791F), Color(0xFFFBF1DF), Lucide.TriangleAlert)
    }
    val hasAction = b.actionLabel != null
    val compact = !hasAction && b.subtitle == null
    val shape = if (compact) RoundedCornerShape(999.dp) else RoundedCornerShape(18.dp)
    // the countdown: 3 s, 5 s with an action; a finger on the banner pauses it
    val left = remember { Animatable(1f) }
    var held by remember { mutableStateOf(false) }
    val total = if (hasAction) 5000 else 3000
    LaunchedEffect(held) {
        if (held) { left.stop(); return@LaunchedEffect }
        left.animateTo(0f, tween((total * left.value).roundToInt().coerceAtLeast(1), easing = LinearEasing))
        onGone()
    }
    var drag by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.widthIn(max = 420.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        held = ev.changes.any { it.pressed }
                    }
                }
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { if (drag.y < 0f || abs(drag.x) > 24f) onGone(); drag = Offset.Zero },
                    onDrag = { ch, d -> ch.consume(); drag += d },
                )
            }
            .shadow(6.dp, shape, ambientColor = Color(0x24000000), spotColor = Color(0x24000000))
            .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape),
    ) {
        Row(
            (if (compact) Modifier else Modifier.fillMaxWidth())
                .padding(start = if (compact) 8.dp else 12.dp, top = if (compact) 8.dp else 12.dp, end = if (compact) 18.dp else 12.dp, bottom = if (compact) 8.dp else 13.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(if (compact) 30.dp else 36.dp).background(tint, if (compact) CircleShape else RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) { Icon(b.icon ?: icon, null, Modifier.size(if (compact) 16.dp else 18.dp), tint = tone) }
            Column(if (compact) Modifier else Modifier.weight(1f)) {
                Text(b.message, style = TextStyle(fontFamily = BnType.body.fontFamily, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = c.text))
                if (b.subtitle != null) Text(
                    b.subtitle, Modifier.padding(top = 2.dp), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(fontFamily = BnType.body.fontFamily, fontSize = 12.5.sp, color = c.muted),
                )
            }
            if (hasAction) Box(
                Modifier.height(34.dp).clip(RoundedCornerShape(999.dp)).background(c.accentTint)
                    .clickable { b.onAction?.invoke(); onGone() }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text(b.actionLabel!!, style = BnType.body.copy(color = c.accent, fontWeight = FontWeight.Bold)) }
        }
        val line = tone.copy(alpha = 0.55f)
        Spacer(
            Modifier.matchParentSize().drawBehind {
                val h = 3.dp.toPx()
                drawRect(line, Offset(0f, size.height - h), androidx.compose.ui.geometry.Size(size.width * left.value, h))
            },
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Menu: BadNotes' showAppleMenu (264 wide, over the scrim, nested pages slide)

sealed interface BnMenuEntry
data object BnMenuDivider : BnMenuEntry
class BnMenuItem(
    val label: String,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val checked: Boolean = false,
    val children: List<BnMenuEntry>? = null,
    val onTap: (() -> Unit)? = null,
) : BnMenuEntry

/**
 * The small menu next to [anchor] (window rect): opens right-aligned when the anchor is on the
 * right half, below it when there is more room below. A tap on an item closes the menu first.
 */
@Composable
fun BnAppleMenu(visible: Boolean, anchor: androidx.compose.ui.geometry.Rect, entries: List<BnMenuEntry>, onDismiss: () -> Unit, scrim: Boolean = true) {
    if (!visible) return
    val view = LocalView.current
    LaunchedEffect(Unit) { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
    val density = LocalDensity.current
    val c = BnTheme.colors
    val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
    var down by remember { mutableStateOf(true) }
    var fromRight by remember { mutableStateOf(false) }
    val provider = remember(anchor) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val m = with(density) { 8.dp.toPx() }
                val gap = m
                val w = popupContentSize.width
                fromRight = anchor.center.x > windowSize.width / 2f
                val left = (if (fromRight) anchor.right - w else anchor.left).coerceIn(m, (windowSize.width - w - m).coerceAtLeast(m))
                val below = windowSize.height - anchor.bottom
                val above = anchor.top
                down = below >= above
                val top = if (down) anchor.bottom + gap else anchor.top - gap - popupContentSize.height
                return IntOffset(left.roundToInt(), top.roundToInt().coerceAtLeast(m.roundToInt()))
            }
        }
    }
    // the scrim behind, in its own full-window layer
    if (scrim) Popup(onDismissRequest = onDismiss, properties = PopupProperties(focusable = false)) {
        AnimatedVisibility(shown, enter = fadeIn(tween(BnMotion.FAST)), exit = fadeOut(tween(BnMotion.FAST))) {
            Box(Modifier.fillMaxSize().background(c.scrim))
        }
    }
    val maxH = (LocalConfiguration.current.screenHeightDp * 0.8f).dp
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        AnimatedVisibility(
            shown,
            enter = fadeIn(tween(BnMotion.FAST)) + scaleIn(tween(BnMotion.FAST), 0.96f, TransformOrigin(if (fromRight) 1f else 0f, if (down) 0f else 1f)),
            exit = fadeOut(tween(BnMotion.FAST)),
        ) {
            MenuPanel(entries, onDismiss, Modifier.width(264.dp).heightIn(max = maxH))
        }
    }
}

@Composable
private fun MenuPanel(entries: List<BnMenuEntry>, close: () -> Unit, modifier: Modifier) {
    val c = BnTheme.colors
    val path = remember { mutableStateListOf<BnMenuItem>() }
    var forward by remember { mutableStateOf(true) }
    val shape = RoundedCornerShape(BnRadius.popover)
    Box(
        modifier.shadow(10.dp, shape, ambientColor = Color(0x2E000000), spotColor = Color(0x2E000000))
            .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)
            .animateContentSize(tween(BnMotion.NORMAL, easing = BnMotion.Ease)),
    ) {
        AnimatedContent(
            targetState = path.size,
            transitionSpec = {
                val dir = if (forward) 1 else -1
                (fadeIn(BnMotion.normal()) + slideInHorizontally(BnMotion.normal()) { (it * 0.25f * dir).roundToInt() }) togetherWith
                    (fadeOut(BnMotion.fast()) + slideOutHorizontally(BnMotion.fast()) { (-it * 0.25f * dir).roundToInt() })
            },
            label = "menuPage",
        ) { depth ->
            val list = if (depth == 0) entries else path.getOrNull(depth - 1)?.children ?: entries
            Column(Modifier.verticalScroll(rememberScrollState()).padding(6.dp)) {
                if (depth > 0) {
                    MenuRow(BnMenuItem(path[depth - 1].label), bold = true, leading = { Icon(Lucide.ChevronLeft, null, Modifier.size(16.dp), tint = c.accent) }) {
                        forward = false; path.removeAt(path.lastIndex)
                    }
                    MenuDividerLine()
                }
                for (e in list) when (e) {
                    is BnMenuDivider -> MenuDividerLine()
                    is BnMenuItem -> MenuRow(e) {
                        if (e.children != null) { forward = true; path.add(e) } else { close(); e.onTap?.invoke() }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuDividerLine() {
    Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(BnTheme.colors.divider))
}

@Composable
private fun MenuRow(item: BnMenuItem, bold: Boolean = false, leading: (@Composable () -> Unit)? = null, onTap: () -> Unit) {
    val c = BnTheme.colors
    val color = when {
        !item.enabled -> c.disabled
        item.destructive -> c.danger
        else -> c.text
    }
    val iconColor = when {
        !item.enabled -> c.disabled
        item.destructive -> c.danger
        else -> c.text2
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(BnRadius.control))
            .clickable(enabled = item.enabled, onClick = onTap).padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) leading()
        else if (item.icon != null) Icon(item.icon, null, Modifier.size(16.dp), tint = iconColor)
        Text(
            item.label, Modifier.weight(1f),
            style = BnType.body.copy(color = color, fontWeight = if (bold || item.checked) FontWeight.SemiBold else FontWeight.Medium),
        )
        if (item.checked) Icon(Lucide.Check, null, Modifier.size(16.dp), tint = c.accent)
        if (item.children != null) Icon(Lucide.ChevronRight, null, Modifier.size(15.dp), tint = c.faint)
    }
}

// ---------------------------------------------------------------------------------------------
// Drop-in look for screens still written with Material's AlertDialog and DropdownMenu: import
// these under those names and they show in BadNotes' style.

/** Material's AlertDialog signature in BadNotes' dialog style (buttons in accentStrong). */
@Composable
fun BnM3AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) {
    BnPlainModal(onDismissRequest, properties.dismissOnClickOutside || properties.dismissOnBackPress) {
        val c = BnTheme.colors
        val shape = RoundedCornerShape(BnRadius.popover)
        val scheme = androidx.compose.material3.MaterialTheme.colorScheme.copy(primary = c.accentStrong)
        androidx.compose.material3.MaterialTheme(colorScheme = scheme, typography = androidx.compose.material3.MaterialTheme.typography) {
            Column(
                modifier.padding(horizontal = 40.dp, vertical = 24.dp).widthIn(min = 280.dp, max = 560.dp)
                    .shadow(16.dp, shape, ambientColor = Color(0x42000000), spotColor = Color(0x42000000))
                    .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)
                    .padding(start = 24.dp, top = 24.dp, end = 24.dp, bottom = 18.dp),
            ) {
                if (icon != null) Box(Modifier.padding(bottom = 12.dp)) { icon() }
                if (title != null) androidx.compose.material3.ProvideTextStyle(BnType.title.copy(color = c.text)) { title() }
                if (text != null) Box(Modifier.padding(top = 16.dp).heightIn(max = 520.dp)) {
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides c.text2) {
                        androidx.compose.material3.ProvideTextStyle(BnType.body.copy(color = c.text2, fontWeight = FontWeight.Normal, lineHeight = 13.sp * 1.45f)) { text() }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.ProvideTextStyle(BnType.body.copy(fontWeight = FontWeight.Medium)) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}

/** Material's DropdownMenu in BadNotes' menu look: radius 18, hairline, surface. */
@Composable
fun BnM3DropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: androidx.compose.ui.unit.DpOffset = androidx.compose.ui.unit.DpOffset(0.dp, 0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = BnTheme.colors
    androidx.compose.material3.DropdownMenu(
        expanded, onDismissRequest, modifier.widthIn(min = 220.dp), offset,
        shape = RoundedCornerShape(BnRadius.popover),
        containerColor = c.surface,
        tonalElevation = 0.dp,
        shadowElevation = 10.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, c.hairline),
        content = content,
    )
}
