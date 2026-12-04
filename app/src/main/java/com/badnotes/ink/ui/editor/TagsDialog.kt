package com.badnotes.ink.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.badnotes.ink.data.NoteTags
import com.badnotes.ink.data.TagBook
import com.badnotes.ink.ui.components.BnChip
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnPopoverCard
import com.badnotes.ink.ui.components.BnTextField
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnRadius
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.launch

/** A small round dot in a tag's colour. */
@Composable
fun TagDot(color: Int, size: Dp = 8.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Color(color)))
}

/** BadNotes' Tags card: the note's tags (✕ takes one off), "Add a tag…", and suggested ones. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TagsDialog(noteId: String, title: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = BnTheme.colors
    LaunchedEffect(Unit) { NoteTags.load(context) }
    val book by NoteTags.book.collectAsState()
    var field by remember { mutableStateOf("") }
    fun update(change: (TagBook) -> TagBook) { scope.launch { NoteTags.update(context, change) } }
    fun add(name: String) { update { it.add(noteId, name) }; field = "" }
    val tags = book.tagsOf(noteId)
    val suggested = book.suggestions(noteId)
    Dialog(onDismissRequest = onDismiss) {
        com.badnotes.ink.ui.components.BnFrostedCard(Modifier.width(420.dp), padding = PaddingValues(start = 24.dp, top = 22.dp, end = 24.dp, bottom = 24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Tags · $title", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = BnType.title.copy(color = c.text, fontSize = 20.sp),
                )
                BnIconButton(Lucide.X, "Close", onDismiss, size = 32.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(16.dp))
            if (tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (t in tags) TagChip(t, book.colors[t] ?: TagBook.GREY) { update { it.remove(noteId, t) } }
                }
                Spacer(Modifier.height(14.dp))
            }
            BnTextField(
                field, { field = it }, Modifier.fillMaxWidth(), hint = "Add a tag…", autofocus = tags.isEmpty(),
                onSubmit = { add(field) }, textStyle = BnType.bodyLarge.copy(fontWeight = FontWeight.Medium),
            )
            if (suggested.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Suggested:", Modifier.align(Alignment.CenterVertically), style = BnType.caption.copy(color = c.muted))
                    for (t in suggested) BnChip(t, leading = { TagDot(book.colors[t] ?: TagBook.GREY) }, onTap = { add(t) })
                }
            }
        }
    }
}

/** A coloured tag chip with a ✕ to take it off. */
@Composable
private fun TagChip(tag: String, color: Int, onRemove: () -> Unit) {
    val col = Color(color)
    val shape = RoundedCornerShape(BnRadius.chip)
    Row(
        Modifier.height(30.dp).clip(shape).background(col.copy(alpha = 0.12f)).border(1.dp, col.copy(alpha = 0.45f), shape)
            .padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TagDot(color)
        Spacer(Modifier.width(6.dp))
        Text(tag, style = BnType.caption.copy(color = BnTheme.colors.text, fontWeight = FontWeight.SemiBold))
        Box(Modifier.clip(CircleShape).clickable(onClickLabel = "Remove $tag", onClick = onRemove).padding(4.dp)) {
            Icon(Lucide.X, null, Modifier.size(13.dp), tint = col)
        }
    }
}
