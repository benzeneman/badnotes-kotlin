package com.badnotes.ink.ui.onboarding

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.badnotes.ink.data.Recents
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.onboarding.scenes.boardScene
import com.badnotes.ink.ui.onboarding.scenes.darkScene
import com.badnotes.ink.ui.onboarding.scenes.dnaScene
import com.badnotes.ink.ui.onboarding.scenes.lassoScene
import com.badnotes.ink.ui.onboarding.scenes.neuronScene
import com.badnotes.ink.ui.onboarding.scenes.physicsScene
import com.badnotes.ink.ui.onboarding.scenes.recordingScene
import com.badnotes.ink.ui.onboarding.scenes.searchScene
import com.badnotes.ink.ui.onboarding.scenes.tapeScene
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One page of the tour: a scene and what it shows. */
private class Slide(val kicker: String, val title: String, val text: String, val scene: () -> TourScene)

private val slides = listOf(
    Slide("Welcome", "Write like paper. Edit like magic.", "Smooth ink, real pens and smart tools for every subject you study.") { dnaScene },
    Slide("Pens", "Pens that feel like ink.", "Fountain pen, ballpoint, brush and highlighter in any colour, one tap apart in the toolbar.") { neuronScene },
    Slide("Shapes", "Sketch it rough. Hold to snap.", "With Draw shapes, keep the pen still at the end of a line, box or arrow and it turns clean.") { physicsScene },
    Slide("Lasso", "Circle it. Move it. Restyle it.", "Lasso any writing to move it, pull a corner to resize, and recolour or copy it from the bar.") { lassoScene },
    Slide("Search", "Search your handwriting.", "BadNotes reads what you write, so a typed search finds handwritten words too.") { searchScene },
    Slide("Recording", "Replay the lecture with your notes.", "Record while you write. Playback redraws each line in time, or Spotlight brings up what you wrote at that moment.") { recordingScene },
    Slide("Study", "Tape over it. Quiz yourself.", "Cover labels with tape and tap to peek, or run Tape Quiz from the More menu.") { tapeScene },
    Slide("Make it yours", "Dark pages. Your toolbar, your way.", "Pages turn dark with the app, and the tools float over the page or dock in the header.") { darkScene },
    Slide("Pin board", "Pin it to your desk.", "Quick notes, to-dos and sketches stay on your desk. Tap New to start your first notebook.") { boardScene },
)

/** Whether the tour has been seen (BadNotes' `tourSeen`). */
object TourPrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("app", Context.MODE_PRIVATE)
    fun seen(c: Context) = prefs(c).getBoolean("tourSeen", false)
    fun setSeen(c: Context) = prefs(c).edit().putBoolean("tourSeen", true).apply()
}

private var checked = false

/**
 * Shows the tour once, on the first launch after a fresh install, when the desk is up (700 ms
 * after it). An install that already has notes or recent notes is marked seen without showing.
 * [notes] is the desk's notes once loaded (null while loading).
 */
@Composable
fun AutoFeatureTour(notes: List<*>?) {
    val context = LocalContext.current
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(notes != null) {
        if (notes == null || checked) return@LaunchedEffect
        checked = true
        delay(700)
        if (TourPrefs.seen(context)) return@LaunchedEffect
        Recents.load(context)
        val fresh = notes.isEmpty() && Recents.opened.value.isEmpty()
        if (!fresh) TourPrefs.setSeen(context) else show = true
    }
    if (show) FeatureTour { show = false }
}

/**
 * What BadNotes can do, one short film at a time: a card over the dimmed desk. Only Skip (or the
 * last page's buttons) and Back close it: a tap beside it does nothing.
 */
