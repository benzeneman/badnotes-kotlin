package com.badnotes.ink.engine

import android.annotation.SuppressLint
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushBehavior
import androidx.ink.brush.BrushBehavior.OutOfRange
import androidx.ink.brush.BrushBehavior.Source
import androidx.ink.brush.BrushBehavior.Target
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushTip
import androidx.ink.brush.ExperimentalInkCustomBrushApi
import androidx.ink.brush.InputToolType
import androidx.ink.brush.SelfOverlap
import androidx.ink.brush.StockBrushes
import com.badnotes.ink.model.PenParams
import com.badnotes.ink.model.PenSettings
import com.badnotes.ink.model.Tool
import java.util.concurrent.ConcurrentHashMap

/**
 * Brush families built on Jetpack Ink's behaviour graph. Width/opacity respond to stylus
 * pressure, tilt and speed inside Ink's native mesh builder, so there is no per-point Kotlin work.
 */
// Ink 1.0.0 ships its custom-brush graph (BrushBehavior/BrushTip/BrushFamily constructors) as
// @ExperimentalInkCustomBrushApi + @RestrictTo(LIBRARY_GROUP). It is complete and works; the
// version is pinned in libs.versions.toml, so suppressing the lint check here is deliberate.
@SuppressLint("RestrictedApi")
@OptIn(ExperimentalInkCustomBrushApi::class)
object Brushes {
    /** Smallest distance (page units) Ink treats as distinct. Small enough for 8x zoom. */
    const val EPSILON = 0.03f

    /** 1 page unit = 1 PDF point = 1/72 inch. Lets Ink's cm-based behaviours work. */
    const val STROKE_UNIT_CM = 2.54f / 72f

    private val stylus = setOf(InputToolType.STYLUS)

    private fun b(
        source: Source,
        target: Target,
        srcStart: Float,
        srcEnd: Float,
        tgtStart: Float,
        tgtEnd: Float,
        responseMs: Long = 0L,
        tools: Set<InputToolType>? = null,
    ): BrushBehavior = if (tools == null) {
        BrushBehavior(source, target, srcStart, srcEnd, tgtStart, tgtEnd, OutOfRange.CLAMP, responseTimeMillis = responseMs)
    } else {
        BrushBehavior(
            source, target, srcStart, srcEnd, tgtStart, tgtEnd, OutOfRange.CLAMP,
            responseTimeMillis = responseMs, enabledToolTypes = tools,
        )
    }

    /** Taper the last [length] brush-widths so stroke ends look natural. */
    private fun endTaper(min: Float, length: Float = 2.5f) =
        b(Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, Target.SIZE_MULTIPLIER, length, 0f, 1f, min)

    /** Thin the first [length] brush-widths (brush tool only). */
    private fun startTaper(min: Float, length: Float = 2.5f) =
        b(Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, Target.SIZE_MULTIPLIER, 0f, length, min, 1f)

