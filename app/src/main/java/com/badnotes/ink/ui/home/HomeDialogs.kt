package com.badnotes.ink.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.badnotes.ink.data.Folders
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.components.BN_SHEET_MS
import com.badnotes.ink.ui.components.bnFrosted
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnArt
import com.badnotes.ink.ui.theme.BnMotion
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import com.badnotes.ink.ui.theme.InterFamily
import kotlinx.coroutines.launch

/*
 * BadNotes' home dialogs (bn_home_dialogs.dart, move_note_button.dart, delete_note_button.dart):
 * the white card over the scrim, the round-ended buttons, Rename, Move to… and the "Toss" confirm.
 */

internal val ShadowFloat = Color(0x2E000000)

/**
 * A home dialog as the editor's sheets show them ([com.badnotes.ink.ui.components.BnCardSheet]):
 * our own scrim (no platform dim) fading in while [content] rises a little and grows from 0.98
 * (150 ms; out in 120 ms), laid out above the keyboard, which it follows as the keyboard glides.
 * [content] gets `close`, which animates out, then calls [onDismiss] and what it is given, and
 * the progress (0–1) to draw with on a graphicsLayer ([modalPop]).
 */
@Composable
fun HomeModal(
    onDismiss: () -> Unit,
    edge: Dp = 16.dp,
    content: @Composable androidx.compose.foundation.layout.BoxScope.(close: (() -> Unit) -> Unit, progress: () -> Float) -> Unit,
) {
    val c = BnTheme.colors
    val p = remember { Animatable(0f) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { p.animateTo(1f, tween(BN_SHEET_MS, easing = BnMotion.Ease)) }
    val close: (() -> Unit) -> Unit = { then ->
        if (!closing) {
            closing = true
            scope.launch { p.animateTo(0f, tween(120, easing = BnMotion.Ease)); onDismiss(); then() }
        }
    }
    Dialog(
        onDismissRequest = { close {} },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        (LocalView.current.parent as? DialogWindowProvider)?.window?.let { w -> LaunchedEffect(w) { w.setDimAmount(0f) } }
        Box(Modifier.fillMaxSize()) {
            Box(
                // a tap outside does nothing: only Cancel, ✕ or back close a dialog (user's rule)
                Modifier.fillMaxSize().graphicsLayer { alpha = p.value }.background(c.scrim)
                    .clickable(remember { MutableInteractionSource() }, null) {},
            )
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(edge), contentAlignment = Alignment.Center) {
                content(close) { p.value }
            }
        }
    }
}

/** The pop-in of a [HomeModal] card, as the editor's sheets: fade, an 18 dp rise and a grow from 0.98 by [progress]. */
fun Modifier.modalPop(progress: () -> Float): Modifier = graphicsLayer {
    val v = progress()
    alpha = v
    translationY = (1f - v) * 18.dp.toPx()
    scaleX = 0.98f + 0.02f * v
    scaleY = scaleX
}

/** The editor's sheet corner radius, for every home dialog card. */
val HomeCardShape = RoundedCornerShape(20.dp)

/** A frosted dialog card over the scrim (the editor sheets' look), centred above the keyboard ([HomeModal]). */
@Composable
fun HomeDialog(
    onDismiss: () -> Unit,
    width: Dp = 480.dp,
    padding: Dp = 24.dp,
    content: @Composable ColumnScope.(close: (() -> Unit) -> Unit) -> Unit,
) {
    val c = BnTheme.colors
    HomeModal(onDismiss) { close, progress ->
        Column(
            Modifier.widthIn(max = width).fillMaxWidth()
                .modalPop(progress)
                .bnFrosted(c, HomeCardShape)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .verticalScroll(rememberScrollState())
                .padding(padding),
        ) { content(close) }
    }
}

/** BadNotes `BnRoundClose`: a 40 dp soft circle with an 18 dp ✕. */
@Composable
fun RoundClose(onTap: () -> Unit, modifier: Modifier = Modifier) {
    val c = BnTheme.colors
    Box(
        modifier.size(40.dp).clip(CircleShape).background(c.sunkenSoft).clickable(onClick = onTap),
        contentAlignment = Alignment.Center,
    ) { Icon(Lucide.X, "Close", Modifier.size(18.dp), tint = c.text) }
}

