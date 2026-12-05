package com.badnotes.ink.ui.editor

import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatAlignLeft
import androidx.compose.material.icons.outlined.FormatAlignRight
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatLineSpacing
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.FormatStrikethrough
import androidx.compose.material.icons.outlined.FormatUnderlined
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.width
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.dp
import com.badnotes.ink.engine.TapePatterns
import com.badnotes.ink.model.ArrowHead
import com.badnotes.ink.model.EraserMode
import com.badnotes.ink.model.INK_LINE_TOOLS
import com.badnotes.ink.model.InkLine
import com.badnotes.ink.model.LineStyle
import com.badnotes.ink.model.PenSettings
import com.badnotes.ink.model.ShapeKind
import com.badnotes.ink.model.SizePresets
import com.badnotes.ink.model.Tool
import com.badnotes.ink.model.ToolState
import com.badnotes.ink.render.LaserPointer
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.BnDivider
import com.badnotes.ink.ui.components.BnPathIcon
import com.badnotes.ink.ui.components.BnSegment
import com.badnotes.ink.ui.components.BnSegmented
import com.badnotes.ink.ui.components.BnToggleRow
import com.badnotes.ink.ui.components.BnToolIcons
import com.badnotes.ink.ui.components.BnToolPanel
import com.badnotes.ink.ui.components.BnToolPaths
import com.badnotes.ink.ui.components.LocalPanelNav
import com.badnotes.ink.ui.components.PanelCaption
import com.badnotes.ink.ui.components.PanelChoice
import com.badnotes.ink.ui.components.PanelChoiceCards
import com.badnotes.ink.ui.components.PanelLink
import com.badnotes.ink.ui.components.PanelNavRow
import com.badnotes.ink.ui.components.PanelPage
import com.badnotes.ink.ui.components.PanelRule
import com.badnotes.ink.ui.components.PanelSection
import com.badnotes.ink.ui.components.PanelSliderRow
import com.badnotes.ink.ui.components.PanelSwitchRow
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlin.math.roundToInt

/*
 * The tool panels, page for page as BadNotes lays them out (tool_bars.dart, bn_tool_panels.dart).
 * A page is made once when its panel opens; its body reads the live tool state through [Live],
 * so a change shows at once and the page never holds an old copy.
 */

/** The live tool state and the pen-latency setting, for page bodies. */
private class Live(
    private val tools: State<ToolState>,
    private val setTools: State<(ToolState) -> Unit>,
    private val latency: State<Boolean>,
    private val setLatency: State<(Boolean) -> Unit>,
) {
    val s: ToolState get() = tools.value
    fun change(f: (ToolState) -> ToolState) = setTools.value(f(tools.value))
    val fast: Boolean get() = latency.value
    fun setFast(on: Boolean) = setLatency.value(on)
}

/** The panels opened from the dock's sub-bar and the Insert button. */
@Composable
fun ToolPanels(
    panel: ChromePanel,
    anchor: BnAnchor,
    setPanel: (ChromePanel) -> Unit,
    tools: ToolState,
    setTools: (ToolState) -> Unit,
    insertAnchor: BnAnchor,
    stickers: @Composable (onClose: () -> Unit) -> Unit,
    onOpenStickers: () -> Unit,
    insert: @Composable (onClose: () -> Unit, openStickers: () -> Unit) -> Unit,
    onClearPage: () -> Unit,
    onRemoveAllTape: () -> Unit,
    lowLatency: Boolean,
    onLowLatency: (Boolean) -> Unit,
) {
    val toolsNow = rememberUpdatedState(tools)
    val setNow = rememberUpdatedState(setTools)
    val latencyNow = rememberUpdatedState(lowLatency)
    val setLatencyNow = rememberUpdatedState(onLowLatency)
    val live = remember { Live(toolsNow, setNow, latencyNow, setLatencyNow) }
    val insertNow = rememberUpdatedState(insert)
    val stickersNow = rememberUpdatedState(stickers)
    val clearNow = rememberUpdatedState(onClearPage)
    val removeTapeNow = rememberUpdatedState(onRemoveAllTape)
    val close = { setPanel(ChromePanel.None) }

    BnToolPanel(panel == ChromePanel.Tool, anchor, close) {
        when (tools.tool) {
            Tool.FOUNTAIN, Tool.BALL, Tool.BRUSH, Tool.CALLIGRAPHY -> penPage(live)
            Tool.HIGHLIGHTER -> highlighterPage(live)
            Tool.PENCIL -> pencilPage(live)
            Tool.TAPE -> tapePage(live) { removeTapeNow.value() }
            Tool.LASER -> laserPage(live)
            Tool.LASSO -> lassoPage(live)
            Tool.STICKY -> stickyDesignPage(live)
            Tool.SHAPE -> if (tools.drawShapes) drawShapesPage(live) else strokePage(live)
            else -> sizePage(live)
        }
    }
    BnToolPanel(panel == ChromePanel.Tune, anchor, close) {
        if (tools.tool == Tool.ERASER) eraseOnlyPage(live) { clearNow.value() } else strokePage(live)
    }
    BnToolPanel(panel == ChromePanel.EraserType, anchor, close) { eraserTypePage(live) }
    BnToolPanel(panel == ChromePanel.Color, anchor, close) { colorPage(live, replacing = false) }
    BnToolPanel(panel == ChromePanel.ChangeColor, anchor, close) { colorPage(live, replacing = true) }
    BnToolPanel(panel == ChromePanel.Size, anchor, close) { sizePage(live) }
    BnToolPanel(panel == ChromePanel.TextSize, anchor, close) { textSizePage(live) }
    BnToolPanel(panel == ChromePanel.TextFont, anchor, close) { textFontPage(live) }
    BnToolPanel(panel == ChromePanel.TextStyle, anchor, close) { textStylePage(live) }
    BnToolPanel(panel == ChromePanel.TextAlign, anchor, close) { textAlignPage(live) }
    BnToolPanel(panel == ChromePanel.TextList, anchor, close) { textListPage(live) }
    BnToolPanel(panel == ChromePanel.TextBox, anchor, close) { textBoxPage(live) }
    BnToolPanel(panel == ChromePanel.Insert, insertAnchor, close, frosted = true) {
        PanelPage("Insert", 392.dp) {
            insertNow.value(close) { onOpenStickers(); setPanel(ChromePanel.Stickers) }
        }
    }
    BnToolPanel(panel == ChromePanel.Stickers, insertAnchor, close, frosted = true) {
        PanelPage("Stickers", 392.dp) { stickersNow.value(close) }
    }
}

private fun onOff(on: Boolean) = if (on) "On" else "Off"

@Composable
private fun Gap(h: Int = 10) = Spacer(Modifier.height(h.dp))

// ---- pens ----------------------------------------------------------------------------------

private val PenKinds = listOf(
    Triple(Tool.FOUNTAIN, "Fountain", BnToolIcons.fountain),
    Triple(Tool.BALL, "Ball", BnToolIcons.ballpoint),
    Triple(Tool.BRUSH, "Brush", BnToolIcons.brush),
)

private val PenChoices = PenKinds.map { (t, name, path) -> PanelChoice(t, name) { c -> BnPathIcon(path, c, size = 20.dp) } }

