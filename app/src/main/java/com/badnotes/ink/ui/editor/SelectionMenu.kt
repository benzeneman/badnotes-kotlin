package com.badnotes.ink.ui.editor

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.LineWeight
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Polyline
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.badnotes.ink.engine.Selection
import com.badnotes.ink.model.ShapeItem
import com.badnotes.ink.model.StickyItem
import com.badnotes.ink.model.TextItem
import com.badnotes.ink.model.Tool
import com.badnotes.ink.model.ToolState
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.BnAppleMenu
import com.badnotes.ink.ui.components.BnMenuDivider
import com.badnotes.ink.ui.components.BnMenuEntry
import com.badnotes.ink.ui.components.BnMenuItem
import com.badnotes.ink.ui.components.BnPathIcon
import com.badnotes.ink.ui.components.BnToolPanel
import com.badnotes.ink.ui.components.bnAnchor
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlin.math.roundToInt

/** Actions of the floating selection menu. */
class SelectionActions(
    val color: (Int) -> Unit,
    val cut: () -> Unit,
    val copy: () -> Unit,
    val duplicate: () -> Unit,
    val delete: () -> Unit,
    val paste: () -> Unit,
    val front: () -> Unit,
    val back: () -> Unit,
    val lock: () -> Unit,
    val toText: () -> Unit,
    val screenshot: () -> Unit,
    /** The full-screen Take Screenshot, starting from the selection. */
    val screenFrame: () -> Unit = screenshot,
    val selectAll: () -> Unit,
    val done: () -> Unit,
    /** "Resize / rotate": show the box with handles instead of the lasso loop. */
    val handles: () -> Unit,
    /** "Resize": the selection this many times as big. */
    val scale: (Float) -> Unit,
    /** Sticky note paper colour. */
    val noteColor: (Int) -> Unit,
    /** Opens the crop screen for the selected picture. */
    val crop: () -> Unit,
    /** Restyles the selected shapes. */
    val shapeStyle: ((com.badnotes.ink.model.ShapeStyle) -> com.badnotes.ink.model.ShapeStyle) -> Unit,
    /** Shape editor on ("Edit shape") or off (back to the lasso). */
    val setEditor: (Boolean) -> Unit,
    /** "Change shape": another closed shape in the same box. */
    val changeShape: (com.badnotes.ink.model.ShapeKind) -> Unit,
    /** A selected text box: its colour, size and format. */
    val restyleText: (Int, Float, com.badnotes.ink.model.TextFormat) -> Unit,
    /** The tools (for the saved colours and the text bar). */
    val tools: ToolState,
    val setTools: (ToolState) -> Unit,
    /** "Edit Text": types into the selected text box or sticky note. */
    val editText: (() -> Unit)? = null,
    /** Some of the strokes were written during a recording: play it from there. */
    val play: (() -> Unit)? = null,
    /** Folds the selected sticky note down, or opens it. */
    val collapse: () -> Unit = {},
)

private enum class SelPanel { Color, Stroke, Resize }

/** Where the selection bar's panels open from. */
private class SelAnchors {
    val dot = BnAnchor()
    val stroke = BnAnchor()
    val resize = BnAnchor()
    val more = BnAnchor()
    val text = SubBarAnchors()
}

/**
 * BadNotes' selection bar: a white bar under the selection (above it when there is no room)
 * with its colour, stroke settings, Edit shape, the text bar for a text box, Resize, then Cut,
 * Copy, Duplicate, Screenshot, Delete and the ⋯ menu. Fades in when the lasso closes.
 */
