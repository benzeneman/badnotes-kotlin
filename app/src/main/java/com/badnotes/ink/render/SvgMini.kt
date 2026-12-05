package com.badnotes.ink.render

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.PathParser

/**
 * Draws the small SVG subset BadNotes' stickers use: path, circle, ellipse, rect (rx), text and
 * g (fill, stroke and stroke style passed down), with fill/stroke opacity, round caps and joins,
 * dashes and rotate/translate transforms. Parsed once into draw steps.
 */
class SvgMini(svg: String) {
    private class Style(
        val fill: Int?, val stroke: Int?, val strokeWidth: Float, val cap: Paint.Cap, val join: Paint.Join,
        val dash: FloatArray?,
    )

    private class Step(val path: Path?, val text: String?, val x: Float, val y: Float, val size: Float, val bold: Boolean,
                       val anchor: Paint.Align, val style: Style, val rotate: FloatArray?, val translate: FloatArray?)

    private val steps = ArrayList<Step>()

    init {
        val stack = ArrayDeque<Map<String, String>>()
        stack.addLast(emptyMap())
        val tag = Regex("""<(/?)(\w+)([^>]*?)(/?)>([^<]*)""")
        for (m in tag.findAll(svg)) {
            val closing = m.groupValues[1] == "/"
            val name = m.groupValues[2]
            val attrs = parseAttrs(m.groupValues[3])
            val selfClosing = m.groupValues[4] == "/"
            if (name == "g") {
                if (closing) { if (stack.size > 1) stack.removeLast() } else if (!selfClosing) stack.addLast(stack.last() + attrs)
                continue
            }
            if (closing) continue
            val a = stack.last().filterKeys { it in INHERITED } + attrs
            fun f(k: String, d: Float = 0f) = a[k]?.trim()?.toFloatOrNull() ?: d
            val path: Path? = when (name) {
                "path" -> a["d"]?.let { runCatching { PathParser.createPathFromPathData(it) }.getOrNull() }
                "circle" -> Path().apply { addCircle(f("cx"), f("cy"), f("r"), Path.Direction.CW) }
                "ellipse" -> Path().apply { addOval(RectF(f("cx") - f("rx"), f("cy") - f("ry"), f("cx") + f("rx"), f("cy") + f("ry")), Path.Direction.CW) }
                "rect" -> Path().apply {
                    val rx = f("rx", f("ry"))
                    addRoundRect(RectF(f("x"), f("y"), f("x") + f("width"), f("y") + f("height")), rx, rx, Path.Direction.CW)
                }
                else -> null
            }
            val text = if (name == "text") m.groupValues[5].trim().takeIf { it.isNotEmpty() } else null
            if (path == null && text == null) continue
            val style = Style(
                fill = color(a["fill"] ?: "#000000", a["fill-opacity"]?.toFloatOrNull() ?: 1f),
                stroke = a["stroke"]?.let { color(it, a["stroke-opacity"]?.toFloatOrNull() ?: 1f) },
                strokeWidth = f("stroke-width", 1f),
                cap = when (a["stroke-linecap"]) { "round" -> Paint.Cap.ROUND; "square" -> Paint.Cap.SQUARE; else -> Paint.Cap.BUTT },
                join = when (a["stroke-linejoin"]) { "round" -> Paint.Join.ROUND; "bevel" -> Paint.Join.BEVEL; else -> Paint.Join.MITER },
                dash = a["stroke-dasharray"]?.split(' ', ',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size >= 2 }?.toFloatArray(),
            )
            val tr = a["transform"].orEmpty()
            val rotate = Regex("""rotate\(([^)]*)\)""").find(tr)?.groupValues?.get(1)?.split(' ', ',')?.mapNotNull { it.toFloatOrNull() }?.toFloatArray()
            val translate = Regex("""translate\(([^)]*)\)""").find(tr)?.groupValues?.get(1)?.split(' ', ',')?.mapNotNull { it.toFloatOrNull() }?.toFloatArray()
            steps += Step(
                path, text, f("x"), f("y"), f("font-size", 16f), a["font-weight"] == "bold",
                when (a["text-anchor"]) { "middle" -> Paint.Align.CENTER; "end" -> Paint.Align.RIGHT; else -> Paint.Align.LEFT },
                style, rotate, translate,
            )
        }
    }

    fun draw(c: Canvas, p: Paint) {
        for (s in steps) {
            c.save()
            s.translate?.let { c.translate(it.getOrElse(0) { 0f }, it.getOrElse(1) { 0f }) }
            s.rotate?.let { c.rotate(it[0], it.getOrElse(1) { 0f }, it.getOrElse(2) { 0f }) }
            if (s.text != null) {
                p.reset(); p.isAntiAlias = true
                p.typeface = if (s.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                p.textSize = s.size; p.textAlign = s.anchor
                s.style.fill?.let { p.color = it; c.drawText(s.text, s.x, s.y, p) }
            } else if (s.path != null) {
                s.style.fill?.let {
                    p.reset(); p.isAntiAlias = true; p.style = Paint.Style.FILL; p.color = it
                    c.drawPath(s.path, p)
                }
                s.style.stroke?.let {
                    p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.color = it
                    p.strokeWidth = s.style.strokeWidth; p.strokeCap = s.style.cap; p.strokeJoin = s.style.join
                    s.style.dash?.let { d -> p.pathEffect = DashPathEffect(d, 0f) }
                    c.drawPath(s.path, p)
                }
            }
            c.restore()
        }
    }

    private companion object {
        val INHERITED = setOf("fill", "fill-opacity", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin", "stroke-opacity")

        fun parseAttrs(s: String): Map<String, String> =
            Regex("""([\w-]+)="([^"]*)"""").findAll(s).associate { it.groupValues[1] to it.groupValues[2] }

        /** "#rgb"/"#rrggbb" or "none" (null), with [opacity]. */
        fun color(v: String, opacity: Float): Int? {
            val t = v.trim()
            if (t == "none" || !t.startsWith("#")) return null
            var hex = t.substring(1)
            if (hex.length == 3) hex = hex.map { "$it$it" }.joinToString("")
            val rgb = hex.toLongOrNull(16)?.toInt() ?: return null
            return (rgb and 0xFFFFFF) or ((opacity.coerceIn(0f, 1f) * 255f).toInt() shl 24)
        }
    }
}