@Composable
fun FeatureTour(onClose: () -> Unit) {
    val context = LocalContext.current
    remember {
        TourFonts.assets = context.applicationContext.assets
        // seen once it has been opened, even if the app is closed mid-way
        TourPrefs.setSeen(context)
        true
    }
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    var closing by remember { mutableStateOf(false) }
    fun close() { closing = true; shown.targetState = false }
    LaunchedEffect(closing, shown.currentState) { if (closing && !shown.currentState && shown.isIdle) onClose() }
    Dialog(
        onDismissRequest = ::close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window?.let { w ->
            LaunchedEffect(w) { w.setDimAmount(0f) }
        }
        Box(Modifier.fillMaxSize()) {
            AnimatedVisibility(shown, enter = fadeIn(BnMotion.normal()), exit = fadeOut(BnMotion.fast())) {
                Box(Modifier.fillMaxSize().background(Color(0x8C0E0E12)))
            }
            AnimatedVisibility(
                shown, Modifier.fillMaxSize(),
                enter = fadeIn(BnMotion.normal()) + scaleIn(BnMotion.normal(), BnMotion.POPOVER_START_SCALE),
                exit = fadeOut(BnMotion.fast()) + scaleOut(BnMotion.fast(), BnMotion.POPOVER_START_SCALE),
            ) { TourCard(::close) }
        }
    }
}

@Composable
private fun TourCard(onClose: () -> Unit) {
    val c = BnTheme.colors
    val scope = rememberCoroutineScope()
    var index by remember { mutableIntStateOf(0) }
    val pos = remember { Animatable(0f) }
    val last = index == slides.lastIndex
    fun go(to: Int) {
        if (to < 0 || to >= slides.size || to == index) return
        val from = index
        // the page coming in starts playing now; the one going out holds its frame
        index = to
        scope.launch {
            if (abs(to - from) > 1) pos.snapTo(to.toFloat())
            else pos.animateTo(to.toFloat(), tween(520, easing = Curves.easeInOutCubic.let { e -> androidx.compose.animation.core.Easing { e(it) } }))
        }
    }
    fun next() = if (last) onClose() else go(index + 1)

    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
        val w = maxWidth.value
        val h = maxHeight.value
        val wide = w >= 640 && h >= 520
        val pad = if (wide) 24f else 14f
        val textHeight = if (wide) 102f else 122f
        val headerHeight = 50f
        val footerHeight = 66f
        val chrome = headerHeight + 16f + footerHeight
        val maxW = if (wide) min(880f, w - 48) else w * 0.92f
        val maxH = h - if (wide) 40 else 24
        var stageW = maxW - pad * 2
        var stageH = stageW / 1.6f
        if (stageH + textHeight + chrome > maxH) {
            stageH = max(120f, maxH - textHeight - chrome)
            stageW = stageH * 1.6f
        }
        val cardW = if (wide) stageW + pad * 2 else maxW
        val cardH = min(maxH, stageH + textHeight + chrome)
        val shape = RoundedCornerShape(28.dp)
        Column(
            Modifier.size(cardW.dp, cardH.dp)
                .shadow(16.dp, shape, ambientColor = Color(0x2E000000), spotColor = Color(0x2E000000))
                .background(c.surface, shape).clip(shape),
        ) {
            Row(Modifier.fillMaxWidth().height(headerHeight.dp).padding(start = (pad + 4).dp, end = (pad - 6).dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${index + 1} / ${slides.size}",
                    style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                )
                Spacer(Modifier.weight(1f))
                if (last) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable(onClickLabel = "Close", onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Lucide.X, "Close", Modifier.size(20.dp), tint = c.muted) }
                } else BnButton("Skip", onClose, kind = BnButtonKind.Quiet, height = 36.dp)
            }
            // the pages: they crossfade (with a slight scale) as the pager moves; swipe or tap through
            var widthPx by remember { mutableStateOf(1f) }
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .pointerInput(Unit) {
                        widthPx = size.width.toFloat().coerceAtLeast(1f)
                        var start = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { start = pos.value },
                            onDragEnd = {
                                val moved = pos.value - start
                                val target = when {
                                    moved > 0.15f -> floor(start).toInt() + 1
                                    moved < -0.15f -> floor(start).toInt() - 1
                                    else -> start.roundToInt()
                                }.coerceIn(0, slides.lastIndex)
                                index = target
                                scope.launch { pos.animateTo(target.toFloat(), tween(320, easing = BnMotion.Ease)) }
                            },
                            onDragCancel = { scope.launch { pos.animateTo(index.toFloat(), tween(320, easing = BnMotion.Ease)) } },
                        ) { change, dx ->
                            change.consume()
                            scope.launch { pos.snapTo((pos.value - dx / widthPx).coerceIn(0f, slides.lastIndex.toFloat())) }
                        }
                    },
            ) {
                // only the pages on screen, worked out without recomposing each frame of a slide
                val near by remember { derivedStateOf { floor(pos.value).toInt()..ceil(pos.value).toInt() } }
                for (i in slides.indices) {
                    if (i !in near && i != index) continue
                    key(i) {
                        Box(
                            Modifier.fillMaxSize().graphicsLayer {
                                val d = abs(pos.value - i).coerceIn(0f, 1f)
                                alpha = Curves.easeInOut(1 - d)
                                val s = 1 - 0.04f * d
                                scaleX = s; scaleY = s
                            },
                        ) { TourPage(slides[i], i == index, stageW.dp, stageH.dp, textHeight.dp, pad, wide) }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(footerHeight.dp).padding(start = (pad + 4).dp, end = pad.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
                Controls(index, last, if (index == 0) null else ({ go(index - 1) }), ::next, ::go)
            }
        }
    }
}

