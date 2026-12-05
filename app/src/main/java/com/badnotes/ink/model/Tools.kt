package com.badnotes.ink.model

enum class Tool(val label: String, val draws: Boolean) {
    FOUNTAIN("Fountain pen", true),
    BALL("Ball pen", true),
    PENCIL("Pencil", true),
    BRUSH("Brush", true),
    HIGHLIGHTER("Highlighter", true),
    ERASER("Eraser", false),
    LASSO("Lasso", false),
    // New tools go last: the ink file stores the tool's position in this list.
    TEXT("Text", false),
    STICKY("Sticky note", false),
    TAPE("Tape", true),
    SHAPE("Shapes", false),
    /** Points at things; never saved (see render.LaserPointer). */
    LASER("Laser pointer", false),
    /** A flat nib held at a fixed angle: thick and thin with the direction of the line. */
    CALLIGRAPHY("Calligraphy pen", true),
}

/** The four pens (BadNotes' Fountain, Ball, Brush, Calligraphy); they share a colour row. */
val PEN_KINDS = listOf(Tool.FOUNTAIN, Tool.BALL, Tool.BRUSH, Tool.CALLIGRAPHY)

/** Pens whose line can be solid, dashed or dotted (per size slot). */
val INK_LINE_TOOLS = setOf(Tool.FOUNTAIN, Tool.BALL, Tool.BRUSH, Tool.CALLIGRAPHY)

/** A pen's line: [SOLID], [DASHED] or [DOTTED] (stored as its index). */
object InkLine { const val SOLID = 0; const val DASHED = 1; const val DOTTED = 2 }

enum class EraserMode { STROKE, PRECISE }

/** Rendering layer. Highlighter strokes sit under ink and blend with MULTIPLY. */
enum class Layer { HIGHLIGHT, INK }

object Palette {
    /** Black, blue, red, green, orange. */
    val ink: List<Int> = listOf(
        0xFF1B1B1F.toInt(),
        0xFF1E5BD8.toInt(),
        0xFFD93025.toInt(),
        0xFF188038.toInt(),
        0xFFF57C00.toInt(),
    )

    /** Highlighter versions of the same five slots (black slot becomes classic yellow). */
    val highlight: List<Int> = listOf(
        0xFFFFEB6B.toInt(),
        0xFFA9D3FF.toInt(),
        0xFFFFA8B4.toInt(),
        0xFF9EF08F.toInt(),
        0xFFFFCB85.toInt(),
    )

    /** Sticky-note paper in the same five slots. */
    val sticky: List<Int> = listOf(
        // BadNotes' ten: lemon, peach, coral, pink, lilac, periwinkle, sky, teal, leaf, lime
        0xFFFFF176.toInt(), 0xFFFFCC80.toInt(), 0xFFFFAB91.toInt(), 0xFFF48FB1.toInt(), 0xFFCE93D8.toInt(),
        0xFF9FA8DA.toInt(), 0xFF81D4FA.toInt(), 0xFF80CBC4.toInt(), 0xFFA5D6A7.toInt(), 0xFFE6EE9C.toInt(),
    )

    /** Tape: opaque, so it really hides what is under it. */
    val tape: List<Int> = listOf(
        0xFFF28C3A.toInt(),
        0xFFE5484D.toInt(),
        0xFF3FA34D.toInt(),
        0xFF3E7BE0.toInt(),
        0xFF6B6F76.toInt(),
    )

    fun colorsFor(tool: Tool): List<Int> = when (tool) {
        Tool.HIGHLIGHTER -> highlight
        Tool.STICKY -> sticky
        Tool.TAPE -> tape
        else -> ink
    }

    fun colorFor(tool: Tool, slot: Int): Int = colorsFor(tool)[slot]
}

/**
 * Each tool's own colours in the bar (BadNotes `BarColors`): the four pens share a row; the
 * highlighter, pencil, shapes, tape, text and sticky notes each have theirs.
 */
object BarColors {
    private fun argb(vararg v: Long) = v.map { it.toInt() }

