package com.badnotes.ink.model

/**
 * Per-pen settings from the pen settings panel. Every value is 0..1 on its slider.
 *
 * The defaults reproduce the pens exactly as they were before settings existed ([PenParams]
 * maps each default to the old constant itself, not to an arithmetic near it). A stroke keeps
 * the settings it was drawn with (saved in the ink file), so changing a slider never changes
 * ink already on the page.
 *
 * [stabilization] and [curve] act on the pen's input (where the points go, how pressure is
 * read) and so are baked into a stroke's points; the others shape the brush.
 */
data class PenSettings(
    /** Fountain: stroke ends from blunt (no taper) to sharp. */
    val sharpness: Float = 0.5f,
    /** Fountain, brush, pencil: how much pressure changes the line (0 = not at all). */
    val pressure: Float = 1f,
    /** Fountain: nib from round to flat (calligraphic thick/thin). */
    val flatness: Float = FLATNESS_DEFAULT,
    /** Fountain: how much fast strokes thin out. */
    val speedThin: Float = 0.5f,
    /** Brush: how long the pointed start and end are. */
    val taper: Float = 0.5f,
    /** Pencil: graphite from light to dark. */
    val shade: Float = 0.5f,
    /** Highlighter: chisel tip instead of round. */
    val chisel: Boolean = false,
    /** Pressure curve: soft (a light touch already counts) to firm (needs a press). */
    val curve: Float = 0.5f,
    /** Smooths hand shake (0 = off). */
    val stabilization: Float = 0f,
    /** Pencil look: 0 = the original pencil, 1 = graphite with paper grain. */
    val pencilStyle: Int = 1,
    /** Tape: 0 solid, else a pattern ([com.badnotes.ink.engine.TapePatterns]). */
    val tapePattern: Int = 0,
    /** Pens: solid, dashed or dotted ([InkLine]). */
    val inkLine: Int = 0,
    /** Highlighter: how strong its colour is (0.1..1). */
    val opacity: Float = 1f,
) {
    fun toFloats(): FloatArray = floatArrayOf(
        sharpness, pressure, flatness, speedThin, taper, shade,
        if (chisel) 1f else 0f, curve, stabilization, pencilStyle.toFloat(), tapePattern.toFloat(),
        inkLine.toFloat(), opacity,
    )

    companion object {
        const val FLATNESS_DEFAULT = 0.7f

        /** Strokes saved before pen settings existed: the original pens, original pencil. */
        val LEGACY = PenSettings(pencilStyle = 0)

        /** Reads [toFloats]; missing values (written by an older version) keep their default. */
        fun fromFloats(f: FloatArray): PenSettings {
            fun at(i: Int, d: Float) = if (i < f.size) f[i] else d
            val d = PenSettings()
            return PenSettings(
                at(0, d.sharpness), at(1, d.pressure), at(2, d.flatness), at(3, d.speedThin),
                at(4, d.taper), at(5, d.shade), at(6, 0f) > 0.5f, at(7, d.curve), at(8, d.stabilization),
                at(9, d.pencilStyle.toFloat()).toInt(), at(10, 0f).toInt(),
                at(11, 0f).toInt(), at(12, 1f),
            )
        }
    }
}

/**
 * Slider values → brush numbers. Pure so a unit test can check that every default gives the
 * pens' original constant exactly.
 */
object PenParams {
    /**
     * Piecewise-linear: [lo] at 0, exactly [mid] at the default [t0], [hi] at 1. Returning [mid]
     * itself at the default (not a computed value) keeps default pens bit-for-bit unchanged.
     */
    fun pw(t: Float, t0: Float, lo: Float, mid: Float, hi: Float): Float = when {
        t == t0 -> mid
        t < t0 -> lo + (mid - lo) * (t / t0)
        else -> mid + (hi - mid) * ((t - t0) / (1f - t0))
    }

    private fun off(t: Float) = t <= 0.001f

    // ---- fountain ----

    fun fountainScaleY(p: PenSettings) = pw(p.flatness, PenSettings.FLATNESS_DEFAULT, 1f, 0.42f, 0.2f)

    /** Pressure → size multiplier range, or null for no pressure response. */
    fun fountainPressure(p: PenSettings): FloatArray? =
        if (off(p.pressure)) null else floatArrayOf(pw(p.pressure, 1f, 1f, 0.45f, 0.45f), pw(p.pressure, 1f, 1f, 1.45f, 1.45f))

    /** Speed → size multiplier (slow, fast), or null. */
    fun fountainSpeed(p: PenSettings): FloatArray? =
        if (off(p.speedThin)) null else floatArrayOf(pw(p.speedThin, 0.5f, 1f, 1.12f, 1.2f), pw(p.speedThin, 0.5f, 1f, 0.72f, 0.4f))

    /** End taper (length in brush widths, thinnest multiplier), or null for a blunt end. */
    fun fountainTaper(p: PenSettings): FloatArray? =
        if (off(p.sharpness)) null else floatArrayOf(pw(p.sharpness, 0.5f, 0.5f, 2.5f, 4.5f), pw(p.sharpness, 0.5f, 0.95f, 0.55f, 0.12f))

    // ---- brush ----

    fun brushPressure(p: PenSettings): FloatArray? =
        if (off(p.pressure)) null else floatArrayOf(pw(p.pressure, 1f, 1f, 0.15f, 0.15f), pw(p.pressure, 1f, 1f, 1.9f, 1.9f))

    /** Start/end taper length in brush widths, or 0 for none. */
    fun brushTaper(p: PenSettings): Float = pw(p.taper, 0.5f, 0f, 2.5f, 6f)

    // ---- pencil (graphite look) ----

    /** Colour alpha of the graphite. */
    fun pencilAlpha(p: PenSettings): Float = pw(p.shade, 0.5f, 0.35f, 0.7f, 0.95f)

    /** Pressure → opacity multiplier range (light press = light grey), or null. */
    fun pencilPressureOpacity(p: PenSettings): FloatArray? =
        if (off(p.pressure)) null else floatArrayOf(pw(p.pressure, 1f, 1f, 0.3f, 0.3f), 1f)

    /** Pressure → size multiplier range, or null. */
    fun pencilPressureSize(p: PenSettings): FloatArray? =
        if (off(p.pressure)) null else floatArrayOf(pw(p.pressure, 1f, 1f, 0.75f, 0.75f), pw(p.pressure, 1f, 1f, 1.1f, 1.1f))

    // ---- input ----

    /** Pressure curve exponent: pressure^gamma (1 = unchanged). */
    fun gamma(p: PenSettings): Float = pw(p.curve, 0.5f, 0.5f, 1f, 2f)
}
