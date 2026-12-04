package com.badnotes.ink.ui.editor

import android.app.Application
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.offset
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.badnotes.ink.data.LockMath
import com.badnotes.ink.data.NoteInfo
import com.badnotes.ink.data.NoteLocks
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.home.CoverArt
import com.badnotes.ink.ui.home.Covers
import com.badnotes.ink.ui.home.LockGate
import com.badnotes.ink.ui.home.LockScreen
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * BadNotes' open note tabs (`NoteTabs`): every note opened stays a tab until its ✕. Kept in
 * memory and in prefs, so the tabs come back with the app.
 */
object NoteTabs {
    val ids = mutableStateListOf<String>()
    /** Title, cover and folder of each tab's note, read from its meta. */
    val info = mutableStateMapOf<String, NoteInfo>()
    private var loaded = false

    private fun prefs(c: Context) = c.getSharedPreferences("note_tabs", Context.MODE_PRIVATE)

    private fun load(c: Context) {
        if (loaded) return
        loaded = true
        prefs(c).getString("ids", "").orEmpty().split(',').filter { it.isNotEmpty() && it !in ids }.let(ids::addAll)
    }

    private fun save(c: Context) = prefs(c).edit().putString("ids", ids.joinToString(",")).apply()

    fun open(c: Context, id: String) {
        load(c)
        if (id !in ids) { ids.add(id); save(c) }
    }

    /** Closes [id]'s tab; returns the tab to show if [id] was [active], or null for home. */
    fun close(c: Context, id: String, active: String): String? {
        val i = ids.indexOf(id)
        if (i < 0) return active
        ids.removeAt(i)
        save(c)
        if (id != active) return active
        return ids.getOrNull(i.coerceAtMost(ids.lastIndex))
    }

    fun move(c: Context, from: Int, to: Int) {
        if (from !in ids.indices || to !in ids.indices) return
        ids.add(to, ids.removeAt(from))
        save(c)
    }

    /** Re-reads the tabs' metas; tabs of deleted (or hidden quick) notes go. */
    suspend fun refresh(c: Context, active: String) {
        // ponytail: reads every note's meta; read only the tabs' if desks get very large.
        val all = NoteRepository(c).list().associateBy { it.id }
        ids.filter { it in all }.forEach { info[it] = all.getValue(it) }
        if (ids.removeAll { it != active && it !in all }) save(c)
    }
}

/**
 * A tab dragged down out of the strip to open beside this note (BadNotes' Split View): the tab,
 * where the finger is (window px) and the side it would open on (-1 left, 1 right, 0 none).
 */
object TabSplit {
    var id by mutableStateOf<String?>(null)
    var title by mutableStateOf("")
    var cover by mutableStateOf("")
    val pos = androidx.compose.runtime.mutableStateOf(Offset.Zero)
    var side by mutableStateOf(0)
    /** Set while a single note is open (null in Split View: there is no room for a third). */
    var onDrop: ((id: String, left: Boolean) -> Unit)? = null

    fun end(drop: Boolean) {
        val i = id
        val sd = side
        id = null; side = 0
        if (drop && i != null && sd != 0) onDrop?.invoke(i, sd < 0)
    }
}

/**
 * Over the editor while a tab is dragged out: the half it would open in lights up (a rounded
 * drop zone that fades and grows in), and the tab follows the finger as a small card.
 */
