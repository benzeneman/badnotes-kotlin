package com.badnotes.ink.ui.home

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.BnMenuRow
import com.badnotes.ink.ui.components.BnPopover
import com.badnotes.ink.ui.components.BnSegment
import com.badnotes.ink.ui.components.BnSegmented
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** How the home screen shows notebooks (BadNotes' homeLayout, homeCoverSize, browseSortMetric). */
object HomeView {
    const val RECENT_NEW = 0
    const val RECENT_OLD = 1
    const val NAME_AZ = 2
    const val NAME_ZA = 3

    private val _list = MutableStateFlow(false)
    val list: StateFlow<Boolean> = _list
    /** 0 small, 1 medium, 2 large. */
    private val _coverSize = MutableStateFlow(1)
    val coverSize: StateFlow<Int> = _coverSize
    private val _sort = MutableStateFlow(RECENT_NEW)
    val sort: StateFlow<Int> = _sort
    private var loaded = false

    private fun p(c: Context) = c.getSharedPreferences("home_view", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        _list.value = p(c).getBoolean("list", false)
        _coverSize.value = p(c).getInt("cover", 1)
        _sort.value = p(c).getInt("sort", RECENT_NEW)
    }

    fun setList(c: Context, on: Boolean) { _list.value = on; p(c).edit().putBoolean("list", on).apply() }
    fun setCoverSize(c: Context, s: Int) { _coverSize.value = s; p(c).edit().putInt("cover", s).apply() }
    fun setSort(c: Context, s: Int) { _sort.value = s; p(c).edit().putInt("sort", s).apply() }

    /** [notes] in the chosen order. */
    fun sorted(notes: List<com.badnotes.ink.data.NoteInfo>, sort: Int) = when (sort) {
        RECENT_OLD -> notes.sortedBy { it.updated }
        NAME_AZ -> notes.sortedBy { it.title.lowercase() }
        NAME_ZA -> notes.sortedByDescending { it.title.lowercase() }
        else -> notes.sortedByDescending { it.updated }
    }

    /** The narrowest a cover may be (dp) at [size] (BadNotes minCoverWidth). */
    fun minCoverWidth(size: Int) = when (size) { 0 -> 150f * 0.78f; 2 -> 150f * 1.3f; else -> 150f }

    /** A list row's cover width (dp). */
    fun rowCoverWidth(size: Int) = listOf(28f, 38f, 50f)[size.coerceIn(0, 2)]
}

/**
 * BadNotes' "Sort & view" popover (design N11): Select all, Sort by (Last modified / Name; tap the
 * chosen one again to turn the order round), View (Grid / List) and Cover size (S / M / L).
 */
@Composable
fun ViewOptionsPopover(visible: Boolean, anchor: BnAnchor, onDismiss: () -> Unit, onSelectAll: (() -> Unit)?) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val sort by HomeView.sort.collectAsState()
    val list by HomeView.list.collectAsState()
    val size by HomeView.coverSize.collectAsState()
    BnPopover(visible, anchor, onDismiss, width = 270.dp, padding = PaddingValues(10.dp)) {
        if (onSelectAll != null) {
            BnMenuRow("Select All", { onDismiss(); onSelectAll() }, icon = Lucide.CircleCheck)
            Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp).height(1.5.dp).background(c.divider))
        }
        Heading("Sort by")
        val byTime = sort == HomeView.RECENT_NEW || sort == HomeView.RECENT_OLD
        SortRow("Last Modified", byTime, up = sort == HomeView.RECENT_OLD) {
            HomeView.setSort(context, if (sort == HomeView.RECENT_NEW) HomeView.RECENT_OLD else HomeView.RECENT_NEW)
        }
        SortRow("Name", !byTime, up = sort == HomeView.NAME_ZA) {
            HomeView.setSort(context, if (sort == HomeView.NAME_AZ) HomeView.NAME_ZA else HomeView.NAME_AZ)
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp).height(1.5.dp).background(c.divider))
        Heading("View")
        BnSegmented(listOf(BnSegment(false, "Grid"), BnSegment(true, "List")), list, { HomeView.setList(context, it) }, Modifier.fillMaxWidth().padding(horizontal = 6.dp))
        Spacer(Modifier.height(6.dp))
        Heading("Cover size")
        BnSegmented(listOf(BnSegment(0, "S"), BnSegment(1, "M"), BnSegment(2, "L")), size, { HomeView.setCoverSize(context, it) }, Modifier.fillMaxWidth().padding(horizontal = 6.dp))
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), style = BnType.caption.copy(color = BnTheme.colors.muted, fontWeight = FontWeight.Bold))
}

/** A 42 dp sort row: the chosen one is ticked and shows which way it runs. */
@Composable
private fun SortRow(label: String, chosen: Boolean, up: Boolean, onTap: () -> Unit) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onTap).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (up) Lucide.ChevronUp else Lucide.ChevronDown, null, Modifier.size(16.dp), tint = if (chosen) c.accent else c.muted)
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), style = BnType.body.copy(color = c.text, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal))
        if (chosen) Icon(Lucide.Check, null, Modifier.size(16.dp), tint = c.accent)
    }
}
