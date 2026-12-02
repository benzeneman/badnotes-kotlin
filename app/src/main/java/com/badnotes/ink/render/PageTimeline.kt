package com.badnotes.ink.render

import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.EditLog
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.PageObject
import com.badnotes.ink.model.PagePlayback
import java.util.Collections
import java.util.IdentityHashMap

/**
 * One page through a recording: its content when the recording began ([startInks],
 * [startObjects]) and the changes made during it ([events], times in ms into the recording).
 * Gives the page as it was at any moment ([bakeTo]).
 *
 * [events] and the time arrays are read from the main thread (what the scene draws live); the
 * content being built is touched only on the editor's edit thread ([bakeTo], [diffWithPage]).
 */
class PageTimeline(
    val page: Page,
    private val startInks: List<InkItem>,
    private val startObjects: List<PageObject>,
    val events: List<EditLog.Event>,
    /** Wall clock (ms) of 0 into the recording. */
    base: Long,
) {
    /** When each event happened (a stroke: was finished), ms into the recording, ascending. */
    val t = LongArray(events.size) { events[it].t - base }
    /** When each event began (a stroke: the pen went down), ms into the recording. */
    val start = LongArray(events.size) { events[it].start - base }
    /** Longest a stroke took to write: strokes still being written at a moment lie this far ahead. */
    val maxStrokeMs: Long = events.indices.filter { events[it].kind == EditLog.Kind.STROKE }.maxOfOrNull { t[it] - start[it] } ?: 0L

    /** For each event: the last LIVE event at or before it (-1: none), what showed over the page. */
    private val liveIndex = IntArray(events.size).also { a ->
        var last = -1
        for (i in events.indices) {
            if (events[i].kind == EditLog.Kind.LIVE) last = i
            a[i] = last
        }
    }

    /** The last LIVE event among the first [count] events; -1: none. */
    fun liveBefore(count: Int): Int = if (count <= 0) -1 else liveIndex[count - 1]

    /** Number of events at or before [ms] (ms into the recording). */
    fun countUpTo(ms: Long): Int {
        var lo = 0
        var hi = t.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (t[mid] <= ms) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /**
     * Strokes and objects with a higher z were made while this playback ran (written during it):
     * they show as they are, over the recording's moment. Set before the first bake.
     */
    @Volatile var madeAfterZ: Long = Long.MAX_VALUE

    /** Ids the recording knows (at its start or in its events): never "made during playback". */
    private val knownIds: Set<Long> by lazy {
        val ids = HashSet<Long>()
        for (it in startInks) ids += it.id
        for (it in startObjects) ids += it.id
        for (e in events) {
            for (it in e.removed) ids += it.id
            for (it in e.added) ids += it.id
            for (it in e.objRemoved) ids += it.id
            for (it in e.objAdded) ids += it.id
        }
        ids
    }

    // ---------------- edit thread ----------------

    /** Made during playback, as last baked (to redraw where they changed). */
    private var extraInks: List<InkItem> = emptyList()
    private var extraObjs: List<PageObject> = emptyList()

    private val inks = LinkedHashMap<Long, InkItem>()
    private val objs = LinkedHashMap<Long, PageObject>()
    /** Events applied to [inks]/[objs]; -1 before the first [bakeTo]. */
    private var applied = -1

    private fun reset() {
        inks.clear()
        objs.clear()
        for (it in startInks) inks[it.id] = it
        for (it in startObjects) objs[it.id] = it
        applied = 0
    }

    private fun apply(e: EditLog.Event) {
        if (e.kind == EditLog.Kind.LIVE) return // over the page, not in it
        for (it in e.removed) inks.remove(it.id)
        for (it in e.objRemoved) objs.remove(it.id)
        for (it in e.added) inks[it.id] = it
        for (it in e.objAdded) objs[it.id] = it
    }

    /**
     * The page as it was [ms] into the recording, and the area that changed since the last call
     * (everything the events in between touched). For [ghost] (Spotlight) the rest of the page
     * as it is now comes along, to be drawn faded.
     */
    fun bakeTo(ms: Long, ghost: Boolean): Pair<PagePlayback, Bounds> {
        val target = countUpTo(ms)
        var area = Bounds.EMPTY
        if (applied < 0 || target < applied) {
            // Back in time: from the start again (cheap, it's all in memory). What changed is
            // what the events between then and the moment shown so far touched.
            val old = applied
            reset()
            if (old > target) for (i in target until old) area = area.union(boundsOf(events[i]))
        }
        while (applied < target) {
            val e = events[applied++]
            apply(e)
            area = area.union(boundsOf(e))
        }
        // What was written while playing: where it changed since the last bake.
        val z = madeAfterZ
        val nowInks = page.inks.filter { it.z > z && it.id !in knownIds }
        val nowObjs = page.objects.filter { it.z > z && it.id !in knownIds }
        area = area.union(changed(extraInks, nowInks) { it.bounds }).union(changed(extraObjs, nowObjs) { it.bounds })
        extraInks = nowInks
        extraObjs = nowObjs
        return build(ghost) to area
    }

    private fun build(ghost: Boolean): PagePlayback {
        val allInks = if (extraInks.isEmpty()) inks.values else inks.values + extraInks
        val allObjs = if (extraObjs.isEmpty()) objs.values else objs.values + extraObjs
        if (!ghost) return PagePlayback(allInks, allObjs)
        val inkSet = identitySet(allInks)
        val objSet = identitySet(allObjs)
        return PagePlayback(
            allInks, allObjs,
            ghostInks = page.inks.filter { it !in inkSet },
            ghostObjects = page.objects.filter { it !in objSet },
        )
    }

    /**
     * Where what [bakeTo] last gave differs from the page as it is now (both ways): what the
     * tiles must redraw when playback starts or ends.
     */
    fun diffWithPage(): Bounds {
        if (applied < 0) return Bounds.EMPTY
        var area = Bounds.EMPTY
        val inkSet = identitySet(inks.values)
        val objSet = identitySet(objs.values)
        val pageInks = page.inks
        val pageObjs = page.objects
        val pageInkSet = identitySet(pageInks)
        val pageObjSet = identitySet(pageObjs)
        for (it in pageInks) if (it !in inkSet) area = area.union(it.bounds)
        for (it in inks.values) if (it !in pageInkSet) area = area.union(it.bounds)
        for (it in pageObjs) if (it !in objSet) area = area.union(it.bounds)
        for (it in objs.values) if (it !in pageObjSet) area = area.union(it.bounds)
        return area
    }

    companion object {
        /** Bounds of what is in one of [a], [b] and not the other (by identity). */
        private fun <T> changed(a: List<T>, b: List<T>, bounds: (T) -> Bounds): Bounds {
            if (a.isEmpty() && b.isEmpty()) return Bounds.EMPTY
            val sa = identitySet(a)
            val sb = identitySet(b)
            var area = Bounds.EMPTY
            for (it in a) if (it !in sb) area = area.union(bounds(it))
            for (it in b) if (it !in sa) area = area.union(bounds(it))
            return area
        }

        private fun <T> identitySet(items: Collection<T>): MutableSet<T> =
            Collections.newSetFromMap(IdentityHashMap<T, Boolean>(items.size * 2)).apply { addAll(items) }

        fun boundsOf(e: EditLog.Event): Bounds {
            if (e.kind == EditLog.Kind.LIVE) return Bounds.EMPTY
            var b = Bounds.EMPTY
            for (it in e.removed) b = b.union(it.bounds)
            for (it in e.added) b = b.union(it.bounds)
            for (it in e.objRemoved) b = b.union(it.bounds)
            for (it in e.objAdded) b = b.union(it.bounds)
            return b
        }

        /** The pages a recording with [log] changed, each with its changes; [base] = its 0. */
        fun fromLog(doc: NoteDocument, log: EditLog, base: Long): List<PageTimeline> =
            log.events.groupBy { it.page }.mapNotNull { (index, events) ->
                val page = doc.pages.getOrNull(index) ?: return@mapNotNull null
                val snap = log.snapshot[index]
                PageTimeline(page, snap?.inks ?: emptyList(), snap?.objects ?: emptyList(), events.sortedBy { it.t }, base)
            }

        /**
         * A recording made before changes were logged: only when each stroke was written is known.
         * Strokes written during it ([from]..[to], wall clock) appear at their time; everything
         * else is there from the start, as it is now.
         */
        fun fromStrokeTimes(doc: NoteDocument, from: Long, to: Long): List<PageTimeline> =
            doc.pages.mapNotNull { page ->
                val (during, rest) = page.inks.partition { it.time != 0L && it.time in from..to }
                if (during.isEmpty()) return@mapNotNull null
                val events = during.map {
                    EditLog.Event(it.time + it.durationMs, it.time, page.index, EditLog.Kind.STROKE, emptyList(), listOf(it), emptyList(), emptyList())
                }.sortedBy { it.t }
                PageTimeline(page, rest, page.objects, events, from)
            }
    }
}
