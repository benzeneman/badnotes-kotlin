package com.badnotes.ink.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme

/** Open/close timing of [BnCardSheet] and the Add Page menu: a quick fade with a small slide. */
const val BN_SHEET_MS = 150

/**
 * A centred frosted card over the scrim (Change template, Share and Export): it fades in while
 * sliding up a little (150 ms, no spring, no height animation) and leaves the same way. Composed
 * while wanted; [content] gets `close`, which plays the exit and then runs its argument (or
 * [onDismiss]). Tapping the scrim or Back closes it.
 */
@Composable
fun BnCardSheet(
    onDismiss: () -> Unit,
    maxWidth: Dp = 600.dp,
    content: @Composable ColumnScope.(close: (then: (() -> Unit)?) -> Unit) -> Unit,
) {
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    val after = remember { arrayOfNulls<() -> Unit>(1) }
    fun close(then: (() -> Unit)?) {
        if (!shown.targetState) return // already closing: the first choice stands
        after[0] = then
        shown.targetState = false
    }
    LaunchedEffect(shown.currentState, shown.isIdle) {
        if (!shown.targetState && shown.isIdle && !shown.currentState) (after[0] ?: onDismiss)()
    }
    Dialog(
        onDismissRequest = { close(null) },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w -> LaunchedEffect(w) { w.setDimAmount(0f); bnBlurBehind(w) } }
        val c = BnTheme.colors
        val ease = BnMotion.Ease
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(shown, enter = fadeIn(tween(BN_SHEET_MS, easing = ease)), exit = fadeOut(tween(110))) {
                Box(
                    Modifier.fillMaxSize().background(c.scrim)
                        .clickable(remember { MutableInteractionSource() }, null) { close(null) },
                )
            }
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp), contentAlignment = Alignment.Center) {
                AnimatedVisibility(
                    shown,
                    enter = fadeIn(tween(BN_SHEET_MS, easing = ease)) + slideInVertically(tween(BN_SHEET_MS, easing = ease)) { it / 16 },
                    exit = fadeOut(tween(110)) + slideOutVertically(tween(110)) { it / 24 },
                ) {
                    val shape = RoundedCornerShape(20.dp)
                    Column(
                        Modifier.widthIn(max = maxWidth).fillMaxWidth()
                            .heightIn(max = (LocalConfiguration.current.screenHeightDp - 48).dp)
                            .clickable(remember { MutableInteractionSource() }, null) {}
                            .shadow(22.dp, shape, ambientColor = Color(0x29000000), spotColor = Color(0x40000000))
                            .background(bnFrostFill(c), shape)
                            .border(0.5.dp, c.hairline, shape).clip(shape),
                    ) { content(::close) }
                }
            }
        }
    }
}

/** A sheet's top bar: the title, and actions at the end (Cancel / Apply). */
@Composable
fun BnSheetTitle(title: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    val c = BnTheme.colors
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
        )
        trailing()
    }
}

/** A small grey section label inside a sheet. */
@Composable
fun BnSheetLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.padding(top = 14.dp, bottom = 6.dp),
        style = TextStyle(color = BnTheme.colors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
    )
}

/** An iOS segmented control: the picked segment on a raised pill that glides over (150 ms). */
@Composable
fun BnSegmented(options: List<String>, selected: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    BoxWithConstraints(
        modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(9.dp)).background(c.sunkenSoft).padding(2.dp),
    ) {
        val seg = maxWidth / options.size.coerceAtLeast(1)
        val x by animateDpAsState(seg * selected.coerceAtLeast(0), tween(BN_SHEET_MS, easing = BnMotion.Ease), label = "segment")
        if (selected >= 0) Box(
            Modifier.offset(x = x).width(seg).fillMaxHeight()
                .shadow(2.dp, RoundedCornerShape(7.dp)).background(c.surface, RoundedCornerShape(7.dp)),
        )
        Row(Modifier.fillMaxSize()) {
            for ((i, o) in options.withIndex()) Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(7.dp)).clickable { onPick(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    o, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = if (i == selected) c.text else c.text2, fontSize = 12.5.sp,
                        fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                )
            }
        }
    }
}

/**
 * The fill of every frosted card, menu and bar (lasso menu and bar, Add Page, dialogs): nearly
 * opaque, so ink and pages behind barely show and the options stay legible.
 */
fun bnFrostFill(c: com.badnotes.ink.ui.theme.BnColors): Color = c.surface.copy(alpha = if (c.isDark) 0.97f else 0.975f)

/**
 * Modal windows (sheets, alerts) also blur what is behind them where the system can
 * (Android 12+ with cross-window blur on); elsewhere the scrim and the near-opaque fill do.
 */
fun bnBlurBehind(w: android.view.Window) {
    if (android.os.Build.VERSION.SDK_INT < 31 || !w.windowManager.isCrossWindowBlurEnabled) return
    w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
    w.attributes = w.attributes.apply { blurBehindRadius = 20 }
}

/** The frosted card look of the lasso menu: radius 20, soft deep shadow, translucent surface, 0.5 dp hairline. */
fun Modifier.bnFrosted(c: com.badnotes.ink.ui.theme.BnColors, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(20.dp)): Modifier =
    this.shadow(22.dp, shape, ambientColor = Color(0x29000000), spotColor = Color(0x40000000))
        .background(bnFrostFill(c), shape)
        .border(0.5.dp, c.hairline, shape).clip(shape)

/** A frosted card ([bnFrosted]) laid out as a column, for dialogs that bring their own Dialog window. */
@Composable
fun BnFrostedCard(
    modifier: Modifier = Modifier,
    padding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.bnFrosted(BnTheme.colors).padding(padding), content = content)
}
