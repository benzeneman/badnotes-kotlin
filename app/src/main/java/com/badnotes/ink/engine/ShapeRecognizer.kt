package com.badnotes.ink.engine

import com.badnotes.ink.engine.StrokeOps.Pt
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geometric shape recogniser for "draw and hold" snapping. Runs instantly and offline:
 * line, arrow, triangle, rectangle/square, other polygons, circle and ellipse.
 * Output is a densely resampled outline so it can be turned straight into an Ink stroke.
 */
object ShapeRecognizer {

    enum class Kind { LINE, ARROW, TRIANGLE, RECTANGLE, POLYGON, CIRCLE, ELLIPSE }

    class Shape(val kind: Kind, val points: List<Pt>)

    fun recognize(xs: FloatArray, ys: FloatArray, count: Int): Shape? {
        if (count < 4) return null
        val pts = ArrayList<Pt>(count)
        for (i in 0 until count) {
            if (pts.isEmpty() || hypot(xs[i] - pts.last().x, ys[i] - pts.last().y) > 0.01f) pts += Pt(xs[i], ys[i])
        }
        if (pts.size < 4) return null
        val length = pathLength(pts)
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (p in pts) { minX = min(minX, p.x); minY = min(minY, p.y); maxX = max(maxX, p.x); maxY = max(maxY, p.y) }
        val diag = hypot(maxX - minX, maxY - minY)
        if (diag < 4f || length < 6f) return null

        val first = pts.first()
        val last = pts.last()
        val endGap = hypot(last.x - first.x, last.y - first.y)

        // Straight line: the ends are almost as far apart as the path is long.
        if (endGap / length > 0.94f) return Shape(Kind.LINE, resampleLine(first, last))

        val closed = endGap < max(0.22f * diag, 6f)
        if (!closed) return recognizeArrow(pts, diag)

        // Closed: count corners of the simplified outline.
        val simplified = closePolygon(rdp(pts, 0.06f * diag))
        val corners = mergeShallowCorners(simplified, 155.0)

        val ellipse = ellipseFit(pts, minX, minY, maxX, maxY)
        if (ellipse != null && (corners.size !in 3..4 || ellipse.second < 0.09f)) {
            val (cx, cy, rx, ry) = ellipse.first
            val isCircle = abs(rx - ry) / max(rx, ry) < 0.12f
            val r = (rx + ry) / 2f
            return if (isCircle) Shape(Kind.CIRCLE, ellipsePoints(cx, cy, r, r))
            else Shape(Kind.ELLIPSE, ellipsePoints(cx, cy, rx, ry))
        }
        return when (corners.size) {
            3 -> Shape(Kind.TRIANGLE, resamplePolygon(corners))
            4 -> Shape(Kind.RECTANGLE, resamplePolygon(squareUp(corners)))
            in 5..8 -> Shape(Kind.POLYGON, resamplePolygon(corners))
            else -> null
        }
    }

    // ---- arrow: a long shaft followed by a short "V" head drawn in the same stroke ----
    private fun recognizeArrow(pts: List<Pt>, diag: Float): Shape? {
        val simp = rdp(pts, 0.06f * diag)
        if (simp.size !in 4..5) return null
        val tail = simp[0]
        val tip = simp[1]
        val shaft = hypot(tip.x - tail.x, tip.y - tail.y)
        if (shaft < 0.5f * diag) return null
        val head1 = simp[2]
        val headLen = hypot(head1.x - tip.x, head1.y - tip.y)
        if (headLen > 0.5f * shaft) return null
        // Rebuild a clean, symmetric head.
        val ang = atan2(tip.y - tail.y, tip.x - tail.x)
        val h = max(headLen, shaft * 0.12f)
        val a1 = ang + PI.toFloat() * 0.82f
        val a2 = ang - PI.toFloat() * 0.82f
        val p1 = Pt(tip.x + h * cos(a1), tip.y + h * sin(a1))
        val p2 = Pt(tip.x + h * cos(a2), tip.y + h * sin(a2))
        val out = ArrayList<Pt>()
        out += resampleLine(tail, tip)
        out += resampleLine(tip, p1).drop(1)
        out += resampleLine(p1, tip).drop(1)
        out += resampleLine(tip, p2).drop(1)
        return Shape(Kind.ARROW, out)
    }

    // ---- helpers ----

    private fun pathLength(p: List<Pt>): Float {
        var l = 0f
        for (i in 1 until p.size) l += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        return l
    }

    /** Ramer–Douglas–Peucker simplification. */
    fun rdp(p: List<Pt>, eps: Float): List<Pt> {
        if (p.size < 3) return p
        var maxD = 0f
        var idx = 0
        for (i in 1 until p.size - 1) {
            val d = Geometry.distToSegment(p[i].x, p[i].y, p[0].x, p[0].y, p.last().x, p.last().y)
            if (d > maxD) { maxD = d; idx = i }
        }
        return if (maxD > eps) {
            rdp(p.subList(0, idx + 1), eps).dropLast(1) + rdp(p.subList(idx, p.size), eps)
        } else listOf(p[0], p.last())
    }

