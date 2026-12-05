package com.badnotes.ink.sync

import com.badnotes.ink.data.NoteFileLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Notes open in an editor (notebook editor or quick note pad). Sync never replaces or trashes
 * them; it still sends up their last saved state. Also tracks when writing last happened, so
 * automatic sync stays away while the user is writing.
 */
object OpenNotes {
    private val counts = ConcurrentHashMap<String, Int>()
    @Volatile var lastActivity = 0L
        private set

    /** Marks [id] open (call before reading it, then [awaitStable]). */
    fun open(id: String) {
        counts.merge(id, 1, Int::plus)
        touch()
    }

    /** Waits until no sync is in the middle of swapping [id]'s files. */
    suspend fun awaitStable(id: String) = withContext(Dispatchers.IO) { NoteFileLock.read(id) {} }

    fun close(id: String) {
        counts.computeIfPresent(id) { _, n -> if (n <= 1) null else n - 1 }
        touch()
    }

    fun isOpen(id: String) = (counts[id] ?: 0) > 0

    fun all(): Set<String> = counts.keys.toSet()

    fun touch() { lastActivity = System.currentTimeMillis() }

    /** A note is open and was written in the last [ms]. */
    fun busy(ms: Long): Boolean = counts.isNotEmpty() && System.currentTimeMillis() - lastActivity < ms
}
