package com.badnotes.ink.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File

/**
 * Pictures used as page templates (an image or a PDF page), decoded once at a size good for
 * any zoom a tile needs and kept. Tile workers call [get]; a picture shared by many pages
 * (one template on every page) is decoded once.
 */
object PaperImages {
    private const val MAX_SIDE = 2400

    private val cache = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    /** Files that failed to decode, so they aren't tried on every tile. */
    private val missing = java.util.Collections.synchronizedSet(HashSet<String>())

    fun get(path: String): Bitmap? {
        cache.get(path)?.let { return it }
        if (path in missing) return null
        synchronized(this) {
            cache.get(path)?.let { return it }
            val bmp = decode(File(path))
            if (bmp == null) missing += path else cache.put(path, bmp)
            return bmp
        }
    }

    fun decode(file: File, maxSide: Int = MAX_SIDE): Bitmap? = runCatching {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()
}
