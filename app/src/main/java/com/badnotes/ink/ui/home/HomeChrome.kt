package com.badnotes.ink.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.badnotes.ink.data.FolderStyle
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.BnPathIcon
import com.badnotes.ink.ui.components.BnSegment
import com.badnotes.ink.ui.components.bnAnchor
import com.badnotes.ink.ui.components.bnFrosted
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnSpace
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlin.math.floor
import kotlin.math.roundToInt

/** What the home tabs share (BadNotes `HomeChrome`): the breakpoints and the page's sizes. */
object HomeChrome {
    /** Tablet in landscape and wider: the full layout of the mockups. */
    fun isWide(width: Dp) = width >= 1100.dp

    /** A phone: one column. */
    fun isPhone(width: Dp) = width < 600.dp

    /** The space between the screen's sides and the content. */
    fun margin(width: Dp) = when {
        width >= 1100.dp -> BnSpace.marginLandscape
        width >= 600.dp -> BnSpace.marginPortrait
        else -> 16.dp
    }

    /** Room under the content for the floating dock (plus the navigation bar, added by the page). */
    val bottomRoom = (22 + 58 + 24).dp

    /** The quick notes column beside the desk on wide screens: 300 + 32 before it. */
    val boardColumn = 332.dp

    /** A favourite folder's key in [com.badnotes.ink.data.Favorites] (BadNotes `Favorites.folderKey`). */
    fun folderFavKey(path: String) = "folder:$path"
}

/** The covers' columns, width and gap in a grid [width] across (BadNotes `DocumentGrid.layout`). */
class GridSpec(val columns: Int, val tile: Dp, val gap: Dp)

/** The narrowest a cover may be for [size] (0 small, 1 medium, 2 large), wide screen or not. */
fun minCoverWidth(size: Int, wide: Boolean): Float {
    val medium = if (wide) 130f else 160f
    return when (size) { 0 -> medium * 0.78f; 2 -> medium * 1.3f; else -> medium }
}

/** Phones: small 3, medium 2, large 1 a row (one more from 480 dp); else as many as fit. */
fun gridSpec(width: Dp, screen: Dp, size: Int): GridSpec {
    val phone = HomeChrome.isPhone(screen)
    val gap = if (phone) 12f else 18f
    val minW = minCoverWidth(size, HomeChrome.isWide(screen))
    val columns = if (phone) (if (screen >= 480.dp) 1 else 0) + when (size) { 0 -> 3; 2 -> 1; else -> 2 }
    else floor((width.value + gap) / (minW + gap)).toInt().coerceIn(2, 10)
    val tile = (width.value - gap * (columns - 1)) / columns
    return GridSpec(columns, tile.coerceAtLeast(1f).dp, gap.dp)
}

/** A list row's cover: width, height and the row's height, by the cover size (BadNotes `DocumentRowSize`). */
class RowSize(val width: Dp, val height: Dp, val row: Dp)

fun rowSize(size: Int): RowSize {
    val w = listOf(28f, 38f, 50f)[size.coerceIn(0, 2)]
    val h = w * 4f / 3f
    return RowSize(w.dp, h.dp, (h + 20f).dp)
}

/**
 * BadNotes' segmented control. [expand]: the segments share the width given; otherwise each is
 * as wide as the longest label (+14 each side), as BadNotes' IntrinsicWidth track.
 */
