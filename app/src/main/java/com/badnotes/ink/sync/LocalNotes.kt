package com.badnotes.ink.sync

import android.content.Context
import com.badnotes.ink.data.NoteFileLock
import com.badnotes.ink.data.NoteRepository
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** MD5s of local files, remembered by (size, modified time) so only changed files are read again. */
class HashCache(private val file: File) {
    private val map = HashMap<String, Triple<Long, Long, String>>()
    private var dirty = false

    init {
        runCatching {
            val o = JSONObject(file.readText())
            for (k in o.keys()) {
                val a = o.getJSONArray(k)
                map[k] = Triple(a.getLong(0), a.getLong(1), a.getString(2))
            }
        }
    }

    /** [f]'s MD5 (key: its logical place, e.g. "<note id>/ink.bin"). */
    fun md5(key: String, f: File): String {
        val size = f.length()
        val time = f.lastModified()
        map[key]?.let { if (it.first == size && it.second == time) return it.third }
        val h = Hashing.md5(f)
        map[key] = Triple(size, time, h)
        dirty = true
        return h
    }

    /** The remembered MD5 if [f] hasn't changed since, else null (nothing is read). */
    fun peek(key: String, f: File): String? = map[key]?.takeIf { it.first == f.length() && it.second == f.lastModified() }?.third

    fun put(key: String, f: File, md5: String) {
        map[key] = Triple(f.length(), f.lastModified(), md5)
        dirty = true
    }

    /** Forgets keys under prefixes no longer seen, then writes the cache if it changed. */
    fun save(keep: (String) -> Boolean) {
        val before = map.size
        map.keys.retainAll(keep)
        if (!dirty && map.size == before) return
        runCatching {
            val o = JSONObject()
            for ((k, v) in map) o.put(k, JSONArray().put(v.first).put(v.second).put(v.third))
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(o.toString())
            tmp.renameTo(file)
            dirty = false
        }
    }
}

/**
 * The notes on this device as sync sees them: which files of a note folder sync, a consistent
 * snapshot to upload (hard links taken under the note's lock: saves replace files by renaming,
 * so a linked file never changes), and swapping a downloaded note in atomically (with recovery
 * if the app dies halfway).
 *
 * Kept on this device only: `ocr.json` (the handwriting search index, rebuilt as needed),
 * `pictures/` (page picture cache), unfinished `.tmp`/`.part` files, and recordings unless
 * "Sync recordings" is on.
 */
class LocalNotes(private val c: Context, val hashes: HashCache) {
    val notesRoot = File(c.filesDir, "notes")
    val versionsRoot = File(c.filesDir, "note_versions")
    private val work = File(c.filesDir, "sync/work")
    private val inDir = File(work, "in")
    private val upDir = File(work, "up")

    companion object {
        const val THUMB = NoteRepository.THUMB

        fun isRecording(path: String) = path == "recordings.json" || (!path.contains('/') && path.startsWith("rec_"))

        fun isLocalOnly(path: String) = path.endsWith(".tmp") || path.endsWith(".part") || path == "ocr.json" ||
            path == NoteRepository.PICTURES || path.startsWith(NoteRepository.PICTURES + "/")

        fun synced(path: String, recordings: Boolean) = !isLocalOnly(path) && (recordings || !isRecording(path))

        private val VERSION = Regex("""^\d+_\d+$""")

        fun link(from: File, to: File) {
            to.parentFile?.mkdirs()
            to.delete()
            val linked = runCatching { android.system.Os.link(from.path, to.path) }.isSuccess
            if (!linked) from.copyTo(to, overwrite = true)
        }
    }

    fun noteDir(id: String) = File(notesRoot, id)

    /** The syncing files in note folder [dir]: path → file. */
    fun files(dir: File, recordings: Boolean): Map<String, File> {
        if (!dir.isDirectory) return emptyMap()
        val out = sortedMapOf<String, File>()
        dir.walkTopDown().onEnter { d -> d == dir || synced(d.relativeTo(dir).invariantSeparatorsPath, recordings) }.forEach { f ->
            if (!f.isFile) return@forEach
            val rel = f.relativeTo(dir).invariantSeparatorsPath
            if (synced(rel, recordings)) out[rel] = f
        }
        return out
    }

