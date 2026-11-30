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

    /**
     * Returns the pieces left after cutting, or null when the eraser only grazed the stroke.
     *
     * A point is removed when the stroke's outline there touches the eraser circle
     * (centre-line distance <= eraser radius + half the line width). Where a piece meets the
     * eraser, the exact crossing point on the segment is found by bisection and added as the
     * piece's last/first input, so the cut lands on the eraser edge instead of the nearest sample.
     */
    private fun cut(item: InkItem, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): List<InkItem>? {
        val reach = radius + item.size * 0.5f
        val src = densifyNear(StrokeOps.inputsOf(item.stroke.inputs), x0, y0, x1, y1, reach, max(0.25f, radius * 0.25f))
        fun inside(s: StrokeInput) = Geometry.distToSegment(s.x, s.y, x0, y0, x1, y1) <= reach

        val runs = ArrayList<IntRange>()
        var start = -1
        for (i in src.indices) {
            val keep = !inside(src[i])
            if (keep && start < 0) start = i
            if (!keep && start >= 0) {
                runs += start until i
                start = -1
            }
        }
        if (start >= 0) runs += start until src.size
        if (runs.size == 1 && runs[0].first == 0 && runs[0].last == src.size - 1) return null

        val last = src.size - 1
        return runs.mapNotNull { r ->
            val pts = ArrayList<StrokeInput>(r.last - r.first + 3)
            if (r.first > 0) pts += boundary(src[r.first], src[r.first - 1], ::inside)
            for (i in r) pts += src[i]
            if (r.last < last) pts += boundary(src[r.last], src[r.last + 1], ::inside)
            if (pts.size < 2) return@mapNotNull null
            val brush = Brushes.create(
                item.tool, item.color, item.size,
                taperStart = r.first == 0 && item.taperStart,
                taperEnd = r.last == last && item.taperEnd,
            )
            InkItem(
                id = NoteDocument.nextId(),
                z = item.z,
                tool = item.tool,
                color = item.color,
                size = item.size,
                stroke = Stroke(brush, StrokeOps.copyRange(pts, 0, pts.size)),
                taperStart = r.first == 0 && item.taperStart,
                taperEnd = r.last == last && item.taperEnd,
            )
        }
    }

    /** Point between [kept] (outside the eraser) and [gone] (inside) lying on the eraser edge. */
    private fun boundary(kept: StrokeInput, gone: StrokeInput, inside: (StrokeInput) -> Boolean): StrokeInput {
        var lo = 0f // kept side
        var hi = 1f // erased side
        repeat(12) {
            val mid = (lo + hi) / 2f
            if (inside(StrokeOps.lerp(kept, gone, mid))) hi = mid else lo = mid
        }
        return StrokeOps.lerp(kept, gone, lo)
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