@Composable
fun <T> HomeSegmented(
    segments: List<BnSegment<T>>,
    selected: T,
    onChanged: (T) -> Unit,
    modifier: Modifier = Modifier,
    expand: Boolean = false,
    height: Dp = 30.dp,
) {
    val c = BnTheme.colors
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = BnType.caption.copy(fontWeight = FontWeight.SemiBold)
    val chosen = segments.indexOfFirst { it.value == selected }
    val n = segments.size
    val at by animateFloatAsState(chosen.coerceAtLeast(0).toFloat(), tween(200, easing = BnMotion.Ease), label = "segment")
    val sized = if (expand) modifier else {
        val longest = remember(segments.map { it.label }, density.fontScale) {
            segments.maxOf { s -> with(density) { measurer.measure(s.label, style).size.width.toDp() } + (if (s.icon != null) 21.dp else 0.dp) }
        }
        modifier.width((longest + 28.dp) * n + 6.dp)
    }
    BoxWithConstraints(sized.background(c.sunken, RoundedCornerShape(BnRadius.control)).padding(3.dp)) {
        val w = maxWidth / n
        if (chosen >= 0) Box(
            Modifier.width(w).height(height)
                .graphicsLayer { translationX = at * w.toPx() }
                .shadow(1.dp, RoundedCornerShape(BnRadius.chip), clip = false, ambientColor = Color(0x14000000), spotColor = Color(0x14000000))
                .background(c.surface, RoundedCornerShape(BnRadius.chip)),
        )
        Row(Modifier.fillMaxWidth()) {
            for (s in segments) {
                val on = s.value == selected
                val fg by animateColorAsState(if (on) c.text else c.text2, tween(200, easing = BnMotion.Ease), label = "segmentText")
                Row(
                    Modifier.weight(1f).height(height)
                        .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onChanged(s.value) }
                        .padding(horizontal = if (expand) 8.dp else 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    s.icon?.let { Icon(it, null, Modifier.size(15.dp), tint = fg) }
                    if (s.icon != null && s.label.isNotEmpty()) Spacer(Modifier.width(6.dp))
                    if (s.label.isNotEmpty()) Text(s.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style.copy(color = fg))
                }
            }
        }
    }
}

/** A round track with the chosen value as a white pill (BadNotes' Sort & view `_PillSegmented`). */
@Composable
fun <T> PillSegmented(values: List<T>, labels: List<String>, selected: T, onChanged: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    Row(
        modifier.fillMaxWidth().background(c.sunkenSoft, CircleShape).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        values.forEachIndexed { i, v ->
            val on = v == selected
            val bg by animateColorAsState(if (on) c.surface else c.sunkenSoft, BnMotion.fast(), label = "pill")
            Box(
                Modifier.weight(1f).height(34.dp)
                    .then(if (on) Modifier.shadow(2.dp, CircleShape, ambientColor = Color(0x14000000), spotColor = Color(0x14000000)) else Modifier)
                    .clip(CircleShape).background(bg)
                    .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onChanged(v) },
                contentAlignment = Alignment.Center,
            ) {
                Text(labels[i], style = BnType.caption.copy(fontWeight = FontWeight.Bold, color = if (on) c.accentStrong else c.text2))
            }
        }
    }
}

