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
import com.badnotes.ink.engine.StrokeOps
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.PenParams
import com.badnotes.ink.model.PenSettings
import com.badnotes.ink.model.Tool
import com.badnotes.ink.model.ToolState
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.abs
import kotlin.math.pow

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
        /** Highlighter: the page whose ink stays on top of the live stroke (punched out of it). */
        val underInkOf: Page? = null,
        /**
         * A stroke in the Zoom Window's panel shows live on the page in the main view too: the
         * same ink drawn again with this matrix, clipped to [mirrorRect].
         */
        val mirror: Matrix? = null,
        val mirrorRect: RectF? = null,
    ) : FrontOp
    class Inputs(val real: MutableStrokeInputBatch, val predicted: MutableStrokeInputBatch, val timeMs: Long) : FrontOp
    class Replace(val batch: MutableStrokeInputBatch) : FrontOp
    /** Draw and hold: the live layer shows exactly the shape that will be placed (not ink). */
    class ShapePreview(val shape: com.badnotes.ink.model.ShapeItem) : FrontOp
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

    /**
     * The pen touched off the selection while the Lasso is only there because an object was held:
     * back to the tool from before (returned), or null if the Lasso was picked by hand.
     */
    var onLeaveHeldLasso: (() -> Tool?)? = null
    var onZoomChanged: ((Int) -> Unit)? = null

    /** Pan/zoom moved the view: current page (1-based) and page count, for the page label. */
    var onViewportMoved: ((page: Int, total: Int) -> Unit)? = null
    private var lastReportedState: ViewState? = null
    var onStylusDetected: (() -> Unit)? = null
    var onShapeSnapped: ((String) -> Unit)? = null

    /**
     * Open the text field: for a text box or sticky note tapped (to edit), or the Text tool
     * tapped on empty page (new box at x, y).
     */
    var onEditText: ((page: Page, item: com.badnotes.ink.model.PageObject?, x: Float, y: Float) -> Unit)? = null

    /** An erase gesture ended (for "Back to last tool after erasing"). */
    var onEraseEnd: (() -> Unit)? = null

    /** Sticky tool tapped on the page (not on a note): place a new note at (x, y). */
    var onPlaceSticky: ((page: Page, x: Float, y: Float) -> Unit)? = null

    /** A finger hold with a pen tool selected an object: the screen switches to the Lasso. */
    var onObjectHeld: (() -> Unit)? = null

    /** A recording playing back with its ink (Real-time reveal / Spotlight), or null. */
    var playback: PlaybackDriver? = null
    /** Where the recording playing is (ms), or null when none is. */
    var playbackPosition: (() -> Long?)? = null
    /** True while it plays (not paused): frames keep coming. */
    var playbackRunning: () -> Boolean = { false }

    private val frameRate = FrameRateController(this)
    private val predictor = MotionEventPredictor.newInstance(this)

    // ---------------- front buffer (render thread state) ----------------

    private val frontCallback = object : CanvasFrontBufferedRenderer.Callback<FrontOp> {
        private val inProgress = InProgressStroke()
        private val strokeRenderer = CanvasStrokeRenderer.create(com.badnotes.ink.engine.PencilGrain)
        private val matrix = Matrix()
        private val pageClip = RectF()
        private val mirror = Matrix()
        private val mirrorClip = RectF()
        private var mirrored = false
        private val region = BoxAccumulator()
        private val rect = RectF()
        private val pts = FloatArray(8)
        private var active = false
        /** The live stroke was replaced by a finished one (straight line, snapped shape, box). */
        private var replaced = false
        private var underInkOf: Page? = null

        /** Live highlighter: clear it where ink lies above it, so the ink looks on top from the start. */
        private fun punchInk(canvas: Canvas, m: Matrix, l: Float, t: Float, r: Float, b: Float) {
            val page = underInkOf ?: return
            val area = com.badnotes.ink.model.Bounds(l - 1f, t - 1f, r + 1f, b + 1f)
            com.badnotes.ink.render.PageRenderer.punchOut(canvas, com.badnotes.ink.render.PageRenderer.inkAbove(page, area), m, area)
        }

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
                    mirrored = param.mirror != null && param.mirrorRect != null && !param.mirrorRect.isEmpty
                    if (mirrored) { mirror.set(param.mirror!!); mirrorClip.set(param.mirrorRect!!) }
                    underInkOf = param.underInkOf
                    active = true
                    replaced = false
                }
                // Nothing follows a replace today; a finished stroke would refuse more inputs.
                is FrontOp.Inputs -> if (active && !replaced) {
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
                    // Finished, like the saved stroke (replayAndCommit): unfinished, the smoothing
                    // sometimes stopped short of the end for a frame (a tape turned while held
                    // blinked to half its length).
                    inProgress.finishInput()
                    replaced = true
                    inProgress.updateShape()
                    inProgress.populateUpdatedRegion(region)
                    val whole = region.box
                    inProgress.resetUpdatedRegion()
                    drawWhole(canvas, matrix, pageClip, whole)
                    if (mirrored) drawWhole(canvas, mirror, mirrorClip, whole)
                    region.reset()
                }
                is FrontOp.ShapePreview -> if (active) {
                    canvas.drawColor(0, PorterDuff.Mode.CLEAR)
                    canvas.save()
                    canvas.clipRect(pageClip)
                    canvas.concat(matrix)
                    param.shape.draw(canvas)
                    canvas.restore()
                    if (mirrored) {
                        canvas.save()
                        canvas.clipRect(mirrorClip)
                        canvas.concat(mirror)
                        param.shape.draw(canvas)
                        canvas.restore()
                    }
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
            drawRegion(canvas, matrix, pageClip, box, clearOutside = !mirrored)
            if (mirrored) drawRegion(canvas, mirror, mirrorClip, box, clearOutside = false)
            inProgress.resetUpdatedRegion()
            region.reset()
        }

        /**
         * Redraws the changed part [box] (stroke units) of the live stroke seen through [m].
         * With a mirror the clearing stays inside [clip], so one view never wipes the other's ink.
         */
        private fun drawRegion(canvas: Canvas, m: Matrix, clip: RectF, box: androidx.ink.geometry.Box, clearOutside: Boolean) {
            pts[0] = box.xMin; pts[1] = box.yMin; pts[2] = box.xMax; pts[3] = box.yMin
            pts[4] = box.xMin; pts[5] = box.yMax; pts[6] = box.xMax; pts[7] = box.yMax
            m.mapPoints(pts)
            rect.set(
                minOf(pts[0], pts[2], pts[4], pts[6]) - 3f, minOf(pts[1], pts[3], pts[5], pts[7]) - 3f,
                maxOf(pts[0], pts[2], pts[4], pts[6]) + 3f, maxOf(pts[1], pts[3], pts[5], pts[7]) + 3f,
            )
            canvas.save()
            canvas.clipRect(rect)
            if (!clearOutside) canvas.clipRect(clip)
            canvas.drawColor(0, PorterDuff.Mode.CLEAR)
            if (clearOutside) canvas.clipRect(clip)
            canvas.concat(m)
            strokeRenderer.draw(canvas, inProgress, m)
            punchInk(canvas, m, box.xMin, box.yMin, box.xMax, box.yMax)
            canvas.restore()
        }

        /** The whole live stroke seen through [m] (after a replace). */
        private fun drawWhole(canvas: Canvas, m: Matrix, clip: RectF, whole: androidx.ink.geometry.Box?) {
            canvas.save()
            canvas.clipRect(clip)
            canvas.concat(m)
            strokeRenderer.draw(canvas, inProgress, m)
            if (whole != null) punchInk(canvas, m, whole.xMin, whole.yMin, whole.xMax, whole.yMax)
            canvas.restore()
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
            if (!firstFrameDrawn && viewport.state.width > 0) {
                firstFrameDrawn = true
                post { onFirstFrame?.invoke() }
            }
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

    /**
     * The page (0-based) to open on: applied when the view gets its size, before anything is
     * drawn, so the note doesn't show page 1 first and then jump.
     */
    var startPage = -1

    /** The first frame with the pages in it was drawn (main thread): the screen can show. */
    var onFirstFrame: (() -> Unit)? = null
    @Volatile private var firstFrameDrawn = false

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
        // Two pages side by side only fit a wide screen: turning the tablet can change the layout.
        val page = if (oldw > 0) viewport.currentPage() else -1
        val before = doc.mode
        doc.setMode(layoutFor(w))
        viewport.onSize(w, h)
        val start = startPage
        startPage = -1
        if (oldw <= 0 && start in 1 until doc.pages.size) {
            viewport.stateForPage(start)?.let { viewport.setState(it) }
            onViewportMoved?.invoke(viewport.currentPage() + 1, doc.pages.size)
        }
        if (page >= 0) {
            // A new layout starts at 100% on the same page.
            if (doc.mode != before) viewport.setState(viewport.state.copy(scale = viewport.fit))
            viewport.stateForPage(page)?.let { viewport.setState(it) }
        }
        onZoomChanged?.invoke(viewport.zoomPercent)
        requestScene()
    }

    // RenderBackend
    override fun renderFront(op: FrontOp) {
        InkStats.frontOps++
        InkStats.frontValid = front?.isValid == true
        front?.renderFront(op)
        if (op is FrontOp.Start && front is FrontBufferSurface) armWatchdog()
        if (editor.log != null) recordFront(op)
    }

    // ---------------- recording: what shows live but isn't in the page ----------------
    // Only while a recording runs (editor.log): playback then shows what was on screen, not just
    // what went into the page (a held shape following the pen, a dragged picture...).

    /** The pen's own line so far, as drawn (null: not a pen stroke, or not recording). */
    private var recInk: MutableStrokeInputBatch? = null
    private var recBrush: Brush? = null
    private var recPage: Page? = null
    private var recWall = 0L
    private var recTool = Tool.FOUNTAIN
    private var recColor = 0
    private var recSize = 1f
    /** The live line was replaced (straight line, snapped or held shape): logged from then on. */
    private var recReplaced = false
    private var recLastFrame = 0L
    /** A page something was logged over during this stroke (its end is logged with the stroke's). */
    private var recLivePage = -1

    private fun recordFront(op: FrontOp) {
        when (op) {
            is FrontOp.Start -> {
                recReplaced = false
                recLastFrame = 0L
                recPage = strokePage
                recWall = strokeWallTime
                recTool = strokeTool
                recColor = toolState.colorOf(inkTool)
                recSize = toolState.sizeOf(inkTool)
                recBrush = op.brush
                recInk = if (strokeTool == Tool.LASSO) null else MutableStrokeInputBatch()
            }
            is FrontOp.Inputs -> recInk?.let { b -> try { b.add(op.real) } catch (_: IllegalArgumentException) {} }
            is FrontOp.Replace -> if (recInk != null && recFrameDue()) {
                val brush = recBrush ?: return
                val item = try {
                    InkItem(NoteDocument.nextId(), Long.MAX_VALUE / 2, recTool, recColor, recSize, androidx.ink.strokes.Stroke(brush, MutableStrokeInputBatch().add(op.batch)), pen = strokePen)
                } catch (_: Exception) { return }
                recShown(listOf(item), emptyList())
            }
            is FrontOp.ShapePreview -> if (recInk != null && recFrameDue()) recShown(emptyList(), listOf(op.shape))
            FrontOp.Cancel -> {
                // Shown, then dropped: a scribble that erased what it covered, a dot.
                if (!recReplaced) recHand()
                recInk = null
                recEnd()
            }
            is FrontOp.Finish -> recInk = null
        }
    }

    /** At most one live frame per [REC_FRAME_MS] (the first replace always: the hand part ends there). */
    private fun recFrameDue(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (recReplaced && now - recLastFrame < REC_FRAME_MS) return false
        recLastFrame = now
        return true
    }

    /** The pen's own line, written from the pen-down on (it never went into the page as it was). */
    private fun recHand() {
        val b = recInk ?: return
        val page = recPage ?: return
        val brush = recBrush ?: return
        if (b.size == 0) return
        val item = try {
            InkItem(NoteDocument.nextId(), Long.MAX_VALUE / 2, recTool, recColor, recSize, androidx.ink.strokes.Stroke(brush, MutableStrokeInputBatch().add(b)), pen = strokePen)
        } catch (_: Exception) { return }
        editor.logLive(page.uid, listOf(item), emptyList(), start = recWall, reveal = true)
        recLivePage = page.uid
    }

    private fun recShown(inks: List<InkItem>, objects: List<com.badnotes.ink.model.PageObject>) {
        val page = recPage ?: return
        if (!recReplaced) {
            recHand()
            recReplaced = true
        }
        editor.logLive(page.uid, inks, objects)
        recLivePage = page.uid
    }

    /** The stroke is over: what showed over the page goes (after what it became is in it). */
    private fun recEnd() {
        val p = recLivePage
        if (p < 0) return
        recLivePage = -1
        // Posted: the edit that follows in the same step (scribble erase, placed shape) is
        // queued first, so it is in the log before the end.
        post { editor.logLiveEnd(p) }
    }

    // A dragged, turned or resized selection, a shape being drawn with the Shape tool.
    private var ovPage = -1
    private var ovLast = 0L
    private var ovInks: List<InkItem>? = null
    private var ovObjs: List<com.badnotes.ink.model.PageObject>? = null
    private var ovMatrix: FloatArray? = null
    private var ovPending: Overlay? = null
    private val ovFlush = Runnable { ovPending?.let { logOverlay(it) } }

    private fun recordOverlay(o: Overlay) {
        if (o.floating.isEmpty() && o.floatingObjects.isEmpty()) {
            removeCallbacks(ovFlush)
            ovPending = null
            val p = ovPage
            if (p >= 0) {
                ovPage = -1
                ovInks = null; ovObjs = null; ovMatrix = null
                post { editor.logLiveEnd(p) }
            }
            return
        }
        val since = SystemClock.uptimeMillis() - ovLast
        if (since < REC_FRAME_MS) {
            // The last of a burst is logged a moment later (where it was let go or held still).
            if (ovPending == null) postDelayed(ovFlush, REC_FRAME_MS - since)
            ovPending = o
            return
        }
        logOverlay(o)
    }

    private fun logOverlay(o: Overlay) {
        removeCallbacks(ovFlush)
        ovPending = null
        if (editor.log == null) return
        val a = com.badnotes.ink.model.Affine.translate(o.floatDx, o.floatDy).after(o.floatMatrix ?: com.badnotes.ink.model.Affine.IDENTITY)
        val m = floatArrayOf(a.a, a.b, a.c, a.d, a.tx, a.ty)
        if (o.selectionPage == ovPage && o.floating === ovInks && o.floatingObjects === ovObjs && m.contentEquals(ovMatrix)) return
        ovLast = SystemClock.uptimeMillis()
        if (ovPage >= 0 && ovPage != o.selectionPage) editor.logLive(ovPage, emptyList(), emptyList())
        editor.logLive(o.selectionPage, o.floating, o.floatingObjects, m)
        ovPage = o.selectionPage
        ovInks = o.floating; ovObjs = o.floatingObjects; ovMatrix = m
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
    /** Told each time the scene is asked to redraw (a second screen showing the note follows it). */
    @Volatile var onSceneChanged: (() -> Unit)? = null

    /** Draws the laser pointer's marks for another view of the note (a second screen). */
    fun drawLaser(canvas: Canvas, view: ViewState) {
        laser.draw(canvas, view, doc, laserSizePx * view.scale / viewport.state.scale.coerceAtLeast(0.01f))
    }

    fun requestScene() {
        onSceneChanged?.invoke()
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
        val pd = playback
        var playing = false
        if (pd != null && pd.active) {
            val t = playbackPosition?.invoke()
            if (t != null) {
                val top = st.screenToDocY(0f)
                val bottom = st.screenToDocY(st.height.toFloat())
                val left = st.screenToDocX(0f)
                val right = st.screenToDocX(st.width.toFloat())
                var first = Int.MAX_VALUE
                var last = -1
                for (p in doc.pages) {
                    if (p.top + p.height < top || p.top > bottom) continue
                    if (p.left + p.width < left || p.left > right) continue
                    if (p.index < first) first = p.index
                    last = p.index
                }
                pd.frame(t, first, last)
                playing = playbackRunning()
            }
        }
        if (!frontActive) renderScene()
        if (animating || playing) requestScene()
        stepLaser()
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
    private var stylusDown = false
    /** Tool whose colour and size the stroke being drawn takes (see beginDrawing). */
    private var inkTool = Tool.BALL
    private var penUpAt = Long.MIN_VALUE / 2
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
        /** Finger drawing off: a finger tap selects the object under it (pen users, like GoodNotes). */
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (readOnly) {
                // Reading: a tap on tape reveals (or covers) it; anywhere else shows the bar.
                val s = viewport.state
                val x = s.screenToDocX(e.x)
                val y = s.screenToDocY(e.y)
                val page = doc.pageAt(x, y)
                val tape = page?.tapeAt(x - doc.pageLeft(page), y - page.top)
                if (page != null && tape != null) editor.toggleTape(page, tape) else onReadingTap?.invoke()
                return true
            }
            if (toolState.fingerDraws) return false
            val s = viewport.state
            val x = s.screenToDocX(e.x)
            val y = s.screenToDocY(e.y)
            val page = doc.pageAt(x, y)
            // Text and Sticky tools: a finger tap makes or opens a box / note (there is no
            // drawing to keep apart from scrolling, so the finger can do it).
            if (page != null && (toolState.tool == Tool.TEXT || toolState.tool == Tool.STICKY)) {
                tapTool(toolState.tool, page, x - doc.pageLeft(page), y - page.top)
                return true
            }
            val obj = if (page == null) null else page.objectAt(x - doc.pageLeft(page), y - page.top, includeLocked = false)
            // A tape reveals (or covers) only with the Tape tool chosen: with a pen, the highlighter
            // or a shape a tap on a tape does nothing to it.
            val tape = if (page == null || obj != null || toolState.tool != Tool.TAPE) null else page.tapeAt(x - doc.pageLeft(page), y - page.top)
            when {
                // A shape's editor opens with the pen (or a finger that draws), not this finger.
                page != null && obj != null && obj !is com.badnotes.ink.model.ShapeItem -> editor.selectObjects(page, listOf(obj))
                page != null && tape != null -> editor.toggleTape(page, tape)
                else -> editor.clearSelection()
            }
            return true
        }

        /** Finger drawing off: a finger long press on empty page opens the Paste / Select all menu. */
        override fun onLongPress(e: MotionEvent) {
            if (toolState.fingerDraws || readOnly) return
            val s = viewport.state
            val x = s.screenToDocX(e.x)
            val y = s.screenToDocY(e.y)
            val page = doc.pageAt(x, y) ?: return
            val px = x - doc.pageLeft(page)
            val py = y - page.top
            val obj = page.objectAt(px, py, includeLocked = true)
            if (obj != null) {
                // Held on an object (with a pen, the highlighter or the Shape tool): the lasso.
                if (!obj.locked && toolState.tool in SHAPE_TAP_TOOLS) {
                    editor.selectObjects(page, listOf(obj))
                    performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    onObjectHeld?.invoke()
                }
                return
            }
            onLongPressEmpty?.invoke(page, px, py, e.x, e.y)
        }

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
        // A pan or zoom: no eraser ring left standing where the last erase was.
        if (scene.overlay.eraserRadiusPx > 0f && !drawing) scene.overlay = scene.overlay.copy(eraserRadiusPx = 0f)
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
                val before = viewport.state
                viewport.panBy(fx - lastPanX, fy - lastPanY)
                trackPull(before, fx - lastPanX, fy - lastPanY)
                lastPanX = fx; lastPanY = fy
                addPanSample(ev.eventTime, fx, fy)
                frameRate.onActivity()
                requestScene()
            }
            MotionEvent.ACTION_UP -> {
                if (pullPx > 0f) {
                    val ready = pullPx >= PULL_READY_DP * resources.displayMetrics.density
                    pullPx = 0f
                    onPull?.invoke(0f, false)
                    if (ready && !pinchedThisGesture) { onPullAdd?.invoke(); resetPanSamples(); return }
                }
                val v = if (pinchedThisGesture || pinching) null else panVelocity(ev.eventTime)
                if (!pinchedThisGesture && !pinching && snapToPage(v?.get(0) ?: 0f)) {
                    resetPanSamples()
                    return
                }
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
            MotionEvent.ACTION_CANCEL -> {
                resetPanSamples()
                if (pullPx > 0f) { pullPx = 0f; onPull?.invoke(0f, false) }
            }
        }
    }

    // ---------------- pull past the end to add a page (BadNotes) ----------------

    /** How far the fingers went past the end of the note (px), this gesture. */
    private var pullPx = 0f

    /** Pulling past the end: progress 0..1 and whether letting go adds a page; (0, false) when it stops. */
    var onPull: ((Float, Boolean) -> Unit)? = null

    /** Let go far enough past the end: add a page. */
    var onPullAdd: (() -> Unit)? = null

    /** Whether pulling past the end adds a page (off in reading mode). */
    @Volatile var pullToAdd = true

    private fun trackPull(before: ViewState, dx: Float, dy: Float) {
        if (!pullToAdd || pinching || pinchedThisGesture || zoom.open) return
        val after = viewport.state
        val sideways = doc.mode == com.badnotes.ink.model.PageLayout.HORIZONTAL
        val wanted = if (sideways) dx else dy
        val moved = if (sideways) after.tx - before.tx else after.ty - before.ty
        val range = viewport.scrollRange()
        val atEnd = if (sideways) after.tx <= range[0] + 1f else after.ty <= range[2] + 1f
        val left = wanted - moved
        val was = pullPx
        if (atEnd && left < 0f) pullPx += -left
        else if (pullPx > 0f && wanted > 0f) pullPx = (pullPx - wanted).coerceAtLeast(0f)
        if (pullPx != was) {
            val full = PULL_READY_DP * resources.displayMetrics.density
            onPull?.invoke((pullPx / full).coerceIn(0f, 1f), pullPx >= full)
        }
    }

    // ---------------- pen input ----------------

    private var drawing = false

    /**
     * True only while the live (front) layer holds an unfinished stroke. The eraser and lasso
     * drag don't use it, so the scene keeps redrawing every frame while they run (live erasing).
     */
    private val frontActive: Boolean
        get() = drawing && (strokeTool != Tool.ERASER) && strokeTool != Tool.TEXT && strokeTool != Tool.STICKY &&
            strokeTool != Tool.SHAPE && !(strokeTool == Tool.LASSO && dragMode)
    private var drawingPointerId = -1
    private var strokePage: Page? = null
    private val screenToPage = Matrix()
    private val pageToScreen = Matrix()
    private var strokeTool = Tool.FOUNTAIN
    private var shapePenStroke = false
    private var strokeToolType = InputToolType.STYLUS
    private var strokeDownTime = 0L
    private var strokeWallTime = 0L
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
        trackFingerTaps(ev)
        InkStats.touches++
        InkStats.lastAction = MotionEvent.actionToString(ev.actionMasked).removePrefix("ACTION_")
        InkStats.lastTool = InkStats.toolName(toolType)
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        if (isStylus && !stylusSeen) {
            stylusSeen = true
            InkStats.stylusSeen = true
            onStylusDetected?.invoke()
        }
        if (isStylus) when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> stylusDown = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { stylusDown = false; penUpAt = ev.eventTime }
        }

        // The rest of a touch that already did its job (a loop held into a lasso): it must not
        // pan the page or start anything else until the finger or pen lifts.
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            swallowRest = false
            touchInPanel = false // beginDrawing sets it for a touch in the Zoom Window
        }
        if (swallowRest) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) swallowRest = false
            return true
        }

        // Reading mode: pen and fingers only scroll and zoom (and tap tape).
        if (readOnly) {
            handleFingers(ev)
            return true
        }
        if (!drawing && laserPointerId < 0 && handleRuler(ev)) return true
        if (!drawing && laserPointerId < 0 && handleZoom(ev)) return true
        if (!drawing && handleLaser(ev)) return true

        if (drawing) {
            handleDrawing(ev)
            return true
        }

        val pointerDown = ev.actionMasked == MotionEvent.ACTION_DOWN
        // "Finger drawing" on = one finger always writes (two fingers pan/zoom), even on tablets
        // that also have a pen. Unknown tool types (some digitizers) count as a finger.
        val isFinger = toolType == MotionEvent.TOOL_TYPE_FINGER || toolType == MotionEvent.TOOL_TYPE_UNKNOWN
        // Settings > Writing > Palm rejection: a finger landing while the pen is down or just
        // after it lifted is a palm; it doesn't write.
        val palm = isFinger && com.badnotes.ink.data.AppPrefs.palmRejection.value && (stylusDown || ev.eventTime - penUpAt < PALM_AFTER_LIFT_MS)
        if (pointerDown && (isStylus || (toolState.fingerDraws && isFinger && !palm))) {
            if (beginDrawing(ev)) return true
        }
        // Finger drawing off: a finger on the current selection (or its handles) moves/resizes it.
        if (pointerDown && isFinger && !toolState.fingerDraws && onSelection(ev.x, ev.y)) {
            if (beginDrawing(ev, forceTool = Tool.LASSO)) return true
        }
        handleFingers(ev)
        return true
    }

    // ---------------- ruler ----------------

    val ruler = Ruler(resources.displayMetrics.density)
    /** The ruler was tapped twice: its menu at (sx, sy). */
    var onRulerMenu: ((sx: Float, sy: Float) -> Unit)? = null
    /** Edge of the ruler the stroke being drawn follows (1 / -1), or 0. */
    private var rulerEdge = 0
    /** Half the line's width on screen, so a line drawn along the ruler sits just outside it. */
    private var rulerOutset = 0f
    private val rulerPt = FloatArray(2)
    private var rulerTouch = false
    private var rulerKnob = false
    private var rulerMoved = false
    private var rulerLastX = 0f
    private var rulerLastY = 0f
    private var rulerLastAngle = 0f
    private var rulerPointers = 0
    private var rulerDownX = 0f
    private var rulerDownY = 0f
    private var rulerDownTime = 0L
    private var rulerLastTap = 0L

    fun showRuler(show: Boolean) {
        if (show) ruler.show(width, height) else ruler.shown = false
        requestScene()
    }

    /**
     * A touch on the ruler's glass or knob: one finger (or the pen) moves it, two turn it, the
     * knob turns it; two taps open its menu. The page under it gets nothing.
     */
    private fun handleRuler(ev: MotionEvent): Boolean {
        if (rulerTouch) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> rulerMove(ev)
                MotionEvent.ACTION_POINTER_DOWN -> rulerAnchor(ev)
                MotionEvent.ACTION_POINTER_UP -> rulerAnchor(ev, skip = ev.actionIndex)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    rulerTouch = false
                    if (rulerMoved) ruler.settle()
                    else if (ev.actionMasked == MotionEvent.ACTION_UP && ev.eventTime - rulerDownTime < 350) {
                        // Two taps: the menu (Set angle, Center, Hide, Units).
                        if (ev.eventTime - rulerLastTap < 400) {
                            rulerLastTap = 0L
                            onRulerMenu?.invoke(ev.x, ev.y)
                        } else rulerLastTap = ev.eventTime
                    }
                }
            }
            requestScene()
            return true
        }
        if (!ruler.shown || ev.actionMasked != MotionEvent.ACTION_DOWN) return false
        val onKnob = ruler.knobContains(ev.x, ev.y)
        if (!onKnob && !ruler.contains(ev.x, ev.y)) return false
        rulerTouch = true
        rulerKnob = onKnob
        rulerMoved = false
        rulerDownX = ev.x; rulerDownY = ev.y
        rulerDownTime = ev.eventTime
        rulerAnchor(ev)
        return true
    }

    private fun rulerAnchor(ev: MotionEvent, skip: Int = -1) {
        var n = 0; var fx = 0f; var fy = 0f
        val ids = IntArray(2)
        for (i in 0 until ev.pointerCount) {
            if (i == skip) continue
            if (n < 2) ids[n] = i
            fx += ev.getX(i); fy += ev.getY(i); n++
        }
        if (n == 0) return
        rulerPointers = n
        rulerLastX = fx / n; rulerLastY = fy / n
        rulerLastAngle = if (n >= 2) atan2(ev.getY(ids[1]) - ev.getY(ids[0]), ev.getX(ids[1]) - ev.getX(ids[0]))
        else ruler.angleTo(rulerLastX, rulerLastY)
    }

    private fun rulerMove(ev: MotionEvent) {
        var n = 0; var fx = 0f; var fy = 0f
        for (i in 0 until ev.pointerCount) { fx += ev.getX(i); fy += ev.getY(i); n++ }
        if (n == 0) return
        fx /= n; fy /= n
        if (!rulerMoved && abs(fx - rulerDownX) < TAP_SLOP_PX && abs(fy - rulerDownY) < TAP_SLOP_PX && n == 1) return
        rulerMoved = true
        fun wrap(a: Float) = atan2(sin(a), cos(a))
        if (n != rulerPointers) { rulerAnchor(ev); return }
        if (n == 1 && rulerKnob) {
            val a = ruler.angleTo(fx, fy)
            ruler.move(0f, 0f, wrap(a - rulerLastAngle))
            rulerLastAngle = a
            return
        }
        val turn = if (n >= 2) {
            val a = atan2(ev.getY(1) - ev.getY(0), ev.getX(1) - ev.getX(0))
            wrap(a - rulerLastAngle).also { rulerLastAngle = a }
        } else 0f
        ruler.move(fx - rulerLastX, fy - rulerLastY, turn)
        rulerLastX = fx; rulerLastY = fy
        frameRate.onActivity()
    }

    // ---------------- zoom window ----------------

    val zoom = ZoomWindow(doc)
    /** The Zoom Window moved or zoomed (the bar shows the zoom). */
    var onZoomWindowChanged: (() -> Unit)? = null
    /** The stroke being drawn started in the Zoom Window's panel. */
    private var strokeInPanel = false
    /**
     * The last pen/finger-down that drew or acted was in the panel: hit tests and screen-size
     * reaches use the panel's view then (it stays set after the lift, for tap handling on up).
     */
    private var touchInPanel = false
    /** The view the current touch is in: the Zoom Window's panel, or the main one. */
    private val tv: ViewState
        get() = if (touchInPanel) zoom.screenView() ?: viewport.state else viewport.state
    private var zoomTouch = 0 // 0 none, 1 pan in panel, 2 pinch in panel, 3 drag the box on the page
    private var zoomLastX = 0f
    private var zoomLastY = 0f
    private var zoomLastSpan = 0f
    private var panelEraserX = -1f
    private var panelEraserY = -1f
    private var panelEraserR = 0f
    private val zoomAdvance = Runnable {
        zoom.step(1)
        zoomChanged()
    }

    /** Opens the Zoom Window on the page in view (or at page point x, y of [page]). */
    fun openZoom(page: Page? = null, x: Float = Float.NaN, y: Float = Float.NaN) {
        val p = page ?: doc.pages.getOrNull(viewport.currentPage()) ?: return
        if (x.isNaN()) {
            // The middle of what shows of the page, left side.
            val s = viewport.state
            val py = (s.screenToDocY(height * 0.3f) - p.top).coerceIn(0f, p.height)
            zoom.openAt(p, p.width * 0.1f, py)
        } else zoom.openAt(p, x, y)
        zoomChanged()
    }

    fun closeZoom() {
        zoom.open = false
        removeCallbacks(zoomAdvance)
        zoomChanged()
    }

    /** The panel's writing area (px, in this view). */
    fun setZoomArea(left: Float, top: Float, w: Int, h: Int) {
        if (zoom.left == left && zoom.top == top && zoom.width == w && zoom.height == h) return
        zoom.left = left; zoom.top = top; zoom.width = w; zoom.height = h
        zoomChanged()
    }

    fun zoomStep(direction: Int) { zoom.step(direction); zoomChanged() }
    fun zoomNextLine() { zoom.nextLine(); zoomChanged() }
    fun zoomBy(f: Float) { zoom.zoomBy(f); zoomChanged() }
    fun zoomAutoAdvance(on: Boolean) { zoom.autoAdvance = on; zoomChanged() }

    /** The panel's zoom compared with the page fitting the screen, %. */
    fun zoomPanelPercent(): Int = zoom.page?.let { (zoom.scale(it) / viewport.fit * 100f).toInt() } ?: 100

    private fun zoomChanged() {
        scene.markerDensity = resources.displayMetrics.density
        scene.panel = zoom.panelFor()
        if (zoom.open) keepBoxInView()
        onZoomWindowChanged?.invoke()
        requestScene()
    }

    /** The page scrolls so the box stays in sight above the panel. */
    private fun keepBoxInView() {
        val p = zoom.page ?: return
        val s = viewport.state
        val l = s.docToScreenX(doc.pageLeft(p) + zoom.ox)
        val t = s.docToScreenY(p.top + zoom.oy)
        val r = l + zoom.boxW(p) * s.scale
        val b = t + zoom.boxH(p) * s.scale
        val visBottom = if (zoom.height > 0) zoom.top - 8f * resources.displayMetrics.density else height.toFloat()
        val pad = 24f * resources.displayMetrics.density
        var dx = 0f; var dy = 0f
        if (t < pad) dy = pad - t else if (b > visBottom) dy = maxOf(visBottom - b, pad - t)
        if (l < 0f) dx = -l + pad else if (r > width) dx = width - r - pad
        if (dx != 0f || dy != 0f) viewport.panBy(dx, dy)
    }

    /** Screen rect of the box on the page. */
    private fun boxScreen(): RectF? {
        val p = zoom.page ?: return null
        val s = viewport.state
        val l = s.docToScreenX(doc.pageLeft(p) + zoom.ox)
        val t = s.docToScreenY(p.top + zoom.oy)
        return RectF(l, t, l + zoom.boxW(p) * s.scale, t + zoom.boxH(p) * s.scale)
    }

    /**
     * Touches the Zoom Window takes: in the panel, a finger that doesn't draw pans it and two
     * fingers zoom it. A finger on the box on the page drags it. The pen (and a drawing finger)
     * in the panel go on to [beginDrawing] with every tool, as on the page (the Flutter app).
     */
    private fun handleZoom(ev: MotionEvent): Boolean {
        if (zoomTouch != 0) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> zoomMove(ev)
                MotionEvent.ACTION_POINTER_DOWN -> zoomAnchor(ev, -1, pinch = zoomTouch != 3)
                MotionEvent.ACTION_POINTER_UP -> zoomAnchor(ev, ev.actionIndex, pinch = false)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> zoomTouch = 0
            }
            return true
        }
        if (!zoom.open || ev.actionMasked != MotionEvent.ACTION_DOWN) return false
        val tt = ev.getToolType(0)
        val finger = tt == MotionEvent.TOOL_TYPE_FINGER || tt == MotionEvent.TOOL_TYPE_UNKNOWN
        if (zoom.contains(ev.x, ev.y)) {
            removeCallbacks(zoomAdvance)
            // The pen (or a drawing finger) does in the panel whatever the tool does on the page:
            // beginDrawing (or the laser) takes it, seeing the page through the panel.
            if (!finger || toolState.fingerDraws) return false
            zoomTouch = 1
            zoomAnchor(ev, -1, pinch = false)
            return true
        }
        if (finger && boxScreen()?.contains(ev.x, ev.y) == true) {
            zoomTouch = 3
            zoomAnchor(ev, -1, pinch = false)
            return true
        }
        return false
    }

    private fun zoomAnchor(ev: MotionEvent, skip: Int, pinch: Boolean) {
        var n = 0; var fx = 0f; var fy = 0f
        for (i in 0 until ev.pointerCount) { if (i == skip) continue; fx += ev.getX(i); fy += ev.getY(i); n++ }
        if (n == 0) return
        zoomLastX = fx / n; zoomLastY = fy / n
        if (zoomTouch != 3) zoomTouch = if (pinch || n >= 2) 2 else 1
        zoomLastSpan = if (n >= 2) spanOf(ev, skip) else 0f
    }

    private fun spanOf(ev: MotionEvent, skip: Int): Float {
        var a = -1; var b = -1
        for (i in 0 until ev.pointerCount) { if (i == skip) continue; if (a < 0) a = i else if (b < 0) b = i }
        if (b < 0) return 0f
        return kotlin.math.hypot(ev.getX(b) - ev.getX(a), ev.getY(b) - ev.getY(a)).coerceAtLeast(1f)
    }

    private fun zoomMove(ev: MotionEvent) {
        var n = 0; var fx = 0f; var fy = 0f
        for (i in 0 until ev.pointerCount) { fx += ev.getX(i); fy += ev.getY(i); n++ }
        if (n == 0) return
        fx /= n; fy /= n
        when (zoomTouch) {
            3 -> {
                val sc = viewport.state.scale
                zoom.moveBox((fx - zoomLastX) / sc, (fy - zoomLastY) / sc)
            }
            1 -> zoom.panBy(fx - zoomLastX, fy - zoomLastY)
            2 -> {
                val span = if (n >= 2) spanOf(ev, -1) else 0f
                if (span > 0f && zoomLastSpan > 0f) {
                    zoom.pinch(zoomLastX - zoom.left, zoomLastY - zoom.top, fx - zoom.left, fy - zoom.top, span / zoomLastSpan)
                } else zoom.panBy(fx - zoomLastX, fy - zoomLastY)
                zoomLastSpan = span
            }
        }
        zoomLastX = fx; zoomLastY = fy
        scene.panel = zoom.panelFor()
        onZoomWindowChanged?.invoke()
        frameRate.onActivity()
        requestScene()
    }

    // ---------------- laser pointer ----------------

    private val laser = LaserPointer()
    private var laserPointerId = -1
    private var laserByFinger = false
    private var laserDownTime = 0L
    private var laserPage: Page? = null
    /** A palm landing right after the laser pen lifted is ignored until then (uptime ms). */
    private var laserPalmUntil = 0L
    private val laserWake = Runnable { requestScene() }
    private val laserSizePx = 10f * resources.displayMetrics.density

    /**
     * The Laser tool: the pen (or a finger that draws) points; nothing is written, and a held
     * pen opens no menu. Returns true when the touch is the laser's.
     */
    private fun handleLaser(ev: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        if (laserPointerId >= 0) {
            val i = ev.findPointerIndex(laserPointerId)
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> if (i >= 0) {
                    for (h in 0 until ev.historySize) laserTo(ev.getHistoricalX(i, h), ev.getHistoricalY(i, h), now)
                    laserTo(ev.getX(i), ev.getY(i), now)
                }
                MotionEvent.ACTION_POINTER_DOWN -> if (laserByFinger && ev.eventTime - laserDownTime < 250) {
                    // A second finger: the user wants to zoom or pan.
                    laser.cancel()
                    laserPointerId = -1
                    requestScene()
                    handleFingers(ev)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> if (ev.getPointerId(ev.actionIndex) == laserPointerId) {
                    laser.up(now)
                    if (!laserByFinger) laserPalmUntil = now + LASER_PALM_MS
                    laserPointerId = -1
                }
                MotionEvent.ACTION_CANCEL -> {
                    laser.cancel()
                    laserPointerId = -1
                }
            }
            requestScene()
            return true
        }
        if (toolState.tool != Tool.LASER || ev.actionMasked != MotionEvent.ACTION_DOWN) return false
        val tt = ev.getToolType(0)
        val finger = tt == MotionEvent.TOOL_TYPE_FINGER || tt == MotionEvent.TOOL_TYPE_UNKNOWN
        // Finger drawing off: fingers scroll as usual.
        if (finger && !toolState.fingerDraws) return false
        if (finger && now < laserPalmUntil) {
            swallowRest = true
            return true
        }
        // In the Zoom Window's panel the laser points at the page shown there.
        laserInPanel = zoom.contains(ev.x, ev.y)
        val s = laserView()
        val page = doc.pageAt(s.screenToDocX(ev.x), s.screenToDocY(ev.y)) ?: return false
        laser.dotMode = toolState.laserDot
        laser.color = toolState.laserColor
        laser.glow = toolState.laserGlow
        laser.holdMs = toolState.laserHoldMs
        laserPage = page
        laser.down(page, s.screenToDocX(ev.x) - doc.pageLeft(page), s.screenToDocY(ev.y) - page.top, now)
        laserPointerId = ev.getPointerId(0)
        laserByFinger = finger
        laserDownTime = ev.eventTime
        removeCallbacks(laserWake)
        frameRate.onActivity()
        requestScene()
        return true
    }

    private var laserInPanel = false
    private fun laserView(): ViewState = if (laserInPanel) zoom.screenView() ?: viewport.state else viewport.state

    private fun laserTo(sx: Float, sy: Float, now: Long) {
        val page = laserPage ?: return
        val s = laserView()
        laser.move(s.screenToDocX(sx) - doc.pageLeft(page), s.screenToDocY(sy) - page.top, now)
    }

    /** After a scene frame: keeps frames coming while the laser fades, or wakes up for it. */
    private fun stepLaser() {
        val next = laser.step(SystemClock.uptimeMillis())
        removeCallbacks(laserWake)
        when {
            next == 0L -> { frameRate.onActivity(); requestScene() }
            next > 0L -> postDelayed(laserWake, next)
        }
    }

    private fun beginDrawing(ev: MotionEvent, forceTool: Tool? = null): Boolean {
        // In the Zoom Window's panel the pen writes on the page shown there, enlarged.
        // A forced re-entry (the pen on a just-placed shape) keeps the view it started in.
        val inPanel = if (forceTool == null) zoom.contains(ev.x, ev.y) else touchInPanel
        val s = if (inPanel) zoom.screenView() ?: return false else viewport.state
        touchInPanel = inPanel
        if (inPanel) removeCallbacks(zoomAdvance)
        val dx = s.screenToDocX(ev.x)
        val dy = s.screenToDocY(ev.y)
        val page = doc.pageAt(dx, dy) ?: run { InkStats.noPage++; return false }
        // The Lasso came from holding an object (not picked by hand): the pen anywhere but on the
        // selection lets go of it and draws with the tool from before, from this very touch.
        if (forceTool == null && toolState.tool == Tool.LASSO && !onSelection(ev.x, ev.y) &&
            editor.selection.value.let { it == null || it.page !== page || vertexAt(it, ev.x, ev.y) < 0 }
        ) {
            val back = onLeaveHeldLasso?.invoke()
            if (back != null) {
                editor.clearSelection()
                scene.overlay = Overlay()
                toolState = toolState.copy(tool = back)
            }
        }
        // Shape tool with a shape just placed (it stays selected): the pen on it moves, resizes or
        // turns it; anywhere else it lets go of it and draws the next shape.
        if (forceTool == null && toolState.tool == Tool.SHAPE && !toolState.drawShapes && editor.selection.value != null) {
            if (onSelection(ev.x, ev.y)) return beginDrawing(ev, forceTool = Tool.LASSO)
            editor.clearSelection()
        }
        InkStats.drawStarts++
        if (loopShown != null) {
            // A new touch: the empty lasso's loop and its menu go.
            clearLoop()
            onLoopCleared?.invoke()
        }
        scroller.forceFinished(true)
        zoomAnimFrom = null

        drawing = true
        strokeInPanel = inPanel
        InkStats.drawing = true
        drawingPointerId = ev.getPointerId(0)
        strokePage = page
        s.pageToScreen(doc, page, pageToScreen)
        pageToScreen.invert(screenToPage)
        strokeDownTime = ev.eventTime
        // Wall clock of the pen-down (event times are uptime): recordings play strokes back by it.
        strokeWallTime = System.currentTimeMillis() - (SystemClock.uptimeMillis() - ev.eventTime)
        lastT = -1L; lastX = Float.NaN; lastY = Float.NaN
        count = 0
        editorTouch = false
        snapped = false
        holdShape = null
        holdPts = null
        stab = 0f
        gamma = 1f
        stabStarted = false
        frameRate.onActivity()

        val tt = ev.getToolType(0)
        strokeToolType = when (tt) {
            MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER -> InputToolType.STYLUS
            MotionEvent.TOOL_TYPE_MOUSE -> InputToolType.MOUSE
            else -> InputToolType.TOUCH
        }
        // The stylus eraser end (or side button) erases whatever tool is selected.
        // Settings > Writing > Stylus button: the side button erases, lassoes or highlights.
        val sideButton = tt != MotionEvent.TOOL_TYPE_ERASER && (ev.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0
        val buttonTool = when {
            tt == MotionEvent.TOOL_TYPE_ERASER -> Tool.ERASER
            !sideButton -> null
            com.badnotes.ink.data.AppPrefs.stylusButton.value == com.badnotes.ink.data.AppPrefs.BUTTON_LASSO -> Tool.LASSO
            com.badnotes.ink.data.AppPrefs.stylusButton.value == com.badnotes.ink.data.AppPrefs.BUTTON_HIGHLIGHT -> Tool.HIGHLIGHTER
            else -> Tool.ERASER
        }
        val buttonErase = buttonTool != null
        // Draw shapes: a ballpoint line in the shape's colour and width that snaps when held.
        shapePenStroke = forceTool == null && !buttonErase && toolState.shapePen
        strokeTool = forceTool ?: buttonTool ?: if (shapePenStroke) Tool.BALL else toolState.tool
        // The side button's highlighter draws in the highlighter's own colour and size.
        inkTool = if (forceTool == null && buttonTool == Tool.HIGHLIGHTER) Tool.HIGHLIGHTER else toolState.tool
        // A pen starting close to the ruler draws along its edge.
        rulerEdge = if (strokeTool in Ruler.FOLLOWS && !strokeInPanel) ruler.edgeNear(ev.x, ev.y) else 0
        if (rulerEdge != 0) ruler.measured = null
        // The line runs beside the edge (as a pen against a real ruler), not centred on it: the
        // ruler is drawn over the page, so a centred line lost its inner half once it was placed.
        rulerOutset = if (rulerEdge != 0) toolState.sizeOf(inkTool) * tv.scale / 2f else 0f

        when (strokeTool) {
            Tool.TEXT, Tool.STICKY -> {
                // Acts on lift (a tap); a drag with these tools does nothing.
                dragDownSx = ev.x; dragDownSy = ev.y
            }
            Tool.SHAPE -> {
                // A drag draws the shape (shown live as an overlay); a tap selects what is there.
                dragDownSx = ev.x; dragDownSy = ev.y
                map(ev.x, ev.y)
                shapeX0 = mapped[0]; shapeY0 = mapped[1]
                // A line or arrow starting on another shape's edge starts exactly on it.
                if (toolState.shapeKind.isLine) snapToShapes(page, shapeX0, shapeY0)?.let { shapeX0 = it[0]; shapeY0 = it[1] }
                shapePath.clear()
                shapePath.add(shapeX0); shapePath.add(shapeY0)
                shapeFree.clear()
                shapeFree.add(shapeX0); shapeFree.add(shapeY0)
                shapeMoved = false
                shapeFreehand = false
                shapePreview = null
                armHoldSelect(page, ev)
                // Curved arrow: full stabilization, so a shaky hand still gives a smooth curve.
                if (toolState.shapeKind == com.badnotes.ink.model.ShapeKind.CURVE) {
                    stab = 1f
                    stabSize = toolState.sizeOf(Tool.SHAPE)
                    steady(shapeX0, shapeY0)
                }
            }
            Tool.ERASER -> {
                scene.interacting = true
                map(ev.x, ev.y)
                eraseLastX = mapped[0]; eraseLastY = mapped[1]
                eraseAt(ev.x, ev.y)
            }
            Tool.LASSO -> {
                val sel = editor.selection.value
                map(ev.x, ev.y)
                val byPoints = sel?.pointShape != null
                val v = if (sel != null && sel.page === page && byPoints) vertexAt(sel, ev.x, ev.y) else -1
                val h = if (v < 0 && sel != null && sel.page === page && !byPoints) handleAt(sel, ev.x, ev.y) else -1
                if (v >= 0) {
                    vertexIndex = v
                    startDrag(sel!!, ev.x, ev.y)
                } else if (h >= 0) {
                    handle = h
                    startDrag(sel!!, ev.x, ev.y)
                } else if (sel != null && sel.page === page && !sel.locked && sel.editor && inside(sel, mapped[0], mapped[1])) {
                    // Shape editor: the shape doesn't move. Held still, it goes to the lasso
                    // (and moves from there on).
                    editorHoldSel = sel
                    editorTouch = true
                    editorHoldSx = ev.x; editorHoldSy = ev.y
                    postDelayed(editorHoldRunnable, HOLD_SELECT_MS)
                } else if (sel != null && sel.page === page && !sel.locked && inside(sel, mapped[0], mapped[1])) {
                    startDrag(sel, ev.x, ev.y)
                } else {
                    editor.clearSelection()
                    scene.overlay = Overlay()
                    currentBrush = Brushes.lasso
                    renderFront(FrontOp.Start(Brushes.lasso, Matrix(pageToScreen), pageRect = pageScreenRect(page), mirror = mirrorMatrix(page), mirrorRect = mirrorRect(page)))
                    lassoRect = toolState.lassoRect
                    if (lassoRect) {
                        map(ev.x, ev.y)
                        xs[0] = mapped[0]; ys[0] = mapped[1]; count = 1
                    } else {
                        addInputs(ev)
                    }
                    // A long press on empty page: the Paste / Select all menu.
                    armHoldSelect(page, ev, anyInput = true)
                }
            }
            else -> {
                val pen = if (shapePenStroke) com.badnotes.ink.model.PenSettings() else toolState.penOf(strokeTool)
                strokePen = pen
                // Input-side settings: stabilization and the pressure curve (baked into the points).
                stab = if (strokeTool == Tool.PENCIL) 0f else pen.stabilization
                gamma = if (strokeTool == Tool.FOUNTAIN || strokeTool == Tool.BRUSH || strokeTool == Tool.PENCIL || strokeTool == Tool.CALLIGRAPHY) PenParams.gamma(pen) else 1f
                // Settings > Writing > Pressure curve (applied to pen pressure only, see appendSample).
                gamma *= com.badnotes.ink.data.AppPrefs.curveGamma()
                stabSize = toolState.sizeOf(inkTool)
                val brush = Brushes.create(strokeTool, toolState.colorOf(inkTool), toolState.sizeOf(inkTool), pen = pen)
                currentBrush = brush
                val highlighter = strokeTool == Tool.HIGHLIGHTER
                val compat = front is FallbackSurface
                // Dark mode: the page shows inverted, so the live ink shows in its inverted colour
                // too (what is saved keeps the real colour).
                val inv = PageRenderer.inverts(page)
                val liveBrush = when {
                    // The front-buffer layer can't multiply (nor screen, on a dark page); show it see-through while drawing.
                    highlighter && (!compat || inv) -> brush.copyWithColorIntArgb(colorIntArgb = (brush.colorIntArgb and 0x00FFFFFF) or 0x73000000)
                    inv -> brush.copyWithColorIntArgb(colorIntArgb = PageRenderer.invertColor(brush.colorIntArgb))
                    else -> brush
                }
                renderFront(
                    FrontOp.Start(
                        brush, Matrix(pageToScreen), liveBrush, liveMultiply = highlighter && compat && !inv,
                        pageRect = pageScreenRect(page), underInkOf = if (highlighter) page else null,
                        mirror = mirrorMatrix(page), mirrorRect = mirrorRect(page),
                    ),
                )
                straightLine = (highlighter && toolState.highlightStraight) || (strokeTool == Tool.TAPE && toolState.tapeStraight)
                // A quick finger tap on a tape reveals it (or covers it) instead of drawing a dot.
                // A quick tap on a tape with the Tape tool (pen or finger) reveals it or covers it.
                tapeTap = if (strokeTool == Tool.TAPE) { map(ev.x, ev.y); page.tapeAt(mapped[0], mapped[1]) } else null
                tapeDownX = ev.x; tapeDownY = ev.y
                // Nothing shows until the pen moves: a tap with the Tape tool makes no tape, and a
                // tap on a tape flips it without a dot flashing up first.
                deferInk = strokeTool == Tool.TAPE || tapeTap != null
                pendingInk = MutableStrokeInputBatch()
                if (straightLine) {
                    map(ev.x, ev.y)
                    straightX = mapped[0]; straightY = mapped[1]
                    xs[0] = straightX; ys[0] = straightY; count = 1
                } else {
                    predictor.record(ev)
                    addInputs(ev)
                    if ((toolState.shapeSnap || shapePenStroke || strokeTool == Tool.TAPE) && rulerEdge == 0) armHold(ev.x, ev.y)
                }
                // A finger held still on an object selects it (lasso): pens and highlighter only.
                if (strokeTool in SHAPE_TAP_TOOLS) armHoldSelect(page, ev)
                if (toolState.circleLasso && strokeTool in SCRIBBLE_TOOLS) {
                    loopDownSx = ev.x; loopDownSy = ev.y
                    map(ev.x, ev.y)
                    armLoopHold(page, mapped[0], mapped[1])
                }
            }
        }
        return true
    }

    /**
     * Touch on the selection (or a handle): it is lifted off the page only once the finger
     * really moves ([liftNow]). A tap leaves the page untouched: no re-render, no blink.
     */
    private fun startDrag(sel: Selection, sx: Float, sy: Float, fromHold: Boolean = false) {
        dragFromHold = fromHold
        resizeTapped = handle >= 0
        xform = null
        map(sx, sy)
        dragStartX = mapped[0]; dragStartY = mapped[1]
        dragDownSx = sx; dragDownSy = sy
        dragSel = sel
        dragMode = true
        liftPending = true
    }

    /** Lifts the selection: shown as an overlay at once (same spot), removed from the tiles. */
    private fun liftNow() {
        liftPending = false
        val sel = dragSel ?: return
        scene.overlay = scene.overlay.copy(
            floating = sel.items, floatingObjects = sel.objects, handles = handle >= 0, sides = sidesFor(sel),
            selectionPage = sel.page.uid, selectionBounds = sel.bounds, frame = sel.frame, floatMatrix = null, floatXform = null,
            floatDx = 0f, floatDy = 0f, outline = if (handle >= 0) null else sel.outline,
        )
        onDragging?.invoke(true)
        if (handle < 0) collectGuides(sel)
        // The floating copy shows tile by tile as the lift reaches the tiles (and goes the same
        // way after a drop): the page and the copy never both show it (darker, highlighter).
        scene.lifting = null
        scene.landing = null
        editor.onLifting = { p, b, v -> scene.lifting = SceneRenderer.Landing(p.uid, b, v) }
        editor.onLanding = { p, b, v -> scene.landing = SceneRenderer.Landing(p.uid, b, v) }
        editor.liftSelection { }
        requestSceneNow()
    }

    /** A line things can line up on: at [pos] along one axis, spanning [lo]..[hi] on the other (page units). */
    private class Guide(val pos: Float, val lo: Float, val hi: Float)

    private var guidesX: List<Guide> = emptyList()
    private var guidesY: List<Guide> = emptyList()

    /**
     * What a moved selection can line up with: the edges and middles of everything else on its
     * page, and the page's middle.
     */
    private fun collectGuides(sel: Selection) {
        val xs = ArrayList<Guide>()
        val ys = ArrayList<Guide>()
        fun add(b: com.badnotes.ink.model.Bounds) {
            if (b.isEmpty) return
            for (x in floatArrayOf(b.left, b.centerX, b.right)) xs += Guide(x, b.top, b.bottom)
            for (y in floatArrayOf(b.top, b.centerY, b.bottom)) ys += Guide(y, b.left, b.right)
        }
        val page = sel.page
        val ids = sel.items.mapTo(HashSet()) { it.id }
        val objIds = sel.objects.mapTo(HashSet()) { it.id }
        for (o in page.objects) if (o.id !in objIds) add(o.bounds)
        // ponytail: newest 2000 strokes only, a spatial index if huge pages need all.
        for (it in page.inks.takeLast(2000)) if (it.id !in ids) add(it.bounds)
        xs += Guide(page.width / 2f, 0f, page.height)
        ys += Guide(page.height / 2f, 0f, page.width)
        guidesX = xs
        guidesY = ys
    }

    /**
     * The move (rawDx, rawDy) snapped so an edge or middle of the selection lines up with a guide
     * within [GUIDE_SNAP_PX]; [out] gets the move and the guide lines to show (x0, y0, x1, y1…).
     */
    private fun snapMove(sel: Selection, rawDx: Float, rawDy: Float, out: FloatArray): FloatArray? {
        out[0] = rawDx; out[1] = rawDy
        val b = sel.bounds
        // Over another page: no lining up with this one's content.
        val docX = doc.pageLeft(sel.page) + b.centerX + rawDx
        val docY = sel.page.top + b.centerY + rawDy
        if (doc.pageAt(docX, docY) !== sel.page) return null
        val tol = GUIDE_SNAP_PX / tv.scale
        fun best(features: FloatArray, guides: List<Guide>): Float? {
            var d: Float? = null
            for (f in features) for (g in guides) {
                val diff = g.pos - f
                if (abs(diff) <= tol && (d == null || abs(diff) < abs(d))) d = diff
            }
            return d
        }
        best(floatArrayOf(b.left + rawDx, b.centerX + rawDx, b.right + rawDx), guidesX)?.let { out[0] = rawDx + it }
        best(floatArrayOf(b.top + rawDy, b.centerY + rawDy, b.bottom + rawDy), guidesY)?.let { out[1] = rawDy + it }
        val m = b.offset(out[0], out[1])
        val lines = ArrayList<Float>()
        for (g in guidesX) for (f in floatArrayOf(m.left, m.centerX, m.right)) {
            if (abs(g.pos - f) < 0.01f) { lines += g.pos; lines += minOf(g.lo, m.top); lines += g.pos; lines += maxOf(g.hi, m.bottom) }
        }
        for (g in guidesY) for (f in floatArrayOf(m.top, m.centerY, m.bottom)) {
            if (abs(g.pos - f) < 0.01f) { lines += minOf(g.lo, m.left); lines += g.pos; lines += maxOf(g.hi, m.right); lines += g.pos }
        }
        return if (lines.isEmpty()) null else lines.toFloatArray()
    }

    private val snapOut = FloatArray(2)

    private var liftPending = false
    /** This drag began with the hold that selected the object (lifting it then is no tap). */
    private var dragFromHold = false
    /** This touch started on a resize handle. */
    private var resizeTapped = false
    private var dragSel: Selection? = null
    private var dragDownSx = 0f
    private var dragDownSy = 0f

    private fun handleDrawing(ev: MotionEvent) {
        val pIndex = ev.findPointerIndex(drawingPointerId)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (pIndex < 0) return
                frameRate.onActivity()
                when (strokeTool) {
                    Tool.TEXT, Tool.STICKY -> Unit
                    Tool.SHAPE -> {
                        checkHoldSelect(ev.getX(pIndex), ev.getY(pIndex))
                        shapeTo(ev.getX(pIndex), ev.getY(pIndex))
                    }
                    Tool.ERASER -> {
                        // Every sample the batch holds, oldest first: a quick dip onto ink and back is
                        // only in the history, and the latest point alone would skip it.
                        for (h in 0 until ev.historySize) eraseAt(ev.getHistoricalX(pIndex, h), ev.getHistoricalY(pIndex, h))
                        eraseAt(ev.getX(pIndex), ev.getY(pIndex))
                    }
                    Tool.LASSO -> if (dragMode) dragTo(ev) else if (editorTouch) {
                        // Moved before the hold: the shape stays put and this touch does nothing more.
                        if (editorHoldSel != null && (abs(ev.getX(pIndex) - editorHoldSx) > HOLD_SLOP_PX || abs(ev.getY(pIndex) - editorHoldSy) > HOLD_SLOP_PX)) cancelEditorHold()
                    } else if (currentBrush != null) {
                        checkHoldSelect(ev.getX(pIndex), ev.getY(pIndex))
                        if (lassoRect) rectTo(ev.getX(pIndex), ev.getY(pIndex)) else addInputs(ev)
                    }
                    else -> if (straightLine) {
                        checkHoldSelect(ev.getX(pIndex), ev.getY(pIndex))
                        straightTo(ev.getX(pIndex), ev.getY(pIndex), ev.eventTime)
                    } else if (snapped && holdShape != null) {
                        moveHeldShape(ev.getX(pIndex), ev.getY(pIndex))
                    } else if (!snapped) {
                        checkHoldSelect(ev.getX(pIndex), ev.getY(pIndex))
                        if (loopHoldArmed && (abs(ev.getX(pIndex) - loopDownSx) > HOLD_SLOP_PX || abs(ev.getY(pIndex) - loopDownSy) > HOLD_SLOP_PX)) cancelLoopHold()
                        predictor.record(ev)
                        addInputs(ev)
                        if ((toolState.shapeSnap || shapePenStroke || strokeTool == Tool.TAPE) && rulerEdge == 0) checkHold(ev.getX(pIndex), ev.getY(pIndex))
                    }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Second finger in the Zoom Window's panel: it pans and zooms the panel instead.
                if (strokeInPanel && strokeToolType == InputToolType.TOUCH) {
                    if (strokeTool == Tool.ERASER) {
                        editor.cancelErase()
                        scene.clearEraseTrails()
                        strokeTool = Tool.FOUNTAIN
                    }
                    count = 0 // no auto-advance for a cancelled stroke
                    cancelStroke()
                    zoomTouch = 2
                    zoomAnchor(ev, -1, pinch = true)
                    return
                }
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
        if (rulerEdge != 0) {
            // Drawing along the ruler: every point goes onto its edge.
            ruler.project(x, y, rulerEdge, rulerPt, rulerOutset)
            mapped[0] = rulerPt[0]; mapped[1] = rulerPt[1]
        } else {
            mapped[0] = x; mapped[1] = y
        }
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
        if (strokeTool != Tool.LASSO && stab > 0f) {
            // Stabilized: the steadied line runs a little behind the pen; the live ink reaches on
            // to the pen itself (replaced on every event, never saved). No guess beyond the pen:
            // with a steadied line, guesses overshot on every turn and felt like more lag.
            val savedT = lastT; val savedX = lastX; val savedY = lastY
            appendSample(
                predicted, ev.getX(p), ev.getY(p), ev.eventTime, ev.getPressure(p),
                ev.getAxisValue(MotionEvent.AXIS_TILT, p), ev.getAxisValue(MotionEvent.AXIS_ORIENTATION, p), record = false,
            )
            lastT = savedT; lastX = savedX; lastY = savedY
        } else if (strokeTool != Tool.LASSO) {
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
        if (deferInk) {
            // Kept back (no live ink) until the pen really moves; then all of it goes at once.
            try { pendingInk.add(real) } catch (_: IllegalArgumentException) {}
            if (abs(ev.getX(p) - tapeDownX) <= HOLD_SLOP_PX && abs(ev.getY(p) - tapeDownY) <= HOLD_SLOP_PX) return
            deferInk = false
            renderFront(FrontOp.Inputs(pendingInk, predicted, (lastT).coerceAtLeast(0L)))
            pendingInk = MutableStrokeInputBatch()
            return
        }
        renderFront(FrontOp.Inputs(real, predicted, (lastT).coerceAtLeast(0L)))
    }

    private fun appendSample(
        batch: MutableStrokeInputBatch, sx: Float, sy: Float, eventTime: Long,
        pressure: Float, tilt: Float, orientation: Float, record: Boolean,
    ) {
        map(sx, sy)
        var x = mapped[0]
        var y = mapped[1]
        if (record && stab > 0f) {
            steady(x, y)
            x = stabX; y = stabY
        }
        // Ink requires non-decreasing time and no exact duplicates.
        val t = (eventTime - strokeDownTime).coerceAtLeast(if (lastT < 0) 0 else lastT)
        if (x == lastX && y == lastY && t == lastT) return
        val stylus = strokeToolType == InputToolType.STYLUS
        var orient = orientation
        if (orient < 0f) orient += (2 * PI).toFloat()
        try {
            batch.add(
                strokeToolType, x, y, t, Brushes.STROKE_UNIT_CM,
                if (gamma != 1f && stylus) pressure.coerceIn(0f, 1f).pow(gamma) else pressure.coerceIn(0f, 1f),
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
        cancelLoopHold()
        cancelHoldSelect()
        val page = strokePage
        when (strokeTool) {
            Tool.TEXT, Tool.STICKY -> {
                endDrawing()
                if (page != null && abs(ev.x - dragDownSx) <= TAP_SLOP_PX && abs(ev.y - dragDownSy) <= TAP_SLOP_PX) {
                    map(ev.x, ev.y)
                    tapTool(strokeTool, page, mapped[0], mapped[1])
                }
            }
            Tool.SHAPE -> {
                endDrawing()
                val shape = shapePreview
                shapePreview = null
                // The preview stays until the placed shape is on the page (edits run on their own
                // thread): clearing it now left a frame with neither, a blink on lift.
                val shown = scene.overlay
                val placing = page != null && shape != null &&
                    !(!shapeMoved && abs(ev.x - dragDownSx) <= TAP_SLOP_PX && abs(ev.y - dragDownSy) <= TAP_SLOP_PX)
                if (placing) dropPreviewAfterEdits(shown) else { scene.overlay = Overlay(); requestScene() }
                if (page == null) return
                // A tap only if the pen never left the slop: a drawn circle ends where it began.
                val tapped = !shapeMoved && abs(ev.x - dragDownSx) <= TAP_SLOP_PX && abs(ev.y - dragDownSy) <= TAP_SLOP_PX
                val freehand = shapeFreehand
                shapeFreehand = false
                if (tapped) {
                    // A tap on a shape's line: its editor. On a picture, text box, sticky note or
                    // sticker: the lasso (to move it), like GoodNotes.
                    map(ev.x, ev.y)
                    val x = mapped[0]; val y = mapped[1]
                    val reach = SHAPE_TAP_DP * resources.displayMetrics.density / tv.scale
                    val shapeHit = page.objects.lastOrNull {
                        it is com.badnotes.ink.model.ShapeItem && !it.locked && it.bounds.inset(reach).contains(x, y) && it.hitsOutline(x, y, reach)
                    }
                    val hit = shapeHit ?: page.objectAt(x, y, includeLocked = false)?.takeIf { it !is com.badnotes.ink.model.ShapeItem }
                    if (hit != null) {
                        editor.selectObjects(page, listOf(hit), editor = shapeHit != null)
                        onObjectHeld?.invoke()
                    } else {
                        // A tap on empty paper: the chosen shape at a handy size, centred there.
                        onPlaceShape?.invoke(page, tappedShape(page, x, y))
                    }
                } else if (shape == null) {
                    return
                } else if (freehand) {
                    // Drawn by hand: the shape it looks like, else the box it was drawn in.
                    map(ev.x, ev.y)
                    val fn = shapeFree.size
                    if (fn < 2 || kotlin.math.hypot(mapped[0] - shapeFree[fn - 2], mapped[1] - shapeFree[fn - 1]) >= 1f) {
                        shapeFree.add(mapped[0]); shapeFree.add(mapped[1])
                    }
                    val drawn = recognizedFreehand() ?: run {
                        val b = shape.bounds
                        com.badnotes.ink.model.ShapeItem.create(0, toolState.shapeKind, b.left, b.top, b.right, b.bottom, toolState.shapeStyle())
                    }
                    onPlaceShape?.invoke(page, drawn)
                } else if (shape.kind == com.badnotes.ink.model.ShapeKind.CURVE) {
                    // The pen's path, smoothed, its ends where the pen started and lifted.
                    var pts = shapePath.toFloatArray()
                    map(ev.x, ev.y)
                    if (pts.size >= 2) {
                        val end = snapToShapes(page, mapped[0], mapped[1])
                        if (end != null) { pts[pts.size - 2] = end[0]; pts[pts.size - 1] = end[1] }
                    }
                    // The stabilized line trails the pen: it ends where the pen lifted.
                    if (pts.size >= 2) {
                        val endX = mapped[0]; val endY = mapped[1]
                        val n = pts.size
                        if (kotlin.math.hypot(endX - pts[n - 2], endY - pts[n - 1]) > 0.5f) {
                            val more = pts.copyOf(n + 2)
                            more[n] = endX; more[n + 1] = endY
                            snapToShapes(page, endX, endY)?.let { more[n] = it[0]; more[n + 1] = it[1] }
                            pts = more
                        }
                    }
                    val smooth = com.badnotes.ink.model.ShapeItem.smoothPath(pts, 8f / tv.scale.coerceAtLeast(0.25f), passes = 16)
                    onPlaceShape?.invoke(page, com.badnotes.ink.model.ShapeItem.fromPath(0, shape.kind, smooth, false, shape.style))
                } else {
                    onPlaceShape?.invoke(page, shape)
                }
            }
            Tool.ERASER -> {
                onEraseEnd?.invoke()
                editor.endErase()
                scene.overlay = scene.overlay.copy(eraserRadiusPx = 0f)
                endDrawing()
                requestScene()
            }
            Tool.LASSO -> {
                if (editorTouch) {
                    // A touch inside the shape editor that wasn't held (tap or drag): nothing changes.
                    editorTouch = false
                    cancelEditorHold()
                    endDrawing()
                    return
                }
                if (dragMode && liftPending) {
                    // Tapped the selection without moving it: nothing changed.
                    dragMode = false
                    liftPending = false
                    handle = -1
                    vertexIndex = -1
                    endDrawing()
                    showSelection(editor.selection.value ?: dragSel)
                    // Tap on an already selected text box (not a handle, not the hold that just
                    // selected it): edit its text.
                    val target = dragSel?.single?.takeIf { it is com.badnotes.ink.model.TextItem || it is com.badnotes.ink.model.StickyItem }
                    if (!dragFromHold && resizeTapped.not() && target != null && !target.locked && page != null) {
                        onEditText?.invoke(page, target, target.bounds.left, target.bounds.top)
                    }
                } else if (dragMode && vertexIndex >= 0) {
                    val edited = vertexEdited
                    vertexIndex = -1
                    vertexEdited = null
                    dragMode = false
                    if (edited != null) {
                        editor.dropReplaced(listOf(edited)) { post { showSelection(editor.selection.value); onDragging?.invoke(false) } }
                    } else {
                        editor.dropSelection(0f, 0f) { post { showSelection(editor.selection.value); onDragging?.invoke(false) } }
                    }
                    endDrawing()
                } else if (dragMode) {
                    map(ev.x, ev.y)
                    // A handle dragged turns/stretches; a handle touched but not dragged is no change.
                    val onHandle = handle >= 0
                    val xf = xform
                    var dx = 0f
                    var dy = 0f
                    var target: Page? = null
                    val sel = dragSel
                    if (!onHandle && sel != null) {
                        snapMove(sel, mapped[0] - dragStartX, mapped[1] - dragStartY, snapOut)
                        keepOnPage(sel, snapOut)
                        dx = snapOut[0]; dy = snapOut[1]
                        // Dropped with its middle on another page: it goes to that page.
                        val src = sel.page
                        val p = doc.pageAt(doc.pageLeft(src) + sel.bounds.centerX + dx, src.top + sel.bounds.centerY + dy)
                        if (p != null && p !== src) {
                            target = p
                            dx += doc.pageLeft(src) - doc.pageLeft(p)
                            dy += src.top - p.top
                        }
                    }
                    dragMode = false
                    handle = -1
                    xform = null
                    editor.dropSelection(dx, dy, xf, target) {
                        post {
                            showSelection(editor.selection.value)
                            onDragging?.invoke(false)
                        }
                    }
                    endDrawing()
                } else {
                    if (!lassoRect && snapped.not()) addInputs(ev)
                    renderFront(FrontOp.Cancel)
                    commit()
                    endDrawing()
                    if (lassoRect && count >= 2) {
                        // Rectangle lasso: its four corners are the loop.
                        val x0 = xs[0]; val y0 = ys[0]; val x1 = xs[1]; val y1 = ys[1]
                        xs[1] = x1; ys[1] = y0; xs[2] = x1; ys[2] = y1; xs[3] = x0; ys[3] = y1; count = 4
                        if (abs(x1 - x0) * tv.scale < TAP_SLOP_PX && abs(y1 - y0) * tv.scale < TAP_SLOP_PX) count = 1
                    }
                    if (page != null && isTap()) {
                        // A tap (no loop): select the object under it, locked ones too (to unlock them).
                        val obj = page.objectAt(xs[0], ys[0], includeLocked = true)
                        if (obj != null) editor.selectObjects(page, listOf(obj))
                    } else if (page != null && count >= 3) {
                        val poly = FloatArray(count * 2)
                        for (i in 0 until count) { poly[2 * i] = xs[i]; poly[2 * i + 1] = ys[i] }
                        val ts = toolState
                        // The loop stays on screen as the selection's outline (no blink while
                        // the selection is worked out); if it caught nothing it stays for its menu.
                        loopShown = poly
                        loopPage = page.uid
                        scene.overlay = Overlay(selectionPage = page.uid, outline = poly)
                        requestScene()
                        startAnts()
                        editor.select(
                            page, poly, { it: InkItem -> ts.lassoTakes(it) }, { it: com.badnotes.ink.model.PageObject -> ts.lassoTakes(it) },
                            onEmpty = { b -> post { onEmptyLasso?.invoke(page, b, poly) } },
                        )
                    }
                }
            }
            else -> {
                if (snapped && holdShape != null && page != null) {
                    // Draw and hold: the shape becomes an object. The scene draws it on top
                    // before the live preview goes, until its tiles show it: no blink.
                    placeHeldShape(page)
                    renderFront(FrontOp.Cancel)
                    commit()
                    endDrawing()
                    return
                }
                // A pen tap on a shape's line (GoodNotes): no dot, the shape is selected under the
                // Lasso with its handles; letting go of it brings the pen back.
                if (page != null && !snapped && !straightLine && strokeTool in SHAPE_TAP_TOOLS && isTap() &&
                    ev.eventTime - strokeDownTime < SHAPE_TAP_MS
                ) {
                    val reach = SHAPE_TAP_DP * resources.displayMetrics.density / tv.scale
                    val x = xs[0]; val y = ys[0]
                    val hit = page.objects.lastOrNull {
                        it is com.badnotes.ink.model.ShapeItem && !it.locked && it.bounds.inset(reach).contains(x, y) && it.hitsOutline(x, y, reach)
                    }
                    if (hit != null) {
                        renderFront(FrontOp.Cancel)
                        commit()
                        endDrawing()
                        editor.selectObjects(page, listOf(hit), editor = true)
                        onObjectHeld?.invoke()
                        return
                    }
                }
                if (page != null && !snapped && !straightLine && toolState.scribbleErase && strokeTool in SCRIBBLE_TOOLS) {
                    val gone = scribbledOut(page)
                    if (gone != null) {
                        // Scribble to erase: the scribble isn't kept, what it covered goes.
                        renderFront(FrontOp.Cancel)
                        commit()
                        endDrawing()
                        editor.deleteItems(page, gone.first, gone.second)
                        return
                    }
                }
                val loop = if (page != null && !snapped && !straightLine && toolState.circleLasso && strokeTool in SCRIBBLE_TOOLS) loopOf() else null
                val tap = tapeTap
                tapeTap = null
                if (tap != null && page != null && ev.eventTime - strokeDownTime < TAPE_TAP_MS &&
                    abs(ev.x - tapeDownX) <= HOLD_SLOP_PX && abs(ev.y - tapeDownY) <= HOLD_SLOP_PX
                ) {
                    // It was a tap on a tape: drop the dot, flip the tape.
                    renderFront(FrontOp.Cancel)
                    commit()
                    endDrawing()
                    editor.toggleTape(page, tap)
                    return
                }
                if (deferInk) {
                    deferInk = false
                    if (strokeTool == Tool.TAPE && !straightLine) {
                        // A tap with the Tape tool: no tape (it is drawn by dragging).
                        renderFront(FrontOp.Cancel)
                        commit()
                        endDrawing()
                        return
                    }
                    // The pen rested on a tape without moving: it was a dot after all.
                    if (pendingInk.size > 0) renderFront(FrontOp.Inputs(pendingInk, MutableStrokeInputBatch(), lastT.coerceAtLeast(0L)))
                    pendingInk = MutableStrokeInputBatch()
                }
                if (straightLine) straightTo(ev.x, ev.y, ev.eventTime, now = true) else if (!snapped) addInputs(ev)
                if (stab > 0f && !straightLine && !snapped) {
                    // The stabilized line ends where the pen lifted, not behind it.
                    val end = MutableStrokeInputBatch()
                    val p = ev.findPointerIndex(drawingPointerId).coerceAtLeast(0)
                    appendSample(
                        end, ev.getX(p), ev.getY(p), ev.eventTime, ev.getPressure(p),
                        ev.getAxisValue(MotionEvent.AXIS_TILT, p), ev.getAxisValue(MotionEvent.AXIS_ORIENTATION, p), record = false,
                    )
                    if (end.size > 0) renderFront(FrontOp.Inputs(end, MutableStrokeInputBatch(), lastT.coerceAtLeast(0L)))
                }
                val tool = strokeTool
                val pen = strokePen
                val time = strokeWallTime
                val replaced = recReplaced
                val color = toolState.colorOf(inkTool)
                val size = toolState.sizeOf(inkTool)
                renderFront(FrontOp.Finish { stroke ->
                    // Render thread: into the model before the commit frame draws the scene.
                    // Ink stays on its page: what was written past the page's edge is cut off.
                    val pieces = if (page != null) StrokeOps.clipToBox(stroke, page.width, page.height) else null
                    if (page != null && pieces != null) {
                        val items = pieces.map { s ->
                            val pid = NoteDocument.nextId()
                            InkItem(pid, pid, tool, color, size, s, pen = pen)
                        }
                        if (items.isNotEmpty()) {
                            editor.commitStrokes(page, items, time, replaced)
                            for (it in items) scene.addPending(page, it, page.version)
                        }
                    } else if (page != null) {
                        val id = NoteDocument.nextId()
                        val item = InkItem(id, id, tool, color, size, stroke, pen = pen, time = time)
                        editor.commitStroke(page, item, replaced = replaced)
                        // Circle to lasso: a loop can be held to become a lasso selection.
                        if (loop != null) lastLoop = LastLoop(page, item, loop, android.os.SystemClock.uptimeMillis())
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
        cancelLoopHold()
        cancelEditorHold()
        editorTouch = false
        holdShape = null
        holdPts = null
        tapeTap = null
        deferInk = false
        cancelHoldSelect()
        handle = -1
        xform = null
        vertexIndex = -1
        vertexEdited = null
        if (strokeTool == Tool.ERASER) editor.endErase()
        if (strokeTool == Tool.SHAPE && shapePreview != null) {
            shapePreview = null
            scene.overlay = Overlay()
        }
        if (dragMode && !liftPending) editor.dropSelection(0f, 0f) { post { showSelection(editor.selection.value); onDragging?.invoke(false) } }
        dragMode = false
        liftPending = false
        renderFront(FrontOp.Cancel)
        commit()
        endDrawing()
    }

    private fun endDrawing() {
        if (strokeInPanel) {
            // Auto-advance: written into the panel's right strip, the window moves on once the
            // pen rests.
            val p = zoom.page
            if (zoom.autoAdvance && p != null && strokeTool in Ruler.FOLLOWS && count > 0) {
                val edge = zoom.ox + zoom.boxW(p) * (1f - ZoomWindow.MARGIN)
                var far = false
                for (i in 0 until count) if (xs[i] > edge) { far = true; break }
                if (far) postDelayed(zoomAdvance, ZOOM_ADVANCE_MS)
            }
            strokeInPanel = false
            if (panelEraserR > 0f) { panelEraserR = 0f; requestScene() }
        }
        // The eraser ring goes with the touch, however it ended (lifted, cancelled, turned into a pinch).
        if (scene.overlay.eraserRadiusPx > 0f) { scene.overlay = scene.overlay.copy(eraserRadiusPx = 0f); requestScene() }
        if (rulerEdge != 0) {
            // The length drawn along the ruler shows in its pill.
            if (count >= 2) ruler.measured = kotlin.math.hypot(xs[count - 1] - xs[0], ys[count - 1] - ys[0])
            rulerEdge = 0
        }
        recEnd()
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
        scene.onTop = { c, v -> drawOnTop(c, v) }
        editor.onEraseApplied = { page, seq, version -> scene.markEraseApplied(page, seq, version) }
        scene.onOverlay = { o ->
            if (editor.log != null && android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) recordOverlay(o)
        }
        // Pages added, moved or trashed: the scroll stays inside the note, the page label updates.
        editor.onLayoutChanged = {
            post {
                // A turned page can make the note wider: fit the width again.
                viewport.onSize(width, height)
                if (zoom.open) {
                    zoom.pageIndex = zoom.pageIndex.coerceIn(0, doc.pages.size - 1)
                    zoomChanged()
                }
                onViewportMoved?.invoke(viewport.currentPage() + 1, doc.pages.size)
                requestScene()
            }
        }
    }

    /** How far through the note the view is, 0 (start) to 1 (end); null when it all fits on screen. */
    fun scrollFraction(): Float? {
        val r = viewport.scrollRange()
        val s = viewport.state
        val horizontal = doc.mode == com.badnotes.ink.model.PageLayout.HORIZONTAL
        val lo = if (horizontal) r[0] else r[2]
        val hi = if (horizontal) r[1] else r[3]
        if (hi - lo < 4) return null
        val at = if (horizontal) s.tx else s.ty
        return ((hi - at) / (hi - lo).toFloat()).coerceIn(0f, 1f)
    }

    /** Scrolls to [f] of the way through the note (the page slider). */
    fun scrollToFraction(f: Float) {
        val r = viewport.scrollRange()
        val s = viewport.state
        val horizontal = doc.mode == com.badnotes.ink.model.PageLayout.HORIZONTAL
        val lo = if (horizontal) r[0] else r[2]
        val hi = if (horizontal) r[1] else r[3]
        val at = hi - f.coerceIn(0f, 1f) * (hi - lo)
        scroller.forceFinished(true)
        settleFrom = null
        if (horizontal) viewport.setTranslation(at, s.ty) else viewport.setTranslation(s.tx, at)
        onViewportMoved?.invoke(viewport.currentPage() + 1, doc.pages.size)
        requestScene()
    }

    val scrollsSideways: Boolean get() = doc.mode == com.badnotes.ink.model.PageLayout.HORIZONTAL

    /** Scrolls so page [index] (0-based) starts near the top of the screen. */
    fun scrollToPage(index: Int) {
        val target = viewport.stateForPage(index) ?: return
        scroller.forceFinished(true)
        settleFrom = null
        viewport.setState(target)
        onViewportMoved?.invoke(viewport.currentPage() + 1, doc.pages.size)
        requestScene()
    }

    // ---------------- page layout (scrolling direction, two pages) ----------------

    /** Horizontal scrolling for notes that don't choose (the app's default, saved by the screen). */
    @Volatile var horizontalByDefault = false

    /** The layout for this note on a view [w] px wide. */
    private fun layoutFor(w: Int): com.badnotes.ink.model.PageLayout {
        val horizontal = doc.horizontalScroll ?: horizontalByDefault
        val wide = w / resources.displayMetrics.density >= TWO_PAGES_MIN_DP
        return when {
            horizontal -> com.badnotes.ink.model.PageLayout.HORIZONTAL
            doc.twoPages && wide -> if (doc.coverAlone) com.badnotes.ink.model.PageLayout.TWO_PAGES_COVER else com.badnotes.ink.model.PageLayout.TWO_PAGES
            else -> com.badnotes.ink.model.PageLayout.VERTICAL
        }
    }

    /** True if two pages side by side fit this view (a wide screen). */
    fun twoPagesFit(): Boolean = width / resources.displayMetrics.density >= TWO_PAGES_MIN_DP

    /** The note's layout settings changed: lay the pages out again, staying on the same page at 100%. */
    fun applyLayout() {
        if (width <= 0) return
        val page = viewport.currentPage()
        doc.setMode(layoutFor(width))
        viewport.onSize(width, height)
        viewport.setState(viewport.state.copy(scale = viewport.fit))
        onZoomChanged?.invoke(viewport.zoomPercent)
        scrollToPage(page)
    }

    /**
     * Scrolling sideways at the fitted zoom, a swipe turns one page (GoodNotes): the page that
     * was swiped towards, or the one mostly in view, glides into place.
     */
    private fun snapToPage(vx: Float): Boolean {
        if (doc.mode != com.badnotes.ink.model.PageLayout.HORIZONTAL) return false
        if (viewport.state.scale > viewport.fit * 1.05f) return false
        val cur = viewport.currentPage()
        val target = when {
            vx < -FLING_MIN_PX_S -> cur + 1
            vx > FLING_MIN_PX_S -> cur - 1
            else -> cur
        }.coerceIn(0, doc.pages.size - 1)
        val to = viewport.stateForPage(target) ?: return false
        scroller.forceFinished(true)
        settleFrom = viewport.state
        settleTo = to
        settleStart = System.nanoTime()
        requestScene()
        return true
    }

    // ---------------- reading mode ----------------

    /** Reading mode: nothing writes; pen and finger scroll and zoom; a tap on tape reveals it. */
    @Volatile var readOnly = false
        set(value) {
            field = value
            if (value && drawing) cancelStroke()
        }
    /** Reading mode: a tap that hit nothing (shows or hides the reading bar). */
    var onReadingTap: (() -> Unit)? = null

    /** Auto-scroll in reading mode: moves the pages by [d] px along the scrolling direction; false at the end. */
    fun autoScroll(d: Float): Boolean {
        val before = viewport.state
        if (doc.mode == com.badnotes.ink.model.PageLayout.HORIZONTAL) viewport.panBy(-d, 0f) else viewport.panBy(0f, -d)
        val moved = viewport.state != before
        if (moved) {
            onViewportMoved?.invoke(viewport.currentPage() + 1, doc.pages.size)
            requestScene()
        }
        return moved
    }

    /** Render thread: what goes over everything (laser, ruler, zoom box), in screen pixels. */
    private val panelEraserPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 2f
        color = 0x99000000.toInt()
    }

    // ---------------- search (BadNotes): the found words light up amber for a few seconds ----------------

    private class SearchMark(val uid: Int, val rects: List<RectF>, val at: Long)

    @Volatile private var searchMark: SearchMark? = null
    private val searchPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFC107.toInt() }
    private val searchTmp = RectF()
    private val searchMatrix = Matrix()

    /** True while the pen is writing a stroke (reading handwriting for search waits for it). */
    val penDown: Boolean get() = drawing

    /**
     * Lights up [rects] (page units) on [page] and goes there, unless the first is already in
     * view. With no rects, just goes to the page.
     */
    fun showSearchHit(page: Page, rects: List<RectF>) {
        bringIntoView(page, rects.firstOrNull())
        searchMark = if (rects.isEmpty()) null else SearchMark(page.uid, rects, android.os.SystemClock.uptimeMillis())
        removeCallbacks(searchFade)
        if (rects.isNotEmpty()) postDelayed(searchFade, SEARCH_SHOW_MS - SEARCH_FADE_MS)
        requestScene()
    }

    /** Goes to [page] and brings [target] (page units) into the upper part of the view, unless it's already in view. */
    fun bringIntoView(page: Page, target: RectF?) {
        val s = viewport.state
        val inView = target != null && doc.pages.getOrNull(page.index) === page && run {
            val r = RectF(target) // (the draw thread uses searchTmp)
            s.pageToScreen(doc, page).mapRect(r)
            r.left >= 0f && r.top >= 0f && r.right <= s.width && r.bottom <= s.height
        }
        if (!inView) {
            var t = viewport.stateForPage(page.index) ?: return
            if (target != null) {
                val k = t.scale
                val docY = page.top + target.centerY()
                val docX = doc.pageLeft(page) + target.centerX()
                val sy = t.docToScreenY(docY)
                if (sy < t.height * 0.12f || sy > t.height * 0.85f) t = t.copy(ty = t.height * 0.4f - docY * k)
                val sx = t.docToScreenX(docX)
                if (sx < 0f || sx > t.width) t = t.copy(tx = t.width / 2f - docX * k)
            }
            scroller.forceFinished(true)
            settleFrom = null
            viewport.setState(t)
            onViewportMoved?.invoke(viewport.currentPage() + 1, doc.pages.size)
            requestScene()
        }
    }

    // ---------------- tape quiz: a ring round the tape being asked ----------------

    private class QuizMark(val uid: Int, val rect: RectF)

    @Volatile private var quizMark: QuizMark? = null
    private val quizPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
        color = 0xFF1A73E8.toInt()
    }
    private val quizTmp = RectF()

    /** Rings [rect] on [page] (the tape the quiz is asking), or nothing. */
    fun setQuizMark(page: Page?, rect: RectF?) {
        quizMark = if (page == null || rect == null) null else QuizMark(page.uid, RectF(rect))
        requestScene()
    }

    private fun drawQuizMark(canvas: Canvas, view: ViewState) {
        val m = quizMark ?: return
        val page = doc.page(m.uid) ?: return
        quizTmp.set(m.rect)
        view.pageToScreen(doc, page).mapRect(quizTmp)
        val pad = 6f * resources.displayMetrics.density
        quizTmp.inset(-pad, -pad)
        canvas.drawRoundRect(quizTmp, pad, pad, quizPaint)
    }

    /** Takes the search's light off the page. */
    fun clearSearchHit() {
        removeCallbacks(searchFade)
        if (searchMark != null) { searchMark = null; requestScene() }
    }

    /** Fades the light out over its last moments, then takes it off. */
    private val searchFade = object : Runnable {
        override fun run() {
            val m = searchMark ?: return
            if (android.os.SystemClock.uptimeMillis() - m.at >= SEARCH_SHOW_MS) {
                searchMark = null
            } else postOnAnimation(this)
            requestScene()
        }
    }

    private fun drawSearchMark(canvas: Canvas, view: ViewState) {
        val m = searchMark ?: return
        val page = doc.page(m.uid) ?: return
        val left = SEARCH_SHOW_MS - (android.os.SystemClock.uptimeMillis() - m.at)
        val fade = (left.toFloat() / SEARCH_FADE_MS).coerceIn(0f, 1f)
        if (fade <= 0f) return
        searchPaint.alpha = (0.45f * 255f * fade).toInt()
        view.pageToScreen(doc, page, searchMatrix)
        val radius = 3f * resources.displayMetrics.density
        for (r in m.rects) {
            searchTmp.set(r)
            searchTmp.inset(-2f, -2f)
            searchMatrix.mapRect(searchTmp)
            canvas.drawRoundRect(searchTmp, radius, radius, searchPaint)
        }
    }

    private fun drawOnTop(canvas: Canvas, view: ViewState) {
        drawSearchMark(canvas, view)
        drawQuizMark(canvas, view)
        if (panelEraserR > 0f) canvas.drawCircle(panelEraserX, panelEraserY, panelEraserR, panelEraserPaint)
        ruler.draw(canvas, view)
        val pv = scene.panel
        if (pv == null) {
            laser.draw(canvas, view, doc, laserSizePx)
        } else {
            // The laser shows on the page and in the Zoom Window's panel, each at its zoom.
            val r = pv.left + pv.view.width
            val b = pv.top + pv.view.height
            canvas.save()
            canvas.clipOutRect(pv.left, pv.top, r, b)
            laser.draw(canvas, view, doc, laserSizePx)
            canvas.restore()
            canvas.save()
            canvas.clipRect(pv.left, pv.top, r, b)
            canvas.translate(pv.left, pv.top)
            laser.draw(canvas, pv.view, doc, laserSizePx)
            canvas.restore()
        }
    }

    private fun eraseAt(sx: Float, sy: Float) {
        val page = strokePage ?: return
        map(sx, sy)
        val radius = toolState.sizeOf(Tool.ERASER) / 2f // size = diameter; the ring shows exactly what is erased
        val seq = ++eraseSeq
        val allowed = toolState.eraseAllowed()
        editor.erase(page, eraseLastX, eraseLastY, mapped[0], mapped[1], radius, toolState.eraserMode, seq, allowed)
        // Precise eraser feedback without waiting for tiles: the swept area shows the page without
        // what is being erased (paper; with "Erase only", the kinds that stay are drawn again).
        if (toolState.eraserMode == com.badnotes.ink.model.EraserMode.PRECISE) {
            scene.addEraseTrail(page, eraseLastX, eraseLastY, mapped[0], mapped[1], radius, seq, allowed)
        }
        eraseLastX = mapped[0]; eraseLastY = mapped[1]
        if (strokeInPanel) {
            // The ring is drawn over the panel (the scene's overlay is for the main view).
            panelEraserX = sx; panelEraserY = sy
            panelEraserR = radius * (zoom.page?.let { zoom.scale(it) } ?: viewport.state.scale)
        } else scene.overlay = scene.overlay.copy(eraserX = sx, eraserY = sy, eraserRadiusPx = radius * viewport.state.scale)
        // The eraser does not use the front layer, so the scene can refresh during the gesture.
        if (framePending.not()) {
            framePending = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private fun dragTo(ev: MotionEvent) {
        if (liftPending) {
            if (abs(ev.x - dragDownSx) <= TAP_SLOP_PX && abs(ev.y - dragDownSy) <= TAP_SLOP_PX) return
            liftNow()
        }
        map(ev.x, ev.y)
        val sel = dragSel
        val shape = sel?.single as? com.badnotes.ink.model.ShapeItem
        if (vertexIndex >= 0 && shape != null) {
            val edited: com.badnotes.ink.model.ShapeItem
            val p: FloatArray
            if (shape.kind == com.badnotes.ink.model.ShapeKind.ELLIPSE) {
                // A circle's point pulls only its own side: it becomes an oval.
                edited = shape.withEllipsePoint(vertexIndex, mapped[0], mapped[1])
                p = edited.editPoints()
            } else {
                p = shape.pageOutline()
                p[2 * vertexIndex] = mapped[0]; p[2 * vertexIndex + 1] = mapped[1]
                edited = com.badnotes.ink.model.ShapeItem.fromPath(shape.id, shape.kind?.takeIf { it.isLine }, p, shape.closed, shape.style)
                    .copy(z = shape.z, locked = shape.locked) as com.badnotes.ink.model.ShapeItem
            }
            vertexEdited = edited
            scene.overlay = scene.overlay.copy(floatingObjects = listOf(edited), vertices = p, frame = null, selectionBounds = null, handles = false)
            if (!framePending) {
                framePending = true
                Choreographer.getInstance().postFrameCallback(frameCallback)
            }
            return
        }
        scene.overlay = if (handle >= 0 && sel != null) {
            val xf = transformFor(sel.frame, handle, mapped[0], mapped[1])
            xform = xf
            scene.overlay.copy(floatMatrix = xf.m, floatXform = xf, frame = xf.apply(sel.frame), floatDx = 0f, floatDy = 0f)
        } else if (sel != null) {
            val lines = snapMove(sel, mapped[0] - dragStartX, mapped[1] - dragStartY, snapOut)
            keepOnPage(sel, snapOut)
            scene.overlay.copy(floatDx = snapOut[0], floatDy = snapOut[1], guides = lines)
        } else {
            scene.overlay.copy(floatDx = mapped[0] - dragStartX, floatDy = mapped[1] - dragStartY)
        }
        if (!framePending) {
            framePending = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    /**
     * Moving [sel] by (out[0], out[1]) (its page's units): it may go partly off the page (that part
     * is hidden, and comes back when moved onto the page again) but a strip of it stays on the
     * page it lands on, so it can always be seen and picked up again. Adjusts [out] in place.
     */
    private fun keepOnPage(sel: Selection, out: FloatArray) {
        val src = sel.page
        val ox0 = doc.pageLeft(src)
        val dest = doc.pageAt(ox0 + sel.bounds.centerX + out[0], src.top + sel.bounds.centerY + out[1]) ?: src
        // The bounds where they would land, in the units of the page they land on.
        val ox = doc.pageLeft(dest) - ox0
        val oy = dest.top - src.top
        val b = sel.bounds.offset(out[0] - ox, out[1] - oy)
        val keep = KEEP_ON_PAGE_DP * resources.displayMetrics.density / tv.scale
        val kx = minOf(keep, b.width)
        val ky = minOf(keep, b.height)
        out[0] += when {
            b.right < kx -> kx - b.right
            b.left > dest.width - kx -> dest.width - kx - b.left
            else -> 0f
        }
        out[1] += when {
            b.bottom < ky -> ky - b.bottom
            b.top > dest.height - ky -> dest.height - ky - b.top
            else -> 0f
        }
    }

    /** A stroke in the panel: the page's matrix in the main view, to show it live there too. */
    private fun mirrorMatrix(page: Page): Matrix? =
        if (!strokeInPanel) null else Matrix().also { viewport.state.pageToScreen(doc, page, it) }

    /** Where that live copy may draw: the page in the main view, above the panel. */
    private fun mirrorRect(page: Page): RectF? {
        if (!strokeInPanel) return null
        val r = RectF(0f, 0f, page.width, page.height)
        val m = Matrix()
        viewport.state.pageToScreen(doc, page, m)
        m.mapRect(r)
        return if (r.intersect(0f, 0f, width.toFloat(), zoom.top)) r else null
    }

    private fun pageScreenRect(page: Page): RectF =
        RectF(0f, 0f, page.width, page.height).also {
            pageToScreen.mapRect(it)
            // In the Zoom Window the live ink stays inside the panel.
            if (strokeInPanel) it.intersect(zoom.left, zoom.top, zoom.left + zoom.width, zoom.top + zoom.height)
        }

    /** A tap with the Text or Sticky tool at (x, y) on [page] (page units). */
    /** Shape tool: where the drag started (page units) and the shape it makes so far. */
    private var shapeX0 = 0f
    private var shapeY0 = 0f
    private var shapePreview: com.badnotes.ink.model.ShapeItem? = null

    /** Curved arrow: the pen's path so far (page units, x, y interleaved). */
    private val shapePath = ArrayList<Float>()

    /** Shape tool: every point the pen went through (page units), for a shape drawn by hand. */
    private val shapeFree = ArrayList<Float>()
    /** Shape tool: the pen left the tap slop at some point (so the touch isn't a tap). */
    private var shapeMoved = false
    /** Shape tool: this drag is a shape drawn by hand, not a box dragged out. */
    private var shapeFreehand = false

    /**
     * The path so far is drawn by hand: much longer than the straight line from its start to
     * where it went furthest (a dragged box goes more or less straight; a drawn circle doesn't).
     */
    private fun isFreehand(): Boolean {
        val p = shapeFree
        val n = p.size / 2
        if (n < 6) return false
        var len = 0f
        var far = 0f
        for (i in 1 until n) {
            len += kotlin.math.hypot(p[2 * i] - p[2 * i - 2], p[2 * i + 1] - p[2 * i - 1])
            far = maxOf(far, kotlin.math.hypot(p[2 * i] - p[0], p[2 * i + 1] - p[1]))
        }
        return far > 0f && len > 1.6f * far
    }

    /** A closed shape drawn by hand with the Shape tool, made clean (null: not recognised). */
    private fun recognizedFreehand(): com.badnotes.ink.model.ShapeItem? {
        val p = shapeFree
        val n = p.size / 2
        if (n < 6) return null
        val xs = FloatArray(n) { p[2 * it] }
        val ys = FloatArray(n) { p[2 * it + 1] }
        val r = com.badnotes.ink.engine.SmartShapes.recognize(xs, ys, n) ?: return null
        if (!r.closed || r.points.size < 6) return null
        return shapeFromRecognized(r, r.points, 0, toolState.shapeStyle())
    }

    /**
     * "Snap to other shapes": the nearest point on another shape's outline within reach of (x, y)
     * (page units), or null.
     */
    private fun snapToShapes(page: Page, x: Float, y: Float): FloatArray? {
        if (!toolState.shapeSnapOthers) return null
        val reach = SNAP_SHAPE_DP * resources.displayMetrics.density / tv.scale
        var best: FloatArray? = null
        var bestD = reach
        for (o in page.objects) {
            if (o !is com.badnotes.ink.model.ShapeItem) continue
            if (!o.bounds.inset(reach).contains(x, y)) continue
            val p = o.pageOutline()
            val n = p.size / 2
            val segs = if (o.closed) n else n - 1
            for (i in 0 until segs) {
                val j = (i + 1) % n
                val ax = p[2 * i]; val ay = p[2 * i + 1]; val bx = p[2 * j]; val by = p[2 * j + 1]
                val dx = bx - ax; val dy = by - ay
                val len2 = dx * dx + dy * dy
                val t = if (len2 < 1e-6f) 0f else (((x - ax) * dx + (y - ay) * dy) / len2).coerceIn(0f, 1f)
                val qx = ax + t * dx; val qy = ay + t * dy
                val d = kotlin.math.hypot(x - qx, y - qy)
                if (d <= bestD) { bestD = d; best = floatArrayOf(qx, qy) }
            }
            // Corners first: a point within reach of a vertex snaps to the vertex itself.
            for (i in 0 until n) {
                if (kotlin.math.hypot(x - p[2 * i], y - p[2 * i + 1]) <= reach * 0.6f) return floatArrayOf(p[2 * i], p[2 * i + 1])
            }
        }
        return best
    }

    /**
     * The Shape tool's shape for a tap at (x, y) on [page] (page units): about a sixth of the
     * shorter side of what is on screen (so the same size to the eye at any zoom), centred on
     * the tap and kept on the page. Lines go across.
     */
    private fun tappedShape(page: Page, x: Float, y: Float): com.badnotes.ink.model.ShapeItem {
        val kind = toolState.shapeKind
        val side = (minOf(tv.width, tv.height) * TAP_SHAPE_FRACTION / tv.scale)
            .coerceAtMost(minOf(page.width, page.height) * 0.8f).coerceAtLeast(8f)
        val w = if (kind.isLine) side * 1.3f else side
        val h = if (kind.isLine) side * 0.5f else side
        val cx = x.coerceIn(w / 2, (page.width - w / 2).coerceAtLeast(w / 2))
        val cy = y.coerceIn(h / 2, (page.height - h / 2).coerceAtLeast(h / 2))
        val style = toolState.shapeStyle()
        return when (kind) {
            com.badnotes.ink.model.ShapeKind.LINE, com.badnotes.ink.model.ShapeKind.ARROW ->
                com.badnotes.ink.model.ShapeItem.create(0, kind, cx - w / 2, cy, cx + w / 2, cy, style)
            com.badnotes.ink.model.ShapeKind.CURVE -> com.badnotes.ink.model.ShapeItem.fromPath(
                0, kind, com.badnotes.ink.model.ShapeItem.smoothPath(
                    floatArrayOf(cx - w / 2, cy + h / 2, cx - w / 4, cy - h / 4, cx, cy - h / 2, cx + w / 4, cy - h / 4, cx + w / 2, cy + h / 2),
                    8f / tv.scale.coerceAtLeast(0.25f), passes = 16,
                ),
                false, style,
            )
            else -> com.badnotes.ink.model.ShapeItem.create(0, kind, cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, style)
        }
    }

    /**
     * Clears the shape preview [shown] once the edits queued so far (the placed shape) are done,
     * unless something else (the new selection) has replaced it meanwhile.
     */
    private fun dropPreviewAfterEdits(shown: Overlay) {
        // after this event's placeShape has queued its edit
        post {
            editor.editDispatcher.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable {
                post {
                    if (scene.overlay === shown) { scene.overlay = Overlay(); requestScene() }
                }
            })
        }
    }

    /** A shape drawn with the Shape tool: place it (and select it) on [page]. */
    var onPlaceShape: ((page: Page, shape: com.badnotes.ink.model.ShapeItem) -> Unit)? = null

    /** Shape tool drag to (sx, sy): the shape from the start to here, shown live. */
    private fun shapeTo(sx: Float, sy: Float) {
        val page = strokePage ?: return
        map(sx, sy)
        // The pen's whole path (page units): a closed shape drawn by hand is recognised on lift.
        val fn = shapeFree.size
        if (fn < 2 || kotlin.math.hypot(mapped[0] - shapeFree[fn - 2], mapped[1] - shapeFree[fn - 1]) >= 1f) {
            shapeFree.add(mapped[0]); shapeFree.add(mapped[1])
        }
        if (abs(sx - dragDownSx) > TAP_SLOP_PX || abs(sy - dragDownSy) > TAP_SLOP_PX) shapeMoved = true
        if (!shapeMoved) return
        var x1 = mapped[0]
        var y1 = mapped[1]
        val kind = toolState.shapeKind
        if (!kind.isLine && (shapeFreehand || isFreehand())) {
            // Drawn by hand (the path bends round, not a straight drag): show the pen's path,
            // made into a clean shape when the pen lifts.
            shapeFreehand = true
            val shape = com.badnotes.ink.model.ShapeItem.fromPath(Long.MAX_VALUE / 2, null, shapeFree.toFloatArray(), false, toolState.shapeStyle().copy(fill = 0))
            shapePreview = shape
            scene.overlay = Overlay(selectionPage = page.uid, floatingObjects = listOf(shape), preview = true)
            if (!framePending) {
                framePending = true
                Choreographer.getInstance().postFrameCallback(frameCallback)
            }
            return
        }
        if (kind == com.badnotes.ink.model.ShapeKind.CURVE) {
            // Curved arrow: follows the pen through the stabilizer (at 100%: the line trails the
            // pen a little and leaves out the shake); smoothed again when the pen lifts.
            steady(x1, y1)
            x1 = stabX; y1 = stabY
            val n = shapePath.size
            if (n < 2 || kotlin.math.hypot(x1 - shapePath[n - 2], y1 - shapePath[n - 1]) >= 1.5f) { shapePath.add(x1); shapePath.add(y1) }
            val pts = shapePath.toFloatArray()
            snapToShapes(page, x1, y1)?.let { pts[pts.size - 2] = it[0]; pts[pts.size - 1] = it[1] }
            val shape = com.badnotes.ink.model.ShapeItem.fromPath(Long.MAX_VALUE / 2, kind, pts, false, toolState.shapeStyle())
            shapePreview = shape
            scene.overlay = Overlay(selectionPage = page.uid, floatingObjects = listOf(shape), preview = true)
            if (!framePending) {
                framePending = true
                Choreographer.getInstance().postFrameCallback(frameCallback)
            }
            return
        }
        // An end on another shape's edge joins it; else a line snaps to level/upright/45 degrees.
        val joined = if (kind.isLine) snapToShapes(page, x1, y1) else null
        if (joined != null) { x1 = joined[0]; y1 = joined[1] }
        if (joined == null && kind.isLine && kind != com.badnotes.ink.model.ShapeKind.ELBOW) {
            // A line within 5 degrees of level, upright or a diagonal goes exactly there.
            val dx = x1 - shapeX0; val dy = y1 - shapeY0
            val len = kotlin.math.hypot(dx, dy)
            val a = Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble())
            val q = Math.round(a / 45.0) * 45.0
            if (abs(a - q) <= 5.0) {
                val r = Math.toRadians(q)
                x1 = shapeX0 + (len * kotlin.math.cos(r)).toFloat()
                y1 = shapeY0 + (len * kotlin.math.sin(r)).toFloat()
            }
        }
        val shape = com.badnotes.ink.model.ShapeItem.create(Long.MAX_VALUE / 2, kind, shapeX0, shapeY0, x1, y1, toolState.shapeStyle())
        shapePreview = shape
        scene.overlay = Overlay(selectionPage = page.uid, floatingObjects = listOf(shape), preview = true)
        if (!framePending) {
            framePending = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private fun tapTool(tool: Tool, page: Page, x: Float, y: Float) {
        val hit = page.objectAt(x, y, includeLocked = false)
        when {
            tool == Tool.TEXT -> onEditText?.invoke(page, hit as? com.badnotes.ink.model.TextItem, x, y)
            hit is com.badnotes.ink.model.StickyItem -> onEditText?.invoke(page, hit, x, y)
            else -> onPlaceSticky?.invoke(page, x, y)
        }
    }

    // ---------------- stabilization ----------------

    /** Settings of the pen drawing the current stroke (saved with it). */
    private var strokePen = PenSettings()
    /** Stabilization 0..1 of the current stroke (0 = off) and its pressure curve exponent. */
    private var stab = 0f
    private var gamma = 1f
    private var stabSize = 1f
    private var stabStarted = false
    private var stabX = 0f
    private var stabY = 0f

    /**
     * Steadies the pen position (page units) into [stabX]/[stabY]. The steadied point moves only
     * part of the way to the pen on each sample: most when the pen moves slowly (where a shaky
     * hand shows and lag can't be felt), less when it moves fast. It never trails the pen by
     * more than a leash that grows with the setting, so letters keep their corners. Causal, so
     * the live line and the saved line are the same; the stroke still ends at the pen (see
     * finishStroke). Same method as badnotes-app's stabilization.
     */
    private fun steady(x: Float, y: Float) {
        if (!stabStarted) {
            stabStarted = true
            stabX = x; stabY = y
            return
        }
        val setting = stab * 0.95f
        val amount = minOf(1f - (1f - setting) * (1f - setting), 0.95f)
        val fastMove = maxOf(stabSize * 1.5f, 2f)
        val dx = x - stabX
        val dy = y - stabY
        val slowness = 1f - minOf(kotlin.math.hypot(dx, dy) / fastMove, 1f)
        val fast = 0.4f + 0.5f * setting
        val hold = fast + (1f - fast) * slowness * slowness
        stabX += dx * (1f - amount * hold)
        stabY += dy * (1f - amount * hold)
        val lx = x - stabX
        val ly = y - stabY
        val lag = kotlin.math.hypot(lx, ly)
        val leash = maxOf(stabSize * 2f, 3f) * (1f + 6f * setting)
        if (lag > leash) {
            stabX = x - lx / lag * leash
            stabY = y - ly / lag * leash
        }
    }

    // ---------------- straight highlighter ----------------

    private var straightLine = false
    private var straightX = 0f
    private var straightY = 0f

    /** Redraws the live highlighter as one straight segment from the start point to the pen. */
    // The straight line is redrawn whole on each move; the pen sends far more moves than the
    // screen shows (and a patterned tape is costly to draw), so moves are drawn at most once a
    // frame: the last one wins, and a held pen still gets its last spot drawn.
    private var straightLastDraw = 0L
    private var straightPendingX = 0f
    private var straightPendingY = 0f
    private var straightPendingT = 0L
    private val straightFlush = Runnable { if (drawing && straightLine) drawStraight(straightPendingX, straightPendingY, straightPendingT) }

    private fun straightTo(sx: Float, sy: Float, eventTime: Long, now: Boolean = false) {
        straightPendingX = sx; straightPendingY = sy; straightPendingT = eventTime
        removeCallbacks(straightFlush)
        val since = android.os.SystemClock.uptimeMillis() - straightLastDraw
        if (!now && since < STRAIGHT_FRAME_MS) {
            postDelayed(straightFlush, STRAIGHT_FRAME_MS - since)
            return
        }
        drawStraight(sx, sy, eventTime)
    }

    private fun drawStraight(sx: Float, sy: Float, eventTime: Long) {
        straightLastDraw = android.os.SystemClock.uptimeMillis()
        map(sx, sy)
        var x = mapped[0]
        var y = mapped[1]
        // "Only level or upright": the highlighter's line keeps to 0° or 90°
        if (strokeTool == Tool.HIGHLIGHTER && toolState.highlightLevel) {
            if (kotlin.math.abs(x - straightX) >= kotlin.math.abs(y - straightY)) y = straightY else x = straightX
        }
        if (x == straightX && y == straightY) return
        val batch = MutableStrokeInputBatch()
        try {
            // Many close points a few ms apart, like the box lasso: just the two ends, seconds
            // apart (the hold), the smoothing sometimes stopped far short of the end for a frame
            // (a held tape blinked to a fifth of its length). Highlighter and tape don't change
            // with speed, so the line looks the same.
            val n = STRAIGHT_POINTS
            for (i in 0..n) {
                val f = i / n.toFloat()
                batch.add(strokeToolType, straightX + (x - straightX) * f, straightY + (y - straightY) * f, i * 4L, Brushes.STROKE_UNIT_CM, 0.5f)
            }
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
        currentBrush ?: return
        if (strokeTool == Tool.TAPE) {
            // Draw and hold: the tape becomes a straight strip from its start to the pen, and
            // follows the pen (pivots) until it lifts.
            if (straightLine) return
            straightLine = true
            straightX = xs[0]; straightY = ys[0]
            straightTo(holdAnchorX, holdAnchorY, android.os.SystemClock.uptimeMillis())
            return
        }
        // Pens and the highlighter: a clean shape (an object once the pen lifts, its line tapped
        // or held like any shape); moving the pen still held scales and turns it.
        val r = com.badnotes.ink.engine.SmartShapes.recognize(xs, ys, count) ?: return
        if (r.points.size < 4) return
        snapped = true
        holdShape = r
        holdPts = r.points
        map(holdAnchorX, holdAnchorY)
        holdPx = mapped[0]; holdPy = mapped[1]
        showHeldShape(r.points)
        onShapeSnapped?.invoke(r.name)
    }

    /** Draw and hold: the recognised shape, its points as now (page units), where the hold was. */
    private var holdShape: com.badnotes.ink.engine.SmartShapes.Recognized? = null
    private var holdPts: FloatArray? = null
    private var holdPx = 0f
    private var holdPy = 0f

    /**
     * The held shape as it will be placed (fill, arrowhead, line width and corners), drawn on the
     * live layer: nothing changes when the pen lifts.
     */
    private fun showHeldShape(pts: FloatArray) {
        val r = holdShape ?: return
        renderFront(FrontOp.ShapePreview(heldShapeItem(r, pts, Long.MAX_VALUE / 2)))
    }

    /**
     * The shape draw and hold makes from [r] (now at [pts]). Any pen makes it with a plain, even
     * line like the ball pen (as GoodNotes does): the pen's size picks the same place in the ball
     * pen's range, so a brush or a thick fountain pen doesn't give a heavy outline.
     */
    private fun heldShapeItem(r: com.badnotes.ink.engine.SmartShapes.Recognized, pts: FloatArray, id: Long): com.badnotes.ink.model.ShapeItem {
        val ts = toolState
        val color = ts.color
        val style = if (strokeTool == Tool.HIGHLIGHTER) {
            // The highlighter's colour see-through, its own width; never filled.
            com.badnotes.ink.model.ShapeStyle(color = com.badnotes.ink.model.withAlpha(color, HELD_HIGHLIGHT_ALPHA), width = ts.size)
        } else com.badnotes.ink.model.ShapeStyle(
            color = color, width = ballWidth(strokeTool, ts.size),
            fill = when {
                !r.closed -> 0
                shapePenStroke -> if (ts.shapeFill) com.badnotes.ink.model.fillColor(color, ts.shapeFillAlpha) else 0
                ts.holdFill -> com.badnotes.ink.model.withAlpha(color, 0.25f)
                else -> 0
            },
        ).let { st ->
            // Draw shapes: its Stroke settings (dashed / dotted, corners, arrowheads) shape it too
            if (!shapePenStroke) st
            else st.copy(line = if (ts.shapeLine == com.badnotes.ink.model.LineStyle.NONE && st.fill == 0) com.badnotes.ink.model.LineStyle.SOLID else ts.shapeLine, rounded = ts.shapeRounded, arrowStart = ts.shapeArrowStart, arrowEnd = ts.shapeArrowEnd)
        }
        return shapeFromRecognized(r, pts, id, style)
    }

    /** The clean shape for recognised [r] (now at [pts]) with [style]. */
    private fun shapeFromRecognized(
        r: com.badnotes.ink.engine.SmartShapes.Recognized, pts: FloatArray, id: Long, style: com.badnotes.ink.model.ShapeStyle,
    ): com.badnotes.ink.model.ShapeItem {
        val kind = when (r.name) {
            "arrow" -> com.badnotes.ink.model.ShapeKind.ARROW
            "line" -> com.badnotes.ink.model.ShapeKind.LINE
            else -> null
        }
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var rr = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        for (i in 0 until pts.size / 2) {
            l = minOf(l, pts[2 * i]); rr = maxOf(rr, pts[2 * i]); t = minOf(t, pts[2 * i + 1]); b = maxOf(b, pts[2 * i + 1])
        }
        return when {
            r.name == "circle" && !r.cx.isNaN() && pts === r.points ->
                com.badnotes.ink.model.ShapeItem.create(id, com.badnotes.ink.model.ShapeKind.ELLIPSE, r.cx - r.radius, r.cy - r.radius, r.cx + r.radius, r.cy + r.radius, style)
            // Resized while held, or drawn as an oval: a true ellipse in its box, not a
            // many-cornered outline (and edited by its four points).
            (r.name == "circle" || r.name == "ellipse") && rr > l && b > t ->
                com.badnotes.ink.model.ShapeItem.create(id, com.badnotes.ink.model.ShapeKind.ELLIPSE, l, t, rr, b, style)
            // A drawn star (a pentagram) becomes a clean star outline, not the crossing lines.
            r.name == "star" && rr > l && b > t ->
                com.badnotes.ink.model.ShapeItem.create(id, com.badnotes.ink.model.ShapeKind.STAR, l, t, rr, b, style)
            else -> com.badnotes.ink.model.ShapeItem.fromPath(id, kind, pts, r.closed, style)
        }
    }

    /** Outline width for a draw-and-hold shape: [size] of [tool] mapped onto the ball pen's range. */
    private fun ballWidth(tool: Tool, size: Float): Float {
        // each pen's own span of sizes (the sliders now share one range; held shapes keep their widths)
        val ball = 0.5f..4f
        if (tool == Tool.BALL) return size.coerceIn(ball.start, ball.endInclusive)
        val r = when (tool) {
            Tool.FOUNTAIN -> 0.6f..6f
            Tool.PENCIL -> 0.6f..5f
            Tool.BRUSH -> 2f..24f
            Tool.CALLIGRAPHY -> 1f..10f
            else -> com.badnotes.ink.model.SizePresets.range(tool)
        }
        val f = ((size - r.start) / (r.endInclusive - r.start).coerceAtLeast(1e-3f)).coerceIn(0f, 1f)
        return ball.start + f * (ball.endInclusive - ball.start)
    }

    /**
     * The pen moved while the snapped shape is still held (GoodNotes way): the shape stays
     * anchored where it was drawn from and the pen pulls the rest. A closed shape keeps the box
     * corner across from the pen fixed and stretches to the pen; a line or arrow keeps its start
     * and its end follows the pen.
     */
    private fun moveHeldShape(sx: Float, sy: Float) {
        val r = holdShape ?: return
        val base = r.points
        map(sx, sy)
        val px = mapped[0]; val py = mapped[1]
        val n = base.size / 2
        if (n < 2) return
        val out = FloatArray(base.size)
        if (!r.closed) {
            // Start fixed; turn and scale about it so the last point lands on the pen.
            val ax = base[0]; val ay = base[1]
            val ex = base[2 * n - 2] - ax; val ey = base[2 * n - 1] - ay
            val d0 = kotlin.math.hypot(ex, ey)
            if (d0 < 1f) return
            val tx = px - ax; val ty = py - ay
            val k = kotlin.math.hypot(tx, ty) / d0
            val a = kotlin.math.atan2(ty, tx) - kotlin.math.atan2(ey, ex)
            val c = kotlin.math.cos(a) * k; val sn = kotlin.math.sin(a) * k
            for (i in 0 until n) {
                val x = base[2 * i] - ax; val y = base[2 * i + 1] - ay
                out[2 * i] = ax + x * c - y * sn
                out[2 * i + 1] = ay + x * sn + y * c
            }
        } else {
            var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var rr = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
            for (i in 0 until n) {
                l = minOf(l, base[2 * i]); rr = maxOf(rr, base[2 * i]); t = minOf(t, base[2 * i + 1]); b = maxOf(b, base[2 * i + 1])
            }
            if (rr - l < 1f || b - t < 1f) return
            // Stretched from where the pen was held (not from a box corner: a circle is held on
            // its side, a triangle or star on a point), so the shape is unchanged until the pen
            // really moves. The side across from the pen stays put. Held near the middle of a
            // side (a circle's right edge), that way it grows in step with the other, about its
            // middle: a circle stays a circle.
            val w = rr - l; val h = b - t
            val midX = abs(holdPx - (l + rr) / 2) < w * 0.25f
            val midY = abs(holdPy - (t + b) / 2) < h * 0.25f
            val fx = if (midX) (l + rr) / 2 else if (abs(holdPx - l) < abs(holdPx - rr)) rr else l
            val fy = if (midY) (t + b) / 2 else if (abs(holdPy - t) < abs(holdPy - b)) b else t
            val minSize = 6f
            fun scale(p: Float, held: Float, f: Float, size: Float): Float {
                val k = (p - f) / (held - f)
                // Never thinner than minSize (kept on the side it was).
                return if (abs(k) * size < minSize) (if (k < 0f) -1f else 1f) * minSize / size else k
            }
            var kx = if (midX) Float.NaN else scale(px, holdPx, fx, w)
            var ky = if (midY) Float.NaN else scale(py, holdPy, fy, h)
            if (kx.isNaN() && ky.isNaN()) { kx = 1f; ky = 1f }
            else if (kx.isNaN()) kx = abs(ky)
            else if (ky.isNaN()) ky = abs(kx)
            for (i in 0 until n) {
                out[2 * i] = fx + (base[2 * i] - fx) * kx
                out[2 * i + 1] = fy + (base[2 * i + 1] - fy) * ky
            }
        }
        holdPts = out
        showHeldShape(out)
    }

    /** The pen lifted from a held shape: it goes on the page as a shape object (not ink). */
    private fun placeHeldShape(page: Page) {
        val r = holdShape ?: return
        val pts = holdPts ?: r.points
        holdShape = null
        holdPts = null
        // Line ends near another shape join it.
        if (!r.closed && pts.size >= 4) {
            snapToShapes(page, pts[0], pts[1])?.let { pts[0] = it[0]; pts[1] = it[1] }
            snapToShapes(page, pts[pts.size - 2], pts[pts.size - 1])?.let { pts[pts.size - 2] = it[0]; pts[pts.size - 1] = it[1] }
        }
        val shape = heldShapeItem(r, pts, NoteDocument.nextId())
        scene.addPendingObject(page, shape)
        editor.addObject(page, shape, select = false)
    }

    // ---------------- pen gestures ----------------

    /** Two fingers tapped together: undo; three: redo (only a quick tap that doesn't move). */
    private var tapStart = 0L
    private var tapMax = 0
    private var tapMoved = false
    private var tapFingers = true
    private val tapX = HashMap<Int, Float>()
    private val tapY = HashMap<Int, Float>()

    private fun trackFingerTaps(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapStart = ev.eventTime; tapMax = 1; tapMoved = false; tapX.clear(); tapY.clear()
                tapFingers = ev.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER
                tapX[ev.getPointerId(0)] = ev.x; tapY[ev.getPointerId(0)] = ev.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                if (ev.getToolType(i) != MotionEvent.TOOL_TYPE_FINGER) tapFingers = false
                tapMax = maxOf(tapMax, ev.pointerCount)
                tapX[ev.getPointerId(i)] = ev.getX(i); tapY[ev.getPointerId(i)] = ev.getY(i)
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until ev.pointerCount) {
                val id = ev.getPointerId(i)
                val x0 = tapX[id] ?: continue
                val y0 = tapY[id] ?: continue
                if (abs(ev.getX(i) - x0) > FINGER_TAP_SLOP_PX || abs(ev.getY(i) - y0) > FINGER_TAP_SLOP_PX) tapMoved = true
            }
            MotionEvent.ACTION_UP -> {
                if (tapFingers && !tapMoved && tapMax in 2..3 && ev.eventTime - tapStart <= FINGER_TAP_MS) {
                    if (tapMax == 2) editor.undo() else editor.redo()
                    performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                }
            }
            MotionEvent.ACTION_CANCEL -> tapMoved = true
        }
    }

    /** The pen points of the stroke being drawn (page units, x, y interleaved). */
    private fun strokePoints(): FloatArray = FloatArray(count * 2) { i -> if (i % 2 == 0) xs[i / 2] else ys[i / 2] }

    /**
     * Scribble to erase: if the stroke just drawn is a scribble (back and forth at least three
     * times, its path much longer than it is wide) over pen strokes, those strokes; else null.
     */
    private fun scribbledOut(page: Page): Pair<List<InkItem>, List<com.badnotes.ink.model.PageObject>>? {
        val p = strokePoints()
        val n = p.size / 2
        if (n < 10) return null
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        var len = 0f
        for (i in 0 until n) {
            l = minOf(l, p[2 * i]); r = maxOf(r, p[2 * i]); t = minOf(t, p[2 * i + 1]); b = maxOf(b, p[2 * i + 1])
            if (i > 0) len += kotlin.math.hypot(p[2 * i] - p[2 * i - 2], p[2 * i + 1] - p[2 * i - 1])
        }
        val diag = kotlin.math.hypot(r - l, b - t)
        if (diag < 4f || len < 2.6f * diag) return null
        // Reversals: steps of diag/20 along the line that turn back on the step before.
        val step = diag / 20f
        var reversals = 0
        var px = p[0]; var py = p[1]
        var dx0 = 0f; var dy0 = 0f
        for (i in 1 until n) {
            val dx = p[2 * i] - px; val dy = p[2 * i + 1] - py
            val d = kotlin.math.hypot(dx, dy)
            if (d < step) continue
            if (dx0 != 0f || dy0 != 0f) {
                val cos = (dx * dx0 + dy * dy0) / (d * kotlin.math.hypot(dx0, dy0))
                if (cos < -0.3f) reversals++
            }
            dx0 = dx; dy0 = dy; px = p[2 * i]; py = p[2 * i + 1]
        }
        if (reversals < 3) return null
        val reach = maxOf(toolState.size / 2f, 4f)
        val area = com.badnotes.ink.model.Bounds(l, t, r, b).inset(reach)
        val all = toolState.scribbleAll
        val targets = page.query(area).filter { (it.tool in SCRIBBLE_TOOLS || (all && it.tool == Tool.HIGHLIGHTER)) && touchesLine(it, p, reach) }
        // "Erase shapes & highlighter too": shapes it goes over, or rubs inside (a closed shape).
        val shapes = if (!all) emptyList() else page.objects.filter { o ->
            o is com.badnotes.ink.model.ShapeItem && !o.locked && o.bounds.intersects(area) && scribbleHits(o, p, reach)
        }
        if (targets.isEmpty() && shapes.isEmpty()) return null
        // At least 30% of the scribble lies over them (not a scribble that only grazes ink).
        var over = 0
        for (i in 0 until n) {
            val x = p[2 * i]; val y = p[2 * i + 1]
            if (targets.any { it.near(x, y, reach + it.halfWidth) } ||
                shapes.any { onShape(it as com.badnotes.ink.model.ShapeItem, x, y, reach) }
            ) over++
        }
        return if (over * 10 >= n * 3) targets to shapes else null
    }

    /** (x, y) is on the shape's outline (within [reach]) or inside a closed one. */
    private fun onShape(s: com.badnotes.ink.model.ShapeItem, x: Float, y: Float, reach: Float): Boolean {
        val o = s.pageOutline()
        val n = o.size / 2
        if (s.closed && com.badnotes.ink.engine.Geometry.pointInPolygon(x, y, o, n)) return true
        val segs = if (s.closed) n else n - 1
        for (i in 0 until segs) {
            val k = (i + 1) % n
            if (com.badnotes.ink.engine.Geometry.distToSegment(x, y, o[2 * i], o[2 * i + 1], o[2 * k], o[2 * k + 1]) <= reach + s.style.width / 2f) return true
        }
        return false
    }

    /** The scribble [p] goes over the shape: some of it on the outline, or 35% of it inside a closed one. */
    private fun scribbleHits(s: com.badnotes.ink.model.ShapeItem, p: FloatArray, reach: Float): Boolean {
        val o = s.pageOutline()
        val n = o.size / 2
        val segs = if (s.closed) n else n - 1
        var inside = 0
        for (j in 0 until p.size / 2) {
            val x = p[2 * j]; val y = p[2 * j + 1]
            if (s.closed && com.badnotes.ink.engine.Geometry.pointInPolygon(x, y, o, n)) inside++
            for (i in 0 until segs) {
                val k = (i + 1) % n
                if (com.badnotes.ink.engine.Geometry.distToSegment(x, y, o[2 * i], o[2 * i + 1], o[2 * k], o[2 * k + 1]) <= reach + s.style.width / 2f) return true
            }
        }
        return s.closed && inside * 100 >= (p.size / 2) * 35
    }

    private fun touchesLine(item: InkItem, p: FloatArray, reach: Float): Boolean {
        val s = item.samples
        for (i in 0 until s.size / 2) {
            for (j in 1 until p.size / 2) {
                if (com.badnotes.ink.engine.Geometry.distToSegment(s[2 * i], s[2 * i + 1], p[2 * j - 2], p[2 * j - 1], p[2 * j], p[2 * j + 1]) <= reach + item.halfWidth) return true
            }
        }
        return false
    }

    /** A pen loop that can be held to become a lasso selection (Circle to lasso). */
    private class LastLoop(val page: Page, val item: InkItem, val polygon: FloatArray, val time: Long)
    @Volatile private var lastLoop: LastLoop? = null

    /** The stroke as a closed loop (ends close together, long enough), or null. */
    private fun loopOf(): FloatArray? {
        val p = strokePoints()
        val n = p.size / 2
        if (n < 12) return null
        var len = 0f
        for (i in 1 until n) len += kotlin.math.hypot(p[2 * i] - p[2 * i - 2], p[2 * i + 1] - p[2 * i - 1])
        val gap = kotlin.math.hypot(p[0] - p[2 * n - 2], p[1] - p[2 * n - 1])
        if (len < 120f || gap > maxOf(30f, 0.12f * len)) return null
        return p
    }

    private val loopHoldRunnable = Runnable { loopToLasso() }

    /** A pen down on the last loop: holding still turns the loop into a lasso selection. */
    private fun armLoopHold(page: Page, x: Float, y: Float) {
        val lp = lastLoop ?: return
        if (lp.page !== page || android.os.SystemClock.uptimeMillis() - lp.time > LOOP_HOLD_WINDOW_MS) return
        if (page.inks.none { it.id == lp.item.id }) return
        val reach = 16f / tv.scale
        val poly = lp.polygon
        val n = poly.size / 2
        var near = false
        for (j in 0 until n) {
            val k = (j + 1) % n
            if (com.badnotes.ink.engine.Geometry.distToSegment(x, y, poly[2 * j], poly[2 * j + 1], poly[2 * k], poly[2 * k + 1]) <= reach) { near = true; break }
        }
        if (!near) return
        loopHoldArmed = true
        postDelayed(loopHoldRunnable, LOOP_HOLD_MS)
    }

    private var loopHoldArmed = false
    /** Ignore the rest of the current touch (see onTouchEvent). */
    private var swallowRest = false
    private var loopDownSx = 0f
    private var loopDownSy = 0f

    private fun cancelLoopHold() {
        if (!loopHoldArmed) return
        loopHoldArmed = false
        removeCallbacks(loopHoldRunnable)
    }

    private fun loopToLasso() {
        loopHoldArmed = false
        val lp = lastLoop ?: return
        if (!drawing) return
        lastLoop = null
        // The dot of this touch and the loop's ink both go; what the loop went round is selected.
        renderFront(FrontOp.Cancel)
        commit()
        endDrawing()
        swallowRest = true
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        val ts = toolState
        editor.loopToLasso(lp.page, lp.item, lp.polygon, { it: InkItem -> ts.lassoTakes(it) }, { it: com.badnotes.ink.model.PageObject -> ts.lassoTakes(it) })
        onObjectHeld?.invoke()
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
        scene.overlay = if (sel == null) Overlay()
        else Overlay(
            selectionPage = sel.page.uid, selectionBounds = sel.bounds, frame = sel.frame,
            handles = sel.handles && !sel.locked && sel.pointShape == null, sides = sidesFor(sel), outline = sel.outline,
            rotate = !sel.editor,
            vertices = sel.pointShape?.editPoints(),
        )
        if (sel != null) loopShown = null
        // The empty lasso's loop stays with its menu (the selection that went before is gone).
        val loop = loopShown
        if (sel == null && loop != null) scene.overlay = Overlay(selectionPage = loopPage, outline = loop)
        requestScene()
        startAnts()
    }

    // ---------------- objects: hold to select, tap, resize ----------------

    private var holdObj: com.badnotes.ink.model.PageObject? = null
    private var holdDownX = 0f
    private var holdDownY = 0f
    private val holdSelectRunnable = Runnable { holdSelect() }

    /** Finger on an object with a pen tool: if it stays still, the touch selects the object instead. */
    /**
     * A finger resting still: on an object it selects it; on empty page (nothing there, no tape)
     * it opens the Paste / Select all menu. [anyInput]: also for the pen (Lasso tool).
     */
    private fun armHoldSelect(page: Page, ev: MotionEvent, anyInput: Boolean = false) {
        if (!anyInput && strokeToolType != InputToolType.TOUCH) return
        map(ev.x, ev.y)
        holdObj = if (strokeTool == Tool.LASSO) null else page.objectAt(mapped[0], mapped[1], includeLocked = false)
        // Empty page: only the Lasso (pens draw a dot there; finger drawing off has its own long press).
        holdEmpty = anyInput && holdObj == null && page.objectAt(mapped[0], mapped[1], includeLocked = true) == null &&
            page.tapeAt(mapped[0], mapped[1]) == null
        if (holdObj == null && !holdEmpty) return
        holdDownX = ev.x; holdDownY = ev.y
        postDelayed(holdSelectRunnable, HOLD_SELECT_MS)
    }

    private var holdEmpty = false
    private var lassoRect = false

    /** Rectangle lasso: the live outline from where it started to the pen. */
    private fun rectTo(sx: Float, sy: Float) {
        map(sx, sy)
        val x0 = xs[0]; val y0 = ys[0]; val x1 = mapped[0]; val y1 = mapped[1]
        xs[1] = x1; ys[1] = y1; count = 2
        if (x1 == x0 && y1 == y0) return
        val batch = MutableStrokeInputBatch()
        try {
            // Many points per edge: with only the corners the ink smoothing rounds the box off.
            var t = 0L
            val corners = listOf(x0 to y0, x1 to y0, x1 to y1, x0 to y1, x0 to y0)
            for (i in 0 until 4) {
                val (ax, ay) = corners[i]; val (bx, by) = corners[i + 1]
                for (k in 0 until 16) {
                    val f = k / 16f
                    batch.add(strokeToolType, ax + (bx - ax) * f, ay + (by - ay) * f, t, Brushes.STROKE_UNIT_CM, 0.5f)
                    t += 4
                }
            }
            batch.add(strokeToolType, x0, y0 + 0.01f, t, Brushes.STROKE_UNIT_CM, 0.5f)
        } catch (_: IllegalArgumentException) {
            return
        }
        renderFront(FrontOp.Replace(batch))
    }

    /** Long press on empty page: show the Paste / Select all menu (page and screen coordinates). */
    var onLongPressEmpty: ((page: Page, x: Float, y: Float, sx: Float, sy: Float) -> Unit)? = null

    /** A lasso loop picked up nothing: offer a screenshot of [bounds] (page units). */
    var onEmptyLasso: ((page: Page, bounds: com.badnotes.ink.model.Bounds, loop: FloatArray) -> Unit)? = null

    private var tapeTap: InkItem? = null
    /** Live ink held back until the pen moves (see beginDrawing); [pendingInk] holds it. */
    private var deferInk = false
    private var pendingInk = MutableStrokeInputBatch()
    private var tapeDownX = 0f
    private var tapeDownY = 0f

    private fun checkHoldSelect(x: Float, y: Float) {
        if (tapeTap != null && (abs(x - tapeDownX) > HOLD_SLOP_PX || abs(y - tapeDownY) > HOLD_SLOP_PX)) tapeTap = null
        if (holdEmpty && (abs(x - holdDownX) > HOLD_SLOP_PX || abs(y - holdDownY) > HOLD_SLOP_PX)) cancelHoldSelect()
        if (holdObj != null && (abs(x - holdDownX) > HOLD_SLOP_PX || abs(y - holdDownY) > HOLD_SLOP_PX)) cancelHoldSelect()
    }

    private fun cancelHoldSelect() {
        removeCallbacks(holdSelectRunnable)
        holdObj = null
        holdEmpty = false
    }

    /** Shape editor: a touch inside the shape, waiting to see if it is held (→ lasso). */
    private var editorHoldSel: Selection? = null
    /** This touch began inside the shape editor (until it is held, or lifts). */
    private var editorTouch = false
    private var editorHoldSx = 0f
    private var editorHoldSy = 0f
    private val editorHoldRunnable = Runnable { editorHeld() }

    private fun cancelEditorHold() {
        removeCallbacks(editorHoldRunnable)
        editorHoldSel = null
    }

    /** Held inside the shape editor: the shape goes to the lasso, and this touch moves it. */
    private fun editorHeld() {
        val sel = editorHoldSel ?: return
        editorHoldSel = null
        editorTouch = false
        if (!drawing || editor.selection.value?.single !== sel.single) return
        val lasso = sel.copy(editor = false, handles = true, outline = null)
        editor.setEditor(false)
        showSelection(lasso)
        startDrag(lasso, editorHoldSx, editorHoldSy, fromHold = true)
        requestSceneNow()
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }

    /** The finger rested on the object: drop the dot (never saved) and drag the object instead. */
    private fun holdSelect() {
        val page0 = strokePage
        if (holdObj == null && holdEmpty && drawing && page0 != null && strokeTool != Tool.ERASER && !dragMode) {
            // Long press on empty page: no dot, no loop; the Paste / Select all menu instead.
            holdEmpty = false
            removeCallbacks(holdRunnable)
            renderFront(FrontOp.Cancel)
            commit()
            endDrawing()
            map(holdDownX, holdDownY)
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            onLongPressEmpty?.invoke(page0, mapped[0], mapped[1], holdDownX, holdDownY)
            return
        }
        val obj = holdObj ?: return
        holdObj = null
        val page = strokePage ?: return
        if (!drawing || strokeTool == Tool.ERASER || strokeTool == Tool.LASSO) return
        removeCallbacks(holdRunnable)
        cancelLoopHold()
        renderFront(FrontOp.Cancel)
        commit()
        if (strokeTool == Tool.SHAPE) {
            shapePreview = null
            shapeFreehand = false
        }
        strokeTool = Tool.LASSO
        currentBrush = null
        straightLine = false
        editor.selectObjects(page, listOf(obj))
        // With a sticky note's content, so it all moves together from the first frame.
        val sel = com.badnotes.ink.engine.selectionOf(page, emptyList(), listOf(obj)) ?: return
        scene.overlay = Overlay(selectionPage = page.uid, selectionBounds = sel.bounds, frame = sel.frame, handles = true, sides = sidesFor(sel))
        startDrag(sel, holdDownX, holdDownY, fromHold = true)
        requestSceneNow()
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        onObjectHeld?.invoke()
    }

    /** Handle being dragged ([SceneRenderer.handlePoints] index: corners, sides, 8 = rotate) or -1. */
    private var handle = -1
    /** The turn/stretch the handle drag has made so far. */
    private var xform: com.badnotes.ink.model.Xform? = null

    /** True if (sx, sy) on screen is on the selection box or one of its handles. */
    private fun onSelection(sx: Float, sy: Float): Boolean {
        val sel = editor.selection.value ?: return false
        if (sel.locked) return false
        if (handleAt(sel, sx, sy) >= 0) return true
        val s = tv
        val x = s.screenToDocX(sx) - doc.pageLeft(sel.page)
        val y = s.screenToDocY(sy) - sel.page.top
        return inside(sel, x, y)
    }

    /** "Edit shape": the corner being dragged (or -1) and the shape as it is now. */
    private var vertexIndex = -1
    private var vertexEdited: com.badnotes.ink.model.ShapeItem? = null

    /** Corner of the shape being edited under (sx, sy) on screen, or -1. */
    private fun vertexAt(sel: Selection, sx: Float, sy: Float): Int {
        val shape = sel.pointShape ?: return -1
        val p = shape.editPoints()
        val s = tv
        val ox = doc.pageLeft(sel.page)
        var best = -1
        var bestD = HANDLE_HIT_PX
        for (i in 0 until p.size / 2) {
            val d = kotlin.math.hypot(sx - s.docToScreenX(ox + p[2 * i]), sy - s.docToScreenY(sel.page.top + p[2 * i + 1]))
            if (d <= bestD) { best = i; bestD = d }
        }
        return best
    }

    /** (x, y) on the page is on the selection: inside its lasso loop, or else its box. */
    private fun inside(sel: Selection, x: Float, y: Float): Boolean {
        val o = sel.outline
        if (o != null && o.size >= 6) {
            return com.badnotes.ink.engine.Geometry.pointInPolygon(x, y, o, o.size / 2) ||
                com.badnotes.ink.engine.Geometry.nearPolyline(x, y, x, y, o, o.size / 2, 8f / tv.scale)
        }
        return sel.frame.contains(x, y)
    }

    /** A lasso loop still shown after it caught nothing (with its Screenshot menu). */
    private var loopShown: FloatArray? = null
    private var loopPage = -1

    /** The empty lasso's menu went away: its loop goes too. */
    fun clearLoop() {
        if (loopShown == null) return
        loopShown = null
        if (editor.selection.value == null) {
            scene.overlay = Overlay()
            requestScene()
        }
    }

    /** The empty lasso's loop went away (a new touch): its menu should go too. */
    var onLoopCleared: (() -> Unit)? = null

    /** Called with true when a selection starts being dragged/transformed, false when dropped. */
    var onDragging: ((Boolean) -> Unit)? = null

    /** The selection border's dashes run (marching ants) while it shows. */
    private val antsRunnable = object : Runnable {
        override fun run() {
            val o = scene.overlay
            if (o.selectionPage < 0 || (o.outline == null && o.frame == null && o.selectionBounds == null)) return
            requestScene()
            postDelayed(this, ANTS_FRAME_MS)
        }
    }

    private fun startAnts() {
        removeCallbacks(antsRunnable)
        postDelayed(antsRunnable, ANTS_FRAME_MS)
    }

    /** Handle of the (unlocked) selection under (sx, sy): see [SceneRenderer.handlePoints]; or -1. */
    private fun handleAt(sel: Selection, sx: Float, sy: Float): Int {
        if (sel.locked || !sel.handles) return -1
        val p = SceneRenderer.handlePoints(sel.frame, tv, doc.pageLeft(sel.page), sel.page.top)
        // Nearest handle within reach (rotate knob first: it sits close to the top side's handle).
        val order = if (sidesFor(sel)) intArrayOf(8, 0, 1, 2, 3, 4, 5, 6, 7) else intArrayOf(8, 0, 1, 2, 3)
        // The shape editor resizes but doesn't turn: no rotate knob.
        if (sel.editor) return order.filter { it != 8 }.let { o ->
            var best = -1
            var bestD = HANDLE_HIT_PX
            for (i in o) {
                val d = kotlin.math.hypot(sx - p[2 * i], sy - p[2 * i + 1])
                if (d <= bestD) { best = i; bestD = d }
            }
            best
        }
        var best = -1
        var bestD = HANDLE_HIT_PX
        for (i in order) {
            val d = kotlin.math.hypot(sx - p[2 * i], sy - p[2 * i + 1])
            if (d <= bestD) { best = i; bestD = d }
        }
        return best
    }

    /**
     * Side handles (stretch one way) only for pictures, stickers and sticky notes: not when the
     * selection holds any stroke (a sticky note's too) or text box. Lines and letters don't
     * stretch well; those scale from the corners and turn.
     */
    private fun sidesFor(sel: Selection) =
        sel.items.isEmpty() && sel.objects.none { it is com.badnotes.ink.model.TextItem }

    /**
     * The turn or stretch for dragging [h] of frame [f] from where the drag started to the page
     * point (px, py). Corners scale (proportions kept), sides stretch one way, 8 turns (snapping
     * to quarter turns).
     */
    private fun transformFor(f: com.badnotes.ink.model.Frame, h: Int, px: Float, py: Float): com.badnotes.ink.model.Xform {
        if (h == 8) {
            val a0 = kotlin.math.atan2(dragStartY - f.cy, dragStartX - f.cx)
            val a1 = kotlin.math.atan2(py - f.cy, px - f.cx)
            val total = com.badnotes.ink.model.Xform.snap(f.angle + Math.toDegrees((a1 - a0).toDouble()).toFloat())
            return com.badnotes.ink.model.Xform.rotate(f, total - f.angle)
        }
        // Handle direction in the frame: -1/0/1 along its width (u) and height (v).
        val su = intArrayOf(-1, 1, 1, -1, 0, 1, 0, -1)[h].toFloat()
        val sv = intArrayOf(-1, -1, 1, 1, -1, 0, 1, 0)[h].toFloat()
        val w = f.w.coerceAtLeast(1f)
        val hh = f.h.coerceAtLeast(1f)
        // Where the handle is now, in frame units: its spot plus how far the pen moved.
        val lx = su * w / 2 + f.localX(px, py) - f.localX(dragStartX, dragStartY)
        val ly = sv * hh / 2 + f.localY(px, py) - f.localY(dragStartX, dragStartY)
        val ax = -su * w / 2
        val ay = -sv * hh / 2
        // Never smaller than MIN_OBJECT (what already is smaller just can't shrink further).
        val minK = minOf(1f, MIN_OBJECT / maxOf(w, hh))
        var sx = 1f
        var sy = 1f
        if (su != 0f && sv != 0f) {
            // Corner: one factor, the pen's distance along the diagonal.
            val k = (((lx - ax) * su * w + (ly - ay) * sv * hh) / (w * w + hh * hh)).coerceAtLeast(minK)
            sx = k; sy = k
        } else if (su != 0f) {
            sx = ((lx - ax) * su / w).coerceAtLeast(minOf(1f, MIN_OBJECT / w))
        } else {
            sy = ((ly - ay) * sv / hh).coerceAtLeast(minOf(1f, MIN_OBJECT / hh))
        }
        return com.badnotes.ink.model.Xform.scale(f, ax, ay, sx, sy)
    }

    /** All points of the lasso touch stayed near where it started (page units). */
    private fun isTap(): Boolean {
        if (count == 0) return false
        val slop = TAP_SLOP_PX / tv.scale
        for (i in 1 until count) if (abs(xs[i] - xs[0]) > slop || abs(ys[i] - ys[0]) > slop) return false
        return true
    }

    // Allows Compose to redraw when tools/overlay change.
    fun refresh() = requestScene()

    companion object {
        /** Recording: what shows live over the page is logged at most this often (ms). */
        private const val REC_FRAME_MS = 33L
        /** How see-through a highlighter's draw-and-hold shape is (its colour's alpha). */
        private const val HELD_HIGHLIGHT_ALPHA = 0.45f
        private const val ZOOM_ANIM_NANOS = 260_000_000L
        private const val SETTLE_NANOS = 180_000_000L
        private const val FLING_MIN_PX_S = 400f
        /** Two pages side by side need a screen at least this wide (BadNotes: 900). */
        private const val TWO_PAGES_MIN_DP = 900f
        /** How long a search result stays lit, and the last part of that it fades out over. */
        const val SEARCH_SHOW_MS = 5000L
        const val SEARCH_FADE_MS = 600L
        private const val HOLD_MS = 550L
        private const val HOLD_SLOP_PX = 6f
        /** A finger touch on a tape shorter than this (and not moving) is a tap that flips it. */
        private const val TAPE_TAP_MS = 300L
        /** Finger rests this long on an object (pen tool) to select it instead of drawing. */
        private const val HOLD_SELECT_MS = 450L
        private const val HANDLE_HIT_PX = 28f
        /** A two/three-finger tap: all fingers up within this and none moving further. */
        private const val FINGER_TAP_MS = 280L
        private const val FINGER_TAP_SLOP_PX = 20f
        /** Pull this far past the end (dp) and let go to add a page. */
        private const val PULL_READY_DP = 110f
        /** Circle to lasso: hold this long on the loop, at most this long after drawing it. */
        private const val LOOP_HOLD_MS = 500L
        private const val LOOP_HOLD_WINDOW_MS = 15_000L
        /** Pens whose strokes a scribble erases and whose loops can become a lasso. */
        private val SCRIBBLE_TOOLS = setOf(Tool.FOUNTAIN, Tool.BALL, Tool.PENCIL, Tool.BRUSH, Tool.CALLIGRAPHY)
        /** Pens whose quick tap on a shape's line selects the shape. */
        private val SHAPE_TAP_TOOLS = setOf(Tool.FOUNTAIN, Tool.BALL, Tool.PENCIL, Tool.BRUSH, Tool.CALLIGRAPHY, Tool.HIGHLIGHTER, Tool.SHAPE)
        /** A tap is shorter than this; a longer touch still draws a dot. */
        private const val SHAPE_TAP_MS = 300L
        /** How close (on screen) to a shape's line a tap selects it. */
        private const val SHAPE_TAP_DP = 10f
        /** A tapped-in shape: this much of the shorter side of the screen. */
        private const val TAP_SHAPE_FRACTION = 0.18f
        /** A selection moved off the page keeps at least this much of itself on it. */
        private const val KEEP_ON_PAGE_DP = 24f
        /** A straight line/tape is redrawn at most this often while the pen moves (about 90 Hz). */
        private const val STRAIGHT_FRAME_MS = 11L
        private const val STRAIGHT_POINTS = 24
        /** A line's end this close (on screen) to another shape's outline joins it. */
        private const val SNAP_SHAPE_DP = 24f
        /** Marching-ants frame time (about 20 frames a second). */
        private const val ANTS_FRAME_MS = 50L
        /** A moved selection snaps to a guide this close (screen px). */
        private const val GUIDE_SNAP_PX = 6f
        private const val TAP_SLOP_PX = 10f
        /** After the laser pen lifts, a palm touching down is ignored this long (ms). */
        private const val LASER_PALM_MS = 1500L
        /** BadNotes' palmAfterLiftMs. */
        private const val PALM_AFTER_LIFT_MS = 400L
        /** Auto-advance waits this long after the pen lifts in the panel's strip (ms). */
        private const val ZOOM_ADVANCE_MS = 450L
        /** Smallest object side when resizing (page units). */
        private const val MIN_OBJECT = 12f
    }
}
