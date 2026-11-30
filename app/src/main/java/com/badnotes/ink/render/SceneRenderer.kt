package com.badnotes.ink.render

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import kotlin.math.max
import kotlin.math.min

/** Things drawn above the page content (selection box, dragged strokes, eraser ring). */
data class Overlay(
    val selectionPage: Int = -1,
    val selectionBounds: Bounds? = null,
    val floating: List<InkItem> = emptyList(),
    val floatDx: Float = 0f,
    val floatDy: Float = 0f,
    val eraserX: Float = -1f,
    val eraserY: Float = -1f,
    val eraserRadiusPx: Float = 0f,
)

/**
 * Draws the regular (multi-buffered) scene on the renderer thread:
 * desk → page shadow → cached tiles (or scaled tiles from another zoom level, or vector
 * fallback) → overlays. Missing/dirty tiles are queued for the background workers.
 */
class SceneRenderer(
    private val doc: NoteDocument,
    val tiles: TileCache,
    private val quality: QualityGovernor,
) {
    @Volatile var overlay = Overlay()

    /** While a pinch is running, tiles are locked to this level and simply scaled. */
    @Volatile var lockedLevel: Int? = null

    private val desk = 0xFFE9E7E2.toInt()
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x22000000 }
    private val tilePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val tilePaintFast = Paint()
    private val whitePaint = Paint().apply { color = 0xFFFFFFFF.toInt() }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0xFF5B6CFF.toInt()
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(10f, 6f), 0f)
    }
    private val selectionFill = Paint().apply { color = 0x145B6CFF }
    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = 0x99000000.toInt()
    }
    private val pageMatrix = Matrix()
    private val tmpMatrix = Matrix()
    private val dst = RectF()
    private val src = android.graphics.Rect()

    fun draw(canvas: Canvas, view: ViewState) {
        val start = SystemClock.elapsedRealtimeNanos()
        val q = quality.level
        canvas.drawColor(desk)

        val vis = view.visibleDoc()
        val locked = lockedLevel
        val idealLevel = TileCache.levelFor(view.scale)
        val level = (locked ?: idealLevel) - (if (locked != null) q.gestureTileBias else 0)
        val paint = if (q.filterBitmaps) tilePaint else tilePaintFast

        for (page in doc.pages) {
            val left = doc.pageLeft(page)
            if (page.top > vis[3] || page.top + page.height < vis[1]) continue
            if (left > vis[2] || left + page.width < vis[0]) continue

            val sl = view.docToScreenX(left)
            val st = view.docToScreenY(page.top)
            val sr = view.docToScreenX(left + page.width)
            val sb = view.docToScreenY(page.top + page.height)
            if (q.shadows) canvas.drawRect(sl + 2f, st + 3f, sr + 2f, sb + 4f, shadow)

            canvas.save()
            canvas.clipRect(sl, st, sr, sb)
            view.pageToScreen(doc, page, pageMatrix)

            // Visible part of this page in page units.
            val area = Bounds(
                max(0f, vis[0] - left), max(0f, vis[1] - page.top),
                min(page.width, vis[2] - left), min(page.height, vis[3] - page.top),
            )
            drawTiles(canvas, page, area, level, view, paint, request = true)
            // Prefetch one ring around the viewport when idle.
            if (locked == null) prefetch(page, area, level)
            canvas.restore()
        }
        drawOverlay(canvas, view)
        quality.reportRenderFrame(SystemClock.elapsedRealtimeNanos() - start)
    }

    private fun drawTiles(canvas: Canvas, page: Page, area: Bounds, level: Int, view: ViewState, paint: Paint, request: Boolean) {
        val r = TileCache.tileRange(level, area)
        val units = TileCache.TILE_PX / TileCache.ppu(level)
        for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
            val key = TileKey(page.index, level, tx, ty)
            val tile = tiles[key]
            val tileArea = Bounds(tx * units, ty * units, (tx + 1) * units, (ty + 1) * units)
            if (tile != null) {
                drawBitmapForArea(canvas, page, tile, tileArea, tileArea, view, paint)
                if (tile.stale && request) tiles.request(key)
            } else {
                if (!drawFromOtherLevels(canvas, page, level, tileArea, view, paint)) {
                    // Mid-gesture: never block the frame on vector drawing; show paper and let the
                    // workers fill the tile in. When idle, draw the vectors so nothing is missing.
                    if (lockedLevel != null) drawPaperOnly(canvas, page, tileArea) else drawVector(canvas, page, tileArea)
                }
                if (request) tiles.request(key)
            }
        }
    }

    /** Uses a coarser (or finer) cached level, scaled — what the user sees mid-zoom. */
    private fun drawFromOtherLevels(canvas: Canvas, page: Page, level: Int, area: Bounds, view: ViewState, paint: Paint): Boolean {
        for (d in intArrayOf(-1, 1, -2, 2, -3, 3)) {
            val l = level + d
            if (l < TileCache.MIN_LEVEL || l > TileCache.MAX_LEVEL) continue
            val r = TileCache.tileRange(l, area)
            val units = TileCache.TILE_PX / TileCache.ppu(l)
            val found = ArrayList<Tile>()
            var complete = true
            loop@ for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
                val t = tiles[TileKey(page.index, l, tx, ty)]
                if (t == null) { complete = false; break@loop }
                found += t
            }
            if (!complete) continue
            for (t in found) {
                val ta = Bounds(t.key.tx * units, t.key.ty * units, (t.key.tx + 1) * units, (t.key.ty + 1) * units)
                drawBitmapForArea(canvas, page, t, ta, area, view, paint)
            }
            return true
        }
        return false
    }

    /** Draws the part of [tile] (covering [tileArea]) that falls inside [target] (page units). */
    private fun drawBitmapForArea(canvas: Canvas, page: Page, tile: Tile, tileArea: Bounds, target: Bounds, view: ViewState, paint: Paint) {
        val l = max(tileArea.left, target.left)
        val t = max(tileArea.top, target.top)
        val r = min(tileArea.right, target.right)
        val b = min(tileArea.bottom, target.bottom)
        if (r <= l || b <= t) return
        val px = TileCache.TILE_PX / tileArea.width
        src.set(
            ((l - tileArea.left) * px).toInt(), ((t - tileArea.top) * px).toInt(),
            ((r - tileArea.left) * px).toInt().coerceAtMost(tile.bitmap.width),
            ((b - tileArea.top) * px).toInt().coerceAtMost(tile.bitmap.height),
        )
        val ox = doc.pageLeft(page)
        // Snap to whole pixels so neighbouring tiles share exact edges (no hairline seams).
        dst.set(
            Math.round(view.docToScreenX(ox + l)).toFloat(), Math.round(view.docToScreenY(page.top + t)).toFloat(),
            Math.round(view.docToScreenX(ox + r)).toFloat(), Math.round(view.docToScreenY(page.top + b)).toFloat(),
        )
        canvas.drawBitmap(tile.bitmap, src, dst, paint)
    }

    /** Last resort while a tile renders: paper + strokes as vectors (PDF pages show white). */
    private fun drawVector(canvas: Canvas, page: Page, area: Bounds) {
        PageRenderer.draw(canvas, page, pageMatrix, area, paperDrawn = false)
    }

    private fun drawPaperOnly(canvas: Canvas, page: Page, area: Bounds) {
        canvas.save()
        canvas.concat(pageMatrix)
        PageRenderer.drawPaper(canvas, page, area)
        canvas.restore()
    }

    private fun prefetch(page: Page, area: Bounds, level: Int) {
        val units = TileCache.TILE_PX / TileCache.ppu(level)
        val ring = area.inset(units).let {
            Bounds(max(0f, it.left), max(0f, it.top), min(page.width, it.right), min(page.height, it.bottom))
        }
        val r = TileCache.tileRange(level, ring)
        for (ty in r[1]..r[3]) for (tx in r[0]..r[2]) {
            val key = TileKey(page.index, level, tx, ty)
            if (tiles[key] == null) tiles.request(key)
        }
    }

    private fun drawOverlay(canvas: Canvas, view: ViewState) {
        val o = overlay
        val page = doc.pages.getOrNull(o.selectionPage)
        if (page != null) {
            view.pageToScreen(doc, page, tmpMatrix)
            if (o.floating.isNotEmpty()) {
                tmpMatrix.preTranslate(o.floatDx, o.floatDy)
                canvas.save()
                canvas.concat(tmpMatrix)
                PageRenderer.drawItems(canvas, o.floating, tmpMatrix, null, null)
                canvas.restore()
            }
            o.selectionBounds?.let { b ->
                val ox = doc.pageLeft(page)
                dst.set(
                    view.docToScreenX(ox + b.left + o.floatDx) - 8f, view.docToScreenY(page.top + b.top + o.floatDy) - 8f,
                    view.docToScreenX(ox + b.right + o.floatDx) + 8f, view.docToScreenY(page.top + b.bottom + o.floatDy) + 8f,
                )
                canvas.drawRect(dst, selectionFill)
                canvas.drawRect(dst, selectionPaint)
            }
        }
        if (o.eraserRadiusPx > 0f) canvas.drawCircle(o.eraserX, o.eraserY, o.eraserRadiusPx, eraserPaint)
    }
}