/** "Pen": the sample, the kind cards, tip, pressure and stabilization, then Pen settings. */
private fun penPage(l: Live) = PanelPage(
    "Pen", 320.dp,
    trailing = {
        val name = PenKinds.firstOrNull { it.first == l.s.tool }?.second ?: ""
        Text(name, style = BnType.caption.copy(color = BnTheme.colors.muted))
    },
) {
    val s = l.s
    val t = s.tool
    val pen = s.penOf(t)
    val setPen = { p: PenSettings -> l.change { it.withPen(t, p) } }
    PenSample(t, s.color, s.size, pen)
    Gap()
    PanelChoiceCards(PenChoices, t, { k -> l.change { it.copy(tool = k) } })
    when (t) {
        Tool.FOUNTAIN, Tool.CALLIGRAPHY -> PanelSliderRow("Tip sharpness", pen.sharpness, { setPen(pen.copy(sharpness = it)) }, divisions = 5)
        // the brush's sharpness is how long its ends taper
        Tool.BRUSH -> PanelSliderRow("Tip sharpness", pen.taper, { setPen(pen.copy(taper = it)) }, divisions = 5)
        else -> Unit
    }
    if (t == Tool.FOUNTAIN) PanelSliderRow("Pressure sensitivity", pen.pressure, { setPen(pen.copy(pressure = it)) }, divisions = 5)
    PanelSliderRow("Stabilization", pen.stabilization, { setPen(pen.copy(stabilization = it)) }, divisions = 5)
    // the finer sliders, right in the panel (no "More")
    when (t) {
        Tool.FOUNTAIN -> PanelSliderRow("Tip flatness", pen.flatness, { setPen(pen.copy(flatness = it)) })
        Tool.BRUSH -> PanelSliderRow("Pressure sensitivity", pen.pressure, { setPen(pen.copy(pressure = it)) })
        else -> Unit
    }
    PanelRule()
    val nav = LocalPanelNav.current
    PanelNavRow("Pen settings", { nav?.push(penSettingsPage(l)) })
}

/** "Pen settings": latency and the three pen gestures, each on its own page. */
private fun penSettingsPage(l: Live) = PanelPage("Pen settings", 340.dp) {
    val s = l.s
    val nav = LocalPanelNav.current
    // this pen's speed thinning and pressure curve
    val t = s.tool
    if (t == Tool.FOUNTAIN || t == Tool.BRUSH) {
        val pen = s.penOf(t)
        val setPen = { p: PenSettings -> l.change { it.withPen(t, p) } }
        if (t == Tool.FOUNTAIN) PanelSliderRow("Speed thinning", pen.speedThin, { setPen(pen.copy(speedThin = it)) })
        PressureCurveEditor(pen.curve) { setPen(pen.copy(curve = it)) }
        PanelRule()
    }
    PanelSwitchRow("Reduce latency", l.fast, { l.setFast(it) }, caption = "Ink appears faster under the pen tip.")
    PanelNavRow("Draw & hold", { nav?.push(drawHoldPage(l)) }, value = onOff(s.shapeSnap))
    PanelNavRow("Scribble to erase", { nav?.push(scribblePage(l)) }, value = onOff(s.scribbleErase))
    PanelNavRow("Circle to lasso", { nav?.push(circleLassoPage(l)) }, value = onOff(s.circleLasso))
}

private fun drawHoldPage(l: Live) = PanelPage("Draw & hold", 340.dp) {
    val s = l.s
    SnapPreview(circle = true, fill = s.holdFill)
    PanelSwitchRow(
        "Draw & hold", s.shapeSnap, { on -> l.change { it.copy(shapeSnap = on) } },
        caption = "Hold the pen still at the end of a stroke and it snaps into a neat shape.",
    )
    PanelSection("Advanced")
    PanelSwitchRow("Fill color", s.holdFill, { on -> l.change { it.copy(holdFill = on) } })
    PanelSwitchRow("Snap to other shapes", s.shapeSnapOthers, { on -> l.change { it.copy(shapeSnapOthers = on) } })
}

private fun scribblePage(l: Live) = PanelPage("Scribble to erase", 340.dp) {
    val s = l.s
    ScribblePreview()
    PanelSwitchRow("Scribble to erase", s.scribbleErase, { on -> l.change { it.copy(scribbleErase = on) } })
    PanelSwitchRow(
        "Erase shapes & highlighter too", s.scribbleAll, { on -> l.change { it.copy(scribbleAll = on) } },
        caption = "Scribble over handwriting with any pen or the pencil to erase it.",
    )
}

private fun circleLassoPage(l: Live) = PanelPage("Circle to lasso", 340.dp) {
    val s = l.s
    CircleLassoPreview()
    PanelSwitchRow(
        "Circle to lasso", s.circleLasso, { on -> l.change { it.copy(circleLasso = on) } },
        caption = "Draw a loop around anything and hold the pen on it to select and move it.",
    )
}

private fun highlighterPage(l: Live) = PanelPage("Highlighter", 340.dp) {
    val s = l.s
    val pen = s.penOf(Tool.HIGHLIGHTER)
    PenSample(Tool.HIGHLIGHTER, s.color, s.size, pen)
    PanelSliderRow("Stabilization", pen.stabilization, { v -> l.change { it.withPen(Tool.HIGHLIGHTER, pen.copy(stabilization = v)) } }, divisions = 5)
    BnDivider()
    PanelSwitchRow("Straight line", s.highlightStraight, { on -> l.change { it.copy(highlightStraight = on) } })
    if (s.highlightStraight) PanelSwitchRow(
        "Only level or upright", s.highlightLevel, { on -> l.change { it.copy(highlightLevel = on) } },
        caption = "Locks the stroke to 0° or 90°: clean underlines every time.",
    )
    PanelSwitchRow("Chisel tip", pen.chisel, { on -> l.change { it.withPen(Tool.HIGHLIGHTER, pen.copy(chisel = on)) } })
}

private fun pencilPage(l: Live) = PanelPage("Pencil", 320.dp, caption = "Grainy and soft, for sketches") {
    val s = l.s
    val pen = s.penOf(Tool.PENCIL)
    PenSample(Tool.PENCIL, s.color, s.size, pen)
    PanelSliderRow(
        "Strength", pen.shade, { v -> l.change { it.withPen(Tool.PENCIL, pen.copy(shade = v.coerceAtLeast(0.1f))) } },
        divisions = 5, valueText = "${(pen.shade * 100).roundToInt()}%",
    )
    BnDivider()
    PanelSliderRow("Pressure sensitivity", pen.pressure, { v -> l.change { it.withPen(Tool.PENCIL, pen.copy(pressure = v)) } })
    PanelSliderRow("Pressure curve", pen.curve, { v -> l.change { it.withPen(Tool.PENCIL, pen.copy(curve = v)) } })
    BnDivider()
    PanelSwitchRow("Faster ink", l.fast, { l.setFast(it) }, caption = "Draws a quick preview first, then the full texture.")
}

