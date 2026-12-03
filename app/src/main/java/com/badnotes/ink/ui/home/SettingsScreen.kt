package com.badnotes.ink.ui.home

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnotes.ink.data.AppPrefs
import com.badnotes.ink.data.Backup
import com.badnotes.ink.data.NoteTags
import com.badnotes.ink.data.NoteVersions
import com.badnotes.ink.data.TagBook
import com.badnotes.ink.data.Trash
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnSegment
import com.badnotes.ink.ui.components.BnSegmented
import com.badnotes.ink.ui.components.BnTextField
import com.badnotes.ink.ui.components.BnToggle
import com.badnotes.ink.ui.editor.TagDot
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.launch

/** One part of the settings: a page of its own on a phone, a pane beside the side menu on a tablet. */
private enum class Part(val title: String, val caption: String?, val icon: ImageVector) {
    Account("Account & Sync", null, Lucide.Cloud),
    Backup("Backup & restore", "All your notes in one file, or in Google Drive", Lucide.Archive),
    General("General", "Theme and language", Lucide.Palette),
    Writing("Writing", "Stylus, fingers and eraser", Lucide.Pencil),
    Editor("Editor", "Toolbar and pages", Lucide.LayoutGrid),
    Storage("Storage", "Autosave and where notes are kept", Lucide.HardDrive),
    About("About BadNotes", null, Lucide.Info),
}

/**
 * BadNotes' Settings: a side menu and the chosen part (tablet), or a list of parts (phone).
 * [start] opens a part straight away by name ("writing", "backup"…), e.g. from the profile menu.
 */
@Composable
fun SettingsScreen(onBack: () -> Unit, onTrash: () -> Unit, start: String? = null, header: (@Composable () -> Unit)? = null) {
    val c = BnTheme.colors
    val asked = remember(start) { Part.entries.firstOrNull { it.name.equals(start, ignoreCase = true) } }
    var chosen by rememberSaveable { mutableStateOf(asked ?: Part.Account) }
    var openPart by rememberSaveable { mutableStateOf(asked) }
    // asked for again from the profile menu while Settings is open
    LaunchedEffect(asked) { if (asked != null) { chosen = asked; openPart = asked } }
    BackHandler { if (openPart != null) openPart = null else onBack() }
    BoxWithConstraints(Modifier.fillMaxSize().background(c.desk).statusBarsPadding()) {
        val w = maxWidth
        val margin = HomeChrome.margin(w)
        if (w >= 880.dp) {
            Column(Modifier.fillMaxSize().padding(horizontal = margin)) {
                TopBar(onBack, header)
                Row(Modifier.fillMaxSize()) {
                    Column(Modifier.width(250.dp).verticalScroll(rememberScrollState())) {
                        Text("Settings", style = BnType.display.copy(color = c.text))
                        Spacer(Modifier.height(20.dp))
                        for (p in Part.entries) {
                            NavItem(p.title, p == chosen) { chosen = p }
                            Spacer(Modifier.height(2.dp))
                        }
                    }
                    Spacer(Modifier.width(32.dp))
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 6.dp, bottom = HomeChrome.bottomRoom).navigationBarsPadding()) {
                        PaneTitle(chosen.title, chosen.caption)
                        PartBody(chosen, onTrash)
                    }
                }
            }
        } else {
            val side = if (w > 720.dp + margin * 2) (w - 720.dp) / 2 else margin
            val p = openPart
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = side).padding(bottom = HomeChrome.bottomRoom).navigationBarsPadding()) {
                if (p == null) {
                    TopBar(onBack, header)
                    Text("Settings", style = BnType.display.copy(color = c.text))
                    Spacer(Modifier.height(6.dp))
                    AccountSettings()
                    Group("Preferences") {
                        for ((i, part) in listOf(Part.General, Part.Writing, Part.Editor, Part.Storage).withIndex()) {
                            if (i > 0) RowDivider()
                            SettingsRow(part.title, part.caption, part.icon, chevron = true, minHeight = 40.dp) { openPart = part }
                        }
                    }
                    Group("More") {
                        SettingsRow(Part.Backup.title, Part.Backup.caption, Part.Backup.icon, chevron = true, minHeight = 40.dp) { openPart = Part.Backup }
                        RowDivider()
                        SettingsRow(Part.About.title, null, Part.About.icon, chevron = true, minHeight = 40.dp) { openPart = Part.About }
                    }
                } else {
                    Row(Modifier.padding(top = 18.dp, bottom = 14.dp).clip(RoundedCornerShape(8.dp)).clickable { openPart = null }.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Lucide.ChevronLeft, null, Modifier.size(18.dp), tint = c.accent)
                        Text("Settings", style = BnType.body.copy(color = c.accent, fontWeight = FontWeight.Medium))
                    }
                    PaneTitle(p.title, p.caption)
                    PartBody(p, onTrash)
                }
            }
        }
    }
}