    /** The kept versions of note [id] (names "<ms>_<pages>"). */
    fun versions(id: String): Set<String> =
        File(versionsRoot, id).listFiles().orEmpty().filter { it.isDirectory && VERSION.matches(it.name) }.mapTo(HashSet()) { it.name }

    private fun quickOf(dir: File) = runCatching { JSONObject(File(dir, NoteRepository.META).readText()).optBoolean("quick") }.getOrDefault(false)

    /** Every note here with its files' MD5s (read again only for files that changed). */
    fun scan(recordings: Boolean, checkCancel: () -> Unit): Map<String, NoteState> {
        val out = HashMap<String, NoteState>()
        for (dir in notesRoot.listFiles().orEmpty()) {
            if (!dir.isDirectory || !File(dir, NoteRepository.META).exists()) continue
            checkCancel()
            val id = dir.name
            val sigs = runCatching {
                files(dir, recordings).mapValues { (rel, f) -> FileSig(hashes.md5("$id/$rel", f), f.length()) }
            }.getOrNull() ?: continue // changed while being read: next time
            out[id] = NoteState(sigs, versions(id), quickOf(dir))
        }
        return out
    }

    /** The note's files as now, from remembered MD5s only; null if any file changed since it was read. */
    private fun quickState(id: String, recordings: Boolean): Map<String, FileSig>? {
        val m = HashMap<String, FileSig>()
        for ((rel, f) in files(noteDir(id), recordings)) {
            val h = hashes.peek("$id/$rel", f) ?: return null
            m[rel] = FileSig(h, f.length())
        }
        return m
    }

    /** A note frozen for upload: its files hard-linked aside, with their MD5s. */
    class Snapshot(val dir: File, val files: Map<String, Pair<File, FileSig>>, val quick: Boolean)

    fun snapshot(id: String, recordings: Boolean): Snapshot? {
        val dst = File(upDir, id)
        val linked = NoteFileLock.read(id) {
            val src = noteDir(id)
            if (!File(src, NoteRepository.META).exists()) return@read null
            dst.deleteRecursively()
            dst.mkdirs()
            val m = LinkedHashMap<String, File>()
            for ((rel, f) in files(src, recordings)) {
                val t = File(dst, rel)
                link(f, t)
                m[rel] = t
            }
            m
        } ?: return null
        val files = linked.mapValues { (rel, f) -> f to FileSig(hashes.md5("$id/$rel", f), f.length()) }
        return Snapshot(dst, files, quickOf(dst))
    }

    fun dropSnapshot(s: Snapshot) { s.dir.deleteRecursively() }

    /**
     * The folder to build note [id] in before it is swapped in: emptied if [fresh], else what a
     * stopped sync left there stays (each file is checked against the cloud's MD5 before use).
     */
    fun newBuild(id: String, fresh: Boolean): File = File(inDir, "$id.new").apply { if (fresh) deleteRecursively(); mkdirs() }

    enum class Swap { DONE, OPEN, CHANGED, FAILED }

    /**
     * Puts the note built in [build] in place of note [id] (or as a new note), unless the note is
     * open or changed since sync read it ([expected]: its compared files then; null: it must not
     * exist). Files kept on this device only come along from the old folder.
     */
    fun swapIn(id: String, build: File, expected: Map<String, FileSig>?, recordings: Boolean, compared: (String) -> Boolean): Swap = NoteFileLock.write(id) {
        if (OpenNotes.isOpen(id)) return@write Swap.OPEN
        val target = noteDir(id)
        val exists = File(target, NoteRepository.META).exists()
        if (expected == null) {
            if (exists) return@write Swap.CHANGED
        } else {
            val now = quickState(id, recordings) ?: return@write Swap.CHANGED
            if (now.filterKeys(compared) != expected.filterKeys(compared)) return@write Swap.CHANGED
        }
        val aside = File(inDir, "$id.old")
        aside.deleteRecursively()
        if (target.exists() && !target.renameTo(aside)) return@write Swap.FAILED
        if (!build.renameTo(target)) {
            if (aside.exists()) aside.renameTo(target)
            return@write Swap.FAILED
        }
        carry(aside, target, recordings)
        aside.deleteRecursively()
        Swap.DONE
    }

