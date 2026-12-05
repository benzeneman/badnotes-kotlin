package com.badnotes.ink.engine

import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.PageObject
import java.io.File

/**
 * The app's own clipboard for lasso Cut/Copy/Paste: strokes and objects in page units, kept in
 * memory while the app runs, so they can be pasted on another page or in another note.
 * [noteDir] is where the copied images' files are, to copy them into another note on paste.
 */
object Clipboard {
    @Volatile var items: List<InkItem> = emptyList()
        private set
    @Volatile var objects: List<PageObject> = emptyList()
        private set
    @Volatile var bounds: Bounds = Bounds.EMPTY
        private set
    @Volatile var noteDir: File? = null
        private set

    val isEmpty: Boolean get() = items.isEmpty() && objects.isEmpty()

    /**
     * What the "copied, Paste" pill says (BadNotes' NoteClipboard.offered): set by a copy,
     * cleared by a paste or the pill's ×, in whichever note is open. Null: no pill.
     */
    val offer = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** "3 strokes and 1 picture copied" for [items] strokes and [objects] (shapes count as strokes). */
    fun summary(items: Int, shapes: Int, objects: Int): String {
        val strokes = items + shapes
        val pictures = objects - shapes
        val parts = buildList {
            if (strokes > 0) add("$strokes stroke${if (strokes == 1) "" else "s"}")
            if (pictures > 0) add("$pictures picture${if (pictures == 1) "" else "s"}")
        }
        return parts.joinToString(" and ") + " copied"
    }

    fun put(items: List<InkItem>, objects: List<PageObject>, bounds: Bounds, noteDir: File) {
        this.items = items
        this.objects = objects
        this.bounds = bounds
        this.noteDir = noteDir
    }
}