@Composable
private fun TopBar(onBack: () -> Unit, header: (@Composable () -> Unit)?) {
    val c = BnTheme.colors
    Row(Modifier.padding(top = 26.dp, bottom = 22.dp).height(44.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BnIconButton(Lucide.ChevronLeft, "Back", onBack)
        Spacer(Modifier.width(6.dp))
        // the home header (search, cloud, profile) stays on Settings, as in BadNotes
        if (header != null) Box(Modifier.weight(1f)) { header() }
        else {
            BnLogo(30.dp)
            Spacer(Modifier.width(10.dp))
            Text("BadNotes", style = BnType.title.copy(color = c.text, letterSpacing = (-0.3).sp))
        }
    }
}

@Composable
private fun NavItem(label: String, selected: Boolean, onTap: () -> Unit) {
    val c = BnTheme.colors
    val bg by animateColorAsState(if (selected) c.accentTint else c.accentTint.copy(alpha = 0f), BnMotion.fast(), label = "nav")
    Box(
        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(BnRadius.control)).background(bg).clickable(onClick = onTap).padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, maxLines = 1, style = BnType.body.copy(color = if (selected) c.accentStrong else c.text, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium))
    }
}

@Composable
private fun PaneTitle(title: String, caption: String?) {
    val c = BnTheme.colors
    Text(title, style = BnType.section.copy(fontSize = 18.sp, color = c.text, letterSpacing = (-0.2).sp))
    if (caption != null) {
        Spacer(Modifier.height(3.dp))
        Text(caption, style = BnType.caption.copy(color = c.muted))
    }
}

/** BadNotes' settings group: a muted label over a card of rows split by hairlines, and a footer. */
@Composable
private fun Group(label: String?, footer: String? = null, content: @Composable () -> Unit) {
    val c = BnTheme.colors
    if (label != null) {
        Text(label, Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp), style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.SemiBold))
    } else Spacer(Modifier.height(12.dp))
    val shape = RoundedCornerShape(BnRadius.card)
    Column(
        Modifier.fillMaxWidth().shadow(2.dp, shape, ambientColor = Color(0x14000000), spotColor = Color(0x14000000))
            .background(c.surface, shape).border(1.dp, c.hairline, shape).clip(shape),
    ) { content() }
    if (footer != null) {
        Text(footer, Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp), style = BnType.caption.copy(color = c.muted))
    }
}

@Composable
private fun RowDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(BnTheme.colors.divider))
}

/** A settings row: a 16 icon, title and subtitle, a muted value, something at the right, a chevron. */
@Composable
private fun SettingsRow(
    title: String, subtitle: String? = null, icon: ImageVector? = null, value: String? = null,
    chevron: Boolean = false, minHeight: Dp = 60.dp, trailing: (@Composable () -> Unit)? = null, onTap: (() -> Unit)? = null,
) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
            .padding(horizontal = 18.dp, vertical = 10.dp).heightIn(min = minHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(16.dp), tint = c.text2); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = BnType.body.copy(color = c.text))
            if (!subtitle.isNullOrEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(subtitle, style = BnType.caption.copy(color = c.muted))
            }
        }
        if (value != null) Text(value, Modifier.padding(start = 12.dp), style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
        if (chevron) { Spacer(Modifier.width(8.dp)); Icon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = c.faint) }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, value: Boolean, onChanged: (Boolean) -> Unit) {
    SettingsRow(title, subtitle, trailing = { BnToggle(value, onChanged) }, onTap = { onChanged(!value) })
}

