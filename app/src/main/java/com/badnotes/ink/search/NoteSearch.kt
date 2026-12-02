package com.badnotes.ink.search

import android.graphics.RectF
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.StickyItem
import com.badnotes.ink.model.TextItem
import com.badnotes.ink.pdf.PdfEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** Where a search result's text comes from. */
enum class HitSource(val label: String) { HANDWRITING("Handwriting"), TYPED("Typed"), PDF("PDF text") }

/**
 * One place a search was found: its page, the text around it ([snippet], the match at
 * [matchStart]) and how to find it on the page.
 */
class SearchHit(
    val page: Page,
    val source: HitSource,
    val snippet: String,
    val matchStart: Int,
    val matchLength: Int,
    /** Handwriting and typed text: where it is on the page (page units). */
    internal val rects: List<RectF> = emptyList(),
    /** PDF text: the characters' range in the page's text. */
    internal val pdfRange: IntRange? = null,
)

/**
 * A note's search (BadNotes): its handwriting as read by [index], its typed text (text boxes
 * and sticky notes) and its PDF's text, page by page.
 */
class NoteSearch(private val doc: NoteDocument, private val pdf: PdfEngine?, val index: HandwritingIndex) {

    /** PDF text by PDF page, read as the search panel first opens. */
    private val pdfTexts = ConcurrentHashMap<Int, String>()

    /** PDF pages read of all, while reading; null when done (or no PDF). */
    private val _pdfProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val pdfProgress: StateFlow<Pair<Int, Int>?> = _pdfProgress

    /** Goes up as more PDF text is read, so results grow while it reads. */
    val pdfVersion = MutableStateFlow(0)

    val hasPdf: Boolean get() = pdf != null && doc.pages.any { it.pdfPageIndex >= 0 }

    /** Read to the end and not a word: a scan, only pictures. */
    val pdfHasNoText: Boolean
        get() = hasPdf && _pdfProgress.value == null && pdfTexts.isNotEmpty() && pdfTexts.values.all { it.isBlank() }

    /** Reads the text of every PDF page not read yet; a long PDF shows its results as it goes. */
    suspend fun readPdf() = withContext(Dispatchers.IO) {
        val engine = pdf ?: return@withContext
        val wanted = doc.pages.map { it.pdfPageIndex }.filter { it >= 0 && !pdfTexts.containsKey(it) }.distinct()
        if (wanted.isEmpty()) return@withContext
        var last = System.currentTimeMillis()
        try {
            for ((i, p) in wanted.withIndex()) {
                _pdfProgress.value = i to wanted.size
                pdfTexts[p] = engine.text(p)
                // the results grow a few times a second, not on every page
                if (System.currentTimeMillis() - last > 300) { last = System.currentTimeMillis(); pdfVersion.value++ }
            }
        } finally {
            _pdfProgress.value = null
            pdfVersion.value++
        }
    }

    /** Every match of [query], page by page: handwritten lines, then typed text, then PDF text. */
    fun search(query: String): List<SearchHit> {
        val q = TextMatch.normalize(query)
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<SearchHit>()
        for (page in doc.pages) {
            if (out.size >= MAX_HITS) break
            for (line in index.linesOf(page)) handwriting(page, line, q)?.let { hits -> out.addAll(hits) }
            for (obj in page.objects) {
                val text = when (obj) {
                    is TextItem -> obj.text
                    is StickyItem -> obj.text
                    else -> continue
                }
                val box = RectF(obj.box.left, obj.box.top, obj.box.right, obj.box.bottom)
                out.addAll(textHits(page, HitSource.TYPED, text, q) { listOf(box) })
            }
            if (page.pdfPageIndex >= 0) {
                val text = pdfTexts[page.pdfPageIndex] ?: continue
                out.addAll(textHits(page, HitSource.PDF, text, q, pdf = true))
            }
        }
        return if (out.size > MAX_HITS) out.subList(0, MAX_HITS) else out
    }

    /** The places [q] is in [text] (exact, any case); line breaks count as spaces. */
    private fun textHits(
        page: Page, source: HitSource, text: String, q: String, pdf: Boolean = false,
        rects: (() -> List<RectF>)? = null,
    ): List<SearchHit> {
        val flat = TextMatch.flatten(text)
        return TextMatch.exact(flat.text, q).map { m ->
            val start = (m.first - BEFORE).coerceAtLeast(0)
            val end = (m.last + 1 + AFTER).coerceAtMost(flat.text.length)
            SearchHit(
                page, source, flat.text.substring(start, end), m.first - start, m.last + 1 - m.first,
                rects = rects?.invoke().orEmpty(),
                pdfRange = if (pdf) flat.from[m.first]..flat.from[m.last] else null,
            )
        }
    }

    /** A handwritten line's matches, from the first of its readings that has [q]. */
    private fun handwriting(page: Page, line: OcrLine, q: String): List<SearchHit>? {
        for (read in line.texts) {
            val matches = TextMatch.handwriting(read, q)
            if (matches.isEmpty()) continue
            return matches.map { ranges ->
                val first = ranges.first()
                val last = ranges.last()
                SearchHit(
                    page, HitSource.HANDWRITING, read, first.first, last.last + 1 - first.first,
                    rects = wordRects(line, read, ranges),
                )
            }
        }
        return null
    }

    /**
     * Where [ranges] of reading [read] are written: the stroke groups of those words when the
     * line has as many groups as the reading has words; otherwise the part of the line their
     * letters' share of it gives, snapped to the groups in it.
     */
    private fun wordRects(line: OcrLine, read: String, ranges: List<IntRange>): List<RectF> {
        val words = TextMatch.wordsOf(read)
        val out = ArrayList<RectF>()
        for (r in ranges) {
            if (line.words.size == words.size && words.isNotEmpty()) {
                val idx = words.indices.filter { i -> words[i].first <= r.last && words[i].last >= r.first }
                if (idx.isNotEmpty()) {
                    val u = RectF(line.words[idx.first()])
                    for (i in idx) u.union(line.words[i])
                    out.add(u)
                    continue
                }
            }
            val lr = line.rect
            val n = read.length.coerceAtLeast(1)
            val x0 = lr.left + lr.width() * r.first / n
            val x1 = lr.left + lr.width() * (r.last + 1) / n
            val inside = line.words.filter { it.centerX() in x0..x1 }
            if (inside.isNotEmpty()) {
                val u = RectF(inside.first())
                for (w in inside) u.union(w)
                out.add(u)
            } else out.add(RectF(x0, lr.top, x1, lr.bottom))
        }
        return out
    }

    /** Where [hit] is on its page (page units), for lighting it up. Off the main thread. */
    suspend fun rectsOf(hit: SearchHit): List<RectF> {
        val range = hit.pdfRange ?: return hit.rects
        val engine = pdf ?: return emptyList()
        val boxes = withContext(Dispatchers.IO) { engine.textBoxes(hit.page.pdfPageIndex, range.first, range.last + 1) }
        val m = hit.page.pdfToPage() ?: return boxes
        return boxes.map { b -> RectF(b).also { r -> m.mapRect(r) } }
    }

    companion object {
        const val MAX_HITS = 5000
        private const val BEFORE = 30
        private const val AFTER = 50
    }
}
