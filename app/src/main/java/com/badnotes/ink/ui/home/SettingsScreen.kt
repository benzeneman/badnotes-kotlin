package com.badnotes.ink.ui.home

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.badnotes.ink.data.AppPrefs
import com.badnotes.ink.data.AutoBackup
import com.badnotes.ink.data.Backup
import com.badnotes.ink.data.NoteTags
import com.badnotes.ink.data.NoteVersions
import com.badnotes.ink.data.TagBook
import com.badnotes.ink.data.Trash
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnCard
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnSegment
import com.badnotes.ink.ui.components.BnSegmented
import com.badnotes.ink.ui.components.BnTextField
import com.badnotes.ink.ui.components.BnToggle
import com.badnotes.ink.ui.editor.TagDot
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.onboarding.FeatureTour
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One part of the settings: a page of its own on a phone, a pane beside the side list on a tablet. */
private enum class Part(val title: String, val caption: String?, val icon: ImageVector, val badge: Color) {
    Pro("BadNotes Pro", "Pay once. Yours forever.", Lucide.Sparkles, Color(0xFFF2A900)),
    Account("Account & Sync", "Cloud sync with Google Drive", Lucide.Cloud, Color(0xFF32ADE6)),
    General("General", "Theme, motion, home and tags", Lucide.Palette, Color(0xFF5E5CE6)),
    Writing("Writing", "Pen, palm, fingers and search", Lucide.Pencil, Color(0xFFFF9500)),
    Editor("Editor", "Toolbar, pages and new notebooks", Lucide.LayoutGrid, Color(0xFF34C759)),
    Storage("Storage", "Trash, sizes and cache", Lucide.HardDrive, Color(0xFF8E8E93)),
    Security("Security", "App lock and screenshots", Lucide.Lock, Color(0xFFFF3B30)),
    Backup("Backup & restore", "Automatic backups and export", Lucide.Archive, Color(0xFF0A84FF)),
    About("About", null, Lucide.Info, Color(0xFF8E8E93)),
}

/** The side list's sections (a gap between each). */
private val Sections = listOf(
    listOf(Part.Pro, Part.Account),
    listOf(Part.General, Part.Writing, Part.Editor, Part.Storage, Part.Security),
    listOf(Part.Backup, Part.About),
)

private val TourBadge = Color(0xFFFF2D55)

/**
 * Settings: a side list and the chosen part (tablet), or a list of parts that open as pages
 * (phone). [start] opens a part straight away by name ("writing", "backup"…), e.g. from the
 * profile menu.
 */
@Composable
fun SettingsScreen(onBack: () -> Unit, onTrash: () -> Unit, start: String? = null, header: (@Composable () -> Unit)? = null) {
    val c = BnTheme.colors
    val asked = remember(start) { Part.entries.firstOrNull { it.name.equals(start, ignoreCase = true) } }
    var chosen by rememberSaveable { mutableStateOf(asked ?: Part.Pro) }
    var openPart by rememberSaveable { mutableStateOf(asked) }
    var tour by remember { mutableStateOf(false) }
    var about by remember { mutableStateOf(false) }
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
                    Column(Modifier.width(260.dp).verticalScroll(rememberScrollState()).padding(bottom = HomeChrome.bottomRoom)) {
                        Text("Settings", Modifier.padding(start = 4.dp), style = BnType.display.copy(color = c.text))
                        Spacer(Modifier.height(18.dp))
                        for (section in Sections) {
                            for (p in section) NavItem(p.title, p.icon, p.badge, p == chosen) { chosen = p }
                            Spacer(Modifier.height(14.dp))
                        }
                        NavItem("Feature tour", Lucide.Sparkles, TourBadge, false) { tour = true }
                    }
                    Spacer(Modifier.width(36.dp))
                    // a quick crossfade between parts: nothing slides, nothing is drawn twice for long
                    AnimatedContent(
                        chosen, Modifier.weight(1f),
                        transitionSpec = { fadeIn(tween(BnMotion.NORMAL, easing = BnMotion.Ease)) togetherWith fadeOut(tween(BnMotion.FAST)) using null },
                        label = "part",
                    ) { part ->
                        Column(
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).widthIn(max = 720.dp)
                                .padding(top = 8.dp, bottom = HomeChrome.bottomRoom).navigationBarsPadding(),
                        ) {
                            PaneTitle(part.title, part.caption)
                            PartBody(part, onTrash) { about = true }
                        }
                    }
                }
            }
        } else {
            val side = if (w > 720.dp + margin * 2) (w - 720.dp) / 2 else margin
            // a part slides in from the right, the list comes back from the left
            AnimatedContent(
                openPart,
                transitionSpec = {
                    val dir = if (targetState != null) 1 else -1
                    (fadeIn(tween(BnMotion.NORMAL, easing = BnMotion.Ease)) + slideInHorizontally(tween(BnMotion.NORMAL + 40, easing = BnMotion.Ease)) { it / 4 * dir }) togetherWith
                        (fadeOut(tween(BnMotion.FAST)) + slideOutHorizontally(tween(BnMotion.NORMAL, easing = BnMotion.Ease)) { -it / 8 * dir }) using null
                },
                label = "settings",
            ) { p ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = side).padding(bottom = HomeChrome.bottomRoom).navigationBarsPadding()) {
                    if (p == null) {
                        TopBar(onBack, header)
                        Text("Settings", Modifier.padding(start = 4.dp), style = BnType.display.copy(color = c.text))
                        for (section in Sections) {
                            Group(null) {
                                for ((i, part) in section.withIndex()) {
                                    if (i > 0) RowDivider(inset = 58.dp)
                                    NavRow(part.title, part.icon, part.badge, value = if (part == Part.About) AppInfo.info else null) {
                                        if (part == Part.About) about = true else openPart = part
                                    }
                                }
                            }
                        }
                        Group(null) { NavRow("Feature tour", Lucide.Sparkles, TourBadge) { tour = true } }
                    } else {
                        Row(
                            Modifier.padding(top = 14.dp, bottom = 10.dp).height(40.dp).clip(RoundedCornerShape(BnRadius.control))
                                .clickable { openPart = null }.padding(start = 2.dp, end = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Lucide.ChevronLeft, null, Modifier.size(22.dp), tint = c.accent)
                            Text("Settings", style = BnType.bodyLarge.copy(color = c.accent))
                        }
                        Text(p.title, Modifier.padding(start = 4.dp), style = BnType.display.copy(color = c.text))
                        if (p.caption != null) Text(p.caption, Modifier.padding(start = 4.dp, top = 4.dp), style = BnType.caption.copy(color = c.muted))
                        PartBody(p, onTrash) { about = true }
                    }
                }
            }
        }
    }
    if (tour) FeatureTour { tour = false }
    AppInfoDialog(about) { about = false }
}

