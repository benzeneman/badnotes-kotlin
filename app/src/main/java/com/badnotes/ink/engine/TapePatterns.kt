package com.badnotes.ink.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Tape patterns, made in code. Each texture is fully opaque, white with grey marks: the tape
 * brush multiplies it with the tape colour (MODULATE), so the pattern shows as a darker shade
 * of the tape and the tape stays opaque (it still hides what is under it).
 * One tile spans the tape's width, so patterns scale with the tape.
 */
object TapePatterns {
    /**
     * Pattern names in palette order (BadNotes' `TapePattern`); index 0 is solid (no texture).
     * The first four keep their numbers, which saved tape refers to.
     */
    val names = listOf(
        "Solid", "Stripes", "Dots", "Grid", "Chevrons", "Checks", "Hearts", "Stars", "Waves",
        "Zigzag", "Plaid", "Polka", "Flowers", "Moons", "Triangles", "Washi", "Confetti",
    )

    /** The panel shows these first (BadNotes `Tape.defaultPatterns`); the rest under "More patterns". */
    val defaults = listOf(0, 1, 2, 3)

    fun id(pattern: Int) = "bn-tape-$pattern"

    private const val SIZE = 96
    private val cache = arrayOfNulls<Bitmap>(names.size)

    fun get(clientTextureId: String): Bitmap? {
        if (!clientTextureId.startsWith("bn-tape-")) return null
        val i = clientTextureId.removePrefix("bn-tape-").toIntOrNull() ?: return null
        if (isCustom(i)) return customBitmap(i)
        if (i !in 1 until names.size) return null
        synchronized(cache) { return cache[i] ?: make(i).also { cache[i] = it } }
    }

    // ---- custom tape: the user's doodle (older ones: a picture from the gallery, used as the tape itself) ----

    /** Custom tapes are numbered from here, far past the made-in-code patterns. */
    const val CUSTOM_BASE = 1000

    fun isCustom(pattern: Int) = pattern >= CUSTOM_BASE

    /** Doodle tapes (BadNotes "Draw your own pattern") are numbered from here. */
    const val DOODLE_BASE = 5000

    /** A tape made from a picture: the picture is the tape. A doodle tape is a pattern, shaded into the colour. */
    fun isPicture(pattern: Int) = pattern in CUSTOM_BASE until DOODLE_BASE

