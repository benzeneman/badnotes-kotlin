package com.badnotes.ink.ui.editor

import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatAlignLeft
import androidx.compose.material.icons.outlined.FormatAlignRight
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.FormatListNumbered
import android.content.Context
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.ZoomIn
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.interaction.collectIsPressedAsState
import com.badnotes.ink.model.EraserMode
import com.badnotes.ink.model.Palette
import com.badnotes.ink.model.ShapeKind
import com.badnotes.ink.model.SizePresets
import com.badnotes.ink.model.Tool
import com.badnotes.ink.model.ToolState
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.BnBarRule
import com.badnotes.ink.ui.components.BnColorDot
import com.badnotes.ink.ui.components.BnDragHandle
import com.badnotes.ink.ui.components.BnFlex
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnPathIcon
import com.badnotes.ink.ui.components.BnSizeMark
import com.badnotes.ink.ui.components.BnSubButton
import com.badnotes.ink.ui.components.BnToolButton
import com.badnotes.ink.ui.components.BnToolIcons
import com.badnotes.ink.ui.components.BnToolPaths
import com.badnotes.ink.ui.components.BnToolPill
import com.badnotes.ink.ui.components.BnToolSize
import com.badnotes.ink.ui.components.bnAnchor
import com.badnotes.ink.ui.components.BnAddColorDot
import com.badnotes.ink.model.PEN_KINDS
import com.badnotes.ink.ui.components.bnDockFrame
import com.badnotes.ink.ui.components.bnSubBarFrame
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnArt
import com.badnotes.ink.ui.theme.BnColors
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * The editor's header, tool dock and sub-bar, copied from BadNotes (editor.dart's header,
 * toolbar.dart's dock, floating_toolbar.dart, tool_bars.dart). Only how the tools are shown and
 * picked lives here: what a tool does is still ToolState and the canvas.
 */

const val EDGE_DEFAULT = -1
const val EDGE_TOP = 0
const val EDGE_LEFT = 1
const val EDGE_RIGHT = 2
const val EDGE_BOTTOM = 3

private const val LIFT_NONE = 0
private const val LIFT_BAR = 1
private const val LIFT_HEADER = 2

/** Room the floating toolbar (dock, gap and sub-bar) takes from each side of the canvas, in px. */
@androidx.compose.runtime.Immutable
data class ToolbarRoom(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    companion object { val None = ToolbarRoom() }
}

/**
 * Keeps a pill pinned to the canvas's sides clear of the floating toolbar, on whichever edge
 * the bar is (padding by the bar's room). [top] false leaves the top alone (for pills the bar
 * steps around). The room is read while laying out, so a moving bar never recomposes.
 */
fun Modifier.clearOfToolbar(chrome: ToolbarChrome, top: Boolean = true): Modifier = layout { m, c ->
    val r = chrome.room
    val l = r.left.roundToInt(); val t = if (top) r.top.roundToInt() else 0
    val rr = r.right.roundToInt(); val b = r.bottom.roundToInt()
    val p = m.measure(c.offset(-(l + rr), -(t + b)))
    layout((p.width + l + rr).coerceIn(c.minWidth, c.maxWidth), (p.height + t + b).coerceIn(c.minHeight, c.maxHeight)) { p.place(l, t) }
}

/** Where the floating toolbar sits: BadNotes' floatingToolbarEdge and floatingToolbarAlong. */
object ToolbarPrefs {
    private fun p(c: Context) = c.getSharedPreferences("editor_toolbar", Context.MODE_PRIVATE)
    fun edge(c: Context) = p(c).getInt("edge", EDGE_DEFAULT)
    fun along(c: Context) = p(c).getFloat("along", 0.5f)
    fun save(c: Context, edge: Int, along: Float) = p(c).edit().putInt("edge", edge).putFloat("along", along).apply()
}

/**
 * The toolbar's place and its drag: lift (hold the bar 280 ms, or drag its handle), a small
 * round pen follows the finger, a glowing line shows the edge it will go to, and on drop the pen
 * glides there on a critically damped spring and opens into the bar. Positions are window
 * coordinates; the pen's position is read only while laying out, so a drag never recomposes.
 */
@Stable
class ToolbarChrome(private val context: Context, private val scope: CoroutineScope, private val view: View) {
    var edge by mutableIntStateOf(ToolbarPrefs.edge(context))
    var along by mutableFloatStateOf(ToolbarPrefs.along(context))

    /** Width classes of the editor (BadNotes: compact < 520, phone < 600, header tools ≥ 1000). */
    var compact by mutableStateOf(false)
    var phone by mutableStateOf(false)
    var wide by mutableStateOf(false)
    /** Tools can be shown at all (not reading mode). */
    var showsTools by mutableStateOf(true)
    /**
     * The note has been open a moment: the bar's own changes (moving it) animate from now on;
     * before, while the note opens or a tab switches in, everything is simply there.
     */
    var settled by mutableStateOf(false)

    var lift by mutableIntStateOf(LIFT_NONE)
    var pen by mutableStateOf(Offset.Zero)
    private var liftAt = Offset.Zero
    var ghost by mutableIntStateOf(-1)
    val glide = Animatable(Offset.Zero, Offset.VectorConverter)
    var gliding by mutableStateOf(false)
    /** The bar was dropped on an edge and waits to be laid out there before the pen glides to it. */
    var arriving by mutableIntStateOf(0)

    var area = Rect.Zero
    var root = Rect.Zero
    var headerMiddle = Rect.Zero
    var headerTools by mutableStateOf(Rect.Zero)
    var bar = Rect.Zero
    var barSize = Size.Zero
    /** What the bar covers of the canvas, set as it's laid out: pills keep out of it. */
    var room by mutableStateOf(ToolbarRoom.None)
        private set

    /**
     * Set from the bar's layout: written only when it really changes, so laying the bar out (every
     * frame while the editor opens, closes or the bar animates) doesn't write state each pass.
     */
    fun updateRoom(r: ToolbarRoom) { if (Snapshot.withoutReadObservation { room } != r) room = r }

    val effectiveEdge: Int get() = if (edge == EDGE_DEFAULT) (if (phone) EDGE_BOTTOM else EDGE_TOP) else edge

    /** BadNotes' `_toolsInHeader`: a wide tablet with the bar at the top. */
    val toolsInHeader: Boolean get() = showsTools && wide && (edge == EDGE_DEFAULT || edge == EDGE_TOP)

    /** The floating bar is drawn (otherwise the pen stands in for it). */
    val barHidden: Boolean get() = lift == LIFT_BAR || gliding || arriving != 0
    val penShown: Boolean get() = lift != LIFT_NONE || gliding

    val penPosition: Offset get() = if (gliding) glide.value else pen

    private fun tick() { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }

