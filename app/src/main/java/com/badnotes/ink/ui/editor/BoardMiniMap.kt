package com.badnotes.ink.ui.editor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.render.ViewState
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.launch

private val MapBody = Color(0xFFF2F2EF)
private val MapView = Color(0xFFD9D9DB)
private val MapNavy = Color(0xFF1E2247)
private val MapInk = Color(0xFF1C1C1E)

/** Where the map's world sits in the body; written in the draw phase, read by the gestures. */
private class MapFrame {
    var left = 0f
    var top = 0f
    var scale = 1f
    /** Held still while the viewport rect is dragged, so the map doesn't slide under the finger. */
    var frozen: Bounds? = null
    /** The world last drawn (doc units). */
    var world: Bounds? = null
    var version = -1L
    val content = Path()
    var bounds: Bounds? = null
}

/**
 * BadNotes' whiteboard minimap: a 180x142 card bottom right (collapse ↙, zoom %, fit-all; the
 * board drawn small with the viewport rect, drag it to pan, tap to jump), collapsing to a round
 * map button. The viewport is read from [EditorSession.viewport] each frame in the draw phase:
 * nothing recomposes while panning.
 */
@Composable
fun BoardMiniMap(session: EditorSession, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    var open by rememberSaveable { mutableStateOf(true) }
    val viewport = session.viewport
    val page = session.doc.pages.firstOrNull() ?: return
    val tick = remember { mutableIntStateOf(0) }
    var zoom by remember { mutableIntStateOf(viewport.zoomPercent) }
    val frame = remember { MapFrame() }
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        var last: ViewState? = null
        var lastVersion = -1L
        while (true) {
            withFrameNanos { }
            val s = viewport.state
            if (s != last || page.version != lastVersion) {
                last = s
                lastVersion = page.version
                tick.intValue++
                zoom = viewport.zoomPercent
            }
        }
    }
    val scope = rememberCoroutineScope()
    val fitting = remember { Animatable(0f) }
    fun fitAll() {
        val s = viewport.state
        if (s.width <= 1) return
        val b = contentBounds(frame, page)
        val target = if (b == null) {
            val k = viewport.fit
            val cx = s.screenToDocX(s.width / 2f)
            val cy = s.screenToDocY(s.height / 2f)
            s.copy(scale = k, tx = s.width / 2f - cx * k, ty = s.height / 2f - cy * k)
        } else {
            val k = (minOf(s.width / (b.width + 1f), s.height / (b.height + 1f)) * 0.85f).coerceIn(viewport.minScale, viewport.fit)
            val cx = page.left + b.centerX
            val cy = page.top + b.centerY
            s.copy(scale = k, tx = s.width / 2f - cx * k, ty = s.height / 2f - cy * k)
        }
        scope.launch {
            fitting.snapTo(0f)
            fitting.animateTo(1f, tween(280)) {
                val t = value
                viewport.setStateUnchecked(
                    s.copy(
                        scale = s.scale + (target.scale - s.scale) * t,
                        tx = s.tx + (target.tx - s.tx) * t,
                        ty = s.ty + (target.ty - s.ty) * t,
                    ),
                )
                session.view?.requestScene()
            }
            viewport.setStateUnchecked(viewport.settled())
            session.view?.requestScene()
        }
    }

    AnimatedContent(
        open, modifier,
        transitionSpec = {
            (fadeIn(tween(160)) + scaleIn(tween(200), 0.85f, TransformOrigin(1f, 1f)))
                .togetherWith(fadeOut(tween(120)) + scaleOut(tween(160), 0.85f, TransformOrigin(1f, 1f)))
        },
        contentAlignment = Alignment.BottomEnd,
        label = "miniMap",
    ) { shown ->
        if (!shown) {
            Box(
                Modifier.size(48.dp).shadow(6.dp, CircleShape).background(c.surface, CircleShape)
                    .clip(CircleShape).clickable(onClickLabel = "Show map") { open = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Outlined.Map, "Show map", Modifier.size(22.dp), tint = c.text) }
            return@AnimatedContent
        }
        val shape = RoundedCornerShape(16.dp)
        Column(Modifier.size(180.dp, 142.dp).shadow(8.dp, shape).background(c.surface, shape).clip(shape)) {
            Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(30.dp).clip(CircleShape).clickable(onClickLabel = "Hide map") { open = false },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.CloseFullscreen, "Hide map", Modifier.size(16.dp), tint = c.text) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text("$zoom%", style = BnType.caption.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                }
                Box(
                    Modifier.size(30.dp).clip(CircleShape).clickable(onClickLabel = "Fit all") { fitAll() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.FitScreen, "Fit all", Modifier.size(16.dp), tint = c.text) }
            }
            Canvas(
                Modifier.fillMaxWidth().weight(1f).background(MapBody)
                    .pointerInput(Unit) {
                        detectTapGestures { p ->
                            val s = viewport.state
                            val w = frame.world ?: return@detectTapGestures
                            val docX = w.left + (p.x - frame.left) / frame.scale
                            val docY = w.top + (p.y - frame.top) / frame.scale
                            viewport.panBy(s.width / 2f - s.docToScreenX(docX), s.height / 2f - s.docToScreenY(docY))
                            session.view?.requestScene()
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { frame.frozen = frame.world },
                            onDragEnd = { frame.frozen = null; tick.intValue++ },
                            onDragCancel = { frame.frozen = null; tick.intValue++ },
                        ) { change, d ->
                            change.consume()
                            val k = viewport.state.scale / frame.scale
                            viewport.panBy(-d.x * k, -d.y * k)
                            session.view?.requestScene()
                        }
                    },
            ) {
                tick.intValue // redraw when the viewport or the board changes
                val s = viewport.state
                if (s.width <= 1) return@Canvas
                val view = Bounds(s.screenToDocX(0f), s.screenToDocY(0f), s.screenToDocX(s.width.toFloat()), s.screenToDocY(s.height.toFloat()))
                val content = contentBounds(frame, page)?.let {
                    Bounds(page.left + it.left, page.top + it.top, page.left + it.right, page.top + it.bottom)
                }
                val world = frame.frozen ?: worldOf(view, content)
                frame.world = world
                val k = minOf(size.width / world.width, size.height / world.height)
                frame.scale = k
                frame.left = (size.width - world.width * k) / 2f
                frame.top = (size.height - world.height * k) / 2f
                val ox = frame.left - world.left * k
                val oy = frame.top - world.top * k
                // the viewport rect under the ink, as in BadNotes
                val tl = Offset(ox + view.left * k, oy + view.top * k)
                val sz = Size(view.width * k, view.height * k)
                drawRect(MapView, tl, sz)
                withTransform({
                    translate(ox + page.left * k, oy + page.top * k)
                    scale(k, k, Offset.Zero)
                }) {
                    drawPath(frame.content, MapInk, style = Stroke(1.2f / k))
                }
                drawRect(MapNavy, tl, sz, style = Stroke(1.5.dp.toPx()))
            }
        }
    }
}