/** The tick of a chosen row: a 22 dp accent-tint circle with a check (BadNotes `BnCheckBadge`). */
@Composable
fun CheckBadge(size: Dp = 22.dp) {
    val c = BnTheme.colors
    Box(
        Modifier.size(size).clip(CircleShape).background(c.accentTint).border(1.dp, c.hairline, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(Lucide.Check, null, Modifier.size(size * 0.55f), tint = c.text) }
}

/**
 * A panel anchored to [anchor] over the scrim (BadNotes `showAnchoredPanel`): its right edge on the
 * anchor's when the anchor is on the right half, else its left; below when there is more room
 * there, else above. Grows from 0.96 out of that corner; frosted like the editor's cards.
 */
@Composable
fun HomePanel(
    visible: Boolean,
    anchor: BnAnchor,
    onDismiss: () -> Unit,
    width: Dp = 270.dp,
    padding: PaddingValues = PaddingValues(10.dp),
    scrim: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shown = remember { MutableTransitionState(false) }
    LaunchedEffect(visible) { shown.targetState = visible }
    if (!shown.currentState && !shown.targetState && shown.isIdle) return
    val c = BnTheme.colors
    val view = LocalView.current
    LaunchedEffect(Unit) { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
    val density = LocalDensity.current
    // taken once on open: the panel stays put while it is open (Cover size / Grid-List change what's behind it)
    val a = remember { anchor.rect }
    var down by remember { mutableStateOf(true) }
    var fromRight by remember { mutableStateOf(false) }
    var room by remember { mutableStateOf(600.dp) }
    val provider = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val gap = with(density) { 10.dp.toPx() }
                val margin = with(density) { 8.dp.toPx() }
                val w = popupContentSize.width
                fromRight = a.center.x > windowSize.width / 2f
                val left = (if (fromRight) a.right - w else a.left).coerceIn(margin, (windowSize.width - w - margin).coerceAtLeast(margin))
                val below = windowSize.height - a.bottom
                val above = a.top
                down = below >= above
                room = with(density) { ((if (down) below else above) - gap - margin).coerceAtLeast(120f).toDp() }
                val top = if (down) a.bottom + gap else a.top - gap - popupContentSize.height
                return IntOffset(left.roundToInt(), top.roundToInt().coerceAtLeast(margin.roundToInt()))
            }
        }
    }
    if (scrim) Popup(onDismissRequest = onDismiss, properties = PopupProperties(focusable = false)) {
        AnimatedVisibility(shown, enter = fadeIn(tween(com.badnotes.ink.ui.components.BN_SHEET_MS)), exit = fadeOut(tween(120))) {
            Box(Modifier.fillMaxSize().background(c.scrim))
        }
    }
    val maxH = LocalConfiguration.current.screenHeightDp.dp
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        val origin = TransformOrigin(if (fromRight) 1f else 0f, if (down) 0f else 1f)
        AnimatedVisibility(
            shown,
            enter = fadeIn(tween(com.badnotes.ink.ui.components.BN_SHEET_MS, easing = BnMotion.Ease)) +
                scaleIn(tween(com.badnotes.ink.ui.components.BN_SHEET_MS, easing = BnMotion.Ease), BnMotion.POPOVER_START_SCALE, origin),
            exit = fadeOut(tween(120)) + scaleOut(tween(120), BnMotion.POPOVER_START_SCALE, origin),
        ) {
            // the editor's frosted card
            Column(
                Modifier.width(width).heightIn(max = minOf(room, maxH))
                    .bnFrosted(c)
                    .verticalScroll(rememberScrollState()).padding(padding),
                content = content,
            )
        }
    }
}

/**
 * One row of a list drawn as a single card (BadNotes' DecoratedSliver round a SliverList): the card's
 * top corners on the [first] row, its bottom corners on the [last], a divider between rows.
 */
fun Modifier.listSegment(first: Boolean, last: Boolean, surface: Color, line: Color, divider: Color, radius: Dp = BnRadius.card): Modifier =
    clip(RoundedCornerShape(if (first) radius else 0.dp, if (first) radius else 0.dp, if (last) radius else 0.dp, if (last) radius else 0.dp))
        .drawWithContent {
            val r = radius.toPx()
            val sw = 1.dp.toPx()
            val top = if (first) 0f else -r * 2
            val bottom = if (last) size.height else size.height + r * 2
            clipRect(0f, 0f, size.width, size.height) {
                drawRoundRect(surface, Offset(0f, top), Size(size.width, bottom - top), CornerRadius(r))
            }
            drawContent()
            // the outline and divider over the row, so a row with its own background keeps them
            clipRect(0f, 0f, size.width, size.height) {
                drawRoundRect(line, Offset(sw / 2, top + sw / 2), Size(size.width - sw, bottom - top - sw), CornerRadius(r), style = Stroke(sw))
            }
            if (!first) drawRect(divider, Offset(sw, 0f), Size(size.width - sw * 2, sw))
        }

/** A dashed tile that adds something (BadNotes `BnNewFolderTile` / `DashedAddTile`). */
@Composable
fun DashedAddTile(label: String, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onTap)
            .drawBehind {
                val sw = 1.5.dp.toPx()
                drawRoundRect(
                    Color(0xFFCFCEC8), Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), CornerRadius(14.dp.toPx()),
                    style = Stroke(sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))),
                )
            },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Lucide.Plus, null, Modifier.size(18.dp), tint = c.muted)
        Spacer(Modifier.height(6.dp))
        Text(label, style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.Medium))
    }
}