@Composable
private fun <T> SegmentRow(title: String, subtitle: String?, segments: List<BnSegment<T>>, selected: T, onChanged: (T) -> Unit) {
    val c = BnTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Text(title, style = BnType.body.copy(color = c.text))
        if (subtitle != null) { Spacer(Modifier.height(3.dp)); Text(subtitle, style = BnType.caption.copy(color = c.muted)) }
        Spacer(Modifier.height(10.dp))
        BnSegmented(segments, selected, onChanged, Modifier.widthIn(max = 420.dp).fillMaxWidth())
    }
}

private fun prefs(c: Context, name: String) = c.getSharedPreferences(name, Context.MODE_PRIVATE)

@Composable
private fun PartBody(part: Part, onTrash: () -> Unit) {
    when (part) {
        Part.Account -> AccountSettings()
        Part.General -> GeneralSettings()
        Part.Writing -> WritingSettings()
        Part.Editor -> EditorSettings()
        Part.Storage -> StorageSettings(onTrash)
        Part.Backup -> BackupSettings()
        Part.About -> AboutSettings()
    }
}

/** Settings › Account & Sync: notes stay on this device (no sync in this app yet). */
@Composable
private fun AccountSettings() {
    Group(null, footer = "Your notes are only on this device. Back them up from Backup & restore.") {
        SettingsRow("Not Syncing", "Only on this device", Lucide.CloudOff)
    }
}

@Composable
private fun GeneralSettings() {
    val context = LocalContext.current
    val theme by AppPrefs.theme.collectAsState()
    val keep by AppPrefs.keepVersions.collectAsState()
    val showBoard by HomeView.showBoard.collectAsState()
    val separate by HomeView.separateFolders.collectAsState()
    var tags by remember { mutableStateOf(false) }
    Group("Appearance") {
        SegmentRow(
            "App theme", null,
            listOf(BnSegment(AppPrefs.THEME_AUTO, "System"), BnSegment(AppPrefs.THEME_LIGHT, "Light"), BnSegment(AppPrefs.THEME_DARK, "Dark")),
            theme, { AppPrefs.setTheme(context, it) },
        )
        RowDivider()
        SwitchRow("Quick notes board on Home", "Show the board beside your notebooks on the desk.", showBoard) { HomeView.setShowBoard(context, it) }
        RowDivider()
        SwitchRow("Separate folders and notebooks", "Off: folders and notebooks share one grid, folders first.", separate) { HomeView.setSeparateFolders(context, it) }
    }
    Group("Version history", footer = "Earlier versions stay on this device: all from the last day, then one a day for a week and one a week for a month.") {
        SwitchRow("Keep versions", "Kept when you close a note you changed, and every 2 hours while you write", keep) { AppPrefs.setKeepVersions(context, it) }
    }
    Group("Tags") {
        SettingsRow("Tags", "Rename, recolour or delete a tag everywhere", chevron = true) { tags = true }
    }
    if (tags) ManageTagsDialog { tags = false }
}

@Composable
private fun WritingSettings() {
    val context = LocalContext.current
    var lowLatency by remember { mutableStateOf(com.badnotes.ink.render.LowLatencySupport.isUserEnabled(context)) }
    var eraserBack by remember { mutableStateOf(prefs(context, "eraser").getBoolean("back", false)) }
    var pinText by remember { mutableStateOf(prefs(context, "sizes").getBoolean("pintext", false)) }
    Group("Input") {
        SwitchRow("Low-latency pen", "Ink follows the pen tip straight away. Turn off if lines flicker on this tablet; reopen the note to apply.", lowLatency) {
            lowLatency = it; com.badnotes.ink.render.LowLatencySupport.setUserEnabled(context, it)
        }
    }
    Group("Eraser") {
        SwitchRow("Auto-disable the eraser", "Automatically switches back to the pen after using the eraser", eraserBack) {
            eraserBack = it; prefs(context, "eraser").edit().putBoolean("back", it).apply()
        }
    }
    Group("Text") {
        SwitchRow("Keep the text tool", "The text tool stays chosen after you place a box", pinText) {
            pinText = it; prefs(context, "sizes").edit().putBoolean("pintext", it).apply()
        }
    }
}

