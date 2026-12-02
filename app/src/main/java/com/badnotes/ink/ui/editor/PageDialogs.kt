package com.badnotes.ink.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.badnotes.ink.engine.NoteEditor
import com.badnotes.ink.model.Page

/** "Save as My Template" (BadNotes): a name, and whether what's written on the page comes too. */
@Composable
fun SaveTemplateDialog(initial: String, onSave: (name: String, withInk: Boolean) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    var withInk by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save as template") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }, placeholder = { Text("Weekly planner") })
                Choice("Keep what's written on it", withInk) { withInk = true }
                Choice("Only the paper (colour and lines)", !withInk) { withInk = false }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name.trim(), withInk) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * "Delete Specific Items" (BadNotes): the kinds of things on the page, none ticked; Delete takes
 * away every one of the ticked kinds, in one undo step. Can also act on every page.
 */
@Composable
fun DeleteSpecificDialog(editor: NoteEditor, page: Page, onEmpty: () -> Unit, onDone: () -> Unit) {
    var allPages by remember { mutableStateOf(false) }
    val pages = if (allPages) editor.doc.pages else listOf(page)
    val kinds = remember(allPages) { editor.kindsOn(pages) }
    var ticked by remember { mutableStateOf(emptySet<NoteEditor.ItemKind>()) }
    LaunchedEffect(Unit) { if (editor.kindsOn(listOf(page)).isEmpty() && editor.kindsOn(editor.doc.pages).isEmpty()) onEmpty() }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Delete specific items") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(!allPages, onClick = { allPages = false; ticked = emptySet() }, label = { Text("This page") }, modifier = Modifier.padding(end = 8.dp))
                    FilterChip(allPages, onClick = { allPages = true; ticked = emptySet() }, label = { Text("All pages") })
                }
                if (kinds.isEmpty()) {
                    Text("Nothing on this page", color = Color.Gray, modifier = Modifier.padding(top = 12.dp))
                }
                for (k in kinds) {
                    val on = k in ticked
                    Row(
                        Modifier.fillMaxWidth().clickable { ticked = if (on) ticked - k else ticked + k },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(on, onCheckedChange = { ticked = if (it) ticked + k else ticked - k })
                        Text(k.label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ticked.isNotEmpty(), onClick = { editor.deleteKinds(pages, ticked); onDone() }) {
                Text("Delete", color = if (ticked.isNotEmpty()) Color(0xFFD93025) else Color.Gray)
            }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}
