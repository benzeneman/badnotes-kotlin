package com.badnotes.ink.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A hand-drawn line turned into the shape it was meant to be: a line,
 * arrow, arc, curve, L, bracket or U, or a closed circle, oval, square,
 * rectangle, diamond, triangle, parallelogram, trapezoid, pentagon,
 * hexagon, star or heart.
 *
 * A faithful port of the Flutter app's shape_recognizer.dart: the same steps
 * and thresholds, worked in doubles as Dart does.
 */
object SmartShapes {

    /**
     * What a line turned out to be. [points] are x,y interleaved, in page
     * units. A closed shape's first point isn't repeated at the end. An arrow
     * is its shaft only, [tail, tip]. A circle also has [cx], [cy], [radius].
     */
    class Recognized(
        val name: String,
        val points: FloatArray,
        val closed: Boolean,
        val cx: Float = Float.NaN,
        val cy: Float = Float.NaN,
        val radius: Float = Float.NaN,
    )

    private val CLOSED = setOf(
        "circle", "ellipse", "square", "rectangle", "diamond", "triangle",
        "parallelogram", "trapezoid", "pentagon", "hexagon", "star", "heart",
    )

    fun recognize(xs: FloatArray, ys: FloatArray, count: Int): Recognized? {
        val n = min(count, min(xs.size, ys.size))
        if (n < 3) return null
        val shape = recognizeShape(List(n) { P(xs[it].toDouble(), ys[it].toDouble()) }) ?: return null
        val closed = shape.name in CLOSED || shape.name.startsWith("polygon")
        val pts = when {
            shape.center != null && shape.radius != null -> circlePoints(shape.center, shape.radius)
            shape.name == "arrow" -> shape.points.subList(0, 2)
            closed && shape.points.isNotEmpty() -> shape.points.subList(0, shape.points.size - 1)
            else -> shape.points
        }
        val out = FloatArray(pts.size * 2)
        for (i in pts.indices) {
            out[2 * i] = pts[i].x.toFloat()
            out[2 * i + 1] = pts[i].y.toFloat()
        }
        return Recognized(
            shape.name, out, closed,
            shape.center?.x?.toFloat() ?: Float.NaN,
            shape.center?.y?.toFloat() ?: Float.NaN,
            shape.radius?.toFloat() ?: Float.NaN,
        )
    }

    // ---- the Dart port, in doubles ----

    /** Dart's Offset. */
    internal class P(val x: Double, val y: Double) {
        operator fun plus(o: P) = P(x + o.x, y + o.y)
        operator fun minus(o: P) = P(x - o.x, y - o.y)
        operator fun times(k: Double) = P(x * k, y * k)
        operator fun div(k: Double) = P(x / k, y / k)
        val distance: Double get() = sqrt(x * x + y * y)
        val distanceSquared: Double get() = x * x + y * y
        val direction: Double get() = atan2(y, x)
        fun same(o: P) = x == o.x && y == o.y
        override fun toString() = "($x, $y)"

        companion object {
            fun fromDirection(direction: Double, distance: Double = 1.0) =
                P(distance * cos(direction), distance * sin(direction))
        }
    }

    /** Dart's RecognizedShape: a closed shape's points end with its first again. */
    internal class Shape(
        val name: String,
        val points: List<P>,
        val center: P? = null,
        val radius: Double? = null,
    )

    private class Bounds(val left: Double, val top: Double, val right: Double, val bottom: Double) {
        val longestSide: Double get() = max(abs(right - left), abs(bottom - top))
        val center: P get() = P(left + (right - left) / 2, top + (bottom - top) / 2)
    }

    private class Peak(val at: P, val turn: Double, val index: Int)

    private class Box(val center: P, val w: Double, val h: Double, val angle: Double)

    private class Ell(val center: P, val a: Double, val b: Double, val angle: Double)

    private class Arm(val x: Double, val top: Double, val a: Double, val b: Double)

    private class Fit(val center: P, val radius: Double, val error: Double)

    private class Star4(val center: P, val outer: Double, val start: Double, val error: Double)

    /** Dart's double.round(): to the nearest, halves away from zero. */
    private fun dround(x: Double): Int = if (x < 0) -floor(-x + 0.5).toInt() else floor(x + 0.5).toInt()

    internal fun recognizeShape(raw: List<P>): Shape? {
        val line = ArrayList<P>()
        for (p in raw) {
            if (p.x.isFinite() && p.y.isFinite() && (line.isEmpty() || !p.same(line[line.size - 1]))) line.add(p)
        }
        if (line.size < 3) return null

        val size = bounds(line).longestSide
        if (size == 0.0) return null
        val gap = (line[0] - line[line.size - 1]).distance
        val len = length(line)
        val turned = abs(turning(line))
        val closed = gap < 0.1 * size ||
            (gap < max(0.2 * size, 0.12 * len) && turned > 250 * PI / 180)
        if (closed) return recognizeClosed(line)
        if (gap < 0.5 * size) {
            val cornerCount = corners(line, closed = false).size - 2
            if (turned > 290 * PI / 180 || (cornerCount >= 3 && turned > 220 * PI / 180)) {
                val whole = recognizeClosed(line)
                if (whole != null) return whole
            }
        }
        if (len >= 2 * size && gap <= 0.28 * len) {
            val circle = circleFromArc(line)
            if (circle != null) return circle
            if (endsAlongLastSide(line)) {
                val whole = recognizeClosed(line)
                if (whole != null) return whole
            }
        }
        return recognizeOpen(line, gap)
    }

    private fun turning(line: List<P>): Double {
        val pts = resample(line, 64)
        var total = 0.0
        var i = 4
        while (i < pts.size - 4) {
            total += wrapAngle((pts[i + 2] - pts[i]).direction - (pts[i] - pts[i - 2]).direction)
            i += 2
        }
        return total
    }

    private fun endsAlongLastSide(line: List<P>): Boolean {
        val v = corners(line, closed = false)
        if (v.size < 4) return false
        val corner = v[v.size - 2]
        val end = v[v.size - 1]
        val start = v[0]
        val side = start - corner
        val reach = side.distance
        if (reach == 0.0) return false
        val along = end - corner
        val progress = (along.x * side.x + along.y * side.y) / reach
        val off = abs((along.x * side.y - along.y * side.x) / reach)
        return progress >= 0.12 * reach && progress < reach && off <= 0.12 * reach
    }

    private fun circleFromArc(line: List<P>): Shape? {
        val pts = resample(line, 96)
        val fit = fitCircle(pts) ?: return null
        val center = fit.center
        if (fit.error > 0.07) return null
        val angles = pts.map { atan2(it.y - center.y, it.x - center.x) }.sorted()
        var widest = 2 * PI - (angles[angles.size - 1] - angles[0])
        for (i in 1 until angles.size) widest = max(widest, angles[i] - angles[i - 1])
        if (widest > 2 * PI * 0.3) return null
        return Shape("circle", emptyList(), center, fit.radius)
    }

