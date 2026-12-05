package com.badnotes.ink.pro

/**
 * What BadNotes Pro unlocks, and how far the free version goes (the old app's `pro_limits.dart`).
 * Every limit lives here, so changing one is a one-line edit.
 */
object ProLimits {
    /**
     * Notebooks (not whiteboards, not notes made from a PDF). They count wherever they are: on the
     * desk, in folders, in the Trash, and notes still downloading from cloud sync. Folders don't count.
     */
    const val NOTEBOOKS = 3

    /** Whiteboards. */
    const val WHITEBOARDS = 1

    /** Notes made from a PDF (imported or scanned). */
    const val PDFS = 5

    /** The biggest PDF the free version brings in: both must hold. */
    const val PDF_PAGES = 30
    const val PDF_BYTES = 10L * 1024 * 1024

    /** Own colours in each tool's colour row and in the colour panel. */
    const val COLORS = 5

    /** The covers free notebooks can have: the first this many plain colours. */
    const val FREE_COVERS = 4
}

/** What the paywall says was reached, and what [Pro.require] checks. */
enum class ProFeature(val reason: String) {
    NOTEBOOKS("You've used your ${ProLimits.NOTEBOOKS} free notebooks"),
    WHITEBOARDS("You've used your free whiteboard"),
    PDFS("You've used your ${ProLimits.PDFS} free PDFs"),
    BIG_PDF("Free PDFs can have up to ${ProLimits.PDF_PAGES} pages and ${ProLimits.PDF_BYTES / (1024 * 1024)} MB"),
    COLORS("You've used your ${ProLimits.COLORS} free colours"),
    COVERS("This cover is part of BadNotes Pro"),
    VERSIONS("Version history is part of BadNotes Pro"),
    NOTE_LOCK("Locking notes is part of BadNotes Pro"),
    TEMPLATES("Saving your own templates is part of BadNotes Pro"),
    CUSTOM_TAPE("Your own tape patterns are part of BadNotes Pro"),
    PLAYBACK("Real-time reveal and Spotlight are part of BadNotes Pro"),
    FONTS("Your own fonts are part of BadNotes Pro"),
    UPGRADE("Get everything in BadNotes"),
}

/** The three kinds of note the free limits count. */
enum class NoteKind {
    NOTEBOOK, WHITEBOARD, PDF;

    /** The paywall reason when this kind is full. */
    val feature: ProFeature
        get() = when (this) {
            NOTEBOOK -> ProFeature.NOTEBOOKS
            WHITEBOARD -> ProFeature.WHITEBOARDS
            PDF -> ProFeature.PDFS
        }

    val limit: Int
        get() = when (this) {
            NOTEBOOK -> ProLimits.NOTEBOOKS
            WHITEBOARD -> ProLimits.WHITEBOARDS
            PDF -> ProLimits.PDFS
        }

    companion object {
        /** A whiteboard is a board even if it holds a PDF; a PDF note otherwise; else a notebook. */
        fun of(board: Boolean, pdf: Boolean): NoteKind = when {
            board -> WHITEBOARD
            pdf -> PDF
            else -> NOTEBOOK
        }
    }
}

/** How many notes of each kind the account has (see [LimitMath.count]). */
data class NoteCounts(val notebooks: Int = 0, val whiteboards: Int = 0, val pdfs: Int = 0) {
    operator fun get(kind: NoteKind): Int = when (kind) {
        NoteKind.NOTEBOOK -> notebooks
        NoteKind.WHITEBOARD -> whiteboards
        NoteKind.PDF -> pdfs
    }

    operator fun plus(kind: NoteKind): NoteCounts = when (kind) {
        NoteKind.NOTEBOOK -> copy(notebooks = notebooks + 1)
        NoteKind.WHITEBOARD -> copy(whiteboards = whiteboards + 1)
        NoteKind.PDF -> copy(pdfs = pdfs + 1)
    }
}

/** The free limits' arithmetic, kept pure for tests. */
object LimitMath {
    /** A note as counted: its id (null for one in the Trash, which is always its own) and kind. */
    data class Counted(val id: String?, val kind: NoteKind)

    /**
     * Counts every note of the account: the ones here ([local], desk and folders alike), the ones
     * in the Trash ([trash]) and the ones cloud sync is still downloading ([placeholders]). A
     * placeholder whose note is already here is the same note and isn't counted twice.
     */
    fun count(local: List<Counted>, trash: List<Counted>, placeholders: List<Counted>): NoteCounts {
        val here = local.mapNotNullTo(HashSet()) { it.id }
        var n = NoteCounts()
        for (x in local) n += x.kind
        for (x in trash) n += x.kind
        val seen = HashSet<String>()
        for (x in placeholders) {
            val id = x.id
            if (id != null && (id in here || !seen.add(id))) continue
            n += x.kind
        }
        return n
    }

    /** The limit that adding [adding] to [counts] would pass, or null when they all fit. */
    fun blocked(counts: NoteCounts, adding: List<NoteKind>): ProFeature? {
        var n = counts
        for (k in adding) n += k
        // the same order as the old app: whiteboards, then PDFs, then notebooks
        for (k in listOf(NoteKind.WHITEBOARD, NoteKind.PDF, NoteKind.NOTEBOOK)) {
            if (adding.contains(k) && n[k] > k.limit) return k.feature
        }
        return null
    }

    /** Whether a PDF of [bytes] and [pages] (null: not known yet) fits the free version. */
    fun pdfFits(bytes: Long?, pages: Int?): Boolean =
        (bytes == null || bytes <= ProLimits.PDF_BYTES) && (pages == null || pages <= ProLimits.PDF_PAGES)
}
