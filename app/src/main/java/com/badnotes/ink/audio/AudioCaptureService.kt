package com.badnotes.ink.audio

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Records a note's sound while you write: the microphone, what plays on the tablet (a video,
 * a lecture), or both mixed, as AAC in an .m4a. A foreground service, so the sound keeps
 * recording when another app is in front (a video in split screen, a lecture app). The
 * device's own sound also needs the screen-capture permission (asked each time).
 *
 * Ported from the Flutter app's recorder, which was tested on the same tablet.
 */
class AudioCaptureService : Service() {

    /** Told on the main thread. */
    interface Listener {
        /** Recording started; [startedAt] is the wall clock (ms) of its first sample. */
        fun onStarted(startedAt: Long)
        fun onFailed(message: String)
        /** The file is complete and [durationMs] long. */
        fun onFinished(durationMs: Long)
    }

    companion object {
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "data"
        const val EXTRA_PATH = "path"
        const val EXTRA_MIC = "mic"
        const val EXTRA_DEVICE = "device"
        private const val CHANNEL = "note_recording"
        private const val NOTIFICATION_ID = 2
        const val RATE = 44100

        @Volatile var listener: Listener? = null
        @Volatile var running = false
            private set
        private var instance: AudioCaptureService? = null

        /** Starts a recording into [path]; [projection] (result code + data) is needed for [device]. */
        fun start(context: Context, path: String, mic: Boolean, device: Boolean, projectionCode: Int = 0, projectionData: Intent? = null) {
            val i = Intent(context, AudioCaptureService::class.java)
                .putExtra(EXTRA_PATH, path)
                .putExtra(EXTRA_MIC, mic)
                .putExtra(EXTRA_DEVICE, device)
                .putExtra(EXTRA_RESULT_CODE, projectionCode)
            if (projectionData != null) i.putExtra(EXTRA_DATA, projectionData)
            context.startForegroundService(i)
        }

        /** Stops the recording going (if any); the listener hears [Listener.onFinished]. */
        fun stop() {
            instance?.finish()
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var device: AudioRecord? = null
    private var mic: AudioRecord? = null
    @Volatile private var recording = false
    private var worker: Thread? = null
    /** Samples encoded so far (the file's length). */
    @Volatile private var samples = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        val withMic = intent?.getBooleanExtra(EXTRA_MIC, true) ?: true
        val withDevice = intent?.getBooleanExtra(EXTRA_DEVICE, false) ?: false
        val problem = try {
            startInForeground(withMic, withDevice)
            begin(intent!!, withMic, withDevice)
            null
        } catch (e: Exception) {
            cleanUp()
            e.message ?: "Could not start recording"
        }
        running = problem == null
        val l = listener
        if (problem == null) {
            val startedAt = System.currentTimeMillis()
            main.post { l?.onStarted(startedAt) }
        } else {
            main.post { l?.onFailed(problem) }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startInForeground(withMic: Boolean, withDevice: Boolean) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Note recording", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("BadNotes is recording")
            .setContentText("Your writing and sound. Stop it in the note.")
            .setSmallIcon(android.R.drawable.presence_audio_online)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            var type = 0
            if (withDevice) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (withMic) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            startForeground(NOTIFICATION_ID, notification, type)
        } else if (withDevice) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun begin(intent: Intent, withMic: Boolean, withDevice: Boolean) {
        val path = intent.getStringExtra(EXTRA_PATH) ?: throw IllegalStateException("No file")
        val buffer = maxOf(
            AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT),
            RATE / 5 * 2,
        ) * 2
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        if (withDevice) {
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            val data = readData(intent) ?: throw IllegalStateException("Recording the tablet's sound wasn't allowed")
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = manager.getMediaProjection(resultCode, data)
                ?: throw IllegalStateException("Recording the tablet's sound wasn't allowed")
            this.projection = projection
            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    // Stopped from the system (status bar chip).
                    main.post { finish() }
                }
            }, main)
            val capture = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            device = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(buffer)
                .setAudioPlaybackCaptureConfig(capture)
                .build()
        }
        if (withMic) {
            // CAMCORDER rather than MIC: on Android 10+ it keeps the microphone even while a
            // screen recorder runs (same choice as the Flutter app).
            mic = AudioRecord(MediaRecorder.AudioSource.CAMCORDER, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buffer)
            if (mic?.state != AudioRecord.STATE_INITIALIZED) {
                mic?.release()
                mic = AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, buffer)
            }
            if (mic?.state != AudioRecord.STATE_INITIALIZED) throw IllegalStateException("The microphone is not available")
        }
        val first = device ?: mic ?: throw IllegalStateException("Nothing to record")

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val aac = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1)
        aac.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        aac.setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        aac.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        encoder.configure(aac, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val muxer = MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        device?.startRecording()
        mic?.startRecording()
        encoder.start()
        recording = true
        samples = 0L
        val second = if (first === device) mic else null
        worker = Thread({ encode(first, second, encoder, muxer) }, "bn-record").also { it.start() }
    }

    /** Reads the source(s) a block at a time, mixes them, and encodes. */
    private fun encode(primary: AudioRecord, extra: AudioRecord?, encoder: MediaCodec, muxer: MediaMuxer) {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
        val block = 2048
        val a = ShortArray(block)
        val b = ShortArray(block)
        val info = MediaCodec.BufferInfo()
        var track = -1
        var ended = false

        fun drain(endOfStream: Boolean) {
            while (true) {
                val out = encoder.dequeueOutputBuffer(info, if (endOfStream) 10_000 else 0)
                when {
                    out == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) return
                    out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                    }
                    out >= 0 -> {
                        val data = encoder.getOutputBuffer(out)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && track >= 0) {
                            data.position(info.offset)
                            data.limit(info.offset + info.size)
                            muxer.writeSampleData(track, data, info)
                        }
                        encoder.releaseOutputBuffer(out, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }

        try {
            while (!ended) {
                val stopping = !recording
                val read = primary.read(a, 0, block)
                val n = if (read > 0) read else 0
                if (extra != null && n > 0) {
                    val m = extra.read(b, 0, n)
                    for (i in 0 until minOf(n, maxOf(m, 0))) {
                        a[i] = (a[i] + b[i]).coerceIn(-32768, 32767).toShort()
                    }
                }
                val input = encoder.dequeueInputBuffer(10_000)
                if (input >= 0) {
                    val buffer = encoder.getInputBuffer(input)!!
                    buffer.clear()
                    for (i in 0 until n) buffer.putShort(a[i])
                    val time = samples * 1_000_000L / RATE
                    samples += n
                    if (stopping) {
                        encoder.queueInputBuffer(input, 0, n * 2, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        ended = true
                    } else {
                        encoder.queueInputBuffer(input, 0, n * 2, time, 0)
                    }
                }
                drain(ended)
            }
        } catch (e: Exception) {
            android.util.Log.w("AudioCapture", "recording stopped early", e)
        } finally {
            try { encoder.stop() } catch (_: Exception) {}
            encoder.release()
            try { muxer.stop() } catch (_: Exception) {}
            muxer.release()
        }
    }

    private fun readData(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        else @Suppress("DEPRECATION") intent.getParcelableExtra(EXTRA_DATA)

    /** Stops recording, finishes the file, and tells the listener. */
    fun finish() {
        if (!running) return
        running = false
        recording = false
        try { worker?.join(3000) } catch (_: Exception) {}
        cleanUp()
        val duration = samples * 1000L / RATE
        val l = listener
        main.post { l?.onFinished(duration) }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun cleanUp() {
        recording = false
        try { device?.stop() } catch (_: Exception) {}
        try { device?.release() } catch (_: Exception) {}
        try { mic?.stop() } catch (_: Exception) {}
        try { mic?.release() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        device = null
        mic = null
        projection = null
    }

    override fun onDestroy() {
        if (running) finish()
        if (instance === this) instance = null
        super.onDestroy()
    }
}
