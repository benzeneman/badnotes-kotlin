package com.badnotes.ink.model

import org.json.JSONObject

/** The ruling printed on a page's paper. */
enum class PaperPattern(val code: String) {
    /** The original ruled paper (lines from 72, every 24, red margin at 64): older notes keep it. */
    CLASSIC("classic"),
    PLAIN("plain"),
    LINED("lined"),
    GRID("grid"),
    DOTS("dots"),
    COLLEGE_LTR("college"),
    COLLEGE_RTL("collegeRtl"),
    LEGAL("legal"),
    TWO_COLUMNS("twoCol"),
    WIDE_LEFT("wideLeft"),
    WIDE_RIGHT("wideRight"),
    THREE_COLUMNS("threeCol"),
    TODOS("todos"),
    MONTH("month"),
    WEEK("week"),
    DAY("day"),
    STAFFS("staffs"),
    TABLATURE("tabs"),
    CORNELL("cornell"),
    ;

    companion object {
        fun of(code: String?): PaperPattern = entries.firstOrNull { it.code == code } ?: CLASSIC
    }
}

/**
 * A page's paper: its colour, the ruling on it and that ruling's colour and spacing, or a picture
 * (a template made from an image or a PDF page) filling the page. Immutable; a page swaps it whole.
 */
data class Paper(
    val pattern: PaperPattern = PaperPattern.CLASSIC,
    /** Paper colour (opaque ARGB). */
    val color: Int = WHITE,
    /** Ruling colour; 0 = automatic (blue on light paper, white on dark paper). */
    val lines: Int = 0,
    /** Gap between lines / grid squares in page units; 0 = the pattern's usual gap. */
    val gap: Float = 0f,
    /** Absolute path of a picture covering the page (the note folder's copy), or null. */
    val image: String? = null,
    /** Thickness of the ruling and size of the dots, times the usual ("Line thickness"). */
    val weight: Float = 1f,
) {
    val dark: Boolean get() = luminance(color) < 0.45f

    /** The gap actually used. */
    val lineGap: Float get() = if (gap > 0f) gap else DEFAULT_GAP

    /** Colour of the main ruling. */
    val primary: Int get() = when {
        lines != 0 -> lines
        dark -> 0xFFFFFFFF.toInt()
        else -> 0xFF2196F3.toInt()
    }

    /** Colour of margins and other accents. */
    val secondary: Int get() = if (dark && lines == 0) 0xFFFF8A80.toInt() else 0xFFF44336.toInt()

    fun toJson(): JSONObject = JSONObject().apply {
        put("p", pattern.code)
        put("c", color)
        if (lines != 0) put("l", lines)
        if (gap > 0f) put("g", gap.toDouble())
        image?.let { put("img", java.io.File(it).name) }
        if (weight != 1f) put("w", weight.toDouble())
    }

    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()

        /** Flutter's 40 px line on a 1000 px wide page, in this app's units (595 wide A4). */
        const val DEFAULT_GAP = 23.8f
        /** Ruling stroke width (Flutter's 3 px), page units. */
        const val THICKNESS = 1.8f

        val CLASSIC = Paper()

        /** [o] as written by [toJson]; null (older notes) = the classic paper. [dir] holds pictures. */
        fun fromJson(o: JSONObject?, dir: java.io.File): Paper {
            if (o == null) return CLASSIC
            return Paper(
                pattern = PaperPattern.of(o.optString("p")),
                color = o.optInt("c", WHITE),
                lines = o.optInt("l", 0),
                gap = o.optDouble("g", 0.0).toFloat(),
                image = o.optString("img").takeIf { it.isNotEmpty() }?.let { java.io.File(dir, it).path },
                weight = o.optDouble("w", 1.0).toFloat().coerceIn(0.25f, 4f),
            )
        }

        fun luminance(c: Int): Float {
            val r = (c shr 16 and 0xFF) / 255f
            val g = (c shr 8 and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            return 0.2126f * r + 0.7152f * g + 0.0722f * b
        }
    }
}

/** One paper to pick, as in the template gallery. [gap] in page units, 0 = usual. */
data class PaperKind(val name: String, val pattern: PaperPattern, val gap: Float = 0f) {
    fun paper(color: Int, lines: Int) = Paper(pattern, color, lines, gap)

