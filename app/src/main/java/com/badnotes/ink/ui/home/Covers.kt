package com.badnotes.ink.ui.home

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Rect as ARect
import android.graphics.RectF
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnChip
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnToggleRow
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import java.io.File
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * BadNotes' notebook covers on screen (notebook_cover.dart, BnCoverFrame in bn_tiles.dart): the art
 * drawn once into a bitmap and kept (BadNotes' FrozenPicture), the name on covers made for it, the
 * frame with its spine, shadow, star and selection check, and the cover library to choose one.
 */

/** Rounded corners baked into a cover's picture (dp): the spine side and the open side. */
data class CoverCorners(val left: Float, val right: Float) {
    companion object {
        /** BnRadius.cover: 4 at the spine, 12 at the edge. */
        val Cover = CoverCorners(4f, 12f)

        /** A cover library tile: 3 and 9. */
        val Tile = CoverCorners(3f, 9f)
    }
}

/** Cover pictures, drawn once per design, size and rounding, and kept while there is room. */
object CoverBitmaps {
    private val cache = object : LruCache<String, ImageBitmap>(40 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun get(design: CoverDesign, wPx: Int, hPx: Int, density: Float, corners: CoverCorners?, border: Int?): ImageBitmap {
        val w = max(1, wPx)
        val h = max(1, hPx)
        val key = "${design.id}|$w|$h|$density|$corners|$border"
        cache.get(key)?.let { return it }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.scale(density, density)
        val lw = w / density
        val lh = h / density
        val radii = corners?.let { floatArrayOf(it.left, it.left, it.right, it.right, it.right, it.right, it.left, it.left) }
        if (radii != null) {
            c.clipPath(android.graphics.Path().apply { addRoundRect(RectF(0f, 0f, lw, lh), radii, android.graphics.Path.Direction.CW) })
        }
        design.paint(c, lw, lh)
        if (border != null) {
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = border
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 1f
            }
            val r = RectF(0.5f, 0.5f, lw - 0.5f, lh - 0.5f)
            if (radii != null) {
                c.drawPath(android.graphics.Path().apply {
                    addRoundRect(r, FloatArray(8) { max(0f, radii[it] - 0.5f) }, android.graphics.Path.Direction.CW)
                }, p)
            } else c.drawRect(r, p)
        }
        val image = bmp.asImageBitmap()
        cache.put(key, image)
        return image
    }
}

/**
 * A cover's art filling its box, with the notebook's name at the bottom left on designs that show a
 * label (BadNotes `NotebookCover`). [showTitle] null = the design's own default. [corners] and
 * [border] are baked into the picture, so the caller needs no clip. The frame is up to the caller.
 */
@Composable
fun CoverArt(
    design: CoverDesign,
    title: String,
    modifier: Modifier = Modifier,
    showTitle: Boolean? = null,
    corners: CoverCorners? = null,
    border: Color? = null,
) {
    BoxWithConstraints(modifier) {
        val width = maxWidth
        val borderArgb = border?.toArgb()
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                val image = CoverBitmaps.get(design, size.width.roundToInt(), size.height.roundToInt(), density, corners, borderArgb)
                onDrawBehind { drawImage(image) }
            },
        )
        if ((showTitle ?: design.label) && title.isNotEmpty()) CoverTitle(design, title, width)
    }
}

/** The name on a cover: 9 % of the width (8–13), semibold; a white pill behind it on busy art. */
@Composable
private fun BoxScope.CoverTitle(design: CoverDesign, title: String, w: Dp) {
    val size = (w.value * 0.09f).coerceIn(8f, 13f)
    val style = BnType.caption.copy(
        fontSize = size.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = (size * 1.2f).sp,
        color = if (design.dark) Color(0xCCFFFFFF) else Color(0xBF1C1C1E),
    )
    val busy = !design.label || design.id in busyCovers
    Box(Modifier.align(Alignment.BottomStart).padding(start = w * 0.136f, end = w * 0.08f, bottom = w * 0.09f)) {
        if (busy) {
            Box(Modifier.background(Color(0xEBFFFFFF), RoundedCornerShape(6.dp)).padding(horizontal = w * 0.05f, vertical = w * 0.03f)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = style)
            }
        } else {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = style)
        }
    }
}