/** BadNotes' "Draw shapes": sketch roughly, hold, and it becomes a clean shape. */
private fun drawShapesPage(l: Live) = PanelPage("Draw shapes", 340.dp, caption = "Sketch roughly and it becomes a clean shape") {
    val s = l.s
    val nav = LocalPanelNav.current
    SnapPreview(circle = false, fill = s.shapeFill)
    BnDivider()
    PanelSwitchRow("Fill shapes", s.shapeFill, { on -> l.change { it.copy(shapeFill = on) } })
    PanelNavRow("Stroke settings", { nav?.push(strokePage(l)) })
}

/** BadNotes' sticky-note "Design": the six papers in the note's colour. */
private fun stickyDesignPage(l: Live) = PanelPage("Design", 300.dp) {
    val s = l.s
    val c = BnTheme.colors
    val nav = LocalPanelNav.current
    com.badnotes.ink.render.StickyPaper.names.indices.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (i in row) {
                val chosen = s.stickyStyle == i
                val color = s.color
                Box(
                    Modifier.weight(1f).aspectRatio(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (chosen) c.accent.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable { l.change { it.copy(stickyStyle = i) }; nav?.close() }
                        .padding(6.dp),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawIntoCanvas { cv ->
                            com.badnotes.ink.render.StickyPaper.draw(cv.nativeCanvas, i, color, 0f, 0f, size.width, size.height, size.width / 10f)
                        }
                    }
                }
            }
        }
    }
}

// ---- size ----------------------------------------------------------------------------------

private fun sizePage(l: Live) = PanelPage("Size", 300.dp) {
    val s = l.s
    PanelSliderRow(
        "Thickness", s.size, { v -> l.change { it.withSize(v) } },
        range = SizePresets.range(s.tool), valueText = "%.1f".format(s.size),
    )
    if (s.tool in INK_LINE_TOOLS) {
        PanelSection("Stroke style")
        BnSegmented(
            listOf(BnSegment(InkLine.SOLID, "Solid"), BnSegment(InkLine.DASHED, "Dashed"), BnSegment(InkLine.DOTTED, "Dotted")),
            s.lineOf(s.tool), { v -> l.change { it.withLine(v) } },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

// ---- tape ----------------------------------------------------------------------------------

private fun tapePage(l: Live, onRemoveAll: () -> Unit) = PanelPage("Tape", 330.dp, caption = "Cover answers, tap the tape to peek") {
    val s = l.s
    val pen = s.penOf(Tool.TAPE)
    val nav = LocalPanelNav.current
    // reads the tape pen when it runs: a custom tape is picked after its picture has loaded
    val pick = { i: Int -> l.change { it.withPen(Tool.TAPE, it.penOf(Tool.TAPE).copy(tapePattern = i)) } }
    TapePreview(s.color, pen.tapePattern)
    PanelSwitchRow("Straight tape", s.tapeStraight, { on -> l.change { it.copy(tapeStraight = on) } })
    PanelSection("Pattern", top = 8.dp)
    var all by remember { androidx.compose.runtime.mutableStateOf(false) }
    // BadNotes: four first, the rest under "More patterns"; the one in use always stays
    val shown = if (all) TapePatterns.names.indices.toList()
    else TapePatterns.defaults + listOf(pen.tapePattern).filter { it !in TapePatterns.defaults && it in TapePatterns.names.indices }
    // BadNotes: the patterns, the user's own (hold to remove), then a dashed + to draw one
    val mine by TapePatterns.custom.collectAsState()
    var removing by remember { androidx.compose.runtime.mutableStateOf<Pair<Int, androidx.compose.ui.geometry.Rect>?>(null) }
    TapeGrid(
        shown.map { i -> @Composable { TapeTile(i, s.color, pen.tapePattern == i) { pick(i) } } } +
            mine.map { i ->
                @Composable {
                    var at by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
                    Box(Modifier.onGloballyPositioned { at = it.boundsInWindow() }) {
                        TapeTile(i, s.color, pen.tapePattern == i, onLongClick = { removing = i to at }) { pick(i) }
                    }
                }
            } +
            // drawing your own tape is BadNotes Pro (own tapes already made stay usable)
            listOf(@Composable { DrawTapeTile { if (com.badnotes.ink.pro.Pro.require(com.badnotes.ink.pro.ProFeature.CUSTOM_TAPE)) nav?.push(doodlePage(l, s.color, pick)) } }),
    )
    PanelNavRow(if (all) "Fewer patterns" else "More patterns", { all = !all }, chevron = false)
    com.badnotes.ink.ui.components.BnAppleMenu(
        visible = removing != null,
        anchor = removing?.second ?: androidx.compose.ui.geometry.Rect.Zero,
        entries = listOf(
            com.badnotes.ink.ui.components.BnMenuItem("Remove pattern", icon = Lucide.Trash2, destructive = true, onTap = {
                removing?.first?.let { n ->
                    TapePatterns.hide(n)
                    if (pen.tapePattern == n) pick(1) // back to stripes, as BadNotes
                }
            }),
        ),
        onDismiss = { removing = null },
    )
    BnDivider()
    PanelNavRow("Remove all tape on page", { nav?.close(); onRemoveAll() }, icon = Lucide.Trash2, destructive = true, chevron = false)
}

/** Tiles three to a row. */
@Composable
private fun TapeGrid(tiles: List<@Composable () -> Unit>) {
    tiles.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (t in row) Box(Modifier.weight(1f)) { t() }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** A strip of tape in [pattern]; ringed when [chosen]. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TapeTile(pattern: Int, color: Int, chosen: Boolean, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = BnTheme.colors
    Box(
        Modifier.fillMaxWidth().aspectRatio(92f / 40f)
            .drawBehind {
                if (chosen) {
                    val r = 6.dp.toPx()
                    val o4 = 4.dp.toPx()
                    val o2 = 2.dp.toPx()
                    drawRoundRect(c.accent, Offset(-o4, -o4), Size(size.width + 2 * o4, size.height + 2 * o4), CornerRadius(r + o4))
                    drawRoundRect(c.surface, Offset(-o2, -o2), Size(size.width + 2 * o2, size.height + 2 * o2), CornerRadius(r + o2))
                }
            }
            .clip(RoundedCornerShape(6.dp))
            .combinedClickable(onLongClick = onLongClick, onClick = onClick),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawIntoCanvas { cv ->
                drawTapeSample(cv.nativeCanvas, android.graphics.RectF(0f, 0f, size.width, size.height), color, pattern)
            }
        }
    }
}

/** "Draw your own pattern": a tile the size of the patterns, a dashed outline with their corners, a + in the middle. */
@Composable
private fun DrawTapeTile(onClick: () -> Unit) {
    val c = BnTheme.colors
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier.fillMaxWidth().aspectRatio(92f / 40f).clip(RoundedCornerShape(6.dp))
            .clickable(onClickLabel = "Draw your own pattern", onClick = onClick)
            .drawBehind {
                val sw = 1.5.dp.toPx()
                drawRoundRect(
                    c.disabled, Offset(sw / 2, sw / 2), Size(size.width - sw, size.height - sw), CornerRadius(6.dp.toPx() - sw / 2),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        sw, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.5.dp.toPx())),
                    ),
                )
            },
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        androidx.compose.material3.Icon(Lucide.Plus, null, Modifier.size(maxHeight * 0.55f), tint = c.text2)
    }
}