/**
 * A folder drawn as a notebook's cover in its colour, with two sheets and a tab behind it and its
 * icon in the middle (BadNotes `StackFolder`): a folder in a grid of notebooks.
 */
@Composable
fun StackFolder(style: FolderStyle, modifier: Modifier = Modifier) {
    val s = shadesOf(style)
    val icon = folderIconPath(style.icon)
    BoxWithConstraints(modifier) {
        val w = maxWidth
        val h = maxHeight
        val top = h * 0.06f
        val sheet = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 12.dp, bottomEnd = 12.dp)
        Box(Modifier.offset(x = w - w * 0.14f - w * 0.3f).size(w * 0.3f, top + 12.dp).background(s.back, RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)))
        Box(Modifier.padding(start = 8.dp, top = top, bottom = 8.dp).fillMaxSize().background(lerp(s.front, Color.Black, 0.04f), sheet))
        Box(Modifier.padding(start = 4.dp, top = top + 4.dp, end = 4.dp, bottom = 4.dp).fillMaxSize().background(s.front, sheet))
        Box(
            Modifier.padding(top = top + 8.dp, end = 8.dp).fillMaxSize()
                .shadow(4.dp, sheet, ambientColor = Color(0x1F000000), spotColor = Color(0x1F000000)).background(s.back, sheet),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.align(Alignment.CenterStart).width(10.dp).fillMaxHeight().background(Color(0x0F000000), RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp)))
            if (icon != null) {
                val chip = w * 0.3f
                Box(Modifier.size(chip).background(Color(0xB3FFFFFF), RoundedCornerShape(chip * 0.3f)), contentAlignment = Alignment.Center) {
                    BnPathIcon(icon, s.ink, size = chip * 0.5f, stroke = 2f)
                }
            }
        }
    }
}

/** A folder standing up: its tab, the back, a sheet peeking out and the front (BadNotes `StandingFolder`). */
@Composable
fun StandingFolder(style: FolderStyle, modifier: Modifier = Modifier) {
    val s = shadesOf(style)
    val icon = folderIconPath(style.icon)
    BoxWithConstraints(modifier) {
        val w = maxWidth
        val h = maxHeight
        val r = w * 0.09f
        Box(Modifier.offset(x = w * 0.06f).size(w * 0.4f, h * 0.1f).background(s.back, RoundedCornerShape(topStart = r * 0.8f, topEnd = r * 0.8f)))
        Box(Modifier.padding(top = h * 0.06f).fillMaxSize().background(s.back, RoundedCornerShape(r)))
        Box(
            Modifier.offset(x = w * 0.07f, y = h * 0.1f).size(w * 0.86f, h * 0.3f)
                .shadow(1.dp, RoundedCornerShape(r * 0.4f)).background(Color.White, RoundedCornerShape(r * 0.4f)),
        )
        Box(
            Modifier.padding(top = h * 0.18f).fillMaxSize()
                .shadow(3.dp, RoundedCornerShape(r), ambientColor = Color(0x14000000), spotColor = Color(0x14000000))
                .background(s.front, RoundedCornerShape(r)),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) BnPathIcon(icon, s.ink, size = maxOf(w * 0.28f, 14.dp), stroke = 2f)
        }
    }
}

/**
 * The sync button of the header (BadNotes `CloudStatusButton`): a still icon for the sync state
 * (no animation, so it never costs a frame while the desk scrolls), and a panel with Sync now.
 */