/** The covers' soft shadow (BnShadows.cover) blurred once and stretched round each cover by nine slices. */
private object CoverShadow {
    private const val PAD = 24f
    private const val BOX = 24f
    private const val RADIUS = 8f
    private var image: Bitmap? = null
    private var forDensity = 0f
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

    private fun picture(d: Float): Bitmap {
        image?.let { if (forDensity == d) return it }
        val side = ((PAD * 2 + BOX) * d).roundToInt()
        val bmp = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        // (colour, blur radius, y offset), as BnShadows.cover
        for ((color, blurRadius, dy) in listOf(Triple(0x0F000000, 2f, 1f), Triple(0x14000000, 10f, 5f))) {
            val sigma = (blurRadius * 0.57735f + 0.5f) * d
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                maskFilter = BlurMaskFilter(max(0.01f, (sigma - 0.5f) / 0.57735f), BlurMaskFilter.Blur.NORMAL)
            }
            c.drawRoundRect(RectF(PAD * d, (PAD + dy) * d, (PAD + BOX) * d, (PAD + BOX + dy) * d), RADIUS * d, RADIUS * d, p)
        }
        image = bmp
        forDensity = d
        return bmp
    }

    fun DrawScope.drawCoverShadow() {
        if (size.width <= 0f || size.height <= 0f) return
        val bmp = picture(density)
        val s = floatArrayOf(0f, (PAD + RADIUS) * density, (PAD + BOX - RADIUS) * density, bmp.width.toFloat())
        val pad = PAD * density
        val corner = (PAD + RADIUS) * density
        val xs = floatArrayOf(-pad, -pad + corner, size.width + pad - corner, size.width + pad)
        val ys = floatArrayOf(-pad, -pad + corner, size.height + pad - corner, size.height + pad)
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (i in 0 until 3) for (j in 0 until 3) {
                if (xs[j + 1] <= xs[j] || ys[i + 1] <= ys[i]) continue
                nc.drawBitmap(
                    bmp,
                    ARect(s[j].roundToInt(), s[i].roundToInt(), s[j + 1].roundToInt(), s[i + 1].roundToInt()),
                    RectF(xs[j], ys[i], xs[j + 1], ys[i + 1]),
                    paint,
                )
            }
        }
    }
}

/** A rounded rect [spread] beyond the box, its corners grown by as much (a BoxShadow's spread). */
private fun DrawScope.spreadRect(spread: Float, left: Float, right: Float, color: Color, dy: Float = 0f) {
    val rr = RoundRect(
        -spread, -spread + dy, size.width + spread, size.height + spread + dy,
        topLeftCornerRadius = CornerRadius(left + spread), bottomLeftCornerRadius = CornerRadius(left + spread),
        topRightCornerRadius = CornerRadius(right + spread), bottomRightCornerRadius = CornerRadius(right + spread),
    )
    drawPath(Path().apply { addRoundRect(rr) }, color)
}

/** Material's rounded star, for favourites on a cover. */
@Composable
private fun FavoriteStar(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val cx = size.width / 2
        val cy = size.height * 0.53f
        val outer = size.minDimension * 0.42f
        val inner = outer * 0.48f
        val path = Path()
        for (k in 0 until 10) {
            val a = -Math.PI / 2 + k * Math.PI / 5
            val r = if (k % 2 == 0) outer else inner
            val x = cx + (Math.cos(a) * r).toFloat()
            val y = cy + (Math.sin(a) * r).toFloat()
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color)
        drawPath(path, color, style = Stroke(size.minDimension * 0.08f, join = StrokeJoin.Round))
    }
}