/**
 * BadNotes' "Your pattern": draw on a square in the tape's colour, see the tape it makes, then
 * Undo, Clear or Save pattern (it is added to the patterns, chosen, and the panel goes back).
 */
private fun doodlePage(l: Live, color: Int, pick: (Int) -> Unit) = PanelPage("Your pattern", 330.dp, caption = "Draw what the tape repeats") {
    val c = BnTheme.colors
    val nav = LocalPanelNav.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val lines = remember { androidx.compose.runtime.mutableStateListOf<List<android.graphics.PointF>>() }
    var tick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val light = android.graphics.Color.luminance(color) > 0.55f
    val ink = if (light) Color(0x66000000) else Color(0xCCFFFFFF)
    Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
        Canvas(
            Modifier.size(220.dp).clip(RoundedCornerShape(12.dp)).background(Color(color))
                .border(1.dp, c.hairline, RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    val side = size.width.toFloat()
                    fun unit(o: Offset) = android.graphics.PointF((o.x / side - 0.5f).coerceIn(-0.5f, 0.5f), (o.y / side - 0.5f).coerceIn(-0.5f, 0.5f))
                    detectDragGestures(
                        onDragStart = { o -> lines.add(listOf(unit(o))); tick++ },
                        onDrag = { change, _ ->
                            // a point only every so often: hundreds made the tape lag
                            val p = unit(change.position)
                            val last = lines.lastOrNull() ?: return@detectDragGestures
                            val q = last.last()
                            if (kotlin.math.hypot(p.x - q.x, p.y - q.y) >= 0.015f) { lines[lines.lastIndex] = last + p; tick++ }
                        },
                    )
                },
        ) {
            tick
            val w = size.width
            val stroke = w * 0.09f * 0.85f
            for (line in lines) {
                val pts = line.map { Offset((it.x + 0.5f) * w, (it.y + 0.5f) * size.height) }
                if (pts.size == 1) { drawCircle(ink, stroke / 2, pts[0]); continue }
                val path = androidx.compose.ui.graphics.Path().apply { pts.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
                drawPath(path, ink, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
        }
    }
    Gap(12)
    // the tape it makes
    Canvas(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(6.dp)).background(Color(color))) {
        tick
        val h = size.height
        val k = h * 0.82f
        val stroke = k * 0.09f * 0.85f
        var x0 = 0f
        while (x0 < size.width) {
            for (line in lines) {
                val pts = line.map { Offset(x0 + h / 2 + it.x * k, h / 2 + it.y * k) }
                if (pts.size == 1) { drawCircle(ink, stroke / 2, pts[0]); continue }
                val path = androidx.compose.ui.graphics.Path().apply { pts.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
                drawPath(path, ink, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
            }
            x0 += h
        }
    }
    Gap(12)
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        com.badnotes.ink.ui.components.BnButton("Undo", if (lines.isEmpty()) null else ({ lines.removeAt(lines.lastIndex); tick++ }), kind = com.badnotes.ink.ui.components.BnButtonKind.Quiet)
        Spacer(Modifier.width(8.dp))
        com.badnotes.ink.ui.components.BnButton("Clear", if (lines.isEmpty()) null else ({ lines.clear(); tick++ }), kind = com.badnotes.ink.ui.components.BnButtonKind.Quiet)
        Spacer(Modifier.weight(1f))
        com.badnotes.ink.ui.components.BnButton(
            "Save pattern",
            if (lines.isEmpty()) null else ({
                val n = TapePatterns.saveDoodle(context, lines.toList())
                lines.clear(); tick++
                if (n != null) { pick(n); nav?.pop() }
            }),
            kind = com.badnotes.ink.ui.components.BnButtonKind.Primary,
        )
    }
}

// ---- eraser --------------------------------------------------------------------------------

private val EraserChoices = listOf(
    PanelChoice(EraserMode.PRECISE, "Precision") { c -> BnPathIcon(BnToolPaths.precision, c, size = 20.dp, stroke = 2f) },
    PanelChoice(EraserMode.STROKE, "Whole stroke") { c -> BnPathIcon(BnToolPaths.wholeStroke, c, size = 20.dp, stroke = 2f) },
)

private fun eraserTypePage(l: Live) = PanelPage("Eraser type", 330.dp) {
    val s = l.s
    EraserPreview(wholeStroke = s.eraserMode == EraserMode.STROKE)
    Gap()
    PanelChoiceCards(EraserChoices, s.eraserMode, { m -> l.change { it.copy(eraserMode = m) } }, gap = 8.dp)
    Gap()
    PanelCaption(if (s.eraserMode == EraserMode.PRECISE) "Precise erasing for small details" else "Erases whole strokes")
}

private fun eraseOnlyPage(l: Live, onClearPage: () -> Unit) = PanelPage(
    "Erase only", 330.dp,
    trailing = {
        val s = l.s
        val all = s.erasePen && s.erasePencil && s.eraseHighlighter && s.eraseTape
        PanelLink(if (all) "Deselect all" else "Select all") {
            val v = !all
            l.change { it.copy(erasePen = v, erasePencil = v, eraseHighlighter = v, eraseTape = v) }
        }
    },
) {
    val s = l.s
    val nav = LocalPanelNav.current
    PanelSwitchRow("Pen", s.erasePen, { on -> l.change { it.copy(erasePen = on) } })
    PanelSwitchRow("Pencil", s.erasePencil, { on -> l.change { it.copy(erasePencil = on) } })
    PanelSwitchRow("Highlighter", s.eraseHighlighter, { on -> l.change { it.copy(eraseHighlighter = on) } })
    PanelSwitchRow("Tape", s.eraseTape, { on -> l.change { it.copy(eraseTape = on) } })
    BnDivider(vertical = 6.dp)
    PanelSwitchRow("Back to last tool after erasing", s.eraserBack, { on -> l.change { it.copy(eraserBack = on) } })
    PanelNavRow("Clear page", { nav?.close(); onClearPage() }, icon = Lucide.Trash2, destructive = true, chevron = false)
}

// ---- laser ---------------------------------------------------------------------------------

private fun laserPage(l: Live) = PanelPage("Laser", 330.dp, caption = "For presenting: leaves no ink behind") {
    val s = l.s
    val color = Color(s.laserColor)
    LaserPreview(s.laserDot, color, s.laserGlow)
    Gap()
    PanelChoiceCards(
        listOf(
            PanelChoice(false, "Line laser") { c -> BnPathIcon(BnToolPaths.laserLine, c, size = 20.dp, stroke = 2f) },
            PanelChoice(true, "Dot pointer") { _ ->
                Canvas(Modifier.size(20.dp)) {
                    drawCircle(color.copy(alpha = 0.3f), 9.dp.toPx())
                    drawCircle(color, 7.dp.toPx())
                }
            },
        ),
        s.laserDot, { d -> l.change { it.copy(laserDot = d) } }, gap = 8.dp,
    )
    PanelSection("Line stays for")
    BnSegmented(
        LaserPointer.holds.map { ms -> BnSegment(ms, if (ms < 1000) "%.1f s".format(ms / 1000f) else "${ms / 1000} s") },
        s.laserHoldMs, { ms -> l.change { it.copy(laserHoldMs = ms) } }, Modifier.fillMaxWidth(),
    )
    PanelRule()
    BnToggleRow("Glow effect", s.laserGlow, { on -> l.change { it.copy(laserGlow = on) } })
}

// ---- lasso ---------------------------------------------------------------------------------

private val LassoChoices = listOf(
    PanelChoice(false, "Freeform") { c -> BnPathIcon(BnToolIcons.lasso, c, size = 20.dp, dashed = true) },
    PanelChoice(true, "Rectangle") { c -> BnPathIcon(BnToolPaths.rectangleLasso, c, size = 20.dp, dashed = true) },
)

private fun lassoPage(l: Live) = PanelPage("Lasso", 340.dp) {
    val s = l.s
    LassoPreview(s)
    Gap()
    PanelChoiceCards(LassoChoices, s.lassoRect, { r -> l.change { it.copy(lassoRect = r) } }, gap = 8.dp)
    PanelSection("Included in selection")
    PanelSwitchRow("Handwriting", s.lassoInk, { on -> l.change { it.copy(lassoInk = on) } })
    PanelSwitchRow("Highlighter", s.lassoHighlighter, { on -> l.change { it.copy(lassoHighlighter = on) } })
    // one switch for pictures: images and stickers go together
    PanelSwitchRow("Images & stickers", s.lassoImages || s.lassoStickers, { on -> l.change { it.copy(lassoImages = on, lassoStickers = on) } })
    // lines and arrows are shapes too (BadNotes has one switch for them all)
    PanelSwitchRow("Shapes", s.lassoShapes, { on -> l.change { it.copy(lassoShapes = on, lassoArrows = on) } })
    PanelSwitchRow("Text boxes", s.lassoText, { on -> l.change { it.copy(lassoText = on) } })
    PanelSwitchRow("Tape", s.lassoTape, { on -> l.change { it.copy(lassoTape = on) } })
    PanelSwitchRow("Sticky notes", s.lassoSticky, { on -> l.change { it.copy(lassoSticky = on) } })
}

// ---- shapes: stroke settings ---------------------------------------------------------------

private fun DrawScope.sampleLine(line: LineStyle, color: Color) {
    val y = size.height / 2
    val w = 2.dp.toPx()
    when (line) {
        LineStyle.NONE -> drawLine(color.copy(alpha = 0.25f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        LineStyle.SOLID -> drawLine(color, Offset(0f, y), Offset(size.width, y), w, StrokeCap.Round)
        LineStyle.DASHED -> drawLine(color, Offset(0f, y), Offset(size.width, y), w, StrokeCap.Butt, PathEffect.dashPathEffect(floatArrayOf(w * 4, w * 2.5f)))
        LineStyle.DOTTED -> drawLine(color, Offset(w, y), Offset(size.width, y), w, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(0.01f, w * 2)))
    }
}

private fun DrawScope.sampleArrow(head: ArrowHead, atStart: Boolean, color: Color) {
    val y = size.height / 2
    val w = 2.dp.toPx()
    val x0 = 2.dp.toPx()
    val x1 = size.width - 2.dp.toPx()
    drawLine(color, Offset(x0, y), Offset(x1, y), w, StrokeCap.Round)
    if (head == ArrowHead.NONE) return
    val reach = 8.dp.toPx()
    val tipX = if (atStart) x0 else x1
    val back = if (atStart) tipX + reach else tipX - reach
    val half = reach * 0.55f
    val mark = Path().apply { moveTo(back, y - half); lineTo(tipX, y); lineTo(back, y + half) }
    if (head == ArrowHead.FILLED) { mark.close(); drawPath(mark, color) }
    else drawPath(mark, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private val LineChoices = LineStyle.entries.map { ls ->
    PanelChoice(ls, ls.label) { c -> Canvas(Modifier.size(44.dp, 18.dp)) { sampleLine(ls, c) } }
}

private fun arrowChoices(atStart: Boolean) = ArrowHead.entries.map { h ->
    PanelChoice(h, h.label) { c -> Canvas(Modifier.size(44.dp, 18.dp)) { sampleArrow(h, atStart, c) } }
}

private val StartChoices = arrowChoices(true)
private val EndChoices = arrowChoices(false)

private fun strokePage(l: Live) = PanelPage("Stroke settings", 340.dp) {
    val s = l.s
    val style = s.shapeStyle()
    ShapeStylePreview(
        s.shapeLine, s.shapeRounded, s.shapeArrowStart, s.shapeArrowEnd, Color(style.color), style.width,
        if (s.shapeFill) Color(style.fill) else null,
    )
    PanelSection("Line")
    PanelChoiceCards(LineChoices, s.shapeLine, { v -> l.change { it.copy(shapeLine = v) } }, height = 52.dp)
    val width = s.sizeOf(Tool.SHAPE)
    val range = SizePresets.range(Tool.SHAPE)
    PanelSliderRow(
        "Width", width, { v -> l.change { it.copy(sizes = it.sizes + (Tool.SHAPE to v.coerceIn(range))) } },
        range = range, valueText = "%.1f".format(width),
    )
    PanelSwitchRow("Rounded corners", s.shapeRounded, { on -> l.change { it.copy(shapeRounded = on) } })
    PanelSection("Start arrow", top = 6.dp)
    PanelChoiceCards(StartChoices, s.shapeArrowStart, { v -> l.change { it.copy(shapeArrowStart = v) } }, height = 52.dp)
    PanelSection("End arrow")
    PanelChoiceCards(EndChoices, s.shapeArrowEnd, { v -> l.change { it.copy(shapeArrowEnd = v) } }, height = 52.dp)
    PanelSwitchRow("Snap to other shapes", s.shapeSnapOthers, { on -> l.change { it.copy(shapeSnapOthers = on) } })
}

// ---- colour ----------------------------------------------------------------------------------

/**
 * "Color" (from the + in the bar: a colour chosen joins the tool's row and is used) or
 * "Change color" (from the ringed colour: it changes in the row, live).
 */
private fun colorPage(l: Live, replacing: Boolean) = PanelPage(if (l.s.tool == Tool.TEXT) "Text Color" else if (replacing) "Change color" else "Color", 320.dp) {
    val tool = remember { l.s.tool }
    val key = remember { com.badnotes.ink.model.BarColors.key(tool) }
    var from by remember { androidx.compose.runtime.mutableIntStateOf(l.s.color) }
    val s = l.s
    ColorPanelBody(
        color = remember { s.color },
        presets = com.badnotes.ink.model.BarColors.presetsFor(tool),
        pinned = s.pinnedColors,
        setPinned = { list -> l.change { it.copy(pinnedColors = list) } },
        replacing = replacing,
        onChanged = { c ->
            if (tool == Tool.TEXT) {
                // BadNotes' text colour: just the colour, no row
                l.change { it.withColor(c) }
            } else if (replacing) {
                val old = from
                l.change { st -> st.withRow(key, st.rowOf(key).map { if (it == old) c else it }).withColor(c) }
                from = c
            } else {
                l.change { st -> val row = st.rowOf(key); (if (c in row) st else st.withRow(key, row + c)).withColor(c) }
            }
        },
        fill = if (tool == Tool.SHAPE) FillControl(
            s.shapeFill, s.shapeFillAlpha,
            setOn = { on -> l.change { it.copy(shapeFill = on) } },
            setOpacity = { v -> l.change { it.copy(shapeFillAlpha = v) } },
        ) else null,
    )
}

// ---- text (BadNotes' text bar) -----------------------------------------------------------------

private fun Live.fmt(f: (com.badnotes.ink.model.TextFormat) -> com.badnotes.ink.model.TextFormat) = change { it.copy(textFormat = f(it.textFormat)) }

private fun textSizePage(l: Live) = PanelPage("Size", 300.dp) {
    val s = l.s
    val r = SizePresets.range(Tool.TEXT)
    val applied = s.sizeOf(Tool.TEXT)
    // the thumb follows the finger; on a selected text box the applied size comes back a moment later
    var size by remember { androidx.compose.runtime.mutableFloatStateOf(applied) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(applied) { if (!dragging) size = applied }
    val sent = remember { floatArrayOf(Float.NaN) }
    fun to(v: Float) {
        // the thumb moves smoothly; the text takes whole sizes, once per new size
        size = v.coerceIn(r)
        val whole = size.roundToInt().toFloat()
        if (whole != sent[0]) {
            sent[0] = whole
            l.change { it.copy(sizes = it.sizes + (Tool.TEXT to whole)) }
        }
    }
    PanelSliderRow(
        "Size", size, { dragging = true; to(it) }, range = r, valueText = "${size.roundToInt()}",
        onChangeEnd = { dragging = false },
    )
    com.badnotes.ink.ui.components.PanelStepperRow(
        "Size", if (size > r.start) ({ to(size - 1f) }) else null, if (size < r.endInclusive) ({ to(size + 1f) }) else null,
    )
}

/** A font's name in the font itself, ticked when chosen. */
@Composable
private fun FontRow(name: String, family: String, chosen: Boolean, onPick: () -> Unit) {
    val c = BnTheme.colors
    // one FontFamily per font, kept: a new one each frame would miss the text layout cache
    val font = androidx.compose.runtime.remember(family) {
        androidx.compose.ui.text.font.FontFamily(com.badnotes.ink.model.TextFonts.typeface(family, false, false))
    }
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onPick).padding(horizontal = 6.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(
            name, Modifier.weight(1f),
            style = BnType.body.copy(
                color = c.text, fontSize = androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp),
                fontFamily = font,
            ),
        )
        if (chosen) androidx.compose.material3.Icon(Lucide.Check, null, Modifier.size(18.dp), tint = c.accent)
    }
}

private fun textFontPage(l: Live) = PanelPage("Font", 260.dp) {
    val nav = LocalPanelNav.current
    val now = l.s.textFormat.font
    for ((name, family) in com.badnotes.ink.model.TextFonts.main) {
        FontRow(name, family, now == family) { l.fmt { it.copy(font = family) }; nav?.close() }
    }
    Gap()
    PanelNavRow("More Fonts…", { nav?.push(moreFontsPage(l)) })
}

/** "Custom fonts": the .ttf / .otf files the user imported, and Import font… to add one. */
@Composable
private fun CustomFonts(l: Live) {
    val nav = LocalPanelNav.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val fonts by com.badnotes.ink.model.TextFonts.custom.collectAsState()
    var failed by remember { androidx.compose.runtime.mutableStateOf(false) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val family = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.badnotes.ink.model.TextFonts.import(context, uri)
            }
            failed = family == null
            if (family != null) l.fmt { it.copy(font = family) }
        }
    }
    PanelSection("Custom fonts", top = 8.dp)
    val now = l.s.textFormat.font
    for (family in fonts) {
        FontRow(com.badnotes.ink.model.TextFonts.nameOf(family), family, now == family) { l.fmt { it.copy(font = family) }; nav?.close() }
    }
    // importing fonts is BadNotes Pro (imported ones stay usable)
    PanelNavRow("Import font…", { if (com.badnotes.ink.pro.Pro.require(com.badnotes.ink.pro.ProFeature.FONTS)) pick.launch(FontTypes) }, icon = Lucide.Plus, chevron = false)
    if (failed) PanelCaption("That file isn't a font this device can read. Pick a .ttf or .otf file.")
}

/** What the font picker offers: font files (many file apps call them octet-stream). */
private val FontTypes = arrayOf(
    "font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf",
    "application/font-sfnt", "application/vnd.ms-opentype", "application/octet-stream",
)

private fun moreFontsPage(l: Live) = PanelPage("More Fonts", 280.dp) {
    val nav = LocalPanelNav.current
    val now = l.s.textFormat.font
    for ((family, name) in com.badnotes.ink.model.TextFonts.more) {
        FontRow(name, family, now == family) { l.fmt { it.copy(font = family) }; nav?.close() }
    }
    // imported fonts and Import font… live here, under the extra fonts
    CustomFonts(l)
}

/** A row of on/off chips, spaced out. */
@Composable
private fun ChipRow(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, content = content)

@Composable
private fun FormatChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, onClick: () -> Unit) =
    com.badnotes.ink.ui.components.BnSubButton(label, onClick, icon = icon, selected = on, tinted = true, iconSize = 20.dp)

private fun textStylePage(l: Live) = PanelPage("Style", 260.dp) {
    val f = l.s.textFormat
    ChipRow {
        FormatChip("Bold", androidx.compose.material.icons.Icons.Outlined.FormatBold, f.bold) { l.fmt { it.copy(bold = !it.bold) } }
        FormatChip("Italic", androidx.compose.material.icons.Icons.Outlined.FormatItalic, f.italic) { l.fmt { it.copy(italic = !it.italic) } }
        FormatChip("Underline", androidx.compose.material.icons.Icons.Outlined.FormatUnderlined, f.underline) { l.fmt { it.copy(underline = !it.underline) } }
        FormatChip("Strikethrough", androidx.compose.material.icons.Icons.Outlined.FormatStrikethrough, f.strike) { l.fmt { it.copy(strike = !it.strike) } }
    }
}

private fun textAlignPage(l: Live) = PanelPage("Alignment", 280.dp) {
    val f = l.s.textFormat
    val nav = LocalPanelNav.current
    ChipRow {
        FormatChip("Left", androidx.compose.material.icons.Icons.Outlined.FormatAlignLeft, f.align == com.badnotes.ink.model.TextFormat.ALIGN_LEFT) { l.fmt { it.copy(align = com.badnotes.ink.model.TextFormat.ALIGN_LEFT) } }
        FormatChip("Center", androidx.compose.material.icons.Icons.Outlined.FormatAlignCenter, f.align == com.badnotes.ink.model.TextFormat.ALIGN_CENTER) { l.fmt { it.copy(align = com.badnotes.ink.model.TextFormat.ALIGN_CENTER) } }
        FormatChip("Right", androidx.compose.material.icons.Icons.Outlined.FormatAlignRight, f.align == com.badnotes.ink.model.TextFormat.ALIGN_RIGHT) { l.fmt { it.copy(align = com.badnotes.ink.model.TextFormat.ALIGN_RIGHT) } }
    }
    Gap()
    PanelNavRow(
        "Line Height", { nav?.push(lineHeightPage(l)) }, icon = androidx.compose.material.icons.Icons.Outlined.FormatLineSpacing,
        value = if (f.lineHeight == null) "Automatic" else null,
    )
}

private fun lineHeightPage(l: Live) = PanelPage("Line Height", 300.dp) {
    val f = l.s.textFormat
    val size = l.s.sizeOf(Tool.TEXT)
    val points = size * (f.lineHeight ?: (4f / 3f))
    fun to(v: Float) = l.fmt { it.copy(lineHeight = (v / size).coerceIn(0.8f, 3f)) }
    PanelSliderRow("Line height", points.coerceIn(size * 0.8f, size * 3f), { to(it) }, range = (size * 0.8f)..(size * 3f), valueText = "${points.roundToInt()}")
    com.badnotes.ink.ui.components.PanelStepperRow("Line height", { to(points - 1f) }, { to(points + 1f) })
    PanelSwitchRow("Automatic", f.lineHeight == null, { on -> l.fmt { it.copy(lineHeight = if (on) null else 4f / 3f) } })
}

private fun textListPage(l: Live) = PanelPage("List", 240.dp) {
    val f = l.s.textFormat
    fun pick(list: Int) = l.fmt { it.copy(list = if (it.list == list) com.badnotes.ink.model.TextFormat.LIST_NONE else list) }
    ChipRow {
        FormatChip("Bullets", androidx.compose.material.icons.Icons.Outlined.FormatListBulleted, f.list == com.badnotes.ink.model.TextFormat.LIST_BULLETS) { pick(com.badnotes.ink.model.TextFormat.LIST_BULLETS) }
        FormatChip("Numbers", androidx.compose.material.icons.Icons.Outlined.FormatListNumbered, f.list == com.badnotes.ink.model.TextFormat.LIST_NUMBERS) { pick(com.badnotes.ink.model.TextFormat.LIST_NUMBERS) }
    }
}

/** BadNotes' box styles: none, then nine (fill, border). */
private val BoxPresets: List<Pair<Int?, Int?>> = listOf(
    null to null, 0xFF2E3440.toInt() to null, 0xFFB2F35C.toInt() to null, 0xFFFFD7CC.toInt() to null,
    0xFFFFFFFF.toInt() to 0xFFD0D0D0.toInt(), 0xFFF25656.toInt() to null, 0xFFFFF36B.toInt() to null,
    0xFFEAF2FF.toInt() to null, 0xFF4A5A85.toInt() to null, 0xFFFFFFFF.toInt() to null,
)

private fun textBoxPage(l: Live) = PanelPage("Text Box Style", 320.dp) {
    var tab by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val f = l.s.textFormat
    val c = BnTheme.colors
    val nav = LocalPanelNav.current
    BnSegmented(listOf(BnSegment(0, "Presets"), BnSegment(1, "Advanced")), tab, { tab = it }, Modifier.fillMaxWidth())
    Gap(12)
    if (tab == 0) {
        BoxPresets.chunked(5).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                for ((fill, border) in row) {
                    val chosen = f.boxFill == fill && (f.boxBorder == border || border == null)
                    Box(
                        Modifier.padding(4.dp).size(40.dp).clip(RoundedCornerShape(8.dp))
                            .background(fill?.let { Color(it) } ?: Color.Transparent)
                            .drawBehind {
                                if (fill == null) drawLine(c.muted, Offset(size.width * 0.2f, size.height * 0.8f), Offset(size.width * 0.8f, size.height * 0.2f), 1.5.dp.toPx())
                                val w = if (chosen) 2.5.dp.toPx() else 1.dp.toPx()
                                drawRoundRect(if (chosen) c.accent else c.hairline, style = Stroke(w), cornerRadius = CornerRadius(8.dp.toPx()))
                            }
                            .clickable {
                                l.change { st ->
                                    val now = st.textFormat
                                    // light text on a dark background
                                    val dark = fill != null && Color(fill).luminance() < 0.25f
                                    val ink = st.color == 0xFF000000.toInt() || st.color == 0xFF202124.toInt()
                                    val next = st.copy(textFormat = now.copy(
                                        boxFill = fill, boxBorder = border ?: now.boxBorder,
                                        boxBorderWidth = if (border != null && now.boxBorderWidth == 0f) 1f else now.boxBorderWidth,
                                    ))
                                    if (dark && ink) next.withColor(0xFFFFFFFF.toInt()) else next
                                }
                            },
                    )
                }
            }
        }
    } else {
        PanelNavRow("Background Color", { nav?.push(boxColorPage(l, fill = true)) })
        PanelNavRow("Border Color", { nav?.push(boxColorPage(l, fill = false)) })
        com.badnotes.ink.ui.components.PanelStepperRow(
            "Round Corner  ${f.boxRadius.roundToInt()}",
            if (f.boxRadius > 0f) ({ l.fmt { it.copy(boxRadius = (it.boxRadius - 1f).coerceAtLeast(0f)) } }) else null,
            if (f.boxRadius < 40f) ({ l.fmt { it.copy(boxRadius = it.boxRadius + 1f) } }) else null,
        )
        PanelSwitchRow("Shadow", f.boxShadow, { on -> l.fmt { it.copy(boxShadow = on) } })
        com.badnotes.ink.ui.components.PanelStepperRow(
            "Border  ${f.boxBorderWidth.roundToInt()}",
            if (f.boxBorderWidth > 0f) ({ l.fmt { it.copy(boxBorderWidth = (it.boxBorderWidth - 1f).coerceAtLeast(0f)) } }) else null,
            if (f.boxBorderWidth < 12f) ({ l.fmt { it.copy(boxBorderWidth = it.boxBorderWidth + 1f, boxBorder = it.boxBorder ?: 0xFF202124.toInt()) } }) else null,
        )
        val pad = f.boxPadding ?: com.badnotes.ink.model.TextFormat.PADDING
        com.badnotes.ink.ui.components.PanelStepperRow(
            "Padding  ${pad.roundToInt()}",
            if (pad > 0f) ({ l.fmt { it.copy(boxPadding = (pad - 1f).coerceAtLeast(0f)) } }) else null,
            if (pad < 40f) ({ l.fmt { it.copy(boxPadding = pad + 1f) } }) else null,
        )
    }
}

