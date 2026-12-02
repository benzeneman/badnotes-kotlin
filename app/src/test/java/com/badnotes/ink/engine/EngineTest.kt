package com.badnotes.ink.engine

import com.badnotes.ink.model.Bounds
import com.badnotes.ink.render.TileCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class GeometryTest {
    @Test fun distanceToSegment() {
        assertEquals(5f, Geometry.distToSegment(5f, 5f, 0f, 0f, 10f, 0f), 1e-4f)
        assertEquals(5f, Geometry.distToSegment(-3f, 4f, 0f, 0f, 10f, 0f), 1e-4f)
    }

    @Test fun lassoTurnAndStretch() {
        val f = com.badnotes.ink.model.Frame(50f, 50f, 40f, 20f)
        // A quarter turn around the centre: the right middle goes to the bottom middle.
        val r = com.badnotes.ink.model.Xform.rotate(f, 90f)
        assertEquals(50f, r.m.x(70f, 50f), 1e-3f)
        assertEquals(70f, r.m.y(70f, 50f), 1e-3f)
        assertEquals(90f, r.apply(f).angle, 1e-3f)
        // Stretch twice as wide from the left side: the left side stays, the right moves 40.
        val s = com.badnotes.ink.model.Xform.scale(f, -20f, 0f, 2f, 1f)
        assertEquals(30f, s.m.x(30f, 45f), 1e-3f)
        assertEquals(110f, s.m.x(70f, 45f), 1e-3f)
        assertEquals(80f, s.apply(f).w, 1e-3f)
        // The same stretch on a frame turned a quarter: along its width = down the page.
        val t = com.badnotes.ink.model.Xform.scale(f.copy(angle = 90f), -20f, 0f, 2f, 1f)
        assertEquals(50f, t.m.x(50f, 70f), 1e-3f)
        assertEquals(110f, t.m.y(50f, 70f), 1e-3f)
        // An object turned with the frame stretches its width; one at 90° to it its height.
        assertEquals(2f to 1f, s.factorsFor(0f))
        assertEquals(1f to 2f, s.factorsFor(90f))
        // Stretched 2x wide: a line along the stretch keeps its width, one across it doubles,
        // a squash never takes it below a quarter.
        assertEquals(1f, s.widthScaleFor(floatArrayOf(0f, 0f, 10f, 0f)), 1e-3f)
        assertEquals(2f, s.widthScaleFor(floatArrayOf(0f, 0f, 0f, 10f)), 1e-3f)
        val squash = com.badnotes.ink.model.Xform.scale(f, -20f, 0f, 0.01f, 1f)
        assertEquals(0.25f, squash.widthScaleFor(floatArrayOf(0f, 0f, 0f, 10f)), 1e-3f)
        assertEquals(90f, com.badnotes.ink.model.Xform.snap(93f), 1e-3f)
        assertEquals(80f, com.badnotes.ink.model.Xform.snap(80f), 1e-3f)
        assertEquals(0f, com.badnotes.ink.model.Xform.normAngle(-360f), 1e-3f)
        assertTrue(f.copy(angle = 45f).contains(50f, 62f))
        assertFalse(f.contains(50f, 62f))
    }

    @Test fun lassoLineTouches() {
        val square = floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f)
        // Crosses the loop's right edge, both ends outside.
        assertTrue(Geometry.nearPolyline(5f, -5f, 15f, 5f, square, 4, 0f))
        // Passes 1 unit outside: touched only with a wide enough stroke.
        assertFalse(Geometry.nearPolyline(11f, -5f, 11f, 15f, square, 4, 0.5f))
        assertTrue(Geometry.nearPolyline(11f, -5f, 11f, 15f, square, 4, 1.5f))
    }

    @Test fun crossingSegmentsHaveZeroDistance() {
        assertEquals(0f, Geometry.segmentToSegment(0f, 0f, 10f, 10f, 0f, 10f, 10f, 0f), 1e-6f)
    }

    @Test fun pointInPolygon() {
        val square = floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f)
        assertTrue(Geometry.pointInPolygon(5f, 5f, square))
        assertFalse(Geometry.pointInPolygon(15f, 5f, square))
    }
}

