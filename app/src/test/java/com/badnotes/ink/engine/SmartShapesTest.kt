package com.badnotes.ink.engine

import com.badnotes.ink.engine.SmartShapes.P
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// Ports of the Flutter app's shape_recognizer_test.dart and
// shape_score_test.dart, drawing with Dart's own Random so each seed makes
// the same drawing as there.

/** The Dart VM's Random (multiply with carry), bit for bit. */
private class DartRandom(seed: Int) {
    private var state: Long = setupSeed(seed.toLong())

    init {
        repeat(4) { nextState() }
    }

    private fun nextState() {
        val lo = state and 0xFFFFFFFFL
        val hi = state ushr 32
        state = 0xffffda61L * lo + hi
    }

    fun nextInt(max: Int): Int {
        if ((max and -max) == max) {
            nextState()
            return (state and 0xFFFFFFFFL and (max - 1).toLong()).toInt()
        }
        var rnd32: Long
        var result: Long
        do {
            nextState()
            rnd32 = state and 0xFFFFFFFFL
            result = rnd32 % max
        } while (rnd32 - result + max > (1L shl 32))
        return result.toInt()
    }

    fun nextDouble(): Double =
        (nextInt(1 shl 26) * POW2_27 + nextInt(1 shl 27)) / POW2_53

    companion object {
        private const val POW2_27 = 134217728.0 // 2^27
        private const val POW2_53 = 9007199254740992.0 // 2^53

        private fun setupSeed(seed: Long): Long {
            var n = seed
            n = n.inv() + (n shl 21)
            n = n xor (n ushr 24)
            n *= 265
            n = n xor (n ushr 14)
            n *= 21
            n = n xor (n ushr 28)
            n += (n shl 31)
            if (n == 0L) n = 0x5a17
            return n
        }
    }
}

private fun pt(x: Double, y: Double) = P(x, y)
private val ZERO = P(0.0, 0.0)
private val MID = P(200.0, 200.0)

/** Flutter's Offset.lerp. */
private fun lerp(a: P, b: P, t: Double) = P(a.x * (1.0 - t) + b.x * t, a.y * (1.0 - t) + b.y * t)

private fun dir(direction: Double, distance: Double = 1.0) = P.fromDirection(direction, distance)

private fun recognized(points: List<P>) = SmartShapes.recognizeShape(points)

/** A shaky hand tracing the sides between [corners]. */
private fun drawn(corners: List<P>, seed: Int = 1, shake: Double = 3.0): List<P> {
    val random = DartRandom(seed)
    val points = ArrayList<P>()
    for (i in 1 until corners.size) {
        for (k in 0 until 20) {
            val p = lerp(corners[i - 1], corners[i], k / 20.0)
            points.add(p + P(random.nextDouble() * shake, random.nextDouble() * shake))
        }
    }
    points.add(corners[corners.size - 1])
    return points
}

private fun regular(corners: Int, start: Double = -PI / 2, skip: Int = 1): List<P> =
    (0..corners).map { i -> MID + dir(start + i * skip * 2 * PI / corners, 150.0) }

private fun expectShape(corners: List<P>, name: String) {
    for (seed in 0 until 10) {
        assertEquals("seed $seed", name, recognized(drawn(corners, seed = seed))?.name)
    }
}

/** Rounded corners, uneven arms, a tilt, and the pen going on past where it started. */
private fun rounded(corners: List<P>, seed: Int, shake: Double = 8.0): List<P> {
    val random = DartRandom(seed)
    var points: List<P> = drawn(corners, seed = seed, shake = shake) +
        (corners[corners.size - 1] + P(random.nextDouble() * 15, random.nextDouble() * 15))
    for (k in 0 until 1 + seed % 3) {
        val next = ArrayList<P>()
        next.add(points[0])
        for (i in 0 until points.size - 1) {
            next.add(lerp(points[i], points[i + 1], 0.25))
            next.add(lerp(points[i], points[i + 1], 0.75))
        }
        next.add(points[points.size - 1])
        points = next
    }
    return points
}

