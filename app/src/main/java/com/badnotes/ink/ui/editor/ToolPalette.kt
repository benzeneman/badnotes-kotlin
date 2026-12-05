package com.badnotes.ink.ui.editor

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Interests
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FlipToBack
import androidx.compose.material.icons.outlined.FlipToFront
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.HistoryEdu
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.badnotes.ink.R
import androidx.compose.material.icons.outlined.Highlight
import com.badnotes.ink.model.EraserMode
import com.badnotes.ink.model.Palette
import com.badnotes.ink.model.SizePresets
import com.badnotes.ink.model.Tool
import com.badnotes.ink.model.ToolState
import com.badnotes.ink.ui.theme.Accent
import com.davemorrissey.labs.subscaleview.ImageSource
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView

private fun iconFor(tool: Tool): ImageVector? = when (tool) {
    Tool.FOUNTAIN -> Icons.Outlined.HistoryEdu
    Tool.BALL -> Icons.Outlined.Edit
    Tool.PENCIL -> Icons.Outlined.Draw
    Tool.BRUSH -> Icons.Outlined.Brush
    Tool.HIGHLIGHTER -> Icons.Outlined.BorderColor
    Tool.ERASER -> null
    Tool.LASSO -> Icons.Outlined.Gesture
    Tool.TEXT -> Icons.Outlined.TextFields
    Tool.STICKY -> null
    Tool.TAPE -> null
    Tool.SHAPE -> Icons.Outlined.Interests
    Tool.LASER -> Icons.Outlined.Highlight
    Tool.CALLIGRAPHY -> Icons.Outlined.HistoryEdu
}