class SpatialGridTest {
    private data class Item(val b: Bounds)

    @Test fun queryReturnsOnlyNearbyItems() {
        val grid = SpatialGrid<Item>(64f) { it.b }
        val near = Item(Bounds(10f, 10f, 20f, 20f))
        val far = Item(Bounds(1000f, 1000f, 1010f, 1010f))
        val big = Item(Bounds(0f, 0f, 500f, 30f))
        listOf(near, far, big).forEach(grid::insert)
        val hits = grid.query(Bounds(0f, 0f, 40f, 40f))
        assertTrue(near in hits && big in hits)
        assertFalse(far in hits)
        grid.remove(big)
        assertFalse(big in grid.query(Bounds(400f, 0f, 450f, 20f)))
    }
}

class ShapeRecognizerTest {
    private fun run(pts: List<Pair<Float, Float>>) =
        ShapeRecognizer.recognize(pts.map { it.first }.toFloatArray(), pts.map { it.second }.toFloatArray(), pts.size)

    @Test fun line() {
        val pts = (0..40).map { it * 5f to 100f + (if (it % 2 == 0) 0.8f else -0.8f) }
        assertEquals(ShapeRecognizer.Kind.LINE, run(pts)?.kind)
    }

    @Test fun circle() {
        val pts = (0..72).map { i ->
            val a = 2 * PI * i / 72
            (100 + 50 * cos(a)).toFloat() + (i % 3) * 0.6f to (100 + 50 * sin(a)).toFloat()
        }
        assertEquals(ShapeRecognizer.Kind.CIRCLE, run(pts)?.kind)
    }

    @Test fun rectangle() {
        val pts = ArrayList<Pair<Float, Float>>()
        for (x in 0..40) pts += x * 5f to 0f
        for (y in 0..20) pts += 200f to y * 5f
        for (x in 40 downTo 0) pts += x * 5f to 100f
        for (y in 20 downTo 1) pts += 0f to y * 5f
        val shape = run(pts)
        assertNotNull(shape)
        assertEquals(ShapeRecognizer.Kind.RECTANGLE, shape!!.kind)
    }

    @Test fun triangle() {
        val corners = listOf(0f to 100f, 60f to 0f, 120f to 100f)
        val pts = ArrayList<Pair<Float, Float>>()
        for (i in 0..2) {
            val (ax, ay) = corners[i]
            val (bx, by) = corners[(i + 1) % 3]
            for (k in 0 until 30) pts += ax + (bx - ax) * k / 30f to ay + (by - ay) * k / 30f
        }
        pts += corners[0]
        assertEquals(ShapeRecognizer.Kind.TRIANGLE, run(pts)?.kind)
    }

    @Test fun scribbleIsNotAShape() {
        val pts = (0..60).map { i -> i * 3f to (if (i % 4 < 2) 0f else 40f) }
        val kind = run(pts)?.kind
        assertTrue(kind == null || kind == ShapeRecognizer.Kind.ARROW)
    }
}

class TileLevelTest {
    @Test fun levelIsAtLeastScreenResolution() {
        assertEquals(0, TileCache.levelFor(1f))
        assertEquals(1, TileCache.levelFor(1.5f))
        assertEquals(2, TileCache.levelFor(3.2f).coerceAtMost(2))
        assertEquals(-1, TileCache.levelFor(0.5f))
    }
}

class EraseMaskTest {
    @Test fun appendExtendsContinuousPass() {
        var m = com.badnotes.ink.model.EraseMask.append(emptyList(), 0f, 0f, 10f, 0f, 5f)
        m = com.badnotes.ink.model.EraseMask.append(m, 10f, 0f, 20f, 0f, 5f)
        assertEquals(1, m.size)
        assertEquals(3, m[0].pointCount)
        m = com.badnotes.ink.model.EraseMask.append(m, 50f, 50f, 60f, 50f, 5f)
        assertEquals(2, m.size)
    }