/** BadNotes `BnDialogTitle`: [size] sp, SemiBold, tight; with [icon], led by its icon badge. */
@Composable
fun DialogTitle(text: String, modifier: Modifier = Modifier, size: Int = 26, icon: ImageVector? = null, destructive: Boolean = false) {
    val style = TextStyle(fontFamily = InterFamily, fontSize = size.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, lineHeight = 1.2.em, color = BnTheme.colors.text)
    if (icon == null) {
        Text(text, modifier, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
        return
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        com.badnotes.ink.ui.components.BnIconBadge(icon, destructive = destructive, size = if (size >= 24) 40.dp else 36.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
    }
}

/** A small card's title led by its 32 dp icon badge (the editor menus' icon style). */
@Composable
fun SmallDialogTitle(text: String, icon: ImageVector, modifier: Modifier = Modifier, destructive: Boolean = false) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        com.badnotes.ink.ui.components.BnIconBadge(icon, destructive = destructive, size = 32.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.title.copy(color = BnTheme.colors.text))
    }
}

/** BadNotes `BnFieldLabel`: caption, bold, muted, 6 dp above what it names. */
@Composable
fun FieldLabel(text: String) {
    Text(text, Modifier.padding(bottom = 6.dp), style = BnType.caption.copy(color = BnTheme.colors.muted, fontWeight = FontWeight.Bold))
}

/** BadNotes `BnSwatchDot`: a [size] colour dot; chosen, a surface gap then a 2 dp accent ring outside it. */
@Composable
fun SwatchDot(color: Color, selected: Boolean, size: Dp = 26.dp, onTap: () -> Unit) {
    val c = BnTheme.colors
    val ring by androidx.compose.animation.animateColorAsState(if (selected) c.accent else Color.Transparent, BnMotion.fast(), label = "swatchRing")
    Box(
        Modifier.size(size).drawBehind {
            val r = this.size.minDimension / 2
            drawCircle(ring, r + 4.dp.toPx())
            if (selected) drawCircle(c.surface, r + 2.dp.toPx())
        }.clip(CircleShape).background(color).border(1.dp, c.hairline, CircleShape).clickable(onClick = onTap),
    )
}

/** BadNotes `BnAddColorDot`: a dashed circle with a +, for any colour. */
@Composable
fun DashedAddDot(size: Dp = 32.dp, modifier: Modifier = Modifier, onTap: () -> Unit) {
    val c = BnTheme.colors
    Box(
        modifier.size(size).clip(CircleShape).clickable(onClick = onTap).drawBehind {
            drawCircle(
                c.disabled, this.size.minDimension / 2 - 0.75.dp.toPx(),
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
            )
        },
        contentAlignment = Alignment.Center,
    ) { Icon(Lucide.Plus, "Any colour", Modifier.size(size * 0.5f), tint = c.text2) }
}

/** The bottom of BadNotes' create forms: Cancel above the soft-tint [action], both full width. */
@Composable
fun StackedButtons(action: String, onAction: (() -> Unit)?, onCancel: () -> Unit, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton("Cancel", onCancel, Modifier.fillMaxWidth())
        PillButton(action, onAction, Modifier.fillMaxWidth(), kind = PillKind.Tint, icon = icon)
    }
}

