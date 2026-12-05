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
            time = item.time,
        )
    }

    /**
     * The stroke turned/stretched by [xf] (lasso handles): every point is moved, the line gets
     * [com.badnotes.ink.model.Xform.widthScaleFor] times as wide. Same z (stays in its place in the
     * paint order).
     */
    fun transformed(item: InkItem, xf: com.badnotes.ink.model.Xform): InkItem {
        val m = xf.m
        val src = item.stroke.inputs
        val out = MutableStrokeInputBatch()
        val tmp = StrokeInput()
        for (i in 0 until src.size) {
            src.populate(i, tmp)
            out.add(
                tmp.toolType, m.x(tmp.x, tmp.y), m.y(tmp.x, tmp.y), tmp.elapsedTimeMillis,
                tmp.strokeUnitLengthCm, tmp.pressure, tmp.tiltRadians, tmp.orientationRadians,
            )
        }
        val k = xf.widthScaleFor(item.samples)
        val size = (item.size * k).coerceAtLeast(0.5f)
        val brush = if (size == item.size) item.stroke.brush else Brushes.create(item.tool, item.color, size, item.taperStart, item.taperEnd, item.pen)
        return InkItem(
            NoteDocument.nextId(), item.z, item.tool, item.color, size,
            Stroke(brush, out), item.taperStart, item.taperEnd,
            item.eraseMask.map { it.transformed(m, k) },
            pen = item.pen,
        )
    }

    /**
     * The object after [xf]: its centre moves, it turns by [com.badnotes.ink.model.Xform.rot]
     * and its sides stretch with the frame's. Text grows its font instead of stretching; a shape's
     * line keeps its width.
     */
    fun transformed(o: com.badnotes.ink.model.PageObject, xf: com.badnotes.ink.model.Xform): com.badnotes.ink.model.PageObject {
        val b = o.box
        val cx = xf.m.x(b.centerX, b.centerY)
        val cy = xf.m.y(b.centerX, b.centerY)
        val rot = com.badnotes.ink.model.Xform.normAngle(o.rotation + xf.rot)
        val (fw, fh) = xf.factorsFor(o.rotation)
        fun around(w: Float, h: Float) = com.badnotes.ink.model.Bounds(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
        if (fw == 1f && fh == 1f) return o.copy(box = around(b.width, b.height), rotation = rot)
        return when (o) {
            is com.badnotes.ink.model.TextItem -> {
                val k = if (fw == fh) fw else kotlin.math.sqrt(fw * fh)
                val t = o.copy(box = com.badnotes.ink.model.Bounds(b.left, b.top, b.left + b.width * k, b.bottom), rotation = rot)
                t.copy(box = t.box.offset(cx - t.box.centerX, cy - t.box.centerY))
            }
            // A shape's outline stretches; its line keeps its width (the box's margin for it too).
            is com.badnotes.ink.model.ShapeItem -> {
                val r = o.style.reach
                o.copy(box = around((b.width - 2 * r).coerceAtLeast(0f) * fw + 2 * r, (b.height - 2 * r).coerceAtLeast(0f) * fh + 2 * r), rotation = rot)
            }
            is com.badnotes.ink.model.StickyItem ->
                o.withTextScale(kotlin.math.sqrt(fw * fh)).copy(box = around(b.width * fw, b.height * fh), rotation = rot)
            else -> o.copy(box = around(b.width * fw, b.height * fh), rotation = rot)
        }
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

    /**
     * [stroke] cut at the edges of the box 0..[w] x 0..[h] (a page): null if it lies all inside,
     * else the pieces inside it (empty if none), each ending exactly on the edge it crossed.
     * Ink written off the page is never kept.
     */
    fun clipToBox(stroke: Stroke, w: Float, h: Float): List<Stroke>? {
        val src = inputsOf(stroke.inputs)
        if (src.isEmpty()) return null
        fun inBox(s: StrokeInput) = s.x >= 0f && s.y >= 0f && s.x <= w && s.y <= h
        if (src.all { inBox(it) }) return null
        // Where the segment from a (inside) to b (outside) leaves the box.
        fun edge(a: StrokeInput, b: StrokeInput): StrokeInput {
            var lo = 0f
            var hi = 1f
            repeat(14) {
                val mid = (lo + hi) / 2f
                val x = a.x + (b.x - a.x) * mid
                val y = a.y + (b.y - a.y) * mid
                if (x >= 0f && y >= 0f && x <= w && y <= h) lo = mid else hi = mid
            }
            return lerp(a, b, lo)
        }
        val pieces = ArrayList<Stroke>()
        var cur = ArrayList<StrokeInput>()
        fun flush() {
            // One point is only the edge touched on the way back out: not a dot.
            if (cur.size >= 2 || (src.size == 1 && cur.size == 1)) {
                val batch = copyRange(cur, 0, cur.size)
                if (batch.size > 0) {
                    try {
                        pieces += Stroke(stroke.brush, batch)
                    } catch (_: IllegalArgumentException) {
                    }
                }
            }
            cur = ArrayList()
        }
        for (i in src.indices) {
            val s = src[i]
            val prev = if (i > 0) src[i - 1] else null
            val prevIn = prev != null && inBox(prev)
            if (inBox(s)) {
                // Back onto the page: the piece starts on the edge it came in by.
                if (prev != null && !prevIn) cur.add(edge(s, prev))
                cur.add(s)
            } else if (prev != null && prevIn) {
                cur.add(edge(prev, s))
                flush()
            }
        }
        flush()
        return pieces
    }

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