@Composable
private fun TopBar(onBack: () -> Unit, header: (@Composable () -> Unit)?) {
    val c = BnTheme.colors
    Row(Modifier.padding(top = 26.dp, bottom = 22.dp).height(44.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BnIconButton(Lucide.ChevronLeft, "Back", onBack)
        Spacer(Modifier.width(6.dp))
        // the home header (search, cloud, profile) stays on Settings
        if (header != null) Box(Modifier.weight(1f)) { header() }
        else {
            BnLogo(30.dp)
            Spacer(Modifier.width(10.dp))
            Text("BadNotes", style = BnType.title.copy(color = c.text, letterSpacing = (-0.3).sp))
        }
    }
}

/** A part's coloured square with its white line icon. */
@Composable
private fun Badge(icon: ImageVector, color: Color, size: Dp = 28.dp) {
    Box(Modifier.size(size).background(color, RoundedCornerShape(size * 0.27f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.58f), tint = Color.White)
    }
}

/** One entry of the side list: 44 dp, the badge and the name, tinted when chosen. */
@Composable
private fun NavItem(label: String, icon: ImageVector, badge: Color, selected: Boolean, onTap: () -> Unit) {
    val c = BnTheme.colors
    val bg by animateColorAsState(if (selected) c.accentTint else c.accentTint.copy(alpha = 0f), BnMotion.fast(), label = "nav")
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(BnRadius.control)).background(bg).clickable(onClick = onTap).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(icon, badge)
        Spacer(Modifier.width(12.dp))
        Text(
            label, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = BnType.bodyLarge.copy(color = if (selected) c.accentStrong else c.text, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
        )
    }
}

@Composable
private fun PaneTitle(title: String, caption: String?) {
    val c = BnTheme.colors
    Text(title, style = BnType.display.copy(fontSize = 24.sp, color = c.text, letterSpacing = (-0.5).sp))
    if (caption != null) Text(caption, Modifier.padding(top = 4.dp), style = BnType.caption.copy(color = c.muted))
}

/** A labelled card of rows (the label small and muted above it), with an optional note under it. */
@Composable
private fun Group(label: String?, footer: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = BnTheme.colors
    if (label != null) {
        Text(
            label.uppercase(), Modifier.padding(start = 16.dp, top = 22.dp, bottom = 7.dp),
            style = BnType.micro.copy(color = c.muted, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
        )
    } else Spacer(Modifier.height(18.dp))
    BnCard(Modifier.fillMaxWidth(), content = content)
    if (footer != null) {
        Text(footer, Modifier.padding(start = 16.dp, top = 7.dp, end = 16.dp), style = BnType.caption.copy(color = c.muted, lineHeight = 1.4.em))
    }
}

@Composable
private fun RowDivider(inset: Dp = 16.dp) {
    Box(Modifier.padding(start = inset).fillMaxWidth().height(1.dp).background(BnTheme.colors.divider))
}

/** A row that opens something: the badge, the name, a muted value and a chevron. */
@Composable
private fun NavRow(title: String, icon: ImageVector, badge: Color, value: String? = null, onTap: () -> Unit) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onTap).heightIn(min = 52.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(icon, badge)
        Spacer(Modifier.width(16.dp))
        Text(title, Modifier.weight(1f), style = BnType.bodyLarge.copy(color = c.text))
        if (value != null) Text(value, Modifier.padding(start = 12.dp), style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
        Spacer(Modifier.width(6.dp))
        Icon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = c.faint)
    }
}

/** A settings row: title and a muted line under it, something at the right, an optional chevron. */
@Composable
private fun SettingsRow(
    title: String, subtitle: String? = null, value: String? = null,
    chevron: Boolean = false, trailing: (@Composable () -> Unit)? = null, onTap: (() -> Unit)? = null,
) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().then(if (onTap != null) Modifier.clickable(onClick = onTap) else Modifier)
            .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = BnType.bodyLarge.copy(color = c.text))
            if (!subtitle.isNullOrEmpty()) Text(subtitle, Modifier.padding(top = 2.dp), style = BnType.caption.copy(color = c.muted, lineHeight = 1.35.em))
        }
        if (value != null) Text(value, Modifier.padding(start = 12.dp), style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
        if (chevron) { Spacer(Modifier.width(6.dp)); Icon(Lucide.ChevronRight, null, Modifier.size(16.dp), tint = c.faint) }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, value: Boolean, onChanged: (Boolean) -> Unit) {
    SettingsRow(title, subtitle, trailing = { BnToggle(value, onChanged) }, onTap = { onChanged(!value) })
}

/** A choice between a few: at the right of the row when there's room, otherwise under it. */
@Composable
private fun <T> SegmentRow(
    title: String, subtitle: String?, segments: List<BnSegment<T>>, selected: T, onChanged: (T) -> Unit,
    extra: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val segW = (segments.size * 84).dp
        if (maxWidth >= 300.dp + segW && extra == null) {
            SettingsRow(title, subtitle, trailing = { BnSegmented(segments, selected, onChanged, Modifier.width(segW)) })
        } else Column {
            SettingsRow(title, subtitle, trailing = extra)
            BnSegmented(segments, selected, onChanged, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp).widthIn(max = 460.dp).fillMaxWidth())
        }
    }
}