/**
 * BadNotes' "Handwriting languages" (from the studio's language chip): a toggle chip per
 * language, at least one on; OK saves the choice for reading handwriting.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun HandwritingLanguagesCard(onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    var picked by remember { mutableStateOf(com.badnotes.ink.search.HandwritingLanguages.chosen(context).toSet()) }
    HomeDialog(onDismiss, width = 530.dp, padding = 24.dp) { close ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            DialogTitle("Handwriting languages", Modifier.weight(1f), size = 20, icon = Lucide.Languages)
            RoundClose({ close {} })
        }
        Spacer(Modifier.height(14.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((code, label) in com.badnotes.ink.search.HandwritingLanguages.all) {
                val on = code in picked
                val shape = RoundedCornerShape(10.dp)
                Box(
                    Modifier.height(36.dp).clip(shape).background(if (on) c.accentTint else c.surface).border(1.dp, c.hairline, shape)
                        .clickable { picked = if (on) (picked - code).ifEmpty { picked } else picked + code }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (on) { Icon(Lucide.Check, null, Modifier.size(14.dp), tint = c.accentStrong); Spacer(Modifier.width(6.dp)) }
                        Text(if (code == "hi") "हिंदी" else label, style = BnType.body.copy(color = if (on) c.accentStrong else c.text2, fontWeight = FontWeight.SemiBold))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Each language downloads once, about 20 MB. More languages make reading slower.", style = BnType.caption.copy(color = c.muted))
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Cancel", { close {} }, Modifier.weight(1f), height = 46.dp)
            PillButton(
                "Done", {
                    close { com.badnotes.ink.search.HandwritingLanguages.set(context, com.badnotes.ink.search.HandwritingLanguages.all.keys.filter { it in picked }) }
                },
                Modifier.weight(1f), kind = PillKind.Tint, height = 46.dp, icon = Lucide.Check,
            )
        }
    }
}

enum class PillKind { Secondary, Tint, Danger, Accent }

/** BadNotes `BnPillButton`: a round-ended button, 48 tall by default; main kinds float. */
@Composable
fun PillButton(
    label: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    kind: PillKind = PillKind.Secondary,
    height: Dp = 48.dp,
    icon: ImageVector? = null,
) {
    val c = BnTheme.colors
    val (bg, fg) = when (kind) {
        PillKind.Secondary -> c.surface to c.text
        PillKind.Tint -> c.accentTint to c.text
        PillKind.Danger -> c.danger to Color.White
        PillKind.Accent -> c.accent to Color.White
    }
    val main = kind != PillKind.Secondary
    val line = if (kind == PillKind.Danger || kind == PillKind.Accent) bg else c.hairline
    val shape = RoundedCornerShape(50)
    Row(
        modifier.height(height).alpha(if (onClick != null) 1f else 0.45f)
            .then(if (main) Modifier.shadow(10.dp, shape, ambientColor = ShadowFloat, spotColor = ShadowFloat) else Modifier)
            .clip(shape).background(bg).border(1.dp, line, shape)
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(horizontal = if (main) 24.dp else 22.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = fg); Spacer(Modifier.width(8.dp)) }
        Text(
            label, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = InterFamily, fontSize = if (main) 16.sp else 15.sp, fontWeight = FontWeight.SemiBold, color = fg),
        )
    }
}

/** BadNotes `BnCheckBadge`: a tick in a soft accent circle. */
@Composable
private fun DestCheck(size: Dp = 22.dp) {
    val c = BnTheme.colors
    Box(Modifier.size(size).background(c.accentTint, CircleShape).border(1.dp, c.hairline, CircleShape), contentAlignment = Alignment.Center) {
        Icon(Lucide.Check, null, Modifier.size(size * 0.55f), tint = c.text)
    }
}

/** BadNotes `BnFolderGlyph`: a small flat folder, a tab and a body in [color]. */
@Composable
fun FlatFolderGlyph(color: Color, width: Dp = 34.dp, outlined: Boolean = true) {
    val line = BnTheme.colors.hairline
    Box(
        Modifier.size(width, width * 0.81f).drawBehind {
            val tabW = size.width * 0.42f
            val tabH = size.width * 0.16f
            val r3 = 3.dp.toPx()
            val r6 = 6.dp.toPx()
            val tab = androidx.compose.ui.graphics.Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, tabW, tabH + r3, CornerRadius(r3), CornerRadius(r3), CornerRadius.Zero, CornerRadius.Zero))
            }
            val body = androidx.compose.ui.graphics.Path().apply {
                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, tabH, size.width, size.height, CornerRadius.Zero, CornerRadius(r6), CornerRadius(r6), CornerRadius(r6)))
            }
            drawPath(tab, color)
            drawPath(body, color)
            if (outlined) {
                drawPath(tab, line, style = Stroke(1.dp.toPx()))
                drawPath(body, line, style = Stroke(1.dp.toPx()))
            }
        },
    )
}

/**
 * Rename (BadNotes `BnRenameForm`, 400 wide): [title], a [label] over the field with the name
 * chosen and a clear ×, then Cancel and [saveLabel]. [onSave] gets the trimmed name; empty
 * names can't be saved.
 */