@Composable
fun CloudStatusButton(onSettings: () -> Unit) {
    val c = BnTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val anchor = remember { BnAnchor() }
    var open by remember { mutableStateOf(false) }
    val email by com.badnotes.ink.sync.CloudSync.email.collectAsState()
    val status by com.badnotes.ink.sync.CloudSync.status.collectAsState()
    val st = status.state
    val icon = when {
        email == null -> Lucide.CloudOff
        st == com.badnotes.ink.sync.CloudSync.State.SYNCING -> Lucide.CloudUpload
        st == com.badnotes.ink.sync.CloudSync.State.ERROR || st == com.badnotes.ink.sync.CloudSync.State.SIGN_IN -> Lucide.CloudAlert
        st == com.badnotes.ink.sync.CloudSync.State.OK -> Lucide.CloudCheck
        else -> Lucide.Cloud
    }
    val title = when {
        email == null -> "Not Syncing"
        st == com.badnotes.ink.sync.CloudSync.State.SYNCING -> "Syncing…"
        st == com.badnotes.ink.sync.CloudSync.State.SIGN_IN -> "Sign in again"
        st == com.badnotes.ink.sync.CloudSync.State.ERROR -> "Sync problem"
        else -> "Google Drive"
    }
    val caption = when {
        email == null -> "Only on this device"
        st == com.badnotes.ink.sync.CloudSync.State.SYNCING -> status.line
        status.lastSync > 0 -> "Synced " + android.text.format.DateUtils.getRelativeTimeSpanString(status.lastSync, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS)
        else -> email.orEmpty()
    }
    val tint = if (st == com.badnotes.ink.sync.CloudSync.State.ERROR || st == com.badnotes.ink.sync.CloudSync.State.SIGN_IN) c.danger else c.text2
    Box(
        Modifier.bnAnchor(anchor).size(40.dp).clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = "Cloud & backup status") { open = true },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, "Cloud & backup status", Modifier.size(20.dp), tint = tint) }
    HomePanel(open, anchor, { open = false }, width = 350.dp, padding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(c.accentTint).border(1.dp, c.hairline, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(24.dp), tint = if (tint == c.danger) c.danger else c.text)
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title, style = BnType.title.copy(color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold))
                Spacer(Modifier.height(2.dp))
                Text(caption, maxLines = 1, style = BnType.caption.copy(color = c.muted))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            when {
                email == null -> "Your notes are only on this device. Sign in to Google Drive to back them up and use them on your other devices."
                status.error != null && st != com.badnotes.ink.sync.CloudSync.State.SYNCING -> status.error.orEmpty()
                else -> "Your notes are kept in the “BadNotes Ink” folder of $email."
            },
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.sunkenSoft).padding(14.dp),
            style = BnType.body.copy(color = c.text2, fontWeight = FontWeight.Normal, lineHeight = 19.sp),
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val signedIn = email != null && st != com.badnotes.ink.sync.CloudSync.State.SIGN_IN
            Box(
                Modifier.weight(1f).height(44.dp).clip(CircleShape).background(c.accentTint).border(1.dp, c.accentTintBorder, CircleShape)
                    .clickable {
                        if (signedIn) { if (st != com.badnotes.ink.sync.CloudSync.State.SYNCING) com.badnotes.ink.sync.CloudSync.syncNow(context) }
                        else { open = false; onSettings() }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when { !signedIn -> "Sign In"; st == com.badnotes.ink.sync.CloudSync.State.SYNCING -> "Syncing…"; else -> "Sync Now" },
                    style = BnType.section.copy(color = c.text),
                )
            }
            Box(
                Modifier.height(44.dp).clip(CircleShape).background(c.surface).border(1.dp, c.hairline, CircleShape)
                    .clickable { open = false; onSettings() }.padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Settings", style = BnType.section.copy(color = c.text)) }
        }
    }
}

/** A tiny canvas dot grid, for board previews. */
@Composable
fun DotGrid(color: Color, step: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val g = step.toPx()
        var y = g
        while (y < size.height) {
            var x = g
            while (x < size.width) { drawCircle(color, 1.2.dp.toPx(), Offset(x, y)); x += g }
            y += g
        }
    }
}
