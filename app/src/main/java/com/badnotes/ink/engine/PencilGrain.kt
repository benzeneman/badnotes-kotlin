package com.badnotes.ink.engine

import android.graphics.Bitmap
import androidx.ink.brush.TextureBitmapStore

/**
 * The paper tooth the graphite pencil catches on: a small seamless texture made in code (no
 * image file). The pencil brush tiles it in page coordinates, so the grain belongs to the
 * paper, not the stroke: strokes over each other catch on the same bumps, like real graphite.
 *
 * Every stroke renderer gets this store; strokes without a texture never ask for it.
 */
object PencilGrain : TextureBitmapStore {
    const val ID = "bn-grain"

    /** Texels per side; the brush stretches one tile over [TILE_UNITS] page units. */
    private const val SIZE = 128
    const val TILE_UNITS = 48f

    private val bitmap: Bitmap by lazy { make() }

    /** Every texture a stroke can ask for: the pencil grain and the tape patterns. */
    override fun get(clientTextureId: String): Bitmap? =
        if (clientTextureId == ID) bitmap else TapePatterns.get(clientTextureId)

    /** 0..1 for one texel; wraps at [SIZE] so the tile repeats without a seam. */
    private fun hash(x: Int, y: Int, salt: Int): Float {
        var h = (Math.floorMod(x, SIZE) * 73856093) xor (Math.floorMod(y, SIZE) * 19349663) xor (salt * 83492791)
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h ushr 8).toFloat() / (1 shl 24)
    }

    private fun make(): Bitmap {
        val px = IntArray(SIZE * SIZE)
        for (y in 0 until SIZE) for (x in 0 until SIZE) {
            // Single grains plus larger patches: real paper isn't evenly rough.
            val coarse = hash(Math.floorDiv(x, 8), Math.floorDiv(y, 8), 1)
            val tooth = 0.72f * hash(x, y, 0) + 0.28f * coarse
            val t = ((tooth - 0.2f) / 0.6f).coerceIn(0f, 1f)
            val smooth = t * t * (3f - 2f * t)
            // Never fully empty: the gaps are lighter graphite, not holes.
            val a = (0.3f + 0.7f * smooth) * 255f
            px[y * SIZE + x] = (a.toInt() shl 24) or 0x00FFFFFF
        }
        return Bitmap.createBitmap(px, SIZE, SIZE, Bitmap.Config.ARGB_8888)
    }
}
