package com.badnotes.ink.sync

import android.content.Context
import com.badnotes.ink.data.Favorites
import com.badnotes.ink.data.Folder
import com.badnotes.ink.data.FolderStyle
import com.badnotes.ink.data.Folders
import com.badnotes.ink.data.LockEntry
import com.badnotes.ink.data.NoteLocks
import com.badnotes.ink.data.NoteTags
import com.badnotes.ink.data.TagBook
import com.badnotes.ink.ui.home.QuickBoard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The library: section → key → value. */
typealias Lib = Map<String, Map<String, String>>

/**
 * The library unit: folders, tags (and which notes have them), favorites, quick notes on the
 * board and note/folder locks (salted password hashes, never passwords), as section → key →
 * canonical JSON value, merged three-way per key. Fingerprint choices and the board's look stay
 * on each device.
 */
object LibrarySync {
    const val FOLDERS = "folders"
    const val TAGS = "tags"
    const val NOTE_TAGS = "noteTags"
    const val FAVORITES = "favorites"
    const val BOARD = "board"
    const val LOCKS = "locks"

    private suspend fun loadAll(c: Context) {
        Folders.load(c)
        NoteTags.load(c)
        Favorites.load(c)
        QuickBoard.load(c)
        NoteLocks.load(c)
    }

    private fun folderJson(s: FolderStyle) = JSONObject().put("color", s.color).apply {
        s.custom?.let { put("custom", it) }
        s.icon?.let { put("icon", it) }
    }.toString()

    private fun styleOf(j: String) = runCatching {
        val o = JSONObject(j)
        FolderStyle(o.optString("color", "lavender"), if (o.has("custom")) o.getInt("custom") else null, o.optString("icon").ifEmpty { null })
    }.getOrDefault(FolderStyle())

    private fun lockJson(e: LockEntry) = JSONObject().put("salt", e.salt).put("hash", e.hash).put("hint", e.hint)
        .put("iterations", e.iterations).put("updatedAt", e.updatedAt).toString()

    private fun lockOf(j: String): LockEntry? = runCatching {
        val o = JSONObject(j)
        LockEntry(o.getString("salt"), o.getString("hash"), o.optString("hint"), o.optInt("iterations", com.badnotes.ink.data.LockMath.ITERATIONS), o.optLong("updatedAt"))
    }.getOrNull()

    private fun tagSections(b: TagBook): Pair<Map<String, String>, Map<String, String>> =
        b.colors.mapValues { it.value.toString() } to b.notes.mapValues { JSONArray(it.value).toString() }

    private fun bookOf(tags: Map<String, String>, noteTags: Map<String, String>): TagBook {
        val colors = LinkedHashMap<String, Int>()
        for ((k, v) in tags) colors[k] = v.toIntOrNull() ?: TagBook.GREY
        val notes = LinkedHashMap<String, List<String>>()
        for ((k, v) in noteTags) {
            val l = runCatching { JSONArray(v).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList()).filter { it.isNotEmpty() }
            if (l.isNotEmpty()) notes[k] = l
            for (t in l) if (t !in colors) colors[t] = TagBook.GREY
        }
        return TagBook(colors, notes)
    }

    /** What the library is now (read on the main thread, where it is changed). */
    suspend fun snapshot(c: Context): Lib {
        loadAll(c)
        return withContext(Dispatchers.Main) { read() }
    }

    private fun read(): Lib {
        val (tags, noteTags) = tagSections(NoteTags.book.value)
        return mapOf(
            FOLDERS to Folders.all.value.associate { it.path to folderJson(it.style) },
            TAGS to tags,
            NOTE_TAGS to noteTags,
            FAVORITES to Favorites.ids.value.associateWith { "1" },
            BOARD to QuickBoard.items.value.associate { it.id to QuickBoard.itemJson(it).toString() },
            LOCKS to NoteLocks.book.value.mapValues { lockJson(it.value) },
        )
    }

    /** A value from another device, rewritten the way this device writes it (so equal means equal). */
    fun canonical(lib: Lib): Lib = lib.mapValues { (s, m) ->
        when (s) {
            BOARD -> m.mapNotNull { (k, v) -> runCatching { k to QuickBoard.itemJson(QuickBoard.itemOf(JSONObject(v))).toString() }.getOrNull() }.toMap()
            FOLDERS -> m.mapValues { folderJson(styleOf(it.value)) }
            LOCKS -> m.mapNotNull { (k, v) -> lockOf(v)?.let { k to lockJson(it) } }.toMap()
            else -> m
        }
    }

    /** How a value changed on both sides is settled; the same whichever side is this device. */
    fun resolver(section: String): (String, String?, String, String) -> Map<String, String> = when (section) {
        BOARD -> ::resolveBoard
        LOCKS -> { k, _, l, r ->
            val lu = lockOf(l)?.updatedAt ?: 0L
            val ru = lockOf(r)?.updatedAt ?: 0L
            mapOf(k to if (lu != ru) (if (lu > ru) l else r) else maxOf(l, r))
        }
        NOTE_TAGS -> { k, _, l, r ->
            // a note's tags: the union, in the larger list's order
            val (win, lose) = if (l >= r) l to r else r to l
            fun list(s: String) = runCatching { JSONArray(s).let { a -> List(a.length()) { a.getString(it) } } }.getOrDefault(emptyList())
            val w = list(win)
            mapOf(k to JSONArray(w + (list(lose) - w.toSet())).toString())
        }
        else -> Merge3.larger
    }