    /**
     * BadNotes' custom tape: the user's doodle ([lines], points from -0.5 to 0.5 across a square)
     * repeated along the tape. Drawn once into a tile like the other patterns (grey marks on white,
     * shaded into the tape's colour) and kept in the app. Returns its pattern number, or null.
     */
    fun saveDoodle(context: Context, lines: List<List<android.graphics.PointF>>): Int? {
        if (lines.isEmpty()) return null
        val d = dir ?: File(context.filesDir, "tapes").also { dir = it }
        d.mkdirs()
        val s = CUSTOM_SIZE.toFloat()
        val tile = Bitmap.createBitmap(CUSTOM_SIZE, CUSTOM_SIZE, Bitmap.Config.ARGB_8888)
        Canvas(tile).apply {
            drawColor(0xFFFFFFFF.toInt())
            // BadNotes stamps a doodle 0.9 of the tape wide, a little apart from the next
            val k = s * 0.82f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF9E9E9E.toInt(); style = Paint.Style.STROKE
                strokeWidth = k * 0.09f * 0.85f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            }
            for (line in lines) {
                val pts = line.map { (it.x * k + s / 2) to (it.y * k + s / 2) }
                if (pts.size == 1) {
                    p.style = Paint.Style.FILL
                    drawCircle(pts[0].first, pts[0].second, p.strokeWidth / 2, p)
                    p.style = Paint.Style.STROKE
                    continue
                }
                val path = android.graphics.Path()
                pts.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                drawPath(path, p)
            }
        }
        val used = d.listFiles().orEmpty().mapNotNull { it.nameWithoutExtension.toIntOrNull() }
        val n = (used.filter { it >= DOODLE_BASE }.maxOrNull()?.plus(1) ?: DOODLE_BASE)
        val ok = runCatching { File(d, "$n.png").outputStream().use { tile.compress(Bitmap.CompressFormat.PNG, 100, it) } }.getOrDefault(false)
        if (!ok) return null
        synchronized(customCache) { customCache[n] = tile }
        custom.value = listCustom(d)
        return n
    }

    /** Side of a custom tape's square tile, in pixels. */
    private const val CUSTOM_SIZE = 256

    /** files/tapes: one "<number>.png" per custom tape; set at start. */
    @Volatile private var dir: File? = null

    /** The custom tapes shown in the tape panel, oldest first. */
    val custom = MutableStateFlow<List<Int>>(emptyList())

    private val customCache = HashMap<Int, Bitmap>()

    fun init(context: Context) {
        val d = File(context.filesDir, "tapes")
        dir = d
        custom.value = listCustom(d)
    }

    private fun listCustom(d: File): List<Int> =
        d.listFiles().orEmpty().mapNotNull { f -> f.name.removeSuffix(".png").toIntOrNull()?.takeIf { f.name.endsWith(".png") && isCustom(it) } }.sorted()

    /** Takes a custom tape off the panel's list; tape already on a page keeps its picture. */
    fun hide(pattern: Int) {
        val d = dir ?: return
        File(d, "$pattern.png").renameTo(File(d, "$pattern.hidden"))
        custom.value = listCustom(d)
    }

    /** The tile of custom tape [n]; plain white when its file is gone (the tape then shows its colour). */
    private fun customBitmap(n: Int): Bitmap = synchronized(customCache) {
        customCache.getOrPut(n) {
            val d = dir
            val f = d?.let { listOf(File(it, "$n.png"), File(it, "$n.hidden")).firstOrNull(File::isFile) }
            f?.let { BitmapFactory.decodeFile(it.path) }
                ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFFFFFFF.toInt()) }
        }
    }

    private fun make(pattern: Int): Bitmap {
        val b = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(0xFFFFFFFF.toInt())
        val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB8B8B8.toInt() }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFB8B8B8.toInt(); style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val s = SIZE.toFloat()
        /** Draws [draw] three times across, so marks crossing the tile's sides wrap round. */
        fun wrap(draw: (dx: Float) -> Unit) { for (dx in floatArrayOf(-s, 0f, s)) draw(dx) }
        fun poly(vararg xy: Float) {
            val p = Path()
            p.moveTo(xy[0], xy[1])
            var i = 2
            while (i < xy.size) { p.lineTo(xy[i], xy[i + 1]); i += 2 }
            p.close()
            c.drawPath(p, mark)
        }
        fun star(cx: Float, cy: Float, outer: Float) {
            val p = Path()
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) outer else outer * 0.45f
                val a = -PI / 2 + i * PI / 5
                val x = cx + r * cos(a).toFloat(); val y = cy + r * sin(a).toFloat()
                if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close(); c.drawPath(p, mark)
        }
        fun heart(cx: Float, cy: Float, r: Float) {
            val p = Path()
            p.moveTo(cx, cy + r * 1.05f)
            p.cubicTo(cx - r * 0.25f, cy + r * 0.8f, cx - r, cy + r * 0.45f, cx - r, cy - r * 0.1f)
            p.cubicTo(cx - r, cy - r * 0.95f, cx - r * 0.1f, cy - r * 1.0f, cx, cy - r * 0.4f)
            p.cubicTo(cx + r * 0.1f, cy - r * 1.0f, cx + r, cy - r * 0.95f, cx + r, cy - r * 0.1f)
            p.cubicTo(cx + r, cy + r * 0.45f, cx + r * 0.25f, cy + r * 0.8f, cx, cy + r * 1.05f)
            p.close(); c.drawPath(p, mark)
        }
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
            4 -> { // chevrons pointing along the tape
                line.strokeWidth = s * 0.12f
                line.strokeCap = Paint.Cap.BUTT
                wrap { dx ->
                    for (x0 in floatArrayOf(0.2f, 0.7f)) {
                        val p = Path()
                        p.moveTo(dx + (x0 - 0.12f) * s, -0.05f * s)
                        p.lineTo(dx + (x0 + 0.12f) * s, 0.5f * s)
                        p.lineTo(dx + (x0 - 0.12f) * s, 1.05f * s)
                        c.drawPath(p, line)
                    }
                }
            }
            5 -> { // checks: three rows of squares, alternating
                val k = s / 3
                for (row in 0 until 3) for (col in 0 until 3) if ((row + col) % 2 == 0) c.drawRect(col * k, row * k, (col + 1) * k, (row + 1) * k, mark)
            }
            6 -> { heart(s * 0.27f, s * 0.3f, s * 0.15f); heart(s * 0.77f, s * 0.72f, s * 0.15f) }
            7 -> { star(s * 0.27f, s * 0.3f, s * 0.19f); star(s * 0.77f, s * 0.74f, s * 0.19f) }
            8 -> { // a wave along the tape
                line.strokeWidth = s * 0.08f
                for (y0 in floatArrayOf(0.28f, 0.72f)) {
                    val p = Path()
                    for (i in 0..48) {
                        val x = i / 48f * s
                        val y = (y0 + 0.1f * sin(i / 48.0 * 2 * PI).toFloat()) * s
                        if (i == 0) p.moveTo(x - 1f, y) else p.lineTo(x, y)
                    }
                    p.lineTo(s + 1f, y0 * s)
                    c.drawPath(p, line)
                }
            }
            9 -> { // zigzag
                line.strokeWidth = s * 0.08f
                line.strokeCap = Paint.Cap.SQUARE
                for (y0 in floatArrayOf(0.3f, 0.75f)) {
                    val p = Path()
                    p.moveTo(-0.25f * s, (y0 + 0.1f) * s)
                    var x = -0.25f; var up = true
                    while (x < 1.25f) { x += 0.25f; p.lineTo(x * s, (y0 + if (up) -0.1f else 0.1f) * s); up = !up }
                    c.drawPath(p, line)
                }
            }
            10 -> { // plaid: a thick band each way, thin lines beside
                mark.alpha = 160
                c.drawRect(0f, s * 0.42f, s, s * 0.58f, mark)
                c.drawRect(s * 0.42f, 0f, s * 0.58f, s, mark)
                mark.alpha = 255
                for (k in floatArrayOf(0.18f, 0.82f)) {
                    c.drawRect(0f, s * (k - 0.025f), s, s * (k + 0.025f), mark)
                    c.drawRect(s * (k - 0.025f), 0f, s * (k + 0.025f), s, mark)
                }
            }
            11 -> { // polka: big dots, staggered
                val r = s * 0.17f
                c.drawCircle(s * 0.25f, s * 0.28f, r, mark)
                c.drawCircle(s * 0.75f, s * 0.72f, r, mark)
            }
            12 -> { // five-petal flowers
                for ((fx, fy, turn) in listOf(Triple(0.27f, 0.3f, 0.0), Triple(0.77f, 0.72f, 0.6))) {
                    val r = s * 0.075f
                    for (i in 0 until 5) {
                        val a = turn + i * 2 * PI / 5
                        c.drawCircle(fx * s + cos(a).toFloat() * r * 1.6f, fy * s + sin(a).toFloat() * r * 1.6f, r, mark)
                    }
                    c.drawCircle(fx * s, fy * s, r * 0.7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() })
                }
            }
            13 -> { // crescent moons
                for ((mx, my) in listOf(0.27f to 0.3f, 0.77f to 0.72f)) {
                    val r = s * 0.17f
                    val p = Path()
                    for (i in 0..16) {
                        val a = -PI / 2 + i * PI / 16
                        val x = mx * s + r * cos(a).toFloat(); val y = my * s + r * sin(a).toFloat()
                        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                    for (i in 16 downTo 0) {
                        val a = -PI / 2 + i * PI / 16
                        p.lineTo(mx * s + r * 0.45f * cos(a).toFloat(), my * s + r * sin(a).toFloat())
                    }
                    p.close(); c.drawPath(p, mark)
                }
            }
            14 -> { // triangles, pointing up and down by turns
                poly(0.05f * s, 0.42f * s, 0.45f * s, 0.42f * s, 0.25f * s, 0.08f * s)
                poly(0.55f * s, 0.58f * s, 0.95f * s, 0.58f * s, 0.75f * s, 0.92f * s)
            }
            15 -> { // washi: fine lines near both edges
                for (k in floatArrayOf(0.12f, 0.24f, 0.76f, 0.88f)) c.drawRect(0f, s * (k - 0.025f), s, s * (k + 0.025f), mark)
            }
            16 -> { // confetti: little bars scattered at fixed tilts
                val bits = listOf(
                    floatArrayOf(0.15f, 0.2f, 0.5f), floatArrayOf(0.55f, 0.12f, 2.1f), floatArrayOf(0.85f, 0.4f, 1.2f),
                    floatArrayOf(0.35f, 0.55f, 2.8f), floatArrayOf(0.7f, 0.75f, 0.2f), floatArrayOf(0.12f, 0.85f, 1.7f),
                    floatArrayOf(0.45f, 0.88f, 0.9f),
                )
                line.strokeWidth = s * 0.05f
                for ((x, y, t) in bits.map { Triple(it[0], it[1], it[2]) }) {
                    val dx = cos(t) * s * 0.06f; val dy = sin(t) * s * 0.06f
                    c.drawLine(x * s - dx, y * s - dy, x * s + dx, y * s + dy, line)
                }
            }
        }
        return b
    }
}
