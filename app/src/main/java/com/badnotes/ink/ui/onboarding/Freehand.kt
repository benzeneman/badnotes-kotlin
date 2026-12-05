package com.badnotes.ink.ui.onboarding

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * A port of perfect_freehand's getStroke (the package BadNotes' tour draws its ink with), with
 * pressure always given (simulatePressure off) and the default easings.
 */

internal class FPoint(val x: Float, val y: Float, val p: Float = 0.5f) {
    fun lerp(t: Float, o: FPoint) = FPoint(x + (o.x - x) * t, y + (o.y - y) * t, p + (o.p - p) * t)
    fun dist2(o: FPoint): Float { val dx = x - o.x; val dy = y - o.y; return dx * dx + dy * dy }
    fun dist(o: FPoint) = sqrt(dist2(o))
    fun unitTo(o: FPoint): FPoint {
        val dx = o.x - x; val dy = o.y - y
        if (dx == 0f && dy == 0f) return FPoint(0f, 0f)
        val d = sqrt(dx * dx + dy * dy)
        return FPoint(dx / d, dy / d)
    }
    fun dpr(o: FPoint) = x * o.x + y * o.y
    fun per() = FPoint(y, -x, p)
    fun unit(): FPoint { val l = sqrt(x * x + y * y); return if (l == 0f) FPoint(0f, 0f) else FPoint(x / l, y / l) }
    fun project(d: FPoint, k: Float) = FPoint(x + d.x * k, y + d.y * k)
    operator fun times(k: Float) = FPoint(x * k, y * k, p)
    operator fun plus(o: FPoint) = FPoint(x + o.x, y + o.y, p)
    operator fun minus(o: FPoint) = FPoint(x - o.x, y - o.y, o.p)
    operator fun unaryMinus() = FPoint(-x, -y, p)
    fun rotAround(c: FPoint, r: Float): FPoint {
        val s = sin(r); val co = cos(r)
        val px = x - c.x; val py = y - c.y
        return FPoint(px * co - py * s + c.x, px * s + py * co + c.y, p)
    }
    fun same(o: FPoint) = x == o.x && y == o.y && p == o.p
}

internal class FreehandOptions(
    val size: Float,
    val thinning: Float,
    val smoothing: Float,
    val streamline: Float,
    val taperStart: Float = 0f,
    val taperEnd: Float = 0f,
    val complete: Boolean = false,
)

private class SPoint(val point: FPoint, var vector: FPoint, val runningLength: Float) {
    val pressure get() = point.p
}

private fun strokePoints(input: List<FPoint>, o: FreehandOptions): List<SPoint> {
    if (input.isEmpty()) return emptyList()
    val t = 0.15f + (1 - o.streamline) * 0.85f
    val pts = input.toMutableList()
    if (pts.size == 2 && pts[0].same(pts[1])) pts.removeAt(1)
    if (pts.size == 2) {
        val first = pts[0]; val last = pts.removeAt(1)
        for (i in 1 until 5) pts.add(first.lerp(i / 4f, last))
    }
    if (pts.size == 1) pts.add(FPoint(pts[0].x + 1, pts[0].y + 1, pts[0].p))
    val out = mutableListOf(SPoint(pts[0], FPoint(1f, 1f), 0f))
    var reached = false
    var running = 0f
    var prev = out[0]
    val last = pts.size - 1
    for (i in pts.indices) {
        val point = if (o.complete && i == last) pts[i] else prev.point.lerp(t, pts[i])
        if (point.same(prev.point)) continue
        val d = point.dist(prev.point)
        running += d
        if (i < last && !reached) {
            if (running < o.size) continue
            reached = true
        }
        prev = SPoint(point, point.unitTo(prev.point), running)
        out.add(prev)
    }
    out[0].vector = if (out.size > 1) out[1].vector else FPoint(0f, 0f)
    return out
}

private fun radius(size: Float, thinning: Float, pressure: Float) = size * (0.5f - thinning * (0.5f - pressure))
private fun easeInOut(t: Float) = t * (2 - t)
private fun easeOutCubic(t0: Float): Float { val t = t0 - 1; return t * t * t + 1 }

