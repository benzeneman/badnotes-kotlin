package com.badnotes.ink.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sync planner against an in-memory cloud: devices plan, carry out the plan on fakes, and
 * must end up agreeing without losing anything.
 */
class SyncPlannerTest {

    // ------------------------------------------------------------ fakes

    private class Cloud {
        val revs = HashMap<String, MutableList<Rev>>()
        var clock = 1000L
        var counter = 0
        fun newRev() = "r%04d".format(++counter)
        fun snapshot(): Map<String, List<Rev>> = revs.mapValues { it.value.toList() }.filterValues { it.isNotEmpty() }
    }

    private class Device(val name: String) {
        val notes = HashMap<String, NoteState>()
        val trash = HashMap<String, NoteState>()
        val base = HashMap<String, Rev>()
        val open = HashSet<String>()
    }

    private fun state(vararg files: Pair<String, String>, versions: Set<String> = emptySet()) =
        NoteState(files.associate { (p, content) -> p to FileSig(content, content.length.toLong()) }, versions)

    private fun text(s: NoteState) = s.files["ink.bin"]?.md5

    /** Plans and acts until nothing is left (at most [maxPasses]); the plans made. */
    private fun sync(d: Device, cloud: Cloud, maxPasses: Int = 5, input: (PlanInput) -> PlanInput = { it }): List<Plan> {
        val plans = ArrayList<Plan>()
        repeat(maxPasses) {
            val plan = SyncPlanner.plan(
                input(PlanInput(HashMap(d.base), HashMap(d.notes), cloud.snapshot(), d.trash.keys.toSet(), d.open.toSet(), { it != "thumb.jpg" })),
            )
            plans += plan
            if (plan.abort != null || plan.isEmpty) return plans
            for (a in plan.actions) act(d, cloud, a)
        }
        return plans
    }

    private fun act(d: Device, cloud: Cloud, a: Action) {
        val list = cloud.revs.getOrPut(a.id) { ArrayList() }
        when (a) {
            is Action.Upload -> {
                val st = d.notes[a.id] ?: return
                val r = Rev(cloud.newRev(), listOfNotNull(a.parent?.rev), ++cloud.clock, false, st)
                list += r
                list.removeAll { it.rev in a.supersede }
                d.base[a.id] = r
            }
            is Action.Download -> {
                d.notes[a.id] = a.rev.state
                d.base[a.id] = a.rev
            }
            is Action.ConflictCopy -> if (a.copyId !in d.notes) d.notes[a.copyId] = a.rev.state
            is Action.Tombstone -> {
                val r = Rev(cloud.newRev(), listOf(a.parent.rev), ++cloud.clock, true)
                list += r
                list.removeAll { it.rev in a.supersede }
                d.base[a.id] = r
            }
            is Action.TrashLocal -> {
                d.trash[a.id] = d.notes.remove(a.id)!!
                d.base[a.id] = a.rev
            }
            is Action.Adopt -> d.base[a.id] = a.rev
            is Action.DeleteRevs -> list.removeAll { it.rev in a.revs }
            is Action.Forget -> d.base.remove(a.id)
            is Action.Defer -> {}
        }
    }

    private fun assertQuiet(d: Device, cloud: Cloud) {
        val plan = SyncPlanner.plan(PlanInput(d.base, d.notes, cloud.snapshot(), d.trash.keys, d.open, { it != "thumb.jpg" }))
        assertTrue("${d.name} still has ${plan.actions}", plan.isEmpty)
    }

    private fun contents(d: Device) = d.notes.values.mapNotNull { text(it) }.toSortedSet()

    // ------------------------------------------------------------ tests