/** Floating tool palette: tools, 5 colours, 3 sizes, eraser mode, shape snapping. */
@Composable
fun ToolPalette(
    state: ToolState,
    onChange: (ToolState) -> Unit,
    modifier: Modifier = Modifier,
    stickersOpen: Boolean = false,
    onStickers: () -> Unit = {},
    /** The selected pen was tapped again: open or close its settings. */
    onToolReselected: (Tool) -> Unit = {},
    /** Tape: remove every tape on the page in view. */
    onRemoveAllTape: () -> Unit = {},
    /** Tape: quiz yourself on everything under tape. */
    onTapeQuiz: () -> Unit = {},
    /** Shown on top of the palette (the sticker panel). */
    top: @Composable () -> Unit = {},
) {
    var sliderOpen by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // Settings panels scroll when taller than the room above the palette (a pen's panel
            // with draw-and-hold and pen gestures is taller than a landscape tablet): the tools
            // and colours below always stay on screen.
            val maxPanel = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.6f).dp
            Column(
                Modifier.heightIn(max = maxPanel).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                top()
            }
            AnimatedVisibility(state.tool == Tool.ERASER) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                    FilterChip(
                        selected = state.eraserMode == EraserMode.PRECISE,
                        onClick = { onChange(state.copy(eraserMode = EraserMode.PRECISE)) },
                        label = { Text("Precise (cut)") },
                    )
                    FilterChip(
                        selected = state.eraserMode == EraserMode.STROKE,
                        onClick = { onChange(state.copy(eraserMode = EraserMode.STROKE)) },
                        label = { Text("Whole stroke") },
                    )
                }
            }
            AnimatedVisibility(state.tool == Tool.TAPE) {
                val pen = state.penOf(Tool.TAPE)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 4.dp).horizontalScroll(rememberScrollState()),
                ) {
                    FilterChip(
                        selected = state.tapeStraight,
                        onClick = { onChange(state.copy(tapeStraight = !state.tapeStraight)) },
                        label = { Text("Straight") },
                    )
                    com.badnotes.ink.engine.TapePatterns.names.forEachIndexed { i, name ->
                        FilterChip(
                            selected = pen.tapePattern == i,
                            onClick = { onChange(state.withPen(Tool.TAPE, pen.copy(tapePattern = i))) },
                            label = { Text(name) },
                        )
                    }
                    TextButton(onClick = onTapeQuiz) { Text("Quiz me") }
                    TextButton(onClick = onRemoveAllTape) { Text("Remove all tape") }
                }
            }
            AnimatedVisibility(state.tool == Tool.SHAPE) {
                ShapeKindRow(state, onChange)
            }
            AnimatedVisibility(state.tool == Tool.HIGHLIGHTER) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
                    FilterChip(
                        selected = state.highlightStraight,
                        onClick = { onChange(state.copy(highlightStraight = !state.highlightStraight)) },
                        label = { Text("Straight line") },
                    )
                }
            }
            AnimatedVisibility(sliderOpen && state.tool != Tool.LASSO) {
                val range = SizePresets.range(state.tool)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(360.dp)) {
                    Text("Size", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(end = 8.dp))
                    Slider(
                        value = state.size,
                        onValueChange = { onChange(state.withSize(it)) },
                        valueRange = range,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "%.1f pt".format(state.size),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(start = 8.dp).width(48.dp),
                    )
                }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (tool in Tool.entries) {
                    val selected = tool == state.tool
                    IconButton(
                        onClick = { if (selected) onToolReselected(tool) else onChange(state.copy(tool = tool)) },
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) Accent.copy(alpha = 0.16f) else Color.Transparent),
                    ) {
                        val tint = if (selected) Accent else MaterialTheme.colorScheme.onSurface
                        val icon = iconFor(tool)
                        if (icon != null) Icon(icon, tool.label, tint = tint)
                        else Icon(painterResource(when (tool) {
                            Tool.STICKY -> R.drawable.ic_sticky
                            Tool.TAPE -> R.drawable.ic_tape
                            else -> R.drawable.ic_eraser
                        }), tool.label, tint = tint)
                    }
                }
                IconButton(
                    onClick = { onChange(state.copy(shapeSnap = !state.shapeSnap)) },
                    modifier = Modifier.clip(CircleShape)
                        .background(if (state.shapeSnap) Accent.copy(alpha = 0.16f) else Color.Transparent),
                ) {
                    Icon(Icons.Outlined.Category, "Shape snap (draw and hold)", tint = if (state.shapeSnap) Accent else Color.Gray)
                }
                IconButton(
                    onClick = onStickers,
                    modifier = Modifier.clip(CircleShape)
                        .background(if (stickersOpen) Accent.copy(alpha = 0.16f) else Color.Transparent),
                ) {
                    Icon(painterResource(R.drawable.ic_sticker), "Stickers", tint = if (stickersOpen) Accent else MaterialTheme.colorScheme.onSurface)
                }
            }
            // Second row: colours and sizes (fits phones; scrolls if ever too narrow).
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (state.tool == Tool.LASER) {
                    for (c in com.badnotes.ink.render.LaserPointer.colors) {
                        val selected = c == state.laserColor
                        Box(
                            Modifier
                                .padding(4.dp)
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(c))
                                .border(
                                    if (selected) BorderStroke(3.dp, Accent) else BorderStroke(1.dp, Color(0x33000000)),
                                    CircleShape,
                                )
                                .clickable { onChange(state.copy(laserColor = c)) },
                        )
                    }
                }
                val colors = if (state.tool == Tool.LASER) emptyList() else state.rowOf(com.badnotes.ink.model.BarColors.key(state.tool))
                colors.forEachIndexed { i, c ->
                    val selected = c == state.color
                    Box(
                        Modifier
                            .padding(4.dp)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(c))
                            .border(
                                if (selected) BorderStroke(3.dp, Accent) else BorderStroke(1.dp, Color(0x33000000)),
                                CircleShape,
                            )
                            .clickable { onChange(state.withColor(c)) },
                    )
                }
                if (state.tool != Tool.LASSO && state.tool != Tool.LASER) {
                    Divider()
                    SizeDots(state, onChange, onToggleSlider = { sliderOpen = !sliderOpen })
                }
            }
        }
    }
}

/**
 * Five size presets drawn at their real relative thickness (highlighter as a wide band in its
 * colour). Tapping the selected preset again opens a slider for fine sizes.
 */
