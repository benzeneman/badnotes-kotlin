package com.badnotes.ink.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.badnotes.ink.data.FolderStyle
import com.badnotes.ink.ui.components.BnPathIcon
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnArt
import com.badnotes.ink.ui.theme.InterFamily
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/*
 * BadNotes' long-press menus (home_menus.dart, preview_card.dart _NotebookMenu, desk.dart
 * _FolderMenu) and the New panel (new_note_button.dart, "Create something", design N01).
 */

/** BadNotes' lifted-menu barrier (0x7A16161A). */
private val LiftScrim = Color(0x7A16161A)
private val ShadowFloating = Color(0x2E000000)

/** A full-window layer over everything, without the platform's own dimming. */
@Composable
private fun FullWindow(onBack: () -> Unit, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onBack,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w ->
            LaunchedEffect(w) { w.setDimAmount(0f) }
        }
        content()
    }
}

/** The lifted item's silhouette for the accent ring and shadow. */
enum class LiftOutline { Cover, FolderTile, FolderCard, Box }

/**
 * The ring path in an item of [size]. A cover leaves its spine (left) side open unless [closed];
 * a folder follows its tab and back.
 */
private fun liftPath(o: LiftOutline, size: Size, d: androidx.compose.ui.unit.Density, closed: Boolean): Path = with(d) {
    val w = size.width
    val h = size.height
    val path = Path()
    fun round(l: Float, t: Float, r: Float, b: Float, tl: Float, tr: Float, br: Float, bl: Float) = path.addRoundRect(
        RoundRect(l, t, r, b, CornerRadius(tl), CornerRadius(tr), CornerRadius(br), CornerRadius(bl)),
    )
    when (o) {
        LiftOutline.Cover -> {
            val r = 12.dp.toPx()
            if (closed) round(0f, 0f, w, h, 4.dp.toPx(), r, r, 4.dp.toPx())
            else {
                path.moveTo(0f, 0f)
                path.lineTo(w - r, 0f)
                path.arcTo(androidx.compose.ui.geometry.Rect(w - 2 * r, 0f, w, 2 * r), -90f, 90f, false)
                path.lineTo(w, h - r)
                path.arcTo(androidx.compose.ui.geometry.Rect(w - 2 * r, h - 2 * r, w, h), 0f, 90f, false)
                path.lineTo(0f, h)
            }
        }
        LiftOutline.FolderTile -> {
            round(0f, 0f, 64.dp.toPx(), 20.dp.toPx(), 10.dp.toPx(), 10.dp.toPx(), 0f, 0f)
            round(0f, 12.dp.toPx(), w, h, 0f, 12.dp.toPx(), 12.dp.toPx(), 12.dp.toPx())
        }
        LiftOutline.FolderCard -> {
            // StackFolder: a 3:4 folder above its name; tab at 56–86 % of the width, back from 6 %
            val fh = minOf(h, w * 4f / 3f)
            val top = fh * 0.06f
            round(w * 0.56f, 0f, w * 0.86f, top + 12.dp.toPx(), 8.dp.toPx(), 8.dp.toPx(), 0f, 0f)
            round(0f, top, w, fh, 6.dp.toPx(), 12.dp.toPx(), 12.dp.toPx(), 6.dp.toPx())
        }
        LiftOutline.Box -> path.addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(12.dp.toPx())))
    }
    path
}

/**
 * BadNotes `showLiftedMenu`: the page dims, the pressed item ([lifted], drawn over its own place
 * [anchor], window coordinates) lifts with an accent ring and turns [tilt]°, and the menu opens
 * beside it, [raise] above the item's top or as high as needed to fit. [content] gets `close`,
 * which closes the menu and then runs what it is given.
 */