    fun lift(source: Int, at: Offset) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        scope.launch { glide.stop() }
        gliding = false
        liftAt = at
        pen = clampToArea(at)
        ghost = -1
        lift = source
    }

    fun move(at: Offset) {
        pen = clampToArea(at)
        if (lift != LIFT_BAR) return
        val d = with(view.resources.displayMetrics) { density }
        if ((at - liftAt).getDistance() < 40 * d) return
        val next = edgeNear(pen, d)
        if (next != ghost) {
            if (next >= 0) tick()
            ghost = next
        }
    }

    fun drop() {
        val at = pen
        val source = lift
        if (source == LIFT_NONE) return
        val d = view.resources.displayMetrics.density
        if (source == LIFT_HEADER) {
            val e = when {
                at.x < root.left + root.width * 0.25f -> EDGE_LEFT
                at.x > root.left + root.width * 0.75f -> EDGE_RIGHT
                at.y > root.top + root.height * 0.35f -> EDGE_BOTTOM
                else -> -1
            }
            lift = LIFT_NONE
            if (e < 0) return
            tick()
            place(e, 0.5f)
            arrive(at)
            return
        }
        val e = if (ghost >= 0) ghost else nearestEdge(at)
        ghost = -1
        var a = if (e == EDGE_TOP || e == EDGE_BOTTOM) (at.x - area.left) / area.width.coerceAtLeast(1f)
        else (at.y - area.top) / area.height.coerceAtLeast(1f)
        a = a.coerceIn(0f, 1f)
        for (s in floatArrayOf(0f, 0.5f, 1f)) if (abs(a - s) < 0.07f) a = s
        tick()
        if (e == EDGE_TOP && wide && headerMiddle != Rect.Zero) {
            // Into the header: the pen glides to the header's middle, then the tools grow there.
            gliding = true
            lift = LIFT_NONE
            scope.launch {
                glide.snapTo(at)
                glide.animateTo(headerMiddle.center, GlideSpring)
                place(EDGE_TOP, 0.5f)
                gliding = false
            }
            return
        }
        lift = LIFT_NONE
        place(e, a)
        arrive(at)
    }

    /** The customiser's Bottom / Top / Left / Right. */
    fun moveToEdge(e: Int) = place(e, 0.5f)

    private fun place(e: Int, a: Float) {
        edge = e
        along = a
        ToolbarPrefs.save(context, e, a)
    }

    /** The bar is laid out at its new edge (hidden); the pen glides from [from] to it. */
    private fun arrive(from: Offset) {
        scope.launch { glide.snapTo(from) }
        gliding = true
        arriving++
    }

    /** Called by the bar once it is laid out where it arrives. */
    fun glideToBar() {
        scope.launch {
            glide.animateTo(bar.center, GlideSpring)
            gliding = false
            arriving = 0
        }
    }

    private fun clampToArea(p: Offset): Offset {
        val r = if (lift == LIFT_HEADER) root else area
        if (r.width <= 0f) return p
        val m = 8 * view.resources.displayMetrics.density
        return Offset(p.x.coerceIn(r.left + m, r.right - m), p.y.coerceIn(r.top + m, r.bottom - m))
    }

    private fun distances(p: Offset) = floatArrayOf(
        p.y - area.top, p.x - area.left, area.right - p.x, area.bottom - p.y,
    ) // indexed by EDGE_TOP, LEFT, RIGHT, BOTTOM

    private fun nearestEdge(p: Offset): Int {
        val ds = distances(p)
        return ds.indices.minBy { ds[it] }
    }

    /** BadNotes `_edgeNear`: within 90 dp; kept until 130 dp away unless another is 40 dp nearer. */
    private fun edgeNear(p: Offset, density: Float): Int {
        val ds = distances(p)
        val best = ds.indices.minBy { ds[it] }
        val cur = ghost
        if (cur >= 0 && ds[cur] < 130 * density && ds[best] > ds[cur] - 40 * density) return cur
        return if (ds[best] < 90 * density) best else -1
    }

    companion object {
        /** BadNotes: mass 1, stiffness 300, damping ratio 1 (no overshoot); a little quicker here. */
        val GlideSpring = spring<Offset>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f)
    }
}

@Composable
fun rememberToolbarChrome(): ToolbarChrome {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val view = LocalView.current
    val screenDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.toFloat()
    // width classes guessed from the screen until the editor is laid out: the first frame already
    // shows the tools where they belong (not the page label, then the tools growing in)
    val chrome = remember {
        ToolbarChrome(context, scope, view).apply {
            compact = screenDp < 520f; phone = screenDp < 600f; wide = screenDp >= 1000f
        }
    }
    LaunchedEffect(chrome) { kotlinx.coroutines.delay(700); chrome.settled = true }
    return chrome
}

/** Keeps a node's coordinates for converting pointer positions to window ones. */
class CoordsHolder { var coords: LayoutCoordinates? = null }

/**
 * Lifts the toolbar from this part: after a 280 ms hold ([hold]), or as soon as the finger moves
 * (the handle and the header's grip). Then follows the finger until it lets go.
 */
private fun Modifier.liftsToolbar(chrome: ToolbarChrome, source: Int, hold: Boolean, holder: CoordsHolder): Modifier =
    this.onGloballyPositioned { holder.coords = it }.pointerInput(chrome, source, hold) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val slop = viewConfiguration.touchSlop
            var last = down.position
            val go: Boolean
            if (hold) {
                // null when the hold lasted: let go or moved before then is a tap or a scroll
                val ended = withTimeoutOrNull(280L) {
                    var done = false
                    while (!done) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val ch = ev.changes.firstOrNull { it.id == down.id }
                        if (ch == null || !ch.pressed || (ch.position - down.position).getDistance() > slop) done = true
                    }
                    true
                }
                go = ended == null
            } else {
                var moved = false
                var done = false
                while (!done) {
                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                    val ch = ev.changes.firstOrNull { it.id == down.id }
                    if (ch == null || !ch.pressed) {
                        done = true
                    } else if ((ch.position - down.position).getDistance() > slop) {
                        moved = true; last = ch.position; ch.consume(); done = true
                    }
                }
                go = moved
            }
            val coords = holder.coords
            if (!go || coords == null) return@awaitEachGesture
            chrome.lift(source, coords.localToWindow(last))
            var dragging = true
            while (dragging) {
                val ev = awaitPointerEvent(PointerEventPass.Initial)
                val ch = ev.changes.firstOrNull { it.id == down.id }
                if (ch == null) {
                    dragging = false
                } else {
                    ch.consume()
                    if (!ch.pressed) dragging = false else chrome.move(coords.localToWindow(ch.position))
                }
            }
            chrome.drop()
        }
    }

// ---------------------------------------------------------------------------------------------
// Dock

private val LaserRed = Color(0xFFF14B4B)

private fun penPath(t: Tool) = when (t) {
    Tool.BALL -> BnToolIcons.ballpoint
    Tool.BRUSH -> BnToolIcons.brush
    Tool.CALLIGRAPHY -> BnToolIcons.calligraphy
    else -> BnToolIcons.fountain
}

private fun penKindPath(t: Tool) = when (t) {
    Tool.BALL -> BnToolPaths.ball
    Tool.BRUSH -> BnToolPaths.brush
    Tool.CALLIGRAPHY -> BnToolPaths.calligraphy
    else -> BnToolPaths.fountain
}

private fun penKindName(t: Tool) = when (t) {
    Tool.BALL -> "Ball"
    Tool.BRUSH -> "Brush"
    Tool.CALLIGRAPHY -> "Calligraphy"
    else -> "Fountain"
}

/** What the dock and sub-bar act on, from the editor. */
class ChromeActions(
    val setTools: (ToolState) -> Unit,
    val recording: Boolean,
    val onRecord: () -> Unit,
    val onPhoto: () -> Unit,
    val onInsert: () -> Unit,
    /** The chosen tool, pill, size or tune was tapped again: open its panel at [anchor]. */
    val onPanel: (ToolPanel, BnAnchor) -> Unit,
    /** The tool to go back to when Eraser or Text is tapped again (BadNotes toggles them). */
    val backFrom: (Tool) -> Tool = { Tool.FOUNTAIN },
    /** The "More tools" a customized dock can hold. */
    val rulerOn: Boolean = false,
    val onRuler: () -> Unit = {},
    val zoomOn: Boolean = false,
    val onZoom: () -> Unit = {},
    val timerOn: Boolean = false,
    val onTimer: () -> Unit = {},
    val onStickers: () -> Unit = {},
)

/** The panels the sub-bar opens. */
enum class ToolPanel { Tool, Size, Tune, EraserType, Color, ChangeColor, TextSize, TextFont, TextStyle, TextAlign, TextList, TextBox }