/**
 * A notebook cover's frame (BadNotes `BnCoverFrame`): radius 4 12 12 4 with a darker 10 dp spine,
 * the cover shadow, and inside it [label] at the bottom left, a star for a [favorite], and the
 * multi-select check. [outlined]: a hairline edge, for a white page on the light desk.
 */
@Composable
fun BnCoverFrame(
    modifier: Modifier = Modifier,
    label: String? = null,
    dark: Boolean = false,
    favorite: Boolean = false,
    outlined: Boolean = false,
    selected: Boolean = false,
    selecting: Boolean = false,
    spine: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val c = BnTheme.colors
    val ring by animateFloatAsState(if (selected) 1f else 0f, BnMotion.fast(), label = "coverRing")
    Box(
        modifier
            .drawBehind {
                with(CoverShadow) { drawCoverShadow() }
                if (ring > 0f) {
                    val l = 4.dp.toPx()
                    val r = 12.dp.toPx()
                    spreadRect(4.dp.toPx(), l, r, c.accent.copy(alpha = c.accent.alpha * ring))
                    spreadRect(2.dp.toPx(), l, r, c.desk.copy(alpha = ring))
                }
            }
            .clip(BnRadius.cover),
    ) {
        content()
        if (spine) Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(10.dp).background(Color(0x14000000)))
        if (outlined) Box(Modifier.matchParentSize().border(1.dp, c.hairline, BnRadius.cover))
        if (label != null) {
            Text(
                label, Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 10.dp, bottom = 12.dp),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = BnType.caption.copy(fontWeight = FontWeight.SemiBold, color = if (dark) Color(0xCCFFFFFF) else Color(0xBF1C1C1E)),
            )
        }
        if (favorite && !selecting) {
            FavoriteStar(if (dark) Color(0xFFF2C94C) else Color(0xFF2D3260), Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp).size(16.dp))
        }
        val showCheck = selecting || selected
        val scale by animateFloatAsState(if (showCheck) 1f else 0.6f, BnMotion.fast(), label = "checkScale")
        val alpha by animateFloatAsState(if (showCheck) 1f else 0f, BnMotion.fast(), label = "checkAlpha")
        val fill by animateColorAsState(if (selected) c.accent else Color.White.copy(alpha = 0.85f), BnMotion.fast(), label = "checkFill")
        val tick by animateFloatAsState(if (selected) 1f else 0f, BnMotion.fast(), label = "checkTick")
        if (alpha > 0f) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp).size(24.dp)
                    .graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }
                    .background(fill, CircleShape)
                    .border(if (selected) 2.dp else 1.5.dp, if (selected) Color.White else c.faint, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.Check, null, Modifier.size(13.dp).graphicsLayer { scaleX = tick; scaleY = tick }, tint = Color.White)
            }
        }
    }
}

private val invertMatrix = ColorMatrix(
    floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f,
    ),
)

/**
 * A notebook as the home screen shows it (BadNotes PreviewCard's cover): its [cover] design (an id;
 * "" for none) in the frame, else the first page ([thumb], anything Coil loads; [thumbKey] its
 * memory-cache key), else a blank page with the name written on it. [asRow]: the little cover of a
 * list row (no name, no star). [invertPage]: dark mode shows pages inverted. [overlay] goes on top
 * (badges such as PDF).
 */