/** The outline of a stroke through [input], as a polygon (x, y pairs). */
internal fun freehandOutline(input: List<FPoint>, o: FreehandOptions): FloatArray {
    val points = strokePoints(input, o)
    if (points.isEmpty() || o.size <= 0) return FloatArray(0)
    val total = points.last().runningLength
    val taperStart = o.taperStart
    val taperEnd = o.taperEnd
    val minDistance = (o.size * o.smoothing).let { it * it }
    val left = ArrayList<FPoint>()
    val right = ArrayList<FPoint>()
    var r = radius(o.size, o.thinning, points.last().pressure)
    var firstRadius: Float? = null
    var prevVector = points[0].vector
    var pl = points[0].point
    var pr = pl
    var tl: FPoint
    var tr: FPoint
    var prevSharp = false
    for (i in points.indices) {
        val point = points[i].point
        val vector = points[i].vector
        val running = points[i].runningLength
        if (i < points.size - 1 && o.complete && !prevSharp && total - running < o.size / 2) continue
        r = if (o.thinning != 0f) radius(o.size, o.thinning, points[i].pressure) else o.size / 2
        if (firstRadius == null) firstRadius = r
        val ts = if (running < taperStart) easeInOut(running / taperStart) else 1f
        val te = if (total - running < taperEnd) easeOutCubic((total - running) / taperEnd) else 1f
        r = max(0.01f, r * min(ts, te))
        val nextVector = if (i < points.size - 1) points[i + 1].vector else vector
        val nextDpr = if (i < points.size - 1) vector.dpr(nextVector) else 1f
        val prevDpr = vector.dpr(prevVector)
        val maxDpr = o.size / 128f
        val sharp = prevDpr < maxDpr && !prevSharp
        val nextSharp = nextDpr < maxDpr
        if (sharp || nextSharp) {
            val prevOffset = prevVector.per() * r
            var t = 0f
            val step = 1f / 13f
            while (t <= 1f) {
                tl = (point - prevOffset).rotAround(point, PI.toFloat() * t); left.add(tl)
                tr = (point + prevOffset).rotAround(point, -PI.toFloat() * t); right.add(tr)
                t += step
            }
            val nextOffset = nextVector.per() * r
            tl = (point + nextOffset).rotAround(point, -PI.toFloat())
            tr = (point - nextOffset).rotAround(point, PI.toFloat())
            left.add(tl); right.add(tr)
            pl = tr; pr = tl
            if (nextSharp) prevSharp = true
            continue
        }
        prevSharp = false
        if (i == points.size - 1) {
            val off = vector.per() * r
            left.add(point - off); right.add(point + off)
            continue
        }
        val off = nextVector.lerp(nextDpr, vector).per() * r
        tl = point - off
        if (i <= 1 || pl.dist2(tl) > minDistance) { left.add(tl); pl = tl }
        tr = point + off
        if (i <= 1 || pr.dist2(tr) > minDistance) { right.add(tr); pr = tr }
        prevVector = vector
    }
    val firstPoint = points[0].point
    val lastPoint = if (points.size > 1) points.last().point else firstPoint + points[0].vector
    val startCap = ArrayList<FPoint>()
    val endCap = ArrayList<FPoint>()
    if (points.size == 1) {
        if (!(taperStart > 0 || taperEnd > 0) || o.complete) {
            val start = firstPoint.project((firstPoint - lastPoint).per().unit(), -(firstRadius ?: r))
            val dot = ArrayList<FPoint>()
            var t = 1f / 13f
            while (t <= 1f) { dot.add(start.rotAround(firstPoint, PI.toFloat() * 2 * t)); t += 1f / 13f }
            return flatten(dot)
        }
    } else if (taperStart > 0) {
        // tapered start: nothing
    } else if (right.isNotEmpty()) {
        var t = 1f / 13f
        while (t <= 1f) { startCap.add(right[0].rotAround(firstPoint, PI.toFloat() * t)); t += 1f / 13f }
    }
    val direction = (-points.last().vector).per()
    if (taperEnd > 0 || (taperStart > 0 && points.size == 1)) {
        endCap.add(lastPoint)
    } else {
        val start = lastPoint.project(direction, r)
        var t = 1f / 29f
        while (t <= 1f) { endCap.add(start.rotAround(lastPoint, PI.toFloat() * 3 * t)); t += 1f / 29f }
    }
    return flatten(left + endCap + right.reversed() + startCap)
}

private fun flatten(l: List<FPoint>): FloatArray {
    val a = FloatArray(l.size * 2)
    for ((i, p) in l.withIndex()) { a[2 * i] = p.x; a[2 * i + 1] = p.y }
    return a
}
