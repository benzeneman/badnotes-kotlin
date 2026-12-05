package com.badnotes.ink.sync

import android.content.Context
import com.badnotes.ink.data.Trash
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.coroutineContext

/** Sync stopped on purpose, nothing changed (see [SyncPlanner]'s safety checks). */
class SyncAbort(message: String) : Exception(message)

/**
 * What sync remembers, in `files/sync/` (every file written whole, then renamed): the Drive
 * folder ids, when blobs were last tidied, each unit's base manifest (`base/<unit>.json`) and the
 * MD5 cache. Missing or unreadable, it is a first sync again: nothing is deleted, notes are
 * matched by id and content.
 */
class SyncStore(c: Context) {
    val dir = File(c.filesDir, "sync")
    private val baseDir = File(dir, "base")
    private val stateFile = File(dir, "state.json")
    val hashes = HashCache(File(dir, "hashes.json"))

    private val state: JSONObject = runCatching { JSONObject(stateFile.readText()) }.getOrDefault(JSONObject())

    fun get(key: String): String? = state.optString(key).takeIf { it.isNotEmpty() }
    fun getLong(key: String): Long = state.optLong(key)

    fun put(key: String, value: Any) {
        state.put(key, value)
        write(stateFile, state.toString())
    }

    private fun write(f: File, text: String) {
        f.parentFile?.mkdirs()
        val tmp = File(f.path + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) error("Could not save the sync state")
    }

    fun bases(): Map<String, Manifest> = baseDir.listFiles().orEmpty().filter { it.name.endsWith(".json") }.mapNotNull { f ->
        runCatching { Manifest.fromJson(JSONObject(f.readText())) }.getOrNull()?.takeIf { it.unit == f.name.removeSuffix(".json") }
    }.associateBy { it.unit }

    fun saveBase(m: Manifest) = write(File(baseDir, "${m.unit}.json"), m.toJson().toString())

    fun forgetBase(unit: String) { File(baseDir, "$unit.json").delete() }
}

