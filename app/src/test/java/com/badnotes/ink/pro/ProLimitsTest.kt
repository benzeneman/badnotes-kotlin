package com.badnotes.ink.pro

import com.badnotes.ink.pro.LimitMath.Counted
import com.badnotes.ink.pro.NoteKind.NOTEBOOK
import com.badnotes.ink.pro.NoteKind.PDF
import com.badnotes.ink.pro.NoteKind.WHITEBOARD
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProLimitsTest {
    private fun local(vararg k: NoteKind) = k.mapIndexed { i, kind -> Counted("l$i", kind) }
    private fun trash(vararg k: NoteKind) = k.map { Counted(null, it) }

    @Test fun kinds() {
        assertEquals(NOTEBOOK, NoteKind.of(board = false, pdf = false))
        assertEquals(PDF, NoteKind.of(board = false, pdf = true))
        assertEquals(WHITEBOARD, NoteKind.of(board = true, pdf = false))
        assertEquals(WHITEBOARD, NoteKind.of(board = true, pdf = true))
    }

    @Test fun desk_folders_trash_and_placeholders_all_count() {
        // desk and folder notes are both "local"; the Trash and downloading notes count too
        val n = LimitMath.count(
            local = local(NOTEBOOK, PDF),
            trash = trash(NOTEBOOK, WHITEBOARD),
            placeholders = listOf(Counted("r1", NOTEBOOK), Counted("r2", PDF)),
        )
        assertEquals(NoteCounts(notebooks = 3, whiteboards = 1, pdfs = 2), n)
    }

    @Test fun a_placeholder_already_here_counts_once() {
        val n = LimitMath.count(
            local = listOf(Counted("same", NOTEBOOK)),
            trash = emptyList(),
            placeholders = listOf(Counted("same", NOTEBOOK), Counted("r", NOTEBOOK), Counted("r", NOTEBOOK)),
        )
        assertEquals(2, n.notebooks)
    }

    @Test fun trashed_notebooks_still_count_toward_the_limit() {
        val full = LimitMath.count(local(NOTEBOOK), trash(NOTEBOOK, NOTEBOOK), emptyList())
        assertEquals(ProLimits.NOTEBOOKS, full.notebooks)
        assertEquals(ProFeature.NOTEBOOKS, LimitMath.blocked(full, listOf(NOTEBOOK)))
    }

    @Test fun notebook_limit() {
        val below = NoteCounts(notebooks = ProLimits.NOTEBOOKS - 1)
        assertNull(LimitMath.blocked(below, listOf(NOTEBOOK)))
        val at = NoteCounts(notebooks = ProLimits.NOTEBOOKS)
        assertEquals(ProFeature.NOTEBOOKS, LimitMath.blocked(at, listOf(NOTEBOOK)))
        // other kinds have their own limits
        assertNull(LimitMath.blocked(at, listOf(PDF)))
        assertNull(LimitMath.blocked(at, listOf(WHITEBOARD)))
    }

    @Test fun whiteboard_and_pdf_limits() {
        assertNull(LimitMath.blocked(NoteCounts(), listOf(WHITEBOARD)))
        assertEquals(ProFeature.WHITEBOARDS, LimitMath.blocked(NoteCounts(whiteboards = ProLimits.WHITEBOARDS), listOf(WHITEBOARD)))
        assertNull(LimitMath.blocked(NoteCounts(pdfs = ProLimits.PDFS - 1), listOf(PDF)))
        assertEquals(ProFeature.PDFS, LimitMath.blocked(NoteCounts(pdfs = ProLimits.PDFS), listOf(PDF)))
    }

    @Test fun several_at_once() {
        // a backup with two notebooks fits one free slot? no
        val one = NoteCounts(notebooks = ProLimits.NOTEBOOKS - 1)
        assertEquals(ProFeature.NOTEBOOKS, LimitMath.blocked(one, listOf(NOTEBOOK, NOTEBOOK)))
        assertNull(LimitMath.blocked(one, listOf(NOTEBOOK)))
        // nothing added: never blocked, even far over the limits (a refund keeps what's there)
        assertNull(LimitMath.blocked(NoteCounts(99, 99, 99), emptyList()))
    }

    @Test fun pdf_size() {
        assertTrue(LimitMath.pdfFits(ProLimits.PDF_BYTES, ProLimits.PDF_PAGES))
        assertFalse(LimitMath.pdfFits(ProLimits.PDF_BYTES + 1, null))
        assertFalse(LimitMath.pdfFits(null, ProLimits.PDF_PAGES + 1))
        assertTrue(LimitMath.pdfFits(null, null))
    }

    @Test fun same_limits_as_the_old_app() {
        assertEquals(3, ProLimits.NOTEBOOKS)
        assertEquals(1, ProLimits.WHITEBOARDS)
        assertEquals(5, ProLimits.PDFS)
        assertEquals(30, ProLimits.PDF_PAGES)
        assertEquals(10L * 1024 * 1024, ProLimits.PDF_BYTES)
        assertEquals(5, ProLimits.COLORS)
        assertEquals(4, ProLimits.FREE_COVERS)
    }
}
