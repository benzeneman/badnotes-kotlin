package com.badnotes.ink.audio

import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.SystemClock
import com.badnotes.ink.model.InkItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * One recording of a note: the sound in [file] (empty when only the writing was recorded) and
 * when it began. Every stroke started between [startedAt] and [endAt] (wall clock) was written
 * during it, at `stroke.time - startedAt` ms into it.
 */
data class Recording(
    val file: String,
    val startedAt: Long,
    val durationMs: Long,
    val mic: Boolean,
    val device: Boolean,
    /** The changes made during it ([com.badnotes.ink.model.EditLog]), or empty for older ones. */
    val log: String = "",
) {
    val hasAudio: Boolean get() = file.isNotEmpty()
    val endAt: Long get() = startedAt + durationMs

    fun contains(item: InkItem): Boolean = item.time != 0L && item.time >= startedAt && item.time <= endAt

    fun toJson(): JSONObject = JSONObject()
        .put("file", file).put("start", startedAt).put("duration", durationMs)
        .put("mic", mic).put("device", device).put("log", log)

    companion object {
        fun fromJson(o: JSONObject) = Recording(
            o.optString("file"), o.getLong("start"), o.getLong("duration"),
            o.optBoolean("mic", true), o.optBoolean("device", false), o.optString("log"),
        )
    }
}

/** How the ink plays back with a recording. */
enum class PlaybackMode(val title: String, val caption: String) {
    SPOTLIGHT("Spotlight", "The page shows faded; what you wrote at this moment turns dark."),
    REVEAL("Real-time reveal", "The page starts empty; each line writes itself as you wrote it."),
    STATIC("Static", "The ink stays as it is; only the sound plays."),
}

/**
 * A note's recordings: records sound with the writing ([AudioCaptureService]) and plays it back
 * (MediaPlayer, or a clock for a writing-only recording). Main thread.
 */
class AudioNotes(private val context: Context, private val dir: File) {

    /** Logging the note's changes along with a recording (the editor does it). */
    interface LogHooks {
        /** A recording is starting: log from now. */
        fun begin()
        /** It ended: stop and save the log as [fileName] in the note's folder. */
        fun end(fileName: String)
        /** It didn't start (or recorded nothing): stop, keep nothing. */
        fun cancel()
    }

    var logHooks: LogHooks? = null

    private val indexFile = File(dir, INDEX)

    private val _recordings = MutableStateFlow(load())
    val recordings: StateFlow<List<Recording>> = _recordings

    // ---------------- recording ----------------

    /** A recording going on: since when (uptime, for the timer) and what it takes. */
    data class Live(val sinceUptime: Long, val audio: Boolean, val mic: Boolean, val device: Boolean, val starting: Boolean)

    private val _live = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = _live

    /** Why the last recording couldn't start, for a message; cleared when read. */
    val errors = MutableStateFlow<String?>(null)

    private var liveFile = ""
    private var liveStartedAt = 0L

    /**
     * Starts recording. [audio] off records only the writing. With [device], [projectionCode] and
     * [projectionData] are the screen-capture permission's result.
     */
    fun startRecording(audio: Boolean, mic: Boolean, device: Boolean, projectionCode: Int = 0, projectionData: Intent? = null) {
        if (_live.value != null) return
        stopPlayback()
        logHooks?.begin()
        if (!audio || (!mic && !device)) {
            liveFile = ""
            liveStartedAt = System.currentTimeMillis()
            _live.value = Live(SystemClock.uptimeMillis(), audio = false, mic = false, device = false, starting = false)
            return
        }
        liveFile = "rec_${freeNumber()}.m4a"
        _live.value = Live(SystemClock.uptimeMillis(), true, mic, device, starting = true)
        AudioCaptureService.listener = object : AudioCaptureService.Listener {
            override fun onStarted(startedAt: Long) {
                liveStartedAt = startedAt
                _live.value = _live.value?.copy(sinceUptime = SystemClock.uptimeMillis(), starting = false)
            }

            override fun onFailed(message: String) {
                _live.value = null
                File(dir, liveFile).delete()
                logHooks?.cancel()
                errors.value = message
            }

            override fun onFinished(durationMs: Long) {
                val l = _live.value
                _live.value = null
                finishWith(durationMs, l?.mic ?: mic, l?.device ?: device)
            }
        }
        AudioCaptureService.start(context, File(dir, liveFile).path, mic, device, projectionCode, projectionData)
    }

