package com.badnotes.ink.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint

/**
 * Tape patterns, made in code. Each texture is fully opaque, white with grey marks: the tape
 * brush multiplies it with the tape colour (MODULATE), so the pattern shows as a darker shade
 * of the tape and the tape stays opaque (it still hides what is under it).
 * One tile spans the tape's width, so patterns scale with the tape.
 */
object TapePatterns {
    /** Pattern names in palette order; index 0 is solid (no texture). */
    val names = listOf("Solid", "Stripes", "Dots", "Grid")

    fun id(pattern: Int) = "bn-tape-$pattern"

    private const val SIZE = 64
    private val cache = arrayOfNulls<Bitmap>(names.size)

    fun get(clientTextureId: String): Bitmap? {
        if (!clientTextureId.startsWith("bn-tape-")) return null
        val i = clientTextureId.removePrefix("bn-tape-").toIntOrNull() ?: return null
        if (i !in 1 until names.size) return null
        synchronized(cache) { return cache[i] ?: make(i).also { cache[i] = it } }
    }

    private fun make(pattern: Int): Bitmap {
        val b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFFFFFFFF.toInt())
        val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB8B8B8.toInt() }
        val s = SIZE.toFloat()
        when (pattern) {
            1 -> { // diagonal stripes, drawn past the edges so the tile repeats without a seam
                mark.strokeWidth = s * 0.16f
                var x = -s
                while (x <= s * 2) { c.drawLine(x, s, x + s, 0f, mark); x += s / 2 }
            }
            2 -> { // dots on a staggered grid
                val r = s * 0.1f
                for ((x, y) in listOf(0.25f to 0.25f, 0.75f to 0.75f)) c.drawCircle(x * s, y * s, r, mark)
            }
            3 -> { // grid lines
                mark.strokeWidth = s * 0.06f
                c.drawLine(0f, s / 2, s, s / 2, mark)
                c.drawLine(s / 2, 0f, s / 2, s, mark)
            }
        }
        return b
    }
}
