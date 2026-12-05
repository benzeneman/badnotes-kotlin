package com.badnotes.ink.sync

import java.util.UUID

/*
 * The sync's decisions, kept free of Android so they are unit tested.
 *
 * Each note (and the library) is a "unit". In the cloud a unit is a set of immutable revisions:
 * a manifest file per revision naming its parent revisions. The heads (revisions no other one
 * names as a parent) are the unit's current state; two heads mean two devices wrote at once.
 * Every device keeps, per unit, the revision it last agreed with the cloud on (its base); a
 * change is "local" when this device's files differ from the base and "remote" when the head
 * is not the base. Nothing here ever deletes a note for good: a deletion from the cloud moves
 * the note to the local Trash, and when both sides changed both are kept.
 */

/** One file of a note: its MD5 (lower-case hex) and size. */
data class FileSig(val md5: String, val size: Long)

/**
 * A note's content: its files by path in the note folder, the names of its kept versions
 * ("<ms>_<pages>") and whether it is a quick note's handwriting.
 */
data class NoteState(
    val files: Map<String, FileSig>,
    val versions: Set<String> = emptySet(),
    val quick: Boolean = false,
)

/** A revision of a unit in the cloud. A deleted one (a tombstone) has no files. */
data class Rev(
    val rev: String,
    val parents: List<String>,
    val time: Long,
    val deleted: Boolean,
    val state: NoteState = NoteState(emptyMap()),
)

class PlanInput(
    /** The revision each unit last synced at. */
    val base: Map<String, Rev>,
    /** The notes in this device's notes folder. */
    val local: Map<String, NoteState>,
    /** Every revision in the cloud, by unit. */
    val remote: Map<String, List<Rev>>,
    /** Ids of notes in this device's Trash. */
    val localTrash: Set<String> = emptySet(),
    /** Notes open in an editor now: never replaced or trashed under it. */
    val open: Set<String> = emptySet(),
    /** Which files count when comparing contents (the thumbnail doesn't; recordings only when synced). */
    val compared: (String) -> Boolean = { true },
    /** Versions kept before this time (ms) are ignored: every device prunes them. */
    val versionCutoff: Long = 0L,
)

sealed class Action {
    abstract val id: String

    /** Send this device's note up as a new revision after [parent] (null: the first one). */
    data class Upload(override val id: String, val parent: Rev?, val supersede: List<String>, val fetchVersions: Set<String> = emptySet()) : Action()

    /** Replace (or create) the note here with [rev]. */
    data class Download(override val id: String, val rev: Rev, val fetchVersions: Set<String> = emptySet()) : Action()

    /** Keep [rev] as a separate note [copyId] ("… (conflict copy)"); the note itself is untouched. */
    data class ConflictCopy(override val id: String, val rev: Rev, val copyId: String) : Action()

    /** The note was deleted here: tell the cloud. */
    data class Tombstone(override val id: String, val parent: Rev, val supersede: List<String>) : Action()

    /** The note was deleted elsewhere and not changed here: move it to this device's Trash. */
    data class TrashLocal(override val id: String, val rev: Rev) : Action()

    /** The cloud already has what this device has: just remember [rev] as the base. */
    data class Adopt(override val id: String, val rev: Rev, val fetchVersions: Set<String> = emptySet()) : Action()

    /** Revisions no longer needed (superseded, or kept elsewhere as a conflict copy). */
    data class DeleteRevs(override val id: String, val revs: List<String>) : Action()

    /** Gone everywhere: forget the base. */
    data class Forget(override val id: String) : Action()

    /** Waits for the next sync (the note is open in an editor). */
    data class Defer(override val id: String, val reason: String) : Action()
}

class Plan(val actions: List<Action>, val abort: String? = null) {
    /** Nothing to do (deferred notes aside). */
    val isEmpty: Boolean get() = abort == null && actions.all { it is Action.Defer }
}

object SyncPlanner {
    /** The unit holding folders, tags, favorites, quick notes and locks. */
    const val LIBRARY = "library"

    /** Below this many synced notes the vanish checks don't apply (a few notes can go by hand). */
    private const val SAFETY_MIN = 3

    /** The id a conflict copy of revision [rev] of note [id] gets: the same on every device. */
    fun conflictId(id: String, rev: String): String = UUID.nameUUIDFromBytes("$id/$rev".toByteArray()).toString()

