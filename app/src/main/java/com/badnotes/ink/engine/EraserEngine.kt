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
            val mask = EraseMask.append(item.eraseMask, x0, y0, x1, y1, radius)
            removed += item
            if (!fullyErased(item, mask)) added += item.withMask(mask)
        }
        return Result(removed, added)
    }

    /** True if some not-yet-erased part of the stroke lies under this eraser movement. */
    private fun touchesVisibleInk(item: InkItem, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): Boolean {
        val reach = radius + item.size * 0.5f
        val p = item.samples
        var i = 0
        while (i < p.size) {
            val x = p[i]
            val y = p[i + 1]
            i += 2
            if (Geometry.distToSegment(x, y, x0, y0, x1, y1) > reach) continue
            if (item.eraseMask.isEmpty() || !EraseMask.covers(item.eraseMask, x, y, item.size * 0.5f)) return true
        }
        return false
    }

    /**
     * Nothing worth keeping is left: at most [SPECK_SAMPLES] centre-line samples are still
     * clearly visible. Those leftovers are the tiny specks a precise eraser otherwise leaves
     * along the edges of a pass, so the whole stroke is removed instead.
     */
    private fun fullyErased(item: InkItem, mask: List<EraseMask>): Boolean {
        val p = item.samples
        var visible = 0
        var i = 0
        while (i < p.size) {
            if (!EraseMask.covers(mask, p[i], p[i + 1], item.size * 0.25f)) {
                if (++visible > SPECK_SAMPLES) return false
            }
            i += 2
        }
        return true
    }

    private companion object {
        const val SPECK_SAMPLES = 2
    }
}
