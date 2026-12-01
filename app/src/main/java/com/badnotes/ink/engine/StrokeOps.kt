package com.badnotes.ink.engine

import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import kotlin.math.hypot

/** Helpers that build or rewrite Ink strokes from raw inputs (used by shapes, lasso move, eraser). */
object StrokeOps {

    /** A point of a synthetic stroke (shape snapping). */
    data class Pt(val x: Float, val y: Float)

    /**
     * Builds an evenly-timed stroke along [points]. Time is spaced so the pen appears to move at
     * a calm speed, so speed-sensitive brushes (fountain, brush) keep their normal width.
     */
    fun synthetic(brush: Brush, points: List<Pt>, toolType: InputToolType, pressure: Float): Stroke {
        val batch = MutableStrokeInputBatch()
        val unitsPerSecond = brush.size * 18f
        var t = 0.0
        var prev: Pt? = null
        for (p in points) {
            prev?.let { t += hypot((p.x - it.x).toDouble(), (p.y - it.y).toDouble()) / unitsPerSecond * 1000.0 }
            if (prev != null && prev == p) continue
            batch.add(toolType, p.x, p.y, t.toLong(), Brushes.STROKE_UNIT_CM, pressure)
            prev = p
        }
        return Stroke(brush, batch)
    }

    /** Same stroke moved by (dx, dy), same paint order. Used when a lasso selection is dropped. */
    fun translated(item: InkItem, dx: Float, dy: Float): InkItem {
        val src = item.stroke.inputs
        val out = MutableStrokeInputBatch()
        val tmp = StrokeInput()
        for (i in 0 until src.size) {
            src.populate(i, tmp)
            out.add(
                tmp.toolType, tmp.x + dx, tmp.y + dy, tmp.elapsedTimeMillis,
                tmp.strokeUnitLengthCm, tmp.pressure, tmp.tiltRadians, tmp.orientationRadians,
            )
        }
        // Same z: a moved stroke stays above/below the same objects it was before.
        return InkItem(
            NoteDocument.nextId(), item.z, item.tool, item.color, item.size,
            Stroke(item.stroke.brush, out), item.taperStart, item.taperEnd,
            item.eraseMask.map { it.translated(dx, dy) },
            pen = item.pen,
        )
    }

    /** Copies inputs [from, to) of [src] (plus optional interpolated extra points) into a new batch. */
    fun copyRange(src: List<StrokeInput>, from: Int, to: Int): MutableStrokeInputBatch {
        val out = MutableStrokeInputBatch()
        var lastX = Float.NaN
        var lastY = Float.NaN
        var lastT = -1L
        for (i in from until to) {
            val s = src[i]
            if (s.x == lastX && s.y == lastY && s.elapsedTimeMillis == lastT) continue
            out.add(s.toolType, s.x, s.y, s.elapsedTimeMillis, s.strokeUnitLengthCm, s.pressure, s.tiltRadians, s.orientationRadians)
            lastX = s.x; lastY = s.y; lastT = s.elapsedTimeMillis
        }
        return out
    }

    fun inputsOf(batch: StrokeInputBatch): List<StrokeInput> = List(batch.size) { batch[it] }

    /** Linear interpolation between two inputs (keeps optional properties consistent). */
    fun lerp(a: StrokeInput, b: StrokeInput, f: Float): StrokeInput {
        val out = StrokeInput()
        out.update(
            x = a.x + (b.x - a.x) * f,
            y = a.y + (b.y - a.y) * f,
            elapsedTimeMillis = a.elapsedTimeMillis + ((b.elapsedTimeMillis - a.elapsedTimeMillis) * f).toLong(),
            toolType = a.toolType,
            strokeUnitLengthCm = a.strokeUnitLengthCm,
            pressure = if (a.hasPressure) a.pressure + (b.pressure - a.pressure) * f else StrokeInput.NO_PRESSURE,
            tiltRadians = if (a.hasTilt) a.tiltRadians + (b.tiltRadians - a.tiltRadians) * f else StrokeInput.NO_TILT,
            orientationRadians = if (a.hasOrientation) a.orientationRadians else StrokeInput.NO_ORIENTATION,
        )
        return out
    }
}
