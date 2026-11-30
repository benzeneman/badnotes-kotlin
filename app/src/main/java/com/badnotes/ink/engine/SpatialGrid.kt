package com.badnotes.ink.engine

import com.badnotes.ink.model.Bounds
import kotlin.math.floor

/**
 * Uniform-grid spatial index. Eraser, lasso and tile rendering ask "what is near this rect?"
 * and only get the few items in the touched cells instead of scanning the whole page.
 * Not thread-safe: the owning [com.badnotes.ink.model.Page] guards it with its lock.
 */
class SpatialGrid<T : Any>(
    private val cellSize: Float,
    private val boundsOf: (T) -> Bounds,
) {
    // Sets, not lists: on dense pages a cell holds hundreds of strokes and removal must be O(1).
    private val cells = HashMap<Long, MutableSet<T>>()

    fun insert(item: T) = forEachCell(boundsOf(item)) { key ->
        cells.getOrPut(key) { LinkedHashSet(8) }.add(item)
    }

    fun remove(item: T) = forEachCell(boundsOf(item)) { key ->
        val list = cells[key] ?: return@forEachCell
        list.remove(item)
        if (list.isEmpty()) cells.remove(key)
    }

    fun query(area: Bounds): List<T> {
        if (area.isEmpty && area.width < 0f) return emptyList()
        val out = LinkedHashSet<T>()
        forEachCell(area) { key -> cells[key]?.let(out::addAll) }
        return out.filter { boundsOf(it).intersects(area) }
    }

    fun clear() = cells.clear()

    private inline fun forEachCell(b: Bounds, block: (Long) -> Unit) {
        val x0 = floor(b.left / cellSize).toInt()
        val x1 = floor(b.right / cellSize).toInt()
        val y0 = floor(b.top / cellSize).toInt()
        val y1 = floor(b.bottom / cellSize).toInt()
        for (cx in x0..x1) for (cy in y0..y1) block(key(cx, cy))
    }

    private fun key(cx: Int, cy: Int): Long = (cx.toLong() shl 32) or (cy.toLong() and 0xffffffffL)
}
