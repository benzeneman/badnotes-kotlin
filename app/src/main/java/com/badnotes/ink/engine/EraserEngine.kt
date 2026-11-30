package com.badnotes.ink.engine

import androidx.ink.geometry.AffineTransform
import androidx.ink.geometry.ImmutableParallelogram
import androidx.ink.geometry.ImmutableSegment
import androidx.ink.geometry.ImmutableVec
import androidx.ink.geometry.Intersection.intersects
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.EraserMode
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/**
 * Eraser in three steps:
 *  1. Spatial index → only strokes whose cells the eraser touches.
 *  2. Ink geometry → exact hit test of the eraser sweep (a padded segment) against the stroke mesh.
 *  3. Stroke mode removes the hit stroke; precise mode cuts out only the touched part and rebuilds
 *     the remaining pieces as new Ink strokes (same brush, same z order).
 */
class EraserEngine {

    class Result(val removed: List<InkItem>, val added: List<InkItem>) {
        val isEmpty get() = removed.isEmpty() && added.isEmpty()
        val dirty: Bounds
            get() = (removed.asSequence() + added.asSequence()).fold(Bounds.EMPTY) { acc, it -> acc.union(it.bounds) }

        companion object { val NONE = Result(emptyList(), emptyList()) }
    }

    fun erase(page: Page, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, mode: EraserMode): Result {
        val area = Bounds.ofPoints(x0, y0, x1, y1).inset(radius + 1f)
        val candidates = page.query(area)
        if (candidates.isEmpty()) return Result.NONE

        val sweep = ImmutableParallelogram.fromSegmentAndPadding(
            ImmutableSegment(ImmutableVec(x0, y0), ImmutableVec(x1, y1)), radius,
        )
        val hits = candidates.filter { it.stroke.shape.intersects(sweep, AffineTransform.IDENTITY) }
        if (hits.isEmpty()) return Result.NONE
        if (mode == EraserMode.STROKE) return Result(hits, emptyList())

        val removed = ArrayList<InkItem>()
        val added = ArrayList<InkItem>()
        for (item in hits) {
            val pieces = cut(item, x0, y0, x1, y1, radius) ?: continue
            removed += item
            added += pieces
        }
        return Result(removed, added)
    }

    /** Returns the pieces left after cutting, or null when the eraser only grazed the stroke. */
    private fun cut(item: InkItem, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): List<InkItem>? {
        val reach = radius + item.size * 0.5f
        val src = densifyNear(StrokeOps.inputsOf(item.stroke.inputs), x0, y0, x1, y1, reach, max(0.4f, radius * 0.4f))

        val runs = ArrayList<IntRange>()
        var start = -1
        for (i in src.indices) {
            val keep = Geometry.distToSegment(src[i].x, src[i].y, x0, y0, x1, y1) > reach
            if (keep && start < 0) start = i
            if (!keep && start >= 0) {
                runs += start until i
                start = -1
            }
        }
        if (start >= 0) runs += start until src.size
        if (runs.size == 1 && runs[0].first == 0 && runs[0].last == src.size - 1) return null

        return runs.filter { it.last - it.first >= 1 }.map { r ->
            InkItem(
                id = NoteDocument.nextId(),
                z = item.z,
                tool = item.tool,
                color = item.color,
                size = item.size,
                stroke = Stroke(item.stroke.brush, StrokeOps.copyRange(src, r.first, r.last + 1)),
            )
        }
    }

    /** Adds interpolated inputs only on segments close to the eraser, so cuts land precisely. */
    private fun densifyNear(
        src: List<StrokeInput>, x0: Float, y0: Float, x1: Float, y1: Float, reach: Float, step: Float,
    ): List<StrokeInput> {
        if (src.size < 2) return src
        val out = ArrayList<StrokeInput>(src.size + 32)
        out += src[0]
        for (i in 1 until src.size) {
            val a = src[i - 1]
            val b = src[i]
            val len = hypot(b.x - a.x, b.y - a.y)
            if (len > step &&
                Geometry.segmentToSegment(a.x, a.y, b.x, b.y, x0, y0, x1, y1) <= reach + step
            ) {
                val n = ceil(len / step).toInt().coerceAtMost(400)
                for (k in 1 until n) out += StrokeOps.lerp(a, b, k.toFloat() / n)
            }
            out += b
        }
        return out
    }
}
