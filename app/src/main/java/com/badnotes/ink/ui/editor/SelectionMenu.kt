package com.badnotes.ink.ui.editor

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import com.badnotes.ink.ui.icons.Lucide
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

private enum class SelPanel { Color, Stroke }

/** Where the selection bar's panels open from. */
private class SelAnchors {
    val dot = BnAnchor()
    val stroke = BnAnchor()
    val more = BnAnchor()
    val text = SubBarAnchors()
}

/** The selection bar's springs: a quick, barely-bouncy pop in, a short fade out. */
private val BarIn = spring<Float>(dampingRatio = 0.78f, stiffness = 900f)
private val BarOut = tween<Float>(140, easing = BnMotion.Ease)
private val PressSpring = spring<Float>(dampingRatio = 0.6f, stiffness = 1400f)

/**
 * The selection bar: one floating frosted pill for every kind of selection (handwriting, shapes,
 * pictures, stickers, sticky notes, text), under the selection (above it when there is no room).
 * Groups, split by hairlines: the style (colour; stroke and edit for shapes; the text controls for
 * a text box; fold for a sticky note), the expand arrows (resize / rotate handles on or off),
 * then Cut, Copy, Duplicate, Screenshot, Delete, and ⋯. It springs in from the selection and
 * fades out when [visible] goes false, then calls [onHidden].
 */
