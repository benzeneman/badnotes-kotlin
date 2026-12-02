package com.badnotes.ink.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.Page
import com.badnotes.ink.ui.components.BnSegment
import com.badnotes.ink.ui.components.BnSegmented
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** What a screenshot is of: [area] of [page], cut to [outline] if there is one; shown near (sx, sy). */
data class ShotRequest(
    val page: Page, val area: Bounds, val outline: FloatArray?, val sx: Float, val sy: Float,
    /** The area's left and top on screen (the card sits level with its top). */
    val left: Float = sx, val top: Float = sy,
)

/**
 * The lasso's Screenshot (like badnotes-app): a small card by the selection with the picture,
 * cut to the lasso or as a rectangle, with the paper or without it, and Copy, Share and Save.
 * A tap outside closes it.
 */
/** The card's choices, kept for the app session (BadNotes keeps them while it runs). */
private object ShotChoices {
    var lasso = true
    var paper = true
}

@Composable
fun ScreenshotCard(req: ShotRequest, vm: EditorViewModel, onDone: (message: String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = BnTheme.colors
    var lassoShape by remember { mutableStateOf(req.outline != null && ShotChoices.lasso) }
    var withPaper by remember { mutableStateOf(ShotChoices.paper) }
    var shot by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(true) }
    LaunchedEffect(lassoShape, withPaper) {
        busy = true
        shot = vm.renderShot(req.page, req.area, if (lassoShape) req.outline else null, withPaper)
        busy = false
    }
    fun act(block: suspend (Bitmap) -> String?) {
        val b = shot ?: return
        if (busy) return
        busy = true
        scope.launch { onDone(block(b)) }
    }
    val shown = remember { androidx.compose.animation.core.MutableTransitionState(false) }.apply { targetState = true }
    Box(
        Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDone(null) },
    ) {
        androidx.compose.animation.AnimatedVisibility(
            shown,
            // Placed first, then sized: the placing needs the whole screen's width, not the card's.
            modifier = Modifier.layout { m, cons ->
                val p = m.measure(cons.copy(minWidth = 0, minHeight = 0))
                val margin = 8.dp.roundToPx()
                val gap = 16.dp.roundToPx()
                layout(p.width, p.height) {
                    // Beside the selection (BadNotes: right of it, else left), level with its top.
                    val right = req.sx.roundToInt() + gap
                    val x = if (right + p.width < cons.maxWidth - margin) right else req.left.roundToInt() - gap - p.width
                    p.place(
                        x.coerceIn(margin, maxOf(margin, cons.maxWidth - p.width - margin)),
                        req.top.roundToInt().coerceIn(72.dp.roundToPx(), maxOf(72.dp.roundToPx(), cons.maxHeight - p.height - margin)),
                    )
                }
            },
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(BnMotion.FAST)) +
                androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(BnMotion.FAST), 0.96f),
        ) {
            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier.width(300.dp)
                    .shadow(12.dp, shape, ambientColor = Color(0x61000000), spotColor = Color(0x61000000))
                    .background(c.surface, shape)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(12.dp)).background(c.sunkenSoft).padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val b = shot
                    when {
                        b != null -> Image(b.asImageBitmap(), "Screenshot", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        busy -> CircularProgressIndicator(Modifier.size(20.dp), color = c.accent, strokeWidth = 2.dp)
                        else -> Text("Nothing to show", style = BnType.caption.copy(color = c.muted))
                    }
                }
                if (req.outline != null) {
                    BnSegmented(
                        listOf(BnSegment(true, "Lasso shape"), BnSegment(false, "Rectangle")), lassoShape,
                        { lassoShape = it; ShotChoices.lasso = it }, Modifier.fillMaxWidth(), height = 32.dp,
                    )
                }
                BnSegmented(
                    listOf(BnSegment(true, "With paper"), BnSegment(false, "No paper")), withPaper,
                    { withPaper = it; ShotChoices.paper = it }, Modifier.fillMaxWidth(), height = 32.dp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Action("Copy", Icons.Outlined.ContentCopy, Modifier.weight(1f)) {
                        act {
                            vm.copyShot(it, req.area)
                            com.badnotes.ink.engine.Clipboard.offer.value = "1 picture copied"
                            null
                        }
                    }
                    Action("Share", Icons.Outlined.IosShare, Modifier.weight(1f)) {
                        act {
                            val f = vm.sharePng(it)
                            val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", f)
                            val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                                .setType("image/png")
                                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            context.startActivity(android.content.Intent.createChooser(send, "Share screenshot"))
                            null
                        }
                    }
                    Action("Save", Icons.Outlined.Download, Modifier.weight(1f)) {
                        act { if (vm.saveToGallery(it)) "Saved" else "Could not save it" }
                    }
                }
            }
        }
    }
}

@Composable
private fun Action(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val c = BnTheme.colors
    Column(
        modifier.height(56.dp).clip(RoundedCornerShape(10.dp)).background(c.sunkenSoft).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = c.text)
        Spacer(Modifier.height(4.dp))
        Text(label, style = BnType.micro.copy(color = c.text, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
    }
}
