package com.badnotes.ink.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.badnotes.ink.model.Bounds

/**
 * Built-in stickers, drawn as vectors (sharp at any zoom). Each is drawn in its own base box
 * ([Sticker.w] x [Sticker.h] units) scaled to the object's bounds. Paints are made per call:
 * tile workers draw stickers on several threads at once.
 */
object Stickers {

    class Sticker(val name: String, val w: Float, val h: Float, val draw: (Canvas, Paint) -> Unit)

    private fun fill(p: Paint, color: Int) = p.apply { reset(); isAntiAlias = true; style = Paint.Style.FILL; this.color = color }

    private fun stroke(p: Paint, color: Int, width: Float) = p.apply {
        reset(); isAntiAlias = true; style = Paint.Style.STROKE; this.color = color; strokeWidth = width
        strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    private fun poly(vararg xy: Float) = Path().apply {
        moveTo(xy[0], xy[1])
        var i = 2
        while (i < xy.size) { lineTo(xy[i], xy[i + 1]); i += 2 }
        close()
    }

    /** Text centred at (cx, cy), shrunk to fit [maxWidth]. */
    private fun text(c: Canvas, p: Paint, s: String, cx: Float, cy: Float, size: Float, maxWidth: Float, color: Int) {
        p.reset()
        p.isAntiAlias = true
        p.flags = p.flags or Paint.LINEAR_TEXT_FLAG or Paint.SUBPIXEL_TEXT_FLAG
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        p.color = color
        p.textSize = size
        val w = p.measureText(s)
        if (w > maxWidth) p.textSize = size * maxWidth / w
        c.drawText(s, cx, cy - (p.ascent() + p.descent()) / 2f, p)
    }

    private fun badge(c: Canvas, p: Paint, color: Int) = c.drawCircle(50f, 50f, 46f, fill(p, color))

    private fun label(caption: String, color: Int, ink: Int = 0xFFFFFFFF.toInt()) = Sticker(caption.lowercase().replace(' ', '_'), 200f, 70f) { c, p ->
        c.drawRoundRect(4f, 4f, 196f, 66f, 18f, 18f, fill(p, color))
        text(c, p, caption, 100f, 35f, 34f, 170f, ink)
    }

    private fun washi(name: String, color: Int, dots: Boolean) = Sticker(name, 220f, 56f) { c, p ->
        // Torn-looking ends: small zigzags.
        val body = Path().apply {
            moveTo(6f, 0f); lineTo(214f, 0f)
            var y = 0f; var right = true
            while (y < 56f) { lineTo(if (right) 220f else 212f, y + 7f); y += 7f; right = !right }
            lineTo(6f, 56f)
            y = 56f; right = true
            while (y > 0f) { lineTo(if (right) 0f else 8f, y - 7f); y -= 7f; right = !right }
            close()
        }
        c.drawPath(body, fill(p, color))
        c.save()
        c.clipPath(body)
        val mark = fill(p, 0x66FFFFFF)
        if (dots) {
            var x = 14f
            while (x < 220f) { c.drawCircle(x, 16f, 5f, mark); c.drawCircle(x + 14f, 40f, 5f, mark); x += 28f }
        } else {
            stroke(p, 0x59FFFFFF, 7f)
            var x = -40f
            while (x < 240f) { c.drawLine(x, 56f, x + 40f, 0f, p); x += 22f }
        }
        c.restore()
    }

    /** BadNotes' 28 stickers: what the picker offers. */
    val all: List<Sticker> = StickerArt.all.map { (name, svg) ->
        val art by lazy { SvgMini(svg) }
        Sticker("bn_" + name.lowercase().replace(' ', '_').replace("+", "plus"), 120f, 120f) { c, p -> art.draw(c, p) }
    }

    /** This app's first stickers: no longer offered, still drawn where they were put. */
    private val older: List<Sticker> = listOf(
        Sticker("check", 100f, 100f) { c, p ->
            badge(c, p, 0xFF43A047.toInt())
            c.drawPath(Path().apply { moveTo(28f, 52f); lineTo(44f, 68f); lineTo(74f, 36f) }, stroke(p, 0xFFFFFFFF.toInt(), 10f))
        },
        Sticker("cross", 100f, 100f) { c, p ->
            badge(c, p, 0xFFE53935.toInt())
            stroke(p, 0xFFFFFFFF.toInt(), 10f)
            c.drawLine(34f, 34f, 66f, 66f, p)
            c.drawLine(66f, 34f, 34f, 66f, p)
        },
        Sticker("star", 100f, 100f) { c, p ->
            val star = Path()
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) 46f else 19f
                val a = Math.toRadians(-90.0 + i * 36.0)
                val x = 50f + r * kotlin.math.cos(a).toFloat()
                val y = 54f + r * kotlin.math.sin(a).toFloat()
                if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
            }
            star.close()
            c.drawPath(star, fill(p, 0xFFFFC83D.toInt()))
            c.drawPath(star, stroke(p, 0xFF8A5A00.toInt(), 3f))
        },
        Sticker("heart", 100f, 100f) { c, p ->
            val heart = Path().apply {
                moveTo(50f, 88f)
                cubicTo(10f, 60f, 4f, 30f, 26f, 18f)
                cubicTo(38f, 12f, 50f, 22f, 50f, 32f)
                cubicTo(50f, 22f, 62f, 12f, 74f, 18f)
                cubicTo(96f, 30f, 90f, 60f, 50f, 88f)
                close()
            }
            c.drawPath(heart, fill(p, 0xFFE53950.toInt()))
        },
        Sticker("arrow", 100f, 60f) { c, p ->
            c.drawPath(poly(6f, 22f, 58f, 22f, 58f, 6f, 94f, 30f, 58f, 54f, 58f, 38f, 6f, 38f), fill(p, 0xFF1E88E5.toInt()))
        },
        Sticker("warning", 100f, 100f) { c, p ->
            val tri = poly(50f, 8f, 95f, 88f, 5f, 88f)
            c.drawPath(tri, fill(p, 0xFFFB8C00.toInt()))
            c.drawPath(tri, stroke(p, 0xFFFB8C00.toInt(), 8f))
            fill(p, 0xFFFFFFFF.toInt())
            c.drawRoundRect(45f, 34f, 55f, 64f, 4f, 4f, p)
            c.drawCircle(50f, 75f, 5.5f, p)
        },
        Sticker("question", 100f, 100f) { c, p ->
            badge(c, p, 0xFF7E57C2.toInt())
            text(c, p, "?", 50f, 50f, 64f, 80f, 0xFFFFFFFF.toInt())
        },
        Sticker("pin", 100f, 100f) { c, p ->
            c.drawLine(50f, 50f, 50f, 95f, stroke(p, 0xFF757575.toInt(), 5f))
            c.drawCircle(50f, 34f, 27f, fill(p, 0xFFE53935.toInt()))
            c.drawCircle(41f, 25f, 7f, fill(p, 0x66FFFFFF))
        },
        Sticker("bulb", 100f, 100f) { c, p ->
            c.drawCircle(50f, 40f, 30f, fill(p, 0xFFFFD54F.toInt()))
            c.drawCircle(50f, 40f, 30f, stroke(p, 0xFFF9A825.toInt(), 3f))
            fill(p, 0xFF9E9E9E.toInt())
            c.drawRoundRect(38f, 68f, 62f, 86f, 4f, 4f, p)
            c.drawLine(38f, 76f, 62f, 76f, stroke(p, 0xFF757575.toInt(), 2f))
            stroke(p, 0xFFF9A825.toInt(), 4f)
            c.drawLine(50f, 2f, 50f, 7f, p)
            c.drawLine(12f, 40f, 17f, 40f, p)
            c.drawLine(83f, 40f, 88f, 40f, p)
        },
        Sticker("flag", 100f, 100f) { c, p ->
            c.drawRoundRect(14f, 6f, 21f, 96f, 3f, 3f, fill(p, 0xFF6D4C41.toInt()))
            c.drawPath(poly(21f, 10f, 88f, 10f, 72f, 31f, 88f, 52f, 21f, 52f), fill(p, 0xFFE53935.toInt()))
        },
        Sticker("bubble", 100f, 90f) { c, p ->
            val b = Path().apply {
                addRoundRect(6f, 6f, 94f, 64f, 16f, 16f, Path.Direction.CW)
                op(poly(28f, 60f, 24f, 86f, 48f, 60f), Path.Op.UNION)
            }
            c.drawPath(b, fill(p, 0xFFFFFFFF.toInt()))
            c.drawPath(b, stroke(p, 0xFF37474F.toInt(), 3.5f))
        },
        Sticker("clock", 100f, 100f) { c, p ->
            c.drawCircle(50f, 50f, 42f, fill(p, 0xFFFFFFFF.toInt()))
            c.drawCircle(50f, 50f, 42f, stroke(p, 0xFF37474F.toInt(), 6f))
            c.drawLine(50f, 50f, 50f, 24f, stroke(p, 0xFF37474F.toInt(), 6f))
            c.drawLine(50f, 50f, 68f, 58f, p)
        },
        label("IMPORTANT", 0xFFE53935.toInt()),
        label("TO DO", 0xFF1E88E5.toInt()),
        label("EXAM", 0xFF7E57C2.toInt()),
        label("DONE", 0xFF43A047.toInt()),
        label("NOTE", 0xFFFFD54F.toInt(), ink = 0xFF3E2723.toInt()),
        washi("washi_pink", 0xC8F48FB1.toInt(), dots = false),
        washi("washi_blue", 0xC864B5F6.toInt(), dots = true),
        washi("washi_green", 0xC881C784.toInt(), dots = false),
    )

    private val byName = (all + older).associateBy { it.name }

    operator fun get(name: String): Sticker? = byName[name]

    /** Draws sticker [name] filling [b] (canvas in page units, or pixels for previews). */
    fun draw(canvas: Canvas, name: String, b: Bounds) {
        val s = byName[name] ?: return
        canvas.save()
        canvas.translate(b.left, b.top)
        canvas.scale(b.width / s.w, b.height / s.h)
        s.draw(canvas, Paint())
        canvas.restore()
    }
}