/** The box's background or border colour, from the colour panel. */
private fun boxColorPage(l: Live, fill: Boolean) = PanelPage(if (fill) "Background Color" else "Border Color", 320.dp) {
    val s = l.s
    ColorPanelBody(
        color = remember { (if (fill) s.textFormat.boxFill else s.textFormat.boxBorder) ?: 0xFFFFFFFF.toInt() },
        presets = com.badnotes.ink.model.BarColors.presets,
        pinned = s.pinnedColors,
        setPinned = { list -> l.change { it.copy(pinnedColors = list) } },
        replacing = true,
        onChanged = { col ->
            l.fmt { if (fill) it.copy(boxFill = col) else it.copy(boxBorder = col, boxBorderWidth = if (it.boxBorderWidth == 0f) 1f else it.boxBorderWidth) }
        },
        fill = null,
    )
}

// ---- the selection bar's panels ----------------------------------------------------------------

/**
 * A selected text box's text bar panels (BadNotes' TextFormatBar on the selection): the tool's
 * own pages, on a [ToolState] made from the box. [set] gets the changed state.
 */
@Composable
fun SelectedTextPanels(panel: ToolPanel?, anchor: BnAnchor, close: () -> Unit, state: ToolState, set: (ToolState) -> Unit) {
    val stateNow = rememberUpdatedState(state)
    val setNow = rememberUpdatedState(set)
    val off = remember { androidx.compose.runtime.mutableStateOf(false) }
    val noLatency = rememberUpdatedState<(Boolean) -> Unit> { }
    val live = remember { Live(stateNow, setNow, off, noLatency) }
    BnToolPanel(panel == ToolPanel.Color, anchor, close) { colorPage(live, replacing = false) }
    BnToolPanel(panel == ToolPanel.TextSize, anchor, close) { textSizePage(live) }
    BnToolPanel(panel == ToolPanel.TextFont, anchor, close) { textFontPage(live) }
    BnToolPanel(panel == ToolPanel.TextStyle, anchor, close) { textStylePage(live) }
    BnToolPanel(panel == ToolPanel.TextAlign, anchor, close) { textAlignPage(live) }
    BnToolPanel(panel == ToolPanel.TextList, anchor, close) { textListPage(live) }
    BnToolPanel(panel == ToolPanel.TextBox, anchor, close) { textBoxPage(live) }
}

