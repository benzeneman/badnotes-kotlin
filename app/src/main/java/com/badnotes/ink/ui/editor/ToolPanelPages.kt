package com.badnotes.ink.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
    BnToolPanel(panel == ChromePanel.Insert, insertAnchor, close) {
        PanelPage("Insert", 392.dp) {
            insertNow.value(close) { onOpenStickers(); setPanel(ChromePanel.Stickers) }
        }
    }
    BnToolPanel(panel == ChromePanel.Stickers, insertAnchor, close) {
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
    Triple(Tool.CALLIGRAPHY, "Calligraphy", BnToolIcons.calligraphy),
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
    PanelRule()
    val nav = LocalPanelNav.current
    PanelNavRow("Pen settings", { nav?.push(penSettingsPage(l)) })
}

/** "Pen settings": latency and the three pen gestures, each on its own page. */
private fun penSettingsPage(l: Live) = PanelPage("Pen settings", 340.dp) {
    val s = l.s
    val nav = LocalPanelNav.current
    PanelSwitchRow("Reduce latency", l.fast, { l.setFast(it) }, caption = "Ink appears faster under the pen tip.")
    PanelNavRow("Draw & hold", { nav?.push(drawHoldPage(l)) }, value = onOff(s.shapeSnap))
    PanelNavRow("Scribble to erase", { nav?.push(scribblePage(l)) }, value = onOff(s.scribbleErase))
    PanelNavRow("Circle to lasso", { nav?.push(circleLassoPage(l)) }, value = onOff(s.circleLasso))
    if (s.tool != Tool.BALL) PanelNavRow("More options", { nav?.push(penExtrasPage(l)) })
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

/** This app's own pen settings that BadNotes doesn't have, kept out of the way. */
private fun penExtrasPage(l: Live) = PanelPage("More options", 340.dp) {
    val s = l.s
    val t = s.tool
    val pen = s.penOf(t)
    val setPen = { p: PenSettings -> l.change { it.withPen(t, p) } }
    when (t) {
        Tool.FOUNTAIN -> {
            PanelSliderRow("Tip flatness", pen.flatness, { setPen(pen.copy(flatness = it)) })
            PanelSliderRow("Speed thinning", pen.speedThin, { setPen(pen.copy(speedThin = it)) })
            PanelSliderRow("Pressure curve", pen.curve, { setPen(pen.copy(curve = it)) })
        }
        Tool.BRUSH, Tool.PENCIL -> {
            PanelSliderRow("Pressure sensitivity", pen.pressure, { setPen(pen.copy(pressure = it)) })
            PanelSliderRow("Pressure curve", pen.curve, { setPen(pen.copy(curve = it)) })
        }
        Tool.HIGHLIGHTER -> PanelSwitchRow("Chisel tip", pen.chisel, { setPen(pen.copy(chisel = it)) })
        else -> Unit
    }
}

private fun highlighterPage(l: Live) = PanelPage("Highlighter", 340.dp) {
    val s = l.s
    val pen = s.penOf(Tool.HIGHLIGHTER)
    PenSample(Tool.HIGHLIGHTER, s.color, s.size, pen)
    PanelSliderRow(
        "Opacity", pen.opacity, { v -> l.change { it.withPen(Tool.HIGHLIGHTER, pen.copy(opacity = v.coerceAtLeast(0.1f))) } },
        range = 0.1f..1f, divisions = 6, valueText = "${(pen.opacity * 100).roundToInt()}%",
    )
    PanelSliderRow("Stabilization", pen.stabilization, { v -> l.change { it.withPen(Tool.HIGHLIGHTER, pen.copy(stabilization = v)) } }, divisions = 5)
    BnDivider()
    PanelSwitchRow("Straight line", s.highlightStraight, { on -> l.change { it.copy(highlightStraight = on) } })
    if (s.highlightStraight) PanelSwitchRow(
        "Only level or upright", s.highlightLevel, { on -> l.change { it.copy(highlightLevel = on) } },
        caption = "Locks the stroke to 0° or 90°: clean underlines every time.",
    )
    val nav = LocalPanelNav.current
    PanelNavRow("More options", { nav?.push(penExtrasPage(l)) })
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
    PanelSwitchRow("Faster ink", l.fast, { l.setFast(it) }, caption = "Draws a quick preview first, then the full texture.")
    val nav = LocalPanelNav.current
    PanelNavRow("More options", { nav?.push(penExtrasPage(l)) })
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
    TapePreview(s.color, pen.tapePattern)
    PanelSwitchRow("Straight tape", s.tapeStraight, { on -> l.change { it.copy(tapeStraight = on) } })
    PanelSection("Pattern", top = 8.dp)
    val c = BnTheme.colors
    var all by remember { androidx.compose.runtime.mutableStateOf(false) }
    // BadNotes: four first, the rest under "More patterns"; the one in use always stays
    val shown = if (all) TapePatterns.names.indices.toList()
    else TapePatterns.defaults + listOf(pen.tapePattern).filter { it !in TapePatterns.defaults && it in TapePatterns.names.indices }
    shown.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (i in row) {
                val chosen = pen.tapePattern == i
                val color = s.color
                Box(
                    Modifier.weight(1f).aspectRatio(92f / 40f)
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
                        .clickable { l.change { it.withPen(Tool.TAPE, pen.copy(tapePattern = i)) } },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawIntoCanvas { cv ->
                            drawTapeSample(cv.nativeCanvas, android.graphics.RectF(0f, 0f, size.width, size.height), color, i)
                        }
                    }
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    PanelNavRow(if (all) "Fewer patterns" else "More patterns", { all = !all }, chevron = false)
    BnDivider()
    PanelNavRow("Remove all tape on page", { nav?.close(); onRemoveAll() }, icon = Lucide.Trash2, destructive = true, chevron = false)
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
    val nav = LocalPanelNav.current
    LassoPreview(s)
    Gap()
    PanelChoiceCards(LassoChoices, s.lassoRect, { r -> l.change { it.copy(lassoRect = r) } }, gap = 8.dp)
    PanelSection("Included in selection")
    PanelSwitchRow("Handwriting", s.lassoInk, { on -> l.change { it.copy(lassoInk = on) } })
    PanelSwitchRow("Images", s.lassoImages, { on -> l.change { it.copy(lassoImages = on) } })
    PanelSwitchRow("Shapes", s.lassoShapes, { on -> l.change { it.copy(lassoShapes = on) } })
    PanelSwitchRow("Arrows", s.lassoArrows, { on -> l.change { it.copy(lassoArrows = on) } })
    PanelSwitchRow("Text boxes", s.lassoText, { on -> l.change { it.copy(lassoText = on) } })
    PanelSwitchRow("Tape", s.lassoTape, { on -> l.change { it.copy(lassoTape = on) } })
    PanelSwitchRow("Sticky notes", s.lassoSticky, { on -> l.change { it.copy(lassoSticky = on) } })
    PanelNavRow("More options", {
        nav?.push(
            PanelPage("More options", 340.dp) {
                val now = l.s
                PanelSwitchRow("Highlighter", now.lassoHighlighter, { on -> l.change { it.copy(lassoHighlighter = on) } })
                PanelSwitchRow("Stickers", now.lassoStickers, { on -> l.change { it.copy(lassoStickers = on) } })
            },
        )
    })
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
    // this app's shapes that BadNotes' bar doesn't have
    PanelSection("More shapes")
    for (k in ShapeKind.entries.filter { it !in BAR_SHAPES }) {
        PanelNavRow(
            k.label, { l.change { it.copy(tool = Tool.SHAPE, shapeKind = k) } },
            leading = { BnPathIcon(shapePath(k), BnTheme.colors.text, size = 20.dp) },
            checked = s.shapeKind == k, chevron = false,
        )
    }
}

// ---- colour ----------------------------------------------------------------------------------

/**
 * "Color" (from the + in the bar: a colour chosen joins the tool's row and is used) or
 * "Change color" (from the ringed colour: it changes in the row, live).
 */
private fun colorPage(l: Live, replacing: Boolean) = PanelPage(if (replacing) "Change color" else "Color", 320.dp) {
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
            if (replacing) {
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
