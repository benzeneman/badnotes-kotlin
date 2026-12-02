package com.badnotes.ink.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Starting a tape quiz: how many tapes, in order or shuffled, and picking up one left halfway
 * ([left] cards still to go), if there is one.
 */
@Composable
fun StartQuizDialog(cards: Int, left: Int?, onStart: (shuffle: Boolean) -> Unit, onResume: () -> Unit, onDismiss: () -> Unit) {
    var shuffle by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tape Quiz") },
        text = {
            Column {
                Text(
                    "Everything under tape is covered, then asked one at a time like flashcards: try to remember it, " +
                        "Reveal, then say if you knew it. What you didn't know comes round again at the end.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("$cards tape${if (cards == 1) "" else "s"} in this note", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.fillMaxWidth().clickable { shuffle = !shuffle }.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Shuffle", Modifier.weight(1f))
                    Switch(shuffle, onCheckedChange = { shuffle = it })
                }
                if (left != null) Text(
                    "You stopped a quiz here with $left still to go.",
                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = Color.Gray,
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (left != null) TextButton(onClick = onResume) { Text("Pick up ($left left)") }
                TextButton(onClick = { onStart(shuffle) }) { Text(if (left != null) "Start over" else "Start") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The quiz's controls, under the page: end, how far, then Reveal, or Again / Knew it. */
@Composable
fun TapeQuizBar(done: Int, total: Int, revealed: Boolean, onReveal: () -> Unit, onAnswer: (knewIt: Boolean) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(24.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, "End quiz") }
                Text("${minOf(done + 1, total)} / $total", style = MaterialTheme.typography.labelLarge)
                if (revealed) {
                    OutlinedButton(onClick = { onAnswer(false) }) { Text("Again") }
                    Button(onClick = { onAnswer(true) }) { Text("Knew it") }
                } else Button(onClick = onReveal) { Text("Reveal") }
            }
            LinearProgressIndicator(
                progress = { if (total == 0) 0f else done / total.toFloat() },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}