@Composable
private fun LiftedMenu(
    anchor: Rect,
    onDismiss: () -> Unit,
    lifted: (@Composable () -> Unit)?,
    width: Dp = 300.dp,
    tilt: Float = -3f,
    raise: Dp = 150.dp,
    outline: LiftOutline = LiftOutline.Cover,
    content: @Composable ColumnScope.(close: (() -> Unit) -> Unit) -> Unit,
) {
    val p = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { p.animateTo(1f, tween(BnMotion.NORMAL + 40, easing = BnMotion.Ease)) }
    val close: (() -> Unit) -> Unit = { then ->
        if (!closing) {
            closing = true
            scope.launch {
                p.animateTo(0f, tween(BnMotion.FAST, easing = BnMotion.Ease))
                onDismiss()
                then()
            }
        }
    }
    val c = BnTheme.colors
    FullWindow({ close {} }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val box = constraints
            val density = LocalDensity.current
            val gap = with(density) { 28.dp.toPx() }
            val margin = with(density) { 12.dp.toPx() }
            val widthPx = with(density) { width.toPx() }
            val right = anchor.right + gap + widthPx <= box.maxWidth - margin
            val left = if (right) anchor.right + gap else max(margin, anchor.left - gap - widthPx)
            val raisePx = with(density) { raise.toPx() }

            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = p.value }.background(LiftScrim)
                    .clickable(remember { MutableInteractionSource() }, null) { close {} },
            )
            if (lifted != null) {
                val accent = c.accent
                val w = with(density) { anchor.width.toDp() }
                val h = with(density) { anchor.height.toDp() }
                Box(
                    Modifier.offset { IntOffset(anchor.left.roundToInt(), anchor.top.roundToInt()) }
                        .size(w, h)
                        .graphicsLayer {
                            val t = p.value
                            rotationZ = tilt * t
                            scaleX = 1f + 0.04f * t
                            scaleY = 1f + 0.04f * t
                        }
                        .shadow(24.dp, GenericShape { sz, _ -> addPath(liftPath(outline, sz, density, closed = true)) }, clip = false, ambientColor = Color(0x40000000), spotColor = Color(0x40000000))
                        .drawBehind {
                            // a 6 dp stroke centred on the edge: the item covers the inner half, 3 dp shows outside
                            drawPath(liftPath(outline, size, this, closed = false), accent, style = Stroke(6.dp.toPx(), join = StrokeJoin.Round))
                        },
                ) { lifted() }
            }
            val shape = RoundedCornerShape(22.dp)
            Layout(
                content = {
                    Column(
                        Modifier
                            .graphicsLayer {
                                val t = p.value
                                alpha = t
                                scaleX = BnMotion.POPOVER_START_SCALE + (1f - BnMotion.POPOVER_START_SCALE) * t
                                scaleY = scaleX
                                transformOrigin = TransformOrigin(if (right) 0f else 1f, 0.5f)
                            }
                            .shadow(14.dp, shape, ambientColor = ShadowFloating, spotColor = ShadowFloating)
                            .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)
                            .clickable(remember { MutableInteractionSource() }, null) {}
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) { content(close) }
                },
                modifier = Modifier.fillMaxSize(),
            ) { measurables, cons ->
                val wPx = widthPx.roundToInt()
                val maxH = (cons.maxHeight - 2 * margin).roundToInt().coerceAtLeast(0)
                val pl = measurables[0].measure(Constraints(minWidth = wPx, maxWidth = wPx, maxHeight = maxH))
                val top = (anchor.top - raisePx).coerceIn(margin, max(margin, cons.maxHeight - pl.height - margin))
                layout(cons.maxWidth, cons.maxHeight) { pl.place(left.roundToInt(), top.roundToInt()) }
            }
        }
    }
}

/** One of the square quick actions along the top of a long-press menu (64 tall, r14). */
@Composable
fun RowScope.HoldQuickAction(icon: ImageVector, label: String, onTap: () -> Unit, active: Boolean = false) {
    val c = BnTheme.colors
    val fg = if (active) c.accentStrong else c.text
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.weight(1f).height(64.dp).clip(shape).background(if (active) c.accentTint else c.sunkenSoft).clickable(onClick = onTap),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = fg)
        Spacer(Modifier.height(5.dp))
        Text(label, maxLines = 1, style = BnType.micro.copy(color = fg, fontWeight = FontWeight.SemiBold))
    }
}

/** A 44 dp row of a long-press menu: an 18 dp icon, the label, an optional trailing part. */
@Composable
fun HoldMenuRow(
    icon: ImageVector,
    label: String,
    onTap: (() -> Unit)?,
    destructive: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = BnTheme.colors
    val fg = if (destructive) c.danger else c.text
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
            .clickable(enabled = onTap != null) { onTap?.invoke() }.padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (destructive) c.danger else c.text2)
        Spacer(Modifier.width(14.dp))
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.bodyLarge.copy(color = fg))
        trailing?.invoke()
    }
}

@Composable
private fun MenuDivider(vertical: Dp) {
    Box(Modifier.fillMaxWidth().padding(vertical = vertical, horizontal = 4.dp).height(1.dp).background(BnTheme.colors.divider))
}

