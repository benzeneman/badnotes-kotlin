package com.badnotes.ink.engine

import androidx.ink.geometry.AffineTransform
import androidx.ink.geometry.ImmutableParallelogram
import androidx.ink.geometry.ImmutableSegment
import androidx.ink.geometry.ImmutableVec
import androidx.ink.geometry.Intersection.intersects
import androidx.ink.strokes.StrokeInput
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.EraseMask
import com.badnotes.ink.model.EraserMode
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.Page
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/**
 * Eraser in three steps:
 *  1. Spatial index → only strokes whose cells the eraser touches.
 *  2. Ink geometry → exact hit test of the eraser sweep (segment padded by the radius) against
 *     the stroke mesh, ignoring parts that were already erased.
 *  3. Whole-stroke mode removes the stroke. Precise mode is pixel-exact like GoodNotes: the
 *     eraser's swept circle is added to the stroke's erase mask and clipped out when drawing,
 *     so a graze takes a round bite out of the edge and a pass cuts with the eraser's own shape.
 *     A stroke whose visible ink is entirely covered is removed.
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
        val hits = candidates.filter {
            it.stroke.shape.intersects(sweep, AffineTransform.IDENTITY) && touchesVisibleInk(it, x0, y0, x1, y1, radius)
        }
        if (hits.isEmpty()) return Result.NONE
        if (mode == EraserMode.STROKE) return Result(hits, emptyList())

        val removed = ArrayList<InkItem>(hits.size)
        val added = ArrayList<InkItem>(hits.size)
        for (item in hits) {
            val mask = EraseMask.append(item.eraseMask, x0, y0, x1, y1, radius)
            removed += item
            if (!fullyErased(item, mask)) added += item.withMask(mask)
        }
        return Result(removed, added)
    }

    /** True if some not-yet-erased part of the stroke lies under this eraser movement. */
    private fun touchesVisibleInk(item: InkItem, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): Boolean {
        val reach = radius + item.size * 0.5f
        for (s in samples(item)) {
            if (Geometry.distToSegment(s.x, s.y, x0, y0, x1, y1) > reach) continue
            if (item.eraseMask.isEmpty() || !EraseMask.covers(item.eraseMask, s.x, s.y, item.size * 0.5f)) return true
        }
        return false
    }

    /** The whole centre line is under the mask by at least half the line width → nothing left to see. */
    private fun fullyErased(item: InkItem, mask: List<EraseMask>): Boolean =
        samples(item).all { EraseMask.covers(mask, it.x, it.y, item.size * 0.75f) }

    /** Stroke inputs, with extra interpolated points on long segments (fast strokes). */
    private fun samples(item: InkItem): List<StrokeInput> {
        val src = StrokeOps.inputsOf(item.stroke.inputs)
        if (src.size < 2) return src
        val step = max(0.5f, item.size * 0.5f)
        val out = ArrayList<StrokeInput>(src.size + 16)
        out += src[0]
        for (i in 1 until src.size) {
            val a = src[i - 1]
            val b = src[i]
            val len = hypot(b.x - a.x, b.y - a.y)
            if (len > step) {
                val n = ceil(len / step).toInt().coerceAtMost(200)
                for (k in 1 until n) out += StrokeOps.lerp(a, b, k.toFloat() / n)
            }
            out += b
        }
        return out
    }
}
