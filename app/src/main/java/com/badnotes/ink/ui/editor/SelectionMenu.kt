package com.badnotes.ink.ui.editor

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.LineWeight
import androidx.compose.material.icons.outlined.Polyline
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.OpenWith
import androidx.compose.material3.LocalContentColor
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ControlPointDuplicate
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.FlipToFront
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.TextFields
import com.badnotes.ink.ui.components.BnM3DropdownMenu as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.badnotes.ink.engine.Selection
import com.badnotes.ink.model.ToolState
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
    val selectAll: () -> Unit,
    val done: () -> Unit,
    /** "Resize / rotate": show the box with handles instead of the lasso loop. */
    val handles: () -> Unit,
    /** Strokes' lines this many times as wide. */
    val thickness: (Float) -> Unit,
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
    /** Some of the strokes were written during a recording: play it from there. */
    val play: (() -> Unit)? = null,
)

/**
 * The menu that floats above the selection (below it near the top of the screen): Color, Cut,
 * Copy, Duplicate, Delete, and More (Paste, Front, Back, Lock, To text, Screenshot, Select all).
 */
@Composable
fun SelectionMenu(sel: Selection, session: EditorSession, viewTick: Int, canPaste: Boolean, a: SelectionActions) {
    val density = LocalDensity.current
    val st = remember(viewTick, sel) { session.viewport.state }
    val left = st.docToScreenX(session.doc.pageLeft(sel.page) + sel.bounds.left)
    val top = st.docToScreenY(sel.page.top + sel.bounds.top)
    val bottom = st.docToScreenY(sel.page.top + sel.bounds.bottom)
    val menuH = with(density) { 52.dp.toPx() }
    val gap = with(density) { (if (sel.locked) 14 else 40).dp.toPx() }
    val y = if (top - menuH - gap > with(density) { 8.dp.toPx() }) top - menuH - gap else bottom + gap
    val x = left.coerceAtLeast(with(density) { 8.dp.toPx() })
    var colors by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var stroke by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }
    val hasInk = sel.items.isNotEmpty() || sel.objects.any { it is com.badnotes.ink.model.TextItem }
    Surface(
        // Kept on screen: a selection near the right or bottom edge must not push the menu off it.
        modifier = Modifier.layout { m, c ->
            val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
            val margin = 8.dp.roundToPx()
            layout(p.width, p.height) {
                p.place(
                    x.roundToInt().coerceIn(margin, maxOf(margin, c.maxWidth - p.width - margin)),
                    y.roundToInt().coerceIn(margin, maxOf(margin, c.maxHeight - p.height - margin)),
                )
            }
        },
        shape = RoundedCornerShape(14.dp),
        shadowElevation = 6.dp,
        color = MaterialTheme.colorScheme.surface,
    ) {
        val edited = sel.editorShape
        if (edited != null) {
            ShapeEditorMenu(edited, a)
        } else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
            if (sel.locked) {
                IconButton(onClick = a.lock) { Icon(Icons.Outlined.LockOpen, "Unlock") }
            } else {
                val note = sel.single as? com.badnotes.ink.model.StickyItem
                val shape = if (sel.items.isEmpty()) sel.objects.firstOrNull { it is com.badnotes.ink.model.ShapeItem } as? com.badnotes.ink.model.ShapeItem else null
                if (shape != null && sel.objects.all { it is com.badnotes.ink.model.ShapeItem }) {
                    // Shapes: line colour (with fill) and stroke settings.
                    val st = shape.style
                    Box {
                        IconButton(onClick = { colors = true }) {
                            Box(Modifier.size(22.dp).clip(CircleShape).background(Color(st.color)).border(1.dp, Color(0x33000000), CircleShape))
                        }
                        DropdownMenu(expanded = colors, onDismissRequest = { colors = false }) {
                            ColorGrid(PRESETS, "Change color") { c ->
                                a.shapeStyle { it.copy(color = c, fill = if (it.fill != 0) com.badnotes.ink.model.withAlpha(c, (it.fill ushr 24) / 255f) else 0) }
                            }
                            HorizontalDivider()
                            androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 10.dp).width(260.dp)) {
                                SwitchRow("Fill color", st.fill != 0) { on ->
                                    a.shapeStyle { it.copy(fill = if (on) com.badnotes.ink.model.withAlpha(it.color, 0.25f) else 0) }
                                }
                                if (st.fill != 0) {
                                    // Applied when the slider is let go: one undo step, not one per move.
                                    var alpha by remember(st.fill) { mutableStateOf((st.fill ushr 24) / 255f) }
                                    Text("Opacity ${(alpha * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                                    androidx.compose.material3.Slider(
                                        value = alpha, onValueChange = { alpha = it },
                                        onValueChangeFinished = { a.shapeStyle { it.copy(fill = com.badnotes.ink.model.withAlpha(it.color, alpha)) } },
                                        valueRange = 0.05f..1f,
                                    )
                                }
                            }
                        }
                    }
                    if (sel.objects.size == 1) {
                        IconButton(onClick = { a.setEditor(true) }) { Icon(Icons.Outlined.Polyline, "Edit shape") }
                    }
                    Box {
                        IconButton(onClick = { stroke = true }) { Icon(Icons.Outlined.LineWeight, "Stroke settings") }
                        DropdownMenu(expanded = stroke, onDismissRequest = { stroke = false }) {
                            ShapeStyleEditor(st, a.shapeStyle)
                        }
                    }
                } else if (note != null) {
                    // A sticky note: its colour is the paper's.
                    Box {
                        IconButton(onClick = { colors = true }) {
                            Box(Modifier.size(22.dp).clip(CircleShape).background(Color(note.color)).border(1.dp, Color(0x33000000), CircleShape))
                        }
                        DropdownMenu(expanded = colors, onDismissRequest = { colors = false }) {
                            ColorGrid(NOTE_PRESETS, "Note colour") { colors = false; a.noteColor(it) }
                        }
                    }
                } else if (hasInk) {
                    Box {
                        IconButton(onClick = { colors = true }) {
                            val c = sel.items.firstOrNull()?.color ?: (sel.objects.firstOrNull() as? com.badnotes.ink.model.TextItem)?.color ?: 0xFF000000.toInt()
                            val mixed = sel.items.map { it.color }.distinct().size > 1
                            Box(
                                Modifier.size(22.dp).clip(CircleShape)
                                    .background(if (mixed) Color(0xFF9E9E9E) else Color(c))
                                    .border(1.dp, Color(0x33000000), CircleShape),
                            )
                        }
                        DropdownMenu(expanded = colors, onDismissRequest = { colors = false }) {
                            ColorGrid(PRESETS, "Change color") { colors = false; a.color(it) }
                            if (sel.items.isNotEmpty()) {
                                HorizontalDivider()
                                // Line width: steps stay open, so it can be tapped a few times.
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp)) {
                                    Text("Thickness", style = MaterialTheme.typography.titleSmall)
                                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                                    IconButton(onClick = { a.thickness(0.8f) }) { Icon(Icons.Outlined.Remove, "Thinner") }
                                    IconButton(onClick = { a.thickness(1.25f) }) { Icon(Icons.Outlined.Add, "Thicker") }
                                }
                            }
                        }
                    }
                }
                if (!sel.handles) IconButton(onClick = a.handles) { Icon(Icons.Outlined.OpenInFull, "Resize / rotate") }
                IconButton(onClick = a.cut) { Icon(Icons.Outlined.ContentCut, "Cut") }
                IconButton(onClick = a.copy) { Icon(Icons.Outlined.ContentCopy, "Copy") }
                IconButton(onClick = a.duplicate) { Icon(Icons.Outlined.ControlPointDuplicate, "Duplicate") }
                IconButton(onClick = a.delete) { Icon(Icons.Outlined.Delete, "Delete", tint = Color(0xFFD93025)) }
            }
            Box {
                IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreHoriz, "More") }
                DropdownMenu(expanded = changing, onDismissRequest = { changing = false }) {
                    for (k in com.badnotes.ink.model.ShapeKind.entries.filter { !it.isLine }) {
                        DropdownMenuItem(text = { Text(k.label) }, onClick = { changing = false; a.changeShape(k) })
                    }
                }
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    val close = { more = false }
                    if (!sel.locked) {
                        MenuItem("Paste", Icons.Outlined.ContentPaste, canPaste) { close(); a.paste() }
                        MenuItem("Bring to front", Icons.Outlined.FlipToFront) { close(); a.front() }
                        MenuItem("Send to back", Icons.Outlined.FlipToBack) { close(); a.back() }
                    }
                    if (sel.objects.isNotEmpty()) {
                        MenuItem(if (sel.locked) "Unlock" else "Lock", if (sel.locked) Icons.Outlined.LockOpen else Icons.Outlined.Lock) { close(); a.lock() }
                    }
                    a.play?.let { play -> MenuItem("Play recording from here", Icons.Outlined.PlayArrow) { close(); play() } }
                    if (sel.items.isNotEmpty()) MenuItem("Convert to text", Icons.Outlined.TextFields) { close(); a.toText() }
                    if (!sel.locked && sel.items.isEmpty() && sel.objects.all { it is com.badnotes.ink.model.ShapeItem && it.closed }) {
                        MenuItem("Change shape", Icons.Outlined.Category) { more = false; changing = true }
                    }
                    if (!sel.locked && (sel.single as? com.badnotes.ink.model.ImageItem)?.sticker == false) {
                        MenuItem("Crop", Icons.Outlined.Crop) { close(); a.crop() }
                    }
                    MenuItem("Take screenshot", Icons.Outlined.PhotoCamera) { close(); a.screenshot() }
                    MenuItem("Select all", Icons.Outlined.SelectAll) { close(); a.selectAll() }
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Done") }, onClick = { more = false; a.done() })
                }
            }
        }
    }
}