    /** A new install's colours: black, white, light blue, light violet, light teal. */
    val defaults = argb(0xFF000000, 0xFFFFFFFF, 0xFF7FB2F0, 0xFFB9A3F2, 0xFF7DD3C7)

    /** Light yellow and pink in place of black and white, which make no highlight. */
    val highlighter = argb(0xFFFFE066, 0xFFFFA8C5, 0xFF7FB2F0, 0xFFB9A3F2, 0xFF7DD3C7)
    val tape = argb(0xFFFFB74D, 0xFFEF5350, 0xFF42A5F5, 0xFF66BB6A, 0xFF546E7A)

    /** The 14 tape colours the colour panel offers. */
    val tapePresets = argb(
        0xFFFFB74D, 0xFFFF8A65, 0xFFEF5350, 0xFFEC407A, 0xFFAB47BC, 0xFF7E57C2, 0xFF5C6BC0,
        0xFF42A5F5, 0xFF26C6DA, 0xFF26A69A, 0xFF66BB6A, 0xFFD4E157, 0xFF8D6E63, 0xFF546E7A,
    )

    /** Text colours (BadNotes' text bar): two rows of eight. */
    val textPresets = argb(
        0xFF000000, 0xFF5E5E5E, 0xFF9E9E9E, 0xFFD6D6D6, 0xFFFFFFFF, 0xFFC86DD7, 0xFFD50000, 0xFFF14B4B,
        0xFFF7A1A1, 0xFFF2992E, 0xFF1E88E5, 0xFF123F8C, 0xFF0B6E4F, 0xFF8BC34A, 0xFFFFF59D, 0xFF26A69A,
    )

    /** The colour panel's presets: pale, bright, deep, then greys. */
    val presets = argb(
        0xFFFFD6DA, 0xFFFFE0C7, 0xFFFFF2B8, 0xFFD9F5D2, 0xFFC9F2F0, 0xFFD7E9FF, 0xFFEBDDFF, 0xFFFFDDF1,
        0xFFF14B4B, 0xFFFF8A2B, 0xFFFFC21A, 0xFF3CC85A, 0xFF2BB7C9, 0xFF3E8EF7, 0xFFAB6CF2, 0xFFF25AAE,
        0xFFB3261E, 0xFFB4501C, 0xFFB07A0C, 0xFF1E7D32, 0xFF136F7E, 0xFF2A55B8, 0xFF6B3BB0, 0xFFA0357A,
        0xFFFFFFFF, 0xFFE6E6E6, 0xFFA6A6A6, 0xFF5E5E5E, 0xFF000000,
    )

    /** The row [t]'s colours are in. */
    fun key(t: Tool): String = when (t) {
        Tool.HIGHLIGHTER -> "highlighter"
        Tool.PENCIL -> "pencil"
        Tool.SHAPE -> "shapes"
        Tool.TAPE -> "tape"
        Tool.TEXT -> "text"
        Tool.STICKY -> "sticky"
        else -> "pen"
    }

    /** A row's colours before it was ever changed. */
    fun seed(key: String): List<Int> = when (key) {
        "highlighter" -> highlighter
        "tape" -> tape
        "text" -> Palette.ink
        "sticky" -> Palette.sticky
        else -> defaults
    }

    /** What the colour panel offers for [t]. */
    fun presetsFor(t: Tool): List<Int> = when (t) {
        Tool.TAPE -> tapePresets
        Tool.TEXT -> textPresets
        Tool.STICKY -> Palette.sticky
        else -> presets
    }
}

object SizePresets {
    /** Allowed range (page units; 1 unit = 1 PDF point = 1/72 inch) for the size slider. */
    fun range(tool: Tool): ClosedFloatingPointRange<Float> = when (tool) {
        // the writing pens share one scale (as GoodNotes): a size means the same on each pen
        Tool.FOUNTAIN, Tool.BALL, Tool.PENCIL, Tool.BRUSH, Tool.CALLIGRAPHY -> PEN_RANGE
        Tool.HIGHLIGHTER -> 5f..40f
        Tool.ERASER -> 3f..80f
        Tool.LASSO -> 1f..1f
        Tool.TEXT -> 8f..72f // font size
        Tool.STICKY -> 60f..300f // side of a new note
        Tool.TAPE -> 8f..60f
        Tool.SHAPE -> 0.5f..12f // outline width
        Tool.LASER -> 1f..1f
    }

