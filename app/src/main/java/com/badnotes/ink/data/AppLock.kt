package com.badnotes.ink.data

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The app lock (Settings › Security): shut when the app starts and when it comes back after being
 * away [AppPrefs.lockAfter] seconds or more; opened with the fingerprint, face or screen lock.
 * MainActivity reports going away and coming back; the cover is [com.badnotes.ink.ui.home.AppLockGate].
 */
object AppLock {
    private val _locked = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = _locked

    /** The unlock prompt is up: its screen-lock page stops the activity, which isn't going away. */
    @Volatile var authenticating = false

    private var awayAt = 0L
    private var started = false

    /** A new process: shut if the lock is on (a rotation keeps the state as it was). */
    fun launch() {
        if (started) return
        started = true
        _locked.value = AppPrefs.appLock.value
    }

    fun away(changingConfigurations: Boolean) {
        if (authenticating || changingConfigurations) return
        awayAt = SystemClock.elapsedRealtime()
    }

    fun back() {
        val at = awayAt
        awayAt = 0L
        if (at == 0L || authenticating || !AppPrefs.appLock.value) return
        if (SystemClock.elapsedRealtime() - at >= AppPrefs.lockAfter.value * 1000L) _locked.value = true
    }

    fun unlock() { _locked.value = false }
}
