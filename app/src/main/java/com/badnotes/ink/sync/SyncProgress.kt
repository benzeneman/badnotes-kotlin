package com.badnotes.ink.sync

/** What one note is doing in sync, for its badge on the desk. [folder]: the note's folder path. */
data class ItemSync(val state: State, val folder: String = "", val progress: Float = -1f) {
    enum class State { WAITING, UPLOADING, DOWNLOADING, SYNCED, ERROR }

    val active: Boolean get() = state == State.UPLOADING || state == State.DOWNLOADING
}

/**
 * Where a sync is: the phase, the note being worked on ([count] of [countTotal] in this phase,
 * [title]) and its bytes; [done] of [total] counts every note step of the sync, for the ring.
 */
data class SyncProgress(
    val phase: Phase,
    val done: Int = 0,
    val total: Int = 0,
    val count: Int = 0,
    val countTotal: Int = 0,
    val title: String = "",
    val bytes: Long = 0,
    val bytesTotal: Long = 0,
) {
    enum class Phase { CHECKING, PREPARING, DOWNLOADING, UPLOADING, OTHER }

    /** 0..1 for the whole sync, or -1 while that isn't known (an endless ring then). */
    val fraction: Float
        get() {
            if (total <= 0) return -1f
            val part = if (bytesTotal > 0) (bytes.toFloat() / bytesTotal).coerceIn(0f, 1f) else 0f
            return ((done + part) / total).coerceIn(0f, 1f)
        }

    /** "Uploading 3 of 12 notes". */
    val line: String
        get() {
            fun of(verb: String) = if (countTotal <= 0) "$verb…" else "$verb $count of $countTotal ${if (countTotal == 1) "note" else "notes"}"
            return when (phase) {
                Phase.CHECKING -> "Checking Google Drive…"
                Phase.PREPARING -> if (countTotal <= 0) "Finding notes…" else "Finding notes: $count of $countTotal"
                Phase.DOWNLOADING -> of("Downloading")
                Phase.UPLOADING -> of("Uploading")
                Phase.OTHER -> if (title.isEmpty()) "Syncing…" else title
            }
        }

    /** "1.2 of 4.5 MB", or "" when there's nothing worth showing. */
    val bytesLine: String
        get() = if (bytesTotal < 256 * 1024) "" else "${mb(bytes)} of ${mb(bytesTotal)} MB"

    private fun mb(b: Long): String {
        val tenths = (b * 10 + 524_288) / 1_048_576
        return "${tenths / 10}.${tenths % 10}"
    }
}

/** What a sync tells the app while it runs (called on the sync thread). */
interface SyncReporter {
    fun progress(p: SyncProgress)
    fun item(id: String, s: ItemSync?)
    /** Notes or the library changed on this device (home reloads). */
    fun localChanged()
    /** A note the user is waiting for (downloaded first), or null. */
    fun priority(): String?
}