@Composable
fun SelectionMenu(
    sel: Selection, session: EditorSession, viewTick: Int, canPaste: Boolean, a: SelectionActions,
    visible: Boolean = true, onHidden: () -> Unit = {},
) {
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
    val appear = remember { Animatable(0f) }
    val hiddenNow = rememberUpdatedState(onHidden)
    LaunchedEffect(visible) {
        if (visible) appear.animateTo(1f, BarIn)
        else { appear.animateTo(0f, BarOut); hiddenNow.value() }
    }
    // whether the bar sits above the selection (it then grows upwards), set by the layout
    val above = remember { booleanArrayOf(false) }
    val anchors = remember { SelAnchors() }
    var panel by remember { mutableStateOf<SelPanel?>(null) }
    var textPanel by remember { mutableStateOf<ToolPanel?>(null) }
    var more by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }
    if (!visible) { panel = null; textPanel = null; more = false }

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
    val shape = RoundedCornerShape(50)
    val density = LocalDensity.current
    val rise = with(density) { 10.dp.toPx() }
    Box(
        Modifier.layout { m, cons ->
            val margin = 8.dp.roundToPx()
            val p = m.measure(cons.copy(minWidth = 0, minHeight = 0, maxWidth = (cons.maxWidth - 2 * margin).coerceAtLeast(0)))
            layout(p.width, p.height) {
                val h = cons.maxHeight
                var top = b + 66.dp.toPx()
                above[0] = false
                if (top + p.height > h - margin) {
                    top = t - p.height - 14.dp.toPx()
                    above[0] = true
                    // no room above either: at the bottom, over the selection
                    if (top < 64.dp.toPx()) { top = (h - p.height - 24.dp.roundToPx()).toFloat(); above[0] = false }
                }
                val left = (l + r) / 2f - p.width / 2f
                p.place(
                    left.roundToInt().coerceIn(margin, maxOf(margin, cons.maxWidth - p.width - margin)),
                    top.roundToInt().coerceIn(margin, maxOf(margin, h - p.height - margin)),
                )
            }
        }
            .graphicsLayer {
                val v = appear.value
                alpha = v.coerceIn(0f, 1f)
                val s = 0.86f + 0.14f * v
                scaleX = s; scaleY = s
                transformOrigin = TransformOrigin(0.5f, if (above[0]) 1f else 0f)
                translationY = (1f - v) * rise * (if (above[0]) 1f else -1f)
            }
            .then(if (visible) Modifier else Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
            .shadow(16.dp, shape, ambientColor = Color(0x26000000), spotColor = Color(0x38000000))
            .background(c.surface.copy(alpha = if (c.isDark) 0.94f else 0.92f), shape)
            .border(0.5.dp, c.hairline, shape)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (sel.locked) {
                SelButton("Unlock", SelIcons.Unlock, a.lock)
                SelDivider()
            } else {
                var style = false
                if (dotColor != null) { SelColorDot(Color(dotColor), Modifier.bnAnchor(anchors.dot)) { panel = SelPanel.Color }; style = true }
                if (shapes.isNotEmpty()) { SelButton("Stroke settings", SelIcons.Stroke, { panel = SelPanel.Stroke }, Modifier.bnAnchor(anchors.stroke)); style = true }
                if (oneShape != null) { SelButton("Edit shape", SelIcons.EditShape, { a.setEditor(!sel.editor) }, selected = sel.editorShape != null); style = true }
                if (text != null) {
                    val ts = a.tools.copy(tool = Tool.TEXT, textFormat = text.format).withColor(text.color).withSize(text.size)
                    SelTextControls(ts, { p -> textPanel = p }, anchors.text)
                    style = true
                }
                if (note != null && (note.collapsed || (sel.items.isEmpty() && sel.objects.size == 1))) {
                    SelButton(if (note.collapsed) "Open note" else "Fold note", if (note.collapsed) SelIcons.Expand else SelIcons.Collapse, a.collapse, selected = note.collapsed)
                    style = true
                }
                if (style) SelDivider()
                if (!sel.editor) {
                    SelButton(if (sel.handles) "Hide handles" else "Resize and rotate", SelIcons.Expand, a.handles, selected = sel.handles)
                    SelDivider()
                }
                SelButton("Cut", SelIcons.Cut, a.cut)
                SelButton("Copy", SelIcons.Copy, a.copy)
                SelButton("Duplicate", SelIcons.Duplicate, a.duplicate)
                SelButton("Screenshot", SelIcons.Screenshot, a.screenshot)
                SelButton("Delete", SelIcons.Trash, a.delete, tint = c.danger)
                SelDivider()
            }
            SelButton("More", SelIcons.More, { more = true }, Modifier.bnAnchor(anchors.more), selected = more)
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
        val entries = buildList<SelEntry> {
            if (!locked) {
                add(SelEntry("Duplicate", SelIcons.Duplicate, a.duplicate))
                add(SelEntry("Paste", SelIcons.Paste, a.paste, enabled = canPaste))
                add(SelEntry.Gap)
            }
            add(SelEntry("Take Screenshot", SelIcons.Camera, a.screenFrame))
            val kind = buildList<SelEntry> {
                a.editText?.let { if (!locked) add(SelEntry("Edit Text", SelIcons.EditText, it)) }
                if (!locked && oneShape != null && oneShape.closed) add(SelEntry("Change Shape", SelIcons.ChangeShape, { changing = true }))
                if (sel.items.isNotEmpty()) {
                    add(SelEntry("Copy as Text", SelIcons.CopyText, a.toText))
                    add(SelEntry("Convert to Text", SelIcons.ToText, a.toText))
                }
                a.play?.let { add(SelEntry("Play Audio from Here", SelIcons.Play, it)) }
            }
            if (kind.isNotEmpty()) { add(SelEntry.Line); addAll(kind) }
            // this app's own extras, on a page of their own
            val extras = buildList<SelEntry> {
                if (sel.objects.isNotEmpty()) add(SelEntry(if (locked) "Unlock" else "Lock", if (locked) SelIcons.Unlock else SelIcons.Lock, a.lock))
                if (!locked && (single as? com.badnotes.ink.model.ImageItem)?.sticker == false) add(SelEntry("Crop", SelIcons.Crop, a.crop))
                add(SelEntry("Done", SelIcons.Done, a.done))
            }
            add(SelEntry.Line)
            add(SelEntry("More options", SelIcons.Options, {}, children = extras))
            if (!locked) {
                add(SelEntry.Gap)
                add(SelEntry("Delete", SelIcons.Trash, a.delete, destructive = true))
            }
        }
        SelectionMoreMenu(
            anchors.more.rect,
            top = if (locked) emptyList() else listOf(
                SelEntry("Cut", SelIcons.Cut, a.cut),
                SelEntry("Front", SelIcons.Front, a.front),
                SelEntry("Back", SelIcons.Back, a.back),
            ),
            entries = entries,
            onDismiss = { more = false },
        )
    }
    if (changing) ChangeShapeDialog(onPick = { kind -> changing = false; a.changeShape(kind) }, onDismiss = { changing = false })
}

/** A hairline between the bar's groups. */
@Composable
private fun SelDivider() {
    Box(Modifier.padding(horizontal = 5.dp).size(1.dp, 24.dp).background(BnTheme.colors.hairline))
}

/**
 * A button of the selection bar: a 44 dp target with a 22 dp line icon; it dips to 0.88 on a
 * spring while pressed; tinted accent on a soft chip when on.
 */
@Composable
private fun SelButton(
    label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier,
    selected: Boolean = false, tint: Color? = null,
) {
    val c = BnTheme.colors
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.88f else 1f, PressSpring, label = "selPress")
    val bg by animateColorAsState(
        when {
            selected -> c.accentTint
            pressed -> c.sunkenSoft
            else -> Color.Transparent
        },
        tween(120), label = "selBg",
    )
    Box(
        modifier.size(44.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp)).background(bg)
            .clickable(src, null, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(22.dp), tint = if (selected) c.accent else tint ?: c.text)
    }
}

