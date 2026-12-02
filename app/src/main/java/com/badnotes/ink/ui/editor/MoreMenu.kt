package com.badnotes.ink.ui.editor

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Pages
import androidx.compose.material.icons.outlined.Texture
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** What the More menu acts on; null actions are left out. */
class MoreActions(
    val pageNumber: Int,
    val pageCount: Int,
    val favorite: Boolean,
    val onFavorite: (Boolean) -> Unit,
    val onCopyPage: () -> Unit,
    val onRotate: (clockwise: Boolean) -> Unit,
    val onSaveTemplate: () -> Unit,
    val onChangeTemplate: () -> Unit,
    val onGoToPage: () -> Unit,
    val onDeleteSpecific: () -> Unit,
    val onClearPage: () -> Unit,
    val onTrashPage: () -> Unit,
    val fullScreen: Boolean,
    val onFullScreen: () -> Unit,
    val horizontal: Boolean,
    val onScrollDirection: () -> Unit,
    /** Null: two pages don't fit this screen (shown greyed out). */
    val twoPages: Boolean?,
    val onTwoPages: (Boolean) -> Unit,
    val cover: Boolean,
    val onCover: (Boolean) -> Unit,
    val fingerDraws: Boolean,
    val onFingerDraws: () -> Unit,
    val lowLatency: Boolean,
    val onLowLatency: () -> Unit,
    val hud: Boolean,
    val onHud: () -> Unit,
    val onInsertImage: () -> Unit,
    val onReferenceImage: () -> Unit,
    val onTapeQuiz: () -> Unit,
    val onSplitView: () -> Unit,
    val splitOpen: Boolean,
)

/**
 * The editor's More menu, laid out as in BadNotes: the page in view (Page N), clearing or
 * trashing it, settings, and more tools. Each row closes the menu first ([close]).
 */
@Composable
fun ColumnScope.MoreMenuContent(a: MoreActions, close: () -> Unit) {
    fun act(block: () -> Unit) { close(); block() }

    Section("Page ${a.pageNumber}")
    DropdownMenuItem(
        text = { Text("Add to Favorites") },
        leadingIcon = { Icon(Icons.Outlined.BookmarkBorder, null) },
        trailingIcon = { Switch(a.favorite, onCheckedChange = { v -> act { a.onFavorite(v) } }) },
        onClick = { act { a.onFavorite(!a.favorite) } },
    )
    MenuRow("Copy Page", Icons.Outlined.ContentCopy) { act(a.onCopyPage) }
    var rotate by remember { mutableStateOf(false) }
    MenuRow("Rotate Page", Icons.AutoMirrored.Outlined.RotateRight, trailing = if (rotate) "▾" else "›") { rotate = !rotate }
    if (rotate) {
        MenuRow("    Clockwise", Icons.AutoMirrored.Outlined.RotateRight) { act { a.onRotate(true) } }
        MenuRow("    Anticlockwise", Icons.AutoMirrored.Outlined.RotateLeft) { act { a.onRotate(false) } }
    }
    MenuRow("Save as My Template", Icons.Outlined.BookmarkAdd) { act(a.onSaveTemplate) }
    MenuRow("Change Template", Icons.Outlined.Texture) { act(a.onChangeTemplate) }
    MenuRow("Go to Page", Icons.Outlined.Pages, trailing = "1–${a.pageCount}") { act(a.onGoToPage) }

    Section("Clear or Trash Page")
    MenuRow("Delete Specific Items", Icons.Outlined.Checklist, trailing = "›") { act(a.onDeleteSpecific) }
    MenuRow("Clear Page", Icons.Outlined.DeleteSweep, danger = true) { act(a.onClearPage) }
    MenuRow("Move Page to Trash", Icons.Outlined.DeleteOutline, danger = true) { act(a.onTrashPage) }

    Section("Settings")
    MenuRow(if (a.fullScreen) "Leave Full Screen" else "Full Screen", if (a.fullScreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen) { act(a.onFullScreen) }
    MenuRow("Scrolling Direction", Icons.Outlined.SwapVert, trailing = if (a.horizontal) "Horizontal ›" else "Vertical ›") { act(a.onScrollDirection) }
    val two = a.twoPages
    DropdownMenuItem(
        text = {
            Text(
                if (two == null) "Two Pages (turn the tablet sideways)" else "Two Pages Side by Side",
                color = if (two == null || a.horizontal) Color.Gray else MaterialTheme.colorScheme.onSurface,
            )
        },
        leadingIcon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, null) },
        enabled = two != null && !a.horizontal,
        trailingIcon = { Switch(two == true && !a.horizontal, enabled = two != null && !a.horizontal, onCheckedChange = { v -> act { a.onTwoPages(v) } }) },
        onClick = { act { a.onTwoPages(two != true) } },
    )
    if (two == true && !a.horizontal) DropdownMenuItem(
        text = { Text("First Page Alone (cover)") },
        leadingIcon = { Icon(Icons.Outlined.Book, null) },
        trailingIcon = { Switch(a.cover, onCheckedChange = { v -> act { a.onCover(v) } }) },
        onClick = { act { a.onCover(!a.cover) } },
    )
    MenuRow(if (a.fingerDraws) "Finger drawing: on" else "Finger drawing: off", Icons.Outlined.TouchApp) { act(a.onFingerDraws) }
    MenuRow(if (a.lowLatency) "Low-latency pen: on" else "Low-latency pen: off", Icons.Outlined.Speed) { act(a.onLowLatency) }
    MenuRow(if (a.hud) "Hide performance HUD" else "Show performance HUD", Icons.Outlined.Insights) { act(a.onHud) }

    Section("More Tools")
    MenuRow("Insert Image", Icons.Outlined.Image) { act(a.onInsertImage) }
    MenuRow("Tape Quiz", Icons.Outlined.Quiz) { act(a.onTapeQuiz) }
    MenuRow(if (a.splitOpen) "Close Split View" else "Split View", Icons.Outlined.VerticalSplit) { act(a.onSplitView) }
    MenuRow("Reference Image (side panel)", Icons.Outlined.Image) { act(a.onReferenceImage) }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 4.dp))
    Text(
        title.uppercase(), style = MaterialTheme.typography.labelSmall, color = Color.Gray,
        modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 2.dp),
    )
}

@Composable
private fun MenuRow(label: String, icon: ImageVector, trailing: String? = null, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) Color(0xFFD93025) else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(
        text = { Text(label, color = color) },
        leadingIcon = { Icon(icon, null, tint = color) },
        trailingIcon = trailing?.let { t -> { Text(t, style = MaterialTheme.typography.labelMedium, color = Color.Gray) } },
        onClick = onClick,
    )
}
