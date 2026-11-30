package com.badnotes.ink.engine

import androidx.ink.geometry.AffineTransform
import androidx.ink.geometry.ImmutableParallelogram
import androidx.ink.geometry.ImmutableSegment
import androidx.ink.geometry.ImmutableVec
import androidx.ink.geometry.Intersection.intersects
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.EraseMask
import com.badnotes.ink.model.EraserMode
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.Page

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
            removed += item
            // Mark only the samples this movement covers (cost ~ stroke length, not mask size).
            val cov = item.coverage.copyOf()
            var visible = item.visibleSamples
            val limit = radius - item.size * 0.25f
            val p = item.samples
            if (limit > 0f) {
                var i = 0
                while (i < cov.size) {
                    if (!cov[i] && Geometry.distToSegment(p[2 * i], p[2 * i + 1], x0, y0, x1, y1) <= limit) {
                        cov[i] = true
                        visible--
                    }
                    i++
                }
            }
            // Gone apart from a couple of specks → remove the whole stroke.
            if (visible > SPECK_SAMPLES) added += item.withMask(EraseMask.append(item.eraseMask, x0, y0, x1, y1, radius), cov)
        }
        return Result(removed, added)
    }

    /** True if some not-yet-erased part of the stroke lies under this eraser movement. */
    private fun touchesVisibleInk(item: InkItem, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): Boolean {
        val reach = radius + item.size * 0.5f
        val p = item.samples
        val cov = item.coverage
        for (i in cov.indices) {
            if (!cov[i] && Geometry.distToSegment(p[2 * i], p[2 * i + 1], x0, y0, x1, y1) <= reach) return true
        }
        return false
    }

    private companion object {
        /** Strokes with this few visible samples left are removed (no leftover specks). */
        const val SPECK_SAMPLES = 2
    }
}
