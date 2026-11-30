package com.badnotes.ink.render

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.PorterDuff
import android.graphics.RectF
import android.os.SystemClock
import android.view.Choreographer
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.SurfaceView
import android.widget.OverScroller
import androidx.graphics.lowlatency.CanvasFrontBufferedRenderer
import androidx.graphics.surface.SurfaceControlCompat
import androidx.ink.brush.Brush
import androidx.ink.brush.InputToolType
import androidx.ink.geometry.BoxAccumulator
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.StrokeInput
import androidx.input.motionprediction.MotionEventPredictor
import com.badnotes.ink.engine.Brushes
import com.badnotes.ink.engine.NoteEditor
import com.badnotes.ink.engine.Selection
import com.badnotes.ink.engine.ShapeRecognizer
import com.badnotes.ink.engine.StrokeOps
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.Tool
import com.badnotes.ink.model.ToolState
import kotlin.math.PI
import kotlin.math.abs

/** Commands for the low-latency (front buffer) layer, executed in order on its render thread. */
sealed interface FrontOp {
    /**
     * [brush] is what gets saved; [liveBrush] is what the live layer shows (a see-through version
     * of the highlighter on front-buffer devices). [liveMultiply] = composite the live layer with
     * MULTIPLY (compatibility renderer), so a live highlighter never hides the ink under it.
     */
    class Start(
        val brush: Brush,
        val pageToScreen: Matrix,
        val liveBrush: Brush = brush,
        val liveMultiply: Boolean = false,
        /** The page on screen: live ink is clipped to it, so it never spills onto the desk. */
        val pageRect: RectF? = null,
    ) : FrontOp
    class Inputs(val real: MutableStrokeInputBatch, val predicted: MutableStrokeInputBatch, val timeMs: Long) : FrontOp
    class Replace(val batch: MutableStrokeInputBatch) : FrontOp
    class Finish(val onDone: (androidx.ink.strokes.Stroke) -> Unit) : FrontOp
    data object Cancel : FrontOp
}

/**
 * The drawing surface.
 *
 *  Input:   unbuffered dispatch + every historical sample → Ink StrokeInputBatch, plus
 *           MotionEventPredictor samples as "predicted" inputs (replaced every event).
 *  Live ink: CanvasFrontBufferedRenderer front layer; only the region Ink reports as changed is
 *           cleared and redrawn, straight from the input event.
 *  Scene:   multi-buffered layer via [SceneRenderer] (tiles), scheduled on Choreographer VSync.
 *  Gestures: pinch zoom / two-finger pan / fling / double-tap zoom, all time-based (delta time)
 *           so they feel the same at 60, 90 and 120 Hz.
 */
