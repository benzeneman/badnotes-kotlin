package com.badnotes.ink.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Which tags there are (name → colour, in the order they were made) and which notes have them
 * (note id → tag names), as in BadNotes' `TagBook`. Every change gives a new book.
 */
data class TagBook(val colors: Map<String, Int> = emptyMap(), val notes: Map<String, List<String>> = emptyMap()) {
    val tags: List<String> get() = colors.keys.toList()
    fun tagsOf(note: String): List<String> = notes[note].orEmpty()
    fun has(note: String, tag: String) = tag in tagsOf(note)
    fun count(tag: String) = notes.values.count { tag in it }

    private val nextColor: Int
        get() {
            val used = colors.values.toSet()
            return PALETTE.firstOrNull { it !in used } ?: PALETTE[colors.size % PALETTE.size]
        }

    /** Gives [note] the tag [name] (an existing tag if only the case differs). */
    fun add(note: String, name: String): TagBook {
        val n = name.trim()
        if (n.isEmpty()) return this
        val tag = colors.keys.firstOrNull { it.equals(n, ignoreCase = true) } ?: n
        if (has(note, tag)) return this
        return TagBook(
            if (tag in colors) colors else LinkedHashMap(colors).apply { put(tag, nextColor) },
            notes + (note to (tagsOf(note) + tag)),
        )
    }

    /** Takes [tag] off [note]; the tag itself stays. */
    fun remove(note: String, tag: String): TagBook {
        if (!has(note, tag)) return this
        val left = tagsOf(note) - tag
        return TagBook(colors, if (left.isEmpty()) notes - note else notes + (note to left))
    }

    /** Renames [from] to [to] everywhere; into an existing tag, they merge. */
    fun renameTag(from: String, to: String): TagBook {
        val t = to.trim()
        if (t.isEmpty() || t == from || from !in colors) return this
        val merge = t in colors
        val c = LinkedHashMap<String, Int>()
        for ((k, v) in colors) if (k != from) c[k] = v else if (!merge) c[t] = v
        return TagBook(c, notes.mapValues { (_, v) -> v.map { if (it == from) t else it }.distinct() })
    }

    fun recolor(tag: String, color: Int) = if (tag !in colors) this else TagBook(LinkedHashMap(colors).apply { put(tag, color) }, notes)

    /** Deletes [tag] and takes it off every note. */
    fun deleteTag(tag: String) = TagBook(
        LinkedHashMap(colors).apply { remove(tag) },
        notes.mapValues { (_, v) -> v - tag }.filterValues { it.isNotEmpty() },
    )

    /** A note was deleted for good. */
    fun forget(note: String) = if (note !in notes) this else TagBook(colors, notes - note)

    /** Other tags for [note], the most used first. */
    fun suggestions(note: String, max: Int = 6) = colors.keys.filter { !has(note, it) }.sortedByDescending { count(it) }.take(max)

    fun toJson(): JSONObject = JSONObject()
        .put("colors", JSONObject().apply { colors.forEach { (k, v) -> put(k, v) } })
        .put("notes", JSONObject().apply { notes.forEach { (k, v) -> put(k, JSONArray(v)) } })

    companion object {
        /** The colours new tags get, in turn. */
        val PALETTE = listOf(
            0xFF5B4FD6.toInt(), 0xFFF08A24.toInt(), 0xFF1E8A4C.toInt(), 0xFFE0483E.toInt(),
            0xFF2D8CDB.toInt(), 0xFFD6A21E.toInt(), 0xFFC64FA8.toInt(), 0xFF14A3A3.toInt(),
        )
        const val GREY = 0xFF8E8E93.toInt()

        fun fromJson(o: JSONObject?): TagBook {
            if (o == null) return TagBook()
            val colors = LinkedHashMap<String, Int>()
            o.optJSONObject("colors")?.let { c -> c.keys().forEach { k -> colors[k] = c.optInt(k) } }
            val notes = LinkedHashMap<String, List<String>>()
            o.optJSONObject("notes")?.let { n ->
                n.keys().forEach { k ->
                    val a = n.optJSONArray(k) ?: return@forEach
                    val l = (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() } }
                    if (l.isNotEmpty()) notes[k] = l
                }
            }
            return TagBook(colors, notes)
        }
    }
}

/** The tags, kept in `files/tags.json` (BadNotes `NoteTags`). */
object NoteTags {
    private val _book = MutableStateFlow(TagBook())
    val book: StateFlow<TagBook> = _book
    private var loaded = false
    private val lock = Mutex()

    private fun file(c: Context) = File(c.filesDir, "tags.json")

    suspend fun load(c: Context) = lock.withLock {
        if (loaded) return@withLock
        loaded = true
        _book.value = withContext(Dispatchers.IO) {
            runCatching { TagBook.fromJson(JSONObject(file(c).readText())) }.getOrDefault(TagBook())
        }
    }

    /** Changes the tags with [change] and saves them, if anything changed. */
    suspend fun update(c: Context, change: (TagBook) -> TagBook) {
        load(c)
        lock.withLock {
            val before = _book.value
            val after = change(before)
            if (after == before) return@withLock
            _book.value = after
            withContext(Dispatchers.IO) {
                val f = file(c)
                val tmp = File(f.path + ".tmp")
                tmp.writeText(after.toJson().toString())
                tmp.renameTo(f)
            }
        }
    }
}