/** The dock's buttons (BadNotes `Toolbar._dock`): tools, a divider and Insert. */
@Composable
private fun DockButtons(
    state: ToolState,
    lastPen: Tool,
    vertical: Boolean,
    a: ChromeActions,
    insertAnchor: BnAnchor,
    insertOpen: Boolean,
) {
    val t = state.tool
    fun pick(tool: Tool) = a.setTools(state.copy(tool = tool))
    DockPrefs.load(androidx.compose.ui.platform.LocalContext.current)
    for (id in DockPrefs.shown()) androidx.compose.runtime.key(id) {
        when (id) {
            "lasso" -> BnToolButton("Lasso", { pick(Tool.LASSO) }, path = BnToolIcons.lasso, dashed = true, selected = t == Tool.LASSO)
            "pen" -> BnToolButton(
                "Pen", { pick(lastPen) }, path = penPath(lastPen), selected = t in PEN_KINDS,
                inkColor = Color(state.colorOf(lastPen)),
            )
            "highlighter" -> BnToolButton(
                "Highlighter", { pick(Tool.HIGHLIGHTER) }, path = BnToolIcons.highlighter, selected = t == Tool.HIGHLIGHTER,
                inkColor = Color(state.colorOf(Tool.HIGHLIGHTER)),
            )
            "pencil" -> BnToolButton(
                "Pencil", { pick(Tool.PENCIL) }, path = BnToolIcons.pencil, selected = t == Tool.PENCIL,
                inkColor = Color(state.colorOf(Tool.PENCIL)),
            )
            "eraser" -> BnToolButton("Eraser", { if (t == Tool.ERASER) pick(a.backFrom(Tool.ERASER)) else pick(Tool.ERASER) }, path = BnToolIcons.eraser, selected = t == Tool.ERASER)
            "drawShapes" -> BnToolButton(
                "Draw shapes", { a.setTools(state.copy(tool = Tool.SHAPE, drawShapes = true)) }, path = BnToolIcons.drawShapes,
                selected = state.shapePen,
            )
            "tape" -> BnToolButton("Tape", { pick(Tool.TAPE) }, path = BnToolIcons.tape, selected = t == Tool.TAPE)
            "shapes" -> BnToolButton("Shapes", { a.setTools(state.copy(tool = Tool.SHAPE, drawShapes = false)) }, path = BnToolIcons.shapes, selected = t == Tool.SHAPE && !state.drawShapes)
            "laser" -> BnToolButton("Laser", { pick(Tool.LASER) }, path = BnToolIcons.laser, selected = t == Tool.LASER, centerDot = LaserRed)
            "record" -> BnToolButton("Record", a.onRecord, icon = Lucide.Mic, selected = a.recording)
            "textBox" -> BnToolButton("Text", { if (t == Tool.TEXT) pick(a.backFrom(Tool.TEXT)) else pick(Tool.TEXT) }, icon = Lucide.Type, selected = t == Tool.TEXT)
            "image" -> BnToolButton("Photo", a.onPhoto, icon = Lucide.Image)
            "ruler" -> BnToolButton("Ruler", a.onRuler, icon = Lucide.Ruler, selected = a.rulerOn)
            "zoom" -> BnToolButton("Zoom window", a.onZoom, icon = Lucide.ZoomIn, selected = a.zoomOn)
            "timer" -> BnToolButton("Timer", a.onTimer, icon = Lucide.Timer, selected = a.timerOn)
            "stickyNote" -> BnToolButton("Sticky note", { if (t == Tool.STICKY) pick(a.backFrom(Tool.STICKY)) else pick(Tool.STICKY) }, path = BnToolPaths.stickyNote, selected = t == Tool.STICKY)
            "stickers" -> BnToolButton("Sticker", a.onStickers, icon = Lucide.Sticker)
        }
    }
    BnBarRule(vertical, 22.dp)
    InsertButton(insertOpen, a.onInsert, Modifier.bnAnchor(insertAnchor))
}

// ---------------------------------------------------------------------------------------------
// Sub-bar

/** Every shape, in the bar (lines first, then the closed ones); none hidden in Stroke settings. */
val BAR_SHAPES = listOf(
    ShapeKind.LINE, ShapeKind.ARROW, ShapeKind.CURVE, ShapeKind.ELBOW, ShapeKind.RECTANGLE, ShapeKind.ROUNDED,
    ShapeKind.ELLIPSE, ShapeKind.TRIANGLE, ShapeKind.DIAMOND, ShapeKind.PENTAGON, ShapeKind.HEXAGON,
    ShapeKind.STAR, ShapeKind.HEART,
)

fun shapePath(k: ShapeKind) = when (k) {
    ShapeKind.LINE -> BnToolPaths.line
    ShapeKind.ARROW -> BnToolPaths.arrow
    ShapeKind.CURVE -> BnToolPaths.curve
    ShapeKind.ELBOW -> BnToolPaths.elbow
    ShapeKind.RECTANGLE -> BnToolPaths.rectangle
    ShapeKind.ROUNDED -> BnToolPaths.rounded
    ShapeKind.ELLIPSE -> BnToolPaths.ellipse
    ShapeKind.TRIANGLE -> BnToolPaths.triangle
    ShapeKind.DIAMOND -> BnToolPaths.diamond
    ShapeKind.PENTAGON -> BnToolPaths.pentagon
    ShapeKind.HEXAGON -> BnToolPaths.hexagon
    ShapeKind.STAR -> BnToolPaths.star
    ShapeKind.HEART -> BnToolPaths.heart
}