/** One sync: a few passes of list → plan → act, until nothing is left to do. */
class SyncEngine(
    private val c: Context,
    private val drive: DriveClient,
    private val store: SyncStore,
    private val recordings: Boolean,
    private val reporter: SyncReporter,
) {
    class Result {
        var uploaded = 0
        var downloaded = 0
        var conflicts = 0
        var trashed = 0
        var deferred = 0
        var failed = 0
        var firstError: String? = null
        var localChanged = false
        var again = false
        override fun toString() = "up $uploaded, down $downloaded, conflicts $conflicts, trashed $trashed, deferred $deferred, failed $failed"
    }

    private class Folders(val notes: String, val blobs: String)

    /** The manifests in the cloud now. */
    private class Listing(
        val byUnit: Map<String, Map<String, Manifest>>,
        val fileIds: Map<String, String>,
        val broken: Set<String>,
    ) {
        fun manifest(unit: String, rev: String): Manifest? = byUnit[unit]?.get(rev)
        fun revs(unit: String): List<Rev> = byUnit[unit]?.values?.map { it.toRev() }.orEmpty()
        fun heads(unit: String): List<Manifest> {
            val m = byUnit[unit] ?: return emptyList()
            val headRevs = SyncPlanner.heads(m.values.map { it.toRev() }).map { it.rev }.toSet()
            return m.values.filter { it.rev in headRevs }.sortedBy { it.rev }
        }
    }

    private val local = LocalNotes(c, store.hashes)
    private val compared: (String) -> Boolean = { p -> p != LocalNotes.THUMB && (recordings || !LocalNotes.isRecording(p)) }
    private val seen = HashMap<String, Manifest>()
    private val result = Result()
    private var done = 0
    private var total = 0
    private var phase = SyncProgress.Phase.CHECKING
    private var count = 0
    private var countTotal = 0

    suspend fun run(): Result {
        reporter.progress(SyncProgress(SyncProgress.Phase.CHECKING))
        local.recover()
        val folders = folders()
        foldersNow = folders
        var listing: Listing? = null
        try {
            for (pass in 0 until 4) {
                coroutineContext.ensureActive()
                val (l, more) = pass(folders)
                listing = l
                if (!more) break
            }
            listing?.let { if (result.failed == 0) gc(folders, it) }
        } finally {
            store.hashes.save { true }
        }
        return result
    }

    private fun log(s: String) = SyncLog.add(s)

    private suspend fun folders(): Folders {
        // a Drive already synced as "BadNotes Ink" keeps that folder (its notes stay found); else our own folder
        val root = drive.findFolder(LEGACY_ROOT_NAME, "root") ?: drive.ensureFolder(ROOT_NAME, "root")
        val f = Folders(drive.ensureFolder("notes", root), drive.ensureFolder("blobs", root))
        val before = store.get("root")
        if (before != null && before != root) log("Drive folder changed (it was replaced)")
        if (before != root) store.put("root", root)
        return f
    }

    private suspend fun list(f: Folders, bases: Map<String, Manifest>): Listing {
        val byUnit = HashMap<String, HashMap<String, Manifest>>()
        val ids = HashMap<String, String>()
        val broken = HashSet<String>()
        for (file in drive.list(f.notes)) {
            val (unit, rev) = Manifest.parseName(file.name) ?: continue
            ids[file.name] = file.id
            val m = seen[file.name] ?: bases[unit]?.takeIf { it.rev == rev } ?: try {
                Manifest.fromJson(JSONObject(drive.readSmall(file.id).decodeToString()))
                    .takeIf { it.unit == unit && it.rev == rev } ?: error("Name and content differ")
            } catch (e: CancellationException) {
                throw e
            } catch (e: DriveError) {
                if (e.kind == DriveError.Kind.NOT_FOUND) continue // deleted meanwhile
                if (e.stopsSync) throw e
                log("manifest ${SyncLog.id(unit)} unreadable: ${e.message}"); broken += unit; continue
            } catch (e: Exception) {
                log("manifest ${SyncLog.id(unit)} unreadable: ${e.javaClass.simpleName}"); broken += unit; continue
            }
            seen[file.name] = m
            byUnit.getOrPut(unit) { HashMap() }[rev] = m
        }
        return Listing(byUnit, ids, broken)
    }

    /** One pass; whether another one is worth doing. */
    private suspend fun pass(f: Folders): Pair<Listing, Boolean> {
        val bases = store.bases()
        val listing = list(f, bases)

        // 1. The library first, so locks and folders are in place before notes arrive.
        val libBefore = LibrarySync.snapshot(c)
        val libHeads = listing.heads(SyncPlanner.LIBRARY)
        val libBase = bases[SyncPlanner.LIBRARY]?.library?.let(LibrarySync::canonical)
        if (SyncPlanner.LIBRARY !in listing.broken && libHeads.isNotEmpty()) {
            val merged = LibrarySync.merge(libBase, libBefore, libHeads.map { it.library.orEmpty() })
            if (merged != libBefore) {
                LibrarySync.apply(c, libBefore, merged)
                result.localChanged = true
                reporter.localChanged()
                log("library merged from the cloud")
            }
            fetchPhotos(libHeads)
        }

        // 2. Notes.
        val skip = listing.broken
        val job = coroutineContext[kotlinx.coroutines.Job]
        val localStates = local.scan(recordings) { job?.ensureActive() }.filterKeys { it !in skip }
        val input = PlanInput(
            base = bases.filterKeys { it != SyncPlanner.LIBRARY && it !in skip }.mapValues { it.value.toRev() },
            local = localStates,
            remote = listing.byUnit.keys.filter { it != SyncPlanner.LIBRARY && it !in skip }.associateWith { listing.revs(it) },
            localTrash = local.trashIds(),
            open = OpenNotes.all(),
            compared = compared,
            versionCutoff = System.currentTimeMillis() - VERSION_DAYS * 86_400_000L,
        )
        val plan = SyncPlanner.plan(input)
        plan.abort?.let { throw SyncAbort(it) }
        val order = listOf(
            Action.ConflictCopy::class, Action.Adopt::class, Action.Forget::class, Action.DeleteRevs::class,
            Action.Download::class, Action.TrashLocal::class, Action.Upload::class, Action.Tombstone::class, Action.Defer::class,
        )
        fun rank(a: Action) = order.indexOfFirst { it.isInstance(a) }
        val actions = plan.actions.sortedBy(::rank)
        // newest first; a note the user is waiting for jumps the queue (see below)
        val downloads = ArrayList(actions.filterIsInstance<Action.Download>().sortedByDescending { listing.manifest(it.id, it.rev.rev)?.time ?: 0L })
        val fresh = downloads.filter { it.id !in localStates }
        total = actions.count { it is Action.Upload || it is Action.Download || it is Action.ConflictCopy || it is Action.TrashLocal || it is Action.Tombstone }
        done = 0
        if (actions.isNotEmpty()) log("pass: ${actions.groupingBy { it.javaClass.simpleName }.eachCount()}")
        placeholders(fresh, listing, skip)
        for (a in actions) if (a is Action.Upload || a is Action.Download) reporter.item(a.id, ItemSync(ItemSync.State.WAITING, infoOf(a.id).second))

        var more = false
        suspend fun perform(a: Action) {
            coroutineContext.ensureActive()
            try {
                act(a, listing, bases, localStates)
                if (a !is Action.Adopt && a !is Action.Forget && a !is Action.Defer) more = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthRequired) {
                throw e
            } catch (e: DriveError) {
                if (e.kind == DriveError.Kind.CHANGED) { result.again = true; more = true; log("${SyncLog.id(a.id)} changed while syncing: again"); return }
                if (e.stopsSync) throw e
                fail(a, e.message ?: "Drive error")
            } catch (e: Exception) {
                fail(a, e.javaClass.simpleName)
            }
        }
        val downloadRank = order.indexOf(Action.Download::class)
        begin(SyncProgress.Phase.OTHER, 0)
        for (a in actions) if (rank(a) < downloadRank) perform(a)
        begin(SyncProgress.Phase.DOWNLOADING, downloads.size)
        while (downloads.isNotEmpty()) {
            val wanted = reporter.priority()
            val i = downloads.indexOfFirst { it.id == wanted }.coerceAtLeast(0)
            perform(downloads.removeAt(i))
        }
        begin(SyncProgress.Phase.UPLOADING, actions.count { it is Action.Upload })
        for (a in actions) if (rank(a) > downloadRank) perform(a)

        // 3. Library up, with what notes brought (conflict copies' locks and tags).
        if (SyncPlanner.LIBRARY !in listing.broken) uploadLibrary(f, listing, libHeads, bases[SyncPlanner.LIBRARY])
        if (result.localChanged) LibrarySync.ensureFolders(c, noteFolders())
        return listing to more
    }

    private fun fail(a: Action, why: String) {
        if (a is Action.Upload || a is Action.Download) reporter.item(a.id, ItemSync(ItemSync.State.ERROR, infoOf(a.id).second))
        result.failed++
        if (result.firstError == null) result.firstError = why
        log("${a.javaClass.simpleName} ${SyncLog.id(a.id)} failed: $why")
    }

    private fun begin(p: SyncProgress.Phase, n: Int) {
        phase = p
        count = 0
        countTotal = n
    }

    /** The next note step starts ([inPhase]: it counts in the phase's "3 of 12"). */
    private fun step(title: String, inPhase: Boolean = true) {
        if (inPhase) count++
        reporter.progress(SyncProgress(phase, done, total, count, countTotal, title))
        done++
    }

    /** Bytes of the step going on. */
    private fun bytes(title: String, now: Long, of: Long) {
        reporter.progress(SyncProgress(phase, done - 1, total, count, countTotal, title, now, of))
    }

    /** A note's title and folder, from its meta here or its placeholder ("", "" if neither). */
    private fun infoOf(id: String): Pair<String, String> {
        val meta = File(local.noteDir(id), com.badnotes.ink.data.NoteRepository.META).takeIf { it.isFile }
            ?: Placeholders.file(c, id, com.badnotes.ink.data.NoteRepository.META)
            ?: return "" to ""
        return runCatching {
            val o = JSONObject(meta.readText())
            (if (o.optBoolean("quick")) "Quick note" else o.optString("title")) to o.optString("folder")
        }.getOrDefault("" to "")
    }

    /**
     * Placeholders for notes this device doesn't have yet (their meta and thumbnail, small), so
     * the desk lists them all at once; ones no longer coming go.
     */
    private suspend fun placeholders(fresh: List<Action.Download>, listing: Listing, broken: Set<String>) {
        val coming = fresh.mapTo(HashSet()) { it.id }
        val had = Placeholders.ids(c)
        var changed = false
        for (id in had) if (id !in coming && id !in broken) { Placeholders.drop(c, id); changed = true }
        val todo = fresh.filter { it.id !in had }.mapNotNull { a -> listing.manifest(a.id, a.rev.rev)?.takeIf { !it.quick } }
        begin(SyncProgress.Phase.PREPARING, todo.size)
        val tmpRoot = File(store.dir, "work/ph")
        for ((i, m) in todo.withIndex()) {
            coroutineContext.ensureActive()
            val meta = m.files[com.badnotes.ink.data.NoteRepository.META] ?: continue
            reporter.progress(SyncProgress(SyncProgress.Phase.PREPARING, done, total, i + 1, todo.size))
            val tmp = File(tmpRoot, m.unit).apply { deleteRecursively(); mkdirs() }
            try {
                drive.download(meta.blob, File(tmp, com.badnotes.ink.data.NoteRepository.META), meta.md5, meta.size)
                m.files[LocalNotes.THUMB]?.let { t ->
                    try {
                        drive.download(t.blob, File(tmp, LocalNotes.THUMB), t.md5, t.size)
                    } catch (e: DriveError) {
                        if (e.stopsSync) throw e
                    }
                }
                if (Placeholders.put(c, m.unit, tmp)) changed = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: DriveError) {
                if (e.stopsSync) throw e
                log("placeholder ${SyncLog.id(m.unit)} not made: ${e.message}")
            } catch (e: Exception) {
                log("placeholder ${SyncLog.id(m.unit)} not made: ${e.javaClass.simpleName}")
            } finally {
                tmp.deleteRecursively()
            }
            // the desk fills in as they come, not one by one
            if (changed && (i % 10 == 9)) { Placeholders.refresh(c); changed = false }
        }
        if (changed || had.isNotEmpty() || Placeholders.list.value.isNotEmpty()) Placeholders.refresh(c)
    }

    private suspend fun act(a: Action, listing: Listing, bases: Map<String, Manifest>, states: Map<String, NoteState>) {
        when (a) {
            is Action.Upload -> {
                val (title, folder) = infoOf(a.id)
                step(title)
                reporter.item(a.id, ItemSync(ItemSync.State.UPLOADING, folder))
                upload(a, listing, bases, title, folder)
                reporter.item(a.id, ItemSync(ItemSync.State.SYNCED, folder))
            }
            is Action.Download -> {
                val (title, folder) = infoOf(a.id)
                step(title)
                val m = listing.manifest(a.id, a.rev.rev) ?: return
                reporter.item(a.id, ItemSync(ItemSync.State.DOWNLOADING, folder, 0f))
                // kept if the app stops halfway: the next sync goes on from the files already here
                val build = local.newBuild(a.id, fresh = false)
                var keep = true
                try {
                    fill(build, a.id, m, states[a.id]) { now, of ->
                        bytes(title, now, of)
                        reporter.item(a.id, ItemSync(ItemSync.State.DOWNLOADING, folder, if (of > 0) now.toFloat() / of else -1f))
                    }
                    keep = false
                    when (local.swapIn(a.id, build, states[a.id]?.files, recordings, compared)) {
                        LocalNotes.Swap.DONE -> {
                            remember(a.id, m)
                            store.saveBase(m)
                            Placeholders.drop(c, a.id)
                            result.downloaded++
                            result.localChanged = true
                            reporter.localChanged()
                            reporter.item(a.id, ItemSync(ItemSync.State.SYNCED, folder))
                        }
                        LocalNotes.Swap.OPEN -> { result.deferred++; reporter.item(a.id, null) }
                        LocalNotes.Swap.CHANGED -> result.again = true
                        LocalNotes.Swap.FAILED -> fail(a, "could not replace the note")
                    }
                } finally {
                    if (!keep) build.deleteRecursively()
                }
                fetchVersions(a.id, m, a.fetchVersions)
            }
            is Action.ConflictCopy -> {
                step("Keeping both versions", inPhase = false)
                val m = listing.manifest(a.id, a.rev.rev) ?: return
                val build = local.newBuild(a.copyId, fresh = true)
                try {
                    fill(build, a.id, m, states[a.id])
                    local.markConflictCopy(build)
                    if (local.addNew(a.copyId, build)) {
                        LibrarySync.copyNoteExtras(c, a.id, a.copyId)
                        result.conflicts++
                        result.localChanged = true
                        log("conflict: ${SyncLog.id(a.id)} kept both, copy ${SyncLog.id(a.copyId)}")
                    }
                } finally {
                    build.deleteRecursively()
                }
            }
            is Action.TrashLocal -> {
                step("Moving to the Trash", inPhase = false)
                val m = listing.manifest(a.id, a.rev.rev) ?: return
                val st = states[a.id] ?: return
                when (local.trashIfUnchanged(a.id, st.files, recordings, compared)) {
                    LocalNotes.Swap.DONE -> {
                        store.saveBase(m)
                        Trash.load(c)
                        result.trashed++
                        result.localChanged = true
                    }
                    LocalNotes.Swap.OPEN -> result.deferred++
                    LocalNotes.Swap.CHANGED -> result.again = true
                    LocalNotes.Swap.FAILED -> fail(a, "could not move to the Trash")
                }
            }
            is Action.Tombstone -> {
                step("Deleting from Google Drive", inPhase = false)
                val m = Manifest(a.id, Manifest.newRev(), listOf(a.parent.rev), System.currentTimeMillis(), deleted = true)
                writeManifest(m)
                for (r in a.supersede) deleteRev(listing, a.id, r)
                store.saveBase(m)
            }
            is Action.Adopt -> {
                val m = listing.manifest(a.id, a.rev.rev) ?: return
                store.saveBase(m)
                fetchVersions(a.id, m, a.fetchVersions)
            }
            is Action.DeleteRevs -> for (r in a.revs) deleteRev(listing, a.id, r)
            is Action.Forget -> store.forgetBase(a.id)
            is Action.Defer -> result.deferred++
        }
    }

    private lateinit var foldersNow: Folders

    private suspend fun writeManifest(m: Manifest) {
        drive.uploadBytes(m.fileName, foldersNow.notes, m.toJson().toString().toByteArray(), "application/json")
        seen[m.fileName] = m
    }

    private suspend fun deleteRev(listing: Listing, unit: String, rev: String) {
        val id = listing.fileIds[Manifest.fileName(unit, rev)] ?: return
        try {
            drive.delete(id)
        } catch (e: DriveError) {
            if (e.stopsSync) throw e
            log("could not delete an old revision of ${SyncLog.id(unit)}: ${e.message}")
        }
    }

    /**
     * Fills [build] with [m]'s files: ones already there from a sync that stopped halfway, local
     * ones and the placeholder's with the same MD5 are kept or linked, the rest downloaded. Files
     * [m] doesn't have leave [build].
     */
    private suspend fun fill(build: File, id: String, m: Manifest, here: NoteState?, onBytes: (Long, Long) -> Unit = { _, _ -> }) {
        val have = HashMap<String, String>()
        for ((rel, sig) in here?.files.orEmpty()) have[sig.md5] = rel
        val wanted = m.files.filterKeys { LocalNotes.synced(it, recordings) }
        val parts = wanted.mapTo(HashSet()) { (rel, e) -> DriveClient.partOf(File(build, rel), e.md5).relativeTo(build).invariantSeparatorsPath }
        build.walkBottomUp().forEach { f ->
            if (f == build) return@forEach
            val rel = f.relativeTo(build).invariantSeparatorsPath
            if (f.isFile && rel !in wanted && rel !in parts) f.delete()
            else if (f.isDirectory && f.listFiles().isNullOrEmpty()) f.delete()
        }
        val fetch = ArrayList<Pair<File, Manifest.Entry>>()
        for ((rel, e) in wanted) {
            coroutineContext.ensureActive()
            val to = File(build, rel)
            to.parentFile?.mkdirs()
            if (to.isFile && to.length() == e.size && Hashing.md5(to) == e.md5) continue
            val mine = have[e.md5]
            if (mine != null && local.reuse(id, mine, e.md5, to)) continue
            val ph = Placeholders.file(c, id, rel)
            if (ph != null && ph.length() == e.size && Hashing.md5(ph) == e.md5) {
                runCatching { ph.copyTo(to, overwrite = true) }
                if (to.isFile && Hashing.md5(to) == e.md5) continue
            }
            fetch += to to e
        }
        val of = fetch.sumOf { it.second.size }
        var got = 0L
        onBytes(0, of)
        for ((to, e) in fetch) {
            val before = got
            drive.download(e.blob, to, e.md5, e.size) { n -> got += n; onBytes(got, of) }
            got = before + e.size
        }
        require(File(build, com.badnotes.ink.data.NoteRepository.META).exists()) { "A note without its meta file" }
    }

    /** Downloaded files' MD5s are known: no need to read them again. */
    private fun remember(id: String, m: Manifest) {
        val dir = local.noteDir(id)
        for ((rel, e) in m.files) {
            val f = File(dir, rel)
            if (f.isFile && f.length() == e.size) store.hashes.put("$id/$rel", f, e.md5)
        }
    }

    private suspend fun fetchVersions(id: String, m: Manifest, names: Set<String>) {
        for (v in names) {
            val files = m.versions[v] ?: continue
            val build = local.versionBuild(id, v)
            try {
                for ((rel, e) in files) drive.download(e.blob, File(build, rel), e.md5, e.size)
                local.finishVersion(id, v, build)
            } catch (e: CancellationException) {
                build.deleteRecursively()
                throw e
            } catch (e: DriveError) {
                build.deleteRecursively()
                if (e.stopsSync) throw e
                log("version of ${SyncLog.id(id)} not fetched: ${e.message}")
            } catch (e: Exception) {
                build.deleteRecursively()
                log("version of ${SyncLog.id(id)} not fetched: ${e.javaClass.simpleName}")
            }
        }
    }

    private suspend fun upload(a: Action.Upload, listing: Listing, bases: Map<String, Manifest>, title: String, folder: String) {
        val parent = a.parent?.let { listing.manifest(a.id, it.rev) }
        if (parent != null && a.fetchVersions.isNotEmpty()) fetchVersions(a.id, parent, a.fetchVersions)
        val snap = local.snapshot(a.id, recordings) ?: return
        try {
            // blobs already in the cloud, by MD5 (only from revisions still there)
            val known = HashMap<String, String>()
            fun learn(m: Manifest?) {
                m ?: return
                for (e in m.files.values) known[e.md5] = e.blob
                for (v in m.versions.values) for (e in v.values) known[e.md5] = e.blob
            }
            learn(parent)
            bases[a.id]?.takeIf { listing.manifest(a.id, it.rev) != null }?.let(::learn)
            val files = LinkedHashMap<String, Manifest.Entry>()
            val of = snap.files.values.filter { known[it.second.md5] == null }.distinctBy { it.second.md5 }.sumOf { it.second.size }
            var sent = 0L
            for ((rel, pair) in snap.files) {
                coroutineContext.ensureActive()
                val (file, sig) = pair
                files[rel] = Manifest.Entry(
                    sig.md5, sig.size,
                    known[sig.md5] ?: blob(a.id, file, sig.md5) { n ->
                        sent += n
                        bytes(title, sent, of)
                        if (of > 0) reporter.item(a.id, ItemSync(ItemSync.State.UPLOADING, folder, sent.toFloat() / of))
                    }.also { known[sig.md5] = it },
                )
            }
            // recordings not synced here stay in the cloud as they were
            if (!recordings && parent != null) for ((rel, e) in parent.files) if (LocalNotes.isRecording(rel) && rel !in files) files[rel] = e
            val cutoff = System.currentTimeMillis() - VERSION_DAYS * 86_400_000L
            val versions = LinkedHashMap<String, Map<String, Manifest.Entry>>()
            parent?.versions?.forEach { (v, m) -> if (SyncPlanner.versionTime(v) >= cutoff) versions[v] = m }
            for (v in local.versions(a.id).sorted()) {
                if (v in versions || SyncPlanner.versionTime(v) < cutoff) continue
                try {
                    val entries = LinkedHashMap<String, Manifest.Entry>()
                    for ((rel, f) in local.versionFiles(a.id, v)) {
                        val md5 = store.hashes.md5("v/${a.id}/$v/$rel", f)
                        entries[rel] = Manifest.Entry(md5, f.length(), known[md5] ?: blob(a.id, f, md5).also { known[md5] = it })
                    }
                    if (entries.isNotEmpty()) versions[v] = entries
                } catch (e: java.io.IOException) {
                    if (e is DriveError && e.kind != DriveError.Kind.CHANGED) throw e
                    if (e is AuthRequired) throw e
                    log("version of ${SyncLog.id(a.id)} skipped (it changed)")
                }
            }
            val m = Manifest(
                a.id, Manifest.newRev(), listOfNotNull(a.parent?.rev), System.currentTimeMillis(), false,
                snap.quick, recordings, files, versions,
            )
            writeManifest(m)
            for (r in a.supersede) deleteRev(listing, a.id, r)
            store.saveBase(m)
            result.uploaded++
        } finally {
            local.dropSnapshot(snap)
        }
    }

    private suspend fun blob(unit: String, file: File, md5: String, onBytes: (Long) -> Unit = {}): String =
        drive.uploadFile("${unit}_$md5", foldersNow.blobs, file, md5, onBytes)

    /** Quick note photos the board shows but this device lacks. */
    private suspend fun fetchPhotos(heads: List<Manifest>) {
        for (rel in LibrarySync.boardPhotos()) {
            val f = File(c.filesDir, rel)
            if (f.exists() || !rel.startsWith(PHOTOS)) continue
            val e = heads.firstNotNullOfOrNull { it.files[rel] } ?: continue
            try {
                drive.download(e.blob, f, e.md5, e.size)
                result.localChanged = true
            } catch (x: DriveError) {
                if (x.stopsSync) throw x
                log("a board photo wasn't fetched: ${x.message}")
            }
        }
    }

    private suspend fun uploadLibrary(f: Folders, listing: Listing, heads: List<Manifest>, base: Manifest?) {
        val now = LibrarySync.snapshot(c)
        val known = HashMap<String, String>()
        for (h in heads) for (e in h.files.values) known[e.md5] = e.blob
        base?.takeIf { listing.manifest(SyncPlanner.LIBRARY, it.rev) != null }?.files?.values?.forEach { known[it.md5] = it.blob }
        val photos = LinkedHashMap<String, Manifest.Entry>()
        for (rel in LibrarySync.boardPhotos().distinct()) {
            if (!rel.startsWith(PHOTOS)) continue
            val file = File(c.filesDir, rel)
            if (!file.isFile) heads.firstNotNullOfOrNull { it.files[rel] }?.let { photos[rel] = it }
            else {
                val md5 = store.hashes.md5("lib/$rel", file)
                photos[rel] = Manifest.Entry(md5, file.length(), known[md5] ?: blob(SyncPlanner.LIBRARY, file, md5).also { known[md5] = it })
            }
        }
        val head = heads.singleOrNull()
        val same = head != null && LibrarySync.canonical(head.library.orEmpty()) == now &&
            head.files.mapValues { it.value.sig } == photos.mapValues { it.value.sig }
        if (same) {
            if (base?.rev != head!!.rev) store.saveBase(head)
            return
        }
        if (head == null && now.values.all { it.isEmpty() } && photos.isEmpty() && base == null) return
        val m = Manifest(
            SyncPlanner.LIBRARY, Manifest.newRev(), heads.map { it.rev }, System.currentTimeMillis(), false,
            files = photos, library = now,
        )
        writeManifest(m)
        for (r in listing.byUnit[SyncPlanner.LIBRARY]?.keys.orEmpty()) deleteRev(listing, SyncPlanner.LIBRARY, r)
        store.saveBase(m)
        log("library sent")
    }

    private fun noteFolders(): List<String> = local.notesRoot.listFiles().orEmpty().mapNotNull { d ->
        runCatching { JSONObject(File(d, com.badnotes.ink.data.NoteRepository.META).readText()).optString("folder") }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    /**
     * Once a day: deletes blobs no revision points at (left by uploads that stopped halfway), if
     * they are older than a few hours (a device may be about to point at a newer one).
     */
    private suspend fun gc(f: Folders, listing: Listing) {
        val now = System.currentTimeMillis()
        if (listing.broken.isNotEmpty() || now - store.getLong("lastGc") < 24 * 3600_000L) return
        val used = listing.byUnit.values.flatMap { it.values }.flatMapTo(HashSet()) { it.blobs() }
        var n = 0
        for (b in drive.list(f.blobs)) {
            if (n >= 300) break
            if (b.id in used || b.created == 0L || now - b.created < 6 * 3600_000L) continue
            runCatching { drive.delete(b.id) }.onSuccess { n++ }
        }
        if (n > 0) log("tidied $n unused files on Drive")
        store.put("lastGc", now)
    }

    companion object {
        /**
         * The app's folder in My Drive for new syncs. Not plain "BadNotes": the old BadNotes (Flutter)
         * app keeps its own, differently made files in a folder of that name, under the same Play
         * listing and Google sign-in, and the two must never mix.
         */
        const val ROOT_NAME = "BadNotes Sync"
        /** The folder this app used while it was called BadNotes Ink: still used where it exists. */
        const val LEGACY_ROOT_NAME = "BadNotes Ink"
        const val VERSION_DAYS = 31L
        const val PHOTOS = "quick_board/"
    }
}