@Composable
fun NotebookCoverView(
    cover: String,
    title: String,
    modifier: Modifier = Modifier,
    thumb: Any? = null,
    thumbKey: String? = null,
    showName: Boolean? = null,
    asRow: Boolean = false,
    favorite: Boolean = false,
    selected: Boolean = false,
    selecting: Boolean = false,
    invertPage: Boolean = false,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val design = remember(cover) { Covers.of(cover) }
    if (design != null) {
        BnCoverFrame(
            modifier,
            dark = luminance(coverColor(design)) < 0.3,
            favorite = !asRow && favorite,
            selected = selected,
            selecting = selecting,
        ) {
            CoverArt(design, if (asRow) "" else title, Modifier.fillMaxSize(), showTitle = showName)
            overlay()
        }
        return
    }
    val context = LocalContext.current
    val showsPage = remember(thumb, thumbKey) {
        when (thumb) {
            null -> false
            is File -> thumb.exists()
            else -> true
        }
    }
    BnCoverFrame(
        modifier,
        label = if (!asRow && !showsPage) title else null,
        dark = !showsPage && invertPage,
        favorite = !asRow && favorite,
        outlined = true,
        selected = selected,
        selecting = selecting,
    ) {
        if (showsPage) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(thumb).apply { if (thumbKey != null) memoryCacheKey(thumbKey) }.build(),
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                alignment = Alignment.TopCenter,
                contentScale = ContentScale.Crop,
                colorFilter = if (invertPage) ColorFilter.colorMatrix(invertMatrix) else null,
                filterQuality = FilterQuality.Medium,
            )
        } else {
            Box(Modifier.fillMaxSize().background(if (invertPage) Color(0xFF030303) else Color(0xFFFCFCFC)))
        }
        overlay()
    }
}

/** One cover to choose (88 × 118 at its narrowest), with its name under it. */
@Composable
fun CoverTile(
    design: CoverDesign,
    selected: Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "",
    showTitle: Boolean? = null,
    showName: Boolean = true,
    width: Dp = 88.dp,
) {
    val c = BnTheme.colors
    Column(modifier.width(width).clickable(remember { MutableInteractionSource() }, null, onClick = onTap)) {
        Box(
            Modifier.size(width, width * 118f / 88f).drawBehind {
                val l = 3.dp.toPx()
                val r = 9.dp.toPx()
                if (selected) {
                    spreadRect(4.dp.toPx(), l, r, c.accent)
                    spreadRect(2.dp.toPx(), l, r, c.surface)
                } else {
                    spreadRect(0f, l, r, Color(0x14000000), dy = 1.dp.toPx())
                }
            },
        ) {
            CoverArt(design, title, Modifier.fillMaxSize(), showTitle, CoverCorners.Tile, Color(0x14000000))
        }
        if (showName) {
            Spacer(Modifier.height(6.dp))
            Text(
                design.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = BnType.micro.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) c.accentStrong else c.muted,
                ),
            )
        }
    }
}

/**
 * Every cover by section, in rows of 88 dp-or-wider tiles that fill the width (BadNotes `CoverPicker`).
 * The [selected] one has a ring. [only]: just that section.
 */
@Composable
fun CoverGrid(
    selected: CoverDesign?,
    onSelected: (CoverDesign) -> Unit,
    modifier: Modifier = Modifier,
    title: String = "",
    showTitle: Boolean? = null,
    only: String? = null,
    padding: Dp = 20.dp,
) {
    val c = BnTheme.colors
    BoxWithConstraints(modifier) {
        val full = maxWidth
        val gap = 12f
        val width = (full - padding * 2).value
        val columns = floor((width + gap) / (88f + gap)).toInt().coerceIn(1, 8)
        val tile = floor((width - gap * (columns - 1)) / columns).coerceAtLeast(1f)
        LazyColumn(Modifier.fillMaxSize()) {
            for ((section, designs) in Covers.sections) {
                if (only != null && only != section) continue
                val solid = section == "Solid colors"
                item(key = "h:$section") {
                    Text(
                        section, Modifier.padding(start = padding, end = padding, top = 14.dp, bottom = 8.dp),
                        style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.SemiBold),
                    )
                }
                val rows = designs.chunked(columns)
                itemsIndexed(rows, key = { i, _ -> "$section:$i" }) { i, row ->
                    Row(
                        Modifier.padding(horizontal = padding).padding(bottom = if (i < rows.lastIndex) gap.dp else 0.dp)
                            .height((tile * 118f / 88f + 22f).dp),
                        horizontalArrangement = Arrangement.spacedBy(gap.dp),
                    ) {
                        for (d in row) {
                            Box {
                                CoverTile(
                                    d, d == selected, { onSelected(d) },
                                    title = if (solid) "" else title, showTitle = showTitle, showName = !solid, width = tile.dp,
                                )
                                // BadNotes Pro covers: a small lock for free users
                                if (!com.badnotes.ink.ui.pro.ProCovers.isFree(d.id)) {
                                    com.badnotes.ink.ui.pro.ProLockBadge(Modifier.align(Alignment.TopEnd).padding(5.dp), size = 11.dp)
                                }
                            }
                        }
                    }
                }
            }
            item(key = "end") { Spacer(Modifier.height(20.dp)) }
        }
    }
}