/** "Stroke settings" of selected shapes (BadNotes' shapeStrokePage): applied as it changes. */
fun selectionStrokePage(
    style: State<com.badnotes.ink.model.ShapeStyle>,
    change: ((com.badnotes.ink.model.ShapeStyle) -> com.badnotes.ink.model.ShapeStyle) -> Unit,
) = PanelPage("Stroke settings", 340.dp) {
    val st = style.value
    ShapeStylePreview(
        st.line, st.rounded, st.arrowStart, st.arrowEnd, Color(st.color), st.width,
        if (st.fill != 0) Color(st.fill) else null,
    )
    PanelSection("Line")
    PanelChoiceCards(LineChoices, st.line, { v -> change { it.copy(line = v) } }, height = 52.dp)
    val range = SizePresets.range(Tool.SHAPE)
    // not reset from the applied width while dragging: that comes back a moment later and would pull the thumb back
    var w by remember { androidx.compose.runtime.mutableFloatStateOf(st.width) }
    PanelSliderRow("Width", w, { v -> w = v.coerceIn(range); change { it.copy(width = w) } }, range = range, valueText = "%.1f".format(w))
    PanelSwitchRow("Rounded corners", st.rounded, { on -> change { it.copy(rounded = on) } })
    PanelSection("Start arrow", top = 6.dp)
    PanelChoiceCards(StartChoices, st.arrowStart, { v -> change { it.copy(arrowStart = v) } }, height = 52.dp)
    PanelSection("End arrow")
    PanelChoiceCards(EndChoices, st.arrowEnd, { v -> change { it.copy(arrowEnd = v) } }, height = 52.dp)
}