    /** Five quick sizes per tool, thin to thick. */
    fun presets(tool: Tool): FloatArray = when (tool) {
        Tool.FOUNTAIN -> floatArrayOf(0.9f, 1.3f, 2.1f, 3.4f, 5f)
        Tool.BALL -> floatArrayOf(0.7f, 0.9f, 1.4f, 2.2f, 3.2f)
        Tool.PENCIL -> floatArrayOf(0.8f, 1.0f, 1.7f, 2.8f, 4f)
        Tool.BRUSH -> floatArrayOf(3f, 6f, 11f, 16f, 22f)
        Tool.CALLIGRAPHY -> floatArrayOf(2f, 3f, 4.5f, 6.5f, 9f)
        Tool.HIGHLIGHTER -> floatArrayOf(6f, 10f, 14f, 20f, 30f)
        Tool.ERASER -> floatArrayOf(4f, 8f, 16f, 30f, 56f) // diameter
        Tool.LASSO -> floatArrayOf(1f)
        Tool.TEXT -> floatArrayOf(12f, 16f, 20f, 28f, 40f)
        Tool.STICKY -> floatArrayOf(80f, 110f, 140f, 180f, 240f)
        Tool.TAPE -> floatArrayOf(10f, 16f, 24f, 34f, 48f)
        Tool.SHAPE -> floatArrayOf(0.8f, 1.2f, 2f, 3f, 5f)
        Tool.LASER -> floatArrayOf(1f)
    }

    fun default(tool: Tool): Float = presets(tool).let { it[it.size / 2] }

    /** The writing pens' one slider range: it holds every pen's own quick sizes. */
    val PEN_RANGE = 0.5f..24f

    /** [v] kept inside [tool]'s range (sizes saved before the pens shared one). */
    fun clamp(tool: Tool, v: Float): Float = range(tool).let { v.coerceIn(it.start, it.endInclusive) }
}