    @Test
    fun firstSyncMergesBothDevices() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n1"] = state("ink.bin" to "a1"); notes["n2"] = state("ink.bin" to "a2") }
        val b = Device("B").apply { notes["n3"] = state("ink.bin" to "b3") }
        sync(a, cloud); sync(b, cloud); sync(a, cloud)
        assertEquals(setOf("n1", "n2", "n3"), a.notes.keys)
        assertEquals(a.notes, b.notes)
        assertQuiet(a, cloud); assertQuiet(b, cloud)
    }

    @Test
    fun secondRunChangesNothing() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n1"] = state("ink.bin" to "x") }
        sync(a, cloud)
        val before = cloud.snapshot()
        val plans = sync(a, cloud)
        assertTrue(plans.single().isEmpty)
        assertEquals(before, cloud.snapshot())
    }

    @Test
    fun onlyLocalChangeUploadsOnlyRemoteChangeDownloads() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "v1") }
        val b = Device("B")
        sync(a, cloud); sync(b, cloud)
        a.notes["n"] = state("ink.bin" to "v2")
        val up = sync(a, cloud).first().actions
        assertTrue(up.single() is Action.Upload)
        val down = sync(b, cloud).first().actions
        assertTrue(down.single() is Action.Download)
        assertEquals("v2", text(b.notes["n"]!!))
        assertEquals(1, b.notes.size)
    }

    @Test
    fun bothChangedKeepsBoth() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "v1") }
        val b = Device("B")
        sync(a, cloud); sync(b, cloud)
        a.notes["n"] = state("ink.bin" to "fromA")
        b.notes["n"] = state("ink.bin" to "fromB")
        sync(a, cloud); sync(b, cloud); sync(a, cloud)
        for (d in listOf(a, b)) {
            assertEquals(setOf("fromA", "fromB"), contents(d))
            assertEquals(2, d.notes.size)
        }
        assertEquals(a.notes, b.notes)
        assertQuiet(a, cloud); assertQuiet(b, cloud)
        // the note keeps B's (it wrote last); A's lives on as the conflict copy
        assertEquals("fromB", text(a.notes["n"]!!))
    }

    @Test
    fun simultaneousUploadsConvergeWithoutLoss() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "v1") }
        val b = Device("B")
        sync(a, cloud); sync(b, cloud)
        // both upload from the same base before seeing each other: two heads
        a.notes["n"] = state("ink.bin" to "fromA")
        b.notes["n"] = state("ink.bin" to "fromB")
        val pa = SyncPlanner.plan(PlanInput(HashMap(a.base), HashMap(a.notes), cloud.snapshot()))
        val pb = SyncPlanner.plan(PlanInput(HashMap(b.base), HashMap(b.notes), cloud.snapshot()))
        for (x in pa.actions) act(a, cloud, x)
        for (x in pb.actions) act(b, cloud, x)
        assertEquals(2, cloud.revs["n"]!!.size)
        repeat(3) { sync(a, cloud); sync(b, cloud) }
        for (d in listOf(a, b)) assertEquals(setOf("fromA", "fromB"), contents(d))
        assertEquals(a.notes, b.notes)
        assertEquals(1, cloud.revs["n"]!!.size)
        assertQuiet(a, cloud); assertQuiet(b, cloud)
    }

    @Test
    fun deletionGoesToTrashOnTheOtherDevice() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "v1"); notes["m"] = state("ink.bin" to "keep") }
        val b = Device("B")
        sync(a, cloud); sync(b, cloud)
        a.trash["n"] = a.notes.remove("n")!!
        assertTrue(sync(a, cloud).first().actions.any { it is Action.Tombstone })
        sync(b, cloud)
        assertFalse("n" in b.notes)
        assertTrue("never deleted for good: it is in B's Trash", "n" in b.trash)
        assertQuiet(a, cloud); assertQuiet(b, cloud)
    }

    @Test
    fun editBeatsDeletion() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "v1") }
        val b = Device("B")
        sync(a, cloud); sync(b, cloud)
        a.trash["n"] = a.notes.remove("n")!!
        sync(a, cloud)
        b.notes["n"] = state("ink.bin" to "edited") // B edited before hearing of the deletion
        sync(b, cloud); sync(a, cloud)
        assertEquals("edited", text(b.notes["n"]!!))
        assertEquals("edited", text(a.notes["n"]!!))
        assertQuiet(a, cloud); assertQuiet(b, cloud)
    }

    @Test
    fun restoredFromTrashComesBack() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "v1") }
        val b = Device("B")
        sync(a, cloud); sync(b, cloud)
        a.trash["n"] = a.notes.remove("n")!!
        sync(a, cloud); sync(b, cloud)
        b.notes["n"] = b.trash.remove("n")!! // restored on B
        sync(b, cloud); sync(a, cloud)
        assertEquals("v1", text(a.notes["n"]!!))
    }

    @Test
    fun emptyCloudListingAborts() {
        val cloud = Cloud()
        val a = Device("A")
        for (i in 1..5) a.notes["n$i"] = state("ink.bin" to "c$i")
        sync(a, cloud)
        cloud.revs.clear() // the folder was emptied, or the listing came back empty
        val plan = sync(a, cloud).single()
        assertNotNull(plan.abort)
        assertTrue(plan.actions.isEmpty())
        assertEquals(5, a.notes.size)
    }

    @Test
    fun notesVanishedHereAbortInsteadOfDeletingEverywhere() {
        val cloud = Cloud()
        val a = Device("A")
        for (i in 1..4) a.notes["n$i"] = state("ink.bin" to "c$i")
        sync(a, cloud)
        a.notes.clear() // wiped, not trashed
        val plan = sync(a, cloud).single()
        assertNotNull(plan.abort)
        assertTrue(cloud.revs.values.all { l -> l.none { it.deleted } })
    }

    @Test
    fun lostStateMatchesByContentWithoutConflicts() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "same"); notes["m"] = state("ink.bin" to "other") }
        sync(a, cloud)
        a.base.clear() // sync state lost
        val actions = sync(a, cloud).flatMap { it.actions }
        assertTrue(actions.all { it is Action.Adopt })
        assertEquals(2, a.notes.size)
        assertQuiet(a, cloud)
    }

    @Test
    fun lostStateWithDifferencesMakesConflictCopies() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "cloud") }
        sync(a, cloud)
        a.base.clear()
        a.notes["n"] = state("ink.bin" to "local")
        sync(a, cloud)
        assertEquals(setOf("cloud", "local"), contents(a))
        assertQuiet(a, cloud)
    }

    @Test
    fun cloudTombstoneWithoutBaseNeverDeletesHere() {
        val cloud = Cloud()
        cloud.revs["n"] = mutableListOf(Rev("t1", emptyList(), 5, true))
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "mine") }
        sync(a, cloud)
        assertEquals("mine", text(a.notes["n"]!!))
        assertTrue(cloud.revs["n"]!!.single().let { !it.deleted })
    }

    @Test
    fun openNoteIsNotReplacedButStillUploads() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "v1") }
        val b = Device("B")
        sync(a, cloud); sync(b, cloud)
        a.notes["n"] = state("ink.bin" to "v2")
        sync(a, cloud)
        b.open += "n"
        val plan = sync(b, cloud).first()
        assertTrue(plan.actions.single() is Action.Defer)
        assertEquals("v1", text(b.notes["n"]!!))
        b.open.clear()
        sync(b, cloud)
        assertEquals("v2", text(b.notes["n"]!!))

        // an open note's saved changes still go up
        b.open += "n"
        b.notes["n"] = state("ink.bin" to "v3")
        assertTrue(sync(b, cloud).first().actions.single() is Action.Upload)
    }

    @Test
    fun thumbnailAloneIsNoChange() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "v1", "thumb.jpg" to "t1") }
        sync(a, cloud)
        a.notes["n"] = state("ink.bin" to "v1", "thumb.jpg" to "t2")
        assertTrue(sync(a, cloud).single().isEmpty)
    }

    @Test
    fun versionsTravelWithoutConflicts() {
        val cloud = Cloud()
        val a = Device("A").apply { notes["n"] = state("ink.bin" to "v1", versions = setOf("5000_1")) }
        val b = Device("B")
        sync(a, cloud); sync(b, cloud)
        assertEquals(setOf("5000_1"), b.notes["n"]!!.versions)
        // B keeps another version without changing the note: it goes up, A learns of it
        b.notes["n"] = b.notes["n"]!!.copy(versions = setOf("5000_1", "6000_1"))
        val up = sync(b, cloud).first().actions.single()
        assertTrue(up is Action.Upload)
        val next = sync(a, cloud).first().actions.single()
        assertTrue(next is Action.Adopt && next.fetchVersions == setOf("6000_1"))
    }

    @Test
    fun mergeKeepsBothSidesChanges() {
        val base = mapOf("a" to "1", "b" to "1", "c" to "1")
        val local = mapOf("a" to "2", "b" to "1", "c" to "1", "d" to "new")
        val remote = mapOf("a" to "1", "b" to "3") // c deleted there
        val m = Merge3.merge(base, local, remote)
        assertEquals(mapOf("a" to "2", "b" to "3", "d" to "new"), m)
    }

    @Test
    fun mergeChangeBeatsDeleteAndConflictsAgree() {
        val base = mapOf("x" to "1", "y" to "1")
        val here = Merge3.merge(base, mapOf("x" to "2", "y" to "a"), mapOf("y" to "b"))
        val there = Merge3.merge(base, mapOf("y" to "b"), mapOf("x" to "2", "y" to "a"))
        assertEquals("2", here["x"])
        assertEquals(here, there) // the same answer on both devices
    }

    @Test
    fun mergeWithoutBaseDeletesNothing() {
        val m = Merge3.merge(null, mapOf("a" to "1"), mapOf("b" to "2"))
        assertEquals(mapOf("a" to "1", "b" to "2"), m)
    }
}