@SuppressLint("ViewConstructor")
class InkCanvasView(
    context: Context,
    private val doc: NoteDocument,
    private val editor: NoteEditor,
    private val scene: SceneRenderer,
    val viewport: Viewport,
    private val quality: QualityGovernor,
) : SurfaceView(context), RenderBackend<FrontOp> {

    var toolState = ToolState()
    var onZoomChanged: ((Int) -> Unit)? = null

    /** Pan/zoom moved the view: current page (1-based) and page count, for the page label. */
    var onViewportMoved: ((page: Int, total: Int) -> Unit)? = null
    private var lastReportedState: ViewState? = null
    var onStylusDetected: (() -> Unit)? = null
    var onShapeSnapped: ((String) -> Unit)? = null

    private val frameRate = FrameRateController(this)
    private val predictor = MotionEventPredictor.newInstance(this)

    // ---------------- front buffer (render thread state) ----------------

    private val frontCallback = object : CanvasFrontBufferedRenderer.Callback<FrontOp> {
        private val inProgress = InProgressStroke()
        private val strokeRenderer = CanvasStrokeRenderer.create()
        private val matrix = Matrix()
        private val pageClip = RectF()
        private val region = BoxAccumulator()
        private val rect = RectF()
        private val pts = FloatArray(8)
        private var active = false

        override fun onDrawFrontBufferedLayer(canvas: Canvas, bufferWidth: Int, bufferHeight: Int, param: FrontOp) {
            InkStats.frontDraws++
            try {
                drawFront(canvas, param)
            } catch (t: Throwable) {
                InkStats.lastError = "front: ${t.javaClass.simpleName}: ${t.message}"
                android.util.Log.e("InkCanvasView", "front buffer draw failed", t)
            }
        }

        private fun drawFront(canvas: Canvas, param: FrontOp) {
            when (param) {
                is FrontOp.Start -> {
                    inProgress.start(param.liveBrush)
                    lastUpdateMs = 0L
                    matrix.set(param.pageToScreen)
                    if (param.pageRect != null) pageClip.set(param.pageRect) else pageClip.set(-1e6f, -1e6f, 1e6f, 1e6f)
                    active = true
                }
                is FrontOp.Inputs -> if (active) {
                    if (enqueue(param.real, param.predicted)) {
                        inProgress.updateShape(maxOf(param.timeMs, lastUpdateMs).also { lastUpdateMs = it })
                        drawChanged(canvas)
                    }
                }
                is FrontOp.Replace -> if (active) {
                    // Shape snap: wipe the hand-drawn version and draw the clean shape.
                    canvas.drawColor(0, PorterDuff.Mode.CLEAR)
                    inProgress.start(inProgress.brush!!)
                    inProgress.enqueueInputs(param.batch, MutableStrokeInputBatch())
                    inProgress.updateShape()
                    inProgress.resetUpdatedRegion()
                    canvas.save()
                    canvas.clipRect(pageClip)
                    canvas.concat(matrix)
                    strokeRenderer.draw(canvas, inProgress, matrix)
                    canvas.restore()
                }
                // The finished stroke is built in onDrawMultiBufferedLayer from the committed params:
                // commit() cancels front-buffer work that has not run yet, so it can't be done here.
                is FrontOp.Finish -> active = false
                FrontOp.Cancel -> active = false
            }
        }

        private var lastUpdateMs = 0L

        /** Ink rejects invalid input (duplicates, out-of-order samples from some digitizers). */
        private fun enqueue(real: MutableStrokeInputBatch, predicted: MutableStrokeInputBatch): Boolean =
            try {
                inProgress.enqueueInputs(real, predicted)
                true
            } catch (_: IllegalArgumentException) {
                InkStats.inputRejected++
                try {
                    inProgress.enqueueInputs(real, MutableStrokeInputBatch())
                    true
                } catch (e: IllegalArgumentException) {
                    InkStats.lastError = "input: ${e.message}"
                    false
                }
            }

        private fun drawChanged(canvas: Canvas) {
            inProgress.populateUpdatedRegion(region)
            val box = region.box ?: return
            pts[0] = box.xMin; pts[1] = box.yMin; pts[2] = box.xMax; pts[3] = box.yMin
            pts[4] = box.xMin; pts[5] = box.yMax; pts[6] = box.xMax; pts[7] = box.yMax
            matrix.mapPoints(pts)
            rect.set(
                minOf(pts[0], pts[2], pts[4], pts[6]) - 3f, minOf(pts[1], pts[3], pts[5], pts[7]) - 3f,
                maxOf(pts[0], pts[2], pts[4], pts[6]) + 3f, maxOf(pts[1], pts[3], pts[5], pts[7]) + 3f,
            )
            canvas.save()
            canvas.clipRect(rect)
            canvas.drawColor(0, PorterDuff.Mode.CLEAR)
            canvas.clipRect(pageClip)
            canvas.concat(matrix)
            strokeRenderer.draw(canvas, inProgress, matrix)
            canvas.restore()
            inProgress.resetUpdatedRegion()
            region.reset()
        }

        private val committing = InProgressStroke()
        private val noPrediction = MutableStrokeInputBatch()

        override fun onDrawMultiBufferedLayer(canvas: Canvas, bufferWidth: Int, bufferHeight: Int, params: Collection<FrontOp>) {
            // params = every op sent since the last commit, i.e. the whole stroke that just ended.
            InkStats.sceneFrames++
            val finish = params.lastOrNull { it is FrontOp.Finish } as FrontOp.Finish?
            try {
                if (finish != null) replayAndCommit(params, finish)
            } catch (t: Throwable) {
                InkStats.lastError = "commit: ${t.javaClass.simpleName}: ${t.message}"
                android.util.Log.e("InkCanvasView", "stroke commit failed", t)
            }
            scene.draw(canvas, viewport.state)
        }

        /** Rebuilds the final stroke from the real inputs (no prediction) and hands it to the model. */
        private fun replayAndCommit(params: Collection<FrontOp>, finish: FrontOp.Finish) {
            var started = false
            for (op in params) {
                when (op) {
                    is FrontOp.Start -> {
                        committing.start(op.brush)
                        started = true
                    }
                    is FrontOp.Inputs -> if (started) {
                        try { committing.enqueueInputs(op.real, noPrediction) } catch (_: IllegalArgumentException) {}
                    }
                    is FrontOp.Replace -> if (started) {
                        committing.start(committing.brush!!)
                        try { committing.enqueueInputs(op.batch, noPrediction) } catch (_: IllegalArgumentException) {}
                    }
                    else -> Unit
                }
            }
            if (!started) return
            committing.finishInput()
            committing.updateShape()
            if (committing.getInputCount() > 0) {
                finish.onDone(committing.toImmutable())
                InkStats.strokesSaved++
            }
        }

        override fun onFrontBufferedLayerRenderComplete(
            frontBufferedLayerSurfaceControl: SurfaceControlCompat,
            transaction: SurfaceControlCompat.Transaction,
        ) {
            frameRate.applyTo(transaction, frontBufferedLayerSurfaceControl)
        }

        override fun onMultiBufferedLayerRenderComplete(
            frontBufferedLayerSurfaceControl: SurfaceControlCompat,
            multiBufferedLayerSurfaceControl: SurfaceControlCompat,
            transaction: SurfaceControlCompat.Transaction,
        ) {
            frameRate.applyTo(transaction, multiBufferedLayerSurfaceControl)
        }
    }

    private var front: LiveSurface? = null

    /** Called when the low-latency path turned out not to work and we fell back. */
    var onBackendFallback: (() -> Unit)? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        front = if (LowLatencySupport.shouldUseFrontBuffer(context)) FrontBufferSurface(this, frontCallback)
        else FallbackSurface(this, frontCallback)
        InkStats.backend = front?.name ?: "-"
        InkStats.frontValid = front?.isValid == true
        quality.frameBudgetNanos = frameRate.frameBudgetNanos
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        viewport.onSize(w, h)
        onZoomChanged?.invoke(viewport.zoomPercent)
        requestScene()
    }

    // RenderBackend
    override fun renderFront(op: FrontOp) {
        InkStats.frontOps++
        InkStats.frontValid = front?.isValid == true
        front?.renderFront(op)
        if (op is FrontOp.Start && front is FrontBufferSurface) armWatchdog()
    }

    /**
     * Second safety net: if the front buffer never draws a started stroke, remember that this
     * device can't do it and switch to the compatibility renderer.
     */
    private fun armWatchdog() {
        val drawsAtStart = InkStats.frontDraws
        postDelayed({
            if (front is FrontBufferSurface && InkStats.frontDraws == drawsAtStart) {
                InkStats.lastError = "front buffer stalled → compatibility renderer"
                LowLatencySupport.markBroken(context)
                front?.release()
                front = FallbackSurface(this, frontCallback)
                InkStats.backend = front?.name ?: "-"
                if (drawing) cancelStroke()
                requestScene()
                onBackendFallback?.invoke()
            }
        }, 800)
    }
    override fun commit() {
        InkStats.commits++
        front?.commit()
    }
    override fun renderScene() { front?.renderScene() }
    override fun cancelFront() { front?.cancel() }
    override fun release() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        frameRate.release()
        front?.release()
        front = null
    }

    // ---------------- VSync-driven scene frames ----------------

    private var framePending = false
    private var sceneDirtyWhileDrawing = false

    /** Coalesces any number of requests into one scene render on the next VSync. Any thread. */
    fun requestScene() {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            post { requestScene() }
            return
        }
        if (frontActive) {
            // Never replace the front layer mid-stroke; the stroke commit will redraw anyway.
            sceneDirtyWhileDrawing = true
            return
        }
        if (framePending) return
        framePending = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        framePending = false
        val animating = stepAnimations(frameTimeNanos)
        val st = viewport.state
        val prev = lastReportedState
        if (prev != null && (prev.tx != st.tx || prev.ty != st.ty || prev.scale != st.scale)) {
            onViewportMoved?.invoke(viewport.currentPage() + 1, doc.pages.size)
        }
        lastReportedState = st
        if (!frontActive) renderScene()
        if (animating) requestScene()
    }

    // ---------------- fling + animated zoom (delta-time based) ----------------

    private val scroller = OverScroller(context)
    private var zoomAnimStart = 0L
    private var zoomAnimFrom: ViewState? = null
    private var zoomAnimTarget = 0f
    private var zoomAnimFx = 0f
    private var zoomAnimFy = 0f

    private fun stepAnimations(frameTimeNanos: Long): Boolean {
        var running = false
        if (!scroller.isFinished && scroller.computeScrollOffset()) {
            viewport.setTranslation(scroller.currX.toFloat(), scroller.currY.toFloat())
            running = true
            frameRate.onActivity()
        }
        settleFrom?.let { from ->
            val to = settleTo!!
            val t = ((frameTimeNanos - settleStart) / SETTLE_NANOS.toFloat()).coerceIn(0f, 1f)
            val e = 1f - (1f - t) * (1f - t) * (1f - t)
            viewport.setStateUnchecked(from.copy(tx = from.tx + (to.tx - from.tx) * e, ty = from.ty + (to.ty - from.ty) * e))
            frameRate.onActivity()
            if (t >= 1f) settleFrom = null else running = true
        }
        zoomAnimFrom?.let { from ->
            val t = ((frameTimeNanos - zoomAnimStart) / ZOOM_ANIM_NANOS.toFloat()).coerceIn(0f, 1f)
            val eased = 1f - (1f - t) * (1f - t) * (1f - t)
            viewport.setScaleAnimated(zoomAnimTarget, zoomAnimFx, zoomAnimFy, eased, from)
            onZoomChanged?.invoke(viewport.zoomPercent)
            frameRate.onActivity()
            if (t >= 1f) {
                zoomAnimFrom = null
                scene.lockedLevel = null
            } else running = true
        }
        return running
    }

    private var settleFrom: ViewState? = null
    private var settleTo: ViewState? = null
    private var settleStart = 0L

    private fun animateZoomTo(target: Float, fx: Float, fy: Float) {
        scroller.forceFinished(true)
        zoomAnimFrom = viewport.state
        zoomAnimTarget = target.coerceIn(viewport.minScale, viewport.maxScale)
        zoomAnimFx = fx
        zoomAnimFy = fy
        zoomAnimStart = System.nanoTime()
        scene.lockedLevel = TileCache.levelFor(viewport.state.scale)
        requestScene()
    }

    // ---------------- gestures (fingers) ----------------

    private var stylusSeen = false
    private var pinching = false

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            pinching = true
            viewport.loose = true
            settleFrom = null
            scroller.forceFinished(true)
            zoomAnimFrom = null
            scene.lockedLevel = TileCache.levelFor(viewport.state.scale)
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            viewport.zoomBy(detector.scaleFactor, detector.focusX, detector.focusY)
            onZoomChanged?.invoke(viewport.zoomPercent)
            frameRate.onActivity()
            requestScene()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            pinching = false
            // Pinch over: spring the few rubber-band pixels back into the normal bounds.
            viewport.loose = false
            val target = viewport.settled()
            if (target != viewport.state) {
                settleFrom = viewport.state
                settleTo = target
                settleStart = System.nanoTime()
            }
            // Gesture over: unlock so sharp tiles for the final zoom get rendered.
            scene.lockedLevel = null
            requestScene()
        }
    }).apply { isQuickScaleEnabled = false }

    private val tapDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            val fit = viewport.fit
            val target = if (viewport.state.scale < fit * 1.6f) fit * 2.2f else fit
            animateZoomTo(target, e.x, e.y)
            return true
        }
    })

    private var lastPanX = 0f
    private var lastPanY = 0f
    private var panPointerCount = 0
    /** Set once a pinch happened in this touch sequence: lifting after a pinch never flings. */
    private var pinchedThisGesture = false
    // Recent focal-point samples (time ms, x, y) for the release velocity. The focal point (the
    // centre of all fingers) is what the page follows, so it, not one finger, sets the fling.
    private val panT = LongArray(8)
    private val panX = FloatArray(8)
    private val panY = FloatArray(8)
    private var panN = 0

    private fun resetPanSamples() { panN = 0 }

    private fun addPanSample(t: Long, x: Float, y: Float) {
        val i = panN % panT.size
        panT[i] = t; panX[i] = x; panY[i] = y
        panN++
    }

    /** Focal velocity in px/s over the last ~100 ms, or null if there's too little data. */
    private fun panVelocity(now: Long): FloatArray? {
        val count = minOf(panN, panT.size)
        if (count < 2) return null
        val last = (panN - 1) % panT.size
        if (now - panT[last] > 60) return null // fingers rested before lifting: no fling
        var first = last
        for (k in 1 until count) {
            val i = ((panN - 1 - k) % panT.size + panT.size) % panT.size
            if (panT[last] - panT[i] > 100) break
            first = i
        }
        val dt = (panT[last] - panT[first]).toFloat()
        if (dt < 8f) return null
        return floatArrayOf((panX[last] - panX[first]) * 1000f / dt, (panY[last] - panY[first]) * 1000f / dt)
    }

    private fun handleFingers(ev: MotionEvent) {
        tapDetector.onTouchEvent(ev)
        scaleDetector.onTouchEvent(ev)
        if (pinching) pinchedThisGesture = true
        val count = ev.pointerCount
        var fx = 0f
        var fy = 0f
        val skip = if (ev.actionMasked == MotionEvent.ACTION_POINTER_UP) ev.actionIndex else -1
        var n = 0
        for (i in 0 until count) {
            if (i == skip) continue
            fx += ev.getX(i); fy += ev.getY(i); n++
        }
        if (n == 0) return
        fx /= n; fy /= n

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                // A new touch during the settle glide: finish it at once so pans start in bounds.
                settleTo?.let { if (settleFrom != null) viewport.setState(it) }
                settleFrom = null
                pinchedThisGesture = false
                resetPanSamples()
                addPanSample(ev.eventTime, fx, fy)
                lastPanX = fx; lastPanY = fy; panPointerCount = n
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                // The focal point jumps when a finger lands or lifts: restart the samples.
                lastPanX = fx; lastPanY = fy; panPointerCount = n
                resetPanSamples()
                addPanSample(ev.eventTime, fx, fy)
            }
            MotionEvent.ACTION_MOVE -> {
                if (n != panPointerCount) {
                    lastPanX = fx; lastPanY = fy; panPointerCount = n
                    resetPanSamples()
                }
                viewport.panBy(fx - lastPanX, fy - lastPanY)
                lastPanX = fx; lastPanY = fy
                addPanSample(ev.eventTime, fx, fy)
                frameRate.onActivity()
                requestScene()
            }
            MotionEvent.ACTION_UP -> {
                val v = if (pinchedThisGesture || pinching) null else panVelocity(ev.eventTime)
                if (v != null && (abs(v[0]) > FLING_MIN_PX_S || abs(v[1]) > FLING_MIN_PX_S)) {
                    val s = viewport.state
                    val range = viewport.scrollRange()
                    scroller.fling(
                        s.tx.toInt(), s.ty.toInt(), v[0].toInt(), v[1].toInt(),
                        range[0], range[1], range[2], range[3],
                    )
                    requestScene()
                }
                resetPanSamples()
            }
            MotionEvent.ACTION_CANCEL -> resetPanSamples()
        }
    }

    // ---------------- pen input ----------------

    private var drawing = false

    /**
     * True only while the live (front) layer holds an unfinished stroke. The eraser and lasso
     * drag don't use it, so the scene keeps redrawing every frame while they run (live erasing).
     */
    private val frontActive: Boolean
        get() = drawing && (strokeTool != Tool.ERASER) && !(strokeTool == Tool.LASSO && dragMode)
    private var drawingPointerId = -1
    private var strokePage: Page? = null
    private val screenToPage = Matrix()
    private val pageToScreen = Matrix()
    private var strokeTool = Tool.FOUNTAIN
    private var strokeToolType = InputToolType.STYLUS
    private var strokeDownTime = 0L
    private var lastT = -1L
    private var lastX = Float.NaN
    private var lastY = Float.NaN
    private val mapped = FloatArray(2)
    private var snapped = false
    private var currentBrush: Brush? = null

    // Points kept on the UI thread for shape recognition / lasso (page units).
    private var xs = FloatArray(512)
    private var ys = FloatArray(512)
    private var count = 0

    // Hold-to-snap detection.
    private var holdAnchorX = 0f
    private var holdAnchorY = 0f
    private val holdRunnable = Runnable { trySnapShape() }

    // Eraser state.
    private var eraseLastX = 0f
    private var eraseLastY = 0f

    // Lasso drag state.
    private var dragMode = false
    private var dragStartX = 0f
    private var dragStartY = 0f

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            // Deliver every input sample as soon as it arrives instead of once per frame.
            requestUnbufferedDispatch(ev)
        }
        val idx = ev.actionIndex
        val toolType = ev.getToolType(idx)
        InkStats.touches++
        InkStats.lastAction = MotionEvent.actionToString(ev.actionMasked).removePrefix("ACTION_")
        InkStats.lastTool = InkStats.toolName(toolType)
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        if (isStylus && !stylusSeen) {
            stylusSeen = true
            InkStats.stylusSeen = true
            onStylusDetected?.invoke()
        }

        if (drawing) {
            handleDrawing(ev)
            return true
        }

        val pointerDown = ev.actionMasked == MotionEvent.ACTION_DOWN
        // "Finger drawing" on = one finger always writes (two fingers pan/zoom), even on tablets
        // that also have a pen. Unknown tool types (some digitizers) count as a finger.
        val isFinger = toolType == MotionEvent.TOOL_TYPE_FINGER || toolType == MotionEvent.TOOL_TYPE_UNKNOWN
        if (pointerDown && (isStylus || (toolState.fingerDraws && isFinger))) {
            if (beginDrawing(ev)) return true
        }
        handleFingers(ev)
        return true
    }

    private fun beginDrawing(ev: MotionEvent): Boolean {
        val s = viewport.state
        val dx = s.screenToDocX(ev.x)
        val dy = s.screenToDocY(ev.y)
        val page = doc.pageAt(dx, dy) ?: run { InkStats.noPage++; return false }
        InkStats.drawStarts++
        scroller.forceFinished(true)
        zoomAnimFrom = null

        drawing = true
        InkStats.drawing = true
        drawingPointerId = ev.getPointerId(0)
        strokePage = page
        s.pageToScreen(doc, page, pageToScreen)
        pageToScreen.invert(screenToPage)
        strokeDownTime = ev.eventTime
        lastT = -1L; lastX = Float.NaN; lastY = Float.NaN
        count = 0
        snapped = false
        frameRate.onActivity()

        val tt = ev.getToolType(0)
        strokeToolType = when (tt) {
            MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER -> InputToolType.STYLUS
            MotionEvent.TOOL_TYPE_MOUSE -> InputToolType.MOUSE
            else -> InputToolType.TOUCH
        }
        // The stylus eraser end (or side button) erases whatever tool is selected.
        val buttonErase = tt == MotionEvent.TOOL_TYPE_ERASER || (ev.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        strokeTool = if (buttonErase) Tool.ERASER else toolState.tool

        when (strokeTool) {
            Tool.ERASER -> {
                scene.interacting = true
                map(ev.x, ev.y)
                eraseLastX = mapped[0]; eraseLastY = mapped[1]
                eraseAt(ev.x, ev.y)
            }
            Tool.LASSO -> {
                val sel = editor.selection.value
                map(ev.x, ev.y)
                if (sel != null && sel.page === page && sel.bounds.inset(8f).contains(mapped[0], mapped[1])) {
                    dragStartX = mapped[0]; dragStartY = mapped[1]
                    dragMode = true
                    editor.liftSelection { lifted ->
                        post {
                            if (dragMode) {
                                scene.overlay = scene.overlay.copy(floating = lifted.items, selectionPage = lifted.page.index, selectionBounds = lifted.bounds)
                                requestSceneNow()
                            }
                        }
                    }
                } else {
                    editor.clearSelection()
                    scene.overlay = Overlay()
                    currentBrush = Brushes.lasso
                    renderFront(FrontOp.Start(Brushes.lasso, Matrix(pageToScreen), pageRect = pageScreenRect(page)))
                    addInputs(ev)
                }
            }
            else -> {
                val brush = Brushes.create(strokeTool, toolState.color, toolState.size)
                currentBrush = brush
                val highlighter = strokeTool == Tool.HIGHLIGHTER
                val compat = front is FallbackSurface
                val liveBrush = if (highlighter && !compat) {
                    // The front-buffer layer can't multiply; show it see-through while drawing.
                    brush.copyWithColorIntArgb(colorIntArgb = (brush.colorIntArgb and 0x00FFFFFF) or 0x73000000)
                } else brush
                renderFront(FrontOp.Start(brush, Matrix(pageToScreen), liveBrush, liveMultiply = highlighter && compat, pageRect = pageScreenRect(page)))
                straightLine = highlighter && toolState.highlightStraight
                if (straightLine) {
                    map(ev.x, ev.y)
                    straightX = mapped[0]; straightY = mapped[1]
                    xs[0] = straightX; ys[0] = straightY; count = 1
                } else {
                    predictor.record(ev)
                    addInputs(ev)
                    if (toolState.shapeSnap) armHold(ev.x, ev.y)
                }
            }
        }
        return true
    }

    private fun handleDrawing(ev: MotionEvent) {
        val pIndex = ev.findPointerIndex(drawingPointerId)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (pIndex < 0) return
                frameRate.onActivity()
                when (strokeTool) {
                    Tool.ERASER -> eraseAt(ev.getX(pIndex), ev.getY(pIndex))
                    Tool.LASSO -> if (dragMode) dragTo(ev) else if (currentBrush != null) addInputs(ev)
                    else -> if (straightLine) {
                        straightTo(ev.getX(pIndex), ev.getY(pIndex), ev.eventTime)
                    } else if (!snapped) {
                        predictor.record(ev)
                        addInputs(ev)
                        if (toolState.shapeSnap) checkHold(ev.getX(pIndex), ev.getY(pIndex))
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Second finger while finger-drawing = the user wants to zoom/pan, not draw.
                if (strokeToolType == InputToolType.TOUCH && ev.eventTime - strokeDownTime < 250) {
                    if (strokeTool == Tool.ERASER) {
                        editor.cancelErase()
                        scene.clearEraseTrails()
                        strokeTool = Tool.FOUNTAIN // so cancelStroke doesn't commit the gesture
                    }
                    cancelStroke()
                    handleFingers(ev)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (ev.actionMasked == MotionEvent.ACTION_POINTER_UP && ev.getPointerId(ev.actionIndex) != drawingPointerId) return
                // Palm rejection: the system flags touches it decided were a palm.
                if ((ev.flags and MotionEvent.FLAG_CANCELED) != 0) cancelStroke() else finishStroke(ev)
            }
            MotionEvent.ACTION_CANCEL -> cancelStroke()
        }
    }

    private fun map(x: Float, y: Float) {
        mapped[0] = x; mapped[1] = y
        screenToPage.mapPoints(mapped)
    }

    /** Feeds all historical samples + current sample (real) and the predictor's guess (predicted). */
    private fun addInputs(ev: MotionEvent) {
        val p = ev.findPointerIndex(drawingPointerId).coerceAtLeast(0)
        val real = MutableStrokeInputBatch()
        for (h in 0 until ev.historySize) {
            appendSample(
                real, ev.getHistoricalX(p, h), ev.getHistoricalY(p, h), ev.getHistoricalEventTime(h),
                ev.getHistoricalPressure(p, h), ev.getHistoricalAxisValue(MotionEvent.AXIS_TILT, p, h),
                ev.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, p, h), record = true,
            )
        }
        appendSample(
            real, ev.getX(p), ev.getY(p), ev.eventTime, ev.getPressure(p),
            ev.getAxisValue(MotionEvent.AXIS_TILT, p), ev.getAxisValue(MotionEvent.AXIS_ORIENTATION, p), record = true,
        )

        val predicted = MutableStrokeInputBatch()
        if (strokeTool != Tool.LASSO) {
            predictor.predict()?.let { pe ->
                val savedT = lastT; val savedX = lastX; val savedY = lastY
                val pp = 0
                for (h in 0 until pe.historySize) {
                    appendSample(
                        predicted, pe.getHistoricalX(pp, h), pe.getHistoricalY(pp, h), pe.getHistoricalEventTime(h),
                        pe.getHistoricalPressure(pp, h), pe.getHistoricalAxisValue(MotionEvent.AXIS_TILT, pp, h),
                        pe.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, pp, h), record = false,
                    )
                }
                appendSample(
                    predicted, pe.getX(pp), pe.getY(pp), pe.eventTime, pe.getPressure(pp),
                    pe.getAxisValue(MotionEvent.AXIS_TILT, pp), pe.getAxisValue(MotionEvent.AXIS_ORIENTATION, pp), record = false,
                )
                lastT = savedT; lastX = savedX; lastY = savedY
                pe.recycle()
            }
        }
        if (real.size == 0 && predicted.size == 0) return
        renderFront(FrontOp.Inputs(real, predicted, (lastT).coerceAtLeast(0L)))
    }

    private fun appendSample(
        batch: MutableStrokeInputBatch, sx: Float, sy: Float, eventTime: Long,
        pressure: Float, tilt: Float, orientation: Float, record: Boolean,
    ) {
        map(sx, sy)
        val x = mapped[0]
        val y = mapped[1]
        // Ink requires non-decreasing time and no exact duplicates.
        val t = (eventTime - strokeDownTime).coerceAtLeast(if (lastT < 0) 0 else lastT)
        if (x == lastX && y == lastY && t == lastT) return
        val stylus = strokeToolType == InputToolType.STYLUS
        var orient = orientation
        if (orient < 0f) orient += (2 * PI).toFloat()
        try {
            batch.add(
                strokeToolType, x, y, t, Brushes.STROKE_UNIT_CM,
                pressure.coerceIn(0f, 1f),
                if (stylus) tilt.coerceIn(0f, (PI / 2).toFloat()) else StrokeInput.NO_TILT,
                if (stylus) orient.coerceIn(0f, (2 * PI).toFloat() - 1e-4f) else StrokeInput.NO_ORIENTATION,
            )
        } catch (_: IllegalArgumentException) {
            return // a sample Ink rejects (e.g. out-of-order) is simply skipped
        }
        lastT = t; lastX = x; lastY = y
        if (record) {
            if (count == xs.size) { xs = xs.copyOf(count * 2); ys = ys.copyOf(count * 2) }
            xs[count] = x; ys[count] = y; count++
        }
    }

    private fun finishStroke(ev: MotionEvent) {
        removeCallbacks(holdRunnable)
        val page = strokePage
        when (strokeTool) {
            Tool.ERASER -> {
                editor.endErase()
                scene.overlay = scene.overlay.copy(eraserRadiusPx = 0f)
                endDrawing()
                requestScene()
            }
            Tool.LASSO -> {
                if (dragMode) {
                    map(ev.x, ev.y)
                    val dx = mapped[0] - dragStartX
                    val dy = mapped[1] - dragStartY
                    dragMode = false
                    editor.dropSelection(dx, dy) {
                        post {
                            scene.overlay = Overlay()
                            requestScene()
                        }
                    }
                    endDrawing()
                } else {
                    if (snapped.not()) addInputs(ev)
                    renderFront(FrontOp.Cancel)
                    commit()
                    endDrawing()
                    if (page != null && count >= 3) {
                        val poly = FloatArray(count * 2)
                        for (i in 0 until count) { poly[2 * i] = xs[i]; poly[2 * i + 1] = ys[i] }
                        editor.select(page, poly)
                    }
                }
            }
            else -> {
                if (straightLine) straightTo(ev.x, ev.y, ev.eventTime) else if (!snapped) addInputs(ev)
                val tool = strokeTool
                val color = toolState.color
                val size = toolState.size
                renderFront(FrontOp.Finish { stroke ->
                    // Render thread: into the model before the commit frame draws the scene.
                    if (page != null) {
                        val id = NoteDocument.nextId()
                        val item = InkItem(id, id, tool, color, size, stroke)
                        editor.commitStroke(page, item)
                        // Keep drawing it on top until its tiles are re-rendered: no end-of-stroke blink.
                        scene.addPending(page, item, page.version)
                    }
                })
                commit()
                endDrawing()
            }
        }
    }

    private fun cancelStroke() {
        removeCallbacks(holdRunnable)
        if (strokeTool == Tool.ERASER) editor.endErase()
        if (dragMode) editor.dropSelection(0f, 0f) { post { scene.overlay = Overlay(); requestScene() } }
        dragMode = false
        renderFront(FrontOp.Cancel)
        commit()
        endDrawing()
    }

    private fun endDrawing() {
        drawing = false
        scene.interacting = false
        InkStats.drawing = false
        drawingPointerId = -1
        currentBrush = null
        if (sceneDirtyWhileDrawing) {
            sceneDirtyWhileDrawing = false
            requestScene()
        }
    }

    private fun requestSceneNow() {
        if (!frontActive) renderScene() else sceneDirtyWhileDrawing = true
    }

    // ---------------- eraser ----------------

    private var eraseSeq = 0L

    init {
        editor.onEraseApplied = { page, seq, version -> scene.markEraseApplied(page, seq, version) }
    }

    private fun eraseAt(sx: Float, sy: Float) {
        val page = strokePage ?: return
        map(sx, sy)
        val radius = toolState.sizeOf(Tool.ERASER) / 2f // size = diameter; the ring shows exactly what is erased
        val seq = ++eraseSeq
        editor.erase(page, eraseLastX, eraseLastY, mapped[0], mapped[1], radius, toolState.eraserMode, seq)
        // Precise eraser feedback without waiting for tiles: paint paper over the swept area now.
        if (toolState.eraserMode == com.badnotes.ink.model.EraserMode.PRECISE) {
            scene.addEraseTrail(page, eraseLastX, eraseLastY, mapped[0], mapped[1], radius, seq)
        }
        eraseLastX = mapped[0]; eraseLastY = mapped[1]
        scene.overlay = scene.overlay.copy(eraserX = sx, eraserY = sy, eraserRadiusPx = radius * viewport.state.scale)
        // The eraser does not use the front layer, so the scene can refresh during the gesture.
        if (framePending.not()) {
            framePending = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private fun dragTo(ev: MotionEvent) {
        map(ev.x, ev.y)
        scene.overlay = scene.overlay.copy(floatDx = mapped[0] - dragStartX, floatDy = mapped[1] - dragStartY)
        if (!framePending) {
            framePending = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private fun pageScreenRect(page: Page): RectF =
        RectF(0f, 0f, page.width, page.height).also { pageToScreen.mapRect(it) }

    // ---------------- straight highlighter ----------------

    private var straightLine = false
    private var straightX = 0f
    private var straightY = 0f

    /** Redraws the live highlighter as one straight segment from the start point to the pen. */
    private fun straightTo(sx: Float, sy: Float, eventTime: Long) {
        map(sx, sy)
        val x = mapped[0]
        val y = mapped[1]
        if (x == straightX && y == straightY) return
        val t = (eventTime - strokeDownTime).coerceAtLeast(1L)
        val batch = MutableStrokeInputBatch()
        try {
            batch.add(strokeToolType, straightX, straightY, 0L, Brushes.STROKE_UNIT_CM, 0.5f)
            batch.add(strokeToolType, x, y, t, Brushes.STROKE_UNIT_CM, 0.5f)
        } catch (_: IllegalArgumentException) {
            return
        }
        xs[1] = x; ys[1] = y; count = 2
        renderFront(FrontOp.Replace(batch))
    }

    // ---------------- shape snapping ----------------

    private fun armHold(x: Float, y: Float) {
        holdAnchorX = x; holdAnchorY = y
        removeCallbacks(holdRunnable)
        postDelayed(holdRunnable, HOLD_MS)
    }

    private fun checkHold(x: Float, y: Float) {
        if (abs(x - holdAnchorX) > HOLD_SLOP_PX || abs(y - holdAnchorY) > HOLD_SLOP_PX) armHold(x, y)
    }

    private fun trySnapShape() {
        if (!drawing || snapped || count < 4) return
        val brush = currentBrush ?: return
        val shape = ShapeRecognizer.recognize(xs, ys, count) ?: return
        snapped = true
        val stroke = StrokeOps.synthetic(brush, shape.points, strokeToolType, 0.6f)
        val batch = MutableStrokeInputBatch().add(stroke.inputs)
        renderFront(FrontOp.Replace(batch))
        onShapeSnapped?.invoke(shape.kind.name.lowercase())
    }

    /** Zoom button: fit width ↔ 200%, animated around the screen centre. */
    fun toggleZoom() {
        val fit = viewport.fit
        val target = if (viewport.state.scale < fit * 1.6f) fit * 2f else fit
        animateZoomTo(target, width / 2f, height / 2f)
    }

    /** Shows the lasso selection box (called by the editor screen when the selection changes). */
    fun showSelection(sel: Selection?) {
        if (dragMode) return
        scene.overlay = if (sel == null) Overlay() else Overlay(selectionPage = sel.page.index, selectionBounds = sel.bounds)
        requestScene()
    }

    // Allows Compose to redraw when tools/overlay change.
    fun refresh() = requestScene()

    companion object {
        private const val ZOOM_ANIM_NANOS = 260_000_000L
        private const val SETTLE_NANOS = 180_000_000L
        private const val FLING_MIN_PX_S = 400f
        private const val HOLD_MS = 550L
        private const val HOLD_SLOP_PX = 6f
    }
}