@Composable
fun RenameNoteDialog(
    current: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    title: String = "Rename note",
    label: String = "Note name",
    saveLabel: String = "Rename",
    /** The title's icon badge (null: plain title, as the editor's naming dialog). */
    icon: ImageVector? = Lucide.PencilLine,
) {
    val c = BnTheme.colors
    var value by remember { mutableStateOf(TextFieldValue(current, TextRange(0, current.length))) }
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var empty by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    HomeDialog(onDismiss, width = 440.dp, padding = 24.dp) { close ->
        val name = value.text.trim()
        // BadNotes keeps Rename on: an empty name shows why instead
        val save: () -> Unit = { if (name.isNotEmpty()) close { onSave(name) } else empty = true }
        // the same shell as the other dialogs: title and round ✕, label, field, stacked pills
        Row(verticalAlignment = Alignment.CenterVertically) {
            DialogTitle(title, Modifier.weight(1f), size = if (icon != null) 22 else 26, icon = icon)
            RoundClose({ close {} })
        }
        Spacer(Modifier.height(18.dp))
        FieldLabel(label)
        val shape = RoundedCornerShape(14.dp)
        BasicTextField(
            value, { value = it; if (it.text.isNotBlank()) empty = false },
            Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { focused = it.isFocused },
            singleLine = true,
            textStyle = TextStyle(fontFamily = InterFamily, fontSize = 16.sp, color = c.text, lineHeight = 1.25.em),
            cursorBrush = SolidColor(c.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
            decorationBox = { inner ->
                Row(
                    Modifier.height(48.dp).background(c.surface, shape)
                        .border(if (focused || empty) 2.dp else 1.dp, if (empty) c.danger else if (focused) c.accent else c.hairline, shape)
                        .padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) { inner() }
                    if (value.text.isNotEmpty()) Box(
                        Modifier.padding(horizontal = 12.dp).size(22.dp).clip(CircleShape).background(c.toggleOff)
                            .clickable { value = TextFieldValue("") },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Lucide.X, "Clear", Modifier.size(12.dp), tint = c.text) }
                }
            },
        )
        if (empty) Text("${label} can't be empty", Modifier.padding(top = 6.dp), style = BnType.caption.copy(color = c.danger))
        Spacer(Modifier.height(22.dp))
        StackedButtons(saveLabel, save, { close {} }, icon = if (icon != null) Lucide.Check else null)
    }
}

/**
 * "Move to…" (BadNotes `_MoveNotesDialog`, 460 wide): a tilted notebook with [subtitle] (the
 * names), the destination card (starts at [current]: "" for the desk), the folders inside it
 * (› goes in; "Up a level" back), "New folder", then Cancel and Move. [onMove] gets the
 * destination folder path; [onNewFolder] gets the folder to make one in.
 */
@Composable
fun MoveToDialog(
    subtitle: String,
    current: String,
    onMove: (String) -> Unit,
    onDismiss: () -> Unit,
    onNewFolder: ((String) -> Unit)? = null,
) {
    val c = BnTheme.colors
    val folders by Folders.all.collectAsState()
    var dest by remember { mutableStateOf(current) }
    HomeDialog(onDismiss, width = 460.dp, padding = 24.dp) { close ->
        val atTop = dest.isEmpty()
        val destFolder = folders.firstOrNull { it.path == dest }
        val destName = destFolder?.name ?: dest.substringAfterLast('/')
        // header: a tilted notebook beside "Move to…"
        Row(verticalAlignment = Alignment.CenterVertically) {
            val nb = RoundedCornerShape(topStart = 3.dp, bottomStart = 3.dp, topEnd = 8.dp, bottomEnd = 8.dp)
            Box(Modifier.rotate(-5.7f).size(44.dp, 60.dp).background(BnArt.lavender, nb).border(1.dp, c.hairline, nb))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Move to…", style = TextStyle(fontFamily = InterFamily, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = c.text))
                Spacer(Modifier.height(2.dp))
                Text(subtitle, maxLines = 2, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.muted, fontWeight = FontWeight.Normal))
            }
        }
        Spacer(Modifier.height(14.dp))
        // where they go
        Row(
            Modifier.fillMaxWidth().height(56.dp).border(1.5.dp, c.accent, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FlatFolderGlyph(if (atTop) c.surface else (destFolder?.let { shadesOf(it.style).back } ?: FolderColors[0].second.back))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (atTop) "Desk (no folder)" else destName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = BnType.bodyLarge.copy(color = c.text, fontWeight = FontWeight.SemiBold),
                )
                Text(
                    if (dest == current) "Currently here" else (if (atTop) "/" else "$dest/"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = BnType.micro.copy(color = c.muted, fontWeight = FontWeight.Normal),
                )
            }
            DestCheck(24.dp)
        }
        Spacer(Modifier.height(4.dp))
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            if (!atTop) MoveRow({ Icon(Lucide.ChevronLeft, null, Modifier.size(20.dp), tint = c.text2) }, "Up a level", chevron = false) {
                dest = dest.substringBeforeLast('/', "")
            }
            for (f in folders.filter { it.parent == dest }.sortedBy { it.name.lowercase() }) {
                MoveRow({ FlatFolderGlyph(shadesOf(f.style).back, outlined = false) }, f.name, chevron = true) { dest = f.path }
            }
            if (onNewFolder != null) MoveRow({ DashedSquare() }, "New folder", chevron = false) {
                val at = dest
                close { onNewFolder(at) }
            }
        }
        Spacer(Modifier.height(14.dp))
        PillButton("Cancel", { close {} }, Modifier.fillMaxWidth(), height = 46.dp)
        Spacer(Modifier.height(10.dp))
        val target = dest
        PillButton(
            if (atTop) "Move" else "Move · $destName",
            { close { if (target != current) onMove(target) } },
            Modifier.fillMaxWidth(), kind = PillKind.Tint, height = 46.dp, icon = Lucide.FolderInput,
        )
    }
}

