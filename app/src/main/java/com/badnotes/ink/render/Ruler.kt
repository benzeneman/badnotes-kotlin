package com.badnotes.ink.render

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The ruler (GoodNotes / the Flutter app): a strip of frosted glass lying on the screen. It stays
 * put while the page scrolls; one finger moves it, two fingers turn it, and so does its round
 * knob. A pen, pencil or highlighter stroke that starts close to one of its long edges follows
 * that edge, and the length drawn shows in a pill. Marks are in real units of the page (1 unit
 * = 1/72 inch), so they grow with the zoom like the paper does.
 *
 * Main thread changes it; the render thread draws it ([draw]), so every field is read once.
 */
class Ruler(private val density: Float) {
    @Volatile var shown = false
    @Volatile var cx = 0f
    @Volatile var cy = 0f
    @Volatile private var rawAngle = 0f
    /** Length of the last line drawn along an edge, page units; null = none shown. */
    @Volatile var measured: Float? = null
    /** Pill unit: inches instead of cm. */
    @Volatile var inches = false

    val thickness get() = THICKNESS_DP * density
    private val snapReach get() = SNAP_DP * density
    private val knobRadius get() = KNOB_DP * density
    private val knobDistance get() = KNOB_DISTANCE_DP * density

    /** Radians; sticks to multiples of 45° within 1.1° of one. */
    val angle: Float
        get() {
            val step = (PI / 4).toFloat()
            val nearest = (rawAngle / step).roundToInt() * step
            return if (abs(rawAngle - nearest) < 1.1f * PI.toFloat() / 180f) nearest else rawAngle
        }

    /** Degrees shown, 0..179. */
    val degrees: Int get() = ((Math.toDegrees(angle.toDouble()).roundToInt() % 180) + 180) % 180

    fun show(width: Int, height: Int) {
        if (cx == 0f && cy == 0f) { cx = width / 2f; cy = height * 0.45f }
        shown = true
    }

    fun centerOn(width: Int, height: Int) { cx = width / 2f; cy = height / 2f; measured = null }

    fun setDegrees(d: Float) { rawAngle = Math.toRadians(d.toDouble()).toFloat(); measured = null }

    fun move(dx: Float, dy: Float, turn: Float) {
        cx += dx; cy += dy
        rawAngle += turn
        measured = null
    }

    /** Let go: the angle settles on whole multiples of 5° (as GoodNotes does). */
    fun settle() {
        val deg = Math.toDegrees(angle.toDouble())
        rawAngle = Math.toRadians((deg / 5.0).roundToInt() * 5.0).toFloat()
    }

    private fun dirX() = cos(angle)
    private fun dirY() = sin(angle)

    private fun signedDistance(x: Float, y: Float): Float {
        val a = angle
        return (x - cx) * -sin(a) + (y - cy) * cos(a)
    }

    fun contains(x: Float, y: Float) = shown && abs(signedDistance(x, y)) <= thickness / 2f

    fun knobX() = cx + dirX() * knobDistance
    fun knobY() = cy + dirY() * knobDistance

    fun knobContains(x: Float, y: Float) = shown && hypot(x - knobX(), y - knobY()) <= knobRadius + 8f * density

    /** The edge (1 or -1) a stroke starting at (x, y) follows, or 0 if it is too far. */
    fun edgeNear(x: Float, y: Float): Int {
        if (!shown) return 0
        val d = signedDistance(x, y)
        val gap = abs(d) - thickness / 2f
        if (gap < 0f || gap > snapReach) return 0
        return if (d > 0f) 1 else -1
    }

    /** (x, y) moved onto [edge]; written to [out] (screen pixels). */
    fun project(x: Float, y: Float, edge: Int, out: FloatArray, outset: Float = 0f) {
        val a = angle
        val dx = cos(a); val dy = sin(a)
        val along = (x - cx) * dx + (y - cy) * dy
        val half = (thickness / 2f + outset) * edge
        out[0] = cx + dx * along - sin(a) * half
        out[1] = cy + dy * along + cos(a) * half
    }

    fun angleTo(x: Float, y: Float) = atan2(y - cy, x - cx)