/** The selection's colour: a 24 dp dot inside a white ring and a hairline, on a 44 dp target. */
@Composable
private fun SelColorDot(color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = BnTheme.colors
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.86f else 1f, PressSpring, label = "dotPress")
    val col by animateColorAsState(color, tween(180), label = "dotColor")
    Box(
        modifier.size(44.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
            .clickable(src, null, onClickLabel = "Color", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(30.dp).background(c.surface, CircleShape).border(0.5.dp, c.hairline, CircleShape))
        Box(Modifier.size(24.dp).background(col, CircleShape).border(0.5.dp, Color.Black.copy(alpha = 0.12f), CircleShape))
    }
}

/** A text box's controls in the bar: colour, size, font, then bold, alignment, list and fill. */
@Composable
private fun SelTextControls(state: ToolState, open: (ToolPanel) -> Unit, anchors: SubBarAnchors) {
    val f = state.textFormat
    SelColorDot(Color(state.color), Modifier.bnAnchor(anchors.color)) { open(ToolPanel.Color) }
    SelWordButton("${state.size.roundToInt()}", { open(ToolPanel.TextSize) }, Modifier.bnAnchor(anchors.size))
    SelWordButton(
        com.badnotes.ink.model.TextFonts.nameOf(f.font), { open(ToolPanel.TextFont) }, Modifier.bnAnchor(anchors.textFont),
        font = f.font?.let { androidx.compose.ui.text.font.FontFamily(com.badnotes.ink.model.TextFonts.typeface(it, false, false)) },
    )
    SelButton("Bold, italic, underline", Lucide.Bold, { open(ToolPanel.TextStyle) }, Modifier.bnAnchor(anchors.tune), selected = f.bold || f.italic || f.underline || f.strike)
    SelButton(
        "Alignment and line height",
        when (f.align) {
            com.badnotes.ink.model.TextFormat.ALIGN_CENTER -> Lucide.AlignCenter
            com.badnotes.ink.model.TextFormat.ALIGN_RIGHT -> Lucide.AlignRight
            else -> Lucide.AlignLeft
        },
        { open(ToolPanel.TextAlign) }, Modifier.bnAnchor(anchors.textAlign),
    )
    SelButton(
        "List", if (f.list == com.badnotes.ink.model.TextFormat.LIST_NUMBERS) Lucide.ListOrdered else Lucide.List,
        { open(ToolPanel.TextList) }, Modifier.bnAnchor(anchors.textList), selected = f.list != com.badnotes.ink.model.TextFormat.LIST_NONE,
    )
    SelButton("Text box style", Lucide.Droplet, { open(ToolPanel.TextBox) }, Modifier.bnAnchor(anchors.textBox), selected = f.boxed)
}