/** BadNotes' size label: "812 B", "185 KB", "2.4 MB". */
fun noteSizeLabel(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> "${(bytes / 1024.0).roundToInt()} KB"
    else -> {
        val tenths = (bytes / 1024.0 / 1024.0 * 10).roundToInt()
        "${tenths / 10}.${tenths % 10} MB"
    }
}

/**
 * A notebook's long-press menu (BadNotes `_NotebookMenu`): Star / Share / Copy / Select, then
 * Open, Rename note, Change cover, Lock, Tags, Move note, Export as PDF, Move to Trash, and
 * [footer] ("185 KB · edited yesterday, 11:40 pm"). [lifted] is the cover, drawn over [anchor]
 * (the cover's bounds in the window). Star toggles in place; the others close the menu first.
 * Null callbacks hide their row.
 */
@Composable
fun NotebookHoldMenu(
    anchor: Rect,
    starred: Boolean,
    footer: String,
    onDismiss: () -> Unit,
    onStar: () -> Unit,
    onShare: (() -> Unit)?,
    onCopy: (() -> Unit)?,
    onSelect: () -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onChangeCover: () -> Unit,
    onMove: () -> Unit,
    onTrash: () -> Unit,
    onTags: (() -> Unit)? = null,
    onLock: (() -> Unit)? = null,
    lockLabel: String = "Lock notebook",
    locked: Boolean = false,
    onChangePassword: (() -> Unit)? = null,
    onExportPdf: (() -> Unit)? = null,
    lifted: (@Composable () -> Unit)? = null,
) {
    val c = BnTheme.colors
    LiftedMenu(anchor, onDismiss, lifted) { close ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HoldQuickAction(Lucide.Star, if (starred) "Starred" else "Star", onStar, active = starred)
            if (onShare != null) HoldQuickAction(Lucide.Upload, "Share", { close(onShare) })
            if (onCopy != null) HoldQuickAction(Lucide.Copy, "Copy", { close(onCopy) })
            HoldQuickAction(Lucide.CircleCheck, "Select", { close(onSelect) })
        }
        MenuDivider(8.dp)
        HoldMenuRow(Lucide.BookOpen, "Open", { close(onOpen) })
        HoldMenuRow(Lucide.Pencil, "Rename note", { close(onRename) })
        HoldMenuRow(Lucide.Palette, "Change cover", { close(onChangeCover) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val edge = c.text.copy(alpha = 0.5f)
                for (col in listOf(Color(0xFFF08A5D), BnArt.lavender, Color.White)) {
                    val s = RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 4.dp, bottomEnd = 4.dp)
                    Box(Modifier.size(14.dp, 18.dp).background(col, s).border(1.dp, edge, s))
                }
            }
        }
        if (onLock != null) HoldMenuRow(if (locked) Lucide.LockOpen else Lucide.Lock, if (locked) "Remove lock" else lockLabel, { close(onLock) })
        if (locked && onChangePassword != null) HoldMenuRow(Lucide.Lock, "Change password", { close(onChangePassword) })
        if (onTags != null) HoldMenuRow(Lucide.Tag, "Tags", { close(onTags) })
        HoldMenuRow(Lucide.FolderInput, "Move note", { close(onMove) }) {
            Icon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = c.muted)
        }
        if (onExportPdf != null) HoldMenuRow(Lucide.FileText, "Export as PDF", { close(onExportPdf) })
        MenuDivider(6.dp)
        HoldMenuRow(Lucide.Trash, "Move to Trash", { close(onTrash) }, destructive = true)
        if (footer.isNotEmpty()) Text(
            footer, Modifier.padding(start = 10.dp, top = 8.dp, end = 10.dp, bottom = 4.dp),
            style = BnType.micro.copy(color = c.muted),
        )
    }
}

