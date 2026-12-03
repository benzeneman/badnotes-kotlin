package com.badnotes.ink.ui.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Restore
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import com.badnotes.ink.ui.components.BnM3DropdownMenu as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkRemove
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.badnotes.ink.ui.components.BnAppleMenu
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnMenuDivider
import com.badnotes.ink.ui.components.BnMenuItem
import com.badnotes.ink.ui.components.BnSegment
import com.badnotes.ink.ui.components.BnSegmented
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.TrashedPage
import com.badnotes.ink.render.PageRenderer
import com.badnotes.ink.ui.theme.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Small pictures of pages for the Pages panel, made off the main thread (at most two at a time)
 * and kept by page and version, so an unchanged page is never drawn twice.
 */
class PagePreviews(private val session: EditorSession) {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val worker = Dispatchers.Default.limitedParallelism(2)

    private fun key(page: Page) = "${page.uid}:${page.version}"

    fun cached(page: Page): ImageBitmap? = cache.get(key(page))

    suspend fun get(page: Page): ImageBitmap? {
        cached(page)?.let { return it }
        return withContext(worker) {
            val k = key(page)
            cache.get(k) ?: runCatching { draw(page) }.getOrNull()?.also { cache.put(k, it) }
        }
    }

    private fun draw(page: Page): ImageBitmap {
        val scale = PX / maxOf(page.width, page.height)
        val bmp = Bitmap.createBitmap(
            (page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        val m = Matrix().apply { setScale(scale, scale) }
        var paperDrawn = false
        val pdf = session.pdf
        if (page.pdfPageIndex >= 0 && pdf != null) {
            bmp.eraseColor(0xFFFFFFFF.toInt())
            pdf.render(page, bmp, m)
            paperDrawn = true
        }
        PageRenderer.draw(Canvas(bmp), page, m, page.pageBounds, paperDrawn, ignorePlayback = true)
        return bmp.asImageBitmap()
    }

    private companion object {
        const val PX = 260f
    }
}

/**
 * The Pages panel (BadNotes `PagesPanel`, a 300 wide sidebar beside the note): the title with the
 * page count, Select and a menu; Pages, Marked and Audio; every page as a picture with its
 * number (hold for its menu); Add page under the last one. Select picks pages for Copy, Rotate,
 * Export or the trash. This app's page trash is under the ⋯ menu.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PagesPanel(
    session: EditorSession,
    previews: PagePreviews,
    current: Int,
    onGo: (Int) -> Unit,
    onAddAfter: (Int) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onExport: (List<Page>) -> Unit = {},
    recordings: List<com.badnotes.ink.audio.Recording> = emptyList(),
    onPlay: (Int) -> Unit = {},
    /** Opened from Recordings: start on the Audio tab. */
    showAudio: Boolean = false,
    /** The note's recordings with playback and Record (the Audio tab). */
    audio: (@Composable () -> Unit)? = null,
) {
    val editor = session.editor
    val c = BnTheme.colors
    val version by editor.pagesVersion.collectAsState()
    // Pages, Marked, Audio; 3 is this app's page trash
    var tab by remember { mutableIntStateOf(if (showAudio) 2 else 0) }
    LaunchedEffect(showAudio) { if (showAudio) tab = 2 }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { androidx.compose.runtime.mutableStateListOf<Int>() }
    // Pictures follow edits made while the panel is open.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    var forever by remember { mutableStateOf<TrashedPage?>(null) }
    var menuAt by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var moreAt by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var trashAt by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var menuPage by remember { mutableStateOf<Page?>(null) }
    var trashMenu by remember { mutableStateOf(false) }

    val pages = remember(version, tick) { session.doc.pages.toList() }
    val trash = remember(version, tick) { session.doc.trash.asReversed() }
    selected.removeAll { it >= pages.size }
    fun picked() = selected.sortedDescending().mapNotNull { pages.getOrNull(it) }
    fun finish() { selecting = false; selected.clear() }
    fun onSelected(action: (List<Page>) -> Unit) { val ps = picked(); if (ps.isNotEmpty()) action(ps); finish() }
    val shown = if (tab == 1) pages.filter { it.favorite } else pages

    Row(modifier.fillMaxHeight()) {
        Column(Modifier.width(300.dp).fillMaxHeight().background(c.surface)) {
            // ---- header
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, top = 16.dp, end = 10.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (selecting) {
                    BnButton("All", { selected.clear(); selected.addAll(shown.map { it.index }) }, kind = BnButtonKind.Quiet, height = 34.dp)
                    Text("${selected.size} selected", Modifier.weight(1f), style = BnType.title.copy(color = c.text), textAlign = TextAlign.Center)
                    BnButton("Done", { finish() }, kind = BnButtonKind.Quiet, height = 34.dp)
                } else {
                    Column(Modifier.weight(1f)) {
                        Text("Pages", style = BnType.title.copy(color = c.text))
                        Spacer(Modifier.size(2.dp))
                        val n = pages.size
                        Text("$n ${if (n == 1) "page" else "pages"} · on page ${current + 1}", style = BnType.caption.copy(color = c.muted))
                    }
                    if (tab < 2) BnButton("Select", { selecting = true }, kind = BnButtonKind.Quiet, height = 32.dp)
                    Box(Modifier.onGloballyPositioned { moreAt = it.boundsInWindow() }) {
                        BnIconButton(Icons.Outlined.MoreHoriz, "Page options", { menuPage = null; menuAt = moreAt }, size = 32.dp, iconSize = 18.dp)
                    }
                }
            }
            // ---- Pages / Marked / Audio / Trash
            if (!selecting) {
                val segments = buildList {
                    add(BnSegment(0, "Pages")); add(BnSegment(1, "Marked"))
                    add(BnSegment(2, "Audio")); add(BnSegment(3, "Trash"))
                }
                BnSegmented(segments, tab, { tab = it }, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp), height = 34.dp)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    tab == 2 && !selecting -> audio?.invoke() ?: AudioList(recordings, onPlay)
                    tab == 3 -> TrashGrid(trash, previews, tick, onRestore = { editor.restorePage(it) }, onForever = { forever = it })
                    shown.isEmpty() -> Empty("Hold a page and choose Bookmark to see it here")
                    // two columns of small pages (BadNotes' sidebar)
                    else -> LazyVerticalGrid(
                        GridCells.Fixed(2), Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, top = 4.dp, end = 18.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(shown, key = { it.uid }) { page ->
                            var rect by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
                            PageCell(
                                page, previews, ringed = if (selecting) page.index in selected else page.index == current, tick,
                                current = !selecting && page.index == current, selecting = selecting, picked = page.index in selected,
                                modifier = Modifier.onGloballyPositioned { rect = it.boundsInWindow() },
                                onClick = {
                                    if (selecting) { if (!selected.remove(page.index)) selected.add(page.index) } else onGo(page.index)
                                },
                                // the menu opens beside the page, by its middle (not off its top edge)
                                onLongClick = {
                                    if (!selecting) {
                                        menuPage = page
                                        menuAt = androidx.compose.ui.geometry.Rect(rect.right - 8f, rect.center.y, rect.right - 7f, rect.center.y + 1f)
                                    }
                                },
                            )
                        }
                        if (!selecting && tab == 0) item(key = "add", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            Row(
                                Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(10.dp)).background(c.accentTint)
                                    .combinedClickable(onClick = { onAddAfter(pages.size - 1) }),
                                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp), tint = c.accentStrong)
                                Spacer(Modifier.width(6.dp))
                                Text("Add page", style = BnType.body.copy(color = c.accentStrong, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
                            }
                        }
                    }
                }
            }
            // ---- what to do with the picked pages
            if (selecting) {
                val on = selected.isNotEmpty()
                Row(Modifier.fillMaxWidth().background(c.surface)) {
                    PickAction(Icons.Outlined.ContentCopy, "Copy", on, Modifier.weight(1f)) { onSelected { ps -> ps.forEach { editor.duplicatePage(it) } } }
                    PickAction(Icons.AutoMirrored.Outlined.RotateRight, "Rotate", on, Modifier.weight(1f)) { onSelected { ps -> ps.forEach { editor.rotatePage(it, true) } } }
                    PickAction(Icons.Outlined.IosShare, "Export", on, Modifier.weight(1f)) { onSelected { ps -> onExport(ps.reversed()) } }
                    PickAction(Icons.Outlined.MoreHoriz, "More", on, Modifier.weight(1f).onGloballyPositioned { trashAt = it.boundsInWindow() }) { trashMenu = true }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(c.hairline))
    }

    // the page's menu (hold), or the panel's ⋯
    val mp = menuPage
    BnAppleMenu(
        visible = menuAt != null,
        anchor = menuAt ?: androidx.compose.ui.geometry.Rect.Zero,
        entries = if (mp == null) listOf(
            BnMenuItem(if (tab == 3) "Back to pages" else "Page trash", icon = Icons.Outlined.Restore, onTap = { tab = if (tab == 3) 0 else 3 }),
            BnMenuItem("Recordings", icon = Icons.Outlined.PlayArrow, onTap = { tab = 2 }),
            BnMenuItem("Close", icon = Icons.Outlined.Close, onTap = onClose),
        ) else listOfNotNull(
            BnMenuItem("Duplicate", icon = Icons.Outlined.ContentCopy, onTap = { editor.duplicatePage(mp) }),
            BnMenuItem(
                if (mp.favorite) "Remove bookmark" else "Bookmark",
                icon = if (mp.favorite) Icons.Outlined.BookmarkRemove else Icons.Outlined.BookmarkAdd,
                onTap = { editor.setFavorite(mp, !mp.favorite) },
            ),
            BnMenuItem("Rotate", icon = Icons.AutoMirrored.Outlined.RotateRight, onTap = { editor.rotatePage(mp, true) }),
            BnMenuItem("Export page", icon = Icons.Outlined.IosShare, onTap = { onExport(listOf(mp)) }),
            // this app's own: moving a page
            if (mp.index > 0) BnMenuItem("Move up", icon = Icons.Outlined.ArrowUpward, onTap = { editor.movePage(mp, mp.index - 1) }) else null,
            if (mp.index < pages.size - 1) BnMenuItem("Move down", icon = Icons.Outlined.ArrowDownward, onTap = { editor.movePage(mp, mp.index + 1) }) else null,
            BnMenuDivider,
            BnMenuItem("Delete", icon = Icons.Outlined.DeleteOutline, destructive = true, onTap = { editor.trashPage(mp) }),
        ),
        onDismiss = { menuAt = null; menuPage = null },
    )
    BnAppleMenu(
        visible = trashMenu,
        anchor = trashAt ?: androidx.compose.ui.geometry.Rect.Zero,
        entries = listOf(BnMenuItem("Move to trash", icon = Icons.Outlined.DeleteOutline, destructive = true, onTap = { onSelected { ps -> ps.forEach { editor.trashPage(it) } } })),
        onDismiss = { trashMenu = false },
    )

    forever?.let { t ->
        AlertDialog(
            onDismissRequest = { forever = null },
            title = { Text("Delete this page for good?") },
            text = { Text("This can't be undone once the note is closed.") },
            confirmButton = { TextButton(onClick = { forever = null; editor.deleteForever(t) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { forever = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PickAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean,
    modifier: Modifier, onClick: () -> Unit,
) {
    val c = BnTheme.colors
    val tint = if (enabled) c.accent else c.muted
    Column(
        modifier.combinedClickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = tint)
        Spacer(Modifier.size(2.dp))
        Text(label, style = BnType.caption.copy(color = tint))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AudioList(recordings: List<com.badnotes.ink.audio.Recording>, onPlay: (Int) -> Unit) {
    val c = BnTheme.colors
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp)) {
        items(recordings.size) { i ->
            val r = recordings[i]
            val sec = r.durationMs / 1000
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).combinedClickable(onClick = { onPlay(i) }).padding(vertical = 12.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(20.dp), tint = c.accent)
                Spacer(Modifier.width(10.dp))
                Text("Audio Clip ${i + 1}", Modifier.weight(1f), style = BnType.body.copy(color = c.text))
                Text("%d:%02d".format(sec / 60, sec % 60), style = BnType.caption.copy(color = c.muted))
            }
        }
    }
}

@Composable
private fun TrashGrid(trash: List<TrashedPage>, previews: PagePreviews, tick: Int, onRestore: (TrashedPage) -> Unit, onForever: (TrashedPage) -> Unit) {
    if (trash.isEmpty()) return Empty("Pages you remove wait here")
    LazyVerticalGrid(
        GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, top = 4.dp, end = 18.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(trash, key = { it.page.uid }) { t ->
            Column {
                PageCell(t.page, previews, false, tick, label = "was p ${t.from + 1}", onClick = {}, onLongClick = {})
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { onRestore(t) }) {
                        Icon(Icons.Outlined.Restore, null, Modifier.size(16.dp))
                        Text(" Put back", style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(onClick = { onForever(t) }) { Icon(Icons.Outlined.DeleteForever, "Delete for good", tint = Color(0xFFD93025)) }
                }
            }
        }
    }
}

/** A page's picture (hairline frame, accent ring when current or picked) and its number. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageCell(
    page: Page, previews: PagePreviews, ringed: Boolean, tick: Int,
    label: String = "${page.index + 1}",
    current: Boolean = false, selecting: Boolean = false, picked: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit, onLongClick: () -> Unit,
) {
    val c = BnTheme.colors
    val version = page.version
    val img by produceState(previews.cached(page), page.uid, version, tick) {
        value = previews.get(page) ?: value
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.66f / 0.88f)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.aspectRatio(page.width / page.height)
                    .border(if (ringed) 2.dp else 1.dp, if (ringed) c.accent else c.hairline, RoundedCornerShape(8.dp))
                    .padding(if (ringed) 1.dp else 2.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White),
            ) {
                img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            }
            if (selecting) Icon(
                if (picked) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked, null,
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp), tint = if (picked) c.accent else c.muted,
            ) else if (page.favorite) androidx.compose.foundation.Canvas(Modifier.align(Alignment.TopEnd).padding(end = 12.dp).size(12.dp, 16.dp)) {
                // a ribbon on the page's corner
                drawPath(androidx.compose.ui.graphics.Path().apply {
                    moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height)
                    lineTo(size.width / 2f, size.height * 0.72f); lineTo(0f, size.height); close()
                }, c.accent)
            }
        }
        Spacer(Modifier.size(6.dp))
        Text(
            label, Modifier.height(18.dp),
            style = BnType.caption.copy(
                color = if (current) c.accentStrong else c.muted,
                fontWeight = if (current) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Medium,
            ),
        )
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.Gray, textAlign = TextAlign.Center)
    }
}