@Composable
private fun SizeDots(state: ToolState, onChange: (ToolState) -> Unit, onToggleSlider: () -> Unit) {
    val presets = SizePresets.presets(state.tool)
    val range = SizePresets.range(state.tool)
    val current = state.size
    val nearest = presets.indices.minByOrNull { kotlin.math.abs(presets[it] - current) } ?: 0
    val exact = kotlin.math.abs(presets[nearest] - current) < 0.01f
    presets.forEachIndexed { i, value ->
        val selected = exact && i == nearest
        val f = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
        Box(
            Modifier.padding(2.dp).size(36.dp).clip(CircleShape)
                .background(if (selected) Accent.copy(alpha = 0.16f) else Color.Transparent)
                .clickable { if (selected) onToggleSlider() else onChange(state.withSize(value)) },
            contentAlignment = Alignment.Center,
        ) {
            val color = if (state.tool == Tool.ERASER) Color.Gray else Color(state.color)
            if (state.tool == Tool.HIGHLIGHTER) {
                Box(Modifier.size(width = 24.dp, height = (4 + 16 * f).dp).clip(RoundedCornerShape(2.dp)).background(color))
            } else {
                val d: Dp = (3 + 21 * f).dp
                Box(Modifier.size(d).clip(CircleShape).background(color))
            }
        }
    }
}

@Composable
private fun Divider() {
    Spacer(Modifier.padding(horizontal = 6.dp).width(1.dp).height(28.dp).background(Color(0x22000000)))
}

/**
 * Side panel for a large reference image (photo of a whiteboard, a scanned page, a diagram).
 * SubsamplingScaleImageView decodes only the visible tiles at the needed resolution, so even
 * very large images zoom smoothly without loading the full bitmap.
 */
@Composable
fun ReferencePanel(uri: Uri, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.background(Color(0xFF202124))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SubsamplingScaleImageView(ctx).apply {
                    setMinimumTileDpi(160)
                    setDoubleTapZoomScale(2f)
                }
            },
            update = { view ->
                if (view.tag != uri) {
                    view.tag = uri
                    view.setImage(ImageSource.uri(uri))
                }
            },
        )
        IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)) {
            Icon(Icons.Filled.Close, "Close reference", tint = Color.White)
        }
        Text(
            "Reference",
            Modifier.align(Alignment.TopStart).padding(12.dp).fillMaxWidth(0.5f),
            color = Color.White.copy(alpha = 0.7f),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

/**
 * Sticker picker: the built-in vector pack and "My stickers" (the user's own pictures, kept for
 * every note). Tap one to place it in the middle of the view; long-press one of yours to
 * remove it from the library (notes that use it keep their copy).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun StickerPanel(
    mine: List<java.io.File>,
    onBuiltIn: (String) -> Unit,
    onMine: (java.io.File) -> Unit,
    onAdd: () -> Unit,
    onRemove: (java.io.File) -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.width(360.dp).padding(bottom = 6.dp)) {
        Row {
            FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("Stickers") }, modifier = Modifier.padding(end = 8.dp))
            FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("My stickers") })
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).height(64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tab == 0) {
                for (s in com.badnotes.ink.render.Stickers.all) {
                    Box(
                        Modifier.padding(4.dp).size(width = (52f * maxOf(1f, s.w / s.h).coerceAtMost(2.2f)).dp, height = 52.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onBuiltIn(s.name) },
                        contentAlignment = Alignment.Center,
                    ) {
                        androidx.compose.foundation.Canvas(Modifier.padding(4.dp).fillMaxSize()) {
                            // Fit the sticker's own proportions into the tile.
                            val k = minOf(size.width / s.w, size.height / s.h)
                            val w = s.w * k
                            val h = s.h * k
                            val l = (size.width - w) / 2
                            val t = (size.height - h) / 2
                            drawIntoCanvas {
                                com.badnotes.ink.render.Stickers.draw(it.nativeCanvas, s.name, com.badnotes.ink.model.Bounds(l, t, l + w, t + h))
                            }
                        }
                    }
                }
            } else {
                IconButton(onClick = onAdd) { Icon(Icons.Outlined.AddPhotoAlternate, "Add a sticker from photos") }
                if (mine.isEmpty()) {
                    Text("Add your own PNG stickers", style = MaterialTheme.typography.labelMedium, color = Color.Gray)
                }
                for (f in mine) {
                    coil3.compose.AsyncImage(
                        model = f,
                        contentDescription = "Sticker",
                        modifier = Modifier.padding(4.dp).size(52.dp).clip(RoundedCornerShape(8.dp))
                            .combinedClickable(onClick = { onMine(f) }, onLongClick = { onRemove(f) }),
                    )
                }
            }
        }
    }
}