/**
 * A folder's long-press menu (BadNotes `_FolderMenu`): the folder's glyph, name and [summary],
 * Open, Edit folder, Folder color (six presets, its custom colour, and "+" for any colour),
 * Add to / Remove from Favorites, Lock, Delete folder. [onColor] gets a preset key
 * ("lavender", "peach", …); [onCustomColor] an ARGB colour from the palette.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FolderHoldMenu(
    anchor: Rect,
    name: String,
    summary: String,
    style: FolderStyle,
    starred: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onColor: (String) -> Unit,
    onCustomColor: (Int) -> Unit,
    onStar: () -> Unit,
    onDelete: () -> Unit,
    onLock: (() -> Unit)? = null,
    lockLabel: String = "Lock folder",
    locked: Boolean = false,
    onChangePassword: (() -> Unit)? = null,
    lifted: (@Composable () -> Unit)? = null,
    outline: LiftOutline = LiftOutline.FolderTile,
) {
    val c = BnTheme.colors
    var palette by remember { mutableStateOf<Rect?>(null) }
    LiftedMenu(anchor, onDismiss, lifted, width = 310.dp, tilt = -2f, raise = 12.dp, outline = outline) { close ->
        val shades = shadesOf(style)
        Row(Modifier.padding(start = 8.dp, top = 6.dp, end = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).background(shades.front, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                val icon = folderIconPath(style.icon)
                if (icon != null) BnPathIcon(icon, shades.ink, size = 17.dp)
                else Icon(Lucide.Folder, null, Modifier.size(17.dp), tint = shades.ink)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.section.copy(color = c.text))
                if (summary.isNotEmpty()) Text(summary, style = BnType.micro.copy(color = c.muted))
            }
        }
        HoldMenuRow(Lucide.FolderOpen, "Open", { close(onOpen) })
        HoldMenuRow(Lucide.Pencil, "Edit folder", { close(onEdit) })
        Text(
            "Folder color", Modifier.padding(start = 10.dp, top = 10.dp, end = 10.dp, bottom = 8.dp),
            style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.Medium),
        )
        FlowRow(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            for ((key, s) in FolderColors) {
                MenuColorDot(s.back, selected = style.custom == null && style.color == key) { onColor(key) }
            }
            style.custom?.let { MenuColorDot(Color(it), selected = true) {} }
            MenuAddDot { palette = it }
        }
        HoldMenuRow(Lucide.Star, if (starred) "Remove from Favorites" else "Add to Favorites", { close(onStar) })
        if (onLock != null) HoldMenuRow(if (locked) Lucide.LockOpen else Lucide.Lock, if (locked) "Remove lock" else lockLabel, { close(onLock) })
        if (locked && onChangePassword != null) HoldMenuRow(Lucide.Lock, "Change password", { close(onChangePassword) })
        MenuDivider(6.dp)
        HoldMenuRow(Lucide.Trash, "Delete folder", { close(onDelete) }, destructive = true)
    }
    palette?.let { at ->
        ColorPalettePopover(at, "Folder color", style.custom, onDismiss = { palette = null }) { onCustomColor(it) }
    }
}

/** BadNotes `BnColorDot`: [size] swatch in a 4 dp padded slot; chosen = 2 dp surface + accent ring to 3.5 dp. */
@Composable
private fun MenuColorDot(color: Color, selected: Boolean, size: Dp = 30.dp, onTap: () -> Unit) {
    val c = BnTheme.colors
    val pale = kotlin.math.abs(color.luminance() - c.surface.luminance()) < 0.12f
    val surface = c.surface
    val accent = c.accent
    val line = c.hairline
    Box(
        Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onTap).padding(4.dp).size(size)
            .drawBehind {
                val r = this.size.minDimension / 2
                if (selected) {
                    drawCircle(accent, r + 3.5.dp.toPx())
                    drawCircle(surface, r + 2.dp.toPx())
                }
                drawCircle(color, r)
                if (pale) drawCircle(line, r - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
            },
    )
}

/** The dashed "+" that opens the full palette; gives its bounds in the window. */
@Composable
private fun MenuAddDot(size: Dp = 30.dp, onTap: (Rect) -> Unit) {
    val c = BnTheme.colors
    var at by remember { mutableStateOf(Rect.Zero) }
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 5f)) }
    val stroke = c.faint
    Box(
        Modifier.clickable(remember { MutableInteractionSource() }, null) { onTap(at) }.padding(4.dp).size(size)
            .onGloballyPositioned { at = it.boundsInWindow() }
            .drawBehind { drawCircle(stroke, this.size.minDimension / 2 - 0.75.dp.toPx(), style = Stroke(1.5.dp.toPx(), pathEffect = dash)) },
        contentAlignment = Alignment.Center,
    ) { Icon(Lucide.Plus, null, Modifier.size(14.dp), tint = c.text2) }
}

