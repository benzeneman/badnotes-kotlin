package com.badnotes.ink.ui.editor

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnPathIcon
import com.badnotes.ink.ui.components.BnSegment
import com.badnotes.ink.ui.components.BnSegmented
import com.badnotes.ink.ui.components.BnToolIcons
import com.badnotes.ink.ui.components.BnToolPaths
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType

/**
 * The dock's tools, as BadNotes keeps them: an order and the hidden ones. Until the toolbar is
 * customized the dock has the design's 12 tools and the rest wait in "More tools".
 */
object DockPrefs {
    val dockTools = listOf("lasso", "pen", "highlighter", "pencil", "eraser", "drawShapes", "tape", "shapes", "laser", "record", "textBox", "image")
    val moreTools = listOf("ruler", "zoom", "timer", "stickyNote", "stickers")
    val labels = mapOf(
        "lasso" to "Lasso", "pen" to "Pen", "highlighter" to "Highlighter", "pencil" to "Pencil", "drawShapes" to "Draw shapes",
        "tape" to "Tape", "shapes" to "Shapes", "eraser" to "Eraser", "laser" to "Laser", "ruler" to "Ruler",
        "zoom" to "Zoom window", "record" to "Record", "timer" to "Timer", "textBox" to "Text", "stickyNote" to "Sticky note",
        "image" to "Photo", "stickers" to "Sticker",
    )
    private const val CUSTOMIZED = "_"

    private var order by mutableStateOf<List<String>>(emptyList())
    private var hidden by mutableStateOf<List<String>>(emptyList())
    private var loaded = false

    private fun p(c: Context) = c.getSharedPreferences("editor_toolbar", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        order = p(c).getString("order", "")!!.split(',').filter { it.isNotEmpty() }
        hidden = p(c).getString("hidden", "")!!.split(',').filter { it.isNotEmpty() }
    }

    /** The tools in the dock now, in order. */
    fun shown(): List<String> {
        val customized = hidden.isNotEmpty()
        val known = dockTools + moreTools
        val saved = order.filter { it in known }
        val all = saved + known.filter { it !in saved }
        return all.filter { if (customized) it !in hidden else it in dockTools }
    }

    fun more(shown: List<String>) = (dockTools + moreTools).filter { it !in shown }

    fun save(c: Context, shown: List<String>) {
        val rest = more(shown)
        order = shown + rest
        hidden = listOf(CUSTOMIZED) + rest
        p(c).edit().putString("order", order.joinToString(",")).putString("hidden", hidden.joinToString(",")).apply()
    }

    fun reset(c: Context) {
        order = emptyList(); hidden = emptyList()
        p(c).edit().remove("order").remove("hidden").apply()
    }
}

/** A tool's picture for the customiser (as in the dock). */
@Composable
private fun DockIcon(id: String, color: Color) {
    val path = when (id) {
        "lasso" -> BnToolIcons.lasso; "pen" -> BnToolIcons.fountain; "highlighter" -> BnToolIcons.highlighter
        "pencil" -> BnToolIcons.pencil; "eraser" -> BnToolIcons.eraser; "drawShapes" -> BnToolIcons.drawShapes
        "tape" -> BnToolIcons.tape; "shapes" -> BnToolIcons.shapes
        "stickyNote" -> BnToolPaths.stickyNote
        "laser" -> BnToolIcons.laser
        else -> null
    }
    if (path != null) BnPathIcon(path, color, size = 18.dp, dashed = id == "lasso")
    else Icon(
        when (id) {
            "record" -> Lucide.Mic; "textBox" -> Lucide.Type; "image" -> Lucide.Image; "ruler" -> Lucide.Ruler
            "zoom" -> Lucide.ZoomIn; "timer" -> Lucide.Timer; else -> Lucide.Sticker
        },
        null, Modifier.size(18.dp), tint = color,
    )
}