private fun uneven(corners: List<P>, seed: Int): List<P> {
    val random = DartRandom(seed * 7)
    val tilt = (random.nextDouble() - 0.5) * 0.5
    val out = corners.map { p ->
        MID + dir((p - MID).direction + tilt, (p - MID).distance * (0.75 + random.nextDouble() * 0.5))
    }
    return out + lerp(out[0], out[1], 0.15 + random.nextDouble() * 0.2)
}

private fun heartPoint(t: Double) = P(
    16 * sin(t).pow(3),
    -(13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)),
)

class SmartShapesTest {
    @Test fun line() = expectShape(listOf(ZERO, pt(300.0, 90.0)), "line")

    @Test fun arrow() = expectShape(
        listOf(ZERO, pt(300.0, 0.0), pt(240.0, 40.0), pt(300.0, 0.0), pt(240.0, -40.0)),
        "arrow",
    )

    @Test fun corner() = expectShape(listOf(ZERO, pt(0.0, 300.0), pt(200.0, 300.0)), "polyline")

    @Test fun circle() = expectShape(regular(48), "circle")

    @Test fun triangle() = expectShape(regular(3), "triangle")

    @Test fun square() = expectShape(
        listOf(ZERO, pt(300.0, 0.0), pt(300.0, 300.0), pt(0.0, 300.0), ZERO),
        "square",
    )

    @Test fun rectangle() = expectShape(
        listOf(ZERO, pt(300.0, 0.0), pt(300.0, 150.0), pt(0.0, 150.0), ZERO),
        "rectangle",
    )

    @Test fun diamond() = expectShape(
        listOf(pt(150.0, 0.0), pt(300.0, 200.0), pt(150.0, 400.0), pt(0.0, 200.0), pt(150.0, 0.0)),
        "diamond",
    )

    @Test fun oval() = expectShape(
        (0..48).map { i -> pt(200 + 180 * cos(i / 48.0 * 2 * PI), 200 + 80 * sin(i / 48.0 * 2 * PI)) },
        "ellipse",
    )

    @Test fun pentagon() = expectShape(regular(5), "pentagon")

    @Test fun hexagon() = expectShape(regular(6), "hexagon")

    @Test fun star() = expectShape(regular(5, skip = 2), "star")

    @Test fun starDrawnRoundItsOutline() = expectShape(
        (0..10).map { i -> MID + dir(-PI / 2 + i * PI / 5, if (i % 2 == 0) 150.0 else 60.0) },
        "star",
    )

    @Test fun aWobblyCircleStaysACircle() = expectShape(regular(48), "circle")

    @Test fun arc() {
        for (sweep in listOf(60, 120, 200)) {
            val arc = (0..12).map { i -> MID + dir(PI + i / 12.0 * sweep * PI / 180, 150.0) }
            val shape = recognized(drawn(arc, shake = 2.0))
            assertEquals("$sweep degrees", "arc", shape?.name)
            // smooth: many short steps, not a few long pieces
            assertTrue(shape!!.points.size > 8)
        }
    }

    @Test fun aQuickDiamondWithFewPoints() {
        val points = listOf(
            700 to 200, 748 to 252, 790 to 300, 743 to 351, 700 to 400,
            652 to 348, 612 to 300, 658 to 247, 698 to 203,
        ).map { (x, y) -> pt(x.toDouble(), y.toDouble()) }
        assertEquals("diamond", recognized(points)?.name)
    }

    @Test fun aUIsACurveNotABox() {
        // straight sides and a round bottom: not one circle
        val u = listOf(pt(100.0, 0.0), pt(100.0, 200.0)) +
            (1 until 12).map { i -> MID + dir(PI - i / 12.0 * PI, 100.0) } +
            listOf(pt(300.0, 200.0), pt(300.0, 0.0))
        for (seed in 0 until 10) {
            val name = recognized(drawn(u, seed = seed, shake = 2.0))?.name
            assertTrue("seed $seed: $name", name in setOf("u", "curve", "arc"))
        }
    }