private fun prefs(c: Context, name: String) = c.getSharedPreferences(name, Context.MODE_PRIVATE)

@Composable
private fun PartBody(part: Part, onTrash: () -> Unit, onAbout: () -> Unit) {
    when (part) {
        Part.Pro -> com.badnotes.ink.ui.pro.ProSettings()
        Part.Account -> AccountSettings()
        Part.General -> GeneralSettings()
        Part.Writing -> WritingSettings()
        Part.Editor -> EditorSettings()
        Part.Storage -> StorageSettings(onTrash)
        Part.Security -> SecuritySettings()
        Part.Backup -> BackupSettings()
        Part.About -> AboutSettings(onAbout)
    }
}

/**
 * Settings › Account & Sync: Google Drive sync (the app's folder in the user's Drive, see SyncEngine.ROOT_NAME).
 * Only the small status pieces below read the sync's state, so progress never redraws the rest.
 */
@Composable
private fun AccountSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = BnTheme.colors
    val email by com.badnotes.ink.sync.CloudSync.email.collectAsState()
    val status by com.badnotes.ink.sync.CloudSync.status.collectAsState()
    val auto by com.badnotes.ink.sync.CloudSync.auto.collectAsState()
    val background by com.badnotes.ink.sync.CloudSync.background.collectAsState()
    val wifiOnly by com.badnotes.ink.sync.CloudSync.wifiOnly.collectAsState()
    val recordings by com.badnotes.ink.sync.CloudSync.recordings.collectAsState()
    var signing by remember { mutableStateOf(false) }
    var signInError by remember { mutableStateOf<String?>(null) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var usage by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var copied by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(email) { usage = if (email != null) com.badnotes.ink.sync.CloudSync.usage(context) else null }
    val googleScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        scope.launch {
            val out = com.badnotes.ink.sync.CloudSync.finishSignIn(context, r.data)
            signing = false
            signInError = (out as? com.badnotes.ink.sync.CloudSync.SignIn.Failed)?.message
        }
    }
    fun signIn() {
        if (signing) return
        signing = true
        signInError = null
        scope.launch {
            val out = com.badnotes.ink.sync.CloudSync.beginSignIn(context)
            if (out is com.badnotes.ink.sync.CloudSync.SignIn.NeedsUi) {
                val opened = runCatching { googleScreen.launch(androidx.activity.result.IntentSenderRequest.Builder(out.intent).build()) }.isSuccess
                if (!opened) { signing = false; signInError = "Could not open Google sign-in" }
            } else {
                signing = false
                signInError = (out as? com.badnotes.ink.sync.CloudSync.SignIn.Failed)?.message
            }
        }
    }
    // "Sign in with Google" from the profile menu or the cloud panel
    LaunchedEffect(SignInRequest.pending) {
        if (SignInRequest.pending) {
            SignInRequest.pending = false
            if (email == null || status.state == com.badnotes.ink.sync.CloudSync.State.SIGN_IN) signIn()
        }
    }
    val running = status.state == com.badnotes.ink.sync.CloudSync.State.SYNCING
    Group(
        "Google Drive",
        footer = "Synced to the BadNotes folder in your own Google Drive: notebooks, whiteboards, quick notes, " +
            "folders, tags, favorites, bookmarks, locks, pictures, PDFs and version history. " +
            "Settings like the theme or app lock stay on each device.",
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(if (email != null) c.accentTint else c.sunkenSoft, CircleShape), contentAlignment = Alignment.Center) {
                val e = email
                if (e != null) Text(e.take(1).uppercase(), style = BnType.bodyLarge.copy(color = c.accentStrong, fontWeight = FontWeight.SemiBold))
                else Icon(Lucide.CloudOff, null, Modifier.size(20.dp), tint = c.text2)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(email ?: "Not syncing", maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.bodyLarge.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                Text(
                    if (email != null) "Google Drive" else "Notes are kept on this device",
                    Modifier.padding(top = 2.dp), style = BnType.caption.copy(color = c.muted),
                )
            }
            Spacer(Modifier.width(12.dp))
            if (email == null) BnButton(if (signing) "Signing in…" else "Sign in with Google", if (signing) null else ({ signIn() }), kind = BnButtonKind.Primary, height = 34.dp)
            else BnButton("Sign out", { confirmSignOut = true }, height = 34.dp)
        }
        signInError?.let {
            RowDivider()
            Text(it, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = BnType.caption.copy(color = c.danger, lineHeight = 1.35.em))
        }
        if (email != null) {
            RowDivider()
            SyncNowRow(status)
            if (status.error != null && !running) {
                RowDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Lucide.CircleAlert, null, Modifier.size(18.dp), tint = c.danger)
                    Spacer(Modifier.width(10.dp))
                    Text(status.error.orEmpty(), Modifier.weight(1f), style = BnType.caption.copy(color = c.danger, lineHeight = 1.35.em))
                    Spacer(Modifier.width(10.dp))
                    if (status.state == com.badnotes.ink.sync.CloudSync.State.SIGN_IN) BnButton("Sign in", if (signing) null else ({ signIn() }), kind = BnButtonKind.Primary, height = 34.dp)
                    else BnButton("Retry", { com.badnotes.ink.sync.CloudSync.syncNow(context) }, height = 34.dp)
                }
            }
        }
    }
    if (email != null) {
        Group("Automatic sync", footer = "Never on low battery. Sync now always works, on any connection.") {
            SwitchRow(
                "Automatic sync after changes", "About 10 seconds after you stop writing, at least every 2 minutes while you write, and right away when you leave a note or the app.",
                auto,
            ) { com.badnotes.ink.sync.CloudSync.setAuto(context, it) }
            RowDivider()
            SwitchRow(
                "Sync in background", "Every 30 minutes while the app is closed, so other devices' changes are here when you open it. Skipped on battery saver.",
                background,
            ) { com.badnotes.ink.sync.CloudSync.setBackground(context, it) }
            RowDivider()
            SwitchRow("Wi-Fi only", "Automatic and background sync wait for Wi-Fi.", wifiOnly) { com.badnotes.ink.sync.CloudSync.setWifiOnly(context, it) }
            RowDivider()
            SwitchRow("Sync recordings", "Sound recorded with notes. Uses more data and Drive space.", recordings) { com.badnotes.ink.sync.CloudSync.setRecordings(context, it) }
        }
        Group("Cloud usage") {
            val u = usage
            SettingsRow(
                "Google Drive space", "Shared with Gmail and Google Photos",
                value = when {
                    u == null -> "…"
                    u.second <= 0 -> "${sizeLabel(u.first)} used"
                    else -> "${sizeLabel((u.second - u.first).coerceAtLeast(0))} free of ${sizeLabel(u.second)}"
                },
            )
        }
    }
    // developer diagnostics: only in test builds (-PdevTools=true), never in the Play bundle
    if (com.badnotes.ink.BuildConfig.DEV_TOOLS) Group("Diagnostics", footer = if (copied) "Copied. It has no passwords, tokens or note names." else "What the last syncs did, to send if something looks wrong.") {
        SettingsRow("Sync log", "The last 20 entries", trailing = {
            BnButton("View", {
                scope.launch { log = withContext(Dispatchers.IO) { com.badnotes.ink.sync.SyncLog.last(20) } }
            }, height = 34.dp)
        })
        RowDivider()
        SettingsRow("Copy sync log", null, trailing = {
            BnButton("Copy", {
                scope.launch {
                    val text = withContext(Dispatchers.IO) { com.badnotes.ink.sync.SyncLog.text() }
                    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("BadNotes sync log", text))
                    copied = true
                }
            }, height = 34.dp)
        })
    }
    if (com.badnotes.ink.BuildConfig.DEV_TOOLS) com.badnotes.ink.ui.components.BnDialog(
        visible = log != null, title = "Sync log", onDismiss = { log = null }, width = 560.dp,
        actions = listOf(com.badnotes.ink.ui.components.BnDialogAction("Close") { log = null }),
    ) {
        val lines = log.orEmpty()
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(12.dp)).background(c.sunkenSoft).verticalScroll(rememberScrollState()).padding(12.dp)) {
            if (lines.isEmpty()) Text("Nothing yet.", style = BnType.caption.copy(color = c.muted))
            for (l in lines) {
                Text(
                    l, Modifier.padding(vertical = 3.dp),
                    style = BnType.caption.copy(color = c.text2, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp),
                )
            }
        }
    }
    com.badnotes.ink.ui.components.BnDialog(
        visible = confirmSignOut, title = "Sign out of Google Drive?", onDismiss = { confirmSignOut = false }, icon = Lucide.CloudOff,
        message = "Sync stops. Every note stays on this device, and what is on Google Drive stays there.",
        actions = listOf(
            com.badnotes.ink.ui.components.BnDialogAction("Cancel") { confirmSignOut = false },
            com.badnotes.ink.ui.components.BnDialogAction("Sign out", primary = true, destructive = true) {
                confirmSignOut = false
                scope.launch { com.badnotes.ink.sync.CloudSync.signOut(context) }
            },
        ),
    )
}

