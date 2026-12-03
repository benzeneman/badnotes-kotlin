package com.badnotes.ink.ui.home

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnotes.ink.data.Folders
import com.badnotes.ink.search.HomeSearchIndex
import com.badnotes.ink.search.OpenSearch
import com.badnotes.ink.search.PageHit
import com.badnotes.ink.search.SearchDoc
import com.badnotes.ink.search.TextMatch
import com.badnotes.ink.ui.components.BnChip
import com.badnotes.ink.ui.components.BnMenuRow
import com.badnotes.ink.ui.components.BnModal
import com.badnotes.ink.ui.components.BnPopoverCard
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.delay
import org.json.JSONArray

/** The last searches, newest first (8 at most). */
private object RecentSearches {
    private fun prefs(c: Context) = c.getSharedPreferences("home_search", Context.MODE_PRIVATE)
    fun load(c: Context): List<String> = runCatching {
        val a = JSONArray(prefs(c).getString("recent", "[]"))
        List(a.length()) { a.getString(it) }
    }.getOrDefault(emptyList())
    fun remember(c: Context, query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val list = (listOf(q) + load(c).filter { !it.equals(q, ignoreCase = true) }).take(8)
        prefs(c).edit().putString("recent", JSONArray(list).toString()).apply()
    }
}

private enum class Kind(val label: String) { All("All"), Notebooks("Notebooks"), Folders("Folders"), Inside("Inside notes"), Pins("Quick notes") }

/** Where a note or folder is: its folders, or the desk. */
private fun whereOf(folder: String) = if (folder.isEmpty()) "Desk" else folder.removePrefix("/").replace("/", " › ")