/** A page: the stage, then the kicker, title and line under it, which rise into place when the page comes up. */
@Composable
private fun TourPage(slide: Slide, active: Boolean, stageW: Dp, stageH: Dp, textHeight: Dp, pad: Float, wide: Boolean) {
    val c = BnTheme.colors
    val enter = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) { enter.snapTo(0f); enter.animateTo(1f, tween(640, easing = LinearEasing)) }
    }
    val scene = remember(slide) { slide.scene() }
    fun Modifier.rise(a: Float, b: Float) = graphicsLayer {
        val k = Curves.easeOutCubic(((enter.value - a) / (b - a)).coerceIn(0f, 1f))
        alpha = k
        translationY = (1 - k) * 0.35f * size.height
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        val stageShape = RoundedCornerShape(18.dp)
        Box(Modifier.size(stageW, stageH).border(1.dp, c.hairline, stageShape).clip(RoundedCornerShape(17.dp))) {
            TourStage(scene, active, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth().height(textHeight).padding(horizontal = (pad + 4).dp)) {
            Text(
                slide.kicker.uppercase(), Modifier.rise(0f, 0.6f), maxLines = 1,
                style = BnType.micro.copy(color = c.accent, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                slide.title, Modifier.rise(0.1f, 0.75f), maxLines = if (wide) 1 else 2, overflow = TextOverflow.Ellipsis,
                style = BnType.display.copy(color = c.text, fontSize = if (wide) 26.sp else 21.sp, lineHeight = 1.15.em),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                slide.text, Modifier.rise(0.22f, 0.9f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = BnType.bodyLarge.copy(color = c.text2, fontSize = if (wide) 15.sp else 14.sp, fontWeight = FontWeight.Normal, lineHeight = 1.4.em),
            )
        }
    }
}

/** The progress dots (the current one stretched) and the buttons. */
@Composable
private fun Controls(index: Int, last: Boolean, onBack: (() -> Unit)?, onNext: () -> Unit, onDot: (Int) -> Unit) {
    val c = BnTheme.colors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            for (i in slides.indices) {
                val width by animateDpAsState(if (i == index) 22.dp else 7.dp, tween(320, easing = BnMotion.Ease), label = "tourDot")
                val color by animateColorAsState(
                    when {
                        i == index -> c.accent
                        i < index -> c.handle
                        else -> c.hairline
                    },
                    tween(320, easing = BnMotion.Ease), label = "tourDotColor",
                )
                Box(
                    Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Page ${i + 1} of ${slides.size}") { onDot(i) }
                        .padding(horizontal = 3.dp, vertical = 10.dp),
                ) { Box(Modifier.size(width, 7.dp).background(color, RoundedCornerShape(4.dp))) }
            }
        }
        Spacer(Modifier.width(8.dp))
        if (onBack != null) {
            BnButton("Back", onBack, kind = BnButtonKind.Quiet, height = 42.dp)
            Spacer(Modifier.width(4.dp))
        }
        BnButton(if (last) "Get started" else "Next", onNext, kind = BnButtonKind.Primary, height = 42.dp)
    }
}
