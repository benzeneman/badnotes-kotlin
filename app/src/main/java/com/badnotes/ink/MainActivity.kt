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
import androidx.compose.runtime.mutableStateOf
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.pending(this)?.let { report ->
            CrashLog.show(this, report) { recreate() }
            return
        }
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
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
                val current = openNote
                if (current == null) {
                    HomeScreen(onOpen = { openNote = it })
                } else {
                    BackHandler { openNote = null }
                    EditorScreen(noteId = current, onBack = { openNote = null })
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
            runCatching { NoteRepository(this@MainActivity).importPdf(uri, "Opened PDF") }
                .onSuccess { incoming.value = it }
        }
    }
}