@Composable
private fun MoveRow(leading: @Composable () -> Unit, label: String, chevron: Boolean, onTap: () -> Unit) {
    val c = BnTheme.colors
    Row(
        Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(14.dp)).clickable(onClick = onTap).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(34.dp), contentAlignment = Alignment.Center) { leading() }
        Spacer(Modifier.width(14.dp))
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.bodyLarge.copy(color = c.text, fontWeight = FontWeight.SemiBold))
        if (chevron) Icon(Lucide.ChevronRight, null, Modifier.size(18.dp), tint = c.muted)
    }
}

/** A 34 dp dashed square with a "+" (BadNotes `BnDashedBox`). */
@Composable
private fun DashedSquare(size: Dp = 34.dp) {
    val c = BnTheme.colors
    val faint = c.faint
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) }
    Box(
        Modifier.size(size).drawBehind {
            drawRoundRect(faint, cornerRadius = CornerRadius(6.dp.toPx()), style = Stroke(1.dp.toPx(), pathEffect = dash))
        },
        contentAlignment = Alignment.Center,
    ) { Icon(Lucide.Plus, null, Modifier.size(16.dp), tint = c.text2) }
}

/**
 * BadNotes' delete confirm (`ArtConfirmDialog` with `TrashArt`, design N07, 440 wide): a
 * notebook leaning back by a red bin, [title] ("Toss “X”?"), [text], then [cancelLabel] and
 * the red [actionLabel]. [item] replaces the notebook in the art (e.g. a folder).
 */
@Composable
fun TossDialog(
    title: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    text: String = "It goes to Trash with all its pages. You can bring it back anytime ${com.badnotes.ink.data.Trash.backWithin()}.",
    actionLabel: String = "Move to Trash",
    cancelLabel: String = "Keep it",
    item: (@Composable () -> Unit)? = null,
    actionEnabled: Boolean = true,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = BnTheme.colors
    HomeDialog(onDismiss, width = 440.dp, padding = 28.dp) { close ->
        Box(Modifier.align(Alignment.CenterHorizontally).size(120.dp, 110.dp)) {
            Box(Modifier.offset(x = 22.dp).rotate(-12f)) {
                if (item != null) item() else {
                    val nb = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 10.dp, bottomEnd = 10.dp)
                    Box(Modifier.size(74.dp, 100.dp).background(BnArt.lavender, nb).border(1.dp, c.hairline, nb))
                }
            }
            Box(
                Modifier.align(Alignment.BottomEnd).offset(x = (-6).dp).size(52.dp)
                    .background(c.danger.copy(alpha = 0.14f).compositeOver(c.surface), CircleShape).border(1.dp, c.hairline, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Lucide.Trash, null, Modifier.size(24.dp), tint = c.danger) }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            title, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontFamily = InterFamily, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp, lineHeight = 1.2.em, color = c.text),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text, Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            style = BnType.bodyLarge.copy(color = c.muted, fontWeight = FontWeight.Normal, lineHeight = 1.5.em),
        )
        if (extra != null) { Spacer(Modifier.height(16.dp)); extra() }
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(cancelLabel, { close {} }, Modifier.weight(1f), height = 50.dp)
            PillButton(actionLabel, if (actionEnabled) ({ close(onConfirm) }) else null, Modifier.weight(1f), kind = PillKind.Danger, height = 50.dp)
        }
    }
}

/** BadNotes' "Toss" title for [names]: one or a few by name, five or more by count. */
fun tossTitle(names: List<String>): String =
    if (names.size >= 5) "Toss ${names.size} notes?" else "Toss “${names.joinToString(", ")}”?"

