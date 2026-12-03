package com.badnotes.ink.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.badnotes.ink.ui.editor.ColorPanelBody
import com.badnotes.ink.data.Folder
import com.badnotes.ink.data.FolderStyle
import com.badnotes.ink.data.Folders
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BnIconButton
import com.badnotes.ink.ui.components.BnMenuRow
import com.badnotes.ink.ui.components.BnPathIcon
import com.badnotes.ink.ui.components.BnPopover
import com.badnotes.ink.ui.components.BnPopoverCard
import com.badnotes.ink.ui.components.BnTextField
import com.badnotes.ink.ui.components.bnAnchor
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType

/** A folder colour's three shades (BadNotes `BnFolderColor`): the folder, its front panel, the icon's ink. */
class FolderShades(val back: Color, val front: Color, val ink: Color)

/** BadNotes' preset folder colours, by key. */
val FolderColors: List<Pair<String, FolderShades>> = listOf(
    "lavender" to FolderShades(Color(0xFFCFC2F5), Color(0xFFE6DEFB), Color(0xFF5A43B8)),
    "peach" to FolderShades(Color(0xFFF2C2B1), Color(0xFFFBE3DA), Color(0xFFA9502F)),
    "mint" to FolderShades(Color(0xFFB5DDD0), Color(0xFFDCEFE9), Color(0xFF2A7660)),
    "sand" to FolderShades(Color(0xFFEBD69F), Color(0xFFF7ECCF), Color(0xFF7E611A)),
    "sky" to FolderShades(Color(0xFFB9D3F2), Color(0xFFE3EDFB), Color(0xFF2B5C9E)),
    "rose" to FolderShades(Color(0xFFEFC1D0), Color(0xFFF8DDE6), Color(0xFF9E3E5E)),
)

/** BadNotes' "Folder color" panel swatches (8 × 4: pastels, vivid, deep, greys). */
private val FolderPalette: List<Int> = listOf(
    0xFFFFD6DA, 0xFFFFE0C7, 0xFFFFF2B8, 0xFFD9F5D2, 0xFFC9F2F0, 0xFFD7E9FF, 0xFFEBDDFF, 0xFFFFDDF1,
    0xFFF14B4B, 0xFFFF8A2B, 0xFFFFC21A, 0xFF3CC85A, 0xFF2BB7C9, 0xFF3E8EF7, 0xFFAB6CF2, 0xFFF25AAE,
    0xFFB3261E, 0xFFB4501C, 0xFFB07A0C, 0xFF1E7D32, 0xFF136F7E, 0xFF2A55B8, 0xFF6B3BB0, 0xFFA0357A,
    0xFFFFFFFF, 0xFFE6E6E6, 0xFFA6A6A6, 0xFF5E5E5E, 0xFF000000,
).map { it.toInt() }

fun shadesOf(s: FolderStyle): FolderShades {
    s.custom?.let { v ->
        val col = Color(v).copy(alpha = 1f)
        val lum = 0.2126f * col.red + 0.7152f * col.green + 0.0722f * col.blue
        return FolderShades(
            col, lerp(col, Color.White, 0.55f),
            if (lum < 0.2f) lerp(col, Color.White, 0.8f) else lerp(col, Color.Black, 0.45f),
        )
    }
    return (FolderColors.firstOrNull { it.first == s.color } ?: FolderColors[0]).second
}