    @Test fun aUWithRoundCornersAndALeaningArmHasUprightParallelArms() {
        // corners rounded off, the right arm leaning out
        val u = listOf(pt(100.0, 0.0), pt(100.0, 150.0)) +
            (1 until 6).map { i -> pt(130.0, 150.0) + dir(PI - i / 6.0 * PI / 2, 30.0) } +
            listOf(pt(130.0, 180.0), pt(220.0, 180.0)) +
            (1 until 6).map { i -> pt(220.0, 150.0) + dir(PI / 2 - i / 6.0 * PI / 2, 30.0) } +
            listOf(pt(250.0, 150.0), pt(262.0, 0.0))
        for (seed in 0 until 10) {
            val shape = recognized(drawn(u, seed = seed, shake = 2.0))
            assertEquals("seed $seed", "u", shape?.name)
            val p = shape!!.points
            // both arms upright
            assertTrue("seed $seed", abs(p[0].x - p[1].x) < 1)
            assertTrue("seed $seed", abs(p[p.size - 1].x - p[p.size - 2].x) < 1)
        }
    }

    @Test fun aWaveIsACurve() {
        val wave = (0..24).map { i -> pt(i * 15.0, 60 * sin(i / 24.0 * 2 * PI)) }
        assertEquals("curve", recognized(drawn(wave, shake = 2.0))?.name)
    }

    @Test fun aZigzagKeepsItsCorners() = expectShape(
        listOf(ZERO, pt(100.0, 200.0), pt(200.0, 0.0), pt(300.0, 200.0)),
        "polyline",
    )

    @Test fun parallelogram() = expectShape(
        listOf(pt(100.0, 0.0), pt(400.0, 0.0), pt(300.0, 200.0), pt(0.0, 200.0), pt(100.0, 0.0)),
        "parallelogram",
    )

    @Test fun trapezoid() = expectShape(
        listOf(pt(100.0, 0.0), pt(300.0, 0.0), pt(400.0, 200.0), pt(0.0, 200.0), pt(100.0, 0.0)),
        "trapezoid",
    )

    // ---- drawn quickly by hand ----

    @Test fun aQuickStarThroughItsPointsIsAStarNotAnOval() {
        for (seed in 0 until 24) {
            val shape = recognized(rounded(uneven(regular(5, skip = 2), seed), seed))
            assertEquals("seed $seed", "star", shape?.name)
        }
    }

    @Test fun aQuickStarRoundItsOutlineIsAStar() {
        val outline = (0..10).map { i -> MID + dir(-PI / 2 + i * PI / 5, if (i % 2 == 0) 150.0 else 60.0) }
        for (seed in 0 until 24) {
            val shape = recognized(rounded(uneven(outline, seed), seed))
            assertEquals("seed $seed", "star", shape?.name)
        }
    }

    @Test fun aQuickHeartIsAHeart() {
        var hearts = 0
        for (seed in 0 until 24) {
            val random = DartRandom(seed)
            val tilt = (random.nextDouble() - 0.5) * 0.6
            val squash = 0.8 + random.nextDouble() * 0.4
            var heart = (0..60).map { i ->
                val p = heartPoint(i / 60.0 * 2 * PI) * 8.0
                val turned = dir(p.direction + tilt, p.distance)
                MID + P(turned.x * squash, turned.y * 1.0)
            }
            // started anywhere round it
            val start = random.nextInt(heart.size - 1)
            heart = heart.subList(start, heart.size) + heart.subList(1, start + 1)
            val points = (heart.indices step 2).map { heart[it] } + heart[heart.size - 1]
            if (recognized(rounded(points, seed, shake = 6.0))?.name == "heart") hearts++
        }
        assertTrue("$hearts hearts", hearts >= 22)
    }

    @Test fun quickWobblyOvalsStayOvals() {
        for (seed in 0 until 24) {
            val random = DartRandom(seed)
            val a = 100 + random.nextDouble() * 80
            val b = 100 + random.nextDouble() * 80
            val oval = (0..20).map { i -> pt(200 + cos(i / 20.0 * 2 * PI) * a, 200 + sin(i / 20.0 * 2 * PI) * b) }
            val name = recognized(rounded(oval, seed))?.name
            assertTrue("seed $seed: $name", name == "circle" || name == "ellipse")
        }
    }

    // ---- the public API: floats in, a shape ready to draw out ----