/** The chosen tool's options (BadNotes `ToolSubBar`, dock style). */
@Composable
private fun SubBarItems(state: ToolState, vertical: Boolean, opensUp: Boolean, a: ChromeActions, anchors: SubBarAnchors) {
    val t = state.tool
    fun set(s: ToolState) = a.setTools(s)
    @Composable
    fun pill(label: String, path: String?, panel: ToolPanel = ToolPanel.Tool, selected: Boolean = true, chevron: Boolean = true, dashed: Boolean = false, onClick: (() -> Unit)? = null, badge: Boolean = false, anchor: BnAnchor = anchors.pill) {
        val click = onClick ?: { a.onPanel(panel, anchor) }
        if (vertical) BnSubButton(label, click, Modifier.bnAnchor(anchor), path = path ?: BnToolPaths.tune, dashed = dashed, selected = selected, tinted = true)
        else BnToolPill(label, click, Modifier.bnAnchor(anchor), path = path, dashed = dashed, selected = selected, chevron = chevron && selected, opensUp = opensUp, badge = badge)
    }

    @Composable
    fun sizes(mark: BnSizeMark) {
        // BadNotes: three sizes, each editable (tap the chosen one again for its panel)
        val range = SizePresets.range(t)
        val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
        val chosenAt = state.slotIndexOf(t)
        val lines = state.slotLines[t]
        state.slotsOf(t).forEachIndexed { i, v ->
            val chosen = i == chosenAt
            Box(if (chosen) Modifier.bnAnchor(anchors.size) else Modifier) {
                BnToolSize((v - range.start) / span, mark, chosen, onClick = {
                    if (!chosen) set(state.pickSlot(i)) else a.onPanel(ToolPanel.Size, anchors.size)
                }, line = if (t in com.badnotes.ink.model.INK_LINE_TOOLS) lines?.getOrNull(i) ?: 0 else 0)
            }
        }
    }

    @Composable
    fun colors() {
        BarColorRow(state, vertical, { s -> set(s) }, onChange = { a.onPanel(ToolPanel.ChangeColor, anchors.color) }, chosenAnchor = anchors.color)
        Box(Modifier.bnAnchor(anchors.addColor)) {
            BnAddColorDot(onClick = {
                // more than the free colours in a row is BadNotes Pro
                if (com.badnotes.ink.pro.Pro.mayAddColor(state.rowOf(com.badnotes.ink.model.BarColors.key(state.tool)).size)) a.onPanel(ToolPanel.Color, anchors.addColor)
            })
        }
    }

    when (t) {
        Tool.FOUNTAIN, Tool.BALL, Tool.BRUSH, Tool.CALLIGRAPHY -> {
            pill(penKindName(t), if (vertical) penKindPath(t) else null)
            BnBarRule(vertical); sizes(BnSizeMark.Line); BnBarRule(vertical); colors()
        }
        Tool.HIGHLIGHTER -> {
            pill("Highlighter", BnToolIcons.highlighter)
            BnBarRule(vertical); sizes(BnSizeMark.Bar); BnBarRule(vertical); colors()
        }
        Tool.PENCIL -> {
            pill("Pencil", BnToolIcons.pencil)
            BnBarRule(vertical); sizes(BnSizeMark.Dot); BnBarRule(vertical); colors()
        }
        Tool.TAPE -> {
            pill("Tape", BnToolIcons.tape)
            BnBarRule(vertical); sizes(BnSizeMark.Bar); BnBarRule(vertical); colors()
        }
        Tool.SHAPE -> if (state.drawShapes) {
            pill("Draw shapes", BnToolIcons.drawShapes)
            BnBarRule(vertical); sizes(BnSizeMark.Dot); BnBarRule(vertical); colors()
        } else {
            for (k in BAR_SHAPES) {
                BnSubButton(k.label, { set(state.copy(shapeKind = k)) }, path = shapePath(k), selected = state.shapeKind == k, tinted = true)
            }
            BnBarRule(vertical)
            BnSubButton("Stroke settings", { a.onPanel(ToolPanel.Tune, anchors.tune) }, Modifier.bnAnchor(anchors.tune), path = BnToolPaths.tune, iconSize = 18.dp)
            colors()
        }
        Tool.ERASER -> {
            val precise = state.eraserMode == EraserMode.PRECISE
            pill(if (precise) "Precision" else "Whole stroke", if (precise) BnToolPaths.precision else BnToolPaths.wholeStroke, ToolPanel.EraserType)
            BnSubButton("Erase only", { a.onPanel(ToolPanel.Tune, anchors.tune) }, Modifier.bnAnchor(anchors.tune), path = BnToolPaths.tune, iconSize = 18.dp)
            BnBarRule(vertical)
            sizes(BnSizeMark.Ring)
        }
        Tool.LASER -> {
            pill(
                if (state.laserDot) "Dot pointer" else "Line laser", BnToolPaths.laserLine, selected = !state.laserDot,
                onClick = { if (state.laserDot) set(state.copy(laserDot = false)) else a.onPanel(ToolPanel.Tool, anchors.pill) },
            )
            BnBarRule(vertical)
            for (c in com.badnotes.ink.render.LaserPointer.colors) {
                BnColorDot(Color(c), c == state.laserColor, onClick = { set(state.copy(laserColor = c)) })
            }
        }
        Tool.LASSO -> {
            val excluded = !(state.lassoInk && state.lassoHighlighter && state.lassoImages && state.lassoText &&
                state.lassoStickers && state.lassoTape && state.lassoSticky && state.lassoShapes && state.lassoArrows)
            pill(
                "Freeform", BnToolIcons.lasso, selected = !state.lassoRect, dashed = true, badge = excluded,
                onClick = { if (!state.lassoRect) a.onPanel(ToolPanel.Tool, anchors.pill) else set(state.copy(lassoRect = false)) },
                anchor = if (!state.lassoRect) anchors.pill else anchors.other,
            )
            pill(
                "Rectangle", BnToolPaths.rectangleLasso, selected = state.lassoRect, badge = excluded,
                onClick = { if (state.lassoRect) a.onPanel(ToolPanel.Tool, anchors.pill) else set(state.copy(lassoRect = true)) },
                anchor = if (state.lassoRect) anchors.pill else anchors.other,
            )
        }
        Tool.TEXT -> {
            TextBarChips(state, { p, an -> a.onPanel(p, an) }, anchors)
            BnBarRule(vertical)
            pill("Pin text tool", BnToolPaths.pin, selected = state.pinText, chevron = false, onClick = { set(state.copy(pinText = !state.pinText)) }, anchor = anchors.other)
        }
        Tool.STICKY -> {
            pill("Design", BnToolPaths.stickyNote)
            BnBarRule(vertical); sizes(BnSizeMark.Dot); BnBarRule(vertical); colors()
        }
    }
}

/** BadNotes' text bar: colour, size, font, style, alignment, list and the box's style. */
@Composable
fun TextBarChips(state: ToolState, open: (ToolPanel, com.badnotes.ink.ui.components.BnAnchor) -> Unit, anchors: SubBarAnchors) {
    val f = state.textFormat
    Box(Modifier.bnAnchor(anchors.color)) { BnColorDot(Color(state.color), true, onClick = { open(ToolPanel.Color, anchors.color) }) }
    TextChip("${state.size.roundToInt()}", { open(ToolPanel.TextSize, anchors.size) }, Modifier.bnAnchor(anchors.size))
    TextChip(
        com.badnotes.ink.model.TextFonts.nameOf(f.font), { open(ToolPanel.TextFont, anchors.textFont) }, Modifier.bnAnchor(anchors.textFont),
        font = f.font?.let { androidx.compose.ui.text.font.FontFamily(com.badnotes.ink.model.TextFonts.typeface(it, false, false)) },
    )
    TextChip("Bold, italic, underline", { open(ToolPanel.TextStyle, anchors.tune) }, Modifier.bnAnchor(anchors.tune),
        icon = androidx.compose.material.icons.Icons.Outlined.FormatBold, selected = f.bold || f.italic || f.underline || f.strike)
    TextChip("Alignment and line height", { open(ToolPanel.TextAlign, anchors.textAlign) }, Modifier.bnAnchor(anchors.textAlign),
        icon = when (f.align) {
            com.badnotes.ink.model.TextFormat.ALIGN_CENTER -> androidx.compose.material.icons.Icons.Outlined.FormatAlignCenter
            com.badnotes.ink.model.TextFormat.ALIGN_RIGHT -> androidx.compose.material.icons.Icons.Outlined.FormatAlignRight
            else -> androidx.compose.material.icons.Icons.Outlined.FormatAlignLeft
        })
    TextChip("List", { open(ToolPanel.TextList, anchors.textList) }, Modifier.bnAnchor(anchors.textList),
        icon = if (f.list == com.badnotes.ink.model.TextFormat.LIST_NUMBERS) androidx.compose.material.icons.Icons.Outlined.FormatListNumbered
        else androidx.compose.material.icons.Icons.Outlined.FormatListBulleted,
        selected = f.list != com.badnotes.ink.model.TextFormat.LIST_NONE)
    TextChip("Text box style", { open(ToolPanel.TextBox, anchors.textBox) }, Modifier.bnAnchor(anchors.textBox),
        icon = androidx.compose.material.icons.Icons.Outlined.FormatColorFill, selected = f.boxed)
}

/** Where the sub-bar's panels open from. */
class SubBarAnchors {
    val pill = BnAnchor()
    val color = BnAnchor()
    val addColor = BnAnchor()
    val size = BnAnchor()
    val tune = BnAnchor()
    val other = BnAnchor()
    val textFont = BnAnchor()
    val textAlign = BnAnchor()
    val textList = BnAnchor()
    val textBox = BnAnchor()
}

