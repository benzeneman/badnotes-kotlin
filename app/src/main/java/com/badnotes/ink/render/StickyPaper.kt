package com.badnotes.ink.render

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import kotlin.random.Random

/**
 * BadNotes' sticky-note designs (`sticky_note_paper.dart`): Curl, Pin, Spiral, Torn, Washi and
 * Bubble, drawn as there on a note [SIDE] wide and scaled to the note. Everything stays inside
 * the note's box (shadows included), so moving a note repaints cleanly.
 */
object StickyPaper {
    /** BadNotes' note side; its measurements are for a note this wide. */
    const val SIDE = 260f

    val names = listOf("Curl", "Pin", "Spiral", "Torn", "Washi", "Bubble")

    /** Where text starts and how much room is left under it, for a [SIDE]-wide note. */
    private val textTop = floatArrayOf(34f, 46f, 50f, 40f, 44f, 26f)
    private val textBottom = floatArrayOf(16f, 16f, 16f, 24f, 16f, 58f)
    private val ruled = booleanArrayOf(false, false, true, true, false, false)

    const val PAD_X = 16f

    fun scale(width: Float) = (width / SIDE).coerceIn(0.2f, 3f)
    fun top(style: Int, width: Float) = textTop[style.coerceIn(0, 5)] * scale(width)
    fun bottom(style: Int, width: Float) = textBottom[style.coerceIn(0, 5)] * scale(width)
    fun left(width: Float) = PAD_X * scale(width)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rule = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x21000000; strokeWidth = 1f }

    /**
     * Draws the paper of a [style] note in [color] at ([l], [t]) sized [w] × [h] (page units).
     * [lineHeight] (page units) spaces the printed lines of the ruled designs.
     */
    fun draw(canvas: Canvas, style: Int, color: Int, l: Float, t: Float, w: Float, h: Float, lineHeight: Float) = synchronized(this) {
        val k = scale(w)
        val width = w / k
        val height = h / k
        val right = width - 7f
        val bottom = height - 8f
        canvas.save()
        canvas.translate(l, t)
        canvas.scale(k, k)
        when (style.coerceIn(0, 5)) {
            0 -> { // curl: a folded-up corner, a band along the top and a strip of clear tape
                val fold = 34f
                val p = Path().apply {
                    moveTo(2f, 2f); lineTo(right, 2f); lineTo(right, bottom - fold)
                    quadTo(right - 2f, bottom - 8f, right - fold, bottom); lineTo(2f, bottom); close()
                }
                sheet(canvas, p, color, width, height)
                shade.shader = null; shade.color = 0x0D000000
                canvas.drawRect(2f, 2f, right, 28f, shade)
                val curl = Path().apply {
                    moveTo(right, bottom - fold)
                    quadTo(right - fold * 0.75f, bottom - fold * 0.85f, right - fold, bottom)
                    quadTo(right - fold * 0.15f, bottom - fold * 0.35f, right, bottom - fold)
                    close()
                }
                shade.shader = LinearGradient(right - fold, bottom - fold, right, bottom, 0xBFFFFFFF.toInt(), 0x2E000000, Shader.TileMode.CLAMP)
                canvas.drawPath(curl, shade)
                shade.shader = null; shade.color = 0x99FFFFFF.toInt()
                canvas.save(); canvas.rotate(-3f, width / 2, 14f)
                canvas.drawRect(width / 2 - 38f, 3f, width / 2 + 38f, 25f, shade)
                canvas.restore()
            }
            1 -> { // pin: a red pushpin at the top
                val cx = width / 2
                sheet(canvas, Path().apply { addRect(3f, 12f, right, bottom, Path.Direction.CW) }, color, width, height)
                shade.shader = null; shade.color = 0x33000000
                canvas.drawPath(Path().apply { moveTo(cx - 1f, 28f); rLineTo(-9f, 13f); rLineTo(10f, -8f); close() }, shade)
                shade.shader = RadialGradient(
                    cx - 12f + 0.35f * 24f, 5f + 0.3f * 24f, 0.8f * 24f,
                    intArrayOf(0xFFFF8A80.toInt(), 0xFFE53935.toInt(), 0xFF8E1C1A.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP,
                )
                canvas.drawCircle(cx, 17f, 12f, shade)
                shade.shader = null; shade.color = 0xBFFFFFFF.toInt()
                canvas.drawCircle(cx - 4f, 13f, 3f, shade)
            }
            2 -> { // spiral: rings through holes along the top
                sheet(canvas, Path().apply { addRect(3f, 13f, right, bottom, Path.Direction.CW) }, color, width, height)
                val count = ((width - 28f) / 24f).toInt().coerceAtLeast(1)
                val gap = (width - 28f) / count
                for (i in 0..count) {
                    val x = 14f + i * gap
                    shade.shader = null; shade.color = 0x59000000
                    canvas.drawCircle(x, 26f, 4.5f, shade)
                    shade.shader = LinearGradient(
                        x - 2f, 0f, x + 2f, 0f, intArrayOf(0xFF6D7178.toInt(), 0xFFECEFF1.toInt(), 0xFF6D7178.toInt()), null, Shader.TileMode.CLAMP,
                    )
                    canvas.drawRoundRect(x - 2f, 3f, x + 2f, 26f, 2f, 2f, shade)
                }
            }
            3 -> { // torn: a tear along the bottom, perforations at the top
                val p = Path().apply {
                    moveTo(3f, 10f); lineTo(right, 10f); lineTo(right, bottom - 8f)
                    val random = Random(7) // the same tear every time
                    var x = right
                    while (x > 3f) {
                        lineTo(maxOf(x - 4.5f, 3f), bottom - 8f + random.nextFloat() * 8f)
                        lineTo(maxOf(x - 9f, 3f), bottom - 8f - random.nextFloat() * 3f)
                        x -= 9f
                    }
                    close()
                }
                sheet(canvas, p, color, width, height)
                shade.shader = null; shade.color = 0x38FFFFFF
                canvas.drawRect(3f, 10f, right, 30f, shade)
                shade.color = 0x38000000
                var x = 12f
                while (x < right) { canvas.drawCircle(x, 20f, 2.5f, shade); x += 12f }
            }
            4 -> { // washi: two strips of patterned tape across the top corners
                sheet(canvas, Path().apply { addRect(8f, 8f, right - 4f, bottom - 2f, Path.Direction.CW) }, color, width, height)
                washi(canvas, 2f, 16f, -38f)
                washi(canvas, right - 66f, 16f, 38f)
            }
            else -> { // bubble: a speech bubble with a tail
                val b = bottom - 30f
                val r = 22f
                val p = Path().apply {
                    moveTo(2f + r, 2f); lineTo(right - r, 2f); quadTo(right, 2f, right, 2f + r)
                    lineTo(right, b - r); quadTo(right, b, right - r, b)
                    lineTo(82f, b); lineTo(46f, bottom); lineTo(54f, b); lineTo(2f + r, b)
                    quadTo(2f, b, 2f, b - r); lineTo(2f, 2f + r); quadTo(2f, 2f, 2f + r, 2f); close()
                }
                sheet(canvas, p, color, width, height)
            }
        }
        canvas.restore()
        if (ruled[style.coerceIn(0, 5)] && lineHeight > 0f) {
            val first = t + top(style, w) + lineHeight + 1f
            val end = t + (bottom - textBottom[style.coerceIn(0, 5)] + 6f) * k
            var y = first
            while (y < end) { canvas.drawLine(l + 16f * k, y, l + (right - 12f) * k, y, rule); y += lineHeight }
        }
    }

    /** A sheet in [color], its shadow and its shine, all following [path]. */
    private fun sheet(canvas: Canvas, path: Path, color: Int, width: Float, height: Float) {
        shade.shader = null
        shade.color = 0x14000000
        canvas.save(); canvas.translate(4f, 5f); canvas.drawPath(path, shade); canvas.restore()
        shade.color = 0x1A000000
        canvas.save(); canvas.translate(2f, 3f); canvas.drawPath(path, shade); canvas.restore()
        fill.color = color or 0xFF000000.toInt()
        canvas.drawPath(path, fill)
        shade.shader = LinearGradient(
            0f, 0f, width, height, intArrayOf(0x73FFFFFF, 0x00FFFFFF, 0x1A000000), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawPath(path, shade)
        shade.shader = null
    }

    private fun washi(canvas: Canvas, x: Float, y: Float, angle: Float) {
        canvas.save()
        canvas.rotate(angle, x + 36f, y + 10f)
        shade.shader = null
        shade.color = 0x7337474F
        canvas.drawRect(x, y, x + 72f, y + 20f, shade)
        shade.color = 0x73FFFFFF
        var i = 0
        while (i < 8) { canvas.drawRect(x + i * 9f, y, x + i * 9f + 9f, y + 20f, shade); i += 2 }
        canvas.restore()
    }
}