    /**
     * A quick note changed on two devices: field by field; where both changed a field, the
     * later-edited note wins. If both rewrote its words, the losing words stay as a note of
     * their own beside it.
     */
    private fun resolveBoard(key: String, base: String?, l: String, r: String): Map<String, String> {
        val lo = JSONObject(l)
        val ro = JSONObject(r)
        val bo = base?.let { runCatching { JSONObject(it) }.getOrNull() }
        val lu = lo.optLong("updated")
        val ru = ro.optLong("updated")
        val localWins = if (lu != ru) lu > ru else l > r
        val win = if (localWins) lo else ro
        val lose = if (localWins) ro else lo
        val merged = JSONObject()
        val keys = LinkedHashSet<String>().apply { lo.keys().forEach { add(it) }; ro.keys().forEach { add(it) } }
        for (f in keys) {
            val lv = lo.opt(f)?.toString()
            val rv = ro.opt(f)?.toString()
            val bv = bo?.opt(f)?.toString()
            val v = when {
                lv == rv -> lo.opt(f)
                lv == bv -> ro.opt(f)
                rv == bv -> lo.opt(f)
                else -> win.opt(f)
            }
            if (v != null) merged.put(f, v)
        }
        val out = LinkedHashMap<String, String>()
        val item = runCatching { QuickBoard.itemOf(merged) }.getOrNull() ?: return mapOf(key to maxOf(l, r))
        out[key] = QuickBoard.itemJson(item).toString()
        fun words(o: JSONObject?) = o?.let { it.optString("text") + "\u0000" + it.optJSONArray("checklist")?.toString() }
        val bothWrote = words(lo) != words(ro) && words(lo) != words(bo) && words(ro) != words(bo)
        if (bothWrote) {
            runCatching {
                val loser = QuickBoard.itemOf(lose)
                val dupId = key + "~" + Hashing.md5(lose.toString().toByteArray()).take(8)
                out[dupId] = QuickBoard.itemJson(loser.copy(id = dupId, box = null, z = loser.z + 1)).toString()
            }
        }
        return out
    }

    /** [ours] and every head in [heads] merged against [base]. */
    fun merge(base: Lib?, ours: Lib, heads: List<Lib>): Lib {
        var acc = ours
        for (h in heads) acc = Merge3.sections(base, acc, canonical(h), ::resolver)
        return acc
    }

    /**
     * Makes the library [merged]. Changes made here since [before] was read win over it (merged
     * again on the main thread, where the library changes, so nothing is lost in between).
     */
    suspend fun apply(c: Context, before: Lib, merged: Lib) {
        loadAll(c)
        withContext(Dispatchers.Main) {
            val now = read()
            fun settled(s: String) = Merge3.merge(before[s].orEmpty(), now[s].orEmpty(), merged[s].orEmpty(), resolver(s))
            settled(FOLDERS).let { f ->
                if (f != now[FOLDERS]) Folders.replaceFromSync(c, f.map { (p, j) -> Folder(p, styleOf(j)) })
            }
            settled(FAVORITES).let { f -> if (f != now[FAVORITES]) Favorites.replaceFromSync(c, f.keys.toSet()) }
            settled(BOARD).let { f ->
                if (f != now[BOARD]) QuickBoard.replaceFromSync(c, f.values.mapNotNull { v -> runCatching { QuickBoard.itemOf(JSONObject(v)) }.getOrNull() })
            }
            settled(LOCKS).let { f ->
                if (f != now[LOCKS]) NoteLocks.replaceFromSync(c, f.mapNotNull { (k, v) -> lockOf(v)?.let { k to it } }.toMap())
            }
        }
        // tags change under their own lock: merged there against what they are at that moment
        NoteTags.update(c) { book ->
            val (tags, noteTags) = tagSections(book)
            val t = Merge3.merge(before[TAGS].orEmpty(), tags, merged[TAGS].orEmpty(), resolver(TAGS))
            val n = Merge3.merge(before[NOTE_TAGS].orEmpty(), noteTags, merged[NOTE_TAGS].orEmpty(), resolver(NOTE_TAGS))
            if (t == tags && n == noteTags) book else bookOf(t, n)
        }
    }

    /** A conflict copy keeps its note's lock and tags. */
    suspend fun copyNoteExtras(c: Context, from: String, to: String) {
        loadAll(c)
        withContext(Dispatchers.Main) {
            val lock = NoteLocks.book.value["n:$from"]
            if (lock != null && "n:$to" !in NoteLocks.book.value) NoteLocks.replaceFromSync(c, NoteLocks.book.value + ("n:$to" to lock))
        }
        NoteTags.update(c) { b -> b.tagsOf(from).fold(b) { acc, t -> acc.add(to, t) } }
    }

    /** Folders that notes are in but that aren't listed (made by a sync race) are added back. */
    suspend fun ensureFolders(c: Context, noteFolders: Collection<String>) {
        loadAll(c)
        withContext(Dispatchers.Main) {
            val have = Folders.all.value.map { it.path }.toHashSet()
            val add = LinkedHashSet<String>()
            for (f in noteFolders) for (p in com.badnotes.ink.data.LockMath.folderChain(f)) if (p !in have) add += p
            if (add.isNotEmpty()) Folders.replaceFromSync(c, Folders.all.value + add.map { Folder(it) })
        }
    }

    /** Photo files of quick notes on the board (paths under the app's files folder). */
    fun boardPhotos(): List<String> = QuickBoard.items.value.mapNotNull { it.photo }
}