    /** Drops the duplicated closing vertex and averages start/end into one corner. */
    private fun closePolygon(p: List<Pt>): List<Pt> {
        if (p.size < 3) return p
        val a = p.first()
        val b = p.last()
        val joined = Pt((a.x + b.x) / 2f, (a.y + b.y) / 2f)
        return listOf(joined) + p.subList(1, p.size - 1)
    }

    /** Removes vertices whose interior angle is nearly straight (> [maxDeg]). */
    private fun mergeShallowCorners(poly: List<Pt>, maxDeg: Double): List<Pt> {
        var cur = poly
        var changed = true
        while (changed && cur.size > 3) {
            changed = false
            for (i in cur.indices) {
                val a = cur[(i - 1 + cur.size) % cur.size]
                val b = cur[i]
                val c = cur[(i + 1) % cur.size]
                if (angleDeg(a, b, c) > maxDeg) {
                    cur = cur.filterIndexed { k, _ -> k != i }
                    changed = true
                    break
                }
            }
        }
        return cur
    }

    private fun angleDeg(a: Pt, b: Pt, c: Pt): Double {
        val v1x = a.x - b.x; val v1y = a.y - b.y
        val v2x = c.x - b.x; val v2y = c.y - b.y
        val d = sqrt((v1x * v1x + v1y * v1y).toDouble()) * sqrt((v2x * v2x + v2y * v2y).toDouble())
        if (d < 1e-9) return 180.0
        val cosA = ((v1x * v2x + v1y * v2y) / d).coerceIn(-1.0, 1.0)
        return acos(cosA) * 180.0 / PI
    }

    private data class Ell(val cx: Float, val cy: Float, val rx: Float, val ry: Float)

    /** Axis-aligned ellipse from the bounding box; returns it with the normalised radial error. */
    private fun ellipseFit(p: List<Pt>, minX: Float, minY: Float, maxX: Float, maxY: Float): Pair<Ell, Float>? {
        val rx = (maxX - minX) / 2f
        val ry = (maxY - minY) / 2f
        if (rx < 1f || ry < 1f) return null
        val cx = minX + rx
        val cy = minY + ry
        var sum = 0.0
        var sum2 = 0.0
        for (q in p) {
            val nx = (q.x - cx) / rx
            val ny = (q.y - cy) / ry
            val r = sqrt((nx * nx + ny * ny).toDouble())
            sum += r
            sum2 += r * r
        }
        val mean = sum / p.size
        val std = sqrt(max(0.0, sum2 / p.size - mean * mean))
        val err = (std / mean).toFloat()
        return if (err < 0.16f) Ell(cx, cy, rx, ry) to err else null
    }

    /** Snaps a near-rectangle to a clean rectangle (axis-aligned when it is nearly so). */
    private fun squareUp(c: List<Pt>): List<Pt> {
        val ang = atan2(c[1].y - c[0].y, c[1].x - c[0].x)
        val snapped = (Math.round(ang / (PI / 2)) * (PI / 2)).toFloat()
        val rot = if (abs(ang - snapped) < 0.18f) snapped else ang
        val cosR = cos(-rot); val sinR = sin(-rot)
        // rotate into the rectangle's frame, take bounds, rotate back
        val cx = c.map { it.x }.average().toFloat()
        val cy = c.map { it.y }.average().toFloat()
        var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE; var minV = Float.MAX_VALUE; var maxV = -Float.MAX_VALUE
        for (p in c) {
            val u = (p.x - cx) * cosR - (p.y - cy) * sinR
            val v = (p.x - cx) * sinR + (p.y - cy) * cosR
            minU = min(minU, u); maxU = max(maxU, u); minV = min(minV, v); maxV = max(maxV, v)
        }
        val back = { u: Float, v: Float ->
            Pt(cx + u * cos(rot) - v * sin(rot), cy + u * sin(rot) + v * cos(rot))
        }
        return listOf(back(minU, minV), back(maxU, minV), back(maxU, maxV), back(minU, maxV))
    }

    private const val STEP = 1.5f

    private fun resampleLine(a: Pt, b: Pt): List<Pt> {
        val len = hypot(b.x - a.x, b.y - a.y)
        val n = max(2, (len / STEP).toInt())
        return List(n + 1) { i -> val t = i.toFloat() / n; Pt(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t) }
    }

    private fun resamplePolygon(c: List<Pt>): List<Pt> {
        val out = ArrayList<Pt>()
        for (i in c.indices) {
            val seg = resampleLine(c[i], c[(i + 1) % c.size])
            out += if (i == 0) seg else seg.drop(1)
        }
        return out
    }

    private fun ellipsePoints(cx: Float, cy: Float, rx: Float, ry: Float): List<Pt> {
        val circumference = (PI * (3 * (rx + ry) - sqrt(((3 * rx + ry) * (rx + 3 * ry)).toDouble()))).toFloat()
        val n = max(24, (circumference / STEP).toInt())
        // Start at the top and go a little past 360° so the closing joint looks seamless.
        return List(n + 2) { i ->
            val a = -PI / 2 + 2 * PI * i / n
            Pt(cx + rx * cos(a).toFloat(), cy + ry * sin(a).toFloat())
        }
    }
}
