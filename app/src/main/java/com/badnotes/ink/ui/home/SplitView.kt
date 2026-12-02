package com.badnotes.ink.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.badnotes.ink.data.NoteInfo
import com.badnotes.ink.data.NoteRepository

/** Picks a note to open beside the one open (Split View); [exclude] is that one. */
@Composable
fun NotePickerDialog(exclude: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var notes by remember { mutableStateOf<List<NoteInfo>?>(null) }
    LaunchedEffect(Unit) { notes = NoteRepository(context).list().filter { it.id != exclude }.sortedByDescending { it.updated } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open beside this note") },
        text = {
            val list = notes
            when {
                list == null -> Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                list.isEmpty() -> Text("No other notes yet.")
                else -> LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(list, key = { it.id }) { n ->
                        Column(Modifier.fillMaxWidth().clickable { onPick(n.id) }.padding(vertical = 10.dp, horizontal = 4.dp)) {
                            Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Text("${n.pageCount} pages${if (n.isPdf) " · PDF" else ""}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * Two things side by side (Split View): [start] and [end], with a handle between them that
 * drags to share the width (from a fifth to four fifths each side).
 */
@Composable
fun SplitPanes(start: @Composable () -> Unit, end: @Composable () -> Unit) {
    var fraction by remember { mutableFloatStateOf(0.5f) }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val total = with(density) { maxWidth.toPx() }
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(fraction).fillMaxHeight()) { start() }
            Box(
                Modifier.width(12.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceVariant)
                    .pointerInput(total) {
                        detectHorizontalDragGestures { change, dx ->
                            change.consume()
                            fraction = (fraction + dx / total).coerceIn(0.2f, 0.8f)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Column {
                    repeat(3) {
                        Box(Modifier.size(4.dp).background(Color.Gray, RoundedCornerShape(2.dp)))
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
            Box(Modifier.weight(1f - fraction).fillMaxHeight()) { end() }
        }
    }
}