/** Sync now, with the last sync time or the live progress (its own small piece of UI). */
@Composable
private fun SyncNowRow(status: com.badnotes.ink.sync.CloudSync.Status) {
    val context = LocalContext.current
    val c = BnTheme.colors
    val running = status.state == com.badnotes.ink.sync.CloudSync.State.SYNCING
    val p = status.progress
    val subtitle = when {
        running -> listOfNotNull(status.line.ifEmpty { "Syncing…" }, p?.title?.takeIf { it.isNotEmpty() && p?.phase != com.badnotes.ink.sync.SyncProgress.Phase.OTHER }, p?.bytesLine?.takeIf { it.isNotEmpty() }).joinToString(" · ")
        status.waiting != null -> status.waiting
        status.lastSync > 0 -> "Last synced " + android.text.format.DateUtils.getRelativeTimeSpanString(
            status.lastSync, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
        ) + (if (status.line.isNotEmpty()) ". ${status.line}" else "")
        else -> "Not synced yet"
    }
    SettingsRow("Sync now", subtitle, trailing = {
        if (running) BnButton("Cancel", { com.badnotes.ink.sync.CloudSync.cancel() }, height = 34.dp)
        else BnButton("Sync now", { com.badnotes.ink.sync.CloudSync.syncNow(context) }, kind = BnButtonKind.Primary, height = 34.dp)
    })
    val f = p?.fraction ?: -1f
    if (running && f >= 0f) {
        Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(c.sunkenSoft)) {
            Box(Modifier.fillMaxWidth(f).height(4.dp).clip(CircleShape).background(c.accent))
        }
    }
}