/** A chip of the text bar: a word with a chevron (size, font) or an icon, tinted when on. */
@Composable
private fun TextChip(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null, selected: Boolean = false,
    font: androidx.compose.ui.text.font.FontFamily? = null,
) {
    val c = BnTheme.colors
    Row(
        modifier.height(30.dp).clip(RoundedCornerShape(8.dp))
            .background(if (selected) c.sunkenSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = if (icon != null) 5.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) androidx.compose.material3.Icon(icon, label, Modifier.size(20.dp), tint = c.text2)
        else {
            androidx.compose.material3.Text(label, style = BnType.body.copy(color = c.text2, fontSize = 14.sp, fontFamily = font))
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.ExpandMore, null, Modifier.size(14.dp), tint = c.text2)
        }
    }
}

/** The sub-bar: framed when floating, growing or shrinking to the new tool's options. */
@Composable
private fun SubBar(state: ToolState, vertical: Boolean, opensUp: Boolean, a: ChromeActions, anchors: SubBarAnchors, modifier: Modifier = Modifier, settled: Boolean = true) {
    val c = BnTheme.colors
    // no grow while the note opens (the bar fills in as the tool state loads): it is just there
    // made while the bar moves (not as the note opens): it fades in with the tools
    val appear = remember { Animatable(if (settled) 0f else 1f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(150, easing = BnMotion.Ease)) }
    Box(modifier.graphicsLayer { alpha = appear.value; val k = 0.92f + 0.08f * appear.value; scaleX = k; scaleY = k }.bnSubBarFrame(c)) {
        BnFlex(vertical, if (settled && appear.value == 1f) Modifier.animateContentSize(tween(BnMotion.NORMAL, easing = BnMotion.Ease)) else Modifier) {
            SubBarItems(state, vertical, opensUp, a, anchors)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Floating toolbar

/**
 * The floating dock and its sub-bar over the canvas (fill the canvas box with it). With the tools
 * in the header only the sub-bar shows, hung 22 dp under them.
 */
@Composable
fun FloatingToolbar(
    chrome: ToolbarChrome,
    state: ToolState,
    lastPen: Tool,
    a: ChromeActions,
    anchors: SubBarAnchors,
    insertAnchor: BnAnchor,
    insertOpen: Boolean,
    onBarTop: (Float) -> Unit,
) {
    val c = BnTheme.colors
    // (no reset when the editor goes: a state write while it is torn down only costs the close a pass)
    if (!chrome.showsTools) { androidx.compose.runtime.SideEffect { chrome.updateRoom(ToolbarRoom.None) }; return }
    val inHeader = chrome.toolsInHeader
    val density = androidx.compose.ui.platform.LocalDensity.current
    if (inHeader) {
        // hung under the header's tools, centred on them
        Layout(content = {
            SubBar(state, false, false, a, anchors, settled = chrome.settled)
        }, modifier = Modifier.fillMaxSize()) { ms, cons ->
            val m = 8.dp.roundToPx()
            val p = ms[0].measure(Constraints(maxWidth = (cons.maxWidth - 2 * m).coerceAtLeast(0), maxHeight = cons.maxHeight))
            layout(cons.maxWidth, cons.maxHeight) {
                val ht = chrome.headerTools
                val cx = if (ht == Rect.Zero) cons.maxWidth / 2f else ht.center.x - chrome.area.left
                val x = (cx - p.width / 2f).roundToInt().coerceIn(m, (cons.maxWidth - m - p.width).coerceAtLeast(m))
                val y = if (ht == Rect.Zero) m else (ht.bottom + 22.dp.toPx() - chrome.area.top).roundToInt().coerceAtLeast(m)
                p.place(x, y)
                chrome.updateRoom(ToolbarRoom(top = (y + p.height).toFloat()))
            }
        }
        LaunchedEffect(Unit) { onBarTop(-1f) }
        return
    }
    val e = chrome.effectiveEdge
    val vertical = e == EDGE_LEFT || e == EDGE_RIGHT
    val hidden = chrome.barHidden
    val shown = animateFloatAsState(if (hidden) 0f else 1f, tween(if (hidden) 90 else 150, easing = BnMotion.Ease), label = "barShown")
    val arriving = chrome.arriving
    LaunchedEffect(arriving) {
        if (arriving == 0) return@LaunchedEffect
        // laid out at the new edge on the next frame; then the pen glides to it
        withFrameNanos { }
        withFrameNanos { }
        chrome.glideToBar()
    }
    val unit: @Composable () -> Unit = {
        val dock: @Composable () -> Unit = {
            val barHolder = remember { CoordsHolder() }
            val handleHolder = remember { CoordsHolder() }
            Box(
                Modifier.onGloballyPositioned {
                    chrome.bar = it.boundsInWindow()
                    chrome.barSize = Size(it.size.width.toFloat(), it.size.height.toFloat())
                    onBarTop(if (e == EDGE_BOTTOM) chrome.bar.top - chrome.area.top else -1f)
                }
                    .liftsToolbar(chrome, LIFT_BAR, hold = true, holder = barHolder)
                    .bnDockFrame(c),
            ) {
                BnFlex(vertical) {
                    BnDragHandle(vertical, Modifier.liftsToolbar(chrome, LIFT_BAR, hold = false, holder = handleHolder))
                    DockButtons(state, lastPen, vertical, a, insertAnchor, insertOpen)
                }
            }
        }
        val sub: @Composable () -> Unit = { SubBar(state, vertical, e == EDGE_BOTTOM, a, anchors, settled = chrome.settled) }
        val gap: @Composable () -> Unit = { Spacer(Modifier.size(8.dp)) }
        when (e) {
            EDGE_TOP -> Column(horizontalAlignment = Alignment.CenterHorizontally) { dock(); gap(); sub() }
            EDGE_BOTTOM -> Column(horizontalAlignment = Alignment.CenterHorizontally) { sub(); gap(); dock() }
            EDGE_LEFT -> Row(verticalAlignment = Alignment.CenterVertically) { dock(); gap(); sub() }
            else -> Row(verticalAlignment = Alignment.CenterVertically) { sub(); gap(); dock() }
        }
    }
    val pillRoom = with(density) { 114.dp.toPx() }
    Layout(
        content = {
            Box(
                Modifier.graphicsLayer {
                    alpha = shown.value
                    val s = 0.7f + 0.3f * shown.value
                    scaleX = s; scaleY = s
                },
            ) { unit() }
        },
        modifier = Modifier.fillMaxSize(),
    ) { ms, cons ->
        val m = 8.dp.roundToPx()
        val w = cons.maxWidth
        val h = cons.maxHeight
        // measured at its own size, then shrunk to fit a narrow pane (Split View) beside the
        // undo pill, instead of running under it or off the edge
        val p = ms[0].measure(
            if (vertical) Constraints(maxWidth = (w - 2 * m).coerceAtLeast(0))
            else Constraints(maxHeight = (h - 2 * m).coerceAtLeast(0)),
        )
        val room = when (e) {
            EDGE_TOP -> w - 2 * m - pillRoom
            EDGE_BOTTOM -> (w - 2 * m).toFloat()
            else -> (h - 2 * m).toFloat()
        }
        val long = if (vertical) p.height else p.width
        val fit = if (long > room && long > 0) (room / long).coerceIn(0.5f, 1f) else 1f
        val pw = (p.width * fit).roundToInt()
        val ph = (p.height * fit).roundToInt()
        val al = chrome.along
        layout(w, h) {
            fun alongX(): Int = (al * w - pw / 2f).roundToInt().coerceIn(m, (w - m - pw).coerceAtLeast(m))
            fun alongY(): Int = (al * h - ph / 2f).roundToInt().coerceIn(m, (h - m - ph).coerceAtLeast(m))
            val (x, y) = when (e) {
                EDGE_TOP -> {
                    var x = alongX()
                    // clear of the undo pill at the top right
                    if (x + pw > w - pillRoom) x = (w - pillRoom - pw).roundToInt().coerceAtLeast(m)
                    x to m
                }
                EDGE_BOTTOM -> alongX() to (h - m - ph)
                EDGE_LEFT -> m to alongY()
                else -> (w - m - pw) to alongY()
            }
            if (fit == 1f) p.place(x, y)
            else p.placeWithLayer(x, y) {
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                scaleX = fit; scaleY = fit
            }
            chrome.updateRoom(
                when (e) {
                    EDGE_TOP -> ToolbarRoom(top = (y + ph).toFloat())
                    EDGE_BOTTOM -> ToolbarRoom(bottom = (h - y).toFloat())
                    EDGE_LEFT -> ToolbarRoom(left = (x + pw).toFloat())
                    else -> ToolbarRoom(right = (w - x).toFloat())
                },
            )
        }
    }
}

/**
 * The round pen that follows the finger, and the glowing edge line: drawn over the whole editor
 * (fill the editor's root box with it). Touches pass through.
 */
@Composable
fun ToolbarDragLayer(chrome: ToolbarChrome, state: ToolState, lastPen: Tool) {
    val c = BnTheme.colors
    val holder = remember { CoordsHolder() }
    val ghostAlpha = remember { Animatable(0f) }
    val ghost = chrome.ghost
    LaunchedEffect(ghost) {
        ghostAlpha.snapTo(0f)
        if (ghost >= 0) ghostAlpha.animateTo(1f, tween(BnMotion.FAST))
    }
    // BadNotes keeps the navy accent for the pen and the line in both themes
    val accent = Color(0xFF2D3260)
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { holder.coords = it }.drawBehind {
            val g = chrome.ghost
            val coords = holder.coords ?: return@drawBehind
            if (g < 0 || chrome.lift != LIFT_BAR) return@drawBehind
            val o = coords.windowToLocal(Offset.Zero)
            val area = chrome.area.translate(o)
            val m = 8.dp.toPx()
            val thick = 4.dp.toPx()
            val inset = 2.dp.toPx()
            val sideBar = chrome.barSize
            val wasVertical = sideBar.height > sideBar.width
            val nowVertical = g == EDGE_LEFT || g == EDGE_RIGHT
            // the bar's length, turned when it moves between a side and the top or bottom
            val len = if (wasVertical == nowVertical) maxOf(sideBar.width, sideBar.height) else maxOf(sideBar.width, sideBar.height) * 0.9f
            val p = chrome.pen + o
            val r = when (g) {
                EDGE_TOP, EDGE_BOTTOM -> {
                    val l = len.coerceIn(56.dp.toPx(), (area.width - 2 * m).coerceAtLeast(56.dp.toPx()))
                    val x = (p.x - l / 2).coerceIn(area.left + m, (area.right - m - l).coerceAtLeast(area.left + m))
                    val y = if (g == EDGE_TOP) area.top + inset else area.bottom - inset - thick
                    Rect(x, y, x + l, y + thick)
                }
                else -> {
                    val l = len.coerceIn(48.dp.toPx(), (area.height - 2 * m).coerceAtLeast(48.dp.toPx()))
                    val y = (p.y - l / 2).coerceIn(area.top + m, (area.bottom - m - l).coerceAtLeast(area.top + m))
                    val x = if (g == EDGE_LEFT) area.left + inset else area.right - inset - thick
                    Rect(x, y, x + thick, y + l)
                }
            }
            val a = ghostAlpha.value
            // the glow: a few wider, fainter lines under the line (no blur pass)
            for (k in 3 downTo 1) {
                val s = k * 2.dp.toPx()
                drawRoundRect(
                    accent.copy(alpha = 0.12f * a), Offset(r.left - s, r.top - s), Size(r.width + 2 * s, r.height + 2 * s),
                    CornerRadius(4.dp.toPx() + s),
                )
            }
            drawRoundRect(accent.copy(alpha = a), r.topLeft, r.size, CornerRadius(4.dp.toPx()))
        },
    ) {
        val shown = chrome.penShown
        val penAlpha = animateFloatAsState(if (shown) 1f else 0f, tween(if (shown) 150 else 90, easing = BnMotion.Ease), label = "pen")
        if (shown || penAlpha.value > 0f) {
            val path = when (state.tool) {
                Tool.FOUNTAIN, Tool.BALL, Tool.BRUSH, Tool.CALLIGRAPHY -> penPath(state.tool)
                Tool.HIGHLIGHTER -> BnToolIcons.highlighter
                Tool.PENCIL -> BnToolIcons.pencil
                Tool.TAPE -> BnToolIcons.tape
                Tool.ERASER -> BnToolIcons.eraser
                Tool.LASSO -> BnToolIcons.lasso
                Tool.LASER -> BnToolIcons.laser
                Tool.SHAPE -> if (state.drawShapes) BnToolIcons.drawShapes else BnToolIcons.shapes
                else -> penPath(lastPen)
            }
            Box(
                Modifier
                    .offset {
                        val coords = holder.coords
                        val o = coords?.windowToLocal(Offset.Zero) ?: Offset.Zero
                        val p = chrome.penPosition + o
                        IntOffset((p.x - 28.dp.toPx()).roundToInt(), (p.y - 28.dp.toPx()).roundToInt())
                    }
                    .graphicsLayer {
                        alpha = penAlpha.value
                        val s = 0.7f + 0.3f * penAlpha.value
                        scaleX = s; scaleY = s
                    }
                    .size(56.dp)
                    .shadow(3.dp, CircleShape)
                    .background(c.surface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                BnPathIcon(path, accent, size = 24.dp, dashed = state.tool == Tool.LASSO)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Header

/** Everything the header shows and does. */
class HeaderActions(
    val title: String,
    /** The note shown, and switching to another open tab. */
    val noteId: String,
    val onSwitch: (String) -> Unit,
    val saving: Boolean,
    val pageNumber: Int,
    val pageCount: Int,
    val onBack: () -> Unit,
    val pagesOpen: Boolean,
    val onPages: () -> Unit,
    val onSearch: () -> Unit,
    val onReading: () -> Unit,
    /** null when two pages don't fit. */
    val twoPages: Boolean?,
    val onTwoPages: () -> Unit,
    val fingerDraws: Boolean,
    val onFinger: () -> Unit,
    val onAddPage: () -> Unit,
    val addAnchor: BnAnchor,
    val addOpen: Boolean,
    val onShare: () -> Unit,
    val shareAnchor: BnAnchor,
    val onMore: () -> Unit,
    val moreAnchor: BnAnchor,
    val moreOpen: Boolean,
)

/**
 * BadNotes' editor header. Tablet (≥ 600 dp): a tabs strip (back with the save dot, the note's
 * tab) over a controls row whose middle shows the page, or the tools on a wide screen. Phone: one
 * row with the note's name in a pill.
 */
@Composable
fun EditorHeader(
    chrome: ToolbarChrome,
    h: HeaderActions,
    state: ToolState,
    lastPen: Tool,
    a: ChromeActions,
    insertAnchor: BnAnchor,
    insertOpen: Boolean,
    timers: @Composable () -> Unit,
    immersive: Boolean = false,
) {
    val c = BnTheme.colors
    // the status bar's room is kept while the bar slides back in (leaving reading mode): the
    // header no longer grows frame by frame, squeezing and re-laying out the canvas each time
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    val top = Modifier.windowInsetsPadding(
        if (immersive) WindowInsets.statusBars
        else WindowInsets.statusBarsIgnoringVisibility,
    )
    if (!chrome.phone) {
        Column(Modifier.fillMaxWidth().background(c.sunken).then(top)) {
            // Row A: the tabs strip
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, top = 6.dp, end = 16.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                SaveBack(h.saving, h.onBack)
                Spacer(Modifier.width(8.dp))
                NoteTabsStrip(h.noteId, h.title, h.onSwitch, h.onBack, Modifier.weight(1f))
            }
            // Row B: the controls
            Box(
                Modifier.fillMaxWidth().background(c.surface).drawBehind {
                    drawLine(c.hairline, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
                },
            ) {
                HeaderRow(
                    centerMiddle = true,
                    leading = { LeadingButtons(chrome, h, withBack = false) },
                    middle = { HeaderMiddle(chrome, h, state, lastPen, a, insertAnchor, insertOpen) },
                    trailing = { TrailingButtons(chrome, h, timers) },
                )
            }
        }
    } else {
        Box(
            Modifier.fillMaxWidth().background(c.surface).then(top).drawBehind {
                drawLine(c.hairline, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
            },
        ) {
            HeaderRow(
                centerMiddle = false,
                leading = { LeadingButtons(chrome, h, withBack = true) },
                middle = { TitlePill(h.title) },
                trailing = { TrailingButtons(chrome, h, timers) },
            )
        }
    }
}

/** Flutter's NavigationToolbar: leading, trailing, and a middle centred on the bar when it fits. */
@Composable
private fun HeaderRow(
    centerMiddle: Boolean,
    leading: @Composable () -> Unit,
    middle: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
) {
    Layout(
        content = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { leading() }
            Box(contentAlignment = Alignment.Center) { middle() }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { trailing() }
        },
        modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
    ) { ms, cons ->
        val w = cons.maxWidth
        val h = cons.maxHeight
        val gap = 12.dp.roundToPx()
        val loose = Constraints(maxWidth = w, maxHeight = h)
        val lead = ms[0].measure(loose)
        val trail = ms[2].measure(loose)
        val room = (w - lead.width - trail.width - 2 * gap).coerceAtLeast(0)
        val mid = ms[1].measure(Constraints(maxWidth = room, maxHeight = h))
        layout(w, h) {
            lead.place(0, (h - lead.height) / 2)
            trail.place(w - trail.width, (h - trail.height) / 2)
            val start = lead.width + gap
            val end = w - trail.width - gap - mid.width
            val x = if (centerMiddle) ((w - mid.width) / 2).coerceIn(start, end.coerceAtLeast(start)) else start
            mid.place(x, (h - mid.height) / 2)
        }
    }
}

@Composable
private fun LeadingButtons(chrome: ToolbarChrome, h: HeaderActions, withBack: Boolean) {
    if (withBack) SaveBack(h.saving, h.onBack)
    BnIconButton(Lucide.Columns2, "Pages", h.onPages, selected = h.pagesOpen)
    if (!chrome.compact) {
        BnIconButton(Lucide.Search, "Search", h.onSearch)
        BnIconButton(Lucide.BookOpen, "Reading mode", h.onReading)
        h.twoPages?.let { on ->
            HeaderPathButton(BnToolIcons.twoPages, if (on) "One page at a time" else "Two pages side by side", on, h.onTwoPages)
        }
    }
    // Settings > Writing > Hide the finger drawing switch.
    if (!com.badnotes.ink.data.AppPrefs.hideFingerToggle.collectAsState().value) {
        BnIconButton(Lucide.Hand, if (h.fingerDraws) "Draw with finger (on)" else "Draw with finger (off)", h.onFinger, selected = h.fingerDraws)
    }
}

@Composable
private fun TrailingButtons(chrome: ToolbarChrome, h: HeaderActions, timers: @Composable () -> Unit) {
    timers()
    if (!chrome.compact) {
        BnIconButton(Lucide.FilePlus, "Add page", h.onAddPage, Modifier.bnAnchor(h.addAnchor), selected = h.addOpen)
        BnIconButton(Lucide.Share, "Share and export", h.onShare, Modifier.bnAnchor(h.shareAnchor))
    }
    BnIconButton(Lucide.Ellipsis, "More", h.onMore, Modifier.bnAnchor(h.moreAnchor), selected = h.moreOpen)
}

/** A 38 dp header button drawn from a path. */
@Composable
private fun HeaderPathButton(path: String, label: String, selected: Boolean, onClick: () -> Unit) {
    val c = BnTheme.colors
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val bg by animateColorAsState(
        if (selected) c.accentTint else if (pressed) c.sunkenSoft else c.sunkenSoft.copy(alpha = 0f),
        BnMotion.fast(), label = "hdrBtn",
    )
    Box(
        Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(bg)
            .clickable(source, null, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { BnPathIcon(path, if (selected) c.accent else c.text2, size = 20.dp) }
}

/** The middle of the tablet controls row: the page, or the tools. */
@Composable
private fun HeaderMiddle(
    chrome: ToolbarChrome,
    h: HeaderActions,
    state: ToolState,
    lastPen: Tool,
    a: ChromeActions,
    insertAnchor: BnAnchor,
    insertOpen: Boolean,
) {
    val c = BnTheme.colors
    val inHeader = chrome.toolsInHeader
    // nothing grows in when the note opens or a tab switches (the width classes and the toolbar
    // prefs settle in the first frames); only a later move of the bar animates
    val ready = chrome.settled
    Box(Modifier.onGloballyPositioned { chrome.headerMiddle = it.boundsInWindow() }) {
        AnimatedContent(
            targetState = inHeader,
            transitionSpec = {
                // as the floating bar arrives (150 ms, fade and grow from 0.7), on the graphics
                // layer only: the box takes its new size at once (no clipped size animation,
                // which made coming back to the top jerky)
                val inMs = if (ready) 150 else 0
                val outMs = if (ready) 90 else 0
                (fadeIn(tween(inMs, easing = BnMotion.Ease)) + scaleIn(tween(inMs, easing = BnMotion.Ease), 0.7f)) togetherWith
                    fadeOut(tween(outMs)) using androidx.compose.animation.SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.snap() }
            },
            label = "headerMiddle",
        ) { tools ->
            if (tools) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState())
                        .onGloballyPositioned { chrome.headerTools = it.boundsInWindow() },
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val gripAlpha = if (chrome.lift == LIFT_HEADER) 0.3f else 1f
                    val gripHolder = remember { CoordsHolder() }
                    BnDragHandle(false, Modifier.graphicsLayer { alpha = gripAlpha }.liftsToolbar(chrome, LIFT_HEADER, hold = false, holder = gripHolder))
                    DockButtons(state, lastPen, false, a, insertAnchor, insertOpen)
                }
            } else if (h.pageCount > 0) {
                Text("Page ${h.pageNumber} of ${h.pageCount}", style = BnType.caption.copy(color = c.muted))
            }
        }
    }
}

/** Back, with the save dot on its corner: green when saved, orange while saving. */
@Composable
private fun SaveBack(saving: Boolean, onBack: () -> Unit) {
    val c = BnTheme.colors
    val dot by animateColorAsState(if (saving) Color(0xFFF39C12) else Color(0xFF2FB36A), BnMotion.fast(), label = "saveDot")
    Box(
        Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = if (saving) "Saving…" else "Home", onClick = onBack),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Lucide.ChevronLeft, if (saving) "Saving…" else "Home", Modifier.size(22.dp), tint = c.text2)
        Box(
            Modifier.align(Alignment.TopEnd).padding(top = 7.dp, end = 6.dp).size(8.dp)
                .background(dot, CircleShape).border(1.5.dp, c.surface, CircleShape),
        )
    }
}

/** A tiny cover of the note. */
@Composable
private fun NoteMark(width: Dp) {
    val c = BnTheme.colors
    Box(
        Modifier.size(width, width * 1.3f).clip(RoundedCornerShape(3.dp)).background(BnArt.lavender)
            .border(1.dp, c.hairline, RoundedCornerShape(3.dp)),
    )
}

/** The phone's title pill. */
@Composable
private fun TitlePill(title: String) {
    val c = BnTheme.colors
    Row(
        Modifier.height(38.dp).widthIn(max = 320.dp).clip(RoundedCornerShape(12.dp)).background(c.sunken)
            .padding(start = 10.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NoteMark(14.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            title.ifBlank { "Untitled" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Undo pill and the page corner

/** Undo and redo, floating at the canvas' top right (BadNotes `_undoRedo`). */
@Composable
fun UndoPill(canUndo: Boolean, canRedo: Boolean, onUndo: () -> Unit, onRedo: () -> Unit, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    Row(
        modifier.bnUndoFrame(c).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BnIconButton(Lucide.Undo2, "Undo", if (canUndo) onUndo else null)
        BnIconButton(Lucide.Redo2, "Redo", if (canRedo) onRedo else null)
    }
}

private fun Modifier.bnUndoFrame(c: BnColors): Modifier {
    val shape = RoundedCornerShape(16.dp)
    val shadow = Color(0x24000000)
    return shadow(6.dp, shape, ambientColor = shadow, spotColor = shadow).background(c.surface, shape)
}

/** "12 of 24 · 100%", quiet in the corner; a tap toggles the zoom as the old % button did. */
@Composable
fun PageCorner(page: Int, total: Int, zoom: Int, onZoom: () -> Unit, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    Text(
        "$page of $total · $zoom%",
        modifier.clip(RoundedCornerShape(8.dp))
            .clickable(remember { MutableInteractionSource() }, null, onClick = onZoom)
            .padding(horizontal = 4.dp, vertical = 14.dp),
        style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.Medium),
    )
}

// ---------------------------------------------------------------------------------------------
// Insert panel

/** One tile of the Insert panel: 1.4 wide to 1 high, icon top left, label bottom left. */
@Composable
private fun InsertTile(label: String, icon: ImageVector, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val text = Color(0xFF1C1C1E)
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.95f else 1f, androidx.compose.animation.core.tween(100), label = "tilePress")
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.aspectRatio(1.3f).graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape).background(color).border(0.5.dp, text.copy(alpha = 0.06f), shape)
            .clickable(src, null, onClick = onClick).padding(start = 12.dp, top = 12.dp, end = 10.dp, bottom = 11.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // icon in a soft white circle, top left; the label on the bottom line
        Box(Modifier.size(32.dp).background(Color.White.copy(alpha = 0.7f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = text)
        }
        Text(
            label, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style = androidx.compose.ui.text.TextStyle(color = text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
        )
    }
}

/** One row of the Insert menu's groups: a tinted round icon, the label, a tick or a chevron (44 dp). */
@Composable
private fun InsertRow(label: String, icon: ImageVector, onClick: () -> Unit, checked: Boolean = false, chevron: Boolean = false) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().height(44.dp).clickable(onClick = onClick).padding(start = 10.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp).background(c.accentTint, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(16.dp), tint = c.accentStrong)
        }
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = androidx.compose.ui.text.TextStyle(color = c.text, fontSize = 15.sp))
        if (checked) Icon(Lucide.Check, null, Modifier.size(18.dp), tint = c.accent)
        if (chevron) Icon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = c.faint)
    }
}

/** A rounded group of [InsertRow]s (iOS inset list); [InsertHairline] goes between rows. */
@Composable
private fun InsertGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(BnTheme.colors.sunkenSoft), content = content)
}