data class ToolState(
    val tool: Tool = Tool.FOUNTAIN,
    /** Each bar row's colours (see [BarColors]); a row not in here has its seed colours. */
    val colorRows: Map<String, List<Int>> = emptyMap(),
    /** The colour in use for each row. */
    val colorNow: Map<String, Int> = emptyMap(),
    /** Colours saved in the colour panel, for every tool. */
    val pinnedColors: List<Int> = emptyList(),
    /** Size chosen for each tool; each tool remembers its own. */
    val sizes: Map<Tool, Float> = Tool.entries.associateWith { SizePresets.default(it) },
    val eraserMode: EraserMode = EraserMode.PRECISE,
    /** Draw & hold (BadNotes default: off). */
    val shapeSnap: Boolean = false,
    /** Highlighter draws a straight line from where it started to the pen (like GoodNotes). */
    val highlightStraight: Boolean = false,
    /** Tape goes on as a straight strip from where it started to the pen. */
    val tapeStraight: Boolean = false,
    /** Eraser "Erase only": which kinds of ink it erases. */
    val erasePen: Boolean = true,
    val erasePencil: Boolean = true,
    val eraseHighlighter: Boolean = true,
    val eraseTape: Boolean = true,
    /** After an erase gesture, go back to the tool used before the eraser. */
    val eraserBack: Boolean = false,
    /** Lasso settings: rectangle instead of freehand, and what a lasso picks up. */
    val lassoRect: Boolean = false,
    val lassoInk: Boolean = true,
    val lassoHighlighter: Boolean = true,
    val lassoImages: Boolean = true,
    val lassoText: Boolean = true,
    val lassoStickers: Boolean = true,
    val lassoTape: Boolean = true,
    val lassoSticky: Boolean = true,
    val lassoShapes: Boolean = true,
    /** Lines and arrows (BadNotes keeps them apart from closed shapes). */
    val lassoArrows: Boolean = true,
    /** Shape tool: what it draws and how (Stroke settings, Fill). */
    val shapeKind: ShapeKind = ShapeKind.RECTANGLE,
    val shapeLine: LineStyle = LineStyle.SOLID,
    val shapeRounded: Boolean = true,
    val shapeArrowStart: ArrowHead = ArrowHead.NONE,
    val shapeArrowEnd: ArrowHead = ArrowHead.NONE,
    val shapeFill: Boolean = false,
    /** Fill opacity (0..1) of the line colour. */
    val shapeFillAlpha: Float = 0.15f,
    /** A line's or arrow's end near another shape's edge joins it. */
    val shapeSnapOthers: Boolean = true,
    /** Draw and hold with a pen: closed shapes get a light fill of the pen's colour. */
    val holdFill: Boolean = false,
    /** Pen gestures: a scribble over pen strokes erases them. */
    val scribbleErase: Boolean = false,
    /** Scribble to erase also takes highlighter strokes and shapes. */
    val scribbleAll: Boolean = false,
    /** Pen gestures: draw a loop, then hold the pen on it: it becomes a lasso selection. */
    val circleLasso: Boolean = false,
    val fingerDraws: Boolean = true,
    /** Laser pointer: a dot instead of a line, its colour, glow, and how long lines stay (ms). */
    val laserDot: Boolean = false,
    val laserColor: Int = 0xFFF44336.toInt(),
    val laserGlow: Boolean = true,
    val laserHoldMs: Long = 300L,
    /** Settings of each pen (see [PenSettings]); a pen not in here uses the defaults. */
    val pens: Map<Tool, PenSettings> = emptyMap(),
    /** Each tool's three sizes in the bar (BadNotes' editable size slots) and which is chosen. */
    val sizeSlots: Map<Tool, List<Float>> = emptyMap(),
    val slotIndex: Map<Tool, Int> = emptyMap(),
    /** The line of each size slot ([InkLine]), for the pens. */
    val slotLines: Map<Tool, List<Int>> = emptyMap(),
    /** Highlighter: lock the stroke to level or upright. */
    val highlightLevel: Boolean = false,
    /** Shapes tool as BadNotes' "Draw shapes": freehand ink that becomes a clean shape when held. */
    val drawShapes: Boolean = false,
    /** New sticky notes' design ([com.badnotes.ink.render.StickyPaper]); BadNotes starts with Curl. */
    val stickyStyle: Int = 0,
    /** How typed text looks (font, style, alignment, list, box); edits the box being typed in. */
    val textFormat: TextFormat = TextFormat.DEFAULT,
    /** "Pin text tool" (BadNotes): the text tool stays after a box is done. */
    val pinText: Boolean = false,
) {
    /** The Draw shapes pen is in use. */
    val shapePen: Boolean get() = tool == Tool.SHAPE && drawShapes

    /** BadNotes' tape starts striped. */
    fun penOf(t: Tool): PenSettings {
        val p = pens[t] ?: if (t == Tool.TAPE) PenSettings(tapePattern = 1) else PenSettings()
        return if (t in INK_LINE_TOOLS) p.copy(inkLine = lineOf(t)) else p
    }

    fun slotsOf(t: Tool): List<Float> = sizeSlots[t] ?: SizePresets.presets(t).let { p ->
        // BadNotes starts on the first of three climbing sizes (pens 6, 8, 12 of 2–12)
        listOf(p[p.size / 2], p[minOf(p.size / 2 + 1, p.size - 1)], p[p.size - 1])
    }

    fun slotIndexOf(t: Tool): Int = slotIndex[t] ?: 0

    fun lineOf(t: Tool): Int = slotLines[t]?.getOrNull(slotIndexOf(t)) ?: InkLine.SOLID

    /** The tool in use takes its [i]th size (and that slot's line). */
    fun pickSlot(i: Int) = copy(slotIndex = slotIndex + (tool to i), sizes = sizes + (tool to slotsOf(tool)[i]))

    /** The chosen size slot draws dashed, dotted or solid. */
    fun withLine(line: Int): ToolState {
        val l = (slotLines[tool] ?: listOf(0, 0, 0)).toMutableList().also { it[slotIndexOf(tool)] = line }
        return copy(slotLines = slotLines + (tool to l))
    }

    /** Whether a lasso loop picks up [item] ("Included in selection"). */
    fun lassoTakes(item: InkItem): Boolean = when (item.tool) {
        Tool.HIGHLIGHTER -> lassoHighlighter
        Tool.TAPE -> lassoTape
        else -> lassoInk
    }

    fun lassoTakes(obj: PageObject): Boolean = when (obj) {
        is ImageItem -> if (obj.sticker) lassoStickers else lassoImages
        is TextItem -> lassoText
        is StickerItem -> lassoStickers
        is StickyItem -> lassoSticky
        is ShapeItem -> lassoShapes
    }

    /** Tools the eraser may erase, or null for all (no filter: erasing exactly as before). */
    fun eraseAllowed(): Set<Tool>? {
        if (erasePen && erasePencil && eraseHighlighter && eraseTape) return null
        return buildSet {
            if (erasePen) { add(Tool.FOUNTAIN); add(Tool.BALL); add(Tool.BRUSH); add(Tool.CALLIGRAPHY) }
            if (erasePencil) add(Tool.PENCIL)
            if (eraseHighlighter) add(Tool.HIGHLIGHTER)
            if (eraseTape) add(Tool.TAPE)
        }
    }

    fun withPen(t: Tool, pen: PenSettings) = copy(pens = pens + (t to pen))

    /** Style of a new shape: the Shape tool's colour, width and settings. */
    fun shapeStyle(): ShapeStyle {
        val c = colorOf(Tool.SHAPE)
        return ShapeStyle(
            color = c, width = sizeOf(Tool.SHAPE),
            fill = if (shapeFill) fillColor(c, shapeFillAlpha) else 0,
            line = shapeLine, rounded = shapeRounded, arrowStart = shapeArrowStart, arrowEnd = shapeArrowEnd,
        )
    }

    val color: Int get() = colorOf(tool)

    fun rowOf(key: String): List<Int> = colorRows[key] ?: BarColors.seed(key)

    /** [t]'s colour now. */
    fun colorOf(t: Tool): Int = BarColors.key(t).let { k -> (if (t in PEN_KINDS) colorNow[t.name] else null) ?: colorNow[k] ?: rowOf(k).first() }

    /** The tool in use draws in [c]. */
    fun withColor(c: Int) = copy(colorNow = colorNow + ((if (tool in PEN_KINDS) tool.name else BarColors.key(tool)) to (c or 0xFF000000.toInt())))

    fun withRow(key: String, colors: List<Int>) = copy(colorRows = colorRows + (key to colors.distinct()))
    val size: Float get() = sizeOf(tool)

    fun sizeOf(t: Tool): Float = sizes[t] ?: slotsOf(t)[slotIndexOf(t)]

    /** The tool's size becomes [value]: the chosen size slot changes with it. */
    fun withSize(value: Float): ToolState {
        val r = SizePresets.range(tool)
        val v = value.coerceIn(r.start, r.endInclusive)
        val slots = slotsOf(tool).toMutableList().also { it[slotIndexOf(tool)] = v }
        return copy(sizes = sizes + (tool to v), sizeSlots = sizeSlots + (tool to slots))
    }
}

/** [c] with alpha [a] (0..1). */
fun withAlpha(c: Int, a: Float): Int = (c and 0x00FFFFFF) or ((a.coerceIn(0f, 1f) * 255).toInt() shl 24)

/**
 * A shape's fill of colour [c] at opacity [a]. Never 0 (0 means "no fill"): at opacity 0 the
 * alpha stays 1/255, so the fill and its colour are kept and the opacity slider can bring it back.
 */
fun fillColor(c: Int, a: Float): Int = (c and 0x00FFFFFF) or (maxOf(1, (a.coerceIn(0f, 1f) * 255).toInt()) shl 24)