@Composable
private fun GeneralSettings() {
    val context = LocalContext.current
    val theme by AppPrefs.theme.collectAsState()
    val keep by AppPrefs.keepVersions.collectAsState()
    val showBoard by HomeView.showBoard.collectAsState()
    val reduceMotion by AppPrefs.reduceMotion.collectAsState()
    var tags by remember { mutableStateOf(false) }
    Group("Appearance") {
        SegmentRow(
            "Theme", null,
            listOf(BnSegment(AppPrefs.THEME_AUTO, "System"), BnSegment(AppPrefs.THEME_LIGHT, "Light"), BnSegment(AppPrefs.THEME_DARK, "Dark")),
            theme, { AppPrefs.setTheme(context, it) },
        )
        RowDivider()
        SwitchRow("Reduce motion", "Menus, panels and pages appear without fading or sliding", reduceMotion) {
            AppPrefs.set(context, "reduceMotion", AppPrefs.reduceMotion, it)
        }
    }
    Group("Home") {
        SwitchRow("Quick notes board", "Beside your notebooks on the desk", showBoard) { HomeView.setShowBoard(context, it) }
        RowDivider()
        SettingsRow("Tags", "Rename, recolour or delete", chevron = true) { tags = true }
    }
    Group("Version history", footer = "Kept on this device: every copy from the last day, one a day for a week, then one a week for a month.") {
        // keeping versions is BadNotes Pro (what's kept stays viewable)
        val pro by com.badnotes.ink.pro.Pro.isPro.collectAsState()
        SwitchRow("Keep versions", "A copy when you close a changed note, and every 2 hours", keep && pro) { on ->
            if (!on || com.badnotes.ink.pro.Pro.require(com.badnotes.ink.pro.ProFeature.VERSIONS)) AppPrefs.setKeepVersions(context, on)
        }
    }
    if (tags) ManageTagsDialog { tags = false }
}

@Composable
private fun WritingSettings() {
    val context = LocalContext.current
    var lowLatency by remember { mutableStateOf(com.badnotes.ink.render.LowLatencySupport.isUserEnabled(context)) }
    var eraserBack by remember { mutableStateOf(prefs(context, "eraser").getBoolean("back", false)) }
    var pinText by remember { mutableStateOf(prefs(context, "sizes").getBoolean("pintext", false)) }
    val curve by AppPrefs.pressureCurve.collectAsState()
    val curveY by AppPrefs.curveY.collectAsState()
    val button by AppPrefs.stylusButton.collectAsState()
    val palm by AppPrefs.palmRejection.collectAsState()
    val finger by AppPrefs.fingerDrawing.collectAsState()
    val autoFinger by AppPrefs.autoFingerOff.collectAsState()
    val hideFinger by AppPrefs.hideFingerToggle.collectAsState()
    val gamma = remember(curve, curveY) { AppPrefs.curveGamma() }
    Group("Pen", footer = "The curve applies to pens that respond to pressure: fountain pen, brush and pencil.") {
        SegmentRow(
            "Pressure curve", "How hard to press for a thick line",
            listOf(
                BnSegment(AppPrefs.CURVE_LIGHT, "Light"), BnSegment(AppPrefs.CURVE_NORMAL, "Normal"),
                BnSegment(AppPrefs.CURVE_FIRM, "Firm"), BnSegment(AppPrefs.CURVE_CUSTOM, "Custom"),
            ),
            curve, { AppPrefs.set(context, "pressureCurve", AppPrefs.pressureCurve, it) },
        ) { CurvePreview(gamma) }
        if (curve == AppPrefs.CURVE_CUSTOM) {
            com.badnotes.ink.ui.components.BnSlider(
                curveY, { AppPrefs.curveY.value = it },
                Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                label = "Half pressure draws", valueLabel = "${(curveY * 100).toInt()}%", range = .1f..0.9f,
                onChangeEnd = { AppPrefs.set(context, "curveY", AppPrefs.curveY, it) },
            )
        }
        RowDivider()
        SegmentRow(
            "Pen button", "Hold the side button to",
            listOf(BnSegment(AppPrefs.BUTTON_ERASE, "Erase"), BnSegment(AppPrefs.BUTTON_LASSO, "Lasso"), BnSegment(AppPrefs.BUTTON_HIGHLIGHT, "Highlight")),
            button, { AppPrefs.set(context, "stylusButton", AppPrefs.stylusButton, it) },
        )
        RowDivider()
        SwitchRow("Low-latency ink", "Turn off if lines flicker. Applies when a note reopens.", lowLatency) {
            lowLatency = it; com.badnotes.ink.render.LowLatencySupport.setUserEnabled(context, it)
        }
    }
    Group("Hand and fingers") {
        SwitchRow("Palm rejection", "Ignore your hand while the pen writes", palm) {
            AppPrefs.set(context, "palmRejection", AppPrefs.palmRejection, it)
        }
        RowDivider()
        SwitchRow("Draw with a finger", "One finger writes, two scroll", finger) {
            AppPrefs.set(context, "fingerDrawing", AppPrefs.fingerDrawing, it)
        }
        RowDivider()
        SwitchRow("Fingers scroll once a pen is used", "Finger drawing turns off when a pen touches the screen", autoFinger) {
            AppPrefs.set(context, "autoFingerOff", AppPrefs.autoFingerOff, it)
        }
        RowDivider()
        SwitchRow("Hide the finger drawing switch", "From the note's toolbar and menu", hideFinger) {
            AppPrefs.set(context, "hideFingerToggle", AppPrefs.hideFingerToggle, it)
        }
    }
    Group("Tools") {
        SwitchRow("Back to the pen after erasing", "The eraser switches back when you lift", eraserBack) {
            eraserBack = it; prefs(context, "eraser").edit().putBoolean("back", it).apply()
        }
        RowDivider()
        SwitchRow("Keep the text tool", "Stays chosen after you place a box", pinText) {
            pinText = it; prefs(context, "sizes").edit().putBoolean("pintext", it).apply()
        }
    }
    var languages by remember { mutableStateOf(false) }
    val langs = remember(languages) { com.badnotes.ink.search.HandwritingLanguages.chosen(context) }
    Group("Search") {
        SettingsRow(
            "Handwriting languages", "What search reads your writing as",
            value = langs.joinToString(", ") { it.uppercase(java.util.Locale.ROOT) }, chevron = true,
        ) { languages = true }
    }
    if (languages) HandwritingLanguagesCard { languages = false }
}

