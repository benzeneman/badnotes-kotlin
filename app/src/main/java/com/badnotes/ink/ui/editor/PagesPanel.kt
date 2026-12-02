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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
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
 * The Pages panel (BadNotes): every page as a picture to jump to, with its own menu (hold);
 * the bookmarked pages ("Favorites"); and the page trash, to put pages back.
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
) {
    val editor = session.editor
    val version by editor.pagesVersion.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    // Pictures follow edits made while the panel is open.
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1500); tick++ } }
    var forever by remember { mutableStateOf<TrashedPage?>(null) }

    Surface(modifier.width(236.dp).fillMaxHeight(), color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp) {
        Column {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Pages", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Close pages") }
            }
            TabRow(selectedTabIndex = tab) {
                Tab(tab == 0, onClick = { tab = 0 }, text = { Text("Pages") })
                Tab(tab == 1, onClick = { tab = 1 }, text = { Text("Saved") })
                Tab(tab == 2, onClick = { tab = 2 }, text = { Text("Trash") })
            }
            // Read again whenever the page list changes (version) or pages change (tick).
            val pages = remember(version, tick) { session.doc.pages.toList() }
            val trash = remember(version, tick) { session.doc.trash.asReversed() }
            when (tab) {
                0 -> LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(pages, key = { it.uid }) { page ->
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            PageCell(
                                page, previews, page.index == current, tick,
                                onClick = { onGo(page.index) }, onLongClick = { menu = true },
                            )
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text(if (page.favorite) "Remove bookmark" else "Bookmark") }, onClick = {
                                    menu = false; editor.setFavorite(page, !page.favorite)
                                })
                                DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; editor.duplicatePage(page) })
                                DropdownMenuItem(text = { Text("Rotate") }, onClick = { menu = false; editor.rotatePage(page, true) })
                                DropdownMenuItem(text = { Text("Add page after") }, onClick = { menu = false; onAddAfter(page.index) })
                                if (page.index > 0) DropdownMenuItem(text = { Text("Move up") }, onClick = {
                                    menu = false; editor.movePage(page, page.index - 1)
                                })
                                if (page.index < pages.size - 1) DropdownMenuItem(text = { Text("Move down") }, onClick = {
                                    menu = false; editor.movePage(page, page.index + 1)
                                })
                                DropdownMenuItem(text = { Text("Move to trash", color = Color(0xFFD93025)) }, onClick = {
                                    menu = false; editor.trashPage(page)
                                })
                            }
                        }
                    }
                    item(key = "add") {
                        Box(
                            Modifier.aspectRatio(0.707f).clip(RoundedCornerShape(6.dp))
                                .border(1.dp, Color(0x33000000), RoundedCornerShape(6.dp))
                                .combinedClickable(onClick = { onAddAfter(pages.size - 1) }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Outlined.Add, null)
                                Text("Add page", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
                1 -> {
                    val saved = pages.filter { it.favorite }
                    if (saved.isEmpty()) Empty("Hold a page and choose Bookmark to see it here")
                    else LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(saved, key = { it.uid }) { page ->
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                PageCell(page, previews, page.index == current, tick, onClick = { onGo(page.index) }, onLongClick = { menu = true })
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("Remove bookmark") }, onClick = { menu = false; editor.setFavorite(page, false) })
                                }
                            }
                        }
                    }
                }
                else -> {
                    if (trash.isEmpty()) Empty("Pages you remove wait here")
                    else LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(trash, key = { it.page.uid }) { t ->
                            Column {
                                PageCell(t.page, previews, false, tick, label = "was p ${t.from + 1}", onClick = {}, onLongClick = {})
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    TextButton(onClick = { editor.restorePage(t) }) {
                                        Icon(Icons.Outlined.Restore, null, Modifier.size(16.dp))
                                        Text(" Put back", style = MaterialTheme.typography.labelMedium)
                                    }
                                    IconButton(onClick = { forever = t }) { Icon(Icons.Outlined.DeleteForever, "Delete for good", tint = Color(0xFFD93025)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    forever?.let { t ->
        AlertDialog(
            onDismissRequest = { forever = null },
            title = { Text("Delete this page for good?") },
            text = { Text("This can't be undone once the note is closed.") },
            confirmButton = { TextButton(onClick = { forever = null; editor.deleteForever(t) }) { Text("Delete", color = Color(0xFFD93025)) } },
            dismissButton = { TextButton(onClick = { forever = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageCell(
    page: Page, previews: PagePreviews, selected: Boolean, tick: Int,
    label: String = "${page.index + 1}",
    onClick: () -> Unit, onLongClick: () -> Unit,
) {
    val version = page.version
    val img by produceState(previews.cached(page), page.uid, version, tick) {
        value = previews.get(page) ?: value
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(page.width / page.height)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White)
                .border(if (selected) 2.dp else 1.dp, if (selected) Accent else Color(0x33000000), RoundedCornerShape(4.dp))
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            if (page.favorite) Icon(
                Icons.Filled.Bookmark, "Bookmarked", tint = Color(0xFFE53935),
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 4.dp).size(18.dp),
            )
        }
        Spacer(Modifier.size(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = if (selected) Accent else Color.Gray)
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Color.Gray, textAlign = TextAlign.Center)
    }
}
