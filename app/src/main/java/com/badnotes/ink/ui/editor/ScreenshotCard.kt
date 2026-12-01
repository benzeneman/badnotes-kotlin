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
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.Page
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** What a screenshot is of: [area] of [page], cut to [outline] if there is one; shown near (sx, sy). */
data class ShotRequest(val page: Page, val area: Bounds, val outline: FloatArray?, val sx: Float, val sy: Float)

/**
 * The lasso's Screenshot (like badnotes-app): a small card by the selection with the picture,
 * cut to the lasso or as a rectangle, with the paper or without it, and Copy, Share and Save.
 * A tap outside closes it.
 */
@Composable
fun ScreenshotCard(req: ShotRequest, vm: EditorViewModel, onDone: (message: String?) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var lassoShape by remember { mutableStateOf(req.outline != null) }
    var withPaper by remember { mutableStateOf(true) }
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
    Box(
        Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDone(null) },
    ) {
        Surface(
            // Placed first, then sized: the placing needs the whole screen's width, not the card's.
            modifier = Modifier.layout { m, c ->
                val p = m.measure(c.copy(minWidth = 0, minHeight = 0))
                val margin = 8.dp.roundToPx()
                layout(p.width, p.height) {
                    // Beside the selection, on the side with room.
                    val right = req.sx.roundToInt() + margin
                    val x = if (right + p.width < c.maxWidth) right else req.sx.roundToInt() - p.width - margin
                    p.place(
                        x.coerceIn(margin, maxOf(margin, c.maxWidth - p.width - margin)),
                        (req.sy.roundToInt() - p.height / 2).coerceIn(margin, maxOf(margin, c.maxHeight - p.height - margin)),
                    )
                }
            }.width(300.dp).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
            shape = RoundedCornerShape(18.dp),
            shadowElevation = 12.dp,
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFEDEDF0)).padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val b = shot
                    when {
                        b != null -> Image(b.asImageBitmap(), "Screenshot", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        busy -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else -> Text("Nothing to show", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                }
                if (req.outline != null) {
                    Toggle("Lasso shape", "Rectangle", lassoShape) { lassoShape = it }
                }
                Toggle("With paper", "No paper", withPaper) { withPaper = it }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Action("Copy", Icons.Outlined.ContentCopy, Modifier.weight(1f)) {
                        act { vm.copyShot(it, req.area); "Copied: Paste it on any page" }
                    }
                    Action("Share", Icons.Outlined.Share, Modifier.weight(1f)) {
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
                        act { if (vm.saveToGallery(it)) "Saved to Pictures/BadNotes" else "Could not save it" }
                    }
                }
            }
        }
    }
}

@Composable
private fun Toggle(a: String, b: String, first: Boolean, onPick: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        FilterChip(selected = first, onClick = { onPick(true) }, label = { Text(a) }, modifier = Modifier.weight(1f))
        FilterChip(selected = !first, onClick = { onPick(false) }, label = { Text(b) }, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Action(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.height(56.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
        color = Color(0xFFEDEDF0),
    ) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}