/** The pressure curve, pressure across and ink weight up (y = x^gamma). */
@Composable
private fun CurvePreview(gamma: Float) {
    val c = BnTheme.colors
    val line = c.accent
    val grid = c.hairline
    androidx.compose.foundation.Canvas(Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(c.desk)) {
        val w = size.width
        val h = size.height
        drawLine(grid, androidx.compose.ui.geometry.Offset(0f, h), androidx.compose.ui.geometry.Offset(w, 0f), 1.dp.toPx())
        val path = androidx.compose.ui.graphics.Path()
        for (i in 0..24) {
            val x = i / 24f
            val y = Math.pow(x.toDouble(), gamma.toDouble()).toFloat()
            if (i == 0) path.moveTo(x * w, h - y * h) else path.lineTo(x * w, h - y * h)
        }
        drawPath(path, line, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
    }
}

@Composable
private fun EditorSettings() {
    val context = LocalContext.current
    var edge by remember { mutableStateOf(com.badnotes.ink.ui.editor.ToolbarPrefs.edge(context)) }
    var horizontal by remember { mutableStateOf(com.badnotes.ink.ui.editor.EditorPrefs.horizontal(context)) }
    val invert by AppPrefs.invertPages.collectAsState()
    val inFullscreen by AppPrefs.toolbarInFullscreen.collectAsState()
    val askName by AppPrefs.askName.collectAsState()
    val clearBoard by AppPrefs.autoClearBoard.collectAsState()
    val rememberLast by AppPrefs.rememberNewNotebook.collectAsState()
    val coverName by AppPrefs.coverNameDefault.collectAsState()
    val start = remember { com.badnotes.ink.ui.editor.TemplatePrefs.load(context) }
    var size by remember { mutableStateOf(start.size) }
    var landscape by remember { mutableStateOf(start.landscape) }
    Group("Toolbar") {
        SegmentRow(
            "Position", "You can also drag the toolbar to an edge",
            listOf(
                BnSegment(com.badnotes.ink.ui.editor.EDGE_DEFAULT, "Auto"), BnSegment(com.badnotes.ink.ui.editor.EDGE_TOP, "Top"),
                BnSegment(com.badnotes.ink.ui.editor.EDGE_RIGHT, "Right"), BnSegment(com.badnotes.ink.ui.editor.EDGE_BOTTOM, "Bottom"),
                BnSegment(com.badnotes.ink.ui.editor.EDGE_LEFT, "Left"),
            ),
            edge, { edge = it; com.badnotes.ink.ui.editor.ToolbarPrefs.save(context, it, com.badnotes.ink.ui.editor.ToolbarPrefs.along(context)) },
        )
        RowDivider()
        SwitchRow("Show in full screen", "Off: full screen shows only the page", inFullscreen) {
            AppPrefs.set(context, "toolbarInFullscreen", AppPrefs.toolbarInFullscreen, it)
        }
    }
    Group("Pages") {
        SegmentRow(
            "Pages go", "For notes that haven't chosen",
            listOf(BnSegment(false, "Top to bottom"), BnSegment(true, "Side by side")),
            horizontal, { horizontal = it; com.badnotes.ink.ui.editor.EditorPrefs.setHorizontal(context, it) },
        )
        RowDivider()
        SwitchRow("Dark pages in dark mode", "White pages turn dark and ink turns light", invert) {
            AppPrefs.setInvertPages(context, it)
        }
    }
    Group("New notes and whiteboards") {
        SwitchRow("Ask for a name", "When a new notebook opens", askName) {
            AppPrefs.set(context, "askName", AppPrefs.askName, it)
        }
        RowDivider()
        SwitchRow("Clear whiteboards on exit", "Each whiteboard starts empty next time", clearBoard) {
            AppPrefs.set(context, "autoClearBoard", AppPrefs.autoClearBoard, it)
        }
    }
    Group("New notebooks", footer = "Off: each new notebook starts with the same paper (set it with Set as default in the paper panel) and the size above.") {
        SegmentRow(
            "Page size", null, listOf("A4", "A5", "Letter").map { BnSegment(it, it) }, size,
            { size = it; com.badnotes.ink.ui.editor.TemplatePrefs.setSize(context, it) },
        )
        RowDivider()
        SegmentRow(
            "Orientation", null, listOf(BnSegment(false, "Portrait"), BnSegment(true, "Landscape")), landscape,
            { landscape = it; com.badnotes.ink.ui.editor.TemplatePrefs.setLandscape(context, it) },
        )
        RowDivider()
        SwitchRow("Name on the cover", "New notebooks show their name on the cover", coverName) {
            AppPrefs.set(context, "coverNameDefault", AppPrefs.coverNameDefault, it)
        }
        RowDivider()
        SwitchRow("Start like the last one", "Paper, size and colours as the last notebook you made", rememberLast) {
            AppPrefs.set(context, "rememberNewNotebook", AppPrefs.rememberNewNotebook, it)
        }
    }
}

@Composable
private fun StorageSettings(onTrash: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val trash by Trash.entries.collectAsState()
    val trashDays by AppPrefs.trashDays.collectAsState()
    var versionsBytes by remember { mutableLongStateOf(-1L) }
    var notesBytes by remember { mutableStateOf<List<Pair<String, Long>>?>(null) }
    var cacheBytes by remember { mutableLongStateOf(-1L) }
    var sizes by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        Trash.load(context)
        versionsBytes = NoteVersions.totalBytes(context)
        cacheBytes = TempFiles.bytes(context)
        notesBytes = withContext(Dispatchers.IO) {
            runCatching { com.badnotes.ink.data.NoteRepository(context).list() }.getOrDefault(emptyList())
                .map { n -> n.title to (n.thumb.parentFile?.walk()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L) }
                .sortedByDescending { it.second }
        }
    }
    Group("Notes", footer = "Notes in the Trash longer than this are deleted for good.") {
        SettingsRow(
            "Trash", if (trashDays <= 0) "Deleted notes stay until you empty it" else "Deleted notes stay for $trashDays days",
            value = if (trash.isEmpty()) "Empty" else "${trash.size}", chevron = true, onTap = onTrash,
        )
        RowDivider()
        SegmentRow(
            "Keep deleted notes", null,
            listOf(BnSegment(7, "7 days"), BnSegment(30, "30 days"), BnSegment(90, "90 days"), BnSegment(0, "Always")),
            trashDays, { AppPrefs.set(context, "trashDays", AppPrefs.trashDays, it) },
        )
        RowDivider()
        SettingsRow("Kept versions", "Earlier copies of your notes", value = if (versionsBytes < 0) "…" else sizeLabel(versionsBytes))
        RowDivider()
        SettingsRow(
            "Notebook sizes", "The space each notebook takes",
            value = notesBytes?.let { list -> sizeLabel(list.sumOf { it.second }) } ?: "…", chevron = true,
        ) { if (notesBytes != null) sizes = true }
    }
    Group("Cache", footer = "Exported files waiting to be shared and other temporary files. Your notes stay.") {
        SettingsRow(
            "Temporary files", null, value = if (cacheBytes < 0) "…" else sizeLabel(cacheBytes),
            trailing = { BnButton("Clear", if (cacheBytes > 0) ({ clearing = true }) else null, height = 34.dp) },
        )
    }
    if (sizes) notesBytes?.let { list ->
        HomeDialog({ sizes = false }, width = 460.dp, padding = 20.dp) { close ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                DialogTitle("Notebook sizes", Modifier.weight(1f), size = 20, icon = Lucide.HardDrive)
                RoundClose({ close {} })
            }
            Spacer(Modifier.height(12.dp))
            if (list.isEmpty()) Text("No notebooks yet.", style = BnType.body.copy(color = BnTheme.colors.muted))
            for ((title, bytes) in list) {
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = BnTheme.colors.text))
                    Text(sizeLabel(bytes), Modifier.padding(start = 12.dp), style = BnType.body.copy(color = BnTheme.colors.muted, fontWeight = FontWeight.Normal))
                }
            }
        }
    }
    com.badnotes.ink.ui.components.BnDialog(
        visible = clearing, title = "Clear temporary files?", onDismiss = { clearing = false }, icon = Lucide.Trash2,
        message = "Frees ${sizeLabel(cacheBytes.coerceAtLeast(0))}. Notes, pictures and recordings aren't touched.",
        actions = listOf(
            com.badnotes.ink.ui.components.BnDialogAction("Cancel") { clearing = false },
            com.badnotes.ink.ui.components.BnDialogAction("Clear", primary = true) {
                clearing = false
                scope.launch { TempFiles.clear(context); cacheBytes = TempFiles.bytes(context) }
            },
        ),
    )
}

