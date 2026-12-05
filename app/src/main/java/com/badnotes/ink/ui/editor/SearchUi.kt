package com.badnotes.ink.ui.editor

import com.badnotes.ink.ui.components.bnFrosted
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Translate
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.Checkbox
import com.badnotes.ink.ui.components.BnM3DropdownMenu as DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.badnotes.ink.search.HandwritingLanguages
import com.badnotes.ink.search.HitSource
import com.badnotes.ink.search.NoteSearch
import com.badnotes.ink.search.SearchHit

/** A search being gone through with the pill over the page. */
class SearchState(val query: String, val hits: List<SearchHit>, val index: Int)

/**
 * The note's search (BadNotes): a card dropped from the top with the query, a chip per kind of
 * text, and the results page by page. Picking one closes it and goes there ([onPick]).
 */
@Composable
fun SearchPanel(
    search: NoteSearch,
    initialQuery: String,
    initialSelected: Int,
    onPick: (hits: List<SearchHit>, index: Int, query: String) -> Unit,
    onLanguages: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf(initialQuery) }
    var kind by remember { mutableStateOf<HitSource?>(null) }
    var selected by remember { mutableStateOf(initialSelected) }
    var menu by remember { mutableStateOf(false) }
    val indexVersion by search.index.version.collectAsState()
    val indexProgress by search.index.progress.collectAsState()
    val problem by search.index.problem.collectAsState()
    val pdfVersion by search.pdfVersion.collectAsState()
    val pdfProgress by search.pdfProgress.collectAsState()
    LaunchedEffect(Unit) { search.readPdf() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val all = remember(query, indexVersion, pdfVersion) { search.search(query) }
    val counts = remember(all) { all.groupingBy { it.source }.eachCount() }
    val hits = remember(all, kind) { if (kind == null) all else all.filter { it.source == kind } }
    // page by page: where each page's hits start, and how many
    val groups = remember(hits) {
        val g = ArrayList<IntRange>()
        var start = 0
        for (i in 1..hits.size) {
            if (i == hits.size || hits[i].page !== hits[start].page) { g.add(start until i); start = i }
        }
        g
    }
    val loading = pdfProgress != null || indexProgress != null

    Box(
        Modifier.fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            Modifier.statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 64.dp, bottom = 16.dp)
                .widthIn(max = 720.dp).fillMaxWidth()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .bnFrosted(com.badnotes.ink.ui.theme.BnTheme.colors),
            color = Color.Transparent, contentColor = com.badnotes.ink.ui.theme.BnTheme.colors.text,
        ) {
            Column {
                Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Search, null)
                    TextField(
                        query,
                        { query = it; kind = null; selected = 0 },
                        Modifier.weight(1f).focusRequester(focus),
                        singleLine = true,
                        placeholder = { Text(if (search.hasPdf) "Search this note and its PDF" else "Search this note") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (hits.isNotEmpty()) onPick(hits, 0, query) }),
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        ),
                        textStyle = MaterialTheme.typography.titleMedium,
                    )
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreHoriz, "More") }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Handwriting languages") },
                                leadingIcon = { Icon(Icons.Outlined.Translate, null) },
                                onClick = { menu = false; onLanguages() },
                            )
                        }
                    }
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                }
                HorizontalDivider()
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                if (all.isNotEmpty()) {
                    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(kind == null, onClick = { kind = null; selected = 0 }, label = { Text("All") })
                        for (s in HitSource.entries) {
                            val n = counts[s] ?: continue
                            FilterChip(kind == s, onClick = { kind = s; selected = 0 }, label = { Text("${s.label} · $n") })
                        }
                    }
                }
                if (hits.isNotEmpty()) {
                    Row(Modifier.padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = 2.dp)) {
                        Text(
                            "${hits.size} match${if (hits.size == 1) "" else "es"}", Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Color.Gray,
                        )
                        Text("${groups.size} page${if (groups.size == 1) "" else "s"}", style = MaterialTheme.typography.labelMedium, color = Color.Gray)
                    }
                    LazyColumn(Modifier.heightIn(max = 520.dp).padding(horizontal = 8.dp, vertical = 4.dp)) {
                        items(groups) { g ->
                            ResultGroup(hits, g, selected, query) { i -> selected = i; onPick(hits, i, query) }
                        }
                    }
                } else {
                    val q = query.trim()
                    val note = when {
                        q.isEmpty() -> "Handwriting, typed text and PDF text are all searched. Handwriting is read in the background in the languages you pick (⋯)."
                        loading -> "Searching…"
                        else -> "No matches for “$q”"
                    }
                    Text(note, Modifier.padding(18.dp), style = MaterialTheme.typography.bodyMedium, color = Color.Gray)
                }
                // why some text can't be found
                val notes = buildList {
                    problem?.let { add(it) }
                    if (search.pdfHasNoText) add("This PDF is scanned pictures: its words can't be searched.")
                    indexProgress?.let { (d, n) -> add("Reading handwriting… page ${d + 1} of $n") }
                }
                for (n in notes) Text(n, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp), style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
        }
    }
}

