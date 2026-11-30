package com.badnotes.ink.ui.editor

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.viewmodel.compose.viewModel
import com.badnotes.ink.render.InkCanvasView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun EditorScreen(noteId: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val vm: EditorViewModel = viewModel(
        key = noteId,
        factory = EditorViewModel.Factory(context.applicationContext as Application, noteId),
    )
    val ui by vm.ui.collectAsState()

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (val s = ui) {
            EditorUi.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            is EditorUi.Failed -> Column(Modifier.align(Alignment.Center)) {
                Text("Could not open note: ${s.message}")
                TextButton(onClick = onBack) { Text("Back") }
            }
            is EditorUi.Ready -> ReadyEditor(vm, s.session, onBack)
        }
    }
}

@Composable
private fun ReadyEditor(vm: EditorViewModel, session: EditorSession, onBack: () -> Unit) {
    val context = LocalContext.current
    val tools by vm.tools.collectAsState()
    val canUndo by session.editor.canUndo.collectAsState()
    val canRedo by session.editor.canRedo.collectAsState()
    val selection by session.editor.selection.collectAsState()
    val saving by session.editor.saving.collectAsState()
    val recognized by vm.recognized.collectAsState()
    var zoom by remember { mutableIntStateOf(100) }
    var pageLabel by remember { mutableStateOf("") }
    var labelTick by remember { mutableIntStateOf(0) }
    var labelVisible by remember { mutableStateOf(false) }
    // Page label shows while scrolling/zooming and fades a moment after it stops.
    LaunchedEffect(labelTick) {
        if (labelTick == 0) return@LaunchedEffect
        labelVisible = true
        delay(1200)
        labelVisible = false
    }
    var menu by remember { mutableStateOf(false) }
    var lowLatency by remember { mutableStateOf(com.badnotes.ink.render.LowLatencySupport.isUserEnabled(context)) }
    var showHud by remember { mutableStateOf(true) } // on while we diagnose devices
    var reference by remember { mutableStateOf<Uri?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.insertImage(uri)
    }
    val pickReference = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) reference = uri
    }

    // Adaptive quality listens to the UI window's frames while the editor is open.
    DisposableEffect(session) {
        (context as? Activity)?.window?.let { session.quality.track(it) }
        onDispose { session.quality.setTracking(false) }
    }

    LaunchedEffect(tools) { session.view?.toolState = tools }
    LaunchedEffect(selection) { session.view?.showSelection(selection) }

    Column(Modifier.fillMaxSize()) {
        // ---------- top bar ----------
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Text(
                    session.doc.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                )
                if (saving) Text("Saving…", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                TextButton(onClick = { session.view?.toggleZoom() }) {
                    Text("$zoom%", style = MaterialTheme.typography.labelLarge)
                }
                IconButton(onClick = session.editor::undo, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                IconButton(onClick = session.editor::redo, enabled = canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Insert image") }, onClick = {
                            menu = false
                            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        })
                        DropdownMenuItem(text = { Text("Reference image (side panel)") }, onClick = {
                            menu = false
                            pickReference.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        })
                        DropdownMenuItem(
                            text = { Text(if (tools.fingerDraws) "Finger drawing: on" else "Finger drawing: off") },
                            onClick = { vm.tools.value = tools.copy(fingerDraws = !tools.fingerDraws); menu = false },
                        )
                        DropdownMenuItem(
                            text = { Text(if (lowLatency) "Low-latency pen: on" else "Low-latency pen: off") },
                            onClick = {
                                lowLatency = !lowLatency
                                com.badnotes.ink.render.LowLatencySupport.setUserEnabled(context, lowLatency)
                                menu = false
                                scope.launch { snackbar.showSnackbar("Reopen the note to apply") }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (showHud) "Hide performance HUD" else "Show performance HUD") },
                            onClick = { showHud = !showHud; menu = false },
                        )
                    }
                }
            }
        }

        // ---------- canvas (+ optional reference panel) ----------
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        InkCanvasView(ctx, session.doc, session.editor, session.scene, session.viewport, session.quality).also { v ->
                            v.toolState = vm.tools.value
                            v.onZoomChanged = { zoom = it }
                            v.onViewportMoved = { page, total ->
                                pageLabel = "$page / $total"
                                labelTick++
                            }
                            v.onStylusDetected = {
                                scope.launch { snackbar.showSnackbar("Pen detected. One finger still writes; turn off Finger drawing in ⋮ to scroll with one finger.") }
                            }
                            v.onShapeSnapped = { kind -> scope.launch { snackbar.showSnackbar("Snapped to $kind") } }
                            v.onBackendFallback = {
                                scope.launch { snackbar.showSnackbar("Switched to compatibility rendering. Reopen this note if ink still doesn't show.") }
                            }
                            session.view = v
                        }
                    },
                    onRelease = { v ->
                        if (session.view === v) session.view = null
                        v.release()
                    },
                )

                selection?.let { sel ->
                    SelectionBar(
                        count = sel.items.size,
                        onToText = { vm.recognize(sel.items) },
                        onDelete = session.editor::deleteSelection,
                        onDone = session.editor::clearSelection,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                    )
                }
                if (showHud) PerfHud(session, Modifier.align(Alignment.TopStart).padding(8.dp))
                androidx.compose.animation.AnimatedVisibility(
                    visible = labelVisible,
                    enter = androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.fadeOut(),
                    modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(16.dp),
                ) {
                    Text(
                        pageLabel,
                        Modifier.background(Color(0xB3202124), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp))

                ToolPalette(
                    state = tools,
                    onChange = { vm.tools.value = it },
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp),
                )
            }
            reference?.let { uri ->
                ReferencePanel(uri, onClose = { reference = null }, modifier = Modifier.weight(0.6f).fillMaxHeight())
            }
        }
    }

    recognized?.let { state ->
        AlertDialog(
            onDismissRequest = vm::dismissRecognition,
            title = { Text("Handwriting → text") },
            text = {
                when (state) {
                    EditorViewModel.RecognitionState.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.padding(end = 16.dp))
                        Text("Recognising (first time downloads the model)…")
                    }
                    is EditorViewModel.RecognitionState.Done -> Column {
                        Text(state.candidates.first(), style = MaterialTheme.typography.headlineSmall)
                        if (state.candidates.size > 1) {
                            Text(
                                "Also: " + state.candidates.drop(1).take(3).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = Color.Gray,
                            )
                        }
                    }
                    is EditorViewModel.RecognitionState.Error -> Text(state.message)
                }
            },
            confirmButton = {
                if (state is EditorViewModel.RecognitionState.Done) {
                    TextButton(onClick = {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        cm.setPrimaryClip(ClipData.newPlainText("text", state.candidates.first()))
                        vm.dismissRecognition()
                    }) { Text("Copy") }
                } else {
                    TextButton(onClick = vm::dismissRecognition) { Text("Close") }
                }
            },
        )
    }
}

@Composable
private fun PerfHud(session: EditorSession, modifier: Modifier) {
    var text by remember { mutableStateOf("") }
    LaunchedEffect(session) {
        while (true) {
            val v = session.view
            val hz = v?.display?.refreshRate ?: 0f
            text = "display %.0f Hz · scene %.1f ms · quality %s\n".format(hz, session.quality.lastRenderMs, session.quality.level.name) +
                com.badnotes.ink.render.InkStats.summary()
            delay(300)
        }
    }
    Text(
        text,
        modifier.background(Color(0xCC000000), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
        color = Color.White,
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
    )
}
