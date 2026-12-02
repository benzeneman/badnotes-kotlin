package com.badnotes.ink.model

/**
 * Everything that changed in a note while a recording ran, in order and with the time it
 * happened, so playback can show each page as it was at any moment: strokes written, erased
 * bit by bit, objects (images, text, sticky notes, stickers) placed, moved, resized, edited or
 * deleted, undo and redo.
 *
 * [snapshot] is every page's content when the recording began; [events] change it. Each event
 * replaces items like an undo step does ([Page.update] / [Page.updateObjects]): what it removes
 * goes, what it adds comes. Items are the very (immutable) instances the page held, so replaying
 * the events from the snapshot gives the page exactly as it was.
 *
 * Written from the edit thread and (pen strokes) the render thread: [add] is synchronized.
 */
class EditLog(
    /** Wall clock (ms) when logging began. */
    val startedAt: Long,
    /** Page index → (strokes, objects) when logging began. */
    val snapshot: Map<Int, PageContent>,
) {
    class PageContent(val inks: List<InkItem>, val objects: List<PageObject>)

    enum class Kind {
        /** One pen stroke: it is written from [Event.start] to [Event.t] (finished). */
        STROKE,
        /** A precise or stroke eraser movement (consecutive ones are merged, see [add]). */
        ERASE,
        /** Anything else: objects, moves, deletes, undo/redo, clear page... */
        OTHER,
        /**
         * Not a change of the page: what showed over it at that moment and wasn't in it (yet), until
         * the next LIVE event of the page. A selection being dragged, turned or resized (its
         * [Event.added] / [Event.objAdded] drawn through [Event.matrix]), a shape being drawn or
         * held, a straight line or tape following the pen, a scribble before it erased, text
         * being typed. Empty: nothing over the page any more.
         */
        LIVE,
    }

    /**
     * One change of page [page] at wall clock [t] (for a stroke: when it was finished; [start]
     * is when the pen went down, else the same as [t]).
     */
    class Event(
        val t: Long,
        val start: Long,
        val page: Int,
        val kind: Kind,
        val removed: List<InkItem>,
        val added: List<InkItem>,
        val objRemoved: List<PageObject>,
        val objAdded: List<PageObject>,
        /** LIVE: page → where it showed (affine a, b, c, d, tx, ty); null: as they are. */
        val matrix: FloatArray? = null,
        /** LIVE: the strokes were written from [start] on, point by point (by their input times). */
        val reveal: Boolean = false,
    ) {
        val isEmpty: Boolean get() = removed.isEmpty() && added.isEmpty() && objRemoved.isEmpty() && objAdded.isEmpty()
    }

    private val list = ArrayList<Event>()

    /** Events so far, in time order. */
    val events: List<Event>
        get() = synchronized(list) { list.sortedBy { it.t } }

    fun add(
        page: Int, kind: Kind,
        removed: List<InkItem> = emptyList(), added: List<InkItem> = emptyList(),
        objRemoved: List<PageObject> = emptyList(), objAdded: List<PageObject> = emptyList(),
        t: Long = System.currentTimeMillis(), start: Long = t,
    ) {
        val e = Event(t, start, page, kind, removed, added, objRemoved, objAdded)
        if (e.isEmpty) return
        synchronized(list) {
            val last = list.lastOrNull()
            // The eraser changes the page on every move. Moves less than [MERGE_MS] apart are
            // one event: plenty for a smooth replay, and the log stays small.
            // Measured from the first move merged (not the last): a whole gesture's moves are less
            // than [MERGE_MS] apart, and must not all become one event (an erase in one blink).
            if (kind == Kind.ERASE && last != null && last.kind == Kind.ERASE && last.page == page && t - last.start < MERGE_MS) {
                list[list.size - 1] = merge(last, e)
            } else {
                list += e
            }
        }
    }

    /**
     * What shows over page [page] right now and isn't in it (see [Kind.LIVE]); nothing in [inks]
     * and [objects]: nothing any more. [reveal]: [inks] were written from [start] on.
     */
    fun live(
        page: Int, inks: List<InkItem>, objects: List<PageObject>, matrix: FloatArray? = null,
        t: Long = System.currentTimeMillis(), start: Long = t, reveal: Boolean = false,
    ) {
        val e = Event(if (reveal) start else t, start, page, Kind.LIVE, emptyList(), inks, emptyList(), objects, matrix, reveal)
        synchronized(list) { list += e }
    }

    /** An event read back from a file, as it was (no merging). */
    fun addLoaded(e: Event) {
        synchronized(list) { list += e }
    }

    companion object {
        const val MERGE_MS = 40L

        /** [a] then [b] as one event: what [b] removes of [a]'s additions never shows. */
        fun merge(a: Event, b: Event): Event {
            val bRemoved = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<InkItem, Boolean>()).apply { addAll(b.removed) }
            val aAdded = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<InkItem, Boolean>()).apply { addAll(a.added) }
            return Event(
                b.t, a.start, a.page, a.kind,
                removed = a.removed + b.removed.filter { it !in aAdded },
                added = a.added.filter { it !in bRemoved } + b.added,
                // Shapes rubbed out bit by bit: a version [a] put and [b] replaced never shows.
                objRemoved = a.objRemoved + b.objRemoved.filter { o -> a.objAdded.none { it === o } },
                objAdded = a.objAdded.filter { o -> b.objRemoved.none { it === o } } + b.objAdded,
            )
        }

        /** Takes the snapshot (edit thread: no edit can run in between). */
        fun begin(doc: NoteDocument, startedAt: Long = System.currentTimeMillis()): EditLog =
            EditLog(startedAt, doc.pages.associate { it.index to PageContent(it.inks, it.objects) })
    }
}
