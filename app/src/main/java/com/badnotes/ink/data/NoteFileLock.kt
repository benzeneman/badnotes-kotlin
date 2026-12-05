package com.badnotes.ink.data

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * One lock per note folder, so cloud sync never reads a note half saved and never swaps a
 * downloaded note in while something writes it. Writers (saving, cover, folder, rename, trash)
 * take the write lock; sync takes the read lock while it snapshots a note. Held only around plain
 * file work: never across a suspension point.
 */
object NoteFileLock {
    private val locks = ConcurrentHashMap<String, ReentrantReadWriteLock>()

    private fun of(id: String): ReentrantReadWriteLock = locks.computeIfAbsent(id) { ReentrantReadWriteLock() }

    fun <T> write(id: String, block: () -> T): T = of(id).write(block)

    fun <T> read(id: String, block: () -> T): T = of(id).read(block)
}