    /** The revisions no other present revision names as a parent (all of them if that leaves none). */
    fun heads(revs: List<Rev>): List<Rev> {
        val named = revs.flatMapTo(HashSet()) { it.parents }
        return revs.filter { it.rev !in named }.ifEmpty { revs }
    }

    /** The head every device keeps when there are several: edits beat deletions, then the newest, then the smallest id. */
    fun winner(heads: List<Rev>): Rev = heads.minWith(compareBy<Rev>({ it.deleted }, { -it.time }, { it.rev }))

    /** When version [name] ("<ms>_<pages>") was kept. */
    fun versionTime(name: String): Long = name.substringBefore('_').toLongOrNull() ?: 0L

    fun plan(input: PlanInput): Plan {
        safetyProblem(input)?.let { return Plan(emptyList(), it) }
        val ids = sortedSetOf<String>().apply {
            addAll(input.base.keys); addAll(input.local.keys); addAll(input.remote.keys)
            remove(LIBRARY)
        }
        val out = ArrayList<Action>()
        for (id in ids) out += planNote(input, id)
        return Plan(out)
    }

    /**
     * Refuses to go on when the cloud or this device suddenly lacks most of the notes synced
     * before (a wrong or emptied folder, a failed listing, a wiped device), instead of
     * re-uploading or deleting everything.
     */
    private fun safetyProblem(input: PlanInput): String? {
        val synced = input.base.filter { (id, r) -> id != LIBRARY && !r.deleted && !r.state.quick }.keys
        if (synced.size < SAFETY_MIN) return null
        val goneRemote = synced.count { input.remote[it].isNullOrEmpty() }
        if (goneRemote * 2 >= synced.size) {
            return "Google Drive is missing $goneRemote of the ${synced.size} notes synced before " +
                "(was the BadNotes folder in your Drive deleted or moved?). Nothing was changed. To upload everything again, sign out and sign in."
        }
        val goneLocal = synced.count { it !in input.local && it !in input.localTrash }
        if (goneLocal * 2 >= synced.size) {
            return "$goneLocal of the ${synced.size} synced notes are missing on this device and not in the Trash. " +
                "Sync stopped so they aren't deleted from your other devices."
        }
        return null
    }

