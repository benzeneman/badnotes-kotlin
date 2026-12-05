package com.badnotes.ink.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Starred notebooks (BadNotes `Favorites`): note ids, kept in the app's preferences. */
object Favorites {
    private val _ids = MutableStateFlow<Set<String>>(emptySet())
    val ids: StateFlow<Set<String>> = _ids
    private var loaded = false

    private fun prefs(c: Context) = c.getSharedPreferences("library", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        _ids.value = prefs(c).getStringSet("favorites", emptySet())!!.toSet()
    }

    fun toggle(c: Context, id: String) = set(c, id, id !in _ids.value)

    /** Cloud sync: the favorites become [ids]. */
    fun replaceFromSync(c: Context, ids: Set<String>) {
        load(c)
        if (_ids.value == ids) return
        _ids.value = ids
        prefs(c).edit().putStringSet("favorites", ids).apply()
    }

    fun set(c: Context, id: String, on: Boolean) {
        load(c)
        _ids.value = if (on) _ids.value + id else _ids.value - id
        prefs(c).edit().putStringSet("favorites", _ids.value).apply()
    }
}

/** When each note was last opened (BadNotes' recent files). */
object Recents {
    private val _opened = MutableStateFlow<Map<String, Long>>(emptyMap())
    val opened: StateFlow<Map<String, Long>> = _opened
    private var loaded = false

    private fun prefs(c: Context) = c.getSharedPreferences("recents", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        _opened.value = prefs(c).all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
    }

    fun opened(c: Context, id: String) {
        load(c)
        val now = System.currentTimeMillis()
        _opened.value = _opened.value + (id to now)
        prefs(c).edit().putLong(id, now).apply()
    }

    fun forget(c: Context, id: String) {
        load(c)
        _opened.value = _opened.value - id
        prefs(c).edit().remove(id).apply()
    }
}

/** The page each note was last on (BadNotes `lastPage`): Recent shows "page N", the note reopens there. */
object LastPages {
    private val _pages = MutableStateFlow<Map<String, Int>>(emptyMap())
    val pages: StateFlow<Map<String, Int>> = _pages
    private var loaded = false

    private fun prefs(c: Context) = c.getSharedPreferences("last_pages", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        _pages.value = prefs(c).all.mapNotNull { (k, v) -> (v as? Int)?.let { k to it } }.toMap()
    }

    fun get(c: Context, id: String): Int { load(c); return _pages.value[id] ?: 0 }

    fun set(c: Context, id: String, page: Int) {
        load(c)
        if (_pages.value[id] == page) return
        _pages.value = _pages.value + (id to page)
        prefs(c).edit().putInt(id, page).apply()
    }
}

/** A note in the Trash: its folder, its title and when it was deleted. */
data class TrashEntry(val dir: File, val id: String, val name: String, val deletedAt: Long, val thumb: File) {
    /** When it goes for good (Long.MAX_VALUE while the Trash keeps notes until deleted by hand). */
    val expires: Long get() = Trash.keepMs().let { if (it == Long.MAX_VALUE) it else deletedAt + it }
}

/**
 * Deleted notes (BadNotes `Trash`): kept 30 days (or as set) in `files/trash/<id>/`, with everything in them,
 * then gone for good. Restore puts the folder back among the notes.
 */
object Trash {
    /** How long a deleted note stays (Settings › Storage › Keep deleted notes); MAX_VALUE: until deleted. */
    fun keepMs(): Long = AppPrefs.trashDays.value.let { if (it <= 0) Long.MAX_VALUE else it * 86_400_000L }

    /** "for 30 days", or "until you delete them" when the Trash keeps them. */
    fun keptFor(): String = AppPrefs.trashDays.value.let { if (it <= 0) "until you empty it" else "for $it day${if (it == 1) "" else "s"}" }

    /** "in the next 30 days", or "until you empty the Trash". */
    fun backWithin(): String = AppPrefs.trashDays.value.let { if (it <= 0) "until you empty the Trash" else "in the next $it day${if (it == 1) "" else "s"}" }
    private const val INFO = "trash.json"
    private val _entries = MutableStateFlow<List<TrashEntry>>(emptyList())
    val entries: StateFlow<List<TrashEntry>> = _entries

    private fun root(c: Context) = File(c.filesDir, "trash").apply { mkdirs() }
    private fun notes(c: Context) = File(c.filesDir, "notes")

    suspend fun load(c: Context) = withContext(Dispatchers.IO) {
        _entries.value = root(c).listFiles().orEmpty().mapNotNull { d ->
            runCatching {
                val info = JSONObject(File(d, INFO).readText())
                TrashEntry(d, info.getString("id"), info.optString("name", "Notebook"), info.getLong("deleted"), File(d, NoteRepository.THUMB))
            }.getOrNull()
        }.sortedByDescending { it.deletedAt }
    }

    /** Moves note [id] to the Trash. */
    suspend fun put(c: Context, id: String) = withContext(Dispatchers.IO) {
        putNow(c, id)
        load(c)
    }

    /**
     * [put] on the calling thread, without refreshing [entries]; false if the note isn't there.
     * The move happens under the note's file lock, so it never meets a save or a sync halfway.
     */
    fun putNow(c: Context, id: String): Boolean = NoteFileLock.write(id) {
        val from = File(notes(c), id)
        if (!from.exists()) return@write false
        val name = runCatching { JSONObject(File(from, NoteRepository.META).readText()).optString("title") }.getOrNull() ?: "Notebook"
        val to = File(root(c), UUID.randomUUID().toString())
        if (!from.renameTo(to)) {
            from.copyRecursively(to, overwrite = true); from.deleteRecursively()
        }
        File(to, INFO).writeText(JSONObject().put("id", id).put("name", name).put("deleted", System.currentTimeMillis()).toString())
        true
    }

    /** The ids of the notes in the Trash (read from disk, for sync). */
    fun idsNow(c: Context): Set<String> = root(c).listFiles().orEmpty().mapNotNullTo(HashSet()) { d ->
        runCatching { JSONObject(File(d, INFO).readText()).getString("id") }.getOrNull()
    }

    /** Puts [e] back among the notes (as a new note if its id is taken again). */
    suspend fun restore(c: Context, e: TrashEntry) = withContext(Dispatchers.IO) {
        var to = File(notes(c), e.id)
        if (to.exists()) to = File(notes(c), UUID.randomUUID().toString())
        File(e.dir, INFO).delete()
        if (!e.dir.renameTo(to)) {
            e.dir.copyRecursively(to, overwrite = true); e.dir.deleteRecursively()
        }
        load(c)
    }

    suspend fun deleteForever(c: Context, e: TrashEntry) = withContext(Dispatchers.IO) {
        e.dir.deleteRecursively()
        NoteVersions.forget(c, e.id)
        NoteTags.update(c) { it.forget(e.id) }
        Favorites.set(c, e.id, false)
        Recents.forget(c, e.id)
        load(c)
    }

    suspend fun empty(c: Context) {
        for (e in _entries.value) deleteForever(c, e)
    }

    /** Notes deleted longer ago than the Trash keeps them go for good. */
    suspend fun purgeOld(c: Context) {
        load(c)
        val now = System.currentTimeMillis()
        for (e in _entries.value) if (e.expires < now) deleteForever(c, e)
    }
}