@Composable
private fun TabSplitOverlay() {
    val dragged = TabSplit.id
    val c = BnTheme.colors
    val side = TabSplit.side
    val leftA by androidx.compose.animation.core.animateFloatAsState(
        if (dragged != null && side < 0) 1f else 0f, androidx.compose.animation.core.tween(150), label = "zoneL",
    )
    val rightA by androidx.compose.animation.core.animateFloatAsState(
        if (dragged != null && side > 0) 1f else 0f, androidx.compose.animation.core.tween(150), label = "zoneR",
    )
    val shown by androidx.compose.animation.core.animateFloatAsState(
        if (dragged != null) 1f else 0f, androidx.compose.animation.core.tween(if (dragged != null) 120 else 90), label = "ghost",
    )
    if (dragged == null && leftA == 0f && rightA == 0f && shown == 0f) return
    val holder = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { holder[0] = it }.drawBehind {
            val m = 12.dp.toPx()
            val top = 96.dp.toPx()
            val r = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx())
            fun zone(l: Float, a: Float) {
                if (a <= 0f) return
                // grows from 96 % to full as it fades in
                val s = 0.96f + 0.04f * a
                val w = size.width / 2f - 1.5f * m
                val h = size.height - top - m
                val cx = l + w / 2f
                val cy = top + h / 2f
                val tl = Offset(cx - w * s / 2f, cy - h * s / 2f)
                val sz = androidx.compose.ui.geometry.Size(w * s, h * s)
                drawRoundRect(c.accent.copy(alpha = 0.10f * a), tl, sz, r)
                drawRoundRect(c.accent.copy(alpha = 0.55f * a), tl, sz, r, style = Stroke(2.dp.toPx()))
            }
            // the other half dims a little, the note that stays
            if (leftA > 0f) drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.06f * leftA), Offset(size.width / 2f, 0f))
            if (rightA > 0f) drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.06f * rightA), size = androidx.compose.ui.geometry.Size(size.width / 2f, size.height))
            zone(m, leftA)
            zone(size.width / 2f + m / 2f, rightA)
        },
    ) {
        Row(
            Modifier
                .offset {
                    val o = holder[0]?.windowToLocal(Offset.Zero) ?: Offset.Zero
                    val p = TabSplit.pos.value + o
                    androidx.compose.ui.unit.IntOffset((p.x - 100.dp.toPx()).toInt(), (p.y - 22.dp.toPx()).toInt())
                }
                .graphicsLayer {
                    alpha = shown
                    val s = (0.9f + 0.1f * shown) * (if (TabSplit.side != 0) 0.94f else 1f)
                    scaleX = s; scaleY = s
                    shadowElevation = 10.dp.toPx()
                    shape = RoundedCornerShape(12.dp)
                    clip = true
                }
                .width(200.dp).height(44.dp).background(c.surface).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TabMark(TabSplit.cover, TabSplit.title)
            Spacer(Modifier.width(8.dp))
            Text(
                TabSplit.title.ifBlank { "Untitled" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

/**
 * Shows [noteId] in the editor. A note switched to (a tab, a copy) is loaded in the background
 * while the one before stays on screen, then swapped in already drawn: no spinner, no flash.
 * A locked note asks for its password first.
 */
@Composable
fun TabbedEditor(
    noteId: String,
    reopen: Int,
    onBack: () -> Unit,
    onSplitView: () -> Unit,
    onOpenNote: (String) -> Unit,
    onReopen: () -> Unit,
    onSplitWith: ((id: String, left: Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val dropNow = androidx.compose.runtime.rememberUpdatedState(onSplitWith)
    androidx.compose.runtime.DisposableEffect(Unit) {
        TabSplit.onDrop = { id, left -> dropNow.value?.invoke(id, left) }
        onDispose { TabSplit.onDrop = null; TabSplit.id = null }
    }
    Box(Modifier.fillMaxSize()) {
        TabbedEditorBody(noteId, reopen, onBack, onSplitView, onOpenNote, onReopen)
        TabSplitOverlay()
    }
}

@Composable
private fun TabbedEditorBody(
    noteId: String,
    reopen: Int,
    onBack: () -> Unit,
    onSplitView: () -> Unit,
    onOpenNote: (String) -> Unit,
    onReopen: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    var shown by remember { mutableStateOf(noteId) }
    var handoff by remember { mutableStateOf<Pair<String, ViewModelStoreOwner>?>(null) }
    // the note whose password was just given (a flag kept per note, so a switch can't inherit it)
    var unlockedFor by remember { mutableStateOf<String?>(null) }
    val unlocked = unlockedFor == noteId
    val gateKeys = remember(noteId) {
        if (noteId == shown) null
        else NoteTabs.info[noteId]?.let { n -> NoteLocks.toOpenNote(n.id, n.folder)?.let { LockMath.noteChain(n.id, n.folder) } }
    }
    remember(noteId) { NoteTabs.open(context, noteId); noteId }
    LaunchedEffect(noteId, unlocked) {
        if (noteId == shown || (gateKeys != null && !unlocked)) return@LaunchedEffect
        val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        try {
            val vm = ViewModelProvider(owner, EditorViewModel.Factory(app, noteId))[noteId, EditorViewModel::class.java]
            // ponytail: 2 s cap, then the spinner shows as before.
            withTimeoutOrNull(2000) { vm.ui.first { it !is EditorUi.Loading } }
        } catch (e: CancellationException) {
            owner.viewModelStore.clear()
            throw e
        }
        handoff = noteId to owner
        shown = noteId
    }
    androidx.compose.runtime.key(shown, reopen) {
        val owner = handoff?.takeIf { it.first == shown }?.second
        EditorScreen(
            noteId = shown, onBack = onBack, onSplitView = onSplitView,
            onOpenNote = onOpenNote, onReopen = onReopen, owner = owner,
        )
        if (owner != null) androidx.compose.runtime.SideEffect { handoff = null }
        // restored on start, or relocked after a minute away
        com.badnotes.ink.ui.home.NoteLockCover(shown, onClose = onBack)
    }
    if (gateKeys != null && !unlocked) {
        val n = NoteTabs.info[noteId]
        LockScreen(
            LockGate(gateKeys, n?.title.orEmpty(), n?.cover.orEmpty()) {},
            onDone = { unlockedFor = noteId },
            onClose = { onOpenNote(shown) },
        )
    }
}

private val TabMin = 120.dp
private val TabMax = 230.dp
private val PlusSize = 34.dp
private val Feet = 10.dp

/**
 * BadNotes' `NoteTabsBar`: equal tabs (120–230 dp, scrolling past that), the active one joined to
 * the controls row below; ✕ closes a tab (the active one hands over to its neighbour), "+" goes
 * home to open another, a long press drags a tab to a new place.
 */
@Composable
fun NoteTabsStrip(
    active: String,
    activeTitle: String,
    onSwitch: (String) -> Unit,
    onHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    remember(active) { NoteTabs.open(context, active); active }
    LaunchedEffect(Unit) {
        snapshotFlow { NoteTabs.ids.toList() }.collect { NoteTabs.refresh(context, active) }
    }
    val ids = NoteTabs.ids.ifEmpty { listOf(active) }
    BoxWithConstraints(modifier) {
        val room = maxWidth
        val tabW = ((room - PlusSize - Feet * 2) / ids.size.coerceAtLeast(1)).coerceIn(TabMin, TabMax)
        val tabPx = with(LocalDensity.current) { tabW.toPx() }
        val list = rememberLazyListState()
        LaunchedEffect(active) {
            val i = ids.indexOf(active)
            if (i >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == i && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }) {
                list.animateScrollToItem(i)
            }
        }
        var dragId by remember { mutableStateOf<String?>(null) }
        val dragDx = remember { mutableFloatStateOf(0f) }
        val tabCoords = remember { HashMap<String, androidx.compose.ui.layout.LayoutCoordinates>() }
        val hostView = androidx.compose.ui.platform.LocalView.current
        val splitPull = with(LocalDensity.current) { 36.dp.toPx() }
        val splitTop = with(LocalDensity.current) { 110.dp.toPx() }
        Row(verticalAlignment = Alignment.Bottom) {
            LazyRow(
                Modifier.weight(1f, fill = false),
                state = list,
                contentPadding = PaddingValues(horizontal = Feet),
                verticalAlignment = Alignment.Bottom,
            ) {
                itemsIndexed(ids, key = { _, id -> id }) { i, id ->
                    val dragging = dragId == id
                    val isActive = id == active
                    val title = if (isActive) activeTitle else NoteTabs.info[id]?.title.orEmpty()
                    NoteTabItem(
                        title = title,
                        cover = NoteTabs.info[id]?.cover.orEmpty(),
                        active = isActive,
                        divider = !isActive && ids.getOrNull(i + 1) != active,
                        width = tabW,
                        onClick = { if (!isActive) onSwitch(id) },
                        onClose = {
                            val next = NoteTabs.close(context, id, active)
                            when {
                                next == null -> onHome()
                                next != active -> onSwitch(next)
                            }
                        },
                        modifier = (if (dragging) Modifier.zIndex(1f) else Modifier.animateItem())
                            .graphicsLayer {
                                if (dragId == id) {
                                    translationX = dragDx.floatValue
                                    shadowElevation = 6.dp.toPx()
                                }
                                // lifted out as the card: the tab waits faded in its place
                                alpha = if (TabSplit.id == id) 0.35f else 1f
                            }
                            .onGloballyPositioned { tabCoords[id] = it }
                            .pointerInput(id, isActive) {
                                var dy = 0f
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { dragId = id; dragDx.floatValue = 0f; dy = 0f },
                                    onDrag = { change, d ->
                                        change.consume()
                                        dy += d.y
                                        // pulled down out of the strip: open it beside this note
                                        val canSplit = !isActive && TabSplit.onDrop != null
                                        if (canSplit && (TabSplit.id == id || dy > splitPull)) {
                                            val win = tabCoords[id]?.localToWindow(change.position) ?: return@detectDragGesturesAfterLongPress
                                            if (TabSplit.id != id) {
                                                TabSplit.title = NoteTabs.info[id]?.title.orEmpty()
                                                TabSplit.cover = NoteTabs.info[id]?.cover.orEmpty()
                                                TabSplit.id = id
                                            }
                                            TabSplit.pos.value = win
                                            TabSplit.side = when {
                                                win.y < splitTop -> 0
                                                win.x < hostView.rootView.width / 2f -> -1
                                                else -> 1
                                            }
                                            return@detectDragGesturesAfterLongPress
                                        }
                                        dragDx.floatValue += d.x
                                        val at = NoteTabs.ids.indexOf(id)
                                        if (dragDx.floatValue > tabPx / 2 && at < NoteTabs.ids.lastIndex) {
                                            NoteTabs.move(context, at, at + 1); dragDx.floatValue -= tabPx
                                        } else if (dragDx.floatValue < -tabPx / 2 && at > 0) {
                                            NoteTabs.move(context, at, at - 1); dragDx.floatValue += tabPx
                                        }
                                    },
                                    onDragEnd = { dragId = null; dragDx.floatValue = 0f; if (TabSplit.id == id) TabSplit.end(drop = true) },
                                    onDragCancel = { dragId = null; dragDx.floatValue = 0f; if (TabSplit.id == id) TabSplit.end(drop = false) },
                                )
                            },
                    )
                }
            }
            Box(Modifier.height(38.dp), contentAlignment = Alignment.Center) {
                BnIconButton(Lucide.Plus, "Open another note", onHome, size = PlusSize, iconSize = 18.dp, radius = 10.dp)
            }
        }
    }
}

/** One tab (BadNotes `_Tab` + `_TabPainter`). */
@Composable
private fun NoteTabItem(
    title: String,
    cover: String,
    active: Boolean,
    divider: Boolean,
    width: Dp,
    onClick: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = BnTheme.colors
    Row(
        modifier.height(38.dp).width(width)
            .drawBehind {
                val r = Feet.toPx()
                val w = size.width
                val hh = size.height
                if (active) {
                    val outline = Path().apply {
                        moveTo(-r, hh)
                        quadraticTo(0f, hh, 0f, hh - r)
                        lineTo(0f, r)
                        quadraticTo(0f, 0f, r, 0f)
                        lineTo(w - r, 0f)
                        quadraticTo(w, 0f, w, r)
                        lineTo(w, hh - r)
                        quadraticTo(w, hh, w + r, hh)
                    }
                    val fill = Path().apply { addPath(outline); lineTo(-r, hh); close() }
                    drawPath(fill, c.surface)
                    drawPath(outline, c.hairline, style = Stroke(1.dp.toPx()))
                } else if (divider) {
                    val x = w - 0.5f
                    drawLine(c.hairline, Offset(x, hh / 2 - 8.dp.toPx()), Offset(x, hh / 2 + 8.dp.toPx()), 1.dp.toPx())
                }
            }
            .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
            .clickable(onClickLabel = title.ifBlank { "Untitled" }, onClick = onClick)
            .padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabMark(cover, title)
        Spacer(Modifier.width(8.dp))
        Text(
            title.ifBlank { "Untitled" }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = BnType.body.copy(
                color = if (active) c.text else c.text2,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            ),
        )
        Spacer(Modifier.width(4.dp))
        BnIconButton(
            Lucide.X, "Close tab", onClose, size = 24.dp, iconSize = 13.dp, radius = 12.dp,
            tint = if (active) c.text2 else c.muted,
        )
    }
}

/** BadNotes `NoteMark`: the note's cover, small, or a plain sheet. */
@Composable
private fun TabMark(cover: String, title: String) {
    val c = BnTheme.colors
    val shape = RoundedCornerShape(3.dp)
    val design = remember(cover) { Covers.of(cover) }
    Box(Modifier.size(12.dp, 15.6.dp).clip(shape).background(c.surface).border(1.dp, c.hairline, shape)) {
        if (design != null) CoverArt(design, title, Modifier.fillMaxSize(), showTitle = false)
    }
}