/** BadNotes' folder icons: key, label, 24×24 path. */
val FolderIcons: List<Triple<String, String, String>> = listOf(
    Triple("book", "Book", "M4 5a2 2 0 0 1 2-2h13v16H6a2 2 0 0 0-2 2zM4 19V5M8 7h7"),
    Triple("flask", "Science", "M9 3h6M10 3v6l-5 9a2 2 0 0 0 2 3h10a2 2 0 0 0 2-3l-5-9V3M7.5 15h9"),
    Triple("calc", "Maths", "M6 3h12v18H6zM9 7h6M9 12h.01M12 12h.01M15 12h.01M9 16h.01M12 16h.01M15 16h.01"),
    Triple("work", "Work", "M3 8h18v11H3zM9 8V5h6v3M3 13h18"),
    Triple("heart", "Heart", "M12 20s-8-5-8-11a4.5 4.5 0 0 1 8-2.5A4.5 4.5 0 0 1 20 9c0 6-8 11-8 11z"),
    Triple("plane", "Travel", "M2 13l20-8-6 16-4-6-6-2zM12 15l4-4"),
    Triple("music", "Music", "M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0a3 3 0 1 1 6 0M20 16a3 3 0 1 1-6 0a3 3 0 1 1 6 0"),
    Triple("code", "Code", "M8 7l-5 5 5 5M16 7l5 5-5 5M14 4l-4 16"),
    Triple("palette", "Art", "M12 3a9 9 0 1 0 0 18c1.5 0 2-1 2-2s-1-2 0-3 2 0 3 0a4 4 0 0 0 4-4c0-5-4-9-9-9zM7.5 11h.01M10 7h.01M15 7h.01"),
    Triple("cap", "Study", "M2 9l10-5 10 5-10 5zM6 11v5c3 2 9 2 12 0v-5M22 9v6"),
    Triple("pen", "Writing", "M4 20l1-5L16 4l4 4L9 19zM14 6l4 4"),
    Triple("star", "Star", "M12 4l2.5 5.2 5.5.8-4 3.9.9 5.6L12 16.9 7.1 19.5l.9-5.6-4-3.9 5.5-.8z"),
    Triple("home", "Home", "M4 11l8-7 8 7v9a1 1 0 0 1-1 1h-4v-6h-6v6H5a1 1 0 0 1-1-1z"),
    Triple("camera", "Photos", "M4 8h3l2-3h6l2 3h3v11H4zM8.5 13a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0"),
    Triple("leaf", "Nature", "M5 19c0-9 6-14 15-14 0 9-5 15-14 15zM5 19l8-8"),
    Triple("globe", "World", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18"),
)

fun folderIconPath(key: String?) = FolderIcons.firstOrNull { it.first == key }?.third

/** BadNotes' folder tile: a tab, the back, up to two pages peeking out, and the front with name and count. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderTile(
    name: String, count: String, style: FolderStyle, peeks: Int, height: Dp,
    modifier: Modifier = Modifier, onTap: (() -> Unit)? = null, onLongPress: (() -> Unit)? = null,
    peekColors: List<Color> = emptyList(), selected: Boolean = false,
) {
    val s = shadesOf(style)
    val icon = folderIconPath(style.icon)
    val c = BnTheme.colors
    val colors = peekColors.ifEmpty { List(peeks.coerceAtMost(2)) { Color.White } }.take(2)
    Box(
        modifier.fillMaxWidth().height(height)
            .then(if (selected) Modifier.border(2.dp, c.desk, RoundedCornerShape(14.dp)).border(4.dp, c.accent, RoundedCornerShape(16.dp)) else Modifier)
            .then(if (onTap != null || onLongPress != null) Modifier.combinedClickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = { onTap?.invoke() }, onLongClick = onLongPress) else Modifier),
    ) {
        Box(Modifier.size(64.dp, 20.dp).background(s.back, RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp)))
        Box(Modifier.padding(top = 12.dp).fillMaxSize().background(s.back, RoundedCornerShape(topEnd = 12.dp, bottomStart = 12.dp, bottomEnd = 12.dp)))
        val n = colors.size
        for (i in 0 until n) {
            val left = if (n == 1) 40.dp else listOf(26.dp, 64.dp)[i]
            val angle = if (n == 1) -4f else listOf(-7f, 5f)[i]
            val peek = RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 5.dp, bottomEnd = 5.dp)
            Box(
                Modifier.offset(x = left, y = 18.dp).size(36.dp, 48.dp).rotate(angle)
                    .shadow(2.dp, peek, ambientColor = Color(0x1F000000), spotColor = Color(0x1F000000))
                    .background(colors[i], peek),
            )
        }
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().height(56.dp)
                .shadow(6.dp, RoundedCornerShape(12.dp), ambientColor = Color(0x0D000000), spotColor = Color(0x0D000000))
                .background(s.front, RoundedCornerShape(12.dp))
                .drawBehind { drawLine(Color(0xB3FFFFFF), androidx.compose.ui.geometry.Offset(12.dp.toPx(), 0.5f), androidx.compose.ui.geometry.Offset(size.width - 12.dp.toPx(), 0.5f), 1.dp.toPx()) }
                .padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            Text(name, Modifier.padding(end = if (icon == null) 0.dp else 30.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = Color(0xFF1C1C1E), fontWeight = FontWeight.SemiBold))
            Text(count, maxLines = 1, style = BnType.caption.copy(color = Color(0xFF6B6B70)))
        }
        if (icon != null) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 16.dp).size(28.dp)
                    .background(Color(0xA6FFFFFF), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) { BnPathIcon(icon, s.ink, size = 16.dp, stroke = 2f) }
        }
    }
}

/** A small folder for titles and rows. */
@Composable
fun FolderGlyph(style: FolderStyle, size: Dp = 52.dp, height: Dp? = null) {
    val s = shadesOf(style)
    val icon = folderIconPath(style.icon)
    val w = size
    val h = height ?: (w * 0.78f)
    // the parts as tall as on a folder 0.78 of its width, at most (BadNotes `FolderGlyph`)
    val k = minOf(h, w * 0.78f)
    Box(Modifier.size(w, h)) {
        Box(Modifier.size(w * 0.42f, k * 0.3f).background(s.back, RoundedCornerShape(topStart = w * 0.1f, topEnd = w * 0.1f)))
        Box(Modifier.padding(top = k * 0.16f).fillMaxSize().background(s.back, RoundedCornerShape(w * 0.12f)))
        Box(Modifier.padding(top = k * 0.42f).fillMaxSize().background(s.front, RoundedCornerShape(w * 0.12f)), contentAlignment = Alignment.Center) {
            if (icon != null) BnPathIcon(icon, s.ink, size = k * 0.3f, stroke = 2f)
        }
    }
}

/** BadNotes' New folder / Edit folder card: a live preview, the name, the colour and the icon. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FolderDialog(
    editing: Folder?, exists: (String) -> Boolean,
    onDone: (name: String, style: FolderStyle) -> Unit, onDismiss: () -> Unit,
) {
    val c = BnTheme.colors
    val placeholder = "New folder"
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var style by remember { mutableStateOf(editing?.style ?: FolderStyle()) }
    val typed = name.trim()
    val problem = when {
        typed.isEmpty() -> null
        typed.contains('/') || typed.contains('\\') -> "A folder name can't have a slash"
        typed != editing?.name && exists(typed) -> "There is already a folder with this name"
        else -> null
    }
    var empty by remember { mutableStateOf(false) }
    fun submit() {
        if (typed.isEmpty()) { empty = true; return }
        if (problem == null) onDone(typed, style)
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { context.getSharedPreferences("folder_colors", android.content.Context.MODE_PRIVATE) }
    var pinned by remember { mutableStateOf(prefs.getString("pinned", "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }) }
    val plus = remember { BnAnchor() }
    var palette by remember { mutableStateOf(false) }
    val fields = @Composable {
        Column {
            FieldLabel("Name")
            BnTextField(name, { name = it; empty = false }, Modifier.fillMaxWidth(), hint = placeholder, autofocus = editing == null, onSubmit = ::submit)
            val err = problem ?: if (empty) "Give the folder a name" else null
            if (err != null) {
                Spacer(Modifier.height(6.dp))
                Text(err, style = BnType.caption.copy(color = c.danger))
            }
            Spacer(Modifier.height(20.dp))
            FieldLabel("Color")
            FlowRow(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                for ((key, shades) in FolderColors) {
                    SwatchDot(shades.back, style.custom == null && style.color == key, 40.dp) { style = style.copy(color = key, custom = null) }
                }
                style.custom?.let { v -> SwatchDot(Color(v), true, 40.dp) {} }
                Box(Modifier.bnAnchor(plus)) { DashedAddDot(32.dp) { palette = true } }
            }
            // BadNotes' "Folder color" panel: stays open and recolours the folder live
            BnPopover(palette, plus, { palette = false }, width = 318.dp) {
                Text("Folder color", Modifier.padding(bottom = 10.dp), style = BnType.title.copy(color = c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold))
                ColorPanelBody(
                    color = style.custom, presets = FolderPalette, pinned = pinned,
                    setPinned = { l -> pinned = l; prefs.edit().putString("pinned", l.joinToString(",")).apply() },
                    replacing = true, onChanged = { v -> style = style.copy(custom = v) }, fill = null,
                )
            }
            Spacer(Modifier.height(20.dp))
            FieldLabel("Icon")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IconChoice(null, style.icon == null) { style = style.copy(icon = null) }
                for ((key, _, path) in FolderIcons) IconChoice(path, style.icon == key) { style = style.copy(icon = key) }
            }
        }
    }
    // BadNotes: on a wide screen the card is two panes, the live preview beside the fields
    val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 840
    HomeDialog(onDismiss, width = if (wide) 780.dp else 480.dp, radius = 28.dp, padding = 26.dp) { close ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            DialogTitle(if (editing == null) placeholder else "Edit folder", Modifier.weight(1f))
            RoundClose({ close {} })
        }
        Spacer(Modifier.height(20.dp))
        val preview = @Composable { m: Modifier ->
            Box(m.clip(RoundedCornerShape(18.dp)).background(c.sunkenSoft), contentAlignment = Alignment.Center) {
                if (wide) Text(
                    "Live preview", Modifier.align(Alignment.TopStart).padding(16.dp),
                    style = BnType.caption.copy(color = c.muted, fontWeight = FontWeight.Medium),
                )
                Box(Modifier.width(190.dp)) { FolderTile(typed.ifEmpty { placeholder }, "0 items", style, 0, 140.dp) }
            }
        }
        if (wide) Row {
            preview(Modifier.width(300.dp).height(440.dp))
            Spacer(Modifier.width(24.dp))
            Box(Modifier.weight(1f)) { fields() }
        } else {
            preview(Modifier.fillMaxWidth().height(190.dp))
            Spacer(Modifier.height(20.dp))
            fields()
        }
        Spacer(Modifier.height(24.dp))
        StackedButtons(if (editing == null) "Create" else "Save", if (problem != null) null else ({ submit() }), { close {} })
    }
}

/** BadNotes `FolderIconPicker` tile: 46×44, r12; "None" first; the chosen one on the tint / in the accent. */
@Composable
private fun IconChoice(path: String?, selected: Boolean, onTap: () -> Unit) {
    val c = BnTheme.colors
    Box(
        Modifier.size(46.dp, 44.dp).clip(RoundedCornerShape(12.dp))
            .background(if (selected && path == null) c.accentTint else c.sunkenSoft)
            .clickable(onClick = onTap),
        contentAlignment = Alignment.Center,
    ) {
        if (path != null) BnPathIcon(path, if (selected) c.accent else c.text2, size = 18.dp, stroke = 2f)
        else Text("None", style = BnType.micro.copy(color = c.muted))
    }
}

/** A folder's long-press menu: Open, Edit folder, Delete folder. */
@Composable
fun FolderMenu(visible: Boolean, anchor: BnAnchor, onDismiss: () -> Unit, onOpen: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit, showOpen: Boolean = true) {
    val c = BnTheme.colors
    BnPopover(visible, anchor, onDismiss, width = 260.dp, padding = PaddingValues(8.dp)) {
        if (showOpen) BnMenuRow("Open", { onDismiss(); onOpen() }, icon = Lucide.FolderOpen)
        BnMenuRow("Edit folder", { onDismiss(); onEdit() }, icon = Lucide.Palette)
        Box(Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 4.dp).height(1.dp).background(c.divider))
        BnMenuRow("Delete folder", { onDismiss(); onDelete() }, icon = Lucide.Trash2, destructive = true)
    }
}