@Composable
private fun EditorSettings() {
    val context = LocalContext.current
    var edge by remember { mutableStateOf(com.badnotes.ink.ui.editor.ToolbarPrefs.edge(context)) }
    var horizontal by remember { mutableStateOf(com.badnotes.ink.ui.editor.EditorPrefs.horizontal(context)) }
    val invert by AppPrefs.invertPages.collectAsState()
    Group("Toolbar") {
        SegmentRow(
            "Toolbar position", "Where the tools sit in a note; you can also drag the bar to an edge",
            listOf(
                BnSegment(com.badnotes.ink.ui.editor.EDGE_DEFAULT, "Auto"), BnSegment(com.badnotes.ink.ui.editor.EDGE_TOP, "Top"),
                BnSegment(com.badnotes.ink.ui.editor.EDGE_RIGHT, "Right"), BnSegment(com.badnotes.ink.ui.editor.EDGE_BOTTOM, "Bottom"),
                BnSegment(com.badnotes.ink.ui.editor.EDGE_LEFT, "Left"),
            ),
            edge, { edge = it; com.badnotes.ink.ui.editor.ToolbarPrefs.save(context, it, com.badnotes.ink.ui.editor.ToolbarPrefs.along(context)) },
        )
    }
    Group("Pages") {
        SegmentRow(
            "Pages go", "For new notes and notes that haven't chosen",
            listOf(BnSegment(false, "Top to bottom"), BnSegment(true, "Side by side")),
            horizontal, { horizontal = it; com.badnotes.ink.ui.editor.EditorPrefs.setHorizontal(context, it) },
        )
        RowDivider()
        SwitchRow("Invert notes in dark mode", "White pages turn dark and their ink turns light. Coloured paper, pictures and PDFs keep their look.", invert) {
            AppPrefs.setInvertPages(context, it)
        }
    }
}

@Composable
private fun StorageSettings(onTrash: () -> Unit) {
    val context = LocalContext.current
    val trash by Trash.entries.collectAsState()
    var versionsBytes by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(Unit) { Trash.load(context); versionsBytes = NoteVersions.totalBytes(context) }
    Group("Notes") {
        SettingsRow("Trash", "Deleted notes stay for 30 days", Lucide.Trash2, value = if (trash.isEmpty()) "Empty" else "${trash.size}", chevron = true, onTap = onTrash)
        RowDivider()
        SettingsRow("Kept versions", "Earlier versions of your notes", Lucide.History, value = if (versionsBytes < 0) "…" else sizeLabel(versionsBytes))
    }
}

private fun sizeLabel(b: Long): String = when {
    b < 1024 * 1024 -> "${(b / 1024).coerceAtLeast(if (b > 0) 1 else 0)} KB"
    b < 1024L * 1024 * 1024 -> String.format(java.util.Locale.ENGLISH, "%.1f MB", b / 1048576.0)
    else -> String.format(java.util.Locale.ENGLISH, "%.2f GB", b / 1073741824.0)
}

@Composable
private fun BackupSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            busy = true
            status = runCatching { Backup.save(context, uri) }.fold({ "Backup saved: $it note${if (it == 1) "" else "s"}" }, { "Could not save the backup: ${it.message}" })
            busy = false
        }
    }
    val restoreFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            status = runCatching { Backup.restore(context, uri) }.fold({ "$it note${if (it == 1) "" else "s"} restored" }, { "Could not restore: ${it.message}" })
            busy = false
        }
    }
    Group("Backup", footer = status) {
        SettingsRow("Save a backup", "Every note, with its pictures, PDFs and recordings, in one file", Lucide.Download,
            trailing = { BnButton("Save", if (busy) null else ({ saveTo.launch("BadNotes backup.zip") }), height = 32.dp) })
        RowDivider()
        SettingsRow("Restore from a backup", "Adds the notes in it; notes already here stay as they are", Lucide.RotateCcw,
            trailing = { BnButton("Choose…", if (busy) null else ({ restoreFrom.launch(arrayOf("application/zip", "application/octet-stream")) }), height = 32.dp) })
    }
}