@Composable
fun SelectionMenu(sel: Selection, session: EditorSession, viewTick: Int, canPaste: Boolean, a: SelectionActions) {
    val c = BnTheme.colors
    val st = remember(viewTick, sel) { session.viewport.state }
    // the box with the handles on screen (turned corners included), not the lasso loop
    val ox = session.doc.pageLeft(sel.page)
    val oy = sel.page.top
    val k = sel.frame.corners()
    var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
    for (i in 0 until 4) {
        val x = st.docToScreenX(ox + k[2 * i]); val y = st.docToScreenY(oy + k[2 * i + 1])
        l = minOf(l, x); r = maxOf(r, x); t = minOf(t, y); b = maxOf(b, y)
    }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(BnMotion.FAST, easing = BnMotion.Ease)) }
    val anchors = remember { SelAnchors() }
    var panel by remember { mutableStateOf<SelPanel?>(null) }
    var textPanel by remember { mutableStateOf<ToolPanel?>(null) }
    var more by remember { mutableStateOf(false) }
    var extras by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }

    val note = sel.single as? StickyItem
    val text = (sel.single as? TextItem)?.takeIf { sel.items.isEmpty() && sel.objects.size == 1 }
    val shapes = sel.objects.filterIsInstance<ShapeItem>()
    val single = sel.single
    val oneShape = (single as? ShapeItem)?.takeIf { sel.items.isEmpty() && sel.objects.size == 1 }
    val dotColor: Int? = when {
        text != null -> null
        note != null -> note.color
        else -> (sel.items.map { it.color } + shapes.map { it.style.color } + sel.objects.filterIsInstance<TextItem>().map { it.color })
            .groupingBy { it or 0xFF000000.toInt() }.eachCount().maxByOrNull { it.value }?.key
    }
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.layout { m, cons ->
            val margin = 8.dp.roundToPx()
            val p = m.measure(cons.copy(minWidth = 0, minHeight = 0, maxWidth = (cons.maxWidth - 2 * margin).coerceAtLeast(0)))
            layout(p.width, p.height) {
                val h = cons.maxHeight
                var top = b + 66.dp.toPx()
                if (top + p.height > h - margin) {
                    top = t - p.height - 12.dp.toPx()
                    // no room above either: at the bottom, over the selection
                    if (top < 64.dp.toPx()) top = (h - p.height - 24.dp.roundToPx()).toFloat()
                }
                val left = (l + r) / 2f - p.width / 2f
                p.place(
                    left.roundToInt().coerceIn(margin, maxOf(margin, cons.maxWidth - p.width - margin)),
                    top.roundToInt().coerceIn(margin, maxOf(margin, h - p.height - margin)),
                )
            }
        }
            .graphicsLayer { this.alpha = alpha.value }
            .shadow(4.dp, shape, ambientColor = Color(0x73000000), spotColor = Color(0x73000000))
            .background(c.surface, shape)
            .padding(4.dp),
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (sel.locked) {
                SelChip("Unlock", Icons.Outlined.LockOpen, a.lock)
            } else {
                if (dotColor != null) SelColorDot(Color(dotColor), Modifier.bnAnchor(anchors.dot)) { panel = SelPanel.Color }
                if (shapes.isNotEmpty()) SelChip("Stroke settings", Icons.Outlined.LineWeight, { panel = SelPanel.Stroke }, Modifier.bnAnchor(anchors.stroke))
                if (oneShape != null) SelChip("Edit shape", Icons.Outlined.Polyline, { a.setEditor(!sel.editor) }, selected = sel.editorShape != null)
                if (text != null) {
                    val ts = a.tools.copy(tool = Tool.TEXT, textFormat = text.format).withColor(text.color).withSize(text.size)
                    TextBarChips(ts, { p, _ -> textPanel = p }, anchors.text)
                }
                if (note != null && (note.collapsed || (sel.items.isEmpty() && sel.objects.size == 1))) {
                    SelChip(if (note.collapsed) "Expand" else "Collapse", if (note.collapsed) Icons.Outlined.OpenInFull else Icons.Outlined.CloseFullscreen, a.collapse)
                }
                if (note == null && text == null) SelChip("Resize", Icons.Outlined.CropFree, { panel = SelPanel.Resize }, Modifier.bnAnchor(anchors.resize))
                Box(Modifier.padding(6.dp).size(1.dp, 22.dp).background(c.divider))
                SelChip("Cut", Icons.Filled.ContentCut, a.cut)
                SelChip("Copy", Icons.Outlined.ContentCopy, a.copy)
                SelChip("Duplicate", Icons.Outlined.LibraryAdd, a.duplicate)
                SelChip("Screenshot", Icons.Outlined.CenterFocusStrong, a.screenshot)
                SelChip("Delete", Icons.Outlined.DeleteOutline, a.delete, tint = c.danger)
            }
            SelChip("More", Icons.Filled.MoreHoriz, { more = true }, Modifier.bnAnchor(anchors.more))
        }
    }

    // ---- panels ----
    val close = { panel = null }
    val pinned = rememberUpdatedState(a.tools.pinnedColors)
    val toolsNow = rememberUpdatedState(a.tools)
    val actionsNow = rememberUpdatedState(a)
    val shapesNow = rememberUpdatedState(shapes)
    val fillNow = rememberUpdatedState(
        shapes.firstOrNull()?.let { first ->
            FillControl(
                first.style.fill != 0, if (first.style.fill != 0) (first.style.fill ushr 24) / 255f else 0.25f,
                setOn = { on -> actionsNow.value.shapeStyle { it.copy(fill = if (on) com.badnotes.ink.model.withAlpha(it.color, 0.25f) else 0) } },
                setOpacity = { v -> actionsNow.value.shapeStyle { if (it.fill == 0) it else it.copy(fill = com.badnotes.ink.model.withAlpha(it.color, v)) } },
            )
        },
    )
    val setPinned: (List<Int>) -> Unit = { list -> actionsNow.value.setTools(toolsNow.value.copy(pinnedColors = list)) }
    BnToolPanel(panel == SelPanel.Color, anchors.dot, close) {
        if (note != null) {
            selectionColorPage("Change Color", note.color, com.badnotes.ink.model.Palette.sticky, pinned, setPinned, { actionsNow.value.noteColor(it) }, mutableStateOf(null))
        } else {
            selectionColorPage("Color", dotColor, com.badnotes.ink.model.BarColors.presetsFor(Tool.FOUNTAIN), pinned, setPinned, { col ->
                val act = actionsNow.value
                act.color(col)
                if (shapesNow.value.isNotEmpty()) act.shapeStyle {
                    it.copy(color = col, fill = if (it.fill != 0) com.badnotes.ink.model.withAlpha(col, (it.fill ushr 24) / 255f) else 0)
                }
            }, fillNow)
        }
    }
    val styleNow = rememberUpdatedState(shapes.firstOrNull()?.style ?: com.badnotes.ink.model.ShapeStyle(0xFF000000.toInt(), 2f))
    BnToolPanel(panel == SelPanel.Stroke, anchors.stroke, close) {
        selectionStrokePage(styleNow) { f -> actionsNow.value.shapeStyle { s -> f(s).copy(color = s.color, fill = s.fill) } }
    }
    BnToolPanel(panel == SelPanel.Resize, anchors.resize, close) { selectionResizePage { actionsNow.value.scale(it) } }
    if (text != null) {
        val ts = a.tools.copy(tool = Tool.TEXT, textFormat = text.format).withColor(text.color).withSize(text.size)
        val tp = textPanel
        SelectedTextPanels(
            tp,
            when (tp) {
                ToolPanel.TextSize -> anchors.text.size
                ToolPanel.TextFont -> anchors.text.textFont
                ToolPanel.TextStyle -> anchors.text.tune
                ToolPanel.TextAlign -> anchors.text.textAlign
                ToolPanel.TextList -> anchors.text.textList
                ToolPanel.TextBox -> anchors.text.textBox
                else -> anchors.text.color
            },
            { textPanel = null },
            ts,
        ) { n ->
            if (n.pinnedColors != a.tools.pinnedColors) a.setTools(a.tools.copy(pinnedColors = n.pinnedColors))
            if (n.color != text.color || n.size != text.size || n.textFormat != text.format) a.restyleText(n.color, n.size, n.textFormat)
        }
    }

    // ---- the ⋯ menu ----
    if (more) {
        val locked = sel.locked
        val entries = buildList<BnMenuEntry> {
            if (!locked) {
                add(BnMenuItem("Duplicate", Icons.Outlined.LibraryAdd, onTap = a.duplicate))
                add(BnMenuItem("Paste", Icons.Filled.ContentPaste, enabled = canPaste, onTap = a.paste))
                add(BnMenuDivider)
            }
            add(BnMenuItem("Take Screenshot", Icons.Outlined.PhotoCamera, onTap = a.screenFrame))
            add(BnMenuDivider)
            a.editText?.let { if (!locked) add(BnMenuItem("Edit Text", Icons.Filled.TextFields, onTap = it)) }
            if (!locked && oneShape != null && oneShape.closed) add(BnMenuItem("Change Shape", Icons.Outlined.Category, onTap = { changing = true }))
            if (sel.items.isNotEmpty()) {
                add(BnMenuItem("Copy as Text", Icons.Filled.ContentCopy, onTap = a.toText))
                add(BnMenuItem("Convert to Text", Icons.Outlined.TextSnippet, onTap = a.toText))
            }
            a.play?.let { add(BnMenuItem("Play Audio from Here", Icons.Outlined.PlayCircleOutline, onTap = it)) }
            // this app's own extras
            add(BnMenuItem("More options", Icons.Outlined.Tune, onTap = { extras = true }))
            if (!locked) {
                add(BnMenuDivider)
                add(BnMenuItem("Delete", Icons.Outlined.DeleteOutline, destructive = true, onTap = a.delete))
            }
        }
        SelectionMoreMenu(
            anchors.more.rect,
            top = if (locked) emptyList() else listOf(
                Triple(Icons.Filled.ContentCut, "Cut", a.cut),
                Triple(Icons.Filled.FlipToFront, "Front", a.front),
                Triple(Icons.Filled.FlipToBack, "Back", a.back),
            ),
            entries = entries,
            onDismiss = { more = false },
        )
    }
    BnAppleMenu(
        visible = extras,
        anchor = anchors.more.rect,
        entries = buildList {
            if (sel.objects.isNotEmpty()) add(BnMenuItem(if (sel.locked) "Unlock" else "Lock", if (sel.locked) Icons.Outlined.LockOpen else Icons.Outlined.Lock, onTap = a.lock))
            if (!sel.locked && !sel.handles) add(BnMenuItem("Resize / rotate", Icons.Outlined.OpenInFull, onTap = a.handles))
            if (!sel.locked && (single as? com.badnotes.ink.model.ImageItem)?.sticker == false) add(BnMenuItem("Crop", Icons.Outlined.Crop, onTap = a.crop))
            add(BnMenuItem("Select all", Icons.Outlined.SelectAll, onTap = a.selectAll))
            add(BnMenuItem("Done", Icons.Outlined.Check, onTap = a.done))
        },
        onDismiss = { extras = false },
    )
    if (changing) ChangeShapeDialog(onPick = { kind -> changing = false; a.changeShape(kind) }, onDismiss = { changing = false })
}