    private fun fitCircle(pts: List<P>): Fit? {
        val m = centroid(pts)
        var suu = 0.0; var svv = 0.0; var suv = 0.0; var suuu = 0.0; var svvv = 0.0
        var suvv = 0.0; var svuu = 0.0
        for (p in pts) {
            val u = p.x - m.x
            val v = p.y - m.y
            suu += u * u
            svv += v * v
            suv += u * v
            suuu += u * u * u
            svvv += v * v * v
            suvv += u * v * v
            svuu += v * u * u
        }
        val det = suu * svv - suv * suv
        if (abs(det) < 1e-9) return null
        val b1 = 0.5 * (suuu + suvv)
        val b2 = 0.5 * (svvv + svuu)
        val uc = (b1 * svv - b2 * suv) / det
        val vc = (suu * b2 - suv * b1) / det
        val center = P(m.x + uc, m.y + vc)
        val radius = sqrt(uc * uc + vc * vc + (suu + svv) / pts.size)
        if (!radius.isFinite() || radius <= 0) return null
        var error = 0.0
        for (p in pts) error += abs((p - center).distance - radius)
        return Fit(center, radius, error / pts.size / radius)
    }

    private fun arc(line: List<P>): Shape? {
        val pts = resample(line, 64)
        val fit = fitCircle(pts) ?: return null
        val center = fit.center
        val radius = fit.radius
        if (fit.error > 0.045) return null
        if (radius > 4 * bounds(pts).longestSide) return null
        val start = (pts[0] - center).direction
        var sweep = 0.0
        var previous = start
        for (i in 1 until pts.size) {
            val angle = (pts[i] - center).direction
            sweep += wrapAngle(angle - previous)
            previous = angle
        }
        if (abs(sweep) < 25 * PI / 180 || abs(sweep) > 320 * PI / 180) return null
        val steps = max(8, ceil(abs(sweep) / (PI / 36)).toInt())
        return Shape("arc", List(steps + 1) { i -> center + P.fromDirection(start + sweep * i / steps, radius) })
    }

    private fun ovalArc(line: List<P>): Shape? {
        val pts = resample(line, 64)
        val rect = bounds(pts)
        val size = rect.longestSide
        if (size == 0.0) return null
        var left = 0
        var right = 0
        var i = 4
        while (i < pts.size - 4) {
            val turn = wrapAngle((pts[i + 4] - pts[i]).direction - (pts[i] - pts[i - 4]).direction)
            if (turn > 0.03) left++
            if (turn < -0.03) right++
            i += 2
        }
        if (min(left, right) > 2) return null

        val c = rect.center
        val k = 1 / size
        val q = pts.map { (it - c) * k }
        val e = fitEllipse(q) ?: return null
        val center = c + e.center / k
        val a = e.a / k
        val b = e.b / k
        val angle = e.angle
        if (max(a, b) > 3 * size || min(a, b) < 0.08 * size) return null
        val cs = cos(angle)
        val sn = sin(angle)
        fun param(p: P): Double {
            val d = p - center
            val x = d.x * cs + d.y * sn
            val y = -d.x * sn + d.y * cs
            return atan2(y / b, x / a)
        }

        var error = 0.0
        for (p in pts) {
            val d = p - center
            val x = d.x * cs + d.y * sn
            val y = -d.x * sn + d.y * cs
            error += abs(sqrt(x * x / (a * a) + y * y / (b * b)) - 1)
        }
        if (error / pts.size > 0.05) return null

        val start = param(pts[0])
        var sweep = 0.0
        var previous = start
        for (j in 1 until pts.size) {
            val t = param(pts[j])
            sweep += wrapAngle(t - previous)
            previous = t
        }
        if (abs(sweep) < 40 * PI / 180 || abs(sweep) > 320 * PI / 180) return null
        val steps = max(16, ceil(abs(sweep) / (PI / 48)).toInt())
        return Shape("arc", List(steps + 1) { j ->
            val t = start + sweep * j / steps
            val x = a * cos(t)
            val y = b * sin(t)
            center + P(x * cs - y * sn, x * sn + y * cs)
        })
    }

    /** Halir and Flusser's direct least squares ellipse fit. */
    private fun fitEllipse(p: List<P>): Ell? {
        val s1 = Array(3) { DoubleArray(3) }
        val s2 = Array(3) { DoubleArray(3) }
        val s3 = Array(3) { DoubleArray(3) }
        for (o in p) {
            val d1 = doubleArrayOf(o.x * o.x, o.x * o.y, o.y * o.y)
            val d2 = doubleArrayOf(o.x, o.y, 1.0)
            for (i in 0 until 3) {
                for (j in 0 until 3) {
                    s1[i][j] += d1[i] * d1[j]
                    s2[i][j] += d1[i] * d2[j]
                    s3[i][j] += d2[i] * d2[j]
                }
            }
        }
        val s3i = inverse3(s3) ?: return null
        // T = -S3⁻¹ S2ᵀ, M = S1 + S2 T
        val t = Array(3) { i ->
            DoubleArray(3) { j ->
                var sum = 0.0
                for (k in 0 until 3) sum -= s3i[i][k] * s2[j][k]
                sum
            }
        }
        val m = Array(3) { i ->
            DoubleArray(3) { j ->
                var sum = s1[i][j]
                for (k in 0 until 3) sum += s2[i][k] * t[k][j]
                sum
            }
        }
        // C1⁻¹ M
        val n = arrayOf(
            doubleArrayOf(m[2][0] / 2, m[2][1] / 2, m[2][2] / 2),
            doubleArrayOf(-m[1][0], -m[1][1], -m[1][2]),
            doubleArrayOf(m[0][0] / 2, m[0][1] / 2, m[0][2] / 2),
        )
        for (value in eigenvalues3(n)) {
            val v = nullVector3(Array(3) { i -> DoubleArray(3) { j -> n[i][j] - (if (i == j) value else 0.0) } })
                ?: continue
            if (4 * v[0] * v[2] - v[1] * v[1] <= 0) continue
            val rest = DoubleArray(3) { i -> t[i][0] * v[0] + t[i][1] * v[1] + t[i][2] * v[2] }
            val e = ellipseOfConic(v[0], v[1], v[2], rest[0], rest[1], rest[2])
            if (e != null) return e
        }
        return null
    }

    /** Center, half axes and angle of the ellipse ax² + bxy + cy² + dx + ey + f = 0. */
    private fun ellipseOfConic(a: Double, b: Double, c: Double, d: Double, e: Double, f: Double): Ell? {
        val den = b * b - 4 * a * c
        if (den >= 0) return null
        val x0 = (2 * c * d - b * e) / den
        val y0 = (2 * a * e - b * d) / den
        val angle = 0.5 * atan2(-b, c - a)
        val cs = cos(angle)
        val sn = sin(angle)
        val a2 = a * cs * cs + b * cs * sn + c * sn * sn
        val c2 = a * sn * sn - b * cs * sn + c * cs * cs
        val f2 = a * x0 * x0 + b * x0 * y0 + c * y0 * y0 + d * x0 + e * y0 + f
        if (a2 == 0.0 || c2 == 0.0) return null
        val ax = -f2 / a2
        val ay = -f2 / c2
        if (ax <= 0 || ay <= 0) return null
        return Ell(P(x0, y0), sqrt(ax), sqrt(ay), angle)
    }

