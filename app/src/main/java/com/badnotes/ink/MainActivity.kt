package com.badnotes.ink

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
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

    override fun onStop() { super.onStop(); com.badnotes.ink.data.NoteLocks.away() }

    override fun onStart() { super.onStart(); com.badnotes.ink.data.NoteLocks.back() }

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
                if (current == null) {
                    HomeScreen(onOpen = { openNote = it; splitNote = null })
                } else {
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
            runCatching { NoteRepository(this@MainActivity).let { r -> r.importAny(uri, r.titleOf(uri) ?: "Opened PDF") } }
                .onSuccess { incoming.value = it }
        }
    }
}
