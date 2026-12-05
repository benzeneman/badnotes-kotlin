package com.badnotes.ink.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * BadNotes' "Save a backup" / "Restore from a backup": every note (with its pictures, PDF and
 * recordings) and the tags, in one zip. Restoring adds the notes; ones already here stay as
 * they are, and a note whose id is taken comes in as a new note.
 */
object Backup {
    private const val NOTES = "notes/"
    private const val TAGS = "tags.json"
    private const val FOLDERS = "folders.json"

    /** Writes the backup to [uri]; the number of notes. */
    suspend fun save(c: Context, uri: Uri): Int = withContext(Dispatchers.IO) {
        c.contentResolver.openOutputStream(uri).use { out ->
            requireNotNull(out) { "Could not write the backup" }
            write(c, out)
        }
    }

    /** Writes the backup to [file] (whole or not at all); the number of notes. */
    suspend fun saveFile(c: Context, file: File): Int = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        try {
            val n = part.outputStream().use { write(c, it) }
            if (!part.renameTo(file)) error("Could not write the backup")
            n
        } finally {
            part.delete()
        }
    }

    private fun write(c: Context, out: java.io.OutputStream): Int {
        val root = File(c.filesDir, "notes")
        val dirs = root.listFiles().orEmpty().filter { File(it, NoteRepository.META).exists() }
        ZipOutputStream(out.buffered()).use { zip ->
            for (d in dirs) {
                d.walkTopDown().filter { it.isFile && !it.name.endsWith(".tmp") }.forEach { f ->
                    zip.putNextEntry(ZipEntry(NOTES + f.relativeTo(root).invariantSeparatorsPath))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            for (name in listOf(TAGS, FOLDERS)) {
                val f = File(c.filesDir, name)
                if (f.exists()) { zip.putNextEntry(ZipEntry(name)); f.inputStream().use { it.copyTo(zip) }; zip.closeEntry() }
            }
        }
        return dirs.size
    }

    /**
     * Adds the notes in the backup at [uri]; the number added. [allow] sees the kinds of the notes
     * that would be added (BadNotes Pro's free limits); false: nothing is added and -1 comes back.
     */
    suspend fun restore(
        c: Context, uri: Uri,
        allow: suspend (List<com.badnotes.ink.pro.NoteKind>) -> Boolean = { true },
    ): Int = withContext(Dispatchers.IO) {
        val root = File(c.filesDir, "notes").apply { mkdirs() }
        val staging = File(c.cacheDir, "restore_${System.currentTimeMillis()}").apply { mkdirs() }
        val base = staging.canonicalPath + File.separator
        var tagsJson: String? = null
        var foldersJson: String? = null
        try {
            c.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Could not read the backup" }
                ZipInputStream(input.buffered()).use { zip ->
                    while (true) {
                        val e = zip.nextEntry ?: break
                        if (e.isDirectory) continue
                        if (e.name == TAGS) { tagsJson = zip.readBytes().decodeToString(); continue }
                        if (e.name == FOLDERS) { foldersJson = zip.readBytes().decodeToString(); continue }
                        if (!e.name.startsWith(NOTES)) continue
                        val f = File(staging, e.name.removePrefix(NOTES)).canonicalFile
                        require(f.path.startsWith(base)) { "A bad entry in the backup" }
                        f.parentFile?.mkdirs()
                        f.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            val adding = staging.listFiles().orEmpty().mapNotNull { d ->
                val meta = File(d, NoteRepository.META)
                if (!meta.exists() || File(root, d.name).exists()) return@mapNotNull null
                // a quick note's handwriting isn't a note of its own
                val text = meta.readText()
                if (runCatching { org.json.JSONObject(text).optBoolean("quick") }.getOrDefault(false)) null
                else com.badnotes.ink.pro.Pro.kindOfMeta(text)
            }
            if (!allow(adding)) return@withContext -1
            var added = 0
            val renamed = HashMap<String, String>()
            for (d in staging.listFiles().orEmpty()) {
                if (!File(d, NoteRepository.META).exists()) continue
                var to = File(root, d.name)
                if (to.exists()) {
                    // the same note is already here: keep it as it is
                    continue
                }
                if (!d.renameTo(to)) { d.copyRecursively(to, overwrite = true) }
                renamed[d.name] = to.name
                added++
            }
            tagsJson?.let { j ->
                val theirs = runCatching { TagBook.fromJson(org.json.JSONObject(j)) }.getOrNull()
                if (theirs != null) NoteTags.update(c) { mine ->
                    var b = mine
                    for ((note, tags) in theirs.notes) {
                        val id = renamed[note] ?: continue
                        for (t in tags) b = b.add(id, t)
                    }
                    b
                }
            }
            // the backup's folders, so its notes land in them again
            if (foldersJson != null) Folders.load(c)
            foldersJson?.let { j ->
                runCatching {
                    val a = org.json.JSONArray(j)
                    val list = (0 until a.length()).map { a.getJSONObject(it) }.sortedBy { it.getString("path").count { ch -> ch == '/' } }
                    for (o in list) {
                        val path = o.getString("path")
                        if (Folders.exists(path)) continue
                        Folders.create(
                            c, path.substringBeforeLast('/', ""), path.substringAfterLast('/'),
                            FolderStyle(o.optString("color", "lavender"), if (o.has("custom")) o.getInt("custom") else null, o.optString("icon").ifEmpty { null }),
                        )
                    }
                }
            }
            added
        } finally {
            staging.deleteRecursively()
        }
    }

    @Suppress("unused")
    private fun newId() = UUID.randomUUID().toString()
}