/** A chip of the selection bar (BadNotes' ToolChip): 36 high, at least 40 wide; accent when on. */
@Composable
private fun SelChip(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, tint: Color? = null) {
    val c = BnTheme.colors
    Box(
        modifier.height(36.dp).widthIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
            .background(if (selected) c.accent else Color.Transparent)
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(21.dp), tint = if (selected) Color.White else tint ?: c.text2)
    }
}

/** The selection's colour (BadNotes' ColorDot, chosen, with a chevron): 20 dp on a soft 28 dp disc. */
@Composable
private fun SelColorDot(color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = BnTheme.colors
    Box(
        modifier.size(34.dp).clip(CircleShape).clickable(onClickLabel = "Color", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(28.dp).background(c.sunkenSoft, CircleShape))
        Box(Modifier.size(20.dp).background(color, CircleShape).border(0.8.dp, c.faint.copy(alpha = 0.5f), CircleShape))
        Icon(
            Icons.Filled.ExpandMore, null, Modifier.size(12.dp),
            tint = if (color.luminance() > 0.6f) Color(0xDE000000) else Color.White,
        )
    }
}

/** The selection's ⋯ menu: Cut / Front / Back across the top, then the rest, under the ⋯ (above it without room). */
@Composable
private fun SelectionMoreMenu(
    anchor: androidx.compose.ui.geometry.Rect,
    top: List<Triple<ImageVector, String, () -> Unit>>,
    entries: List<BnMenuEntry>,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val c = BnTheme.colors
    val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
    val provider = remember(anchor) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val m = with(density) { 8.dp.toPx() }
                val g = with(density) { 6.dp.toPx() }
                var y = anchor.bottom + g
                if (y + popupContentSize.height > windowSize.height - m) y = anchor.top - popupContentSize.height - g
                val x = (anchor.center.x - popupContentSize.width / 2f).coerceIn(m, maxOf(m, windowSize.width - popupContentSize.width - m))
                return IntOffset(x.roundToInt(), y.coerceIn(m, maxOf(m, windowSize.height - popupContentSize.height - m)).roundToInt())
            }
        }
    }
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss, properties = PopupProperties(focusable = true)) {
        AnimatedVisibility(shown, enter = fadeIn(tween(BnMotion.FAST)), exit = fadeOut(tween(BnMotion.FAST))) {
            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier.widthIn(min = 240.dp, max = 300.dp).width(IntrinsicSize.Max)
                    .shadow(6.dp, shape, ambientColor = Color(0x8A000000), spotColor = Color(0x8A000000))
                    .background(c.surface.copy(alpha = 0.96f), shape).clip(shape)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (top.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth()) {
                        for ((icon, label, f) in top) {
                            Column(
                                Modifier.weight(1f).clickable { onDismiss(); f() }.padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(icon, null, Modifier.size(20.dp), tint = c.text2)
                                Spacer(Modifier.height(3.dp))
                                Text(label, style = TextStyle(color = c.text, fontSize = 12.sp))
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                }
                for (e in entries) when (e) {
                    is BnMenuDivider -> Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                    is BnMenuItem -> {
                        val col = when {
                            !e.enabled -> c.faint
                            e.destructive -> c.danger
                            else -> c.text
                        }
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = e.enabled) { onDismiss(); e.onTap?.invoke() }
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            e.icon?.let { Icon(it, null, Modifier.size(19.dp), tint = if (!e.enabled) c.faint else if (e.destructive) c.danger else c.text2) }
                            Spacer(Modifier.width(12.dp))
                            Text(e.label, style = TextStyle(color = col, fontSize = 15.sp))
                        }
                    }
                }
            }
        }
    }
}

