package com.badnotes.ink.render

import android.app.ActivityManager
import android.content.Context
import android.view.Window
import androidx.metrics.performance.JankStats

/**
 * Adaptive quality. Watches two signals:
 *  - JankStats on the UI window (Compose toolbar, gestures),
 *  - the real cost of each multi-buffer scene render, reported by [SceneRenderer].
 * If frames miss the budget it steps quality down (coarser tiles while zooming, smaller tile
 * cache, no page shadows, no bitmap filtering); after a long fast streak it steps back up.
 */
class QualityGovernor(context: Context) {

    enum class Level(
        val gestureTileBias: Int,
        val cacheFraction: Float,
        val shadows: Boolean,
        val filterBitmaps: Boolean,
    ) {
        // The tile cache is never shrunk: a cache smaller than the view only causes re-renders.
        HIGH(0, 1f, true, true),
        MEDIUM(1, 1f, false, true),
        LOW(1, 1f, false, false),
    }

    @Volatile var level: Level = initialLevel(context)
        private set

    /** Supplied by the view: the current display frame budget. */
    @Volatile var frameBudgetNanos: Long = 16_666_667L

    var onLevelChanged: ((Level) -> Unit)? = null

    private var ewmaNanos = 0.0
    private var slowStreak = 0
    private var fastStreak = 0
    private var jankStats: JankStats? = null
    private var uiFrames = 0
    private var uiJank = 0

    /** Last measured scene render time, for the debug HUD. */
    @Volatile var lastRenderMs: Float = 0f
        private set

    fun track(window: Window) {
        jankStats = JankStats.createAndTrack(window) { frame ->
            uiFrames++
            if (frame.isJank) uiJank++
            if (uiFrames >= 120) {
                if (uiJank * 10 > uiFrames) stepDown()
                uiFrames = 0
                uiJank = 0
            }
        }
    }

    fun setTracking(enabled: Boolean) {
        jankStats?.isTrackingEnabled = enabled
    }

    /** Called on the render thread after every scene frame. */
    @Synchronized
    fun reportRenderFrame(nanos: Long) {
        lastRenderMs = nanos / 1_000_000f
        ewmaNanos = if (ewmaNanos == 0.0) nanos.toDouble() else ewmaNanos * 0.85 + nanos * 0.15
        val budget = frameBudgetNanos
        when {
            ewmaNanos > budget * 0.85 -> { slowStreak++; fastStreak = 0 }
            ewmaNanos < budget * 0.35 -> { fastStreak++; slowStreak = 0 }
            else -> { slowStreak = 0; fastStreak = 0 }
        }
        if (slowStreak >= 12) stepDown()
        if (fastStreak >= 240) stepUp()
    }

    @Synchronized
    private fun stepDown() {
        val next = when (level) { Level.HIGH -> Level.MEDIUM; else -> Level.LOW }
        change(next)
    }

    @Synchronized
    private fun stepUp() {
        val next = when (level) { Level.LOW -> Level.MEDIUM; else -> Level.HIGH }
        change(next)
    }

    private fun change(next: Level) {
        slowStreak = 0
        fastStreak = 0
        if (next == level) return
        level = next
        onLevelChanged?.invoke(next)
    }

    private fun initialLevel(context: Context): Level {
        val am = context.getSystemService(ActivityManager::class.java)
        return when {
            am.isLowRamDevice -> Level.LOW
            am.memoryClass < 192 -> Level.MEDIUM
            else -> Level.HIGH
        }
    }
}
