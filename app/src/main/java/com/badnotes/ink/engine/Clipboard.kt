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

    fun put(items: List<InkItem>, objects: List<PageObject>, bounds: Bounds, noteDir: File) {
        this.items = items
        this.objects = objects
        this.bounds = bounds
        this.noteDir = noteDir
    }
}
