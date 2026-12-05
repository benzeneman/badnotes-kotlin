package com.badnotes.ink.sync

/**
 * When the automatic sync after changes is due (pure: no Android, unit tested).
 *
 * - [idleMs] after the last change, once the pen has rested.
 * - At most [maxWaitMs] after the first change not yet synced: a long writing session still syncs
 *   every couple of minutes, at the next short rest of the pen ([restMs] after a save).
 * - Leaving a note with unsynced changes: [exitMs] later.
 * - [soon]: an explicit request (app opened, setting turned on) at a given delay.
 *
 * Times are milliseconds of one monotonic clock. Not thread-safe: the caller holds a lock.
 */
class SyncTrigger(
    val idleMs: Long = 10_000,
    val maxWaitMs: Long = 120_000,
    val restMs: Long = 2_000,
    val exitMs: Long = 2_000,
) {
    /** The first and last change not yet synced (-1: none). */
    var first = -1L
        private set
    var last = -1L
        private set
    private var soonAt = -1L

    val pending: Boolean get() = first >= 0 || soonAt >= 0

    /** A note was saved at [now]. */
    fun changed(now: Long) {
        if (first < 0) first = now
        last = maxOf(last, now)
    }

    /** The user left a note at [now]: its unsynced changes go up shortly. */
    fun left(now: Long) {
        if (first >= 0) soon(now, exitMs)
    }

    /** Sync at [now] + [delayMs] at the latest (earlier requests stay). */
    fun soon(now: Long, delayMs: Long) {
        val at = now + delayMs
        soonAt = if (soonAt < 0) at else minOf(soonAt, at)
    }

    /** When the sync is due, or null if nothing waits. */
    fun dueAt(): Long? {
        if (!pending) return null
        var due = Long.MAX_VALUE
        if (first >= 0) due = maxOf(minOf(last + idleMs, first + maxWaitMs), last + restMs)
        if (soonAt >= 0) due = minOf(due, soonAt)
        return due
    }

    fun isDue(now: Long): Boolean = dueAt()?.let { now >= it } ?: false

    /** A sync starts now and takes every change so far: later ones wait for the next. */
    fun started() {
        first = -1
        last = -1
        soonAt = -1
    }
}