/**
 * BadNotes' search across all notes (design N08): a card from the top with the words, a chip per
 * kind, then folders, notebooks and the pages inside notes where the words are written.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeSearchDialog(onOpen: (String) -> Unit, onFolder: (String) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var searched by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(Kind.All) }
    var recent by remember { mutableStateOf(RecentSearches.load(context)) }
    val docs by produceState<List<SearchDoc>?>(null) { value = HomeSearchIndex.build(context) }
    val folders by Folders.all.collectAsState()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // typing settles for a moment before searching
    LaunchedEffect(query) { delay(150); searched = TextMatch.normalize(query) }

    val q = searched
    val lockBook by com.badnotes.ink.data.NoteLocks.book.collectAsState()
    // locked notes (or notes in locked folders) stay out of search
    val all = docs.orEmpty().filter { d -> com.badnotes.ink.data.LockMath.noteChain(d.id, d.folder).none { it in lockBook } }
    val paths = folders.map { it.path }.toSet()
    val notebooks = if (q.isEmpty()) emptyList() else all.filter { it.title.lowercase().contains(q) }.sortedByDescending { it.updated }
    val foundFolders = if (q.isEmpty()) emptyList() else folders.filter { it.name.lowercase().contains(q) }
    val inside = if (q.isEmpty()) emptyList() else all.mapNotNull { d -> HomeSearchIndex.pagesOf(d, q).takeIf { it.isNotEmpty() }?.let { d to it } }
        .sortedByDescending { it.first.updated }
    val board by QuickBoard.items.collectAsState()
    LaunchedEffect(Unit) { QuickBoard.load(context) }
    var editingPin by remember { mutableStateOf<BoardItem?>(null) }
    val pins = if (q.isEmpty()) emptyList() else board.filter { QuickBoard.matches(it, q) }
    val matches = inside.sumOf { (_, p) -> p.sumOf { it.count } }
    val total = notebooks.size + foundFolders.size + inside.size + pins.size

    fun open(id: String, page: Int? = null) {
        RecentSearches.remember(context, query)
        if (page != null) OpenSearch.set(id, query.trim(), page)
        onDismiss()
        onOpen(id)
    }

    editingPin?.let { e -> QuickNoteDialog(e, isNew = false) { editingPin = null } }
    val wide = LocalConfiguration.current.screenWidthDp >= 760
    // our own scrim and pop-in (fade + 0.96 grow from the top), and the same on the way out
    var open by remember { mutableStateOf(true) }
    val close = { open = false }
    LaunchedEffect(open) { if (!open) { delay(BnMotion.FAST.toLong() + 20); onDismiss() } }
    BnModal(open, close, true, Alignment.TopCenter) { shown ->
        AnimatedVisibility(
            shown,
            enter = fadeIn(BnMotion.normal()) + scaleIn(BnMotion.normal(), BnMotion.POPOVER_START_SCALE, TransformOrigin(0.5f, 0f)),
            exit = fadeOut(BnMotion.fast()) + scaleOut(BnMotion.fast(), BnMotion.POPOVER_START_SCALE, TransformOrigin(0.5f, 0f)),
        ) {
        Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 16.dp), contentAlignment = Alignment.TopCenter) {
            BnPopoverCard(Modifier.widthIn(max = 842.dp).fillMaxWidth(), padding = PaddingValues(0.dp)) {
                Row(Modifier.padding(start = 24.dp, end = 16.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.Search, null, Modifier.size(22.dp), tint = c.text)
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(
                            "Search notes, handwriting, quick notes", maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = BnType.title.copy(color = c.faint, fontSize = 22.sp, fontWeight = FontWeight.Medium),
                        )
                        BasicTextField(
                            query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                            textStyle = BnType.title.copy(color = c.text, fontSize = 24.sp), cursorBrush = SolidColor(c.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { RecentSearches.remember(context, query); recent = RecentSearches.load(context) }),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Cancel", Modifier.clip(RoundedCornerShape(999.dp)).background(c.sunkenSoft).clickable(onClick = close)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.divider))
                if (q.isNotEmpty()) {
                    FlowRow(Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((k, n) in listOf(Kind.All to total, Kind.Notebooks to notebooks.size, Kind.Folders to foundFolders.size, Kind.Inside to inside.size, Kind.Pins to pins.size)) {
                            BnChip("${k.label} · $n", Modifier.alpha(if (n == 0 && kind != k) 0.45f else 1f), selected = kind == k, onTap = { kind = k })
                        }
                    }
                }
                Column(Modifier.heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 24.dp)) {
                    val results = @Composable {
                        Column {
                            when {
                                q.isEmpty() -> Text(
                                    if (docs == null) "Reading your notes…" else "Type to search names, handwriting and text",
                                    Modifier.fillMaxWidth().padding(vertical = 40.dp), textAlign = TextAlign.Center,
                                    style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal),
                                )
                                total == 0 -> Text(
                                    "Nothing found for “${query.trim()}”", Modifier.fillMaxWidth().padding(vertical = 40.dp),
                                    textAlign = TextAlign.Center, style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal),
                                )
                                else -> {
                                    if (foundFolders.isNotEmpty() && (kind == Kind.All || kind == Kind.Folders)) {
                                        Section("Folders")
                                        for (f in foundFolders.take(20)) BnMenuRow(
                                            f.name, { RecentSearches.remember(context, query); onDismiss(); onFolder(f.path) },
                                            leading = { FolderGlyph(f.style, 26.dp) }, trailingText = whereOf(f.parent),
                                        )
                                        Spacer(Modifier.height(18.dp))
                                    }
                                    if (notebooks.isNotEmpty() && (kind == Kind.All || kind == Kind.Notebooks)) {
                                        Section("Notebooks")
                                        for (d in notebooks.take(20)) BnMenuRow(
                                            d.title, { open(d.id) }, icon = Lucide.Notebook,
                                            trailingText = "${whereOf(if (d.folder in paths) d.folder else "")} · ${shortWhen(d.updated)}",
                                        )
                                        Spacer(Modifier.height(18.dp))
                                    }
                                    if (inside.isNotEmpty() && (kind == Kind.All || kind == Kind.Inside)) {
                                        Section("Inside notes · $matches match${if (matches == 1) "" else "es"} in ${inside.size} notebook${if (inside.size == 1) "" else "s"}")
                                        for ((d, found) in inside.take(30)) NotebookHits(d, if (d.folder in paths) d.folder else "", found, q) { page -> open(d.id, page) }
                                        Spacer(Modifier.height(18.dp))
                                    }
                                    if (pins.isNotEmpty() && (kind == Kind.All || kind == Kind.Pins)) {
                                        Section("Quick notes")
                                        for (item in pins) BnMenuRow(
                                            item.text.ifEmpty { item.checklist.firstOrNull()?.text.orEmpty() }.lineSequence().first(),
                                            { RecentSearches.remember(context, query); editingPin = item },
                                            leading = { Box(Modifier.size(36.dp).clip(RoundedCornerShape(6.dp)).background(item.paper)) },
                                            trailingText = "Pinned ${shortWhen(item.created)}",
                                        )
                                    }
                                }
                            }
                        }
                    }
                    val side = @Composable {
                        Column {
                            if (recent.isNotEmpty()) {
                                Section("Recent searches")
                                for (r in recent) BnMenuRow(r, { query = r }, icon = Lucide.Clock)
                                Spacer(Modifier.height(14.dp))
                            }
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.sunkenSoft).padding(14.dp)) {
                                Text("tip", style = TextStyle(fontFamily = handFont(), color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold))
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Search reads your handwriting too. Notes are read once they’re saved.",
                                    style = BnType.caption.copy(color = c.text2, lineHeight = 18.sp),
                                )
                            }
                        }
                    }
                    if (wide) {
                        Row {
                            Box(Modifier.weight(1f)) { results() }
                            Spacer(Modifier.width(40.dp))
                            Box(Modifier.width(210.dp)) { side() }
                        }
                    } else {
                        results()
                        Spacer(Modifier.height(20.dp))
                        side()
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title.uppercase(), Modifier.padding(top = 6.dp, bottom = 10.dp),
        style = BnType.micro.copy(color = BnTheme.colors.muted, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
    )
}

private fun shortWhen(t: Long): String =
    java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(java.util.Date(t))

/** [text] with each [q] in it marked yellow. */
private fun marked(text: String, q: String): AnnotatedString = buildAnnotatedString {
    val lower = text.lowercase()
    var from = 0
    if (q.isNotEmpty() && lower.length == text.length) {
        while (true) {
            val i = lower.indexOf(q, from)
            if (i < 0) break
            append(text.substring(from, i))
            withStyle(SpanStyle(background = Color(0xFFFFE58A), color = Color(0xFF1C1C1E), fontWeight = FontWeight.SemiBold)) { append(text.substring(i, i + q.length)) }
            from = i + q.length
        }
    }
    append(text.substring(from))
}

