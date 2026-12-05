package com.badnotes.ink.sync

import android.content.Context
import com.badnotes.ink.data.NoteInfo
import com.badnotes.ink.data.NoteRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Notes that are in the cloud but not downloaded yet (a new device's first sync): shown on the
 * desk at once, in their folders, while they download one by one.
 *
 * Each is `files/sync/placeholders/<id>/` with the note's `meta.json` (name, folder, pages) and
 * `thumb.jpg` if it has one. They live outside `files/notes`, so nothing else in the app sees
 * them: never uploaded, never a local change, never a deletion. Kept across restarts (the next
 * sync goes on downloading); a placeholder goes once its note is here.
 */
object Placeholders {
    private val _list = MutableStateFlow<List<NoteInfo>>(emptyList())
    val list: StateFlow<List<NoteInfo>> = _list

    fun root(c: Context) = File(c.filesDir, "sync/placeholders")

    fun has(c: Context, id: String) = File(File(root(c), id), NoteRepository.META).isFile

    fun ids(c: Context): Set<String> = root(c).listFiles().orEmpty().filter { it.isDirectory && !it.name.endsWith(".tmp") }.mapTo(HashSet()) { it.name }

    /** A file of placeholder [id] (meta or thumbnail), if it has it. */
    fun file(c: Context, id: String, rel: String): File? = File(File(root(c), id), rel).takeIf { it.isFile }

    /** Makes placeholder [id] from folder [built] (its meta.json, maybe thumb.jpg): moved in whole. */
    fun put(c: Context, id: String, built: File): Boolean {
        val dir = File(root(c), id)
        dir.parentFile?.mkdirs()
        dir.deleteRecursively()
        return built.renameTo(dir)
    }

    fun drop(c: Context, id: String) {
        File(root(c), id).deleteRecursively()
    }

    /** Reads the placeholders again (off the main thread); ones whose note arrived go. */
    @Synchronized
    fun refresh(c: Context) {
        val repo = NoteRepository(c)
        val out = ArrayList<NoteInfo>()
        for (d in root(c).listFiles().orEmpty()) {
            if (!d.isDirectory || d.name.endsWith(".tmp")) { d.deleteRecursively(); continue }
            if (File(repo.dirOf(d.name), NoteRepository.META).exists()) { d.deleteRecursively(); continue }
            repo.infoOf(d)?.let { out += it.copy(remote = true) }
        }
        out.sortByDescending { it.updated }
        if (out != _list.value) _list.value = out
    }

    /** Signed out: the placeholders go (their notes stay in the cloud). */
    @Synchronized
    fun clear(c: Context) {
        root(c).deleteRecursively()
        _list.value = emptyList()
    }
}