/** BadNotes' "Customize toolbar": drag to reorder, – to remove, + to add, and where the bar sits. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToolbarCustomizer(chrome: ToolbarChrome, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val c = BnTheme.colors
    DockPrefs.load(context)
    var shown by remember { mutableStateOf(DockPrefs.shown()) }
    val rects = remember { mutableStateMapOf<String, Rect>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var hover by remember { mutableStateOf<String?>(null) }
    fun save(list: List<String>) { shown = list; DockPrefs.save(context, list) }
    val total = DockPrefs.dockTools.size + DockPrefs.moreTools.size

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val shape = RoundedCornerShape(18.dp)
        Column(
            Modifier.padding(16.dp).widthIn(max = 940.dp)
                .shadow(16.dp, shape, ambientColor = Color(0x2E000000), spotColor = Color(0x2E000000))
                .background(c.surface, shape).border(1.dp, c.hairline, shape)
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, top = 22.dp, end = 24.dp, bottom = 24.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("Customize toolbar", style = BnType.display.copy(color = c.text, fontSize = 26.sp))
                    Spacer(Modifier.height(4.dp))
                    Text("Drag to reorder · tap – to remove · tap + to add", style = BnType.caption.copy(color = c.muted))
                }
                BnButton("Reset", { DockPrefs.reset(context); shown = DockPrefs.shown() }, kind = BnButtonKind.Quiet)
                Spacer(Modifier.width(6.dp))
                BnButton("Done", onDismiss, kind = BnButtonKind.Primary)
            }
            SectionLabel("In your toolbar", "${shown.size} of $total")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (id in shown) {
                    val isDragged = dragging == id
                    Box(
                        Modifier
                            .onGloballyPositioned { rects[id] = it.boundsInWindow() }
                            .graphicsLayer { if (isDragged) { translationX = dragOffset.x; translationY = dragOffset.y; shadowElevation = 12f } }
                            .pointerInputDrag(
                                id,
                                onStart = { dragging = id; dragOffset = Offset.Zero },
                                onMove = { d ->
                                    dragOffset += d
                                    val at = (rects[id] ?: Rect.Zero).center + dragOffset
                                    hover = rects.entries.firstOrNull { it.key != id && it.key in shown && it.value.contains(at) }?.key
                                },
                                onEnd = {
                                    val target = hover
                                    if (target != null) {
                                        val list = shown.toMutableList()
                                        list.remove(id)
                                        list.add(shown.indexOf(target).coerceIn(0, list.size), id)
                                        save(list)
                                    }
                                    dragging = null; hover = null; dragOffset = Offset.Zero
                                },
                            ),
                    ) {
                        CustomizeChip(
                            id, shown = true, highlighted = hover == id,
                            onBadge = if (shown.size <= 1) null else ({ save(shown - id) }),
                        )
                    }
                }
            }
            SectionLabel("More tools")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (id in DockPrefs.more(shown)) CustomizeChip(id, shown = false, onBadge = { save(shown + id) })
            }
            Box(Modifier.padding(top = 18.dp).fillMaxWidth().height(1.dp).background(c.divider))
            SectionLabel("Toolbar position")
            Box(Modifier.width(300.dp)) {
                BnSegmented(
                    listOf(BnSegment(EDGE_BOTTOM, "Bottom"), BnSegment(EDGE_TOP, "Top"), BnSegment(EDGE_LEFT, "Left"), BnSegment(EDGE_RIGHT, "Right")),
                    chrome.effectiveEdge, { chrome.moveToEdge(it) }, Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun Modifier.pointerInputDrag(key: String, onStart: () -> Unit, onMove: (Offset) -> Unit, onEnd: () -> Unit): Modifier =
    this.then(
        Modifier.pointerInput(key) {
            detectDragGesturesAfterLongPress(
                onDragStart = { onStart() },
                onDragEnd = onEnd,
                onDragCancel = onEnd,
            ) { ch, d -> ch.consume(); onMove(d) }
        },
    )

@Composable
private fun SectionLabel(text: String, trailing: String? = null) {
    val c = BnTheme.colors
    Row(Modifier.padding(top = 18.dp, bottom = 10.dp)) {
        Text(text, Modifier.weight(1f), style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.Medium))
        if (trailing != null) Text(trailing, style = BnType.caption.copy(color = c.muted))
    }
}

/** A tool in the customiser: in the toolbar (grey, with a – badge) or not (dashed, with a +). */
@Composable
private fun CustomizeChip(id: String, shown: Boolean, highlighted: Boolean = false, onBadge: (() -> Unit)?) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Box {
        Row(
            Modifier.padding(6.dp).height(50.dp).clip(shape)
                .background(if (!shown) c.surface else if (highlighted) c.accentTint else c.sunkenSoft)
                .then(if (shown) Modifier.border(1.dp, c.hairline, shape) else Modifier.dashedBorder(c.faint, 14.dp))
                .then(if (!shown && onBadge != null) Modifier.clickable(onClick = onBadge) else Modifier)
                .padding(start = if (shown) 10.dp else 14.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (shown) { Icon(Lucide.GripVertical, null, Modifier.size(14.dp), tint = c.faint); Spacer(Modifier.width(2.dp)) }
            DockIcon(id, c.text)
            Spacer(Modifier.width(8.dp))
            Text(DockPrefs.labels[id] ?: id, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
        }
        if (onBadge != null) {
            Box(
                Modifier.size(20.dp).clip(CircleShape)
                    .background(if (shown) Color(0xFFF2564A) else c.accentTint)
                    .border(1.5.dp, c.surface, CircleShape)
                    .clickable(onClickLabel = if (shown) "Remove" else "Add", onClick = onBadge),
                contentAlignment = Alignment.Center,
            ) { Icon(if (shown) Lucide.Minus else Lucide.Plus, null, Modifier.size(12.dp), tint = if (shown) Color.White else c.accentStrong) }
        }
    }
}

private fun Modifier.dashedBorder(color: Color, radius: androidx.compose.ui.unit.Dp): Modifier = drawBehind {
    val r = radius.toPx()
    drawRoundRect(
        color, cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
        style = androidx.compose.ui.graphics.drawscope.Stroke(
            1.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
        ),
    )
}