/**
 * The shape editor's menu: how the shape looks (colour, line, fill, which shape, arrowheads,
 * corners), Lasso (to move or turn it) and Delete. Moving, copying and the rest are the lasso's.
 */
@Composable
private fun ShapeEditorMenu(shape: com.badnotes.ink.model.ShapeItem, a: SelectionActions) {
    val st = shape.style
    var colors by remember { mutableStateOf(false) }
    var stroke by remember { mutableStateOf(false) }
    var fill by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
        Box {
            IconButton(onClick = { colors = true }) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(Color(st.color)).border(1.dp, Color(0x33000000), CircleShape))
            }
            DropdownMenu(expanded = colors, onDismissRequest = { colors = false }) {
                ColorGrid(PRESETS, "Line color") { c ->
                    a.shapeStyle { it.copy(color = c, fill = if (it.fill != 0) com.badnotes.ink.model.withAlpha(c, (it.fill ushr 24) / 255f) else 0) }
                }
            }
        }
        Box {
            IconButton(onClick = { stroke = true }) { Icon(Icons.Outlined.LineWeight, "Line") }
            DropdownMenu(expanded = stroke, onDismissRequest = { stroke = false }) {
                ShapeStyleEditor(
                    st, a.shapeStyle,
                    corners = shape.closed && shape.kind != com.badnotes.ink.model.ShapeKind.ELLIPSE,
                    arrows = !shape.closed,
                )
            }
        }
        if (shape.closed) {
            Box {
                IconButton(onClick = { fill = true }) {
                    Icon(Icons.Outlined.FormatColorFill, "Fill", tint = if (st.fill != 0) Color(st.color) else LocalContentColor.current)
                }
                DropdownMenu(expanded = fill, onDismissRequest = { fill = false }) {
                    Column(Modifier.padding(horizontal = 10.dp).width(260.dp)) {
                        SwitchRow("Fill color", st.fill != 0) { on ->
                            a.shapeStyle { it.copy(fill = if (on) com.badnotes.ink.model.withAlpha(it.color, 0.25f) else 0) }
                        }
                        if (st.fill != 0) {
                            // Applied when the slider is let go: one undo step, not one per move.
                            var alpha by remember(st.fill) { mutableStateOf((st.fill ushr 24) / 255f) }
                            Text("Opacity ${(alpha * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                            androidx.compose.material3.Slider(
                                value = alpha, onValueChange = { alpha = it },
                                onValueChangeFinished = { a.shapeStyle { it.copy(fill = com.badnotes.ink.model.withAlpha(it.color, alpha)) } },
                                valueRange = 0.05f..1f,
                            )
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { changing = true }) { Icon(Icons.Outlined.Category, "Change shape") }
                DropdownMenu(expanded = changing, onDismissRequest = { changing = false }) {
                    for (k in com.badnotes.ink.model.ShapeKind.entries.filter { !it.isLine }) {
                        DropdownMenuItem(text = { Text(k.label) }, onClick = { changing = false; a.changeShape(k) })
                    }
                }
            }
        }
        IconButton(onClick = { a.setEditor(false) }) { Icon(Icons.Outlined.OpenWith, "Lasso (move, turn)") }
        IconButton(onClick = a.delete) { Icon(Icons.Outlined.Delete, "Delete", tint = Color(0xFFD93025)) }
    }
}