    companion object {
        // Flutter's spacings (px on a 1000 wide page) × 0.595.
        private fun g(px: Int) = px * 0.595f

        val essentials = listOf(
            PaperKind("Ruled (classic)", PaperPattern.CLASSIC),
            PaperKind("Plain", PaperPattern.PLAIN),
            PaperKind("Ruled", PaperPattern.LINED),
            PaperKind("Dot grid", PaperPattern.DOTS, g(24)),
            PaperKind("Graph", PaperPattern.GRID),
            PaperKind("Tight lines", PaperPattern.LINED, g(30)),
            PaperKind("Open lines", PaperPattern.LINED, g(55)),
            PaperKind("Fine graph", PaperPattern.GRID, g(25)),
            PaperKind("Big graph", PaperPattern.GRID, g(70)),
            PaperKind("Fine dots", PaperPattern.DOTS, g(25)),
            PaperKind("Big dots", PaperPattern.DOTS, g(70)),
        )
        val writing = listOf(
            PaperKind("Cornell", PaperPattern.CORNELL),
            PaperKind("Left margin", PaperPattern.COLLEGE_LTR),
            PaperKind("Right margin", PaperPattern.COLLEGE_RTL),
            PaperKind("Double margin", PaperPattern.LEGAL),
            PaperKind("Two columns", PaperPattern.TWO_COLUMNS),
            PaperKind("Wide left", PaperPattern.WIDE_LEFT),
            PaperKind("Wide right", PaperPattern.WIDE_RIGHT),
            PaperKind("Three columns", PaperPattern.THREE_COLUMNS),
        )
        val planner = listOf(
            PaperKind("To-do list", PaperPattern.TODOS, g(48)),
            PaperKind("Month grid", PaperPattern.MONTH),
            PaperKind("Week planner", PaperPattern.WEEK),
            PaperKind("Day planner", PaperPattern.DAY, g(44)),
        )
        val music = listOf(
            PaperKind("Sheet music", PaperPattern.STAFFS),
            PaperKind("Guitar tabs", PaperPattern.TABLATURE),
        )
        val sections = linkedMapOf(
            "Essentials" to essentials,
            "Writing" to writing,
            "Planner" to planner,
            "Music" to music,
        )

        /** Paper colours: soft, warm lights first, then three calm darks. */
        val colors = linkedMapOf(
            "White" to 0xFFFFFFFF.toInt(),
            "Cream" to 0xFFFBF7EE.toInt(),
            "Sand" to 0xFFF4ECDF.toInt(),
            "Blush" to 0xFFFBECEC.toInt(),
            "Sage" to 0xFFEDF3EC.toInt(),
            "Mist" to 0xFFEBF1F8.toInt(),
            "Lilac" to 0xFFF1EDF8.toInt(),
            "Slate" to 0xFF2A2E35.toInt(),
            "Midnight" to 0xFF1B2233.toInt(),
            "Chalkboard" to 0xFF1F3A30.toInt(),
        )

        /** The paper new notebooks and whiteboards start on: a soft cream, easy on the eyes. */
        const val DEFAULT_COLOR = 0xFFFBF7EE.toInt()

        /** Ruling colours ("template colour"); 0 = automatic. Muted, so the ruling stays quiet under ink. */
        val lineColors = linkedMapOf(
            "Auto" to 0,
            "Sky" to 0xFF6FA3D8.toInt(),
            "Slate" to 0xFF8C96A8.toInt(),
            "Graphite" to 0xFF4B5058.toInt(),
            "Sage" to 0xFF86AE92.toInt(),
            "Rose" to 0xFFE0959F.toInt(),
            "Lilac" to 0xFFA294D6.toInt(),
            "Gold" to 0xFFD1AE6A.toInt(),
            "White" to 0xFFFFFFFF.toInt(),
        )

        /** Portrait page sizes (page units; A4 = the usual 595 × 842). */
        val sizes = linkedMapOf(
            "A4" to (595f to 842f),
            "A3" to (841f to 1190f),
            "A5" to (421f to 595f),
            "A6" to (298f to 421f),
            "Letter" to (595f to 770f),
            "Legal" to (595f to 980f),
            "Tabloid" to (770f to 1190f),
            "Square" to (595f to 595f),
            "Phone" to (334f to 595f),
            "16:9" to (595f to 1058f),
        )
    }
}

/**
 * A pattern's marks for one page size, made once and kept: [primaryLines]/[secondaryLines] for
 * Canvas.drawLines (x0 y0 x1 y1 ...), [primaryDots] for Canvas.drawPoints. A page's whole ruling
 * is then 2-3 draw calls, cut by the tile's clip.
 */