/** "Move to…": the desk and every folder; the note's own folder is ticked. */
@Composable
fun MoveDialog(title: String, current: String, onMove: (String) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val folders by Folders.all.collectAsState()
    Dialog(onDismissRequest = onDismiss) {
        BnPopoverCard(Modifier.width(400.dp), padding = PaddingValues(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Move “$title”", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.title.copy(color = c.text))
                BnIconButton(Lucide.X, "Close", onDismiss, size = 32.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                MoveRow("Desk", 0, current == "", { Icon(Lucide.House, null, Modifier.size(18.dp), tint = c.text2) }) { onMove("") }
                for (f in folders) {
                    val depth = f.path.count { it == '/' } - 1
                    MoveRow(f.name, depth + 1, current == f.path, { FolderGlyph(f.style, 26.dp) }) { onMove(f.path) }
                }
            }
        }
    }
}

@Composable
private fun MoveRow(label: String, depth: Int, here: Boolean, leading: @Composable () -> Unit, onTap: () -> Unit) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).clickable(enabled = !here, onClick = onTap)
            .padding(start = 8.dp + 18.dp * depth, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(Modifier.width(12.dp))
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = if (here) c.muted else c.text, fontWeight = FontWeight.Medium))
        if (here) Icon(Lucide.Check, "Here now", Modifier.size(16.dp), tint = c.accent)
    }
}
