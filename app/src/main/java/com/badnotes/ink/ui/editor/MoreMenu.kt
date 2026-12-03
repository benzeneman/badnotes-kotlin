package com.badnotes.ink.ui.editor

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Input
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.RotateLeft
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Texture
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material3.Icon
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.badnotes.ink.ui.components.LocalPanelNav
import com.badnotes.ink.ui.components.PanelChoice
import com.badnotes.ink.ui.components.PanelChoiceCards
import com.badnotes.ink.ui.components.PanelNavRow
import com.badnotes.ink.ui.components.PanelPage
import com.badnotes.ink.ui.components.PanelSection
import com.badnotes.ink.ui.components.PanelSwitchRow

/** What the More panel acts on. */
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
    /** Applies at once; [forAll] also makes it the default for new notes. */
    val onScrollDirection: (horizontal: Boolean, forAll: Boolean) -> Unit,
    /** Null: two pages don't fit this screen (shown greyed out). */
    val twoPages: Boolean?,
    val onTwoPages: (Boolean) -> Unit,
    val cover: Boolean,
    val onCover: (Boolean) -> Unit,
    val fingerDraws: Boolean,
    val onFingerDraws: () -> Unit,
    val hud: Boolean,
    val onHud: () -> Unit,
    val onReferenceImage: () -> Unit,
    val onTapeQuiz: () -> Unit,
    val onSplitView: () -> Unit,
    val splitOpen: Boolean,
    val onVersionHistory: () -> Unit = {},
    val onTags: () -> Unit = {},
)

/**
 * BadNotes' More panel (toolbar.dart `_openMore`): the page in view, clearing or trashing it,
 * settings and more tools. This app's own extras sit on a "More options" page at the end.
 */
fun morePage(live: State<MoreActions>) = PanelPage("More", 340.dp) {
    val a = live.value
    val nav = LocalPanelNav.current
    fun act(block: () -> Unit) { nav?.close(); block() }

    PanelSection("Page ${a.pageNumber}")
    var favorite by remember { mutableStateOf(a.favorite) }
    PanelSwitchRow("Add to Favorites", favorite, { on -> favorite = on; a.onFavorite(on) }, icon = Icons.Outlined.BookmarkBorder)
    PanelNavRow("Copy Page", { act(a.onCopyPage) }, icon = Icons.Outlined.ContentCopy, chevron = false)
    PanelNavRow("Rotate Page", { nav?.push(rotatePage(live)) }, icon = Icons.AutoMirrored.Outlined.RotateRight)
    PanelNavRow("Save as My Template", { act(a.onSaveTemplate) }, icon = Icons.Outlined.BookmarkAdd, chevron = false)
    PanelNavRow("Change Template", { act(a.onChangeTemplate) }, icon = Icons.Outlined.Texture, chevron = false)
    PanelNavRow("Go to Page", { act(a.onGoToPage) }, icon = Icons.AutoMirrored.Outlined.Input, value = "(1–${a.pageCount})", chevron = false)

    PanelSection("Clear or Trash Page")
    PanelNavRow("Delete Specific Items", { act(a.onDeleteSpecific) }, icon = Icons.Outlined.Checklist)
    PanelNavRow("Clear Page", { act(a.onClearPage) }, icon = Icons.Outlined.DeleteSweep, destructive = true)
    PanelNavRow("Move Page to Trash", { act(a.onTrashPage) }, icon = Icons.Outlined.DeleteOutline, destructive = true)

    PanelSection("Settings")
    PanelNavRow("Tags", { act(a.onTags) }, icon = com.badnotes.ink.ui.icons.Lucide.Tag)
    PanelNavRow("Version History", { act(a.onVersionHistory) }, icon = Icons.Outlined.History)
    PanelNavRow(
        if (a.fullScreen) "Leave Full Screen" else "Full Screen", { act(a.onFullScreen) },
        icon = if (a.fullScreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
        checked = a.fullScreen, chevron = false,
    )
    PanelNavRow(
        "Scrolling Direction", { nav?.push(scrollPage(live)) }, icon = Icons.Outlined.SwapVert,
        value = if (a.horizontal) "Horizontal" else "Vertical",
    )

    PanelSection("More Tools")
    PanelNavRow("Split View", { act(a.onSplitView) }, icon = Icons.Outlined.VerticalSplit, checked = a.splitOpen, chevron = false)
    PanelNavRow("Tape Quiz", { act(a.onTapeQuiz) }, icon = Icons.Outlined.Quiz, chevron = false)
    PanelNavRow("More options", { nav?.push(extrasPage(live)) }, icon = Icons.Outlined.MoreHoriz)
}

private fun rotatePage(live: State<MoreActions>) = PanelPage("Rotate Page", 300.dp) {
    val nav = LocalPanelNav.current
    PanelNavRow("Clockwise", { nav?.close(); live.value.onRotate(true) }, icon = Icons.AutoMirrored.Outlined.RotateRight, chevron = false)
    PanelNavRow("Anticlockwise", { nav?.close(); live.value.onRotate(false) }, icon = Icons.AutoMirrored.Outlined.RotateLeft, chevron = false)
}

private val DirectionChoices = listOf(
    PanelChoice(false, "Vertical") { c -> Icon(Icons.Outlined.SwapVert, null, Modifier.size(20.dp), tint = c) },
    PanelChoice(true, "Horizontal") { c -> Icon(Icons.Outlined.SwapHoriz, null, Modifier.size(20.dp), tint = c) },
)

/** Vertical or horizontal pages; picking applies at once and the panel stays. */
private fun scrollPage(live: State<MoreActions>) = PanelPage("Scrolling Direction", 300.dp) {
    var horizontal by remember { mutableStateOf(live.value.horizontal) }
    var forAll by remember { mutableStateOf(false) }
    ScrollPreview(horizontal)
    Spacer(Modifier.height(10.dp))
    PanelChoiceCards(DirectionChoices, horizontal, { h -> horizontal = h; live.value.onScrollDirection(h, forAll) }, gap = 8.dp)
    PanelSwitchRow("Use for new notes too", forAll, { on -> forAll = on; live.value.onScrollDirection(horizontal, on) })
}

/** This app's own extras, which BadNotes doesn't have. */
private fun extrasPage(live: State<MoreActions>) = PanelPage("More options", 340.dp) {
    val a = live.value
    val nav = LocalPanelNav.current
    val two = a.twoPages
    PanelSwitchRow(
        if (two == null) "Two Pages (turn the tablet sideways)" else "Two Pages Side by Side",
        two == true && !a.horizontal,
        { on -> if (two != null && !a.horizontal) a.onTwoPages(on) },
        icon = Icons.AutoMirrored.Outlined.MenuBook,
    )
    if (two == true && !a.horizontal) {
        PanelSwitchRow("First Page Alone (cover)", a.cover, { on -> a.onCover(on) }, icon = Icons.Outlined.Book)
    }
    // Settings > Writing > Hide the finger drawing switch.
    if (!com.badnotes.ink.data.AppPrefs.hideFingerToggle.collectAsState().value) {
        PanelSwitchRow("Finger drawing", a.fingerDraws, { a.onFingerDraws() }, icon = Icons.Outlined.TouchApp)
    }
    PanelSwitchRow("Performance HUD", a.hud, { a.onHud() }, icon = Icons.Outlined.Insights)
    PanelNavRow("Reference Image (side panel)", { nav?.close(); a.onReferenceImage() }, icon = Icons.Outlined.Image, chevron = false)
}
