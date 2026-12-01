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

    class Result(
        val removed: List<InkItem>,
        val added: List<InkItem>,
        /** Tiny boxes around the last visible bits of strokes the eraser removed entirely. */
        val specks: List<Bounds> = emptyList(),
    ) {
        val isEmpty get() = removed.isEmpty() && added.isEmpty()
        val dirty: Bounds
            get() = (removed.asSequence() + added.asSequence()).fold(Bounds.EMPTY) { acc, it -> acc.union(it.bounds) }

        companion object { val NONE = Result(emptyList(), emptyList()) }
    }

    fun erase(page: Page, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float, mode: EraserMode): Result =
        erasePath(page, floatArrayOf(x0, y0, x1, y1), radius, mode)

    /**
     * Erases along a polyline (x,y interleaved) in one pass: one candidate query, one result.
     * The editor batches all eraser moves that queued up while it was busy into one call, so a
     * fast or large erase never builds a backlog behind the finger.
     */
    /** [allowed]: tools whose strokes may be erased ("Erase only"), or null for all. */
    fun erasePath(page: Page, pts: FloatArray, radius: Float, mode: EraserMode, allowed: Set<com.badnotes.ink.model.Tool>? = null): Result {
        val n = pts.size / 2
        if (n < 2) return Result.NONE
        var area = Bounds.EMPTY
        for (k in 0 until n - 1) area = area.union(Bounds.ofPoints(pts[2 * k], pts[2 * k + 1], pts[2 * k + 2], pts[2 * k + 3]))
        val near = page.query(area.inset(radius + 1f))
        val candidates = if (allowed == null) near else near.filter { it.tool in allowed }
        if (candidates.isEmpty()) return Result.NONE

        val sweeps = Array(n - 1) { k ->
            ImmutableParallelogram.fromSegmentAndPadding(
                ImmutableSegment(ImmutableVec(pts[2 * k], pts[2 * k + 1]), ImmutableVec(pts[2 * k + 2], pts[2 * k + 3])), radius,
            )
        }
        val segBounds = Array(n - 1) { k ->
            Bounds.ofPoints(pts[2 * k], pts[2 * k + 1], pts[2 * k + 2], pts[2 * k + 3]).inset(radius + 1f)
        }
        val removed = ArrayList<InkItem>()
        val added = ArrayList<InkItem>()
        val specks = ArrayList<Bounds>()
        // Opaque objects (images) hide the strokes under them: a hidden stroke isn't erased
        // where it is hidden. No such object here → nothing below changes.
        val covers = page.objects.filter { it.opaque && it.bounds.intersects(area.inset(radius + 1f)) }
        for (item in candidates) {
            // Segments that really touch this stroke's still-visible ink.
            var touching: ArrayList<Int>? = null
            for (k in 0 until n - 1) {
                if (!segBounds[k].intersects(item.bounds)) continue
                if (covers.isNotEmpty() && hiddenUnder(covers, item, pts, k)) continue
                if (!item.stroke.shape.intersects(sweeps[k], AffineTransform.IDENTITY)) continue
                if (!touchesVisibleInk(item, pts[2 * k], pts[2 * k + 1], pts[2 * k + 2], pts[2 * k + 3], radius)) continue
                (touching ?: ArrayList<Int>().also { touching = it }) += k
            }
            val segs = touching ?: continue
            removed += item
            if (mode == EraserMode.STROKE) continue

            var mask = item.eraseMask
            for (k in segs) mask = EraseMask.append(mask, pts[2 * k], pts[2 * k + 1], pts[2 * k + 2], pts[2 * k + 3], radius)
            // Mark the samples whose whole line width is now erased (only ones near these moves
            // can change, so the cost is ~ stroke length, not mask size).
            val cov = item.coverage.copyOf()
            var visible = item.visibleSamples
            val hw = item.coverRadius
            val inOnePass = radius - hw
            val reach = radius + hw
            val p = item.samples
            for (k in segs) {
                val x0 = pts[2 * k]; val y0 = pts[2 * k + 1]; val x1 = pts[2 * k + 2]; val y1 = pts[2 * k + 3]
                for (i in cov.indices) {
                    if (cov[i]) continue
                    val d = Geometry.distToSegment(p[2 * i], p[2 * i + 1], x0, y0, x1, y1)
                    if (d > reach) continue
                    if (d <= inOnePass || EraseMask.coversDisc(mask, p[2 * i], p[2 * i + 1], hw)) {
                        cov[i] = true
                        visible--
                    }
                }
            }
            // Gone apart from a couple of specks → remove the whole stroke.
            if (visible > SPECK_SAMPLES) {
                added += item.withMask(mask, cov)
            } else {
                val d = item.halfWidth * 2f + item.size + 1f
                for (i in cov.indices) if (!cov[i]) specks += Bounds(p[2 * i] - d, p[2 * i + 1] - d, p[2 * i] + d, p[2 * i + 1] + d)
            }
        }
        return if (removed.isEmpty()) Result.NONE else Result(removed, added, specks)
    }

    /** Segment [k] lies inside an opaque object drawn above [item] (its ends are, and boxes are convex). */
    private fun hiddenUnder(covers: List<com.badnotes.ink.model.PageObject>, item: InkItem, pts: FloatArray, k: Int): Boolean {
        for (o in covers) {
            if (o.z <= item.z) continue
            val b = o.bounds
            if (b.contains(pts[2 * k], pts[2 * k + 1]) && b.contains(pts[2 * k + 2], pts[2 * k + 3])) return true
        }
        return false
    }

    /** True if some not-yet-erased part of the stroke lies under this eraser movement. */
    private fun touchesVisibleInk(item: InkItem, x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): Boolean {
        val reach = radius + item.coverRadius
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