/** The world the map shows: the view and the content, at least three views wide, with a margin. */
private fun worldOf(view: Bounds, content: Bounds?): Bounds {
    var l = view.left; var t = view.top; var r = view.right; var b = view.bottom
    if (content != null) { l = minOf(l, content.left); t = minOf(t, content.top); r = maxOf(r, content.right); b = maxOf(b, content.bottom) }
    val w = maxOf(r - l, view.width * 3f) * 1.1f
    val h = maxOf(b - t, view.height * 3f) * 1.1f
    val cx = (l + r) / 2f
    val cy = (t + b) / 2f
    return Bounds(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
}

/** The board's ink and objects (page units), rebuilt into [MapFrame.content] when the page changes. */
private fun contentBounds(f: MapFrame, page: com.badnotes.ink.model.Page): Bounds? {
    val v = page.version
    if (v == f.version) return f.bounds
    f.version = v
    f.content.reset()
    var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
    // ponytail: rebuilt on the UI thread per change; cache to a bitmap off-thread if huge boards stutter.
    for (ink in page.inks) {
        val p = ink.samples
        if (p.size < 2) continue
        f.content.moveTo(p[0], p[1])
        var i = 2
        while (i + 1 < p.size) { f.content.lineTo(p[i], p[i + 1]); i += 2 }
        val bb = ink.bounds
        l = minOf(l, bb.left); t = minOf(t, bb.top); r = maxOf(r, bb.right); b = maxOf(b, bb.bottom)
    }
    for (o in page.objects) {
        val bb = o.bounds
        f.content.addRect(androidx.compose.ui.geometry.Rect(bb.left, bb.top, bb.right, bb.bottom))
        l = minOf(l, bb.left); t = minOf(t, bb.top); r = maxOf(r, bb.right); b = maxOf(b, bb.bottom)
    }
    f.bounds = if (r > l && b > t) Bounds(l, t, r, b) else null
    return f.bounds
}