/** A notebook the words were found in: its name, where, how many matches; its first pages with the line. */
@Composable
private fun NotebookHits(d: SearchDoc, folder: String, found: List<PageHit>, q: String, onPage: (Int) -> Unit) {
    val c = BnTheme.colors
    var shown by remember { mutableIntStateOf(2) }
    val matches = found.sumOf { it.count }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Icon(Lucide.Notebook, null, Modifier.padding(top = 2.dp).size(22.dp), tint = c.text2)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
            Text(
                "${whereOf(folder)} · $matches match${if (matches == 1) "" else "es"} on ${found.size} page${if (found.size == 1) "" else "s"}",
                style = BnType.caption.copy(color = c.muted),
            )
            Spacer(Modifier.height(6.dp))
            for (h in found.take(shown)) {
                Row(
                    Modifier.padding(bottom = 4.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.sunkenSoft)
                        .clickable { onPage(h.page) }.padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "p ${h.page + 1}", Modifier.clip(RoundedCornerShape(6.dp)).background(c.accentTint).padding(horizontal = 6.dp, vertical = 2.dp),
                        style = BnType.micro.copy(color = c.accentStrong, fontWeight = FontWeight.Bold),
                    )
                    Text(marked(h.line, q), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, style = BnType.caption.copy(color = c.text2))
                    if (h.count > 1) Text("${h.count}×", style = BnType.micro.copy(color = c.muted))
                }
            }
            if (found.size > shown) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 4.dp)) {
                    Text(
                        "+${minOf(5, found.size - shown)} more pages", Modifier.clickable { shown = minOf(shown + 5, found.size) },
                        style = BnType.caption.copy(color = c.accent, fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        "Open all $matches in notebook ›", Modifier.clickable { onPage(found.first().page) },
                        style = BnType.caption.copy(color = c.accent, fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }
        Text(if (matches > 999) "%.1fk".format(matches / 1000f) else "$matches", style = BnType.caption.copy(color = c.muted))
    }
}