@Composable
private fun AboutSettings() {
    val context = LocalContext.current
    val c = BnTheme.colors
    val version = remember {
        runCatching {
            val i = context.packageManager.getPackageInfo(context.packageName, 0)
            "v${i.versionName} (${androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(i)})"
        }.getOrNull().orEmpty()
    }
    Group(null) {
        SettingsRow("BadNotes", version, Lucide.Info)
    }
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        BnLogo(22.dp)
        Spacer(Modifier.width(8.dp))
        Text("Handwritten notes, on this device", style = BnType.caption.copy(color = c.muted))
    }
}

/** Settings › Tags: rename, recolour or delete a tag everywhere. */
@Composable
fun ManageTagsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = BnTheme.colors
    LaunchedEffect(Unit) { NoteTags.load(context) }
    val book by NoteTags.book.collectAsState()
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    fun update(change: (TagBook) -> TagBook) { scope.launch { NoteTags.update(context, change) } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        com.badnotes.ink.ui.components.BnPopoverCard(Modifier.width(420.dp), padding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tags", Modifier.weight(1f), style = BnType.title.copy(color = c.text, fontSize = 22.sp))
                BnIconButton(Lucide.X, "Close", onDismiss, size = 32.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (book.colors.isEmpty()) "No tags yet. Hold a note › Tags to add one." else "Tap a dot for the next colour.",
                style = BnType.caption.copy(color = c.muted),
            )
            Spacer(Modifier.height(10.dp))
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                for ((tag, color) in book.colors) {
                    val n = book.count(tag)
                    val next = TagBook.PALETTE[(TagBook.PALETTE.indexOf(color) + 1).mod(TagBook.PALETTE.size)]
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.clip(CircleShape).clickable(onClickLabel = "Change colour") { update { it.recolor(tag, next) } }.padding(4.dp)) { TagDot(color, 16.dp) }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tag, style = BnType.body.copy(color = c.text))
                            Text("$n note${if (n == 1) "" else "s"}", style = BnType.caption.copy(color = c.muted))
                        }
                        BnIconButton(Lucide.PencilLine, "Rename", { renaming = tag })
                        BnIconButton(Lucide.Trash2, "Delete", { deleting = tag }, tint = c.danger)
                    }
                }
            }
        }
    }
    renaming?.let { tag ->
        var text by remember(tag) { mutableStateOf(tag) }
        com.badnotes.ink.ui.components.BnDialog(
            visible = true, title = "Rename “$tag”", onDismiss = { renaming = null },
            actions = listOf(
                com.badnotes.ink.ui.components.BnDialogAction("Cancel") { renaming = null },
                com.badnotes.ink.ui.components.BnDialogAction("Rename", primary = true) { renaming = null; update { it.renameTag(tag, text) } },
            ),
        ) { BnTextField(text, { text = it }, Modifier.fillMaxWidth(), autofocus = true) }
    }
    deleting?.let { tag ->
        val n = book.count(tag)
        com.badnotes.ink.ui.components.BnDialog(
            visible = true, title = "Delete “$tag”?", onDismiss = { deleting = null },
            message = if (n == 0) "No notes have it." else "It comes off $n note${if (n == 1) "" else "s"}; the notes stay.",
            actions = listOf(
                com.badnotes.ink.ui.components.BnDialogAction("Cancel") { deleting = null },
                com.badnotes.ink.ui.components.BnDialogAction("Delete", primary = true, destructive = true) { deleting = null; update { it.deleteTag(tag) } },
            ),
        )
    }
}
