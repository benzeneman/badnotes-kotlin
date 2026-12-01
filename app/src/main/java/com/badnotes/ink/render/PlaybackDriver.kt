package com.badnotes.ink.render

import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import com.badnotes.ink.engine.NoteEditor
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.PagePlayback

/**
 * Plays the ink of a recording back with its sound (Real-time reveal and Spotlight).
 *
 * The page tiles leave out (or fade, Spotlight) the strokes the sound hasn't "baked" yet
 * ([PagePlayback.bakedMs]). Each frame the scene draws on top, as vectors, only what changed
 * since: the strokes being written right now (cut to where the pen had got) and the few finished
 * since the last bake. Every second or so (or once several strokes are waiting) the bake moves up
 * to now, and only the tiles under those strokes are redrawn. So a frame never draws more than a
 * handful of strokes however full the page is, and the tiles are never re-rendered whole.
 *
 * Main thread ([begin], [frame], [end]); the bake runs on the editor's edit thread.
 */
class PlaybackDriver(
    private val doc: NoteDocument,
    private val editor: NoteEditor,
    private val scene: SceneRenderer,
) {
    private class PageState(val page: Page) {
        /** Bake the tiles are known to show (ms; MAX = whole page, before the first bake landed). */
        var shownB = Long.MAX_VALUE
        /** Bake last asked for. */
        var targetB = Long.MAX_VALUE
        var inFlight = false
        var flightB = 0L
        var flightArea = Bounds.EMPTY
        /** Page version the tiles show the bake at; -1 until the edit thread did it. */
        @Volatile var flightVersion = -1L
        var lastBakeAt = 0L
    }

    private var recStart = 0L
    private var recEnd = 0L
    private var ghost = false
    private val pages = ArrayList<PageState>()

    val active: Boolean get() = pages.isNotEmpty()

    /** Starts showing the recording ([recStart]..[recEnd], wall clock) from [atMs] into it. */
    fun begin(recStart: Long, recEnd: Long, spotlight: Boolean, atMs: Long) {
        end()
        this.recStart = recStart
        this.recEnd = recEnd
        ghost = spotlight
        for (page in doc.pages) {
            if (page.inks.none { it.time != 0L && it.time in recStart..recEnd }) continue
            pages += PageState(page)
        }
        val now = android.os.SystemClock.uptimeMillis()
        for (s in pages) bake(s, atMs, now, firstTime = true)
    }

    /** Shows the whole ink again. */
    fun end() {
        if (pages.isEmpty()) return
        for (s in pages) {
            // Everything the recording touched: a bake still queued (a seek back) may hide more
            // than the page shows right now, and all of it must come back.
            var area = Bounds.EMPTY
            for (it in s.page.inks) if (it.time != 0L && it.time in recStart..recEnd) area = area.union(it.bounds)
            editor.setPlayback(s.page, null, area)
        }
        pages.clear()
        partials.clear()
        scene.playbackLive = emptyList()
    }

    private fun playbackAt(bakedMs: Long) = PagePlayback(recStart, recEnd, bakedMs, ghost)

    /**
     * Asks the edit thread to bake [s] up to [b] ms: the tiles under the strokes whose state
     * changes are redrawn (finished strokes go in, or a seek back takes them out again).
     */
    private fun bake(s: PageState, b: Long, now: Long, firstTime: Boolean = false) {
        val next = playbackAt(b)
        var area = Bounds.EMPTY
        if (firstTime) {
            for (it in s.page.inks) if (next.hides(it)) area = area.union(it.bounds)
        } else {
            val old = playbackAt(s.targetB)
            for (it in s.page.inks) if (old.hides(it) != next.hides(it)) area = area.union(it.bounds)
        }
        s.inFlight = true
        s.flightB = b
        s.flightArea = area
        s.flightVersion = -1L
        s.targetB = b
        s.lastBakeAt = now
        editor.setPlayback(s.page, next, area) { v -> s.flightVersion = v }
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
        val used = HashSet<Long>()
        for (s in pages) {
            val page = s.page
            if (s.inFlight) {
                val v = s.flightVersion
                // Normally the redrawn tiles are there at once. A tile that has to be rendered
                // again (it was out of date) is waited for, but never for long: a request that
                // never comes back must not stop the playback.
                if (v >= 0 && (now - s.lastBakeAt > MAX_BAKE_WAIT_MS || scene.tiles.isUpToDate(cached, page, s.flightArea.inset(2f), v))) {
                    s.shownB = s.flightB
                    s.inFlight = false
                }
            }
            if (page.index < first - 1 || page.index > last + 1) continue
            val done = ArrayList<InkItem>()
            for (it in page.inks) {
                if (it.time == 0L || it.time < recStart || it.time > recEnd) continue
                val start = it.time - recStart
                val end = start + it.durationMs
                if (start <= t && t < end) {
                    partialOf(it, t - start)?.let { p -> live += page to p; used += it.id }
                } else if (end <= t && end > s.shownB) {
                    done += it
                }
            }
            // After a jump ahead many strokes are due at once: they show when the bake lands
            // (a moment later) instead of costing a heavy frame as vectors.
            if (done.size <= MAX_LIVE_DONE) for (it in done) live += page to it
            if (!s.inFlight) {
                when {
                    // Seeked back: strokes the tiles show are ahead of the sound again.
                    t + SEEK_SLACK_MS < s.targetB -> bake(s, t, now)
                    done.isNotEmpty() && (done.size >= BAKE_STROKES || now - s.lastBakeAt >= BAKE_MS) -> bake(s, t, now)
                }
            }
        }
        // Cut strokes no longer being written are dropped from the cache.
        if (partials.size > used.size) partials.keys.retainAll(used)
        scene.playbackLive = live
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
        for (i in 0 until k) {
            inputs.populate(i, scratch)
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
        /** More finished strokes than this waiting are left to the bake, not drawn as vectors. */
        private const val MAX_LIVE_DONE = 40
        /** Longest wait for a bake's tiles before the scene stops drawing its strokes itself. */
        private const val MAX_BAKE_WAIT_MS = 1500L
        /** A position this far behind the bake is a seek back (not jitter). */
        private const val SEEK_SLACK_MS = 60L
    }
}