/** "Change shape" (BadNotes' dialog): every closed shape, with its picture. */
@Composable
private fun ChangeShapeDialog(onPick: (com.badnotes.ink.model.ShapeKind) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(18.dp)
        Column(Modifier.width(280.dp).background(c.surface, shape).clip(shape).padding(vertical = 12.dp)) {
            Text("Change shape", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), style = BnType.title.copy(color = c.text))
            for (k in com.badnotes.ink.model.ShapeKind.entries.filter { !it.isLine }) {
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(k) }.padding(horizontal = 24.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BnPathIcon(shapePath(k), c.text2, size = 22.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(k.label, style = BnType.body.copy(color = c.text))
                }
            }
        }
    }
}

/**
 * BadNotes' menu at a long press on the page, at the finger: Paste here (when something was
 * copied), Zoom here; this app's Select all under More options.
 */
@Composable
fun PageMenu(
    sx: Float, sy: Float, canPaste: Boolean, onPaste: () -> Unit, onSelectAll: () -> Unit, onDismiss: () -> Unit,
    onZoomHere: (() -> Unit)? = null,
) {
    var at by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    Box(
        Modifier.offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }.size(1.dp)
            .onGloballyPositioned { at = it.boundsInWindow() },
    )
    val anchor = at ?: return
    BnAppleMenu(
        visible = true,
        anchor = anchor,
        entries = buildList {
            if (canPaste) {
                add(BnMenuItem("Paste here", Icons.Filled.ContentPaste, onTap = onPaste))
                add(BnMenuDivider)
            }
            if (onZoomHere != null) add(BnMenuItem("Zoom here", Icons.Outlined.ZoomIn, onTap = onZoomHere))
            add(BnMenuItem("More options", Icons.Outlined.Tune, children = listOf(BnMenuItem("Select all", Icons.Outlined.SelectAll, onTap = onSelectAll))))
        },
        onDismiss = onDismiss,
        scrim = false,
    )
}