/**
 * The cover library (BadNotes `showCoverLibrary`, design N28; [compact] is N26's side sheet): every
 * cover by section, a preview, "Show notebook name" (off unless [showName]), "No cover" and "Apply
 * cover". [onChoose] gets the design (null: no cover, the first page shows) and whether the name
 * goes on it. [compact] null: the side sheet below 1000 dp.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoverLibrary(
    current: CoverDesign?,
    title: String,
    onDismiss: () -> Unit,
    onChoose: (CoverDesign?, Boolean) -> Unit,
    showName: Boolean? = null,
    compact: Boolean? = null,
) {
    val c = BnTheme.colors
    val screenWidth = LocalConfiguration.current.screenWidthDp
    val narrow = compact ?: (screenWidth < 1000)
    var chosen by remember { mutableStateOf(current) }
    var only by remember { mutableStateOf<String?>(null) }
    // "Show notebook name": off unless the notebook already has it on
    var namesShown by remember { mutableStateOf(showName ?: false) }
    val titleStyle = BnType.section.copy(color = c.text, letterSpacing = (-0.1).sp)
    val block = Modifier.clickable(remember { MutableInteractionSource() }, null) {}

    @Composable
    fun Preview(width: Dp) {
        val design = chosen
        Box(Modifier.size(width, width * 214f / 160f).shadow(3.dp, RoundedCornerShape(8.dp), clip = false, ambientColor = Color(0x1F000000), spotColor = Color(0x1F000000))) {
            if (design == null) {
                Box(Modifier.fillMaxSize().background(c.surface, BnRadius.cover), contentAlignment = Alignment.Center) {
                    Text("First page", style = BnType.caption.copy(color = c.muted))
                }
            } else {
                CoverArt(design, title, Modifier.fillMaxSize(), showTitle = namesShown, corners = CoverCorners.Cover)
            }
        }
    }

    @Composable
    fun NameToggle(modifier: Modifier = Modifier) =
        BnToggleRow("Show notebook name", namesShown, { namesShown = it }, modifier)

    @Composable
    fun Grid(modifier: Modifier, padding: Dp) =
        CoverGrid(chosen, { chosen = it }, modifier, title, namesShown, only, padding)

    // BadNotes showAppleDialog: our scrim, the card popping in from 0.96
    HomeModal(onDismiss, edge = 0.dp) { close, progress ->
        val cancel = { close {} }
        val none = { close { onChoose(null, false) } }
        val apply = {
            // a Pro cover opens the paywall instead (the one the notebook already has stays allowed)
            if (com.badnotes.ink.ui.pro.ProCovers.mayChoose(chosen?.id, current?.id)) close { onChoose(chosen, namesShown) }
        }
        Box(
            Modifier.fillMaxSize(),
            contentAlignment = if (narrow) Alignment.CenterEnd else Alignment.Center,
        ) {
            if (!narrow) {
                com.badnotes.ink.ui.components.BnFrostedCard(
                    Modifier.padding(start = 40.dp, top = 36.dp, end = 40.dp, bottom = 30.dp).fillMaxSize().modalPop(progress).then(block),
                    padding = PaddingValues(0.dp),
                ) {
                    Row(Modifier.fillMaxSize()) {
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Row(Modifier.padding(start = 26.dp, top = 22.dp, end = 26.dp)) {
                                com.badnotes.ink.ui.components.BnIconBadge(Lucide.Palette, size = 32.dp)
                                Spacer(Modifier.width(10.dp))
                                Text("Notebook cover", Modifier.padding(top = 6.dp), style = titleStyle.copy(fontSize = 18.sp))
                                Spacer(Modifier.width(16.dp))
                                Box(Modifier.weight(1f), contentAlignment = Alignment.TopEnd) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        BnChip("All", selected = only == null, onTap = { only = null })
                                        for ((s, _) in Covers.sections) BnChip(s, selected = only == s, onTap = { only = s })
                                    }
                                }
                            }
                            Grid(Modifier.weight(1f).fillMaxWidth(), 26.dp)
                        }
                        Column(
                            Modifier.width(290.dp).fillMaxHeight()
                                .background(c.previewBg, RoundedCornerShape(topEnd = 17.dp, bottomEnd = 17.dp))
                                .padding(22.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Preview", Modifier.weight(1f), style = titleStyle)
                                RoundClose(cancel)
                            }
                            Box(Modifier.fillMaxWidth().padding(vertical = 26.dp), contentAlignment = Alignment.Center) { Preview(160.dp) }
                            NameToggle()
                            Spacer(Modifier.height(8.dp))
                            BnButton("No cover (show first page)", none, expand = true, icon = Lucide.FileText, height = 44.dp, radius = 999.dp)
                            Spacer(Modifier.weight(1f))
                            BnButton("Apply cover", if (chosen == null) null else apply, kind = BnButtonKind.Primary, expand = true, icon = Lucide.Check, height = 46.dp, radius = 999.dp)
                        }
                    }
                }
            } else {
                val width = min(400, max(0, screenWidth - 32)).dp
                com.badnotes.ink.ui.components.BnFrostedCard(Modifier.padding(16.dp).width(width).fillMaxHeight().modalPop(progress).then(block), padding = PaddingValues(0.dp)) {
                    Row(Modifier.padding(start = 20.dp, top = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        com.badnotes.ink.ui.components.BnIconBadge(Lucide.Palette, size = 32.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Change cover", Modifier.weight(1f), style = titleStyle)
                        RoundClose(cancel)
                    }
                    Box(
                        Modifier.padding(start = 20.dp, top = 12.dp, end = 20.dp).fillMaxWidth().height(240.dp)
                            .background(c.previewBg, RoundedCornerShape(BnRadius.popover)),
                        contentAlignment = Alignment.Center,
                    ) { Preview(140.dp) }
                    NameToggle(Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp))
                    Grid(Modifier.weight(1f).fillMaxWidth(), 20.dp)
                    BnButton("No cover (show first page)", none, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp), expand = true, icon = Lucide.FileText, height = 44.dp, radius = 999.dp)
                    Row(Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BnButton("Cancel", cancel, Modifier.weight(1f), expand = true, height = 46.dp, radius = 999.dp)
                        BnButton("Apply", if (chosen == null) null else apply, Modifier.weight(1f), kind = BnButtonKind.Primary, expand = true, icon = Lucide.Check, height = 46.dp, radius = 999.dp)
                    }
                }
            }
        }
    }
}

/**
 * The cover library with the old call: [onApply] gets the chosen cover's id ("" for no cover). Pass
 * [onApplyName] to also get whether the name goes on it.
 */
@Composable
fun CoverPicker(
    title: String,
    current: String,
    onApply: (String) -> Unit,
    onDismiss: () -> Unit,
    showName: Boolean? = null,
    onApplyName: ((String, Boolean) -> Unit)? = null,
) {
    CoverLibrary(
        current = remember(current) { Covers.of(current) },
        title = title,
        onDismiss = onDismiss,
        onChoose = { d, n -> if (onApplyName != null) onApplyName(d?.id ?: "", n) else onApply(d?.id ?: "") },
        showName = showName,
    )
}
