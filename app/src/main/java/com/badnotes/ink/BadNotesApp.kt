package com.badnotes.ink

import android.app.Application
import android.os.StrictMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class BadNotesApp : Application() {

    /** Outlives screens: used for the final save when an editor closes. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        com.badnotes.ink.ui.editor.TimeKeeper.init(this, appScope)
        com.badnotes.ink.model.TextFonts.init(this)
        com.badnotes.ink.engine.TapePatterns.init(this)
        // Google Drive sync: settings and the periodic background sync (no work if signed out)
        runCatching { com.badnotes.ink.sync.CloudSync.init(this) }
        // BadNotes Pro: the stored licence for the signed-in account, then Play Billing (price, unfinished purchases)
        runCatching { com.badnotes.ink.pro.Pro.init(this) }
        runCatching { com.badnotes.ink.pro.ProBilling.init(this) }
        if (BuildConfig.DEBUG) {
            // Debug builds flag any disk/network work that sneaks onto the UI thread.
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build(),
            )
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().penaltyLog().build())
        }
    }
}