/**
 * The app's cache folder: files made for sharing, staging left by an import or restore that
 * stopped. Clearing skips the clipboard's pictures ("clip": a copied picture may still be pasted)
 * and anything touched in the last few minutes (an export or import under way).
 */
private object TempFiles {
    private const val RECENT_MS = 5 * 60_000L

    private fun clearable(c: Context): List<java.io.File> {
        val now = System.currentTimeMillis()
        return c.cacheDir.listFiles().orEmpty().filter { f ->
            f.name != "clip" && f.walk().all { now - it.lastModified() > RECENT_MS }
        }
    }

    suspend fun bytes(c: Context): Long = withContext(Dispatchers.IO) {
        clearable(c).sumOf { f -> f.walk().sumOf { if (it.isFile) it.length() else 0L } }
    }

    suspend fun clear(c: Context) = withContext(Dispatchers.IO) {
        for (f in clearable(c)) f.deleteRecursively()
    }
}

private fun sizeLabel(b: Long): String = when {
    b < 1024 * 1024 -> "${(b / 1024).coerceAtLeast(if (b > 0) 1 else 0)} KB"
    b < 1024L * 1024 * 1024 -> String.format(java.util.Locale.ENGLISH, "%.1f MB", b / 1048576.0)
    else -> String.format(java.util.Locale.ENGLISH, "%.2f GB", b / 1073741824.0)
}

/** Settings › Security: the app lock and screenshots. */
@Composable
private fun SecuritySettings() {
    val context = LocalContext.current
    val lock by AppPrefs.appLock.collectAsState()
    val after by AppPrefs.lockAfter.collectAsState()
    val block by AppPrefs.blockScreenshots.collectAsState()
    var note by remember { mutableStateOf<String?>(null) }
    Group("App lock", footer = note ?: "Notes and folders with their own password still ask for it.") {
        SwitchRow("Lock BadNotes", "Fingerprint, face or screen lock to open the app", lock) { on ->
            when {
                !on -> { note = null; AppPrefs.set(context, "appLock", AppPrefs.appLock, false) }
                !deviceSecure(context) -> { note = "Set a screen lock in Android's settings first." }
                // checked once here, so the lock can't shut you out on this device
                else -> askToUnlock(
                    context,
                    onOk = { note = null; AppPrefs.set(context, "appLock", AppPrefs.appLock, true) },
                    onError = { note = it },
                )
            }
        }
        if (lock) {
            RowDivider()
            SegmentRow(
                "Lock after", "Time away from the app",
                listOf(BnSegment(0, "Immediately"), BnSegment(60, "1 min"), BnSegment(300, "5 min")),
                after, { AppPrefs.set(context, "lockAfter", AppPrefs.lockAfter, it) },
            )
        }
    }
    Group("Privacy", footer = "Screenshots, screen recordings and screen sharing show BadNotes black, and so does Recents.") {
        SwitchRow("Block screenshots", null, block) { AppPrefs.set(context, "blockScreenshots", AppPrefs.blockScreenshots, it) }
    }
}

