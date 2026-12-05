package com.badnotes.ink.search

/** Finding a search in text: exact for typed and PDF text, a misread letter allowed in handwriting. */
object TextMatch {
    private val space = Regex("\\s+")
    private val letter = Regex("[\\p{L}\\p{M}\\p{N}]")

    /** The query as searched: trimmed, its spaces made single, lower case. */
    fun normalize(query: String): String = query.trim().replace(space, " ").lowercase()

    /**
     * [text] with each run of white space made one space, and for each of its characters the
     * index it came from in [text]: a phrase split over two lines of a PDF is still found.
     */
    class Flat(val text: String, val from: IntArray)

    fun flatten(text: String): Flat {
        val sb = StringBuilder(text.length)
        val from = IntArray(text.length)
        var n = 0
        var inSpace = false
        for (i in text.indices) {
            val c = text[i]
            if (c.isWhitespace()) {
                if (inSpace) continue
                inSpace = true
                sb.append(' ')
            } else {
                inSpace = false
                sb.append(c)
            }
            from[n++] = i
        }
        return Flat(sb.toString(), from.copyOf(n))
    }

    /** Every case-insensitive place [q] (normalized) is in [text]. */
    fun exact(text: String, q: String): List<IntRange> {
        if (q.isEmpty()) return emptyList()
        val lower = text.lowercase()
        // lowercase() keeps the length for the scripts that matter here; if not, nothing is pointed at wrongly
        if (lower.length != text.length) return emptyList()
        val out = ArrayList<IntRange>()
        var at = lower.indexOf(q)
        while (at >= 0) {
            out.add(at until at + q.length)
            at = lower.indexOf(q, at + q.length)
        }
        return out
    }

    /**
     * Handwriting: each place [q] is in [text]; or else, allowing for a misread letter, one
     * match made of the words of [text] that match each word of [q] (words of 4 letters or
     * more can be one letter off). Empty when it isn't there.
     */
    fun handwriting(text: String, q: String): List<List<IntRange>> {
        exact(text, q).let { r -> if (r.isNotEmpty()) return r.map { listOf(it) } }
        val lower = text.lowercase()
        if (lower.length != text.length) return emptyList()
        val words = q.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val textWords = wordsOf(lower)
        val out = ArrayList<IntRange>()
        for (w in words) {
            val inside = lower.indexOf(w)
            if (inside >= 0) { out.add(inside until inside + w.length); continue }
            if (w.length < 4) return emptyList()
            val hit = textWords.firstOrNull { abs(it.length - w.length) <= 1 && oneOff(lower.substring(it.first, it.last + 1), w) }
                ?: return emptyList()
            out.add(hit)
        }
        return listOf(out.sortedBy { it.first })
    }

    private val IntRange.length get() = last - first + 1
    private fun abs(x: Int) = if (x < 0) -x else x

    /** The words of [text] as ranges. */
    fun wordsOf(text: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = -1
        for (i in 0..text.length) {
            val isLetter = i < text.length && isWordChar(text[i])
            if (isLetter && start < 0) start = i
            if (!isLetter && start >= 0) { out.add(start until i); start = -1 }
        }
        return out
    }

    /** A letter, a digit or a mark (a Hindi matra is part of its word). */
    fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || when (Character.getType(c).toByte()) {
        Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK -> true
        else -> false
    }

    /** Whether [a] and [b] differ by at most one letter added, dropped or changed. */
    fun oneOff(a0: String, b0: String): Boolean {
        if (a0 == b0) return true
        val (a, b) = if (a0.length >= b0.length) a0 to b0 else b0 to a0
        if (a.length - b.length > 1) return false
        var i = 0
        var j = 0
        var edits = 0
        while (i < a.length && j < b.length) {
            if (a[i] == b[j]) { i++; j++; continue }
            if (++edits > 1) return false
            if (a.length == b.length) j++
            i++
        }
        return edits + (a.length - i) <= 1
    }

    /** [text] without its words of one letter or none: what a zig-zag, a line or a dot is read as. */
    fun dropJunkWords(text: String): String =
        text.split(space).filter { w -> letter.findAll(w).count() > 1 }.joinToString(" ")
}