    @Test fun publicApi() {
        fun run(points: List<P>): SmartShapes.Recognized? {
            val xs = FloatArray(points.size) { points[it].x.toFloat() }
            val ys = FloatArray(points.size) { points[it].y.toFloat() }
            return SmartShapes.recognize(xs, ys, points.size)
        }
        val square = run(drawn(listOf(ZERO, pt(300.0, 0.0), pt(300.0, 300.0), pt(0.0, 300.0), ZERO)))
        assertNotNull(square)
        assertEquals("square", square!!.name)
        assertTrue(square.closed)
        assertEquals(8, square.points.size) // four corners, the first not repeated

        val arrow = run(drawn(listOf(ZERO, pt(300.0, 0.0), pt(240.0, 40.0), pt(300.0, 0.0), pt(240.0, -40.0))))
        assertEquals("arrow", arrow!!.name)
        assertFalse(arrow.closed)
        assertEquals(4, arrow.points.size) // tail and tip
        assertTrue(arrow.points[2] > 250f)

        val circle = run(drawn(regular(48)))
        assertEquals("circle", circle!!.name)
        assertTrue(circle.closed)
        assertEquals(201f, circle.cx, 5f)
        assertEquals(150f, circle.radius, 5f)
        assertTrue(circle.points.isNotEmpty())

        assertNull(SmartShapes.recognize(floatArrayOf(1f, 2f), floatArrayOf(1f, 2f), 2))
    }

    @Test fun dartRandomMatchesDart() {
        // as printed by the Dart VM: Random(1).nextDouble(), Random(0).nextInt(100), Random(7).nextInt(57)
        assertEquals(0.5785012864412081, DartRandom(1).nextDouble(), 0.0)
        assertEquals(55, DartRandom(0).nextInt(100))
        assertEquals(46, DartRandom(7).nextInt(57))
    }
}

// ---- shape_score_test.dart: hand-drawn variants of each shape ----

private class Case(
    val name: String,
    val expect: Set<String>,
    val closed: Boolean,
    val floor: Double,
    val path: (DartRandom) -> List<P>,
)

private fun ellipse(c: P, rx: Double, ry: Double, from: Double, to: Double, tilt: Double = 0.0): List<P> =
    (0..72).map { i ->
        val t = from + (to - from) * i / 72
        val x = rx * cos(t)
        val y = ry * sin(t)
        c + P(x * cos(tilt) - y * sin(tilt), x * sin(tilt) + y * cos(tilt))
    }

/** Corners joined by straight sides, each corner rounded over [r]. */
private fun roundCorners(corners: List<P>, r: Double): List<P> {
    val out = arrayListOf(corners[0])
    for (i in 1 until corners.size - 1) {
        val a = corners[i - 1]
        val b = corners[i]
        val c = corners[i + 1]
        val ab = (b - a) / (b - a).distance
        val bc = (c - b) / (c - b).distance
        val rr = min(r, min((b - a).distance, (c - b).distance) / 3)
        val p = b - ab * rr
        val q = b + bc * rr
        for (k in 0..6) {
            val t = k / 6.0
            out.add(lerp(lerp(p, b, t), lerp(b, q, t), t))
        }
    }
    out.add(corners[corners.size - 1])
    return out
}

/** [shape] as a hand draws it: turned a little, sampled at an uneven speed, with tremor. */
private fun byHand(shape: List<P>, r: DartRandom, closed: Boolean): List<P> {
    var pts: List<P> = ArrayList<P>().apply {
        add(shape[0])
        for (i in 1 until shape.size) {
            val a = shape[i - 1]
            val b = shape[i]
            val n = max(1, ceil((b - a).distance / 4).toInt())
            for (k in 1..n) add(lerp(a, b, k / n.toDouble()))
        }
    }
    if (closed) {
        // start somewhere along it, and maybe stop 10-15% short
        val start = r.nextInt(pts.size)
        pts = pts.subList(start, pts.size) + pts.subList(1, start + 1)
        if (r.nextDouble() < 0.4) {
            pts = pts.subList(0, floor(pts.size * (0.85 + r.nextDouble() * 0.05) + 0.5).toInt())
        }
    }
    val turn = (r.nextDouble() - 0.5) * 0.2
    var sum = pts[0]
    for (i in 1 until pts.size) sum += pts[i]
    val c = sum / pts.size.toDouble()
    val tremor = 0.6 + r.nextDouble() * 1.6
    val out = ArrayList<P>()
    for (i in 0 until pts.size - 1) {
        val a = pts[i]
        val b = pts[i + 1]
        val step = 1.5 + r.nextDouble() * 4
        val n = max(1, ceil((b - a).distance / step).toInt())
        for (k in 0 until n) {
            val p = lerp(a, b, k / n.toDouble()) - c
            out.add(
                c + P(p.x * cos(turn) - p.y * sin(turn), p.x * sin(turn) + p.y * cos(turn)) +
                    P((r.nextDouble() - .5) * tremor, (r.nextDouble() - .5) * tremor),
            )
        }
    }
    out.add(pts[pts.size - 1])
    return out
}