/** The colour panel's swatches (8 × 4): pastels, vivid, deep, greys. */
private val PaletteRows: List<List<Long>> = listOf(
    listOf(0xFFFFD6DA, 0xFFFFE0C7, 0xFFFFF2B8, 0xFFD9F5D2, 0xFFC9F2F0, 0xFFD7E9FF, 0xFFEBDDFF, 0xFFFFDDF1),
    listOf(0xFFF14B4B, 0xFFFF8A2B, 0xFFFFC21A, 0xFF3CC85A, 0xFF2BB7C9, 0xFF3E8EF7, 0xFFAB6CF2, 0xFFF25AAE),
    listOf(0xFFB3261E, 0xFFB4501C, 0xFFB07A0C, 0xFF1E7D32, 0xFF136F7E, 0xFF2A55B8, 0xFF6B3BB0, 0xFFA0357A),
    listOf(0xFFFFFFFF, 0xFFE6E6E6, 0xFFA6A6A6, 0xFF5E5E5E, 0xFF000000),
)

/** BadNotes' ColorPanel as the folder menu opens it: a title and 22 dp swatches on a 36 dp grid. */
@Composable
private fun ColorPalettePopover(anchor: Rect, title: String, current: Int?, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val c = BnTheme.colors
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) { p.animateTo(1f, tween(BnMotion.NORMAL, easing = BnMotion.Ease)) }
    FullWindow(onDismiss) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val box = constraints
            val density = LocalDensity.current
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss))
            val shape = RoundedCornerShape(20.dp)
            Layout(
                content = {
                    Column(
                        Modifier.graphicsLayer {
                            alpha = p.value
                            scaleX = BnMotion.POPOVER_START_SCALE + (1f - BnMotion.POPOVER_START_SCALE) * p.value
                            scaleY = scaleX
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                            .shadow(14.dp, shape, ambientColor = ShadowFloating, spotColor = ShadowFloating)
                            .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)
                            .clickable(remember { MutableInteractionSource() }, null) {}
                            .padding(16.dp),
                    ) {
                        Text(title, style = BnType.title.copy(color = c.text))
                        Spacer(Modifier.height(10.dp))
                        for (row in PaletteRows) Row {
                            for (v in row) {
                                val col = Color(v)
                                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                    MenuColorDot(col, selected = current != null && Color(current) == col, size = 22.dp) {
                                        onPick(v.toInt()); onDismiss()
                                    }
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) { ms, cons ->
                val pl = ms[0].measure(Constraints(maxWidth = cons.maxWidth, maxHeight = cons.maxHeight))
                val m = with(density) { 8.dp.toPx() }
                val g = with(density) { 10.dp.toPx() }
                val x = anchor.left.coerceIn(m, max(m, box.maxWidth - pl.width - m))
                val below = anchor.bottom + g
                val y = if (below + pl.height <= cons.maxHeight - m) below else max(m, anchor.top - g - pl.height)
                layout(cons.maxWidth, cons.maxHeight) { pl.place(x.roundToInt(), y.roundToInt()) }
            }
        }
    }
}

/**
 * BadNotes' New panel ("Create something", 340 wide as on the tablet), opened by [anchor] (window bounds of the
 * New button): Notebook, Quick note, Folder, Whiteboard tiles, then Import PDF, Import image,
 * Take photo and Scan documents rows. Null callbacks hide their tile or row. Each choice closes
 * the panel first.
 */
@Composable
fun CreateSomethingPopover(
    anchor: Rect,
    onDismiss: () -> Unit,
    onNotebook: () -> Unit,
    onQuickNote: (() -> Unit)?,
    onFolder: (() -> Unit)?,
    onWhiteboard: (() -> Unit)?,
    onImportPdf: (() -> Unit)?,
    onImportImage: (() -> Unit)?,
    onTakePhoto: (() -> Unit)?,
    onScan: (() -> Unit)? = null,
) {
    val c = BnTheme.colors
    val p = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { p.animateTo(1f, tween(BnMotion.NORMAL, easing = BnMotion.Ease)) }
    val pick: (() -> Unit) -> () -> Unit = { action ->
        {
            if (!closing) {
                closing = true
                scope.launch { p.animateTo(0f, tween(BnMotion.FAST, easing = BnMotion.Ease)); onDismiss(); action() }
            }
        }
    }
    val dismiss = pick {}
    FullWindow(dismiss) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val box = constraints
            val density = LocalDensity.current
            val gap = with(density) { 10.dp.toPx() }
            val margin = with(density) { 8.dp.toPx() }
            val fromRight = anchor.center.x > box.maxWidth / 2f
            val down = box.maxHeight - anchor.bottom >= anchor.top
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = p.value }.background(c.scrim)
                    .clickable(remember { MutableInteractionSource() }, null, onClick = dismiss),
            )
            val shape = RoundedCornerShape(24.dp)
            Layout(
                content = {
                    Column(
                        Modifier.graphicsLayer {
                            alpha = p.value
                            scaleX = BnMotion.POPOVER_START_SCALE + (1f - BnMotion.POPOVER_START_SCALE) * p.value
                            scaleY = scaleX
                            transformOrigin = TransformOrigin(if (fromRight) 1f else 0f, if (down) 0f else 1f)
                        }
                            .shadow(14.dp, shape, ambientColor = ShadowFloating, spotColor = ShadowFloating)
                            .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape)
                            .clickable(remember { MutableInteractionSource() }, null) {}
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        Text("Create something", style = BnType.title.copy(color = c.text))
                        Spacer(Modifier.height(12.dp))
                        val tiles = buildList<NewTileSpec> {
                            add(NewTileSpec(Lucide.Notebook, "Notebook", "Pick a cover & paper", Color(0xFFEEF0F8), pick(onNotebook)))
                            if (onQuickNote != null) add(NewTileSpec(Lucide.StickyNote, "Quick note", "Pins to your board", BnArt.noteButter, pick(onQuickNote)))
                            if (onFolder != null) add(NewTileSpec(Lucide.Folder, "Folder", "Group your notebooks", Color(0xFFECE7FB), pick(onFolder)))
                            if (onWhiteboard != null) add(NewTileSpec(Lucide.Pencil, "Whiteboard", "Endless canvas", Color(0xFFE3EDFB), pick(onWhiteboard)))
                        }
                        for (i in tiles.indices step 2) {
                            if (i > 0) Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                NewTile(tiles[i])
                                if (i + 1 < tiles.size) NewTile(tiles[i + 1]) else Spacer(Modifier.weight(1f))
                            }
                        }
                        Box(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp).height(1.5.dp).background(c.divider))
                        if (onImportPdf != null) NewRow(Lucide.FileText, "Import PDF", "Or a notebook file", pick(onImportPdf))
                        if (onImportImage != null) NewRow(Lucide.Image, "Import image", "A notebook starting with a picture", pick(onImportImage))
                        if (onTakePhoto != null) NewRow(Lucide.Camera, "Take photo", "With the camera", pick(onTakePhoto))
                        if (onScan != null) NewRow(Lucide.ScanLine, "Scan documents", "Board, notes, documents", pick(onScan))
                    }
                },
                modifier = Modifier.fillMaxSize(),
            ) { ms, cons ->
                val w = (with(density) { 380.dp.toPx() }).coerceAtMost(cons.maxWidth - 2 * margin).roundToInt()
                val room = ((if (down) cons.maxHeight - anchor.bottom else anchor.top) - gap - margin).roundToInt().coerceAtLeast(0)
                val pl = ms[0].measure(Constraints(minWidth = w, maxWidth = w, maxHeight = room))
                val x = (if (fromRight) anchor.right - w else anchor.left).coerceIn(margin, max(margin, cons.maxWidth - w - margin))
                val y = if (down) anchor.bottom + gap else anchor.top - gap - pl.height
                layout(cons.maxWidth, cons.maxHeight) { pl.place(x.roundToInt(), y.roundToInt()) }
            }
        }
    }
}

private class NewTileSpec(val icon: ImageVector, val label: String, val caption: String, val color: Color, val onTap: () -> Unit)

/** A 92 dp pastel tile of the New panel (artwork: the same in light and dark). */
@Composable
private fun RowScope.NewTile(t: NewTileSpec) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(18.dp)
    val ink = Color(0xFF1C1C1E)
    Column(
        Modifier.weight(1f).height(92.dp).clip(shape).background(t.color).border(1.dp, c.hairline, shape)
            .clickable(onClick = t.onTap).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(t.icon, null, Modifier.size(22.dp), tint = ink)
        Column {
            Text(
                t.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = InterFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = ink),
            )
            Text(
                t.caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFamily = InterFamily, fontSize = 11.sp, color = c.text2),
            )
        }
    }
}

/** A 52 dp row of the New panel: an icon in a soft square, a label and a caption. */
@Composable
private fun NewRow(icon: ImageVector, label: String, caption: String, onTap: () -> Unit) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onTap).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).background(c.sunkenSoft, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = c.text)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = BnType.bodyLarge.copy(color = c.text, fontWeight = FontWeight.SemiBold))
            Text(caption, style = BnType.micro.copy(color = c.muted, fontWeight = FontWeight.Normal))
        }
    }
}