/**
 * Scan documents (BadNotes' scanner, without a scanner library): the photo just taken with a
 * crop frame; drag a corner to keep only the page. [load] gives the upright photo; [onDone] gets
 * the part kept, as fractions of the photo.
 */
@Composable
fun ScanCropDialog(load: suspend () -> android.graphics.Bitmap?, onDone: (android.graphics.RectF) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    var bmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(Unit) { bmp = load() }
    // the kept part: left, top, right, bottom as fractions of the photo
    var crop by remember { mutableStateOf(listOf(0.04f, 0.04f, 0.96f, 0.96f)) }
    HomeDialog(onDismiss, width = 560.dp) { close ->
        Row(verticalAlignment = Alignment.CenterVertically) { DialogTitle("Crop the page", Modifier.weight(1f), size = 22, icon = Lucide.Crop); RoundClose({ close {} }) }
        Spacer(Modifier.height(6.dp))
        Text("Drag the corners to the edges of the page.", style = BnType.body.copy(color = c.muted))
        Spacer(Modifier.height(16.dp))
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val box = maxWidth
            val b = bmp
            if (b == null) Box(Modifier.fillMaxWidth().height(320.dp).background(c.sunkenSoft, RoundedCornerShape(16.dp)))
            else {
                val ratio = b.width.toFloat() / b.height
                val w = minOf(box, 460.dp * ratio)
                val image = remember(b) { b.asImageBitmap() }
                val accent = c.accent
                Box(
                    Modifier.size(w, w / ratio).clip(RoundedCornerShape(8.dp))
                        .pointerInput(b) {
                            var corner = 0
                            detectDragGestures(
                                onDragStart = { at ->
                                    val x = at.x / size.width
                                    val y = at.y / size.height
                                    corner = (0..3).minBy { i ->
                                        val cx = if (i == 0 || i == 3) crop[0] else crop[2]
                                        val cy = if (i < 2) crop[1] else crop[3]
                                        (cx - x) * (cx - x) + (cy - y) * (cy - y)
                                    }
                                },
                                onDrag = { change, drag ->
                                    change.consume()
                                    val (l, t, r, btm) = crop
                                    val dx = drag.x / size.width
                                    val dy = drag.y / size.height
                                    val min = 0.1f
                                    crop = when (corner) {
                                        0 -> listOf((l + dx).coerceIn(0f, r - min), (t + dy).coerceIn(0f, btm - min), r, btm)
                                        1 -> listOf(l, (t + dy).coerceIn(0f, btm - min), (r + dx).coerceIn(l + min, 1f), btm)
                                        2 -> listOf(l, t, (r + dx).coerceIn(l + min, 1f), (btm + dy).coerceIn(t + min, 1f))
                                        else -> listOf((l + dx).coerceIn(0f, r - min), t, r, (btm + dy).coerceIn(t + min, 1f))
                                    }
                                },
                            )
                        }
                        .drawWithContent {
                            drawContent()
                            val (l, t, r, btm) = crop
                            val rect = androidx.compose.ui.geometry.Rect(l * size.width, t * size.height, r * size.width, btm * size.height)
                            val shade = Color(0x8C000000)
                            drawRect(shade, size = androidx.compose.ui.geometry.Size(size.width, rect.top))
                            drawRect(shade, androidx.compose.ui.geometry.Offset(0f, rect.bottom), androidx.compose.ui.geometry.Size(size.width, size.height - rect.bottom))
                            drawRect(shade, androidx.compose.ui.geometry.Offset(0f, rect.top), androidx.compose.ui.geometry.Size(rect.left, rect.height))
                            drawRect(shade, androidx.compose.ui.geometry.Offset(rect.right, rect.top), androidx.compose.ui.geometry.Size(size.width - rect.right, rect.height))
                            drawRect(accent, rect.topLeft, rect.size, style = Stroke(2.dp.toPx()))
                            for (p in listOf(rect.topLeft, rect.topRight, rect.bottomRight, rect.bottomLeft)) {
                                drawCircle(Color.White, 10.dp.toPx(), p)
                                drawCircle(accent, 10.dp.toPx(), p, style = Stroke(3.dp.toPx()))
                            }
                        },
                ) {
                    androidx.compose.foundation.Image(image, "Photo", Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.FillBounds)
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        StackedButtons("Make notebook", icon = Lucide.NotebookPen, onAction = if (bmp == null) null else ({ val (l, t, r, btm) = crop; close { onDone(android.graphics.RectF(l, t, r, btm)) } }), onCancel = { close {} })
    }
}
