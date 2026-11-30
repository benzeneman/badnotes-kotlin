package com.badnotes.ink

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Saves the stack trace of any crash to a file. On the next launch [MainActivity] shows it
 * (plain Views, no Compose, so it works even if the UI itself is what crashes) with a Copy button.
 */
object CrashLog {
    private const val FILE = "last_crash.txt"

    fun install(context: Context) {
        val file = File(context.filesDir, FILE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                file.writeText(
                    "BadNotes Ink ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                        "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}\n" +
                        "Thread: ${thread.name}\n\n$sw",
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Returns the saved crash, if any. */
    fun pending(context: Context): String? =
        File(context.filesDir, FILE).takeIf { it.exists() }?.readText()

    fun clear(context: Context) {
        File(context.filesDir, FILE).delete()
    }

    /** Full-screen crash report with Copy and Continue. */
    fun show(activity: Activity, report: String, onContinue: () -> Unit) {
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        val text = TextView(activity).apply {
            this.text = report
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(pad, pad, pad, pad)
        }
        val copy = Button(activity).apply {
            this.text = "Copy crash report"
            setOnClickListener {
                activity.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("BadNotes Ink crash", report))
                this.text = "Copied"
            }
        }
        val cont = Button(activity).apply {
            this.text = "Continue"
            setOnClickListener {
                clear(activity)
                onContinue()
            }
        }
        val title = TextView(activity).apply {
            this.text = "The app crashed last time. Please send this report."
            textSize = 16f
            setPadding(pad, pad * 2, pad, 0)
        }
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFFFFFFF.toInt())
            addView(title)
            addView(LinearLayout(activity).apply { addView(copy); addView(cont) })
            addView(ScrollView(activity).apply { addView(text) })
        }
        activity.setContentView(root)
    }
}
