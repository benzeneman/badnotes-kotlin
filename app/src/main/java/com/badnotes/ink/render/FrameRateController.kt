package com.badnotes.ink.render

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.view.Surface
import android.view.SurfaceView
import androidx.graphics.surface.SurfaceControlCompat

/**
 * Asks the display for its highest refresh rate while the user writes, pans or zooms, and lets
 * it drop back (battery) after a short idle period.
 *
 *  - Android 11+: Surface.setFrameRate on the SurfaceView surface, plus the same vote on the
 *    front/multi-buffer SurfaceControls through their transactions ([applyTo]).
 *  - Android 10: falls back to the window's preferredDisplayModeId.
 */
class FrameRateController(private val view: SurfaceView) {

    /** Highest refresh rate this display supports at its current resolution. */
    val maxRate: Float
        get() {
            val display = view.display ?: return 60f
            val current = display.mode
            return display.supportedModes
                .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                .maxOfOrNull { it.refreshRate } ?: display.refreshRate
        }

    /** Rate the display runs at right now. */
    val currentRate: Float get() = view.display?.refreshRate ?: 60f

    /** Frame budget in nanoseconds at the current rate (16.6 / 11.1 / 8.3 ms ...). */
    val frameBudgetNanos: Long get() = (1_000_000_000.0 / currentRate.coerceAtLeast(30f)).toLong()

    /** 0 = no preference. Read from the render thread when it builds transactions. */
    @Volatile var requestedRate: Float = 0f
        private set

    private val idle = Runnable { setRate(0f) }

    /** Call on every pen/gesture event. Cheap: only does work when the vote actually changes. */
    fun onActivity() {
        if (requestedRate == 0f) setRate(maxRate)
        view.removeCallbacks(idle)
        view.postDelayed(idle, IDLE_MS)
    }

    fun release() {
        view.removeCallbacks(idle)
        setRate(0f)
    }

    private fun setRate(rate: Float) {
        if (rate == requestedRate) return
        requestedRate = rate
        val surface = view.holder.surface
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (surface != null && surface.isValid) {
                runCatching {
                    surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
                }
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (surface != null && surface.isValid) runCatching { surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
        } else {
            // API 29 fallback: pick the display mode with that rate for the whole window.
            val activity = view.context.findActivity() ?: return
            val display = view.display ?: return
            val modeId = if (rate == 0f) 0 else display.supportedModes
                .filter { it.physicalWidth == display.mode.physicalWidth && it.physicalHeight == display.mode.physicalHeight }
                .maxByOrNull { it.refreshRate }?.modeId ?: 0
            val lp = activity.window.attributes
            if (lp.preferredDisplayModeId != modeId) {
                lp.preferredDisplayModeId = modeId
                activity.window.attributes = lp
            }
        }
    }

    /** Adds the current vote to a front/multi-buffer SurfaceControl transaction (Android 11+). */
    fun applyTo(transaction: SurfaceControlCompat.Transaction, surfaceControl: SurfaceControlCompat) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val rate = requestedRate
        if (rate > 0f) {
            transaction.setFrameRate(
                surfaceControl, rate,
                SurfaceControlCompat.FRAME_RATE_COMPATIBILITY_DEFAULT,
                SurfaceControlCompat.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS,
            )
        } else {
            transaction.clearFrameRate(surfaceControl)
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    companion object {
        private const val IDLE_MS = 1500L
    }
}
