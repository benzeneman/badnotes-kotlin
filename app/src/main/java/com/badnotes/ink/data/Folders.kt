package com.badnotes.ink.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A folder's look (BadNotes `FolderStyle`): a preset colour or a custom one, and an icon. */
data class FolderStyle(val color: String = "lavender", val custom: Int? = null, val icon: String? = null)

/** A folder: its path ("/College/Physics") and look. Notes say which folder they are in. */
data class Folder(val path: String, val style: FolderStyle = FolderStyle()) {
    val name: String get() = path.substringAfterLast('/')
    val parent: String get() = path.substringBeforeLast('/', "")
}

/** The folders, kept in `files/folders.json` (BadNotes keeps them as directories with a style file). */
object Folders {
    private val _all = MutableStateFlow<List<Folder>>(emptyList())
    val all: StateFlow<List<Folder>> = _all
    private var loaded = false

    private fun file(c: Context) = File(c.filesDir, "folders.json")

    suspend fun load(c: Context) = withContext(Dispatchers.IO) {
        if (loaded) return@withContext
        loaded = true
        _all.value = runCatching {
            val a = JSONArray(file(c).readText())
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                Folder(
                    o.getString("path"),
                    FolderStyle(o.optString("color", "lavender"), if (o.has("custom")) o.getInt("custom") else null, o.optString("icon").ifEmpty { null }),
                )
            }
        }.getOrDefault(emptyList())
    }

    // The list changes at once (on the caller's thread), then the newest list is written: a
    // change and a sync merge landing together never undo each other.
    private suspend fun save(c: Context, list: List<Folder>) {
        _all.value = list.sortedBy { it.path.lowercase() }
        withContext(Dispatchers.IO) { writeFile(c) }
    }

    private val fileLock = Any()

    private fun writeFile(c: Context) = synchronized(fileLock) {
        val a = JSONArray()
        for (f in _all.value) a.put(JSONObject().put("path", f.path).put("color", f.style.color).apply {
            f.style.custom?.let { put("custom", it) }
            f.style.icon?.let { put("icon", it) }
        })
        val tmp = File(file(c).path + ".tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(file(c))
    }

    /** Cloud sync: the folders become [list] (call on the main thread after [load]). */
    suspend fun replaceFromSync(c: Context, list: List<Folder>) = save(c, list)

    /** The folders directly in [parent] ("" for the desk). */
    fun childrenOf(parent: String) = _all.value.filter { it.parent == parent }

    fun exists(path: String) = _all.value.any { it.path.equals(path, ignoreCase = true) }

    suspend fun create(c: Context, parent: String, name: String, style: FolderStyle) {
        load(c)
        val path = "$parent/$name"
        if (exists(path)) return
        save(c, _all.value + Folder(path, style))
    }

    /** Renames and restyles [f]; its notes and folders inside go with it. */
    suspend fun edit(c: Context, f: Folder, name: String, style: FolderStyle, repo: NoteRepository) {
        load(c)
        val to = "${f.parent}/$name"
        val moved = _all.value.map { x ->
            when {
                x.path == f.path -> Folder(to, style)
                x.path.startsWith(f.path + "/") -> x.copy(path = to + x.path.removePrefix(f.path))
                else -> x
            }
        }
        save(c, moved)
        NoteLocks.folderMoved(c, f.path, to)
        if (to != f.path) {
            for (n in repo.list()) {
                if (n.folder == f.path || n.folder.startsWith(f.path + "/")) repo.setFolder(n.id, to + n.folder.removePrefix(f.path))
            }
        }
    }

    /** Removes [f] and the folders in it; their notes go to the Trash. */
    suspend fun delete(c: Context, f: Folder, repo: NoteRepository) {
        load(c)
        for (n in repo.list()) {
            if (n.folder == f.path || n.folder.startsWith(f.path + "/")) Trash.put(c, n.id)
        }
        save(c, _all.value.filter { it.path != f.path && !it.path.startsWith(f.path + "/") })
        NoteLocks.folderRemoved(c, f.path)
    }
}