class PaperMarks(
    val primaryLines: FloatArray,
    val secondaryLines: FloatArray,
    val primaryDots: FloatArray,
) {
    companion object {
        private val cache = object : LinkedHashMap<String, PaperMarks>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PaperMarks>?) = size > 24
        }

        fun of(pattern: PaperPattern, w: Float, h: Float, gap: Float): PaperMarks {
            val key = "${pattern.code}|$w|$h|$gap"
            synchronized(cache) { cache[key]?.let { return it } }
            val made = make(pattern, w, h, gap)
            synchronized(cache) { cache[key] = made }
            return made
        }

        private class Out {
            val p = FloatArrayList(64)
            val s = FloatArrayList(16)
            val d = FloatArrayList(16)
            fun line(x0: Float, y0: Float, x1: Float, y1: Float, secondary: Boolean = false) {
                val o = if (secondary) s else p
                o.add(x0, y0); o.add(x1, y1)
            }
            fun dot(x: Float, y: Float) = d.add(x, y)
        }

        /** Port of the Flutter app's pattern elements (CanvasBackgroundPainter.getPatternElements). */
        private fun make(pattern: PaperPattern, w: Float, h: Float, lh: Float): PaperMarks {
            val o = Out()
            fun lines() {
                var y = lh * 2
                while (y < h) { o.line(0f, y, w, y); y += lh }
            }
            fun uprightAt(x: Float) = o.line(x, 0f, x, h, secondary = true)
            fun upright(share: Float) = uprightAt(w * share)
            when (pattern) {
                PaperPattern.CLASSIC, PaperPattern.PLAIN -> {}
                PaperPattern.TWO_COLUMNS -> { lines(); upright(0.5f) }
                PaperPattern.WIDE_LEFT -> { lines(); upright(0.68f) }
                PaperPattern.WIDE_RIGHT -> { lines(); upright(0.32f) }
                PaperPattern.THREE_COLUMNS -> { lines(); upright(1f / 3); upright(2f / 3) }
                PaperPattern.LEGAL -> { lines(); upright(0.1f); upright(0.115f) }
                PaperPattern.TODOS -> {
                    lines()
                    val side = lh * 0.55f
                    val left = lh * 0.6f
                    var y = lh * 2
                    while (y < h) {
                        val top = y - side - lh * 0.15f
                        o.line(left, top, left + side, top, true)
                        o.line(left + side, top, left + side, top + side, true)
                        o.line(left + side, top + side, left, top + side, true)
                        o.line(left, top + side, left, top, true)
                        y += lh
                    }
                }
                PaperPattern.MONTH -> {
                    val top = h * 0.1f
                    for (i in 0..5) { val y = top + (h - top) * i / 5; o.line(0f, y, w, y) }
                    for (i in 1 until 7) { val x = w * i / 7; o.line(x, top, x, h) }
                }
                PaperPattern.WEEK -> {
                    val top = maxOf(h * 0.06f, lh * 2f)
                    fun rowY(k: Int) = top + (h - top) * k / 4
                    for (k in 0 until 4) {
                        o.line(0f, rowY(k), w, rowY(k))
                        val under = rowY(k) + lh * 1.2f
                        o.line(0f, under, w, under, true)
                    }
                    o.line(w / 2, top, w / 2, rowY(3))
                }
                PaperPattern.DAY -> {
                    val top = lh * 3f
                    val hourColumn = w * 0.14f
                    var y = top
                    var i = 0
                    while (y < h) {
                        o.line(if (i % 2 == 0) 0f else hourColumn, y, w, y, secondary = i % 2 == 1)
                        y += lh; i++
                    }
                    upright(0.14f)
                }
                PaperPattern.LINED -> lines()
                PaperPattern.COLLEGE_LTR -> { lines(); uprightAt(lh * 2f) }
                PaperPattern.COLLEGE_RTL -> { lines(); uprightAt(w - lh * 2f) }
                PaperPattern.GRID -> {
                    lines()
                    val gridTop = lh * 2f
                    var x = 0f
                    while (x < w) { o.line(x, gridTop, x, h); x += lh }
                }
                PaperPattern.DOTS -> {
                    var y = lh * 2
                    while (y <= h) {
                        var x = 0f
                        while (x <= w) { o.dot(x, y); x += lh }
                        y += lh
                    }
                }
                PaperPattern.STAFFS, PaperPattern.TABLATURE -> {
                    val gaps = if (pattern == PaperPattern.STAFFS) 4 else 5
                    val staff = lh * gaps
                    val between = lh * 3
                    val left = lh
                    val right = w - lh
                    var top = between - lh
                    while (top + staff < h) {
                        for (k in 0..gaps) { val y = top + lh * k; o.line(left, y, right, y) }
                        o.line(left, top, left, top + staff)
                        o.line(right, top, right, top + staff)
                        top += staff + between
                    }
                }
                PaperPattern.CORNELL -> {
                    val left = lh
                    val right = w - lh
                    val middle = w / 2
                    // Name on the left, date on the right, then a full line for the title.
                    val headY = lh * 2f
                    o.line(left, headY, middle - lh / 2, headY)
                    o.line(middle + lh / 2, headY, right, headY)
                    val titleY = lh * 3f
                    o.line(left, titleY, right, titleY)
                    // Cue column (left 30%), notes beside it, summary below (bottom 22%).
                    val cuesEdge = w * 0.3f
                    val notesTop = lh * 4f
                    val summaryTop = h * 0.78f
                    o.line(0f, notesTop, w, notesTop, true)
                    o.line(cuesEdge, notesTop, cuesEdge, summaryTop, true)
                    o.line(0f, summaryTop, w, summaryTop, true)
                    var y = notesTop + lh
                    while (y < summaryTop - lh * 0.5f) { o.line(cuesEdge, y, right, y); y += lh }
                    y = summaryTop + lh * 1.5f
                    while (y < h - lh * 0.5f) { o.line(left, y, right, y); y += lh }
                }
            }
            return PaperMarks(o.p.toArray(), o.s.toArray(), o.d.toArray())
        }
    }
}
