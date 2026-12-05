package com.badnotes.ink.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When automatic sync fires after changes: the pen's rests, the 2-minute ceiling, leaving a note. */
class SyncTriggerTest {

    private fun trigger() = SyncTrigger(idleMs = 10_000, maxWaitMs = 120_000, restMs = 2_000, exitMs = 2_000)

    /** Runs a clock over [saves] (times of autosaves) up to [until]; the times sync fired. */
    private fun simulate(t: SyncTrigger, saves: List<Long>, until: Long, exits: List<Long> = emptyList()): List<Long> {
        val fired = ArrayList<Long>()
        var now = 0L
        val events = (saves.map { it to 0 } + exits.map { it to 1 }).sortedBy { it.first }
        var i = 0
        while (now <= until) {
            while (i < events.size && events[i].first <= now) {
                if (events[i].second == 0) t.changed(events[i].first) else t.left(events[i].first)
                i++
            }
            if (t.isDue(now)) { fired += now; t.started() }
            now += 100
        }
        return fired
    }

    @Test
    fun nothingChangedNothingDue() {
        val t = trigger()
        assertNull(t.dueAt())
        assertFalse(t.isDue(1_000_000))
    }

    @Test
    fun oneSaveSyncsTenSecondsLater() {
        val t = trigger()
        t.changed(5_000)
        assertEquals(15_000L, t.dueAt())
        assertFalse(t.isDue(14_900))
        assertTrue(t.isDue(15_000))
    }

    @Test
    fun savesWhileWritingPushItBack() {
        val t = trigger()
        t.changed(0)
        t.changed(4_000)
        t.changed(8_000)
        assertEquals(18_000L, t.dueAt())
    }

    @Test
    fun endlessWritingStillSyncsEveryTwoMinutes() {
        // an autosave every 3 s for 10 minutes (each a moment after a stroke): never 10 s of rest
        val saves = (0L..600_000L step 3_000L).toList()
        val fired = simulate(trigger(), saves, until = 600_000)
        assertTrue("fired ${fired.size} times", fired.size >= 4)
        // the first one comes within the ceiling plus a rest of the pen
        assertTrue(fired.first() in 120_000L..125_000L)
        // never more than ceiling + a save interval apart, never while the pen just touched (2 s rest)
        for ((a, b) in fired.zipWithNext()) assertTrue("gap ${b - a}", b - a <= 125_000)
        for (f in fired) assertTrue(saves.none { it in (f - 2_000 + 1)..f })
    }

    @Test
    fun theCeilingWaitsForARestOfThePen() {
        val t = trigger()
        t.changed(0)
        t.changed(119_500) // saved just before the ceiling
        assertEquals(121_500L, t.dueAt())
    }

    @Test
    fun leavingANoteSyncsInTwoSeconds() {
        val t = trigger()
        t.changed(1_000)
        t.left(1_500)
        assertEquals(3_500L, t.dueAt())
    }

    @Test
    fun leavingWithoutChangesDoesNothing() {
        val t = trigger()
        t.left(1_000)
        assertNull(t.dueAt())
    }

    @Test
    fun aSyncTakesEverythingSoFar() {
        val t = trigger()
        t.changed(0)
        t.soon(0, 3_000)
        assertEquals(3_000L, t.dueAt())
        t.started()
        assertNull(t.dueAt())
        t.changed(20_000)
        assertEquals(30_000L, t.dueAt())
    }

    @Test
    fun earlierRequestWins() {
        val t = trigger()
        t.soon(0, 30_000)
        t.soon(1_000, 3_000)
        assertEquals(4_000L, t.dueAt())
        t.soon(2_000, 30_000)
        assertEquals(4_000L, t.dueAt())
    }

    @Test
    fun writingThenStoppingFiresOnceAfterTheRest() {
        val saves = (0L..30_000L step 2_000L).toList()
        val fired = simulate(trigger(), saves, until = 200_000)
        assertEquals(listOf(40_000L), fired)
    }

    @Test
    fun progressLinesAndFraction() {
        val p = SyncProgress(SyncProgress.Phase.UPLOADING, done = 2, total = 12, count = 3, countTotal = 12, title = "Physics", bytes = 1_048_576, bytesTotal = 4_194_304)
        assertEquals("Uploading 3 of 12 notes", p.line)
        assertEquals("1.0 of 4.0 MB", p.bytesLine)
        assertEquals((2 + 0.25f) / 12, p.fraction, 1e-6f)
        assertEquals(-1f, SyncProgress(SyncProgress.Phase.CHECKING).fraction, 0f)
        assertEquals("Downloading 1 of 1 note", SyncProgress(SyncProgress.Phase.DOWNLOADING, count = 1, countTotal = 1).line)
        assertEquals("", SyncProgress(SyncProgress.Phase.DOWNLOADING, bytes = 10, bytesTotal = 100).bytesLine)
    }
}