    @Test fun coversRespectsMargin() {
        val m = com.badnotes.ink.model.EraseMask.append(emptyList(), 0f, 0f, 100f, 0f, 10f)
        assertTrue(com.badnotes.ink.model.EraseMask.covers(m, 50f, 3f, 2f))
        assertFalse(com.badnotes.ink.model.EraseMask.covers(m, 50f, 9f, 2f))
        assertFalse(com.badnotes.ink.model.EraseMask.covers(m, 50f, 30f, 0f))
    }

    /** A wide line counts as erased only when its whole width is gone, not just its centre. */
    @Test fun coversDiscNeedsTheWholeWidth() {
        val E = com.badnotes.ink.model.EraseMask
        // One pass along the centre (radius 8) of a line 20 wide: the edges are still there.
        var m = E.append(emptyList(), 0f, 0f, 100f, 0f, 8f)
        assertTrue(E.covers(m, 50f, 0f, 0f))
        assertFalse(E.coversDisc(m, 50f, 0f, 10f))
        // Two more passes over both edges: now the whole width is erased.
        m = E.append(m, 0f, 8f, 100f, 8f, 8f)
        m = E.append(m, 0f, -8f, 100f, -8f, 8f)
        assertTrue(E.coversDisc(m, 50f, 0f, 10f))
    }
}

class LayeringTest {
    private fun ends(strokes: LongArray, objects: LongArray) = com.badnotes.ink.model.bandEnds(strokes, objects).toList()

    /** No objects: one band holding every stroke (the page draws exactly as before objects). */
    @Test fun noObjectsIsOneBand() {
        assertEquals(emptyList<Int>(), ends(longArrayOf(1, 2, 3), longArrayOf()))
    }

    /** Strokes below an object end the band before it; the rest form the band above it. */
    @Test fun objectSplitsStrokesByZ() {
        // ink 1, highlight 2 | image 3 | ink 4, highlight 5
        assertEquals(listOf(2), ends(longArrayOf(1, 2, 4, 5), longArrayOf(3)))
        // Old image (z 0) under everything, new one on top of everything.
        assertEquals(listOf(0, 3), ends(longArrayOf(10, 20, 30), longArrayOf(0, 99)))
    }
}

class PenSettingsTest {
    private val d = com.badnotes.ink.model.PenSettings()
    private val P = com.badnotes.ink.model.PenParams

    /** Untouched sliders must give the pens' original numbers exactly (no visible change). */
    @Test fun defaultsAreTheOriginalPens() {
        assertEquals(0.42f, P.fountainScaleY(d), 0f)
        assertEquals(listOf(0.45f, 1.45f), P.fountainPressure(d)!!.toList())
        assertEquals(listOf(1.12f, 0.72f), P.fountainSpeed(d)!!.toList())
        assertEquals(listOf(2.5f, 0.55f), P.fountainTaper(d)!!.toList())
        assertEquals(listOf(0.15f, 1.9f), P.brushPressure(d)!!.toList())
        assertEquals(2.5f, P.brushTaper(d), 0f)
        assertEquals(1f, P.gamma(d), 0f)
        assertEquals(0f, d.stabilization, 0f)
    }

    @Test fun offTurnsBehaviourOff() {
        val off = d.copy(pressure = 0f, speedThin = 0f, sharpness = 0f)
        assertEquals(null, P.fountainPressure(off))
        assertEquals(null, P.fountainSpeed(off))
        assertEquals(null, P.fountainTaper(off))
    }

    @Test fun settingsRoundTrip() {
        val p = d.copy(sharpness = 0.9f, chisel = true, stabilization = 0.4f, pencilStyle = 0, tapePattern = 2)
        assertEquals(p, com.badnotes.ink.model.PenSettings.fromFloats(p.toFloats()))
    }
}