/**
 * After a lasso loop that caught nothing: a small dark pill by the loop (which stays on screen)
 * with Screenshot. It goes when the page is touched again.
 */
@Composable
fun EmptyLassoMenu(sx: Float, sy: Float, onScreenshot: () -> Unit) {
    Surface(
        modifier = Modifier.layout { m, c ->
            val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
            val margin = 8.dp.roundToPx()
            layout(p.width, p.height) {
                p.place(
                    (sx.roundToInt() - p.width / 2).coerceIn(margin, maxOf(margin, c.maxWidth - p.width - margin)),
                    (sy.roundToInt() - p.height).coerceIn(margin, maxOf(margin, c.maxHeight - p.height - margin)),
                )
            }
        },
        shape = RoundedCornerShape(50),
        color = Color(0xFF16171B),
        shadowElevation = 6.dp,
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 2.dp)) {
            IconButton(onClick = onScreenshot) { Icon(Icons.Outlined.PhotoCamera, "Take screenshot", tint = Color.White) }
        }
    }
}

/** Lasso settings kept between notes. */
object LassoPrefs {
    private const val FILE = "lasso"
    private val keys = listOf("rect", "ink", "highlighter", "images", "text", "stickers", "tape", "sticky", "shapes", "arrows")

    private fun values(s: ToolState) = listOf(
        s.lassoRect, s.lassoInk, s.lassoHighlighter, s.lassoImages, s.lassoText, s.lassoStickers, s.lassoTape, s.lassoSticky,
        s.lassoShapes, s.lassoArrows,
    )

