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

    /** Taper the last few brush-widths so stroke ends look natural. */
    private fun endTaper(min: Float) =
        b(Source.DISTANCE_REMAINING_IN_MULTIPLES_OF_BRUSH_SIZE, Target.SIZE_MULTIPLIER, 2.5f, 0f, 1f, min)

    /** Thin the first brush-widths (brush tool only). */
    private fun startTaper(min: Float) =
        b(Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, Target.SIZE_MULTIPLIER, 0f, 2.5f, min, 1f)

    /**
     * Fountain pen: oval nib held at a fixed angle (thick/thin with direction like a real nib),
     * pressure swells the line, speed thins it, tilt broadens it.
     */
    private fun fountain(taperEnd: Boolean) = BrushFamily(
        tip = BrushTip(
            scaleX = 1f,
            scaleY = 0.42f,
            cornerRounding = 1f,
            rotationDegrees = -35f,
            behaviors = listOfNotNull(
                StockBrushes.predictionFadeOutBehavior,
                b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, 0.45f, 1.45f, 20L, stylus),
                b(Source.SPEED_IN_MULTIPLES_OF_BRUSH_SIZE_PER_SECOND, Target.SIZE_MULTIPLIER, 5f, 70f, 1.12f, 0.72f, 45L),
                b(Source.TILT_IN_RADIANS, Target.WIDTH_MULTIPLIER, 0.2f, 1.1f, 1f, 1.75f, 30L, stylus),
                if (taperEnd) endTaper(0.55f) else null,
            ),
        ),
        clientBrushFamilyId = "bn-fountain",
    )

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
    private fun brush(taperStart: Boolean, taperEnd: Boolean) = BrushFamily(
        tip = BrushTip(
            behaviors = listOfNotNull(
                StockBrushes.predictionFadeOutBehavior,
                b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, 0.15f, 1.9f, 30L, stylus),
                b(Source.SPEED_IN_MULTIPLES_OF_BRUSH_SIZE_PER_SECOND, Target.SIZE_MULTIPLIER, 3f, 40f, 1.1f, 0.55f, 50L),
                if (taperStart) startTaper(0.3f) else null,
                if (taperEnd) endTaper(0.2f) else null,
            ),
        ),
        clientBrushFamilyId = "bn-brush",
    )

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

    private val cache = ConcurrentHashMap<Triple<Tool, Boolean, Boolean>, BrushFamily>()

    /**
     * Family for [tool]. [taperStart]/[taperEnd] are false on ends created by the precise
     * eraser, so a cut keeps the full line width right up to the eraser edge.
     */
    fun family(tool: Tool, taperStart: Boolean = true, taperEnd: Boolean = true): BrushFamily =
        cache.getOrPut(Triple(tool, taperStart, taperEnd)) {
            when (tool) {
                Tool.FOUNTAIN -> fountain(taperEnd)
                Tool.BALL -> ball
                Tool.PENCIL -> pencil
                Tool.BRUSH -> brush(taperStart, taperEnd)
                Tool.HIGHLIGHTER -> highlighter
                Tool.ERASER, Tool.LASSO, Tool.TEXT, Tool.STICKY -> ball
            }
        }

    fun create(tool: Tool, color: Int, size: Float, taperStart: Boolean = true, taperEnd: Boolean = true): Brush =
        Brush.createWithColorIntArgb(family(tool, taperStart, taperEnd), inkColor(tool, color), size, EPSILON)

    /** Pencil lays down graphite, not ink: a softer, slightly see-through version of the colour. */
    private fun inkColor(tool: Tool, color: Int): Int =
        if (tool == Tool.PENCIL) (color and 0x00FFFFFF) or (0xB8 shl 24) else color

    /** Lasso outline drawn on the front buffer. */
    val lasso: Brush by lazy { Brush.createWithColorIntArgb(StockBrushes.dashedLine(), 0xFF5B6CFF.toInt(), 1.2f, EPSILON) }
}
