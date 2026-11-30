package com.badnotes.ink.render

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Choreographer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.graphics.lowlatency.CanvasFrontBufferedRenderer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The drawing backend behind [InkCanvasView]: low-latency front buffer, or a compatible fallback. */
interface LiveSurface {
    val name: String
    val isValid: Boolean
    fun renderFront(op: FrontOp)
    fun commit()
    fun renderScene()
    fun cancel()
    fun release()
}

/** androidx.graphics front-buffered rendering (lowest latency). */
class FrontBufferSurface(view: SurfaceView, callback: CanvasFrontBufferedRenderer.Callback<FrontOp>) : LiveSurface {
    private val r = CanvasFrontBufferedRenderer(view, callback)
    override val name = "front-buffer"
    override val isValid get() = r.isValid()
    override fun renderFront(op: FrontOp) = r.renderFrontBufferedLayer(op)
    override fun commit() = r.commit()
    override fun renderScene() = r.renderMultiBufferedLayer(emptyList())
    override fun cancel() = r.cancel()
    override fun release() = r.release(true)
}

/**
 * Fallback for devices whose graphics driver cannot allocate front-buffer HardwareBuffers
 * (seen on MediaTek tablets: gralloc rejects USAGE_FRONT_BUFFER although isSupported() says yes).
 *
 * Same callback contract as CanvasFrontBufferedRenderer, so the rest of the engine is unchanged:
 *  - front ops draw incrementally into a persistent "live ink" bitmap on a render thread,
 *  - each VSync (Choreographer on that thread) the frame = scene (tiles) + live ink bitmap,
 *    drawn with the SurfaceView's hardware canvas,
 *  - commit() hands the queued ops to onDrawMultiBufferedLayer (which saves the stroke) and
 *    clears the live layer.
 */
