package com.badnotes.ink.model

import kotlin.math.max
import kotlin.math.min

/** Plain float rectangle in page units. Pure Kotlin so engine code stays unit-testable off-device. */
data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val isEmpty: Boolean get() = right <= left || bottom <= top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun intersects(o: Bounds): Boolean =
        left <= o.right && o.left <= right && top <= o.bottom && o.top <= bottom

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    fun contains(o: Bounds): Boolean = o.left >= left && o.right <= right && o.top >= top && o.bottom <= bottom

    fun union(o: Bounds): Bounds = when {
        isEmpty -> o
        o.isEmpty -> this
        else -> Bounds(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))
    }

    fun inset(d: Float): Bounds = Bounds(left - d, top - d, right + d, bottom + d)

    fun offset(dx: Float, dy: Float): Bounds = Bounds(left + dx, top + dy, right + dx, bottom + dy)

    companion object {
        val EMPTY = Bounds(0f, 0f, 0f, 0f)

        fun ofPoints(x0: Float, y0: Float, x1: Float, y1: Float): Bounds =
            Bounds(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))
    }
}