/** A word with a small chevron (text size, font), 44 dp tall. */
@Composable
private fun SelWordButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, font: androidx.compose.ui.text.font.FontFamily? = null) {
    val c = BnTheme.colors
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, PressSpring, label = "wordPress")
    Row(
        modifier.height(44.dp).graphicsLayer { scaleX = scale; scaleY = scale }.clip(RoundedCornerShape(14.dp))
            .background(if (pressed) c.sunkenSoft else Color.Transparent)
            .clickable(src, null, onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = TextStyle(color = c.text, fontSize = 15.sp, fontFamily = font, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
        Spacer(Modifier.width(3.dp))
        Icon(Lucide.ChevronDown, null, Modifier.size(14.dp), tint = c.muted)
    }
}

/** A row of the selection menu, a thin [Line] or a wider [Gap] between groups. */
private open class SelEntry(
    val label: String,
    val icon: ImageVector?,
    val onTap: () -> Unit,
    val enabled: Boolean = true,
    val destructive: Boolean = false,
    val children: List<SelEntry>? = null,
) {
    object Line : SelEntry("", null, {})
    object Gap : SelEntry("", null, {})
}

/**
 * The selection's ⋯ menu as a frosted card: Cut / Front / Back as tiles across the top, then the
 * rows (label left, icon right), grouped by soft bands; "More options" slides to its own page.
 * It springs open from the ⋯ (under it, above it without room) and fades out on close.
 */
@Composable
private fun SelectionMoreMenu(
    anchor: androidx.compose.ui.geometry.Rect,
    top: List<SelEntry>,
    entries: List<SelEntry>,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val c = BnTheme.colors
    val view = LocalView.current
    LaunchedEffect(Unit) { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) }
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    // the action runs at once; the card fades out, then the menu goes
    fun close(then: (() -> Unit)? = null) { then?.invoke(); shown.targetState = false }
    LaunchedEffect(shown.currentState, shown.isIdle) {
        if (!shown.targetState && shown.isIdle && !shown.currentState) onDismiss()
    }
    var up by remember { mutableStateOf(false) }
    var originX by remember { mutableStateOf(0.5f) }
    val provider = remember(anchor) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val m = with(density) { 8.dp.toPx() }
                val g = with(density) { 8.dp.toPx() }
                var y = anchor.bottom + g
                up = false
                if (y + popupContentSize.height > windowSize.height - m) { y = anchor.top - popupContentSize.height - g; up = true }
                val x = (anchor.center.x - popupContentSize.width / 2f).coerceIn(m, maxOf(m, windowSize.width - popupContentSize.width - m))
                originX = ((anchor.center.x - x) / popupContentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                return IntOffset(x.roundToInt(), y.coerceIn(m, maxOf(m, windowSize.height - popupContentSize.height - m)).roundToInt())
            }
        }
    }
    var page by remember { mutableStateOf<SelEntry?>(null) }
    Popup(popupPositionProvider = provider, onDismissRequest = { close() }, properties = PopupProperties(focusable = true)) {
        AnimatedVisibility(
            shown,
            enter = fadeIn(tween(120)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = 760f), 0.82f, TransformOrigin(originX, if (up) 1f else 0f)),
            exit = fadeOut(tween(120)) + scaleOut(tween(140, easing = BnMotion.Ease), 0.92f, TransformOrigin(originX, if (up) 1f else 0f)),
        ) {
            val shape = RoundedCornerShape(20.dp)
            Box(
                Modifier.width(264.dp)
                    .shadow(22.dp, shape, ambientColor = Color(0x29000000), spotColor = Color(0x40000000))
                    .background(c.surface.copy(alpha = if (c.isDark) 0.96f else 0.94f), shape)
                    .border(0.5.dp, c.hairline, shape).clip(shape)
                    .animateContentSize(spring(dampingRatio = 0.9f, stiffness = 600f)),
            ) {
                AnimatedContent(
                    page,
                    transitionSpec = {
                        val dir = if (targetState != null) 1 else -1
                        (fadeIn(tween(160)) + slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 700f)) { (it * 0.22f * dir).roundToInt() }) togetherWith
                            (fadeOut(tween(100)) + slideOutHorizontally(tween(140, easing = BnMotion.Ease)) { (-it * 0.22f * dir).roundToInt() })
                    },
                    label = "selMenuPage",
                ) { p ->
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (p == null) {
                            if (top.isNotEmpty()) {
                                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    for (e in top) SelTile(e) { close(e.onTap) }
                                }
                            }
                            SelRows(entries, startsWithBand = top.isNotEmpty()) { e -> if (e.children != null) page = e else close(e.onTap) }
                        } else {
                            Row(
                                Modifier.fillMaxWidth().height(46.dp).clickable { page = null }.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Lucide.ChevronLeft, null, Modifier.size(18.dp), tint = c.accent)
                                Spacer(Modifier.width(6.dp))
                                Text(p.label, style = TextStyle(color = c.text, fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
                            }
                            Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.hairline))
                            SelRows(p.children.orEmpty(), startsWithBand = false) { e -> close(e.onTap) }
                        }
                    }
                }
            }
        }
    }
}

/** One of the menu's top tiles: icon over a word on a soft rounded square; dips when pressed. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.SelTile(e: SelEntry, onClick: () -> Unit) {
    val c = BnTheme.colors
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.94f else 1f, PressSpring, label = "tilePress")
    Column(
        Modifier.weight(1f).height(64.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(14.dp)).background(if (pressed) c.sunken else c.sunkenSoft)
            .clickable(src, null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        e.icon?.let { Icon(it, null, Modifier.size(22.dp), tint = c.text) }
        Spacer(Modifier.height(5.dp))
        Text(e.label, style = TextStyle(color = c.text, fontSize = 12.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium))
    }
}

/** The menu's rows: 44 dp, label left and icon right (iOS); hairlines inside a group, bands between. */
@Composable
private fun SelRows(entries: List<SelEntry>, startsWithBand: Boolean, onTap: (SelEntry) -> Unit) {
    val c = BnTheme.colors
    if (startsWithBand) Box(Modifier.fillMaxWidth().height(6.dp).background(c.sunkenSoft))
    for ((i, e) in entries.withIndex()) when (e) {
        SelEntry.Gap -> Box(Modifier.fillMaxWidth().height(6.dp).background(c.sunkenSoft))
        SelEntry.Line -> Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(c.hairline))
        else -> {
            val prev = entries.getOrNull(i - 1)
            if (prev != null && prev !== SelEntry.Gap && prev !== SelEntry.Line) {
                Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(c.divider))
            }
            val col = when {
                !e.enabled -> c.disabled
                e.destructive -> c.danger
                else -> c.text
            }
            Row(
                Modifier.fillMaxWidth().height(44.dp).clickable(enabled = e.enabled) { onTap(e) }.padding(start = 16.dp, end = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(e.label, Modifier.weight(1f), style = TextStyle(color = col, fontSize = 15.sp))
                if (e.children != null) Icon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = c.muted)
                else e.icon?.let { Icon(it, null, Modifier.size(20.dp), tint = col) }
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
