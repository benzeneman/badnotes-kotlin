package com.badnotes.ink.render

/**
 * Seam between input/scene logic and the drawing surface.
 *
 * [CanvasFrontBufferBackend] (in [InkCanvasView]) uses hardware Canvas via androidx.graphics
 * CanvasFrontBufferedRenderer — enough for notes and PDFs. A heavy view (huge whiteboards,
 * thousands of live objects) can provide a GL ES implementation instead, e.g. on
 * GLFrontBufferedRenderer with the Android Frame Pacing library (Swappy) driving buffer swaps;
 * nothing above this interface changes.
 */
interface RenderBackend<T> {
    /** Low-latency layer: draw only what changed since the previous call. */
    fun renderFront(op: T)

    /** Move the front layer into the regular (multi-buffered) scene. */
    fun commit()

    /** Redraw the regular scene (pan/zoom/tile arrival). */
    fun renderScene()

    /** Cancels pending front-buffer work (palm rejection). */
    fun cancelFront()

    fun release()
}