    fun stopRecording() {
        val l = _live.value ?: return
        if (!l.audio) {
            _live.value = null
            finishWith(System.currentTimeMillis() - liveStartedAt, mic = false, device = false)
            return
        }
        if (l.starting) {
            // Not started yet: it will be stopped as soon as it is (or fail).
            AudioCaptureService.listener = object : AudioCaptureService.Listener {
                override fun onStarted(startedAt: Long) {
                    liveStartedAt = startedAt
                    AudioCaptureService.stop()
                }
                override fun onFailed(message: String) {
                    _live.value = null
                    logHooks?.cancel()
                }
                override fun onFinished(durationMs: Long) {
                    _live.value = null
                    finishWith(durationMs, l.mic, l.device)
                }
            }
            return
        }
        AudioCaptureService.stop()
    }

    /** The recording going ended after [durationMs]: kept with its log, or dropped if empty. */
    private fun finishWith(durationMs: Long, mic: Boolean, device: Boolean) {
        if (durationMs <= 0L) {
            if (liveFile.isNotEmpty()) File(dir, liveFile).delete()
            logHooks?.cancel()
            return
        }
        val base = if (liveFile.isNotEmpty()) liveFile.removeSuffix(".m4a") else "rec_${freeNumber()}"
        val logName = "$base.log"
        logHooks?.end(logName)
        add(Recording(liveFile, liveStartedAt, durationMs, mic, device, if (logHooks != null) logName else ""))
    }

    /** A number no recording file uses yet. */
    private fun freeNumber(): Int {
        var n = _recordings.value.size + 1
        while (File(dir, "rec_$n.m4a").exists() || File(dir, "rec_$n.log").exists()) n++
        return n
    }

    private fun add(r: Recording) {
        _recordings.value = _recordings.value + r
        save()
    }

    fun delete(index: Int) {
        val r = _recordings.value.getOrNull(index) ?: return
        val p = _player.value
        if (p != null && p.index == index) stopPlayback()
        else if (p != null && p.index > index) _player.value = p.copy(index = p.index - 1)
        _recordings.value = _recordings.value.filterIndexed { i, _ -> i != index }
        if (r.hasAudio) File(dir, r.file).delete()
        if (r.log.isNotEmpty()) File(dir, r.log).delete()
        save()
    }

