package com.badnotes.ink.engine

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Small pure-math helpers (unit tested). */
object Geometry {
    /** Distance from point P to segment AB. */
    fun distToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-12f) return hypot(px - ax, py - ay)
        val t = (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
        return hypot(px - (ax + t * dx), py - (ay + t * dy))
    }

    /** Shortest distance between segments PQ and AB. */
    fun segmentToSegment(
        px: Float, py: Float, qx: Float, qy: Float,
        ax: Float, ay: Float, bx: Float, by: Float,
    ): Float {
        if (segmentsCross(px, py, qx, qy, ax, ay, bx, by)) return 0f
        return min(
            min(distToSegment(px, py, ax, ay, bx, by), distToSegment(qx, qy, ax, ay, bx, by)),
            min(distToSegment(ax, ay, px, py, qx, qy), distToSegment(bx, by, px, py, qx, qy)),
        )
    }

    private fun cross(ox: Float, oy: Float, ax: Float, ay: Float, bx: Float, by: Float) =
        (ax - ox) * (by - oy) - (ay - oy) * (bx - ox)

    fun segmentsCross(
        px: Float, py: Float, qx: Float, qy: Float,
        ax: Float, ay: Float, bx: Float, by: Float,
    ): Boolean {
        val d1 = cross(ax, ay, bx, by, px, py)
        val d2 = cross(ax, ay, bx, by, qx, qy)
        val d3 = cross(px, py, qx, qy, ax, ay)
        val d4 = cross(px, py, qx, qy, bx, by)
        return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
    }

    /** Even-odd point in polygon test; polygon given as interleaved x,y. */
    fun pointInPolygon(x: Float, y: Float, poly: FloatArray, count: Int = poly.size / 2): Boolean {
        var inside = false
        var j = count - 1
        for (i in 0 until count) {
            val xi = poly[2 * i]
            val yi = poly[2 * i + 1]
            val xj = poly[2 * j]
            val yj = poly[2 * j + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi + 1e-12f) + xi) inside = !inside
            j = i
        }
        return inside
    }

    /** True when segment PQ comes within [tol] of the closed polygon's outline (or crosses it). */
    fun nearPolyline(px: Float, py: Float, qx: Float, qy: Float, poly: FloatArray, count: Int, tol: Float): Boolean {
        val l = min(px, qx) - tol; val r = max(px, qx) + tol
        val t = min(py, qy) - tol; val b = max(py, qy) + tol
        var j = count - 1
        for (i in 0 until count) {
            val ax = poly[2 * j]; val ay = poly[2 * j + 1]; val bx = poly[2 * i]; val by = poly[2 * i + 1]
            j = i
            if (max(ax, bx) < l || min(ax, bx) > r || max(ay, by) < t || min(ay, by) > b) continue
            if (segmentToSegment(px, py, qx, qy, ax, ay, bx, by) <= tol) return true
        }
        return false
    }

    fun clamp01(v: Float) = max(0f, min(1f, v))
}