@Composable
private fun ResultGroup(hits: List<SearchHit>, g: IntRange, selected: Int, query: String, onTap: (Int) -> Unit) {
    val count = g.last - g.first + 1
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "p. ${hits[g.first].page.index + 1}",
            Modifier.padding(top = 6.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium,
        )
        Column(Modifier.weight(1f)) {
            for (i in g.first until g.first + minOf(count, 3)) {
                val h = hits[i]
                val on = i == selected
                Column(
                    Modifier.fillMaxWidth().padding(bottom = 4.dp)
                        .background(if (on) Color(0xFFFFE9C2) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        .then(if (on) Modifier.border(1.dp, Color(0xFFFFB547), RoundedCornerShape(8.dp)) else Modifier)
                        .clickable { onTap(i) }.padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text(
                        marked(h), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = if (on) Color(0xFF3C2A00) else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(h.source.label, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                }
            }
            if (count > 3) TextButton(onClick = { onTap(g.first + 3) }) { Text("+${count - 3} more on this page") }
        }
        Text("$count", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, color = Color.Gray)
    }
}

/** The snippet with its match marked amber and bold. */
private fun marked(h: SearchHit) = buildAnnotatedString {
    val s = h.snippet
    val a = h.matchStart.coerceIn(0, s.length)
    val b = (h.matchStart + h.matchLength).coerceIn(a, s.length)
    append(s.substring(0, a))
    withStyle(SpanStyle(background = Color(0x73FFC107), fontWeight = FontWeight.Bold)) { append(s.substring(a, b)) }
    append(s.substring(b))
}

/** The small bar over the page while going through results: query, which of how many, up, down, the list, close. */
@Composable
fun SearchPill(state: SearchState, onStep: (Int) -> Unit, onList: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(50), color = Color(0xFF1C1C1E), contentColor = Color.White, shadowElevation = 8.dp) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${state.query.trim()} · ${state.index + 1} / ${state.hits.size}",
                Modifier.widthIn(max = 180.dp).clickable(onClick = onList),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.size(4.dp))
            IconButton(onClick = { onStep(-1) }) { Icon(Icons.Outlined.KeyboardArrowUp, "Previous") }
            IconButton(onClick = { onStep(1) }) { Icon(Icons.Outlined.KeyboardArrowDown, "Next") }
            IconButton(onClick = onList) { Icon(Icons.AutoMirrored.Outlined.List, "All results") }
            IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "Close search") }
        }
    }
}

/** "Handwriting languages": which languages handwriting is read in for search (at least one). */
@Composable
fun HandwritingLanguagesDialog(onDone: (changed: Boolean) -> Unit) {
    val context = LocalContext.current
    val before = remember { HandwritingLanguages.chosen(context) }
    var picked by remember { mutableStateOf(before.toSet()) }
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text("Handwriting languages") },
        text = {
            Column {
                Text(
                    "Handwriting is read in these languages for search. Each needs a one-time download (about 20 MB), then works offline.",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray,
                )
                for ((code, name) in HandwritingLanguages.all) {
                    val on = code in picked
                    Row(
                        Modifier.fillMaxWidth().clickable { picked = if (on) picked - code else picked + code },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(on, onCheckedChange = { picked = if (it) picked + code else picked - code })
                        Text(name)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = picked.isNotEmpty(), onClick = {
                val list = HandwritingLanguages.all.keys.filter { it in picked }
                val changed = list != before
                if (changed) HandwritingLanguages.set(context, list)
                onDone(changed)
            }) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = { onDone(false) }) { Text("Cancel") } },
    )
}