/** "Resize" (BadNotes): a size in percent, applied by the row under it. */
fun selectionResizePage(onResize: (Float) -> Unit) = PanelPage("Resize", 300.dp) {
    var percent by remember { androidx.compose.runtime.mutableFloatStateOf(100f) }
    val nav = com.badnotes.ink.ui.components.LocalPanelNav.current
    PanelSliderRow("Size", percent, { percent = it.roundToInt().toFloat() }, range = 25f..300f, valueText = "${percent.roundToInt()}%")
    Gap(12)
    PanelNavRow("Resize", { onResize(percent / 100f); nav?.close() }, chevron = false)
}

/** The colour of what is selected ("Color", or "Change Color" for sticky notes), applied as it is tapped. */
fun selectionColorPage(
    title: String,
    color: Int?,
    presets: List<Int>,
    pinned: State<List<Int>>,
    setPinned: (List<Int>) -> Unit,
    onChanged: (Int) -> Unit,
    fill: State<FillControl?>,
) = PanelPage(title, 320.dp) {
    ColorPanelBody(
        color = color, presets = presets, pinned = pinned.value, setPinned = setPinned,
        replacing = false, onChanged = onChanged, fill = fill.value,
    )
}

/**
 * The pen's pressure curve, drawn: pressure in, line weight out. Drag the handle up for a soft
 * curve (a light touch already draws thick) or down for a firm one. [curve] is 0..1, as
 * [PenParams.gamma] reads it (0 = gamma 0.5, 0.5 = linear, 1 = gamma 2).
 */