    /** Moves what only this device keeps from an old note folder into the new one. */
    private fun carry(old: File, now: File, recordings: Boolean) {
        if (!old.isDirectory) return
        for (f in old.listFiles().orEmpty()) {
            val keep = f.name == "ocr.json" || (!recordings && isRecording(f.name))
            if (!keep) continue
            val to = File(now, f.name)
            if (!to.exists()) f.renameTo(to)
        }
    }

    /** Moves note [id] to the Trash unless it is open or changed since sync read it ([expected]). */
    fun trashIfUnchanged(id: String, expected: Map<String, FileSig>, recordings: Boolean, compared: (String) -> Boolean): Swap = NoteFileLock.write(id) {
        if (OpenNotes.isOpen(id)) return@write Swap.OPEN
        val now = quickState(id, recordings) ?: return@write Swap.CHANGED
        if (now.filterKeys(compared) != expected.filterKeys(compared)) return@write Swap.CHANGED
        if (com.badnotes.ink.data.Trash.putNow(c, id)) Swap.DONE else Swap.FAILED
    }

    /** Puts built note [build] in as new note [id] (a conflict copy); false if [id] is taken. */
    fun addNew(id: String, build: File): Boolean = NoteFileLock.write(id) {
        val target = noteDir(id)
        if (target.exists()) return@write false
        build.renameTo(target)
    }

    /** Cleans up after a sync the app didn't finish: a half swapped note goes back, half builds go. */
    fun recover() {
        for (f in inDir.listFiles().orEmpty()) {
            when {
                // a download that stopped halfway goes on next time; old leftovers go
                f.name.endsWith(".new") -> if (System.currentTimeMillis() - f.lastModified() > 3 * 86_400_000L) f.deleteRecursively()
                f.name.endsWith(".old") -> {
                    val id = f.name.removeSuffix(".old")
                    NoteFileLock.write(id) {
                        val target = noteDir(id)
                        if (!target.exists()) f.renameTo(target)
                        else {
                            // the new note got in: what only lived here comes along (recordings never lost)
                            for (x in f.listFiles().orEmpty()) {
                                val to = File(target, x.name)
                                if ((x.name == "ocr.json" || isRecording(x.name)) && !to.exists()) x.renameTo(to)
                            }
                            f.deleteRecursively()
                        }
                    }
                }
                else -> f.deleteRecursively()
            }
        }
        upDir.deleteRecursively()
        for (d in versionsRoot.listFiles().orEmpty()) {
            d.listFiles().orEmpty().filter { it.name.startsWith("tmp_sync_") }.forEach { it.deleteRecursively() }
        }
    }

    /** Files of kept version [name] of note [id]: path → file. */
    fun versionFiles(id: String, name: String): Map<String, File> = files(File(File(versionsRoot, id), name), recordings = true)

    /** Where a version being downloaded is built, then [finishVersion] puts it in place. */
    fun versionBuild(id: String, name: String): File = File(File(versionsRoot, id), "tmp_sync_$name").apply { deleteRecursively(); mkdirs() }

    fun finishVersion(id: String, name: String, build: File) {
        val to = File(File(versionsRoot, id), name)
        if (to.exists()) build.deleteRecursively() else if (!build.renameTo(to)) build.deleteRecursively()
    }

    /** Ids of the notes in this device's Trash. */
    fun trashIds(): Set<String> = com.badnotes.ink.data.Trash.idsNow(c)

    /** A conflict copy's meta: titled "… (conflict copy)", shown on the desk even if it was a quick note's page. */
    fun markConflictCopy(build: File) {
        val meta = File(build, NoteRepository.META)
        val o = JSONObject(meta.readText())
        o.put("title", o.optString("title", "Note") + " (conflict copy)")
        o.remove("quick")
        val tmp = File(build, NoteRepository.META + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(meta)) error("Could not write a conflict copy")
    }

    /**
     * Copies (hard-links) local file [rel] of note [id] to [to] if it still has MD5 [md5]; false
     * otherwise (then it is downloaded).
     */
    fun reuse(id: String, rel: String, md5: String, to: File): Boolean {
        val from = File(noteDir(id), rel)
        if (!from.isFile) return false
        return runCatching {
            link(from, to)
            if (hashes.md5("$id/$rel", to) == md5) true else { to.delete(); false }
        }.getOrDefault(false)
    }
}
