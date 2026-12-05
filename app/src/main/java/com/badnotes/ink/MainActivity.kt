package com.badnotes.ink

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.ui.editor.EditorScreen
import com.badnotes.ink.ui.home.HomeScreen
import com.badnotes.ink.ui.theme.BadNotesTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** A note to open that arrived from outside (PDF shared/opened from another app). */
    private val incoming = MutableStateFlow<String?>(null)

    override fun onStop() {
        super.onStop()
        com.badnotes.ink.data.NoteLocks.away()
        com.badnotes.ink.data.AppLock.away(isChangingConfigurations)
        // Cloud sync when the app goes to the background
        if (!isChangingConfigurations) com.badnotes.ink.sync.CloudSync.onBackground(applicationContext)
    }

    override fun onStart() {
        super.onStart()
        com.badnotes.ink.data.NoteLocks.back()
        com.badnotes.ink.data.AppLock.back()
        // Settings › Backup & restore › Automatic backups: a quick date check, the backup in the background
        (application as? BadNotesApp)?.appScope?.launch { com.badnotes.ink.data.AutoBackup.runIfDue(applicationContext) }
        com.badnotes.ink.sync.CloudSync.onForeground(applicationContext)
        com.badnotes.ink.pro.Pro.onForeground(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.pending(this)?.let { report ->
            CrashLog.show(this, report) { recreate() }
            return
        }
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        com.badnotes.ink.model.TextFonts.assets = applicationContext.assets
        com.badnotes.ink.data.AppPrefs.load(applicationContext)
        com.badnotes.ink.data.NoteLocks.loadNow(applicationContext)
        com.badnotes.ink.data.AppLock.launch()
        // Settings › Security: no screenshots (FLAG_SECURE) and, with the app lock, a blank Recents card; applied live
        lifecycleScope.launch {
            kotlinx.coroutines.flow.combine(com.badnotes.ink.data.AppPrefs.blockScreenshots, com.badnotes.ink.data.AppPrefs.appLock) { b, l -> b to l }
                .collect { (block, lock) ->
                    if (block) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!lock && !block)
                }
        }
        setContent {
            BadNotesTheme {
                var openNote by rememberSaveable { mutableStateOf<String?>(null) }
                val fromIntent by incoming.collectAsState()
                LaunchedEffect(fromIntent) {
                    fromIntent?.let {
                        openNote = it
                        incoming.value = null
                    }
                }
                // Split View: a second note open beside the first
                var splitNote by rememberSaveable { mutableStateOf<String?>(null) }
                var picking by rememberSaveable { mutableStateOf(false) }
                // bumped to open the same note afresh (a version was put back)
                var reopen by remember { mutableIntStateOf(0) }
                val current = openNote
                // Home stays on top of a note being opened until its first page is painted (at
                // most a moment), so there's no spinner or empty page between the two.
                var homeOver by remember { mutableStateOf(false) }
                LaunchedEffect(homeOver, current) {
                    if (!homeOver) return@LaunchedEffect
                    if (current != null) {
                        kotlinx.coroutines.withTimeoutOrNull(1500) {
                            com.badnotes.ink.ui.editor.EditorPaint.shown.first { it == current }
                        }
                    }
                    homeOver = false
                }
                Box(Modifier.fillMaxSize()) {
                if (current != null) {
                    val other = splitNote
                    BackHandler { if (other != null) splitNote = null else openNote = null }
                    if (other == null) {
                        com.badnotes.ink.ui.editor.TabbedEditor(
                            noteId = current, reopen = reopen, onBack = { openNote = null }, onSplitView = { picking = true },
                            onOpenNote = { openNote = it }, onReopen = { reopen++ },
                            // a tab dragged out to a side opens there, beside this note
                            onSplitWith = { id, left ->
                                if (id != current) {
                                    if (left) { openNote = id; splitNote = current } else splitNote = id
                                }
                            },
                        )
                    } else {
                        com.badnotes.ink.ui.home.SplitPanes(
                            start = {
                                androidx.compose.foundation.layout.Box {
                                    EditorScreen(
                                        noteId = current, onBack = { openNote = other; splitNote = null },
                                        splitOpen = true, onSplitView = { splitNote = null },
                                    )
                                    com.badnotes.ink.ui.home.NoteLockCover(current, onClose = { openNote = other; splitNote = null })
                                }
                            },
                            end = {
                                androidx.compose.foundation.layout.Box {
                                    EditorScreen(
                                        noteId = other, onBack = { splitNote = null },
                                        splitOpen = true, onSplitView = { openNote = other; splitNote = null },
                                    )
                                    // a locked note picked for Split View asks for its password in its pane
                                    com.badnotes.ink.ui.home.NoteLockCover(other, onClose = { splitNote = null })
                                }
                            },
                        )
                    }
                    if (picking) com.badnotes.ink.ui.home.NotePickerDialog(
                        exclude = current,
                        onPick = { splitNote = it; picking = false },
                        onDismiss = { picking = false },
                    )
                }
                if (current == null || homeOver) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        HomeScreen(onOpen = {
                            com.badnotes.ink.ui.editor.EditorPaint.shown.value = null
                            homeOver = true
                            openNote = it
                            splitNote = null
                        })
                        // no taps on the home while it waits to go
                        if (homeOver) Box(
                            Modifier.fillMaxSize().pointerInput(Unit) {
                                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                            },
                        )
                    }
                }
                }
                // BadNotes Pro's paywall, asked for by any gate or menu (ProPaywall.show)
                com.badnotes.ink.ui.pro.ProPaywallHost()
                // Settings › Security › App lock: over everything, the open screens kept under it
                com.badnotes.ink.ui.home.AppLockGate()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri: Uri = intent.data ?: return
        lifecycleScope.launch {
            // the free limits (BadNotes Pro): a note past them isn't made, the paywall says why
            if (!com.badnotes.ink.pro.Pro.mayImport(this@MainActivity, uri)) return@launch
            runCatching { NoteRepository(this@MainActivity).let { r -> r.importAny(uri, r.titleOf(uri) ?: "Opened PDF") } }
                .onSuccess { id -> if (com.badnotes.ink.pro.Pro.keepImported(this@MainActivity, id)) incoming.value = id }
        }
    }
}