@Composable
private fun PressureCurveEditor(curve: Float, onChange: (Float) -> Unit) {
    val c = BnTheme.colors
    val gamma = if (curve < 0.5f) 0.5f + curve else 2f * curve
    val latest = rememberUpdatedState(onChange)
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Pressure curve", Modifier.weight(1f), style = BnType.body.copy(color = c.text))
            Text(
                when { gamma < 0.85f -> "Soft"; gamma > 1.2f -> "Firm"; else -> "Linear" },
                style = BnType.caption.copy(color = c.muted),
            )
        }
        Spacer(Modifier.height(8.dp))
        Canvas(
            Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(10.dp)).background(c.sunkenSoft)
                .pointerInput(Unit) {
                    fun at(y: Float) {
                        // the handle sits at half pressure: its height is 0.5^gamma
                        val out = (1f - y / size.height).coerceIn(0.25f, 0.7071f)
                        val g = (kotlin.math.ln(out) / kotlin.math.ln(0.5f)).coerceIn(0.5f, 2f)
                        latest.value(if (g <= 1f) g - 0.5f else g / 2f)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume(); at(down.position.y)
                        while (true) {
                            val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            ch.consume(); at(ch.position.y)
                        }
                    }
                },
        ) {
            val w = size.width
            val h = size.height
            val hair = 1.dp.toPx()
            for (i in 1..3) {
                drawLine(c.hairline, Offset(w * i / 4f, 0f), Offset(w * i / 4f, h), hair)
                drawLine(c.hairline, Offset(0f, h * i / 4f), Offset(w, h * i / 4f), hair)
            }
            drawLine(c.disabled, Offset(0f, h), Offset(w, 0f), hair, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
            val path = androidx.compose.ui.graphics.Path()
            for (i in 0..48) {
                val x = i / 48f
                val y = Math.pow(x.toDouble(), gamma.toDouble()).toFloat()
                if (i == 0) path.moveTo(0f, h) else path.lineTo(x * w, h - y * h)
            }
            drawPath(path, c.accent, style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
            val hy = h - Math.pow(0.5, gamma.toDouble()).toFloat() * h
            drawCircle(Color.Black.copy(alpha = 0.15f), 10.dp.toPx(), Offset(w / 2f, hy + 1.dp.toPx()))
            drawCircle(Color.White, 9.dp.toPx(), Offset(w / 2f, hy))
            drawCircle(c.accent, 9.dp.toPx(), Offset(w / 2f, hy), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("Light", Modifier.weight(1f), style = BnType.caption.copy(color = c.muted))
            Text("Pressure", style = BnType.caption.copy(color = c.muted))
            Text("Hard", Modifier.weight(1f), style = BnType.caption.copy(color = c.muted, textAlign = androidx.compose.ui.text.style.TextAlign.End))
        }
    }
}