@Composable
private fun MenuItem(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, enabled = enabled, onClick = onClick)
}

/** Preset colours for "Color" (GoodNotes-style grid). */
private val PRESETS = listOf(
    0xFF1B1B1F, 0xFF5F6368, 0xFF9AA0A6, 0xFFFFFFFF, 0xFF6A1B9A, 0xFFB71C1C,
    0xFFD93025, 0xFFF06292, 0xFFF57C00, 0xFFFFB300, 0xFFFDD835, 0xFF8D6E63,
    0xFF188038, 0xFF43A047, 0xFF7CB342, 0xFF00897B, 0xFF00ACC1, 0xFF1E5BD8,
    0xFF1A237E, 0xFF3949AB, 0xFF8E24AA, 0xFFD81B60, 0xFF6D4C41, 0xFF26C6DA,
).map { it.toInt() }

/** Sticky note papers: the tool's five plus a few more. */
private val NOTE_PRESETS = com.badnotes.ink.model.Palette.sticky + listOf(
    0xFFFFFFFF, 0xFFE1BEE7, 0xFFFFCDD2, 0xFFD7CCC8, 0xFFCFD8DC, 0xFFB2DFDB, 0xFFFFF9C4,
).map { it.toInt() }

@Composable
fun ColorGrid(colors: List<Int>, title: String, onPick: (Int) -> Unit) {
    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        for (row in colors.chunked(6)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in row) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(Color(c))
                            .border(1.dp, Color(0x33000000), CircleShape)
                            .clickable { onPick(c) },
                    )
                }
            }
        }
    }
}