    /**
     * Fountain pen: oval nib held at a fixed angle (thick/thin with direction like a real nib),
     * pressure swells the line, speed thins it, tilt broadens it.
     */
    private fun fountain(taperEnd: Boolean, pen: PenSettings): BrushFamily {
        // Each setting's default gives the original number exactly (see PenParams).
        val pressure = PenParams.fountainPressure(pen)
        val speed = PenParams.fountainSpeed(pen)
        val taper = PenParams.fountainTaper(pen)
        return BrushFamily(
            tip = BrushTip(
                scaleX = 1f,
                scaleY = PenParams.fountainScaleY(pen),
                cornerRounding = 1f,
                rotationDegrees = -35f,
                behaviors = listOfNotNull(
                    StockBrushes.predictionFadeOutBehavior,
                    pressure?.let { b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, it[0], it[1], 20L, stylus) },
                    speed?.let { b(Source.SPEED_IN_MULTIPLES_OF_BRUSH_SIZE_PER_SECOND, Target.SIZE_MULTIPLIER, 5f, 70f, it[0], it[1], 45L) },
                    b(Source.TILT_IN_RADIANS, Target.WIDTH_MULTIPLIER, 0.2f, 1.1f, 1f, 1.75f, 30L, stylus),
                    if (taperEnd && taper != null) endTaper(taper[1], taper[0]) else null,
                ),
            ),
            clientBrushFamilyId = "bn-fountain",
        )
    }

    /** Ball pen: nearly constant width, slight pressure response. */
    private val ball: BrushFamily by lazy {
        BrushFamily(
            tip = BrushTip(
                behaviors = listOf(
                    StockBrushes.predictionFadeOutBehavior,
                    b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, 0.85f, 1.12f, 25L, stylus),
                ),
            ),
            clientBrushFamilyId = "bn-ball",
        )
    }

    /**
     * Pencil: thin graphite line, pointed at both ends, slightly translucent (see [create]) and
     * a little uneven with speed, so it reads as pencil even with a finger. With a stylus,
     * pressure and tilt also change width (broad shading edge when tilted).
     */
    private val pencil: BrushFamily by lazy {
        BrushFamily(
            tip = BrushTip(
                cornerRounding = 0.35f,
                scaleY = 0.85f,
                rotationDegrees = 20f,
                behaviors = listOf(
                    StockBrushes.predictionFadeOutBehavior,
                    b(Source.SPEED_IN_MULTIPLES_OF_BRUSH_SIZE_PER_SECOND, Target.SIZE_MULTIPLIER, 10f, 90f, 1.08f, 0.8f, 30L),
                    b(Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, Target.SIZE_MULTIPLIER, 0f, 4f, 0.35f, 1f),
                    b(Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, Target.SIZE_MULTIPLIER, 4f, 0f, 1f, 0.35f),
                    b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, 0.7f, 1.15f, 15L, stylus),
                    b(Source.TILT_IN_RADIANS, Target.WIDTH_MULTIPLIER, 0.5f, 1.2f, 1f, 2.6f, 40L, stylus),
                ),
            ),
            clientBrushFamilyId = "bn-pencil",
        )
    }

    /** Brush: big pressure range, soft start and end, fast strokes thin out. */
    private fun brush(taperStart: Boolean, taperEnd: Boolean, pen: PenSettings): BrushFamily {
        val pressure = PenParams.brushPressure(pen)
        val taper = PenParams.brushTaper(pen)
        return BrushFamily(
            tip = BrushTip(
                behaviors = listOfNotNull(
                    StockBrushes.predictionFadeOutBehavior,
                    pressure?.let { b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, it[0], it[1], 30L, stylus) },
                    b(Source.SPEED_IN_MULTIPLES_OF_BRUSH_SIZE_PER_SECOND, Target.SIZE_MULTIPLIER, 3f, 40f, 1.1f, 0.55f, 50L),
                    if (taperStart && taper > 0.01f) startTaper(0.3f, taper) else null,
                    if (taperEnd && taper > 0.01f) endTaper(0.2f, taper) else null,
                ),
            ),
            clientBrushFamilyId = "bn-brush",
        )
    }

    /**
     * Graphite pencil: paper grain ([PencilGrain], fixed to the page), light pressure gives
     * light grey and a firm press dark graphite, tilting the pen shades with a broad, lighter
     * edge. Overlapping strokes build up darker, as graphite does.
     */
    private fun pencil2(pen: PenSettings): BrushFamily {
        val opacity = PenParams.pencilPressureOpacity(pen)
        val size = PenParams.pencilPressureSize(pen)
        return BrushFamily(
            tip = BrushTip(
                cornerRounding = 1f,
                behaviors = listOfNotNull(
                    StockBrushes.predictionFadeOutBehavior,
                    b(Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, Target.SIZE_MULTIPLIER, 0f, 1.5f, 0.5f, 1f),
                    b(Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, Target.SIZE_MULTIPLIER, 1.5f, 0f, 1f, 0.5f),
                    size?.let { b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, it[0], it[1], 15L, stylus) },
                    opacity?.let { b(Source.NORMALIZED_PRESSURE, Target.OPACITY_MULTIPLIER, 0f, 1f, it[0], it[1], 15L, stylus) },
                    // Tilted: a broad, lighter shading edge (no wider than the original pencil's).
                    b(Source.TILT_IN_RADIANS, Target.WIDTH_MULTIPLIER, 0.5f, 1.2f, 1f, 2.6f, 40L, stylus),
                    b(Source.TILT_IN_RADIANS, Target.OPACITY_MULTIPLIER, 0.5f, 1.2f, 1f, 0.6f, 40L, stylus),
                ),
            ),
            paint = BrushPaint(
                textureLayers = listOf(
                    BrushPaint.TextureLayer(
                        clientTextureId = PencilGrain.ID,
                        sizeX = PencilGrain.TILE_UNITS,
                        sizeY = PencilGrain.TILE_UNITS,
                        sizeUnit = BrushPaint.TextureSizeUnit.STROKE_COORDINATES,
                        origin = BrushPaint.TextureOrigin.STROKE_SPACE_ORIGIN,
                        mapping = BrushPaint.TextureMapping.TILING,
                        blendMode = BrushPaint.BlendMode.MODULATE,
                    ),
                ),
            ),
            clientBrushFamilyId = "bn-pencil2",
        )
    }

    /**
     * Highlighter: round marker tip, constant width. A stroke doesn't darken where it crosses
     * itself (DISCARD); different highlighter strokes do (each is multiplied onto the page).
     */
    private val highlighter: BrushFamily by lazy {
        BrushFamily(
            tip = BrushTip(cornerRounding = 1f, behaviors = listOf(StockBrushes.predictionFadeOutBehavior)),
            paint = BrushPaint(selfOverlap = SelfOverlap.DISCARD),
            clientBrushFamilyId = "bn-highlighter",
        )
    }

    /** Chisel highlighter: a flat marker tip held at an angle (wide one way, thin the other). */
    private val chiselHighlighter: BrushFamily by lazy {
        BrushFamily(
            tip = BrushTip(scaleY = 0.35f, cornerRounding = 0.25f, rotationDegrees = -30f, behaviors = listOf(StockBrushes.predictionFadeOutBehavior)),
            paint = BrushPaint(selfOverlap = SelfOverlap.DISCARD),
            clientBrushFamilyId = "bn-highlighter-chisel",
        )
    }

    /**
     * Tape: an opaque strip with nearly square ends and no pressure response, so it hides
     * what is under it. A pattern is a texture multiplied into the colour (stays opaque).
     */
    private fun tape(pen: PenSettings): BrushFamily = BrushFamily(
        tip = BrushTip(
            cornerRounding = 0.15f,
            behaviors = listOf(
                StockBrushes.predictionFadeOutBehavior,
                // The square tip turns with the stroke, so a slanted strip keeps its full width.
                b(
                    Source.DIRECTION_ABOUT_ZERO_IN_RADIANS, Target.ROTATION_OFFSET_IN_RADIANS,
                    -Math.PI.toFloat(), Math.PI.toFloat(), -Math.PI.toFloat(), Math.PI.toFloat(),
                ),
            ),
        ),
        paint = if (pen.tapePattern <= 0) BrushPaint() else BrushPaint(
            textureLayers = listOf(
                BrushPaint.TextureLayer(
                    clientTextureId = TapePatterns.id(pen.tapePattern),
                    sizeX = 1f,
                    sizeY = 1f,
                    sizeUnit = BrushPaint.TextureSizeUnit.BRUSH_SIZE,
                    origin = BrushPaint.TextureOrigin.FIRST_STROKE_INPUT,
                    mapping = BrushPaint.TextureMapping.TILING,
                    // a custom tape is the picture itself; a pattern is shaded into the colour
                    blendMode = if (TapePatterns.isPicture(pen.tapePattern)) BrushPaint.BlendMode.SRC else BrushPaint.BlendMode.MODULATE,
                ),
            ),
        ),
        clientBrushFamilyId = "bn-tape",
    )

    /**
     * Calligraphy pen: a flat nib at a fixed 45° (broad one way, a hairline the other), a light
     * pressure swell, and ends as sharp as Tip sharpness says.
     */
    private fun calligraphy(taperEnd: Boolean, pen: PenSettings): BrushFamily {
        val taper = PenParams.fountainTaper(pen)
        return BrushFamily(
            tip = BrushTip(
                scaleX = 1f,
                scaleY = 0.16f,
                cornerRounding = 0.3f,
                rotationDegrees = 45f,
                behaviors = listOfNotNull(
                    StockBrushes.predictionFadeOutBehavior,
                    b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, 0.8f, 1.15f, 20L, stylus),
                    if (taperEnd && taper != null) endTaper(taper[1], taper[0]) else null,
                ),
            ),
            clientBrushFamilyId = "bn-calligraphy",
        )
    }

    /**
     * A pen's dashed or dotted line: the tip is laid down as separate marks (Ink's particles),
     * dashes 4 widths long with 2.5 widths between them, or round dots 2 widths apart, turned
     * along the line; the pen's pressure still swells them.
     */
    private fun broken(dotted: Boolean): BrushFamily = BrushFamily(
        tip = BrushTip(
            scaleX = if (dotted) 1f else 4f,
            scaleY = 1f,
            cornerRounding = if (dotted) 1f else 0.45f,
            particleGapDistanceScale = if (dotted) 2f else 6.5f,
            behaviors = listOf(
                StockBrushes.predictionFadeOutBehavior,
                b(
                    Source.DIRECTION_ABOUT_ZERO_IN_RADIANS, Target.ROTATION_OFFSET_IN_RADIANS,
                    -Math.PI.toFloat(), Math.PI.toFloat(), -Math.PI.toFloat(), Math.PI.toFloat(),
                ),
                b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, 0.85f, 1.12f, 25L, stylus),
            ),
        ),
        clientBrushFamilyId = if (dotted) "bn-dotted" else "bn-dashed",
    )

    private val dashed: BrushFamily by lazy { broken(dotted = false) }
    private val dotted: BrushFamily by lazy { broken(dotted = true) }

    private data class Key(val tool: Tool, val taperStart: Boolean, val taperEnd: Boolean, val pen: PenSettings)

    private val cache = ConcurrentHashMap<Key, BrushFamily>()

    /**
     * Family for [tool]. [taperStart]/[taperEnd] are false on ends created by the precise
     * eraser, so a cut keeps the full line width right up to the eraser edge.
     */
    fun family(tool: Tool, taperStart: Boolean = true, taperEnd: Boolean = true, pen: PenSettings = PenSettings.LEGACY): BrushFamily =
        cache.getOrPut(Key(tool, taperStart, taperEnd, pen)) {
            if (tool in com.badnotes.ink.model.INK_LINE_TOOLS && pen.inkLine == com.badnotes.ink.model.InkLine.DASHED) return@getOrPut dashed
            if (tool in com.badnotes.ink.model.INK_LINE_TOOLS && pen.inkLine == com.badnotes.ink.model.InkLine.DOTTED) return@getOrPut dotted
            when (tool) {
                Tool.FOUNTAIN -> fountain(taperEnd, pen)
                Tool.CALLIGRAPHY -> calligraphy(taperEnd, pen)
                Tool.BALL -> ball
                Tool.PENCIL -> if (pen.pencilStyle == 0) pencil else pencil2(pen)
                Tool.BRUSH -> brush(taperStart, taperEnd, pen)
                Tool.HIGHLIGHTER -> if (pen.chisel) chiselHighlighter else highlighter
                Tool.TAPE -> tape(pen)
                Tool.ERASER, Tool.LASSO, Tool.TEXT, Tool.STICKY, Tool.SHAPE, Tool.LASER -> ball
            }
        }

    /** [pen] is the stroke's own settings ([PenSettings.LEGACY] for strokes saved before them). */
    fun create(
        tool: Tool, color: Int, size: Float, taperStart: Boolean = true, taperEnd: Boolean = true,
        pen: PenSettings = PenSettings.LEGACY,
    ): Brush = Brush.createWithColorIntArgb(family(tool, taperStart, taperEnd, pen), inkColor(tool, color, pen), size, EPSILON)

    /** Pencil lays down graphite, not ink: a softer, see-through version of the colour. */
    private fun inkColor(tool: Tool, color: Int, pen: PenSettings): Int = when {
        tool != Tool.PENCIL -> color
        pen.pencilStyle == 0 -> (color and 0x00FFFFFF) or (0xB8 shl 24)
        else -> (color and 0x00FFFFFF) or ((PenParams.pencilAlpha(pen) * 255f).toInt().coerceIn(0, 255) shl 24)
    }

    /** Lasso outline drawn on the front buffer. */
    /** Lasso outline drawn on the front buffer (as on main: a thin blue dashed line, freeform and rectangle). */
    val lasso: Brush by lazy { Brush.createWithColorIntArgb(StockBrushes.dashedLine(), 0xFF5B6CFF.toInt(), 1.2f, EPSILON) }
}