@Composable
private fun BackupSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var autoStatus by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val every by AppPrefs.backupEvery.collectAsState()
    val keep by AppPrefs.backupKeep.collectAsState()
    val autoFiles by AutoBackup.files.collectAsState()
    val exportFormat by AppPrefs.exportFormat.collectAsState()
    val exportPaper by AppPrefs.exportPaper.collectAsState()
    LaunchedEffect(Unit) { AutoBackup.refresh(context) }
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
            status = runCatching { Backup.restore(context, uri) { com.badnotes.ink.pro.Pro.mayAdd(context, it) } }
                .fold({ restoredLine(it) }, { "Could not restore: ${it.message}" })
            busy = false
        }
    }
    val where = "Android/data/${context.packageName}/files/Backups"
    Group("Automatic backups", footer = autoStatus ?: "Kept on this device in $where, checked when you open the app. Uninstalling the app removes them; for a copy elsewhere, save a backup below.") {
        SegmentRow(
            "Back up", null, listOf(BnSegment(0, "Off"), BnSegment(1, "Daily"), BnSegment(7, "Weekly")), every,
            {
                AppPrefs.set(context, "backupEvery", AppPrefs.backupEvery, it)
                if (it > 0) scope.launch { AutoBackup.runIfDue(context) }
            },
        )
        RowDivider()
        SegmentRow(
            "Keep", "The newest ones; older ones are deleted", listOf(BnSegment(3, "3"), BnSegment(5, "5"), BnSegment(10, "10")), keep,
            { AppPrefs.set(context, "backupKeep", AppPrefs.backupKeep, it) },
        )
        RowDivider()
        SettingsRow(
            "Back up now", autoFiles.firstOrNull()?.let { "Last: ${AutoBackup.label(it)}" } ?: "No backups yet",
            trailing = {
                BnButton("Back up", if (busy) null else ({
                    scope.launch {
                        busy = true
                        autoStatus = runCatching { AutoBackup.backUpNow(context) }
                            .fold({ "Backed up $it note${if (it == 1) "" else "s"}" }, { "Could not back up: ${it.message}" })
                        busy = false
                    }
                }), kind = BnButtonKind.Primary, height = 34.dp)
            },
        )
        for (f in autoFiles) {
            RowDivider()
            SettingsRow(
                AutoBackup.label(f), sizeLabel(f.length()),
                trailing = {
                    BnButton("Restore", if (busy) null else ({
                        scope.launch {
                            busy = true
                            autoStatus = runCatching { Backup.restore(context, android.net.Uri.fromFile(f)) { com.badnotes.ink.pro.Pro.mayAdd(context, it) } }
                                .fold({ restoredLine(it) }, { "Could not restore: ${it.message}" })
                            busy = false
                        }
                    }), height = 34.dp)
                },
            )
        }
    }
    Group("Backup file", footer = status ?: "Restoring adds the notes in the backup; notes already here stay as they are.") {
        SettingsRow(
            "Save a backup", "One zip file with every note, picture, PDF and recording",
            trailing = { BnButton("Save", if (busy) null else ({ saveTo.launch("BadNotes backup.zip") }), kind = BnButtonKind.Primary, height = 34.dp) },
        )
        RowDivider()
        SettingsRow(
            "Restore from a backup", "Adds the notes in it; notes already here stay",
            trailing = { BnButton("Choose…", if (busy) null else ({ restoreFrom.launch(arrayOf("application/zip", "application/octet-stream")) }), height = 34.dp) },
        )
    }
    Group("Export", footer = "What Share and Export starts with; you can still change it there.") {
        SegmentRow(
            "Format", null, listOf(BnSegment(AppPrefs.EXPORT_PDF, "PDF"), BnSegment(AppPrefs.EXPORT_PNG, "PNG")), exportFormat,
            { AppPrefs.set(context, "exportFormat", AppPrefs.exportFormat, it) },
        )
        RowDivider()
        SwitchRow("Include page paper", "Lines, grids and the page colour", exportPaper) {
            AppPrefs.set(context, "exportPaper", AppPrefs.exportPaper, it)
        }
    }
}

/** Settings › About: BadNotes, its version, and the about card (privacy policy, terms). */
@Composable
private fun AboutSettings(onAbout: () -> Unit) {
    Group(null) {
        SettingsRow("BadNotes", "Version and privacy policy", value = AppInfo.info, chevron = true, onTap = onAbout)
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
        com.badnotes.ink.ui.components.BnFrostedCard(Modifier.width(420.dp), padding = androidx.compose.foundation.layout.PaddingValues(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DialogTitle("Tags", Modifier.weight(1f), size = 22, icon = Lucide.Tag)
                RoundClose(onDismiss)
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
            visible = true, title = "Rename “$tag”", onDismiss = { renaming = null }, icon = Lucide.Tag,
            actions = listOf(
                com.badnotes.ink.ui.components.BnDialogAction("Cancel") { renaming = null },
                com.badnotes.ink.ui.components.BnDialogAction("Rename", primary = true) { renaming = null; update { it.renameTag(tag, text) } },
            ),
        ) { BnTextField(text, { text = it }, Modifier.fillMaxWidth(), autofocus = true) }
    }
    deleting?.let { tag ->
        val n = book.count(tag)
        com.badnotes.ink.ui.components.BnDialog(
            visible = true, title = "Delete “$tag”?", onDismiss = { deleting = null }, icon = Lucide.Trash2, iconDestructive = true,
            message = if (n == 0) "No notes have it." else "It comes off $n note${if (n == 1) "" else "s"}; the notes stay.",
            actions = listOf(
                com.badnotes.ink.ui.components.BnDialogAction("Cancel") { deleting = null },
                com.badnotes.ink.ui.components.BnDialogAction("Delete", primary = true, destructive = true) { deleting = null; update { it.deleteTag(tag) } },
            ),
        )
    }
}

/** What a backup restore did: the notes added, or -1 when the free limits stopped it (the paywall says which). */
private fun restoredLine(n: Int): String =
    if (n < 0) "Not restored: these notes need BadNotes Pro" else "$n note${if (n == 1) "" else "s"} restored"
