package com.badnotes.ink.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.PictureAsPdf
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.badnotes.ink.data.NoteInfo
import com.badnotes.ink.data.NoteRepository
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val repo = remember { NoteRepository(context) }
    val scope = rememberCoroutineScope()
    var notes by remember { mutableStateOf<List<NoteInfo>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var toDelete by remember { mutableStateOf<NoteInfo?>(null) }
    var newNotebook by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { notes = repo.list() }

    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val name = uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".pdf") ?: "PDF"
            runCatching { repo.importAny(uri, name) }
                .onSuccess(onOpen)
                .onFailure { error = "Could not open this file: ${it.message}" }
            busy = false
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("BadNotes Ink") }) },
        floatingActionButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ExtendedFloatingActionButton(
                    text = { Text("Import") },
                    icon = { Icon(Icons.Outlined.PictureAsPdf, null) },
                    onClick = { pickPdf.launch(arrayOf("application/pdf", "application/zip", "application/octet-stream")) },
                    containerColor = MaterialTheme.colorScheme.surface,
                )
                ExtendedFloatingActionButton(
                    text = { Text("New notebook") },
                    icon = { Icon(Icons.AutoMirrored.Outlined.NoteAdd, null) },
                    onClick = { newNotebook = true },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val list = notes
            when {
                list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                list.isEmpty() -> Text(
                    "No notes yet.\nStart a notebook or import a PDF.",
                    Modifier.align(Alignment.Center),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(160.dp),
                    contentPadding = PaddingValues(16.dp, 16.dp, 16.dp, 120.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(list, key = { it.id }) { note ->
                        Column(
                            Modifier.combinedClickable(
                                onClick = { onOpen(note.id) },
                                onLongClick = { toDelete = note },
                            ),
                        ) {
                            Surface(
                                Modifier.fillMaxWidth().aspectRatio(0.72f).shadow(3.dp, RoundedCornerShape(6.dp)),
                                shape = RoundedCornerShape(6.dp),
                                color = Color.White,
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(note.thumb)
                                        .memoryCacheKey("${note.id}-${note.updated}")
                                        .build(),
                                    contentDescription = note.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (note.isPdf) {
                                    Box(
                                        Modifier.size(width = 30.dp, height = 16.dp)
                                            .background(Color(0xFFD93025), RoundedCornerShape(3.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) { Text("PDF", color = Color.White, style = MaterialTheme.typography.labelSmall) }
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(note.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            }
                            Text(
                                "${note.pageCount} pages · ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(note.updated))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                            )
                            // Tape quiz's revision plan: this note is due to be revised.
                            if (com.badnotes.ink.engine.QuizStore.isDue(context, note.id)) Text(
                                "Time to revise", style = MaterialTheme.typography.labelSmall, color = Color(0xFFD93025),
                            )
                        }
                    }
                }
            }
            if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
    }

    if (newNotebook) {
        val start = remember { com.badnotes.ink.ui.editor.TemplatePrefs.load(context) }
        com.badnotes.ink.ui.editor.TemplateSheet(
            current = start.paper,
            newNotebook = true,
            repo = repo,
            onApply = { choice ->
                newNotebook = false
                scope.launch {
                    val n = (notes?.size ?: 0) + 1
                    val (w, h) = (com.badnotes.ink.model.PaperKind.sizes[choice.size] ?: (595f to 842f))
                        .let { if (choice.landscape) it.second to it.first else it }
                    runCatching { repo.createBlank("Notebook $n", paper = choice.paper, w = w.toDouble(), h = h.toDouble()) }
                        .onSuccess(onOpen)
                        .onFailure { error = "Could not create the notebook: ${it.message}" }
                }
            },
            onDismiss = { newNotebook = false },
        )
    }

    error?.let { msg ->
        AlertDialog(
            onDismissRequest = { error = null },
            confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
            text = { Text(msg) },
        )
    }
    toDelete?.let { note ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete \"${note.title}\"?") },
            text = { Text("This removes the note and its ink from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        repo.delete(note.id)
                        notes = repo.list()
                    }
                    toDelete = null
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } },
        )
    }
}
