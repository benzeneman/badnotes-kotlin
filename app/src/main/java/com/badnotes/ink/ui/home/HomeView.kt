package com.badnotes.ink.ui.home

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * How the home screen shows notebooks (BadNotes' homeLayout, homeCoverSize, browseSortMetric,
 * homeShowBoard and homeSeparateFolders).
 */
object HomeView {
    const val RECENT_NEW = 0
    const val RECENT_OLD = 1
    const val NAME_AZ = 2
    const val NAME_ZA = 3

    private val _list = MutableStateFlow(false)
    val list: StateFlow<Boolean> = _list
    /** 0 small, 1 medium, 2 large. */
    private val _coverSize = MutableStateFlow(0)
    val coverSize: StateFlow<Int> = _coverSize
    private val _sort = MutableStateFlow(RECENT_NEW)
    val sort: StateFlow<Int> = _sort
    /** Settings > General: the quick notes board on the desk. */
    private val _showBoard = MutableStateFlow(true)
    val showBoard: StateFlow<Boolean> = _showBoard
    /** Sort & view › "Separate folders": folders in a sideways-scrolling row of their own (off: one grid with the notebooks). */
    private val _separateFolders = MutableStateFlow(true)
    val separateFolders: StateFlow<Boolean> = _separateFolders
    private var loaded = false

    private fun p(c: Context) = c.getSharedPreferences("home_view", Context.MODE_PRIVATE)

    fun load(c: Context) {
        if (loaded) return
        loaded = true
        _list.value = p(c).getBoolean("list", false)
        _coverSize.value = p(c).getInt("cover", 0)
        _sort.value = p(c).getInt("sort", RECENT_NEW)
        _showBoard.value = p(c).getBoolean("showBoard", true)
        _separateFolders.value = p(c).getBoolean("separateFolders", true)
    }

    fun setList(c: Context, on: Boolean) { _list.value = on; p(c).edit().putBoolean("list", on).apply() }
    fun setCoverSize(c: Context, s: Int) { _coverSize.value = s; p(c).edit().putInt("cover", s).apply() }
    fun setSort(c: Context, s: Int) { _sort.value = s; p(c).edit().putInt("sort", s).apply() }
    fun setShowBoard(c: Context, on: Boolean) { _showBoard.value = on; p(c).edit().putBoolean("showBoard", on).apply() }
    fun setSeparateFolders(c: Context, on: Boolean) { _separateFolders.value = on; p(c).edit().putBoolean("separateFolders", on).apply() }

    fun byName(sort: Int) = sort == NAME_AZ || sort == NAME_ZA

    /** Chooses by name or by time; the one already chosen turns round (BadNotes `_setSort`). */
    fun choose(c: Context, byName: Boolean) {
        val now = _sort.value
        setSort(
            c,
            when {
                byName && !byName(now) -> NAME_AZ
                byName -> if (now == NAME_AZ) NAME_ZA else NAME_AZ
                byName(now) -> RECENT_NEW
                else -> if (now == RECENT_NEW) RECENT_OLD else RECENT_NEW
            },
        )
    }

    /** [notes] in the chosen order. */
    fun sorted(notes: List<com.badnotes.ink.data.NoteInfo>, sort: Int) = when (sort) {
        RECENT_OLD -> notes.sortedBy { it.updated }
        NAME_AZ -> notes.sortedBy { it.title.lowercase() }
        NAME_ZA -> notes.sortedByDescending { it.title.lowercase() }
        else -> notes.sortedByDescending { it.updated }
    }
}

/**
 * BadNotes' "Sort & view" popover (design N11, `showViewOptions`): Select All, Sort by (Last
 * Modified / Name; the chosen one again turns the order round, and the popover closes), View (Grid
 * / List), Cover size (S / M / L) and Separate folders, which change behind it while it stays open.
 */
@Composable
fun ViewOptionsPopover(visible: Boolean, anchor: BnAnchor, onDismiss: () -> Unit, onSelectAll: (() -> Unit)?) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val sort by HomeView.sort.collectAsState()
    val list by HomeView.list.collectAsState()
    val size by HomeView.coverSize.collectAsState()
    val separate by HomeView.separateFolders.collectAsState()
    HomePanel(visible, anchor, onDismiss, width = 270.dp) {
        if (onSelectAll != null) {
            OptionRow("Select All", null, checked = false, turn = 0f, lead = Lucide.CircleCheck) { onDismiss(); onSelectAll() }
            Box(Modifier.padding(4.dp, 6.dp, 4.dp, 6.dp).fillMaxWidth().height(1.5.dp).background(c.divider))
        }
        Heading("Sort by", Modifier.padding(12.dp, 6.dp, 12.dp, 6.dp))
        val byName = HomeView.byName(sort)
        OptionRow("Last Modified", Lucide.ArrowLeft, checked = !byName, turn = if (sort == HomeView.RECENT_OLD) 90f else -90f, lead = Lucide.Clock) {
            onDismiss(); HomeView.choose(context, false)
        }
        OptionRow("Name", Lucide.ArrowLeft, checked = byName, turn = if (sort == HomeView.NAME_ZA) 90f else -90f, lead = Lucide.Type) {
            onDismiss(); HomeView.choose(context, true)
        }
        Box(Modifier.padding(4.dp, 8.dp, 4.dp, 8.dp).fillMaxWidth().height(1.5.dp).background(c.divider))
        Heading("View", Modifier.padding(12.dp, 4.dp, 12.dp, 8.dp))
        PillSegmented(listOf(false, true), listOf("Grid", "List"), list, { HomeView.setList(context, it) }, Modifier.padding(horizontal = 6.dp))
        Heading("Cover size", Modifier.padding(12.dp, 14.dp, 12.dp, 8.dp))
        PillSegmented(listOf(0, 1, 2), listOf("S", "M", "L"), size, { HomeView.setCoverSize(context, it) }, Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp))
        Box(Modifier.padding(4.dp, 8.dp, 4.dp, 4.dp).fillMaxWidth().height(1.5.dp).background(c.divider))
        // folders in a sideways row of their own, or in one grid with the notebooks
        Row(
            Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp))
                .clickable { HomeView.setSeparateFolders(context, !separate) }.padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Lucide.Folder, null, Modifier.size(16.dp), tint = c.text2)
            Spacer(Modifier.width(10.dp))
            Text("Separate folders", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.bodyLarge.copy(color = c.text, fontWeight = FontWeight.SemiBold))
            com.badnotes.ink.ui.components.BnToggle(separate, { HomeView.setSeparateFolders(context, it) })
        }
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier) {
    Text(text, modifier, style = BnType.caption.copy(color = BnTheme.colors.muted, fontWeight = FontWeight.Bold))
}

/** A 42 dp row of the popover: the label, its icon at the right; chosen rows end with a tick. */
@Composable
private fun OptionRow(label: String, icon: ImageVector?, checked: Boolean, turn: Float, lead: ImageVector? = null, onTap: () -> Unit) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onTap).padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (lead != null) { Icon(lead, null, Modifier.size(16.dp), tint = c.text2); Spacer(Modifier.width(10.dp)) }
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.bodyLarge.copy(color = c.text, fontWeight = FontWeight.SemiBold))
        if (icon != null && !checked) { Spacer(Modifier.width(12.dp)); Icon(icon, null, Modifier.size(16.dp).rotate(turn), tint = c.text2) }
        if (checked) {
            if (icon != null) { Spacer(Modifier.width(12.dp)); Icon(icon, null, Modifier.size(14.dp).rotate(turn), tint = c.muted) }
            Spacer(Modifier.width(12.dp))
            CheckBadge()
        }
    }
}
