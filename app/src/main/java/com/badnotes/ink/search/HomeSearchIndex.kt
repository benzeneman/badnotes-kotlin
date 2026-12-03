package com.badnotes.ink.search

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * A note as the home search sees it (BadNotes `SearchDoc`): its name, folder, and each page's
 * handwriting as read (every reading of a line, to search; the best reading, to show).
 */
class SearchDoc(
    val id: String,
    val title: String,
    val folder: String,
    val updated: Long,
    /** By page index: the page's lines, each with its readings (best first). */
    val pages: List<List<List<String>>>,
    /** By page index: typed text (text boxes and sticky notes). */
    val typed: List<String>,
)

/** A page a search was found on: its index, the line to show and how many times. */
class PageHit(val page: Int, val line: String, val count: Int)

/** Every note's name and read handwriting, built off the main thread when home search opens. */
object HomeSearchIndex {

    suspend fun build(c: Context): List<SearchDoc> = withContext(Dispatchers.IO) {
        val root = File(c.filesDir, "notes")
        val out = ArrayList<SearchDoc>()
        for (dir in root.listFiles().orEmpty()) {
            if (!dir.isDirectory) continue
            val meta = runCatching { JSONObject(File(dir, "meta.json").readText()) }.getOrNull() ?: continue
            if (meta.optBoolean("quick")) continue // a quick note's handwriting, not a notebook
            val pj = meta.optJSONArray("pages") ?: JSONArray()
            val uids = List(pj.length()) { i -> pj.getJSONObject(i).optInt("uid", i) }
            val ocr = runCatching { JSONObject(File(dir, "ocr.json").readText()).getJSONObject("pages") }.getOrNull()
            val pages = uids.map { uid ->
                val h = ocr?.optJSONObject(uid.toString())?.optJSONArray("h") ?: return@map emptyList()
                (0 until h.length()).mapNotNull { i ->
                    val t = h.getJSONObject(i).optJSONArray("t") ?: return@mapNotNull null
                    (0 until t.length()).map { TextMatch.dropJunkWords(t.getString(it)) }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }
                }
            }
            val typed = MutableList(uids.size) { StringBuilder() }
            val objs = meta.optJSONArray("objects") ?: JSONArray()
            for (i in 0 until objs.length()) {
                val o = objs.optJSONObject(i) ?: continue
                val text = o.optString("text")
                val p = o.optInt("page", -1)
                if (text.isNotBlank() && p in typed.indices) typed[p].append(text).append('\n')
            }
            out.add(
                SearchDoc(
                    dir.name, meta.optString("title", "Untitled"), meta.optString("folder"),
                    meta.optLong("updated", dir.lastModified()), pages, typed.map { it.toString() },
                ),
            )
        }
        out
    }

    /** The pages of [doc] where [q] (normalized) is, with the line that matched. */
    fun pagesOf(doc: SearchDoc, q: String): List<PageHit> {
        val out = ArrayList<PageHit>()
        val n = maxOf(doc.pages.size, doc.typed.size)
        for (i in 0 until n) {
            var line: String? = null
            var count = 0
            for (readings in doc.pages.getOrNull(i).orEmpty()) {
                val hit = readings.firstOrNull { TextMatch.handwriting(it, q).isNotEmpty() } ?: continue
                if (line == null) line = readings.first()
                count += TextMatch.exact(hit, q).size.coerceAtLeast(1)
            }
            val typed = doc.typed.getOrNull(i).orEmpty()
            val exact = TextMatch.exact(typed, q)
            if (exact.isNotEmpty()) {
                if (line == null) line = typed.lineSequence().firstOrNull { it.lowercase().contains(q) }?.trim()
                count += exact.size
            }
            if (count > 0) out.add(PageHit(i, line.orEmpty(), count))
        }
        return out
    }
}

/** A search to run as a note opens, from the home search: the words, and the page to go to. */
object OpenSearch {
    private val pending = HashMap<String, Pair<String, Int>>()
    fun set(noteId: String, query: String, page: Int) { synchronized(pending) { pending[noteId] = query to page } }
    fun take(noteId: String): Pair<String, Int>? = synchronized(pending) { pending.remove(noteId) }
}
