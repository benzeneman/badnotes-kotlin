package com.badnotes.ink.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 2D affine map: x' = a·x + c·y + tx, y' = b·x + d·y + ty (page units). Pure Kotlin so the
 * lasso maths is unit tested without Android.
 */
class Affine(val a: Float, val b: Float, val c: Float, val d: Float, val tx: Float, val ty: Float) {
    fun x(x: Float, y: Float) = a * x + c * y + tx
    fun y(x: Float, y: Float) = b * x + d * y + ty

    /** This map after [o]: p → this(o(p)). */
    fun after(o: Affine) = Affine(
        a * o.a + c * o.b, b * o.a + d * o.b,
        a * o.c + c * o.d, b * o.c + d * o.d,
        a * o.tx + c * o.ty + tx, b * o.tx + d * o.ty + ty,
    )

    /** Android matrix values (for drawing). */
    fun values() = floatArrayOf(a, c, tx, b, d, ty, 0f, 0f, 1f)

    companion object {
        val IDENTITY = Affine(1f, 0f, 0f, 1f, 0f, 0f)
        fun translate(x: Float, y: Float) = Affine(1f, 0f, 0f, 1f, x, y)
        fun scale(sx: Float, sy: Float) = Affine(sx, 0f, 0f, sy, 0f, 0f)
        fun rotate(deg: Float): Affine {
            val r = Math.toRadians(deg.toDouble())
            val c = cos(r).toFloat(); val s = sin(r).toFloat()
            return Affine(c, s, -s, c, 0f, 0f)
        }
    }
}

/**
 * A box of [w] × [h] centred on ([cx], [cy]) and turned by [angle] degrees (clockwise on
 * screen). Objects keep their box and turn; a lasso selection shows its frame like this.
 */
data class Frame(val cx: Float, val cy: Float, val w: Float, val h: Float, val angle: Float = 0f) {
    /** The four corners, TL TR BR BL (x, y interleaved), grown by [pad] on every side. */
    fun corners(pad: Float = 0f): FloatArray {
        val hw = w / 2 + pad; val hh = h / 2 + pad
        val m = toWorld()
        val us = floatArrayOf(-hw, hw, hw, -hw)
        val vs = floatArrayOf(-hh, -hh, hh, hh)
        return FloatArray(8) { if (it % 2 == 0) m.x(us[it / 2], vs[it / 2]) else m.y(us[it / 2], vs[it / 2]) }
    }

    /** Local (unturned, centred) → page. */
    fun toWorld() = Affine.translate(cx, cy).after(Affine.rotate(angle))

    /** Page → local: x along the box's width, y along its height, 0 at the centre. */
    fun localX(x: Float, y: Float): Float {
        val r = Math.toRadians(angle.toDouble())
        return ((x - cx) * cos(r) + (y - cy) * sin(r)).toFloat()
    }

    fun localY(x: Float, y: Float): Float {
        val r = Math.toRadians(angle.toDouble())
        return (-(x - cx) * sin(r) + (y - cy) * cos(r)).toFloat()
    }

    fun contains(x: Float, y: Float, pad: Float = 0f) =
        abs(localX(x, y)) <= w / 2 + pad && abs(localY(x, y)) <= h / 2 + pad

    /** Smallest upright box around the turned one. */
    val outer: Bounds
        get() {
            if (angle == 0f) return Bounds(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
            val p = corners()
            var l = p[0]; var r = p[0]; var t = p[1]; var b = p[1]
            for (i in 1 until 4) {
                l = min(l, p[2 * i]); r = max(r, p[2 * i]); t = min(t, p[2 * i + 1]); b = max(b, p[2 * i + 1])
            }
            return Bounds(l, t, r, b)
        }

    /** The upright box this frame turns (its own [Bounds] before turning). */
    val box: Bounds get() = Bounds(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)

    fun offset(dx: Float, dy: Float) = copy(cx = cx + dx, cy = cy + dy)

    companion object {
        fun of(b: Bounds, angle: Float = 0f) = Frame(b.centerX, b.centerY, b.width, b.height, angle)
    }
}

/**
 * A lasso turn or stretch: [m] moves every point; [rot] degrees are added to each object's
 * turn; [sx]/[sy] stretch along the [frame]'s width/height (1 = unchanged).
 */
class Xform(val m: Affine, val rot: Float, val sx: Float, val sy: Float, val frameAngle: Float) {
    /**
     * How much a stroke's line width grows, like a stretched picture: the width of each piece of
     * line grows with the stretch across it (a line along the stretch keeps its width, one across
     * it gets bolder), averaged over the stroke's centre line [p] (x, y interleaved). A corner
     * scale is the same everywhere. Never below a quarter, so a squash never makes ink vanish.
     */
    fun widthScaleFor(p: FloatArray): Float {
        if (sx == sy) return sx
        val r = Math.toRadians(frameAngle.toDouble())
        val c = cos(r).toFloat(); val s = sin(r).toFloat()
        var sum = 0f
        var len = 0f
        for (i in 1 until p.size / 2) {
            val dx = p[2 * i] - p[2 * i - 2]
            val dy = p[2 * i + 1] - p[2 * i - 1]
            val l = sqrt(dx * dx + dy * dy)
            if (l < 1e-4f) continue
            // Direction in the frame's axes; the width runs across it.
            val u = (dx * c + dy * s) / l
            val v = (-dx * s + dy * c) / l
            sum += sqrt((sx * v) * (sx * v) + (sy * u) * (sy * u)) * l
            len += l
        }
        val k = if (len > 0f) sum / len else sqrt(sx * sy)
        return k.coerceAtLeast(0.25f)
    }

    /** The selection frame after this change (stays a rectangle: stretches follow its sides). */
    fun apply(f: Frame) = Frame(m.x(f.cx, f.cy), m.y(f.cx, f.cy), f.w * sx, f.h * sy, normAngle(f.angle + rot))

    /** Size factors (width, height) for an object turned by [objAngle]. */
    fun factorsFor(objAngle: Float): Pair<Float, Float> {
        if (sx == sy) return sx to sy
        val rel = ((objAngle - frameAngle) % 180f + 180f) % 180f
        return when {
            rel < 1f || rel > 179f -> sx to sy
            abs(rel - 90f) < 1f -> sy to sx
            else -> sqrt(sx * sy).let { it to it }
        }
    }

    companion object {
        /** Turn by [deg] around the frame's centre. */
        fun rotate(f: Frame, deg: Float) = Xform(
            Affine.translate(f.cx, f.cy).after(Affine.rotate(deg)).after(Affine.translate(-f.cx, -f.cy)),
            deg, 1f, 1f, f.angle,
        )

        /** Stretch by ([sx], [sy]) along the frame's sides, keeping the local point ([ax], [ay]) still. */
        fun scale(f: Frame, ax: Float, ay: Float, sx: Float, sy: Float): Xform {
            val local = Affine.translate(ax, ay).after(Affine.scale(sx, sy)).after(Affine.translate(-ax, -ay))
            val toWorld = f.toWorld()
            val toLocal = Affine.rotate(-f.angle).after(Affine.translate(-f.cx, -f.cy))
            return Xform(toWorld.after(local).after(toLocal), 0f, sx, sy, f.angle)
        }

        fun normAngle(a: Float): Float {
            var r = a % 360f
            if (r < 0f) r += 360f
            return if (r >= 359.995f) 0f else r
        }

        /** Within [range] degrees of a quarter turn: snaps onto it. */
        fun snap(total: Float, range: Float = 5f): Float {
            val q = Math.round(total / 90f) * 90f
            return if (abs(total - q) <= range) q else total
        }
    }
}