    // ---------------- drawing (render thread) ----------------

    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x4D000000 }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgeLight = Paint().apply { color = 0xFFFFFFFF.toInt(); strokeWidth = 1f }
    private val edgeDark = Paint().apply { color = 0x40000000; strokeWidth = 1f }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1C1C1E.toInt(); strokeWidth = 1f }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1C1C1E.toInt() }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val pillShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x29000000 }
    private val knobFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val knobRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x8A000000.toInt() }
    private val rect = RectF()
    private var blurFor = 0f

    fun draw(canvas: Canvas, view: ViewState) {
        if (!shown) return
        val d = density
        if (blurFor != d) {
            blurFor = d
            shadow.maskFilter = BlurMaskFilter(7f * d, BlurMaskFilter.Blur.NORMAL)
            pillShadow.maskFilter = BlurMaskFilter(3f * d, BlurMaskFilter.Blur.NORMAL)
            text.textSize = 11f * d
            knobRing.strokeWidth = 1.5f * d
        }
        val x = cx; val y = cy; val a = angle
        val half = thickness / 2f
        val reach = maxOf(view.width, view.height) * 1.5f
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(Math.toDegrees(a.toDouble()).toFloat())
        // Glass lifted off the page: a soft shadow below, a white frost, a bright top edge.
        canvas.save()
        rect.set(-reach, -half, reach, half)
        canvas.clipOutRect(rect)
        rect.offset(0f, 6f * d)
        canvas.drawRect(rect, shadow)
        canvas.restore()
        rect.set(-reach, -half, reach, half)
        body.shader = LinearGradient(0f, -half, 0f, half, 0x8CFFFFFF.toInt(), 0x5CEFF4FF, Shader.TileMode.CLAMP)
        canvas.drawRect(rect, body)
        canvas.drawLine(-reach, -half + 0.5f, reach, -half + 0.5f, edgeLight)
        canvas.drawLine(-reach, half - 0.5f, reach, half - 0.5f, edgeDark)
        // cm along the top edge, inches along the bottom, in the page's real size at this zoom.
        val perCm = view.scale * 72f / 2.54f
        val perIn = view.scale * 72f
        marks(canvas, half, reach, perCm, 10, -1f, "cm")
        marks(canvas, half, reach, perIn, 8, 1f, "in")
        canvas.restore()

        // Readings stay upright.
        pill(canvas, x, y, "$degrees°", 15f, 0xFF2D3260.toInt())
        measured?.let { m ->
            val label = if (inches) "%.2f in".format(m / 72f) else "%.1f cm".format(m / 72f * 2.54f)
            pill(canvas, x, y + 26f * d, label, 13f, 0xFF1C1C1E.toInt())
        }
        val kx = knobX(); val ky = knobY(); val kr = knobRadius
        canvas.drawCircle(kx, ky, kr, knobFill)
        canvas.drawCircle(kx, ky, kr, knobRing)
        // Two arrows round the knob: it turns the ruler.
        knobRing.style = Paint.Style.STROKE
        rect.set(kx - kr * 0.5f, ky - kr * 0.5f, kx + kr * 0.5f, ky + kr * 0.5f)
        canvas.drawArc(rect, 200f, 120f, false, knobRing)
        canvas.drawArc(rect, 20f, 120f, false, knobRing)
    }

    private fun marks(canvas: Canvas, half: Float, reach: Float, unit: Float, perUnit: Int, edge: Float, suffix: String) {
        val d = density
        val spacing = unit / perUnit
        // Too dense to read when zoomed far out: only the halves and whole units.
        val every = if (spacing < 3f * d) (if (spacing * perUnit / 2 < 3f * d) perUnit else perUnit / 2) else 1
        val count = (reach / spacing).toInt() + 1
        var i = -count
        while (i <= count) {
            if (i % every == 0) {
                val px = i * spacing
                val long = i % perUnit == 0
                val len = (if (long) 16f else if (i % (perUnit / 2) == 0) 11f else 6f) * d
                canvas.drawLine(px, edge * half, px, edge * (half - len), tick)
                if (long && i != 0) {
                    val label = (abs(i) / perUnit).toString()
                    val w = text.measureText(label)
                    val ty = if (edge > 0) half - len - 3f * d else -half + len + text.textSize
                    canvas.drawText(label, px - w / 2f, ty, text)
                }
            }
            i++
        }
        val ty = if (edge > 0) half - 18f * d else -half + 16f * d + text.textSize
        canvas.drawText(suffix, 4f * d, ty, text)
    }

    private fun pill(canvas: Canvas, x: Float, y: Float, label: String, size: Float, color: Int) {
        val d = density
        val old = text.textSize
        text.textSize = size * d
        text.color = color
        val w = text.measureText(label) + 14f * d
        val h = text.textSize + 6f * d
        rect.set(x - w / 2f, y - h / 2f, x + w / 2f, y + h / 2f)
        rect.offset(0f, d)
        canvas.drawRoundRect(rect, 10f * d, 10f * d, pillShadow)
        rect.offset(0f, -d)
        canvas.drawRoundRect(rect, 10f * d, 10f * d, pillPaint)
        canvas.drawText(label, x - w / 2f + 7f * d, y + text.textSize * 0.35f, text)
        text.textSize = old
        text.color = 0xFF1C1C1E.toInt()
    }

    companion object {
        /** Flutter's sizes (logical px ≈ dp). */
        const val THICKNESS_DP = 90f
        const val SNAP_DP = 40f
        const val KNOB_DP = 18f
        const val KNOB_DISTANCE_DP = 130f

        /** Tools that follow the ruler. */
        val FOLLOWS = setOf(
            com.badnotes.ink.model.Tool.FOUNTAIN, com.badnotes.ink.model.Tool.BALL, com.badnotes.ink.model.Tool.PENCIL,
            com.badnotes.ink.model.Tool.BRUSH, com.badnotes.ink.model.Tool.HIGHLIGHTER, com.badnotes.ink.model.Tool.CALLIGRAPHY,
        )
    }
}