/** Menu at a long press on empty page: Paste (if the clipboard holds something), Select all. */
@Composable
fun PageMenu(
    sx: Float, sy: Float, canPaste: Boolean, onPaste: () -> Unit, onSelectAll: () -> Unit, onDismiss: () -> Unit,
    onZoomHere: (() -> Unit)? = null,
) {
    Box(Modifier.offset { IntOffset(sx.roundToInt(), sy.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            DropdownMenuItem(text = { Text("Paste") }, leadingIcon = { Icon(Icons.Outlined.ContentPaste, null) }, enabled = canPaste, onClick = onPaste)
            DropdownMenuItem(text = { Text("Select all") }, leadingIcon = { Icon(Icons.Outlined.SelectAll, null) }, onClick = onSelectAll)
            if (onZoomHere != null) {
                DropdownMenuItem(text = { Text("Zoom here") }, leadingIcon = { Icon(Icons.Outlined.ZoomIn, null) }, onClick = onZoomHere)
            }
        }
    }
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

/** Lasso settings (tap the selected Lasso again): type and what a loop picks up. */
@Composable
fun LassoSettingsPanel(state: ToolState, onChange: (ToolState) -> Unit) {
    Column(Modifier.width(360.dp).padding(bottom = 6.dp)) {
        Text("Lasso type", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !state.lassoRect, onClick = { onChange(state.copy(lassoRect = false)) }, label = { Text("Freehand") })
            FilterChip(selected = state.lassoRect, onClick = { onChange(state.copy(lassoRect = true)) }, label = { Text("Rectangle") })
        }
        Text("Included in selection", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
        SwitchRow("Handwriting", state.lassoInk) { onChange(state.copy(lassoInk = it)) }
        SwitchRow("Highlighter", state.lassoHighlighter) { onChange(state.copy(lassoHighlighter = it)) }
        SwitchRow("Images", state.lassoImages) { onChange(state.copy(lassoImages = it)) }
        SwitchRow("Text boxes", state.lassoText) { onChange(state.copy(lassoText = it)) }
        SwitchRow("Stickers", state.lassoStickers) { onChange(state.copy(lassoStickers = it)) }
        SwitchRow("Tape", state.lassoTape) { onChange(state.copy(lassoTape = it)) }
        SwitchRow("Sticky notes", state.lassoSticky) { onChange(state.copy(lassoSticky = it)) }
        SwitchRow("Shapes", state.lassoShapes) { onChange(state.copy(lassoShapes = it)) }
    }
}

/** Lasso settings kept between notes. */
object LassoPrefs {
    private const val FILE = "lasso"
    private val keys = listOf("rect", "ink", "highlighter", "images", "text", "stickers", "tape", "sticky", "shapes")

    private fun values(s: ToolState) = listOf(
        s.lassoRect, s.lassoInk, s.lassoHighlighter, s.lassoImages, s.lassoText, s.lassoStickers, s.lassoTape, s.lassoSticky,
        s.lassoShapes,
    )

    fun load(context: Context, s: ToolState): ToolState {
        val p = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val d = values(s)
        val v = keys.mapIndexed { i, k -> p.getBoolean(k, d[i]) }
        return s.copy(
            lassoRect = v[0], lassoInk = v[1], lassoHighlighter = v[2], lassoImages = v[3],
            lassoText = v[4], lassoStickers = v[5], lassoTape = v[6], lassoSticky = v[7], lassoShapes = v[8],
        )
    }

    fun save(context: Context, s: ToolState) {
        val e = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
        values(s).forEachIndexed { i, b -> e.putBoolean(keys[i], b) }
        e.apply()
    }

    fun changed(a: ToolState, b: ToolState) = values(a) != values(b)
}

/** Stroke settings of selected shapes: line style, width, corners, arrowheads. */
@Composable
private fun ShapeStyleEditor(
    st: com.badnotes.ink.model.ShapeStyle,
    change: ((com.badnotes.ink.model.ShapeStyle) -> com.badnotes.ink.model.ShapeStyle) -> Unit,
    /** Show "Rounded corners" (shapes with corners). */
    corners: Boolean = true,
    /** Show the arrowheads (lines). */
    arrows: Boolean = true,
) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).width(340.dp)) {
        Text("Stroke settings", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (l in com.badnotes.ink.model.LineStyle.entries) {
                FilterChip(selected = st.line == l, onClick = { change { it.copy(line = l) } }, label = { Text(l.label) })
            }
        }
        var w by remember(st.width) { mutableStateOf(st.width) }
        Text("WIDTH  %.1f pt".format(w), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
        androidx.compose.material3.Slider(
            value = w, onValueChange = { w = it }, onValueChangeFinished = { change { it.copy(width = w) } },
            valueRange = com.badnotes.ink.model.SizePresets.range(com.badnotes.ink.model.Tool.SHAPE),
        )
        if (corners) SwitchRow("Rounded corners", st.rounded) { on -> change { it.copy(rounded = on) } }
        if (arrows) for ((label, isStart) in listOf("Start" to true, "End" to false)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(40.dp))
                for (h in com.badnotes.ink.model.ArrowHead.entries) {
                    val cur = if (isStart) st.arrowStart else st.arrowEnd
                    FilterChip(
                        selected = cur == h,
                        onClick = { change { if (isStart) it.copy(arrowStart = h) else it.copy(arrowEnd = h) } },
                        label = { Text(h.label) },
                    )
                }
            }
        }
    }
}
