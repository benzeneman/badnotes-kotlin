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

    /**
     * Fountain pen: oval nib held at a fixed angle (thick/thin with direction like a real nib),
     * pressure swells the line, speed thins it, tilt broadens it.
     */
    val fountain: BrushFamily by lazy {
        BrushFamily(
            tip = BrushTip(
                scaleX = 1f,
                scaleY = 0.42f,
                cornerRounding = 1f,
                rotationDegrees = -35f,
                behaviors = listOf(
                    StockBrushes.predictionFadeOutBehavior,
                    b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, 0.45f, 1.45f, 20L, stylus),
                    b(Source.SPEED_IN_MULTIPLES_OF_BRUSH_SIZE_PER_SECOND, Target.SIZE_MULTIPLIER, 5f, 70f, 1.12f, 0.72f, 45L),
                    b(Source.TILT_IN_RADIANS, Target.WIDTH_MULTIPLIER, 0.2f, 1.1f, 1f, 1.75f, 30L, stylus),
                    endTaper(0.55f),
                ),
            ),
            clientBrushFamilyId = "bn-fountain",
        )
    }

    /** Ball pen: nearly constant width, slight pressure response. */
    val ball: BrushFamily by lazy {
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

    /** Pencil: pressure drives darkness, tilt gives a broad, lighter shading edge. */
    val pencil: BrushFamily by lazy {
        BrushFamily(
            tip = BrushTip(
                cornerRounding = 0.6f,
                behaviors = listOf(
                    StockBrushes.predictionFadeOutBehavior,
                    b(Source.NORMALIZED_PRESSURE, Target.OPACITY_MULTIPLIER, 0f, 1f, 0.35f, 1f, 15L, stylus),
                    b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, 0.8f, 1.1f, 15L, stylus),
                    b(Source.TILT_IN_RADIANS, Target.WIDTH_MULTIPLIER, 0.5f, 1.2f, 1f, 2.6f, 40L, stylus),
                    b(Source.TILT_IN_RADIANS, Target.OPACITY_MULTIPLIER, 0.5f, 1.2f, 1f, 0.55f, 40L, stylus),
                ),
            ),
            paint = BrushPaint(selfOverlap = SelfOverlap.ACCUMULATE),
            clientBrushFamilyId = "bn-pencil",
        )
    }

    /** Brush: big pressure range, soft start and end, fast strokes thin out. */
    val brush: BrushFamily by lazy {
        BrushFamily(
            tip = BrushTip(
                behaviors = listOf(
                    StockBrushes.predictionFadeOutBehavior,
                    b(Source.NORMALIZED_PRESSURE, Target.SIZE_MULTIPLIER, 0f, 1f, 0.15f, 1.9f, 30L, stylus),
                    b(Source.SPEED_IN_MULTIPLES_OF_BRUSH_SIZE_PER_SECOND, Target.SIZE_MULTIPLIER, 3f, 40f, 1.1f, 0.55f, 50L),
                    b(Source.DISTANCE_TRAVELED_IN_MULTIPLES_OF_BRUSH_SIZE, Target.SIZE_MULTIPLIER, 0f, 2.5f, 0.3f, 1f),
                    endTaper(0.2f),
                ),
            ),
            clientBrushFamilyId = "bn-brush",
        )
    }

    /** Highlighter: chisel tip; strokes don't darken where they cross themselves. */
    val highlighter: BrushFamily by lazy { StockBrushes.highlighter(selfOverlap = SelfOverlap.DISCARD) }

    fun family(tool: Tool): BrushFamily = when (tool) {
        Tool.FOUNTAIN -> fountain
        Tool.BALL -> ball
        Tool.PENCIL -> pencil
        Tool.BRUSH -> brush
        Tool.HIGHLIGHTER -> highlighter
        Tool.ERASER, Tool.LASSO -> ball
    }

    fun create(tool: Tool, color: Int, size: Float): Brush =
        Brush.createWithColorIntArgb(family(tool), color, size, EPSILON)

    /** Lasso outline drawn on the front buffer. */
    val lasso: Brush by lazy { Brush.createWithColorIntArgb(StockBrushes.dashedLine(), 0xFF5B6CFF.toInt(), 1.2f, EPSILON) }
}