private fun regularOf(n: Int, radius: Double, start: Double = -PI / 2): List<P> =
    (0..n).map { i -> P(150.0, 150.0) + dir(start + 2 * PI * i / n, radius) }

private val C150 = P(150.0, 150.0)

private val cases = listOf(
    // open
    Case("line", setOf("line"), false, 0.9) { r -> listOf(ZERO, P(200.0, 30 + r.nextDouble() * 60)) },
    Case("arrow", setOf("arrow"), false, 0.8) {
        listOf(P(0.0, 100.0), P(220.0, 100.0), P(185.0, 75.0), P(220.0, 100.0), P(185.0, 125.0))
    },
    Case("arc, half circle", setOf("arc"), false, 0.85) { ellipse(C150, 80.0, 80.0, PI, 2 * PI) },
    // tall, with sides nearly straight: drawn as a U too
    Case("arc, tall", setOf("arc", "u"), false, 0.8) { ellipse(C150, 45.0, 100.0, PI, 2 * PI) },
    Case("arc, wide", setOf("arc"), false, 0.8) { ellipse(C150, 110.0, 50.0, PI, 2 * PI) },
    Case("arc, narrow", setOf("arc", "u"), false, 0.7) { ellipse(C150, 28.0, 90.0, PI, 2 * PI) },
    Case("arc, quarter", setOf("arc"), false, 0.7) { ellipse(P(50.0, 250.0), 160.0, 120.0, -PI / 2, 0.0) },
    Case("U", setOf("arc"), false, 0.8) { ellipse(P(150.0, 100.0), 70.0, 90.0, 0.0, PI) },
    Case("U, ends coming in", setOf("arc"), false, 0.7) { ellipse(P(150.0, 100.0), 70.0, 70.0, -0.6, PI + 0.6) },
    Case("bracket ⊔, sharp", setOf("bracket"), false, 0.8) {
        listOf(P(0.0, 0.0), P(5.0, 160.0), P(200.0, 155.0), P(205.0, 0.0))
    },
    Case("bracket ⊔, rounded", setOf("bracket"), false, 0.8) {
        roundCorners(listOf(P(0.0, 0.0), P(5.0, 160.0), P(200.0, 155.0), P(205.0, 0.0)), 18.0)
    },
    Case("bracket [, rounded", setOf("bracket"), false, 0.8) {
        roundCorners(listOf(P(150.0, 0.0), P(0.0, 5.0), P(5.0, 200.0), P(150.0, 195.0)), 16.0)
    },
    Case("U, round corners", setOf("u", "bracket"), false, 0.85) { r ->
        val lean = (r.nextDouble() - 0.3) * 20
        val first = P(-lean * r.nextDouble(), 0.0)
        val corners = listOf(first, P(0.0, 140.0), P(150.0, 140.0), P(150 + lean, 0.0))
        roundCorners(corners, 20 + r.nextDouble() * 30)
    },
    Case("L", setOf("polyline"), false, 0.8) {
        roundCorners(listOf(P(0.0, 0.0), P(5.0, 180.0), P(160.0, 175.0)), 10.0)
    },
    Case("zigzag", setOf("polyline"), false, 0.7) {
        (0..4).map { i -> P(i * 50.0, if (i % 2 == 0) 0.0 else 90.0) }
    },
    Case("wave", setOf("curve"), false, 0.7) {
        (0..80).map { i -> P(i * 3.0, 50 * sin(i / 80.0 * 4 * PI)) }
    },
    // closed
    Case("circle", setOf("circle"), true, 0.9) { ellipse(C150, 90.0, 90.0, 0.0, 2 * PI) },
    Case("ellipse", setOf("ellipse"), true, 0.85) { ellipse(C150, 120.0, 60.0, 0.0, 2 * PI) },
    Case("square", setOf("square", "rectangle"), true, 0.85) {
        roundCorners(listOf(P(0.0, 0.0), P(180.0, 0.0), P(180.0, 180.0), P(0.0, 180.0), P(0.0, 0.0)), 8.0)
    },
    Case("rectangle", setOf("rectangle"), true, 0.85) {
        roundCorners(listOf(P(0.0, 0.0), P(260.0, 0.0), P(260.0, 140.0), P(0.0, 140.0), P(0.0, 0.0)), 8.0)
    },
    Case("triangle", setOf("triangle"), true, 0.85) {
        listOf(P(120.0, 0.0), P(240.0, 200.0), P(0.0, 200.0), P(120.0, 0.0))
    },
    Case("right triangle", setOf("triangle"), true, 0.8) {
        listOf(P(0.0, 0.0), P(0.0, 200.0), P(220.0, 200.0), P(0.0, 0.0))
    },
    Case("diamond", setOf("diamond"), true, 0.8) {
        listOf(P(120.0, 0.0), P(220.0, 150.0), P(120.0, 300.0), P(20.0, 150.0), P(120.0, 0.0))
    },
    Case("pentagon", setOf("pentagon"), true, 0.7) { regularOf(5, 110.0) },
    Case("hexagon", setOf("hexagon"), true, 0.7) { regularOf(6, 110.0, start = 0.0) },
    Case("star", setOf("star"), true, 0.75) {
        (0..5).map { i -> C150 + dir(-PI / 2 + i * 4 * PI / 5, 120.0) }
    },
    // drawn fast: tips uneven, angles off, the end crossing past the start
    Case("star, sloppy", setOf("star"), false, 0.6) { r ->
        val tips = (0..5).map { i ->
            val direction = -PI / 2 + i * 4 * PI / 5 + (r.nextDouble() - 0.5) * 0.35
            C150 + dir(direction, 95 + r.nextDouble() * 40)
        }
        val over = 0.1 + r.nextDouble() * 0.15
        tips + lerp(tips[5], tips[1], over)
    },
    Case("star, sloppy, closed", setOf("star"), true, 0.6) { r ->
        val tips = (0..5).map { i ->
            val direction = -PI / 2 + (i % 5) * 4 * PI / 5 + (r.nextDouble() - 0.5) * 0.35
            C150 + dir(direction, 95 + r.nextDouble() * 40)
        }
        tips.subList(0, 5) + (C150 + dir(-PI / 2, 120.0))
    },
    Case("heart", setOf("heart"), true, 0.6) {
        (0..80).map { i -> C150 + heartPoint(i / 80.0 * 2 * PI) * 7.0 }
    },
    Case("parallelogram", setOf("parallelogram"), true, 0.7) {
        listOf(P(60.0, 0.0), P(280.0, 0.0), P(220.0, 140.0), P(0.0, 140.0), P(60.0, 0.0))
    },
    Case("trapezoid", setOf("trapezoid"), true, 0.7) {
        listOf(P(70.0, 0.0), P(200.0, 0.0), P(270.0, 140.0), P(0.0, 140.0), P(70.0, 0.0))
    },
)

class SmartShapesScoreTest {
    @Test fun shapesDrawnByHandAreRecognizedAsMeant() {
        val lines = ArrayList<String>()
        val low = ArrayList<String>()
        var total = 0
        var right = 0
        for (c in cases) {
            val got = LinkedHashMap<String, Int>()
            var ok = 0
            for (seed in 0 until 20) {
                val r = DartRandom(seed * 31 + c.name.length)
                val drawn = byHand(c.path(r), r, c.closed)
                val name = SmartShapes.recognizeShape(drawn)?.name ?: "ink"
                got[name] = (got[name] ?: 0) + 1
                if (name in c.expect) ok++
            }
            total += 20
            right += ok
            lines.add("${c.name.padEnd(22)} ${(ok * 5).toString().padStart(3)}%  $got")
            if (ok / 20.0 < c.floor) low.add(c.name)
        }
        println(lines.joinToString("\n") + "\nALL ${"%.1f".format(right * 100.0 / total)}%")
        assertTrue("shapes below their floor: $low", low.isEmpty())
    }
}
