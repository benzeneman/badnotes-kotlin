package com.badnotes.ink.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Automatic backups (Settings › Backup & restore): a full [Backup] zip on this device every day or
 * week ([AppPrefs.backupEvery]), checked each time the app comes to the screen; only the newest
 * [AppPrefs.backupKeep] stay. They live in the app's own files folder on shared storage
 * (Android/data/<app>/files/Backups), so they go if the app is uninstalled: for a copy kept
 * elsewhere there is "Save a backup".
 */
object AutoBackup {
    private const val PREFIX = "BadNotes backup "
    private val mutex = Mutex()
    private val _files = MutableStateFlow<List<File>>(emptyList())
    /** The automatic backups, newest first. */
    val files: StateFlow<List<File>> = _files

    fun dir(c: Context): File = File(c.getExternalFilesDir(null) ?: c.filesDir, "Backups")

    suspend fun refresh(c: Context) = withContext(Dispatchers.IO) {
        _files.value = dir(c).listFiles().orEmpty()
            .filter { it.isFile && it.name.startsWith(PREFIX) && it.name.endsWith(".zip") }
            .sortedByDescending { it.lastModified() }
    }

    /** Makes a backup if the schedule says one is due. */
    suspend fun runIfDue(c: Context) {
        val days = AppPrefs.backupEvery.value
        if (days <= 0) return
        mutex.withLock {
            refresh(c)
            val last = _files.value.firstOrNull()?.lastModified() ?: 0L
            // a little early is fine: a daily backup made at 9:00 shouldn't wait for 9:01 tomorrow
            if (System.currentTimeMillis() - last < days * 86_400_000L - 3_600_000L) return
            runCatching { make(c) }
        }
    }

    /** Makes a backup now and drops the oldest past the number kept; the number of notes in it. */
    suspend fun backUpNow(c: Context): Int = mutex.withLock { make(c) }

    private suspend fun make(c: Context): Int {
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HHmmss", java.util.Locale.ROOT).format(java.util.Date())
        val n = Backup.saveFile(c, File(dir(c), "$PREFIX$stamp.zip"))
        refresh(c)
        val keep = AppPrefs.backupKeep.value.coerceAtLeast(1)
        withContext(Dispatchers.IO) { _files.value.drop(keep).forEach { it.delete() } }
        refresh(c)
        return n
    }

    /** "5 Dec 2026, 11:30" for a backup's list row. */
    fun label(f: File): String =
        java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(f.lastModified()))
}