    private fun inverse3(m: Array<DoubleArray>): Array<DoubleArray>? {
        val a = m[0][0]; val b = m[0][1]; val c = m[0][2]
        val d = m[1][0]; val e = m[1][1]; val f = m[1][2]
        val g = m[2][0]; val h = m[2][1]; val i = m[2][2]
        val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
        if (abs(det) < 1e-12) return null
        return arrayOf(
            doubleArrayOf((e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det),
            doubleArrayOf((f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det),
            doubleArrayOf((d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det),
        )
    }

    /** The real eigenvalues of a 3 by 3 matrix, from its characteristic cubic. */
    private fun eigenvalues3(m: Array<DoubleArray>): List<Double> {
        val tr = m[0][0] + m[1][1] + m[2][2]
        val minors = m[0][0] * m[1][1] - m[0][1] * m[1][0] +
            m[0][0] * m[2][2] - m[0][2] * m[2][0] +
            m[1][1] * m[2][2] - m[1][2] * m[2][1]
        val det = m[0][0] * (m[1][1] * m[2][2] - m[1][2] * m[2][1]) -
            m[0][1] * (m[1][0] * m[2][2] - m[1][2] * m[2][0]) +
            m[0][2] * (m[1][0] * m[2][1] - m[1][1] * m[2][0])
        // λ³ - tr λ² + minors λ - det = 0, as t³ + pt + q with λ = t + tr/3
        val p = minors - tr * tr / 3
        val q = -2 * tr * tr * tr / 27 + tr * minors / 3 - det
        val shift = tr / 3
        val disc = q * q / 4 + p * p * p / 27
        if (disc > 1e-18) {
            val u = cbrt(-q / 2 + sqrt(disc))
            val v = cbrt(-q / 2 - sqrt(disc))
            return listOf(u + v + shift)
        }
        if (abs(p) < 1e-18) return listOf(shift)
        val r = sqrt(-p / 3)
        val phi = acos((3 * q / (2 * p) * sqrt(-3 / p)).coerceIn(-1.0, 1.0)) / 3
        return List(3) { k -> 2 * r * cos(phi - 2 * PI * k / 3) + shift }
    }

    // pow(x, 1/3) as the Dart has it, not Math.cbrt
    private fun cbrt(x: Double): Double = if (x < 0) -(-x).pow(1.0 / 3) else x.pow(1.0 / 3)

    private fun nullVector3(m: Array<DoubleArray>): DoubleArray? {
        fun cross(u: DoubleArray, v: DoubleArray) = doubleArrayOf(
            u[1] * v[2] - u[2] * v[1],
            u[2] * v[0] - u[0] * v[2],
            u[0] * v[1] - u[1] * v[0],
        )
        var best: DoubleArray? = null
        var bestNorm = 0.0
        for ((i, j) in listOf(0 to 1, 0 to 2, 1 to 2)) {
            val v = cross(m[i], m[j])
            val norm = v[0] * v[0] + v[1] * v[1] + v[2] * v[2]
            if (norm > bestNorm) {
                bestNorm = norm
                best = v
            }
        }
        return if (bestNorm > 1e-24) best else null
    }

    private fun recognizeOpen(line: List<P>, gap: Double): Shape? {
        val first = line[0]
        val last = line[line.size - 1]
        var bend = distanceToSegment(line[0], first, last)
        for (p in line) bend = max(bend, distanceToSegment(p, first, last))
        if (bend < 0.08 * gap) return straightLine(line)

        val v = corners(line, closed = false)
        if (v.size in 4..6) {
            val arrowShape = arrow(v)
            if (arrowShape != null) return arrowShape
        }
        val squared = squareCornered(line, mergeRoundCorners(v))
        if (squared != null) return squared
        val u = uShape(line)
        if (u != null) return u
        val arcShape = arc(line) ?: ovalArc(line)
        if (arcShape != null) return arcShape
        if (v.size == 2) return straightLine(line)
        val curve = smoothCurve(line, v)
        if (curve != null) return curve
        if (v.size > 8) return null // handwriting: leave it as ink

        val snapped = arrayListOf(v[0])
        for (i in 1 until v.size) snapped.add(snapToAxis(snapped[snapped.size - 1], v[i]))
        return Shape("polyline", snapped)
    }

    private fun mergeRoundCorners(v: List<P>): List<P> {
        val out = ArrayList(v)
        var changed = true
        while (changed && out.size >= 4) {
            changed = false
            var i = 1
            while (i + 2 < out.size) {
                val short = (out[i + 1] - out[i]).distance
                val before = (out[i] - out[i - 1]).distance
                val after = (out[i + 2] - out[i + 1]).distance
                if (short > 0.3 * min(before, after)) { i++; continue }
                val meet = lineIntersection(out[i - 1], out[i], out[i + 1], out[i + 2])
                if (meet == null || (meet - out[i]).distance > 2 * short + 1) { i++; continue }
                out[i] = meet
                out.removeAt(i + 1)
                changed = true
                break
            }
        }
        return out
    }

    private fun lineIntersection(a: P, b: P, c: P, d: P): P? {
        val r = b - a
        val s = d - c
        val den = r.x * s.y - r.y * s.x
        if (abs(den) < 1e-9) return null
        val t = ((c.x - a.x) * s.y - (c.y - a.y) * s.x) / den
        return a + r * t
    }

    private fun squareCornered(line: List<P>, v: List<P>): Shape? {
        if (v.size != 3 && v.size != 4) return null
        val tolerance = 25 * PI / 180
        val turns = ArrayList<Double>()
        for (i in 1 until v.size - 1) {
            val turn = wrapAngle((v[i + 1] - v[i]).direction - (v[i] - v[i - 1]).direction)
            if (abs(abs(turn) - PI / 2) > tolerance) return null
            turns.add(turn)
        }
        if (turns.size == 2 && sign(turns[0]) != sign(turns[1])) return null
        val size = bounds(line).longestSide
        for (p in resample(line, 48)) {
            var nearest = Double.POSITIVE_INFINITY
            for (i in 0 until v.size - 1) nearest = min(nearest, distanceToSegment(p, v[i], v[i + 1]))
            if (nearest > 0.07 * size) return null
        }
        if (v.size == 3) {
            val turn = sign(turns[0]) * PI / 2
            val corner = v[1]
            val first = snapAngle((v[0] - corner).direction)
            return Shape("polyline", listOf(
                corner + P.fromDirection(first, (v[0] - corner).distance),
                corner,
                corner + P.fromDirection(first + PI + turn, (v[2] - corner).distance),
            ))
        }
        val base = snapAngle((v[2] - v[1]).direction)
        val baseLength = (v[2] - v[1]).distance
        val start = v[1]
        val end = start + P.fromDirection(base, baseLength)
        var arm1 = (v[0] - v[1]).distance
        var arm2 = (v[3] - v[2]).distance
        if (min(arm1, arm2) > 0.8 * max(arm1, arm2)) {
            val mean = (arm1 + arm2) / 2
            arm1 = mean
            arm2 = mean
        }
        val drawn = (v[0] - v[1]) + (v[3] - v[2])
        val side = P.fromDirection(base + PI / 2)
        val out = base + (if (side.x * drawn.x + side.y * drawn.y >= 0) PI / 2 else -PI / 2)
        return Shape("bracket", listOf(
            start + P.fromDirection(out, arm1),
            start,
            end,
            end + P.fromDirection(out, arm2),
        ))
    }

    private fun uShape(line: List<P>): Shape? {
        val turned = abs(turning(line)) * 180 / PI
        if (turned < 140 || turned > 220) return null
        val pts = resample(line, 96)
        val size = bounds(pts).longestSide
        val mid = centroid(pts)
        var opens = ((pts[0] + pts[pts.size - 1]) / 2.0 - mid).direction
        val quarter = dround(opens / (PI / 2)) * (PI / 2)
        if (abs(opens - quarter) < 12 * PI / 180) opens = quarter
        val up = P.fromDirection(opens)
        val across = P.fromDirection(opens + PI / 2)
        fun along(p: P, d: P) = (p - mid).x * d.x + (p - mid).y * d.y
        val midX = (along(pts[0], across) + along(pts[pts.size - 1], across)) / 2
        var bottom = -1
        for (i in pts.indices) {
            if (along(pts[i], up) > 0) continue
            if (bottom < 0 || abs(along(pts[i], across) - midX) < abs(along(pts[bottom], across) - midX)) {
                bottom = i
            }
        }
        if (bottom < 8 || bottom > pts.size - 9) return null
        val origin = pts[bottom]
        val ys = DoubleArray(pts.size) { (pts[it] - origin).x * up.x + (pts[it] - origin).y * up.y }
        val xs = DoubleArray(pts.size) { (pts[it] - origin).x * across.x + (pts[it] - origin).y * across.y }

        fun arm(indices: IntRange, top: Double): Arm? {
            val xsArm = ArrayList<Double>()
            val ysArm = ArrayList<Double>()
            for (i in indices) {
                if (ys[i] >= 0.45 * top) {
                    xsArm.add(xs[i])
                    ysArm.add(ys[i])
                }
            }
            if (xsArm.size < 5) return null
            // x = a + b y, by least squares
            val n = xsArm.size
            var sy = 0.0
            for (y in ysArm) sy += y
            var sx = 0.0
            for (x in xsArm) sx += x
            val my = sy / n
            val mx = sx / n
            var syy = 0.0
            var sxy = 0.0
            for (i in 0 until n) {
                syy += (ysArm[i] - my) * (ysArm[i] - my)
                sxy += (ysArm[i] - my) * (xsArm[i] - mx)
            }
            if (syy == 0.0) return null
            val b = sxy / syy
            if (abs(b) > tan(20 * PI / 180)) return null
            for (i in 0 until n) {
                val off = xsArm[i] - (mx + b * (ysArm[i] - my))
                if (abs(off) > 0.022 * size + 1.5) return null
            }
            return Arm(mx, top, mx - b * my, b)
        }

        val hook = 3
        val topA = ys[hook]
        val topB = ys[ys.size - 1 - hook]
        val height = max(topA, topB)
        if (min(topA, topB) < 0.35 * height) return null
        val armA = arm(hook until bottom, topA)
        val armB = arm(bottom until pts.size - hook, topB)
        if (armA == null || armB == null) return null
        val width = abs(armB.x - armA.x)
        if (width < 0.2 * size) return null
        val toB = sign(armB.x - armA.x)
        val middle = ArrayList<Double>()
        for (i in pts.indices) {
            if (abs(xs[i] - (armA.x + armB.x) / 2) < 0.2 * width) middle.add(ys[i])
        }
        middle.sort()
        if (middle.isEmpty()) return null
        val base = middle[middle.size / 2]

        var heightA = topA - base
        var heightB = topB - base
        if (min(heightA, heightB) > 0.85 * max(heightA, heightB)) {
            val mean = (heightA + heightB) / 2
            heightA = mean
            heightB = mean
        }
        fun at(x: Double, y: Double) = origin + up * (y + base) + across * x
        fun ideal(radius: Double): List<P> {
            if (radius < 0.15 * width) {
                return listOf(at(armA.x, heightA), at(armA.x, 0.0), at(armB.x, 0.0), at(armB.x, heightB))
            }
            val out = ArrayList<P>()
            out.add(at(armA.x, heightA))
            // round the corner at A, then at B, a point every 7.5°
            for (i in 0..12) {
                out.add(at(
                    armA.x + toB * radius * (1 - cos(i / 12.0 * (PI / 2))),
                    radius * (1 - sin(i / 12.0 * (PI / 2))),
                ))
            }
            for (i in 0..12) {
                out.add(at(
                    armB.x - toB * radius * (1 - sin(i / 12.0 * (PI / 2))),
                    radius * (1 - cos(i / 12.0 * (PI / 2))),
                ))
            }
            out.add(at(armB.x, heightB))
            return out
        }

        // how far the line is from [shape]: on average, and at most
        fun error(shape: List<P>): Pair<Double, Double> {
            var total = 0.0
            var worst = 0.0
            for (p in pts) {
                var nearest = Double.POSITIVE_INFINITY
                for (i in 0 until shape.size - 1) nearest = min(nearest, distanceToSegment(p, shape[i], shape[i + 1]))
                total += nearest
                worst = max(worst, nearest)
            }
            return Pair(total / pts.size, worst)
        }

        var radius = 0.0
        var best = Double.POSITIVE_INFINITY
        for (k in 0..12) {
            val r = width / 2 * k / 12
            val mean = error(ideal(r)).first
            if (mean < best) {
                best = mean
                radius = r
            }
        }
        if (radius > 0.42 * width) radius = width / 2
        // straight arms, not a round bottom with a little more drawn on: an arc
        if (min(heightA, heightB) - radius < 0.3 * max(heightA, heightB)) return null
        val shape = ideal(radius)
        val (mean, worst) = error(shape)
        if (worst > 0.18 * size || mean > 0.04 * size) return null
        return Shape(if (radius < 0.15 * width) "bracket" else "u", shape)
    }

    private fun snapAngle(angle: Double): Double {
        val quarter = dround(angle / (PI / 2)) * (PI / 2)
        return if (abs(angle - quarter) < 10 * PI / 180) quarter else angle
    }

    private fun smoothCurve(line: List<P>, v: List<P>): Shape? {
        if (v.size < 3 || v.size > 12) return null
        val pts = resample(line, 64)
        val reach = 3
        for (c in 1 until v.size - 1) {
            val corner = (v[c + 1] - v[c]).direction - (v[c] - v[c - 1]).direction
            val bend = abs(wrapAngle(corner))
            if (bend < 20 * PI / 180) continue
            var at = 0
            for (i in 1 until pts.size) {
                if ((pts[i] - v[c]).distance < (pts[at] - v[c]).distance) at = i
            }
            var sharpest = 0.0
            for (i in max(reach, at - 2)..min(pts.size - 1 - reach, at + 2)) {
                val turn = abs(wrapAngle((pts[i + reach] - pts[i]).direction - (pts[i] - pts[i - reach]).direction))
                sharpest = max(sharpest, turn)
            }
            if (sharpest > 0.8 * bend) return null
        }
        var smooth = pts
        for (pass in 0 until 3) {
            val s = smooth
            val next = ArrayList<P>(s.size)
            next.add(s[0])
            for (i in 1 until s.size - 1) next.add((s[i - 1] + s[i] * 2.0 + s[i + 1]) / 4.0)
            next.add(s[s.size - 1])
            smooth = next
        }
        return Shape("curve", smooth)
    }

    private fun straightLine(line: List<P>) =
        Shape("line", listOf(line[0], snapToAxis(line[0], line[line.size - 1])))

    private fun arrow(v: List<P>): Shape? {
        val shaft = (v[1] - v[0]).distance
        val barb1 = (v[2] - v[1]).distance
        val barb2 = (v[3] - v[2]).distance
        if (shaft <= 2 * max(barb1, barb2)) return null
        if (v.drop(3).none { (it - v[1]).distance < 0.3 * shaft }) return null

        val start = v[0]
        val tip = snapToAxis(start, v[1])
        val direction = (start - tip).direction
        val head = min(barb1, 0.5 * shaft)
        val spread = 28 * PI / 180
        return Shape("arrow", listOf(
            start,
            tip,
            tip + P.fromDirection(direction + spread, head),
            tip,
            tip + P.fromDirection(direction - spread, head),
        ))
    }

    private fun recognizeClosed(line: List<P>): Shape? {
        val outline = resample(line + line[0], 96)
        val ellipse = Ellipse.fit(outline)
        val meanRadius = (ellipse.a + ellipse.b) / 2
        if (meanRadius <= 0) return null
        val v = corners(line, closed = true)
        val loop = loopOf(line)
        val byTurns = starByTurns(loop) ?: heartByTurns(loop)
        if (byTurns != null) return byTurns

        val candidates = ArrayList<Pair<Shape, Double>>()
        fun consider(shape: Shape?) {
            if (shape == null) return
            // A square stood on its corner is a diamond.
            if (shape.name == "square") {
                val edge = shape.points[1] - shape.points[0]
                val tilt = abs(wrapAngle(edge.direction * 4)) / 4
                if (tilt > 30 * PI / 180) return
            }
            val corners = if (shape.points.isEmpty()) circlePoints(shape.center!!, shape.radius!!)
            else shape.points.subList(0, shape.points.size - 1)
            candidates.add(Pair(shape, polygonError(outline, corners) / meanRadius))
        }

        consider(ellipse.toShape())
        for (box in listOf(box(outline, 0.0), box(outline, ellipse.angle))) {
            consider(boxShape(box))
            consider(diamond(box))
        }
        if (v.size == 3) {
            consider(closedPolygon(v))
        } else if (v.size == 4) {
            consider(rectangle(v))
            consider(slantedQuad(v))
        }
        val tri = triangle(outline)
        if (tri != null) consider(tri)
        val peaks = turnPeaks(loop, 35 * PI / 180).map { it.at }
        val regular = regularPolygon(v) ?: regularPolygon(peaks) ?: starOutline(v)
        consider(regular)

        candidates.sortBy { it.second } // stable, as Dart's insertion sort is for so few
        val best = candidates[0]
        val round = candidates.first { it.first.name == "circle" || it.first.name == "ellipse" }
        if (v.size > 6 && round.second < best.second * 1.6 && best.first !== regular) return round.first
        return best.first
    }

    private fun loopOf(line: List<P>): List<P> {
        var end = line.size - 1
        var nearest = Double.POSITIVE_INFINITY
        for (i in floor(line.size * 0.7).toInt() until line.size) {
            val d = (line[i] - line[0]).distanceSquared
            if (d < nearest) {
                nearest = d
                end = i
            }
        }
        val trimmed = line.subList(0, end + 1)
        val points = ArrayList(resample(trimmed + trimmed[0], 120))
        while (points.size > 3 && (points[points.size - 1] - points[0]).distance < 1e-6) {
            points.removeAt(points.size - 1)
        }
        return points
    }

    private fun turns(loop: List<P>): DoubleArray {
        val w = 3
        val n = loop.size
        return DoubleArray(n) { i ->
            wrapAngle((loop[(i + w).mod(n)] - loop[i]).direction - (loop[i] - loop[(i - w + n).mod(n)]).direction)
        }
    }

    private fun turnPeaks(loop: List<P>, least: Double): List<Peak> {
        val ts = turns(loop)
        val n = loop.size
        val apart = 4
        val peaks = ArrayList<Peak>()
        for (i in 0 until n) {
            val t = abs(ts[i])
            if (t < least) continue
            var sharpest = true
            var j = 1
            while (j <= apart && sharpest) {
                val before = abs(ts[(i - j + n).mod(n)])
                val after = abs(ts[(i + j).mod(n)])
                // ties go to the first of them
                if (before >= t || after > t) sharpest = false
                j++
            }
            if (sharpest) peaks.add(Peak(loop[i], ts[i], i))
        }
        return peaks
    }

    private fun withoutJoin(peaks: List<Peak>, wanted: Int, length: Int): List<Peak> {
        if (peaks.size != wanted + 1) return peaks
        val near = 4
        val join = peaks.filter { it.index <= near || it.index >= length - near }
        if (join.size != 1) return peaks
        return peaks.filter { it !== join[0] }
    }

    private fun starOfFourTips(loop: List<P>, tips: List<Peak>): Shape? {
        val way = sign(tips[0].turn)
        if (tips.any { sign(it.turn) != way && abs(it.turn) < 150 * PI / 180 }) return null
        val mid = centroid(loop)
        val size = bounds(loop).longestSide
        val step = 2 * PI / 5
        var best: Star4? = null
        for (gx in -4..4) {
            for (gy in -4..4) {
                val center = mid + P(gx.toDouble(), gy.toDouble()) * (size * 0.025)
                val radii = tips.map { (it.at - center).distance }
                val outer = radii.reduce { a, b -> a + b } / 4
                if (outer <= 0) continue
                val angles = tips.map { (it.at - center).direction }
                var sx = 0.0
                var sy = 0.0
                for (a in angles) {
                    sx += cos(a * 5)
                    sy += sin(a * 5)
                }
                val start = upright(listOf(atan2(sy, sx) / 5), 5)
                var error = 0.0
                val slots = HashSet<Int>()
                for (i in 0 until 4) {
                    val k = dround((angles[i] - start) / step).mod(5)
                    slots.add(k)
                    error += abs(wrapAngle(angles[i] - start - k * step)) + abs(radii[i] - outer) / outer
                }
                if (slots.size != 4) continue
                val b = best
                if (b == null || error < b.error) best = Star4(center, outer, start, error)
            }
        }
        val found = best ?: return null
        if (found.error > 4 * 0.3) return null
        val corners = List(5) { i -> found.center + P.fromDirection(found.start + i * 2 * step, found.outer) }
        return Shape("star", corners + corners[0])
    }

    private fun starByTurns(loop: List<P>): Shape? {
        if (loop.size < 30) return null
        val peaks = turnPeaks(loop, 35 * PI / 180)
        val tips = withoutJoin(peaks.filter { abs(it.turn) > 95 * PI / 180 }, 5, loop.size)
        if (tips.size == 4) return starOfFourTips(loop, tips)
        if (tips.size != 5) return null
        // the way the line goes round, from the least sharp tip (ties: the later)
        val way = sign(tips.reduce { a, b -> if (abs(a.turn) < abs(b.turn)) a else b }.turn)
        if (tips.any { sign(it.turn) != way && abs(it.turn) < 150 * PI / 180 }) return null
        val center = centroid(tips.map { it.at })
        val radii = tips.map { (it.at - center).distance }
        val outer = radii.reduce { a, b -> a + b } / 5
        if (outer <= 0 || radii.any { abs(it - outer) > 0.4 * outer }) return null
        val angles = tips.map { (it.at - center).direction }.sorted()
        for (i in 0 until 5) {
            val gap = if (i < 4) angles[i + 1] - angles[i] else angles[0] + 2 * PI - angles[4]
            if (abs(gap - 2 * PI / 5) > 28 * PI / 180) return null
        }
        val step = 2 * PI / 5
        val start = upright(List(5) { i -> angles[i] - i * step }, 5)
        val inward = peaks.filter { sign(it.turn) != way && !tips.contains(it) }.map { (it.at - center).distance }
        if (inward.size >= 3) {
            // round the outline: tips and the corners in between
            val inner = inward.reduce { a, b -> a + b } / inward.size
            if (inner > 0.75 * outer) return null
            val corners = List(10) { i ->
                center + P.fromDirection(start + i * step / 2, if (i % 2 == 0) outer else inner)
            }
            return Shape("star", corners + corners[0])
        }
        // through the tips, every other one
        val corners = List(5) { i -> center + P.fromDirection(start + i * 2 * step, outer) }
        return Shape("star", corners + corners[0])
    }

    private fun heartByTurns(loop: List<P>): Shape? {
        if (loop.size < 30) return null
        val ts = turns(loop)
        var total = ts[0]
        for (i in 1 until ts.size) total += ts[i]
        if (abs(total) < PI) return null // crosses itself
        val way = sign(total)
        val sharp = withoutJoin(turnPeaks(loop, 55 * PI / 180), 2, loop.size)
        if (sharp.size != 2) return null
        val middle = centroid(loop)
        val dipFirst = (sharp[0].at - middle).distance < (sharp[1].at - middle).distance
        val dipPeak = if (dipFirst) sharp[0] else sharp[1]
        val tipPeak = if (dipFirst) sharp[1] else sharp[0]
        fun against(turn: Double) = sign(turn) != way || abs(turn) > 150 * PI / 180
        fun along(turn: Double) = sign(turn) == way || abs(turn) > 150 * PI / 180
        if (!against(dipPeak.turn) || !along(tipPeak.turn)) return null
        val dip = dipPeak.at
        val tip = tipPeak.at
        val length = (tip - dip).distance
        if (length <= 0) return null
        val down = (tip - dip) / length
        val across = P(-down.y, down.x)
        var top = 0.0
        var left = 0.0
        var right = 0.0
        for (p in loop) {
            val d = p - dip
            top = min(top, d.x * down.x + d.y * down.y)
            val side = d.x * across.x + d.y * across.y
            left = min(left, side)
            right = max(right, side)
        }
        val width = right - left
        if (min(-left, right) < 0.25 * width) return null
        if (width < 0.5 * length || width > 2.2 * length) return null
        if (-top > 0.8 * length) return null
        // the usual heart curve: its dip at y 5 and point at y -17, 16 either side
        val centre = (left + right) / 2
        val heart = List(65) { i ->
            val t = i / 64.0 * 2 * PI
            val x = 16 * sin(t).pow(3)
            val y = 13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)
            val along = (5 - y) / 22 * length
            val side = centre + x / 16 * width / 2
            dip + down * along + across * side
        }
        return Shape("heart", heart)
    }

    private fun regularPolygon(v: List<P>): Shape? {
        val k = v.size
        if (k != 5 && k != 6) return null
        val center = centroid(v)
        val radii = v.map { (it - center).distance }
        val radius = radii.reduce { a, b -> a + b } / k
        if (radius <= 0 || radii.any { abs(it - radius) > 0.22 * radius }) return null
        val angles = v.map { (it - center).direction }
        val steps = List(k) { i -> wrapAngle(angles[(i + 1) % k] - angles[i]) }
        val meanStep = steps.reduce { a, b -> a + b } / k
        val isStar = k == 5 && abs(meanStep) > 1.8
        val step = sign(meanStep) * (if (isStar) 2 else 1) * 2 * PI / k
        if (steps.any { abs(wrapAngle(it - step)) > 0.35 * abs(step) }) return null
        val start = upright(List(k) { i -> angles[i] - i * step }, k)
        val corners = List(k) { i -> center + P.fromDirection(start + i * step, radius) }
        return Shape(if (isStar) "star" else if (k == 5) "pentagon" else "hexagon", corners + corners[0])
    }

    private fun starOutline(v: List<P>): Shape? {
        if (v.size != 10) return null
        val center = centroid(v)
        val radii = v.map { (it - center).distance }
        val a = (radii[0] + radii[2] + radii[4] + radii[6] + radii[8]) / 5
        val b = (radii[1] + radii[3] + radii[5] + radii[7] + radii[9]) / 5
        val outer = max(a, b)
        val inner = min(a, b)
        if (inner > 0.75 * outer || inner < 0.15 * outer) return null
        val outerFirst = a > b
        val angles = v.map { (it - center).direction }
        var stepSum = wrapAngle(angles[1] - angles[0])
        for (i in 1 until 10) stepSum += wrapAngle(angles[(i + 1) % 10] - angles[i])
        val meanStep = stepSum / 10
        val step = sign(meanStep) * PI / 5
        val tips = ArrayList<Double>()
        var i = if (outerFirst) 0 else 1
        while (i < 10) {
            tips.add(angles[i] - i * step)
            i += 2
        }
        val start = upright(tips, 5) - (if (outerFirst) 0.0 else step)
        val corners = List(10) { j ->
            center + P.fromDirection(start + j * step, if ((j % 2 == 0) == outerFirst) outer else inner)
        }
        return Shape("star", corners + corners[0])
    }

    private fun upright(starts: List<Double>, corners: Int): Double {
        var sumX = 0.0
        var sumY = 0.0
        for (a in starts) {
            sumX += cos(a)
            sumY += sin(a)
        }
        val angle = atan2(sumY, sumX)
        val period = 2 * PI / corners
        for (target in doubleArrayOf(-PI / 2, -PI / 2 + period / 2)) {
            val off = wrapAngle((angle - target) * corners) / corners
            if (abs(off) < 15 * PI / 180) return angle - off
        }
        return angle
    }

    private fun circlePoints(center: P, radius: Double): List<P> =
        List(48) { i -> center + P.fromDirection(i / 48.0 * 2 * PI, radius) }

    private fun box(points: List<P>, angle: Double): Box {
        var tilt = wrapAngle(angle * 4) / 4
        if (abs(tilt) < 10 * PI / 180) tilt = 0.0
        val c = cos(tilt)
        val s = sin(tilt)
        var minU = Double.POSITIVE_INFINITY
        var maxU = Double.NEGATIVE_INFINITY
        var minV = Double.POSITIVE_INFINITY
        var maxV = Double.NEGATIVE_INFINITY
        for (p in points) {
            val u = p.x * c + p.y * s
            val w = -p.x * s + p.y * c
            minU = min(minU, u)
            maxU = max(maxU, u)
            minV = min(minV, w)
            maxV = max(maxV, w)
        }
        val cu = (minU + maxU) / 2
        val cv = (minV + maxV) / 2
        return Box(P(cu * c - cv * s, cu * s + cv * c), (maxU - minU) / 2, (maxV - minV) / 2, tilt)
    }

    private fun boxShape(box: Box): Shape {
        var w = box.w
        var h = box.h
        val isSquare = min(w, h) / max(w, h) > 0.88
        if (isSquare) {
            val mean = (w + h) / 2
            w = mean
            h = mean
        }
        val u = P.fromDirection(box.angle, w)
        val v = P.fromDirection(box.angle + PI / 2, h)
        val c = box.center
        val corners = listOf(c - u - v, c + u - v, c + u + v, c - u + v)
        return Shape(if (isSquare) "square" else "rectangle", corners + corners[0])
    }

    private fun diamond(box: Box): Shape {
        val u = P.fromDirection(box.angle, box.w)
        val v = P.fromDirection(box.angle + PI / 2, box.h)
        val c = box.center
        val corners = listOf(c - v, c + u, c + v, c - u)
        return Shape("diamond", corners + corners[0])
    }

    private fun triangle(outline: List<P>): Shape? {
        if (outline.size < 6) return null
        var a = outline[0]
        var b = outline[0]
        var widest = 0.0
        for (p in outline) {
            for (q in outline) {
                val d = (p - q).distanceSquared
                if (d > widest) {
                    widest = d
                    a = p
                    b = q
                }
            }
        }
        var c = outline[0]
        var furthest = 0.0
        for (p in outline) {
            val d = distanceToSegment(p, a, b)
            if (d > furthest) {
                furthest = d
                c = p
            }
        }
        if (furthest < sqrt(widest) * 0.25) return null
        return Shape("triangle", listOf(a, b, c, a))
    }

    private fun closedPolygon(v: List<P>) = Shape(polygonName(v.size), v + v[0])

    private fun polygonName(corners: Int) = if (corners == 3) "triangle" else "polygon$corners"

    private fun slantedQuad(v: List<P>): Shape? {
        if (v.size != 4) return null
        val sides = List(4) { i -> (v[(i + 1) % 4] - v[i]).distance }
        if (sides.reduce { a, b -> min(a, b) } > 0.8 * sides.reduce { a, b -> max(a, b) }) {
            val d1 = v[2] - v[0]
            val d2 = v[3] - v[1]
            fun offAxis(d: P) = abs(wrapAngle(d.direction * 2)) / 2
            fun fromAxis(d: P) = min(offAxis(d), PI / 2 - offAxis(d))
            if (fromAxis(d1) < 15 * PI / 180 && fromAxis(d2) < 15 * PI / 180) return null
        }
        val square = 18 * PI / 180
        val parallel = 10 * PI / 180
        var allSquare = true
        for (i in 0 until 4) {
            val turn = abs(turnAngle(v[i], v[(i + 1) % 4], v[(i + 2) % 4]))
            if (abs(turn - PI / 2) > square) allSquare = false
        }
        if (allSquare) return null
        fun isParallel(a: P, b: P) = abs(wrapAngle((a.direction - b.direction) * 2)) / 2 < parallel
        val first = isParallel(v[1] - v[0], v[3] - v[2])
        val second = isParallel(v[2] - v[1], v[0] - v[3])
        if (first && second) {
            val center = centroid(v)
            val side1 = ((v[1] - v[0]) + (v[2] - v[3])) / 2.0
            val side2 = ((v[3] - v[0]) + (v[2] - v[1])) / 2.0
            val a = center - (side1 + side2) / 2.0
            return Shape("parallelogram", listOf(a, a + side1, a + side1 + side2, a + side2, a))
        }
        if (!first && !second) return null
        val p0 = if (first) v[0] else v[1]
        val p1 = if (first) v[1] else v[2]
        val q0 = if (first) v[2] else v[3]
        val q1 = if (first) v[3] else v[0]
        val along = (p1 - p0) - (q1 - q0) // q runs the other way
        var direction = along.direction
        val level = abs(wrapAngle(direction * 2)) / 2
        if (level < 6 * PI / 180) direction = if (abs(direction) < PI / 2) 0.0 else PI
        val unit = P.fromDirection(direction)
        fun half(a: P, b: P, sign: Double): P {
            val length = (b - a).distance / 2
            return unit * (length * sign)
        }

        val pm = (p0 + p1) / 2.0
        val qm = (q0 + q1) / 2.0
        val points = listOf(
            pm - half(p0, p1, 1.0),
            pm + half(p0, p1, 1.0),
            qm - half(q0, q1, -1.0),
            qm + half(q0, q1, -1.0),
        )
        val ordered = if (first) points else listOf(points[3], points[0], points[1], points[2])
        return Shape("trapezoid", ordered + ordered[0])
    }

    private fun rectangle(v: List<P>): Shape? {
        if (v.size != 4) return null
        val tolerance = 18 * PI / 180
        for (i in 0 until 4) {
            val turn = abs(turnAngle(v[i], v[(i + 1) % 4], v[(i + 2) % 4]))
            if (abs(turn - PI / 2) > tolerance) return null
        }
        var sumX = 0.0
        var sumY = 0.0
        for (i in 0 until 4) {
            val direction = (v[(i + 1) % 4] - v[i]).direction * 4
            sumX += cos(direction)
            sumY += sin(direction)
        }
        var tilt = atan2(sumY, sumX) / 4
        if (abs(tilt) < 8 * PI / 180) tilt = 0.0

        val firstEdge = (v[1] - v[0]).direction
        val angle = tilt + dround((firstEdge - tilt) / (PI / 2)) * PI / 2
        var width = ((v[1] - v[0]).distance + (v[3] - v[2]).distance) / 2
        var height = ((v[2] - v[1]).distance + (v[0] - v[3]).distance) / 2
        val isSquare = min(width, height) / max(width, height) > 0.9
        if (isSquare) {
            val mean = (width + height) / 2
            width = mean
            height = mean
        }
        val center = centroid(v)
        val u = P.fromDirection(angle, width / 2)
        val w = P.fromDirection(angle + PI / 2, height / 2)
        val corners = listOf(center - u - w, center + u - w, center + u + w, center - u + w)
        return Shape(if (isSquare) "square" else "rectangle", corners + corners[0])
    }

    private class Ellipse(val center: P, val a: Double, val b: Double, val angle: Double, val error: Double) {
        fun toShape(): Shape {
            if (min(a, b) / max(a, b) > 0.85) return Shape("circle", emptyList(), center, (a + b) / 2)
            val c = cos(angle)
            val s = sin(angle)
            val steps = 96
            return Shape("ellipse", List(steps + 1) { i ->
                val t = i.toDouble() / steps * 2 * PI
                val x = a * cos(t)
                val y = b * sin(t)
                center + P(x * c - y * s, x * s + y * c)
            })
        }

        companion object {
            /** Sizes the ellipse from how the points spread along their two main axes. */
            fun fit(points: List<P>): Ellipse {
                val center = SmartShapes.centroid(points)
                var xx = 0.0
                var yy = 0.0
                var xy = 0.0
                for (p in points) {
                    val d = p - center
                    xx += d.x * d.x
                    yy += d.y * d.y
                    xy += d.x * d.y
                }
                val angle = 0.5 * atan2(2 * xy, xx - yy)
                val c = cos(angle)
                val s = sin(angle)
                var uu = 0.0
                var vv = 0.0
                val along = ArrayList<P>(points.size)
                for (p in points) {
                    val d = p - center
                    val q = P(d.x * c + d.y * s, -d.x * s + d.y * c)
                    along.add(q)
                    uu += q.x * q.x
                    vv += q.y * q.y
                }
                val a = sqrt(2 * uu / points.size)
                val b = sqrt(2 * vv / points.size)
                if (a < 1e-6 || b < 1e-6) return Ellipse(center, a, b, angle, 9.0)
                var error = 0.0
                for (q in along) error += abs(P(q.x / a, q.y / b).distance - 1)
                return Ellipse(center, a, b, angle, error / points.size)
            }
        }
    }

    private fun corners(line: List<P>, closed: Boolean): List<P> {
        val points = resample(line, 96)
        val size = bounds(points).longestSide
        val epsilon = size * 0.06
        val corners: List<P>
        if (closed) {
            // split at the far side, so where the pen started isn't taken for a corner
            var far = 0
            for (i in points.indices) {
                if ((points[i] - points[0]).distance > (points[far] - points[0]).distance) far = i
            }
            val there = simplify(points.subList(0, far + 1), epsilon)
            val back = simplify(points.subList(far, points.size) + points[0], epsilon)
            corners = there.subList(0, there.size - 1) + back.subList(0, back.size - 1)
        } else {
            corners = simplify(points, epsilon)
        }

        val minSide = size * 0.08
        val merged = ArrayList<P>()
        for (p in corners) {
            if (merged.isEmpty() || (p - merged[merged.size - 1]).distance >= minSide) merged.add(p)
        }
        if (!closed) return merged

        while (merged.size > 2 && (merged[0] - merged[merged.size - 1]).distance < minSide) {
            merged.removeAt(merged.size - 1)
        }
        // corners on a nearly straight side
        val straight = 20 * PI / 180
        var changed = true
        while (changed && merged.size > 3) {
            changed = false
            for (i in merged.indices) {
                val before = merged[(i - 1 + merged.size) % merged.size]
                val after = merged[(i + 1) % merged.size]
                if (abs(turnAngle(before, merged[i], after)) < straight) {
                    merged.removeAt(i)
                    changed = true
                    break
                }
            }
        }
        return merged
    }

    /** Ramer-Douglas-Peucker. */
    private fun simplify(points: List<P>, epsilon: Double): List<P> {
        val keep = BooleanArray(points.size)
        keep[0] = true
        keep[points.size - 1] = true
        val stack = ArrayList<IntArray>()
        stack.add(intArrayOf(0, points.size - 1))
        while (stack.isNotEmpty()) {
            val (start, end) = stack.removeAt(stack.size - 1)
            var farthest = -1
            var farthestDistance = epsilon
            for (i in start + 1 until end) {
                val d = distanceToSegment(points[i], points[start], points[end])
                if (d > farthestDistance) {
                    farthestDistance = d
                    farthest = i
                }
            }
            if (farthest >= 0) {
                keep[farthest] = true
                stack.add(intArrayOf(start, farthest))
                stack.add(intArrayOf(farthest, end))
            }
        }
        return points.filterIndexed { i, _ -> keep[i] }
    }

    /** About [count] points evenly spaced along [line]. */
    private fun resample(line: List<P>, count: Int): List<P> {
        val step = length(line) / count
        if (step == 0.0) return line
        val out = arrayListOf(line[0])
        var previous = line[0]
        var travelled = 0.0
        for (idx in 1 until line.size) {
            val next = line[idx]
            var from = previous
            var d = (next - from).distance
            while (travelled + d >= step && d > 0) {
                from = from + (next - from) * ((step - travelled) / d)
                out.add(from)
                travelled = 0.0
                d = (next - from).distance
            }
            travelled += d
            previous = next
        }
        if (!out[out.size - 1].same(line[line.size - 1])) out.add(line[line.size - 1])
        return out
    }

    private fun polygonError(points: List<P>, corners: List<P>): Double {
        var total = 0.0
        for (p in points) {
            var nearest = Double.POSITIVE_INFINITY
            for (i in corners.indices) {
                nearest = min(nearest, distanceToSegment(p, corners[i], corners[(i + 1) % corners.size]))
            }
            total += nearest
        }
        return total / points.size
    }

    private fun snapToAxis(from: P, to: P): P {
        val d = to - from
        val snap = 6 * PI / 180
        val angle = atan2(abs(d.y), abs(d.x))
        if (angle < snap) return P(to.x, from.y)
        if (angle > PI / 2 - snap) return P(from.x, to.y)
        return to
    }

    private fun turnAngle(a: P, b: P, c: P): Double {
        val u = b - a
        val w = c - b
        return atan2(u.x * w.y - u.y * w.x, u.x * w.x + u.y * w.y)
    }

    private fun wrapAngle(angle: Double) = atan2(sin(angle), cos(angle))

    private fun length(line: List<P>): Double {
        var total = 0.0
        for (i in 1 until line.size) total += (line[i] - line[i - 1]).distance
        return total
    }

    private fun centroid(points: List<P>): P {
        var sx = 0.0
        var sy = 0.0
        for (p in points) {
            sx += p.x
            sy += p.y
        }
        return P(sx / points.size, sy / points.size)
    }

    private fun bounds(points: List<P>): Bounds {
        var left = points[0].x
        var right = left
        var top = points[0].y
        var bottom = top
        for (p in points) {
            left = min(left, p.x)
            right = max(right, p.x)
            top = min(top, p.y)
            bottom = max(bottom, p.y)
        }
        return Bounds(left, top, right, bottom)
    }

    private fun distanceToSegment(p: P, a: P, b: P): Double {
        val ab = b - a
        val len2 = ab.distanceSquared
        if (len2 == 0.0) return (p - a).distance
        val t = (((p - a).x * ab.x + (p - a).y * ab.y) / len2).coerceIn(0.0, 1.0)
        return (p - (a + ab * t)).distance
    }
}