// All callback calls happen on this class's own HandlerThread ("bn-render"), which is the worker
// thread the callback contract expects; lint can't see that through Handler/Choreographer.
@SuppressLint("ThreadConstraint", "WrongThread")
class FallbackSurface(
    private val view: SurfaceView,
    private val callback: CanvasFrontBufferedRenderer.Callback<FrontOp>,
) : LiveSurface, SurfaceHolder.Callback2 {

    override val name = "compatibility"
    @Volatile override var isValid = true
        private set

    private val thread = HandlerThread("bn-render", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val sceneRequested = java.util.concurrent.atomic.AtomicBoolean(false)
    private val handler = Handler(thread.looper)

    // Render-thread state.
    private val params = ArrayList<FrontOp>()
    private var live: Bitmap? = null
    private var liveCanvas: Canvas? = null
    private var width = 0
    private var height = 0
    private var ready = false
    private var framePending = false
    private var liveMultiply = false
    private val multiplyPaint = android.graphics.Paint().apply { blendMode = android.graphics.BlendMode.MULTIPLY }
    private val frameCallback = Choreographer.FrameCallback {
        framePending = false
        drawFrame(emptyList(), overlayLive = true)
    }

    init {
        view.holder.setFormat(PixelFormat.RGBA_8888)
        view.holder.addCallback(this)
        val s = view.holder.surface
        if (s != null && s.isValid && view.width > 0) surfaceChanged(view.holder, PixelFormat.RGBA_8888, view.width, view.height)
    }

    override fun renderFront(op: FrontOp) {
        handler.post {
            params += op
            if (op is FrontOp.Start) liveMultiply = op.liveMultiply
            liveCanvas?.let { callback.onDrawFrontBufferedLayer(it, width, height, op) }
            scheduleFrame()
        }
    }

    override fun commit() {
        handler.post {
            val ops = ArrayList(params)
            params.clear()
            live?.eraseColor(0)
            drawFrame(ops, overlayLive = false)
        }
    }

    /**
     * Scene requests already come from the UI thread's VSync callback, so draw right away instead
     * of waiting for another VSync on this thread (one frame less zoom/pan latency).
     * Requests that pile up while a frame is drawing collapse into one.
     */
    override fun renderScene() {
        if (!sceneRequested.compareAndSet(false, true)) return
        handler.post {
            sceneRequested.set(false)
            if (framePending) {
                Choreographer.getInstance().removeFrameCallback(frameCallback)
                framePending = false
            }
            drawFrame(emptyList(), overlayLive = true)
        }
    }

    override fun cancel() {
        handler.post {
            params.clear()
            live?.eraseColor(0)
            scheduleFrame()
        }
    }

    override fun release() {
        if (!isValid) return
        isValid = false
        view.holder.removeCallback(this)
        handler.post {
            ready = false
            live?.recycle()
            live = null
            liveCanvas = null
        }
        thread.quitSafely()
    }

    private fun scheduleFrame() {
        if (framePending || !ready) return
        framePending = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun drawFrame(ops: List<FrontOp>, overlayLive: Boolean) {
        if (!ready) return
        val surface = view.holder.surface ?: return
        if (!surface.isValid) return
        val canvas = try {
            surface.lockHardwareCanvas()
        } catch (t: Throwable) {
            Log.w(TAG, "lockHardwareCanvas failed", t)
            return
        }
        try {
            callback.onDrawMultiBufferedLayer(canvas, width, height, ops)
            if (overlayLive) live?.let { canvas.drawBitmap(it, 0f, 0f, if (liveMultiply) multiplyPaint else null) }
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
    }

    // SurfaceHolder callbacks (UI thread) → render thread.
    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
        handler.post {
            if (w <= 0 || h <= 0) return@post
            if (live == null || width != w || height != h) {
                live?.recycle()
                live = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                liveCanvas = Canvas(live!!)
            }
            width = w
            height = h
            ready = true
            drawFrame(emptyList(), overlayLive = true)
        }
    }

    override fun surfaceRedrawNeeded(holder: SurfaceHolder) {
        val done = CountDownLatch(1)
        handler.post {
            drawFrame(emptyList(), overlayLive = true)
            done.countDown()
        }
        done.await(500, TimeUnit.MILLISECONDS)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        // The surface must not be touched after this returns.
        val done = CountDownLatch(1)
        handler.post {
            ready = false
            done.countDown()
        }
        done.await(1, TimeUnit.SECONDS)
    }

    companion object {
        private const val TAG = "FallbackSurface"
    }
}

/** Decides whether this device can really do front-buffered rendering. */
object LowLatencySupport {
    private const val PREFS = "render"
    private const val KEY_MODE = "low_latency_mode" // "auto" | "off"
    private const val KEY_BROKEN = "front_buffer_broken"

    fun isUserEnabled(context: Context): Boolean =
        prefs(context).getString(KEY_MODE, "auto") != "off"

    fun setUserEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putString(KEY_MODE, if (enabled) "auto" else "off").apply()
    }

    fun markBroken(context: Context) {
        prefs(context).edit().putBoolean(KEY_BROKEN, true).apply()
    }

    /** True when the user allows it and a real front-buffer allocation succeeds. */
    fun shouldUseFrontBuffer(context: Context): Boolean {
        if (!isUserEnabled(context)) return false
        if (prefs(context).getBoolean(KEY_BROKEN, false)) return false
        return probe()
    }

    /** Allocates a tiny buffer with the same usage flags the front-buffer renderer needs. */
    fun probe(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true // library uses CPU path there
        return try {
            val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or
                HardwareBuffer.USAGE_COMPOSER_OVERLAY or HardwareBuffer.USAGE_FRONT_BUFFER
            HardwareBuffer.create(64, 64, HardwareBuffer.RGBA_8888, 1, usage).close()
            true
        } catch (t: Throwable) {
            Log.w("LowLatencySupport", "front buffer allocation failed, using compatibility renderer", t)
            false
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