    private fun planNote(input: PlanInput, id: String): List<Action> {
        val revs = input.remote[id].orEmpty()
        val b = input.base[id]
        val l = input.local[id]
        val out = ArrayList<Action>()
        if (revs.isEmpty()) {
            // New here, or lost from the cloud (the safety check has ruled out mass loss): send it up.
            if (l != null) out += Action.Upload(id, null, emptyList())
            else if (b != null) out += Action.Forget(id)
            return out
        }
        fun cmp(s: NoteState) = s.files.filterKeys(input.compared)
        fun same(a: NoteState, z: NoteState) = cmp(a) == cmp(z)
        fun live(v: Set<String>?) = v.orEmpty().filterTo(HashSet()) { versionTime(it) >= input.versionCutoff }

        val heads = heads(revs)
        val w = winner(heads)
        val headIds = heads.mapTo(HashSet()) { it.rev }
        val ancestors = revs.filter { it.rev !in headIds }.map { it.rev }
        val supersede = listOf(w.rev) + ancestors

        // Other heads: a device wrote at the same time. Their content is kept as conflict copies.
        val stale = ArrayList<String>()
        for (h in heads) {
            if (h === w) continue
            when {
                h.deleted -> stale += h.rev // an edit beats a deletion
                !w.deleted && same(h.state, w.state) -> stale += h.rev // the same content twice
                else -> {
                    val copy = conflictId(id, h.rev)
                    when {
                        // the copy is in the cloud (or was made and trashed here): this head can go
                        !input.remote[copy].isNullOrEmpty() || copy in input.localTrash -> stale += h.rev
                        copy in input.local || copy in input.base -> {} // made here, goes up as a note of its own
                        else -> out += Action.ConflictCopy(id, h, copy)
                    }
                }
            }
        }

        val lc = when {
            b == null || b.deleted -> l != null
            l == null -> true
            else -> !same(l, b.state)
        }
        val rc = b == null || b.rev != w.rev
        val fetch: Set<String> = if (w.deleted) emptySet() else live(w.state.versions) - live(l?.versions) - b?.state?.versions.orEmpty()
        val open = id in input.open
        var writes = false

        fun replaceHere(a: Action) {
            out += if (open) Action.Defer(id, "open in the editor") else a
        }

        when {
            // The cloud has what is here.
            l != null && !w.deleted && same(l, w.state) -> {
                if ((live(l.versions) - live(w.state.versions)).isNotEmpty()) {
                    out += Action.Upload(id, w, supersede, fetch); writes = true
                } else if (b?.rev != w.rev) out += Action.Adopt(id, w, fetch)
            }
            // Not here.
            l == null -> when {
                w.deleted -> if (b?.rev != w.rev) out += Action.Adopt(id, w)
                b != null && !b.deleted && !rc -> { out += Action.Tombstone(id, w, supersede); writes = true }
                // new elsewhere, brought back elsewhere, or changed elsewhere after it was deleted here
                else -> out += Action.Download(id, w, fetch)
            }
            // Deleted in the cloud.
            w.deleted -> {
                if (b != null && !b.deleted && !lc && rc) replaceHere(Action.TrashLocal(id, w))
                else { out += Action.Upload(id, w, supersede); writes = true } // changed or brought back here: it stays
            }
            // Different here and in the cloud.
            !rc -> { out += Action.Upload(id, w, supersede, fetch); writes = true }
            !lc -> replaceHere(Action.Download(id, w, fetch))
            else -> {
                // Both changed: the cloud's becomes a conflict copy, this device's goes up.
                val copy = conflictId(id, w.rev)
                if (copy !in input.local && copy !in input.base && copy !in input.localTrash && input.remote[copy].isNullOrEmpty()) {
                    out += Action.ConflictCopy(id, w, copy)
                }
                out += Action.Upload(id, w, supersede); writes = true
            }
        }
        // Superseded revisions are tidied up even when nothing is written.
        val tidy = stale + if (writes) emptyList() else ancestors
        if (tidy.isNotEmpty()) out += Action.DeleteRevs(id, tidy)
        return out
    }
}

/** A three-way merge of keyed values (the library: folders, tags, favorites, quick notes, locks). */
object Merge3 {
    /** Both sides changed a value: the larger wins (the same on every device). */
    val larger: (String, String?, String, String) -> Map<String, String> = { k, _, l, r -> mapOf(k to maxOf(l, r)) }

    /**
     * [local] and [remote] merged against [base] (null: no common past, nothing is deleted).
     * A value changed on one side only takes that change; deleted on one side and unchanged on
     * the other, it goes; changed on one side and deleted on the other, the change stays; changed
     * on both, [resolve] decides (it must give the same answer whichever side is local).
     */
    fun merge(
        base: Map<String, String>?,
        local: Map<String, String>,
        remote: Map<String, String>,
        resolve: (key: String, base: String?, local: String, remote: String) -> Map<String, String> = larger,
    ): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        val keys = LinkedHashSet<String>().apply { addAll(local.keys); addAll(remote.keys); base?.let { addAll(it.keys) } }
        for (k in keys) {
            val b = base?.get(k)
            val l = local[k]
            val r = remote[k]
            when {
                l == r -> if (l != null) out[k] = l
                l == b -> if (r != null) out[k] = r
                r == b -> if (l != null) out[k] = l
                l == null -> out[k] = r!!
                r == null -> out[k] = l
                else -> out.putAll(resolve(k, b, l, r))
            }
        }
        return out
    }

    /** Every section of [local] and [remote] merged against [base]'s. */
    fun sections(
        base: Map<String, Map<String, String>>?,
        local: Map<String, Map<String, String>>,
        remote: Map<String, Map<String, String>>,
        resolver: (section: String) -> ((String, String?, String, String) -> Map<String, String>),
    ): Map<String, Map<String, String>> {
        val names = LinkedHashSet<String>().apply { addAll(local.keys); addAll(remote.keys); base?.let { addAll(it.keys) } }
        return names.associateWith { s -> merge(base?.let { it[s].orEmpty() }, local[s].orEmpty(), remote[s].orEmpty(), resolver(s)) }
    }
}
