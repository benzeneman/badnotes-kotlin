package com.badnotes.ink.render

import android.view.MotionEvent

/** Live counters for the on-screen diagnostics HUD (menu → Show performance HUD). */
object InkStats {
    @Volatile var touches = 0
    @Volatile var lastAction = "-"
    @Volatile var lastTool = "-"
    @Volatile var drawStarts = 0
    @Volatile var noPage = 0
    @Volatile var frontOps = 0
    @Volatile var frontDraws = 0
    @Volatile var commits = 0
    @Volatile var strokesSaved = 0
    @Volatile var inputRejected = 0
    @Volatile var sceneFrames = 0
    @Volatile var frontValid = false
    @Volatile var drawing = false
    @Volatile var stylusSeen = false
    @Volatile var lastError = "-"
    @Volatile var backend = "-"
    /** Eraser on the edit thread: batches, last / worst time for find + patch (ms). */
    @Volatile var eraseBatches = 0
    @Volatile var eraseFindMs = 0f
    @Volatile var erasePatchMs = 0f
    @Volatile var eraseWorstMs = 0f

    fun toolName(t: Int) = when (t) {
        MotionEvent.TOOL_TYPE_FINGER -> "finger"
        MotionEvent.TOOL_TYPE_STYLUS -> "stylus"
        MotionEvent.TOOL_TYPE_ERASER -> "eraser"
        MotionEvent.TOOL_TYPE_MOUSE -> "mouse"
        else -> "unknown($t)"
    }

    fun summary(): String =
        "renderer $backend · touch $touches $lastAction/$lastTool · drawing=$drawing stylus=$stylusSeen\n" +
            "starts $drawStarts noPage $noPage · front ops $frontOps drawn $frontDraws valid=$frontValid\n" +
            "commits $commits saved $strokesSaved rejected $inputRejected · scene $sceneFrames\n" +
            "erase $eraseBatches · find %.1f patch %.1f worst %.0f ms\n".format(eraseFindMs, erasePatchMs, eraseWorstMs) +
            "err: $lastError"
}
