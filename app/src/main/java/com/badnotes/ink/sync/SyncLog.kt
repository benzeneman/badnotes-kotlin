package com.badnotes.ink.sync

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Short diagnostics of each sync, for Settings › Copy sync log. Only counts, short note ids,
 * HTTP codes and reasons: never tokens, titles or file contents. Kept under ~128 KB.
 */
object SyncLog {
    private const val MAX = 128 * 1024
    @Volatile private var file: File? = null

    fun init(c: Context) {
        if (file == null) file = File(c.filesDir, "sync_log.txt")
    }

    @Synchronized
    fun add(line: String) {
        val f = file ?: return
        runCatching {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())
            f.appendText("$stamp  $line\n")
            if (f.length() > MAX) {
                val keep = f.readText().takeLast(MAX / 2)
                val tmp = File(f.path + ".tmp")
                tmp.writeText(keep.substringAfter('\n'))
                tmp.renameTo(f)
            }
        }
    }

    @Synchronized
    fun text(): String = runCatching { file?.takeIf { it.exists() }?.readText() }.getOrNull().orEmpty().ifEmpty { "(empty)" }

    /** The last [n] entries, newest first. */
    @Synchronized
    fun last(n: Int): List<String> = runCatching {
        file?.takeIf { it.exists() }?.readLines()?.filter { it.isNotBlank() }?.takeLast(n)?.reversed()
    }.getOrNull().orEmpty()

    /** A note id, shortened for the log. */
    fun id(id: String) = id.take(8)
}
