package com.badnotes.ink.render

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import com.badnotes.ink.model.FloatArrayList
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page

/**
 * The laser pointer (as in the Flutter app and GoodNotes): a glowing line, or just a dot under
 * the pen, for showing things. Never saved, never in a recording. Lines stay while the pen keeps
 * going; once it has rested for [holdMs] they all fade out together (120 ms); the pen coming back
 * mid-fade brings them back in full.
 *
 * Points are kept in page units, so the lines stay on what they point at while the page scrolls;
 * they are drawn the same width on screen at any zoom. Main thread writes, render thread draws.
 */
class LaserPointer {
    private class Trail(val page: Page) {
        val pts = FloatArrayList(64)
    }

    private val lock = Any()
    private val trails = ArrayList<Trail>()
    private var current: Trail? = null
    private var dotPage: Page? = null
    private var dotX = 0f
    private var dotY = 0f
    private var opacity = 1f
    private var lastActivity = 0L
    private var down = false

    // Settings (copied from the tool state when it changes).
    @Volatile var dotMode = false
    @Volatile var color = 0xFFF44336.toInt()
    @Volatile var glow = true
    @Volatile var holdMs = 1000L

    val showing: Boolean get() = synchronized(lock) { down || trails.isNotEmpty() || dotPage != null }

    fun down(page: Page, x: Float, y: Float, now: Long) = synchronized(lock) {
        down = true
        lastActivity = now
        opacity = 1f
        if (dotMode) {
            dotPage = page; dotX = x; dotY = y
        } else {
            val t = Trail(page)
            t.pts.add(x, y)
            trails += t
            current = t
        }
    }

    fun move(x: Float, y: Float, now: Long) = synchronized(lock) {
        lastActivity = now
        if (dotMode) {
            dotX = x; dotY = y
        } else current?.let { t ->
            val n = t.pts.size
            // Skip points closer than a fraction of a unit: the path stays light.
            if (n >= 2) {
                val dx = x - t.pts.get(n - 2); val dy = y - t.pts.get(n - 1)
                if (dx * dx + dy * dy < 0.09f) return@synchronized
            }
            t.pts.add(x, y)
        }
    }

    fun up(now: Long) = synchronized(lock) {
        down = false
        lastActivity = now
        current = null
        // The dot goes with the pen.
        dotPage = null
    }

    /** The touch became a pinch: its line goes at once. */
    fun cancel() = synchronized(lock) {
        down = false
        current?.let { trails.remove(it) }
        current = null
        dotPage = null
    }

    fun clear() = synchronized(lock) {
        trails.clear(); current = null; dotPage = null; down = false; opacity = 1f
    }

    /**
     * Advances the fade at [now]. Returns -1 when nothing shows any more, 0 to be called again
     * next frame (fading), or how many ms to wait before calling again (resting).
     */
    fun step(now: Long): Long = synchronized(lock) {
        if (down) { opacity = 1f; return 0L }
        if (trails.isEmpty()) return -1L
        val rest = now - lastActivity
        if (rest < holdMs) {
            opacity = 1f
            return holdMs - rest
        }
        val f = (rest - holdMs) / FADE_MS.toFloat()
        if (f >= 1f) {
            trails.clear()
            opacity = 1f
            return -1L
        }
        // 7 steps of 16 ms, like the Flutter app.
        opacity = 1f - (kotlin.math.floor(f * FADE_STEPS) / FADE_STEPS)
        return 0L
    }

    private val m = Matrix()
    private val path = Path()
    private val pt = FloatArray(2)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private var blur: BlurMaskFilter? = null
    private var blurRadius = 0f

    /** Draws on the screen canvas; [sizePx] is the line's size on screen (10 dp). */
    fun draw(canvas: Canvas, view: ViewState, doc: NoteDocument, sizePx: Float) {
        synchronized(lock) {
            val c = color
            val o = opacity
            for (t in trails) {
                val n = t.pts.size / 2
                if (n == 0) continue
                view.pageToScreen(doc, t.page, m)
                path.rewind()
                var px = 0f; var py = 0f
                for (i in 0 until n) {
                    pt[0] = t.pts.get(2 * i); pt[1] = t.pts.get(2 * i + 1)
                    m.mapPoints(pt)
                    if (i == 0) path.moveTo(pt[0], pt[1])
                    else path.quadTo(px, py, (px + pt[0]) / 2f, (py + pt[1]) / 2f)
                    px = pt[0]; py = pt[1]
                }
                path.lineTo(px, py)
                if (n == 1) path.lineTo(px + 0.01f, py)
                // A soft glow over a few widths (like light), a thin edge, the core, a white centre.
                if (glow) {
                    band(canvas, c, 4.2f * sizePx, 0.05f * o)
                    band(canvas, c, 3.0f * sizePx, 0.08f * o)
                    band(canvas, c, 2.1f * sizePx, 0.13f * o)
                }
                band(canvas, c, 1.45f * sizePx, 0.22f * o)
                band(canvas, c, 0.75f * sizePx, o)
                band(canvas, 0xFFFFFFFF.toInt(), 0.28f * sizePx, 0.85f * o)
            }
            val dp = dotPage ?: return
            view.pageToScreen(doc, dp, m)
            pt[0] = dotX; pt[1] = dotY
            m.mapPoints(pt)
            val r = sizePx * 0.5f
            if (blur == null || blurRadius != r) {
                blurRadius = r
                blur = BlurMaskFilter(r * 0.6f, BlurMaskFilter.Blur.SOLID)
            }
            fill.color = c
            fill.maskFilter = blur
            canvas.drawCircle(pt[0], pt[1], r, fill)
            fill.maskFilter = null
            fill.color = 0xDDFFFFFF.toInt()
            canvas.drawCircle(pt[0], pt[1], r * 0.45f, fill)
        }
    }

    private fun band(canvas: Canvas, color: Int, width: Float, alpha: Float) {
        line.color = (color and 0x00FFFFFF) or ((alpha.coerceIn(0f, 1f) * 255).toInt() shl 24)
        line.strokeWidth = width
        canvas.drawPath(path, line)
    }

    companion object {
        const val FADE_MS = 112L
        private const val FADE_STEPS = 7f

        /** Laser colours: red, orange, yellow, green, blue, purple. */
        val colors = listOf(
            0xFFF44336.toInt(), 0xFFFF9800.toInt(), 0xFFFFEB3B.toInt(),
            0xFF4CAF50.toInt(), 0xFF2196F3.toInt(), 0xFF9C27B0.toInt(),
        )
        /** "Stays for" choices, ms. */
        val holds = listOf(300L, 1000L, 3000L, 5000L)
    }
}