    private fun load(): List<Recording> = runCatching {
        if (!indexFile.exists()) return emptyList()
        val a = JSONArray(indexFile.readText())
        List(a.length()) { Recording.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun save() {
        val a = JSONArray()
        for (r in _recordings.value) a.put(r.toJson())
        val tmp = File(dir, "$INDEX.tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(indexFile)
    }

    // ---------------- playing ----------------

    /** The recording loaded for playing. */
    data class Player(val index: Int, val playing: Boolean, val speed: Float)

    private val _player = MutableStateFlow<Player?>(null)
    val player: StateFlow<Player?> = _player

    private var media: MediaPlayer? = null
    private var speed = 1f
    /** Where a seek of [media] goes, until it is done. */
    private var seekTarget: Long? = null

    // Clock for a recording without sound, and for smoothing MediaPlayer's position.
    private var clockBase = 0L
    private var clockFrom = 0L

    /** Called when playing reaches the end or is stopped (the ink shows whole again). */
    var onCompleted: (() -> Unit)? = null

    /** Called after play, pause, resume, seek or speed: the ink must be drawn at the new spot. */
    var onChanged: (() -> Unit)? = null

    /** The recording loaded, if any. */
    val current: Recording? get() = _player.value?.let { _recordings.value.getOrNull(it.index) }

    /** Where the recording playing is, in ms; null when none is loaded. */
    fun positionMs(): Long? {
        val p = _player.value ?: return null
        val r = _recordings.value.getOrNull(p.index) ?: return null
        val m = media
        val now = if (m != null) {
            // Right after a seek MediaPlayer can still report the old spot for a moment: the ink
            // would jump back and forth. Until the seek is done, the target is the position.
            seekTarget ?: runCatching { m.currentPosition.toLong() }.getOrDefault(clockBase)
        } else if (p.playing) {
            clockBase + ((SystemClock.uptimeMillis() - clockFrom) * speed).toLong()
        } else clockBase
        if (m == null && p.playing && now >= r.durationMs) {
            clockBase = r.durationMs
            finished()
            return null
        }
        return now.coerceIn(0L, r.durationMs)
    }

    /** Plays recording [index] from [fromMs]. */
    fun play(index: Int, fromMs: Long = 0L) {
        val r = _recordings.value.getOrNull(index) ?: return
        if (_live.value != null) return
        releaseMedia()
        val from = fromMs.coerceIn(0L, r.durationMs)
        if (r.hasAudio) {
            val m = MediaPlayer()
            try {
                m.setDataSource(File(dir, r.file).path)
                m.prepare()
            } catch (t: Throwable) {
                m.release()
                errors.value = "This recording's sound can't be played"
                return
            }
            m.setOnCompletionListener { finished() }
            m.setOnSeekCompleteListener { if (media === m) seekTarget = null }
            seekTarget = null
            if (from > 0) {
                seekTarget = from
                m.seekTo(from, MediaPlayer.SEEK_CLOSEST)
            }
            media = m
            startMedia(m)
        } else {
            clockBase = from
            clockFrom = SystemClock.uptimeMillis()
        }
        _player.value = Player(index, playing = true, speed = speed)
        onChanged?.invoke()
    }

    private fun startMedia(m: MediaPlayer) {
        m.start()
        if (speed != 1f) runCatching { m.playbackParams = PlaybackParams().setSpeed(speed) }
    }

    fun pause() {
        val p = _player.value ?: return
        if (!p.playing) return
        media?.let { runCatching { it.pause() } } ?: run { clockBase = positionMs() ?: clockBase }
        _player.value = p.copy(playing = false)
        onChanged?.invoke()
    }

    fun resume() {
        val p = _player.value ?: return
        if (p.playing) return
        val m = media
        if (m != null) startMedia(m) else clockFrom = SystemClock.uptimeMillis()
        _player.value = p.copy(playing = true)
        onChanged?.invoke()
    }

    fun seek(ms: Long) {
        val p = _player.value ?: return
        val r = current ?: return
        val to = ms.coerceIn(0L, r.durationMs)
        val m = media
        if (m != null) {
            seekTarget = to
            m.seekTo(to, MediaPlayer.SEEK_CLOSEST)
        } else {
            clockBase = to
            clockFrom = SystemClock.uptimeMillis()
        }
        _player.value = p.copy()
        onChanged?.invoke()
    }

    fun setSpeed(value: Float) {
        if (value == speed) return
        if (media == null) {
            clockBase = positionMs() ?: clockBase
            clockFrom = SystemClock.uptimeMillis()
        }
        speed = value
        val p = _player.value
        val m = media
        // Setting a speed starts a paused MediaPlayer: only while it plays.
        if (m != null && p?.playing == true) runCatching { m.playbackParams = PlaybackParams().setSpeed(value) }
        _player.value = p?.copy(speed = value)
        onChanged?.invoke()
    }

    val currentSpeed: Float get() = speed

    private fun finished() {
        releaseMedia()
        _player.value = null
        onCompleted?.invoke()
    }

    /** Stops playing: the ink shows as it is again. */
    fun stopPlayback() {
        if (_player.value == null && media == null) return
        releaseMedia()
        _player.value = null
        onCompleted?.invoke()
    }

    private fun releaseMedia() {
        seekTarget = null
        media?.let {
            runCatching { it.stop() }
            it.release()
        }
        media = null
    }

    /**
     * Plays the newest recording during which any of [items] was written, from a moment before
     * the earliest of them. False if none of them was written during a recording.
     */
    fun playFrom(items: List<InkItem>): Boolean {
        val (i, from) = whereWritten(items) ?: return false
        play(i, from)
        return true
    }

    /** The newest recording any of [items] was written in, and where to play it from. */
    fun whereWritten(items: List<InkItem>): Pair<Int, Long>? {
        val list = _recordings.value
        for (i in list.indices.reversed()) {
            val r = list[i]
            val first = items.filter { r.contains(it) }.minOfOrNull { it.time } ?: continue
            return i to (first - r.startedAt - LEAD_IN_MS).coerceAtLeast(0L)
        }
        return null
    }

    /** Editor closing: a recording going is finished and kept, playing stops. */
    fun close() {
        stopRecording()
        releaseMedia()
        _player.value = null
    }

    companion object {
        const val INDEX = "recordings.json"
        /** Playing from a stroke starts this much earlier, so the first word isn't cut off. */
        const val LEAD_IN_MS = 1500L
    }
}
