package com.badnotes.ink.render

import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import com.badnotes.ink.engine.NoteEditor
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.EditLog
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.Page

/**
 * Plays a note back with its recording (Real-time reveal and Spotlight): every page the
 * recording changed is shown as it was at that moment, strokes writing themselves, erased bit
 * by bit, objects placed, moved and deleted when they were.
 *
 * The page tiles show the page as of a recent moment, the "bake" (see [PageTimeline.bakeTo]);
 * only the tiles under what changed are redrawn. Each frame the scene draws on top, as vectors,
 * just the strokes being written right now (cut to where the pen had got) and the few finished
 * since the bake. The bake moves up to now every second or so for strokes, and right away
 * (a few times a second) when something is erased, moved, placed or deleted: those can't be
 * drawn on top of the tiles. So a frame never draws more than a handful of strokes however full
 * the page is, and the tiles are never re-rendered whole.
 *
 * Main thread ([begin], [frame], [end]); the bakes run on the editor's edit thread.
 */
class PlaybackDriver(
    private val editor: NoteEditor,
    private val scene: SceneRenderer,
) {
    private class PageState(val timeline: PageTimeline) {
        val page: Page get() = timeline.page
        /** Moment the tiles are known to show (ms; MAX = the page as it is, before the first bake landed). */
        var shownB = Long.MAX_VALUE
        /** Moment last asked for. */
        var targetB = Long.MAX_VALUE
        var inFlight = false
        var flightB = 0L
        var lastBakeAt = 0L
        /** Set by the edit thread when the bake is in the page: its version and the area redrawn. */
        @Volatile var flightVersion = -1L
        @Volatile var flightArea = Bounds.EMPTY
        /** The page's content as last baked: written to while playing, it is baked again. */
        var seenInks: List<InkItem>? = null
        var seenObjs: List<com.badnotes.ink.model.PageObject>? = null
    }

    private var ghost = false
    private val pages = ArrayList<PageState>()

    val active: Boolean get() = pages.isNotEmpty()

    /** Starts showing [timelines] (one recording) as of [atMs] into it; [spotlight] fades the rest. */
    fun begin(timelines: List<PageTimeline>, spotlight: Boolean, atMs: Long) {
        end()
        ghost = spotlight
        // Anything made from now on is the user writing while it plays: it shows as it is.
        val madeAfter = com.badnotes.ink.model.NoteDocument.nextId()
        for (tl in timelines) {
            tl.madeAfterZ = madeAfter
            pages += PageState(tl)
        }
        val now = android.os.SystemClock.uptimeMillis()
        for (s in pages) bake(s, atMs, now, first = true)
    }

    /** Shows the pages as they are again. */
    fun end() {
        if (pages.isEmpty()) return
        for (s in pages) {
            val tl = s.timeline
            // Runs after any bake still queued: the area is what that bake left on screen.
            editor.runPlayback(s.page, { null to tl.diffWithPage() })
        }
        pages.clear()
        partials.clear()
        scene.playbackLive = emptyList()
        scene.playbackOver = emptyList()
    }

    /** Asks the edit thread to show [s]'s page as of [b] ms into the recording. */
    private fun bake(s: PageState, b: Long, now: Long, first: Boolean = false) {
        s.inFlight = true
        s.flightB = b
        s.flightVersion = -1L
        s.targetB = b
        s.lastBakeAt = now
        s.seenInks = s.page.inks
        s.seenObjs = s.page.objects
        val tl = s.timeline
        val spotlight = ghost
        editor.runPlayback(
            s.page,
            {
                val (pb, changed) = tl.bakeTo(b, spotlight)
                // First bake: the tiles still show the page as it is now.
                pb to if (first) tl.diffWithPage() else changed
            },
        ) { version, area ->
            s.flightArea = area
            s.flightVersion = version
        }
    }

    private val partials = HashMap<Long, Pair<Int, InkItem>>()
    private val scratch = StrokeInput()

    /**
     * One frame at [t] ms into the recording, pages [first]..[last] on screen: what the scene
     * draws over the tiles, and the bakes due.
     */
    fun frame(t: Long, first: Int, last: Int) {
        if (pages.isEmpty()) return
        val now = android.os.SystemClock.uptimeMillis()
        val cached = scene.tiles.frameTiles()
        val live = ArrayList<Pair<Page, InkItem>>()
        val over = ArrayList<SceneRenderer.PlaybackOver>()
        val used = HashSet<Long>()
        for (s in pages) {
            val page = s.page
            val tl = s.timeline
            if (s.inFlight) {
                val v = s.flightVersion
                // Normally the redrawn tiles are there at once. A tile that has to be rendered
                // again (it was out of date) is waited for, but never for long: a request that
                // never comes back must not stop the playback.
                if (v >= 0) {
                    val area = s.flightArea
                    if (area.isEmpty || now - s.lastBakeAt > MAX_BAKE_WAIT_MS || scene.tiles.isUpToDate(cached, page, area.inset(2f), v)) {
                        s.shownB = s.flightB
                        s.inFlight = false
                    }
                }
            }
            if (page.index < first - 1 || page.index > last + 1) continue
            // Until the first bake shows, the tiles show the page as it is: nothing to add.
            if (s.shownB == Long.MAX_VALUE) continue

            val upToT = tl.countUpTo(t)
            val upToB = tl.countUpTo(s.shownB)
            // Strokes finished since the bake (drawn as vectors until the next bake), unless
            // something after them in that span changed the page otherwise (erase, move...): then
            // the tiles must catch up right away.
            var urgent = false
            val done = ArrayList<InkItem>()
            if (upToT > upToB) {
                val gone = HashSet<Long>()
                for (i in upToB until upToT) {
                    val e = tl.events[i]
                    // What showed over the page: drawn on top, nothing to bake; its end is baked at
                    // once (until then what it ended with stays up, see below).
                    if (e.kind == EditLog.Kind.LIVE) {
                        if (e.added.isEmpty() && e.objAdded.isEmpty()) urgent = true
                        continue
                    }
                    if (e.kind != EditLog.Kind.STROKE) {
                        urgent = true
                        for (it in e.removed) gone += it.id
                    }
                }
                for (i in upToB until upToT) {
                    val e = tl.events[i]
                    if (e.kind == EditLog.Kind.STROKE) for (it in e.added) if (it.id !in gone) done += it
                }
            }
            // Strokes being written at t: finished after t, started at or before it.
            var i = upToT
            while (i < tl.t.size && tl.t[i] <= t + tl.maxStrokeMs) {
                val e = tl.events[i]
                if (e.kind == EditLog.Kind.STROKE && tl.start[i] <= t) {
                    for (it in e.added) partialOf(it, t - tl.start[i])?.let { p -> live += page to p; used += it.id }
                }
                i++
            }
            // After a jump ahead many strokes are due at once: they show with the bake (a moment
            // later) instead of costing a heavy frame as vectors.
            if (done.size <= MAX_LIVE_DONE) for (it in done) live += page to it
            // What showed over the page at t (dragged, previewed, typed...). Once it went, it stays
            // until the tiles show the moment it went: what it became lands with that bake (a
            // drop, a placed shape, erased ink), never a moment with neither.
            var li = tl.liveBefore(upToT)
            if (li >= 0 && tl.events[li].let { it.added.isEmpty() && it.objAdded.isEmpty() } && tl.t[li] > s.shownB) li = tl.liveBefore(li)
            if (li >= 0) {
                val e = tl.events[li]
                if (e.added.isNotEmpty() || e.objAdded.isNotEmpty()) {
                    val inks = if (!e.reveal) e.added else e.added.mapNotNull { item ->
                        partialOf(item, t - tl.start[li])?.also { used += item.id }
                    }
                    over += SceneRenderer.PlaybackOver(page, inks, e.objAdded, e.matrix)
                }
            }
            if (!s.inFlight) {
                when {
                    // Seeked back: the tiles show a later moment than the sound.
                    t + SEEK_SLACK_MS < s.targetB -> bake(s, t, now)
                    urgent && now - s.lastBakeAt >= URGENT_BAKE_MS -> bake(s, t, now)
                    done.isNotEmpty() && (done.size >= BAKE_STROKES || now - s.lastBakeAt >= BAKE_MS) -> bake(s, t, now)
                    // Written on while playing: the new ink goes into the tiles with the moment shown.
                    page.inks !== s.seenInks || page.objects !== s.seenObjs -> bake(s, minOf(t, s.shownB), now)
                }
            }
        }
        // Cut strokes no longer being written are dropped from the cache.
        if (partials.size > used.size) partials.keys.retainAll(used)
        scene.playbackLive = live
        scene.playbackOver = over
    }

    /** [item] as far as it was written [ms] after it was started; null if nothing yet. */
    private fun partialOf(item: InkItem, ms: Long): InkItem? {
        val inputs = item.stroke.inputs
        val n = inputs.size
        if (n == 0) return null
        // Points drawn by then (times only grow along a stroke).
        var lo = 0
        var hi = n
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            inputs.populate(mid, scratch)
            if (scratch.elapsedTimeMillis <= ms) lo = mid + 1 else hi = mid
        }
        val k = lo
        if (k <= 0) return null
        if (k >= n) return item
        partials[item.id]?.let { (count, cut) -> if (count == k) return cut }
        val batch = MutableStrokeInputBatch()
        for (j in 0 until k) {
            inputs.populate(j, scratch)
            batch.add(
                scratch.toolType, scratch.x, scratch.y, scratch.elapsedTimeMillis,
                scratch.strokeUnitLengthCm, scratch.pressure, scratch.tiltRadians, scratch.orientationRadians,
            )
        }
        val cut = InkItem(
            item.id, item.z, item.tool, item.color, item.size, Stroke(item.stroke.brush, batch),
            item.taperStart, taperEnd = false, eraseMask = item.eraseMask, pen = item.pen, time = item.time,
        )
        partials[item.id] = k to cut
        return cut
    }

    companion object {
        /** Bake once this many finished strokes are drawn as vectors... */
        private const val BAKE_STROKES = 6
        /** ...or this long after the last bake. */
        private const val BAKE_MS = 900L
        /** An erase, move or object change is baked at most this often (it can't be drawn on top). */
        private const val URGENT_BAKE_MS = 60L
        /** Longest wait for a bake's tiles before the scene stops drawing its strokes itself. */
        private const val MAX_BAKE_WAIT_MS = 1500L
        /** More finished strokes than this waiting are left to the bake, not drawn as vectors. */
        private const val MAX_LIVE_DONE = 40
        /** A position this far behind the bake is a seek back (not jitter). */
        private const val SEEK_SLACK_MS = 60L
    }
}
