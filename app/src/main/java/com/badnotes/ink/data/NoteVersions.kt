package com.badnotes.ink.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

/** An earlier state of a note, kept by [NoteVersions]. */
data class NoteVersion(val noteId: String, val dir: File, val time: Long, val pages: Int, val thumbnail: File?)

/**
 * Earlier states of notes, kept on this device only (BadNotes `NoteVersions`).
 * They live in `files/note_versions/<note id>/<ms>_<pages>/`, outside `files/notes`, so home never
 * lists them. All from the last 24 h stay, then the newest of each day for 7 days and of each
 * week for 30 days; older ones go.
 */
object NoteVersions {
    private fun root(c: Context) = File(c.filesDir, "note_versions")
    private fun dirOf(c: Context, id: String) = File(root(c), id)
    private fun noteDir(c: Context, id: String) = File(File(c.filesDir, "notes"), id)
    private val name = Regex("""^(\d+)_(\d+)$""")

    /** The versions of note [id], newest first. */
    suspend fun list(c: Context, id: String): List<NoteVersion> = withContext(Dispatchers.IO) { listNow(c, id) }

    private fun listNow(c: Context, id: String): List<NoteVersion> =
        dirOf(c, id).listFiles().orEmpty().mapNotNull { d ->
            val m = name.matchEntire(d.name) ?: return@mapNotNull null
            if (!d.isDirectory) return@mapNotNull null
            NoteVersion(id, d, m.groupValues[1].toLong(), m.groupValues[2].toInt(), File(d, NoteRepository.THUMB).takeIf { it.exists() })
        }.sortedByDescending { it.time }

    /** Keeps note [id] as it is saved now; skipped when the note is unchanged since the newest version. */
    suspend fun keep(c: Context, id: String) = withContext<Unit>(Dispatchers.IO) {
        AppPrefs.load(c)
        // keeping versions is BadNotes Pro
        if (!AppPrefs.keepVersions.value || !com.badnotes.ink.pro.Pro.has) return@withContext
        runCatching {
            val src = noteDir(c, id)
            val meta = File(src, NoteRepository.META)
            if (!meta.exists()) return@runCatching
            val versions = listNow(c, id)
            val now = System.currentTimeMillis()
            val modified = src.listFiles().orEmpty().maxOfOrNull { it.lastModified() } ?: 0L
            val newest = versions.firstOrNull()?.time
            // unchanged since the newest version: nothing new to keep
            if (newest != null && modified <= newest) return@runCatching
            val pages = runCatching { JSONObject(meta.readText()).optJSONArray("pages")?.length() ?: 0 }.getOrDefault(0)
            val tmp = File(dirOf(c, id), "tmp_$now")
            copyNote(src, tmp)
            tmp.renameTo(File(dirOf(c, id), "${now}_$pages"))
            val drop = toDrop(versions.map { it.time }, now).toSet()
            versions.filter { it.time in drop }.forEach { it.dir.deleteRecursively() }
        }
    }

    /** Puts [v] back as its note, after keeping the note's current state as a version. The note must be closed. */
    suspend fun restore(c: Context, v: NoteVersion) = withContext(Dispatchers.IO) {
        // copied aside first: keeping the current state may prune older versions
        val aside = File(c.cacheDir, "restore_${System.currentTimeMillis()}")
        copyNote(v.dir, aside)
        val now = System.currentTimeMillis()
        val dst = noteDir(c, v.noteId)
        val pages = runCatching { JSONObject(File(dst, NoteRepository.META).readText()).optJSONArray("pages")?.length() ?: 0 }.getOrDefault(0)
        val keepTmp = File(dirOf(c, v.noteId), "tmp_$now")
        copyNote(dst, keepTmp)
        keepTmp.renameTo(File(dirOf(c, v.noteId), "${now}_$pages"))
        dst.listFiles().orEmpty().forEach { it.deleteRecursively() }
        copyNote(aside, dst)
        aside.deleteRecursively()
    }

    /** A new note made from [v], named e.g. "Physics (version 2.10 pm)"; its id. */
    suspend fun openAsCopy(c: Context, v: NoteVersion): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val dst = noteDir(c, id)
        copyNote(v.dir, dst)
        // its own search index and recordings' folders came along; only the note's title changes
        val meta = File(dst, NoteRepository.META)
        val json = JSONObject(meta.readText())
        val title = json.optString("title", "Note")
        json.put("title", "$title (version ${clock(v.time).replace(':', '.')})")
        json.put("created", System.currentTimeMillis()).put("updated", System.currentTimeMillis())
        meta.writeText(json.toString())
        id
    }

    /** The space all versions take, in bytes. */
    suspend fun totalBytes(c: Context): Long = withContext(Dispatchers.IO) {
        root(c).walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** Deletes a note's versions; call when the note is deleted for good. */
    suspend fun forget(c: Context, id: String) = withContext(Dispatchers.IO) { dirOf(c, id).deleteRecursively() }

    private fun copyNote(from: File, to: File) {
        to.mkdirs()
        from.listFiles().orEmpty().forEach { f ->
            if (f.name.endsWith(".tmp")) return@forEach
            val dst = File(to, f.name)
            // The PDF never changes: versions share it (a hard link) instead of a copy each.
            if (f.name == NoteRepository.PDF && runCatching { dst.delete(); android.system.Os.link(f.path, dst.path) }.isSuccess) return@forEach
            f.copyRecursively(dst, overwrite = true)
        }
    }

    internal fun toDrop(times: List<Long>, now: Long): List<Long> {
        val day = 24 * 3600_000L
        val buckets = HashSet<String>()
        val drop = ArrayList<Long>()
        val cal = Calendar.getInstance()
        for (t in times.sortedDescending()) {
            val age = now - t
            if (age < day) continue
            val bucket = when {
                age < 7 * day -> { cal.timeInMillis = t; "day ${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}" }
                age < 30 * day -> "week ${age / day / 7}"
                else -> { drop += t; continue }
            }
            if (!buckets.add(bucket)) drop += t
        }
        return drop
    }

    /** e.g. "2:10 pm". */
    fun clock(t: Long): String = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(t).lowercase(Locale.ENGLISH)

    /** "Today 2:10 pm", "Yesterday 9:05 pm" or "Mon 18 Nov". */
    fun label(t: Long, now: Long = System.currentTimeMillis()): String {
        fun dayOf(ms: Long) = Calendar.getInstance().apply {
            timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val days = Math.round((dayOf(now) - dayOf(t)) / (24 * 3600_000.0)).toInt()
        return when (days) {
            0 -> "Today ${clock(t)}"
            1 -> "Yesterday ${clock(t)}"
            else -> SimpleDateFormat("EEE d MMM", Locale.ENGLISH).format(t)
        }
    }
}