@Composable
private fun InsertHairline() {
    Box(Modifier.padding(start = 50.dp).fillMaxWidth().height(0.5.dp).background(BnTheme.colors.hairline))
}

/**
 * The toolbar's Insert (+) button: a soft rounded accent tile; it dips a little when pressed (no
 * spring) and its plus turns into a × while the Insert menu is open.
 */
@Composable
private fun InsertButton(open: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed) 0.92f else 1f, androidx.compose.animation.core.tween(100), label = "plusPress")
    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 45f else 0f, androidx.compose.animation.core.tween(150, easing = BnMotion.Ease), label = "plusTurn")
    val bg by animateColorAsState(if (open) c.text else c.accent, BnMotion.fast(), label = "plusBg")
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier.size(42.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .shadow(if (open) 0.dp else 3.dp, shape, ambientColor = c.accent.copy(alpha = 0.3f), spotColor = c.accent.copy(alpha = 0.35f))
            .clip(shape).background(bg)
            .clickable(src, null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .semantics { contentDescription = "Insert" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Lucide.Plus, null, Modifier.size(22.dp).graphicsLayer { rotationZ = turn }, tint = if (open) c.surface else Color.White)
    }
}

/** BadNotes' Insert panel: pastel tiles, then the accessories (a tick when on), then Customize toolbar. */
@Composable
fun InsertPanelContent(
    onPhoto: () -> Unit,
    onCamera: () -> Unit,
    onSticker: () -> Unit,
    onSticky: () -> Unit,
    onTextBox: () -> Unit,
    onRecordings: (() -> Unit)?,
    ruler: Boolean,
    onRuler: () -> Unit,
    zoomWindow: Boolean,
    onZoomWindow: () -> Unit,
    timerOn: Boolean,
    onTimer: () -> Unit,
    onCustomize: () -> Unit = {},
) {
    val tiles = buildList<Triple<String, ImageVector, Pair<Color, () -> Unit>>> {
        // only these three: photos, camera and text boxes have their own tools
        add(Triple("Sticky note", Lucide.StickyNote, BnArt.noteButter to onSticky))
        add(Triple("Sticker", Lucide.Sticker, BnArt.blush to onSticker))
        onRecordings?.let { add(Triple("Recordings", Lucide.Mic, BnArt.mint to it)) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (label, icon, cb) -> InsertTile(label, icon, cb.first, cb.second, Modifier.weight(1f)) }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    InsertGroup {
        InsertRow("Ruler", Lucide.Ruler, onRuler, checked = ruler)
        InsertHairline()
        InsertRow("Zoom window", Lucide.ZoomIn, onZoomWindow, checked = zoomWindow)
        InsertHairline()
        InsertRow("Timer & stopwatch", Lucide.Timer, onTimer, checked = timerOn)
    }
    Spacer(Modifier.height(12.dp))
    InsertGroup { InsertRow("Customize toolbar", Lucide.SlidersHorizontal, onCustomize, chevron = true) }
}

@Composable
private fun CheckMark() {
    Icon(Lucide.Check, null, Modifier.size(16.dp), tint = BnTheme.colors.accent)
}

/** The kind cards at the top of the pen panel. */
@Composable
fun PenKindCards(tool: Tool, onPick: (Tool) -> Unit) {
    val c = BnTheme.colors
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (k in PEN_KINDS) {
            val chosen = k == tool
            val bg by animateColorAsState(if (chosen) c.accentTint else c.sunkenSoft, BnMotion.fast(), label = "kind")
            Column(
                Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(12.dp)).background(bg)
                    .clickable { onPick(k) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                BnPathIcon(penKindPath(k), if (chosen) c.accentStrong else c.text2, size = 20.dp, stroke = 2f)
                Spacer(Modifier.height(6.dp))
                Text(
                    penKindName(k),
                    style = BnType.caption.copy(color = if (chosen) c.accentStrong else c.text2, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium),
                )
            }
        }
    }
}

/** A panel body that scrolls when taller than the screen allows. */
@Composable
fun PanelScroll(content: @Composable () -> Unit) {
    val maxH = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.7f).dp
    Column(Modifier.heightIn(max = maxH).verticalScroll(rememberScrollState())) { content() }
}

// ---------------------------------------------------------------------------------------------
// Tool panels (opened from the sub-bar and Insert); their pages are in ToolPanelPages.kt.

enum class ChromePanel { None, Tool, Size, Tune, EraserType, Insert, Stickers, Color, ChangeColor, TextSize, TextFont, TextStyle, TextAlign, TextList, TextBox }