    fun load(context: Context, s: ToolState): ToolState {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val d = values(s)
        val v = keys.mapIndexed { i, k -> p.getBoolean(k, d[i]) }
        return s.copy(
            lassoRect = v[0], lassoInk = v[1], lassoHighlighter = v[2], lassoImages = v[3] || v[5],
            lassoText = v[4], lassoStickers = v[3] || v[5], lassoTape = v[6], lassoSticky = v[7], lassoShapes = v[8], lassoArrows = v[8],
        )
    }

    fun save(context: Context, s: ToolState) {
        val e = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        values(s).forEachIndexed { i, b -> e.putBoolean(keys[i], b) }
        e.apply()
    }

    fun changed(a: ToolState, b: ToolState) = values(a) != values(b)
}

/**
 * BadNotes' paste pill: after a copy, a dark pill at the top saying what was copied, with Paste
 * and ×. It slides down and fades in.
 */
@Composable
fun PastePill(text: String?, onPaste: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    var last by remember { mutableStateOf(text ?: "") }
    if (text != null) last = text
    AnimatedVisibility(
        text != null, modifier,
        enter = fadeIn(tween(BnMotion.NORMAL)) + androidx.compose.animation.slideInVertically(tween(BnMotion.NORMAL)) { -(it * 0.4f).roundToInt() },
        exit = fadeOut(tween(BnMotion.NORMAL)) + androidx.compose.animation.slideOutVertically(tween(BnMotion.NORMAL)) { -(it * 0.4f).roundToInt() },
    ) {
        val pill = RoundedCornerShape(50)
        Row(
            Modifier.shadow(8.dp, pill, ambientColor = Color(0x73000000), spotColor = Color(0x73000000))
                .background(Color(0xFF1C1C1F), pill)
                .padding(start = 16.dp, top = 5.dp, end = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.ContentPaste, null, Modifier.size(16.dp), tint = Color(0xFFEDEDEF))
            Spacer(Modifier.width(10.dp))
            Text(last, style = TextStyle(color = Color(0xFFEDEDEF), fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.clip(pill).background(Color(0xFFB9ADF7)).clickable(onClick = onPaste)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text("Paste", style = TextStyle(color = Color(0xFF1C1C1F), fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
            }
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Close", onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Close, "Close", Modifier.size(18.dp), tint = Color(0xFF8E8E93)) }
        }
    }
}

/**
 * BadNotes' "Tap to add" hint: a small bar at the bottom while the text or sticky note tool waits
 * for a tap; × puts the tool away. Pops in from its bottom middle.
 */
@Composable
fun TapToAddHint(text: String?, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    var last by remember { mutableStateOf(text ?: "") }
    if (text != null) last = text
    AnimatedVisibility(
        text != null, modifier,
        enter = fadeIn(tween(BnMotion.FAST)) + androidx.compose.animation.scaleIn(tween(BnMotion.FAST), 0.96f, androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)),
        exit = fadeOut(tween(BnMotion.FAST)),
    ) {
        val shape = RoundedCornerShape(16.dp)
        Row(
            Modifier.shadow(4.dp, shape, ambientColor = Color(0x61000000), spotColor = Color(0x61000000))
                .background(c.surface, shape),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Outlined.Info, null, Modifier.size(18.dp), tint = c.faint)
            Text(last, Modifier.padding(horizontal = 10.dp, vertical = 9.dp), style = BnType.body.copy(color = c.text))
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Close", onClick = onClose),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Close, "Close", Modifier.size(18.dp), tint = c.faint) }
        }
    }
}
