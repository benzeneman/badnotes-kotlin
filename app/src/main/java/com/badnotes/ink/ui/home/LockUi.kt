package com.badnotes.ink.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnotes.ink.data.LockMath
import com.badnotes.ink.data.NoteLocks
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import com.badnotes.ink.ui.theme.InterFamily
import kotlinx.coroutines.launch

/**
 * What a lock screen stands in front of: the locks [keys] guard (outermost first; "n:<id>" or
 * "f:<path>"), the note's [title] and [cover] for its art, and [then], run once all are open.
 * With [always] only the last key's own password is asked, open or not (to remove or change it).
 */
class LockGate(
    val keys: List<String>,
    val title: String = "",
    val cover: String = "",
    val always: Boolean = false,
    val then: () -> Unit,
)

private fun nameOf(key: String, gate: LockGate) =
    if (key.startsWith("f:")) key.substringAfterLast('/') else gate.title

/** BadNotes' password field: filled, round-cornered, an eye to show what was typed. */
@Composable
private fun PasswordField(
    value: String,
    onValue: (String) -> Unit,
    hint: String,
    dark: Boolean = false,
    focus: FocusRequester? = null,
    onDone: (() -> Unit)? = null,
    password: Boolean = true,
) {
    val c = BnTheme.colors
    var hidden by remember { mutableStateOf(true) }
    var focused by remember { mutableStateOf(false) }
    val fg = if (dark) Color.White else c.text
    val line = when {
        focused -> if (dark) Color.White.copy(alpha = 0.7f) else c.accent
        dark -> Color.White.copy(alpha = 0.24f)
        else -> c.hairline
    }
    val shape = RoundedCornerShape(12.dp)
    BasicTextField(
        value, onValue,
        Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier).onFocusChanged { focused = it.isFocused },
        singleLine = true,
        textStyle = TextStyle(fontFamily = InterFamily, fontSize = 16.sp, color = fg),
        cursorBrush = SolidColor(if (dark) Color.White else c.accent),
        visualTransformation = if (password && hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
            autoCorrectEnabled = false, imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        decorationBox = { inner ->
            Row(
                Modifier.height(48.dp).background(if (dark) Color.White.copy(alpha = 0.08f) else c.surface, shape)
                    .border(if (focused) 1.5.dp else 1.dp, line, shape).padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(hint, style = TextStyle(fontFamily = InterFamily, fontSize = 16.sp, color = if (dark) Color.White.copy(alpha = 0.54f) else c.faint))
                    inner()
                }
                if (password) Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { hidden = !hidden },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (hidden) Lucide.Eye else Lucide.EyeOff, if (hidden) "Show password" else "Hide password",
                        Modifier.size(20.dp), tint = if (dark) Color.White.copy(alpha = 0.7f) else c.muted,
                    )
                } else Spacer(Modifier.width(16.dp))
            }
        },
    )
}

/**
 * "Lock “name”" (BadNotes `_SetLockSheet`): password, confirm, an optional hint, the can't-be-
 * recovered note, then Cancel and Lock. [change]: "New password for “name”" and Save.
 * [onSave] gets the password and hint; the card closes once they're kept.
 */
@Composable
fun SetLockDialog(name: String, change: Boolean, fingerprint: Boolean, onSave: suspend (String, String, Boolean) -> Unit, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val canFingerprint = remember { Biometrics.available(context) }
    var useFingerprint by remember { mutableStateOf(fingerprint) }
    var pw by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { focus.requestFocus() }
    HomeDialog(onDismiss, width = 440.dp, padding = 20.dp) { close ->
        val save: () -> Unit = {
            error = when {
                pw.length < 4 -> "Use at least 4 characters"
                pw != again -> "The passwords don't match"
                else -> null
            }
            if (error == null && !busy) {
                busy = true
                scope.launch { onSave(pw, hint.trim(), useFingerprint && canFingerprint); close {} }
            }
        }
        DialogTitle(if (change) "New password for “$name”" else "Lock “$name”", size = 22, icon = Lucide.Lock)
        Spacer(Modifier.height(6.dp))
        Text("Asks for the password every time it opens", style = BnType.caption.copy(color = c.muted))
        Spacer(Modifier.height(18.dp))
        FieldLabel("Password")
        PasswordField(pw, { pw = it; error = null }, "At least 4 characters", focus = focus)
        Spacer(Modifier.height(12.dp))
        FieldLabel("Confirm password")
        PasswordField(again, { again = it; error = null }, "Type it again", onDone = save)
        Spacer(Modifier.height(12.dp))
        FieldLabel("Hint (optional)")
        PasswordField(hint, { hint = it }, "Shown after a wrong password", password = false)
        if (canFingerprint) {
            Spacer(Modifier.height(12.dp))
            com.badnotes.ink.ui.components.BnToggleRow(
                "Unlock with fingerprint too", useFingerprint, { useFingerprint = it },
                description = "On this device only", icon = Icons.Outlined.Fingerprint,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth().background(c.sunkenSoft, RoundedCornerShape(12.dp)).padding(12.dp)) {
            Icon(Lucide.Info, null, Modifier.size(16.dp), tint = c.muted)
            Spacer(Modifier.width(10.dp))
            Text("Forgot it? It can't be recovered, so keep it somewhere safe.", style = BnType.caption.copy(color = c.text2))
        }
        error?.let { Text(it, Modifier.padding(top = 10.dp), style = BnType.caption.copy(color = c.danger)) }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Cancel", { close {} }, Modifier.weight(1f), height = 46.dp)
            PillButton(if (change) "Save" else "Lock", if (busy) null else save, Modifier.weight(1f), kind = PillKind.Accent, height = 46.dp, icon = Lucide.Lock)
        }
    }
}

/**
 * BadNotes' LockScreen: dark gradient, the blurred cover with a lock, the name, "Locked notebook"
 * or "Locked folder", the password, Open and "Forgot password?". It opens [gate]'s locks
 * outermost first, then runs its `then`; ✕ or back runs [onClose].
 */
@Composable
fun LockScreen(gate: LockGate, onDone: () -> Unit, onClose: () -> Unit) {
    val book by NoteLocks.book.collectAsState()
    val unlocked by NoteLocks.unlocked.collectAsState()
    var confirmed by remember { mutableStateOf(false) }
    val target = if (gate.always) gate.keys.last().takeUnless { confirmed } else LockMath.toOpen(gate.keys, book.keys, unlocked)
    LaunchedEffect(target) { if (target == null) { onDone(); gate.then() } }
    BackHandler(onBack = onClose)
    val key = target ?: return
    val scope = rememberCoroutineScope()
    var pw by remember(key) { mutableStateOf("") }
    var wrong by remember(key) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var forgot by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val context = androidx.compose.ui.platform.LocalContext.current
    val fingerprint = remember(key) { NoteLocks.usesBiometric(key) && Biometrics.available(context) }
    val folder = key.startsWith("f:")
    val tryFingerprint: () -> Unit = {
        Biometrics.authenticate(context, "Open “${nameOf(key, gate)}”") {
            if (gate.always) confirmed = true else NoteLocks.unlockTrusted(key)
        }
    }
    // the fingerprint is asked at once; the keyboard only comes up without one
    LaunchedEffect(key) { if (fingerprint) tryFingerprint() else runCatching { focus.requestFocus() } }
    val submit: () -> Unit = {
        if (!busy && pw.isNotEmpty()) {
            busy = true
            scope.launch {
                val ok = if (gate.always) NoteLocks.verify(key, pw) else NoteLocks.unlock(key, pw)
                busy = false
                wrong = !ok
                if (!ok) pw = ""
                if (ok && gate.always) confirmed = true
            }
        }
    }
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF23264A), Color(0xFF121327))))
            .clickable(remember { MutableInteractionSource() }, null) {},
    ) {
        Column(
            Modifier.align(Alignment.Center).safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 28.dp).widthIn(max = 360.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            LockArt(if (folder) "" else gate.cover, folder)
            Spacer(Modifier.height(22.dp))
            Text(
                nameOf(key, gate), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                style = BnType.title.copy(color = Color.White),
            )
            Spacer(Modifier.height(4.dp))
            Text(if (folder) "Locked folder" else "Locked notebook", style = BnType.caption.copy(color = Color.White.copy(alpha = 0.6f)))
            Spacer(Modifier.height(24.dp))
            if (fingerprint) {
                Box(
                    Modifier.size(64.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = tryFingerprint),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Outlined.Fingerprint, "Use fingerprint", Modifier.size(34.dp), tint = Color.White) }
                Spacer(Modifier.height(18.dp))
            }
            PasswordField(pw, { pw = it }, "Password", dark = true, focus = focus, onDone = submit)
            if (wrong) {
                val hint = book[key]?.hint.orEmpty()
                Text(
                    if (hint.isEmpty()) "Wrong password" else "Wrong password · Hint: $hint",
                    Modifier.padding(top = 8.dp), textAlign = TextAlign.Center,
                    style = BnType.caption.copy(color = Color(0xFFFF8A80)),
                )
            }
            Spacer(Modifier.height(14.dp))
            PillButton("Open", if (busy) null else submit, Modifier.fillMaxWidth(), kind = PillKind.Accent)
            Spacer(Modifier.height(6.dp))
            Text(
                "Forgot password?", Modifier.clip(RoundedCornerShape(8.dp)).clickable { forgot = true }.padding(horizontal = 12.dp, vertical = 10.dp),
                style = BnType.body.copy(color = Color.White.copy(alpha = 0.7f)),
            )
        }
        Box(
            Modifier.safeDrawingPadding().padding(8.dp).size(44.dp).clip(CircleShape).clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) { Icon(Lucide.X, "Close", Modifier.size(22.dp), tint = Color.White) }
    }
    if (forgot) com.badnotes.ink.ui.components.BnDialog(
        visible = true, title = "This password can't be recovered", onDismiss = { forgot = false }, icon = Lucide.CircleAlert,
        message = "Only the password you set opens it.",
        actions = listOf(com.badnotes.ink.ui.components.BnDialogAction("OK", primary = true) { forgot = false }),
    )
}

/** The cover (never the pages), blurred, with a lock on it; a plain colour for folders. */
@Composable
private fun LockArt(cover: String, folder: Boolean) {
    Box(Modifier.size(120.dp, 156.dp), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(10.dp)
        if (Covers.of(cover) != null) {
            NotebookCoverView(cover, "", Modifier.fillMaxSize().clip(shape).blur(8.dp), showName = false)
        } else {
            Box(Modifier.fillMaxSize().clip(shape).background(if (folder) Color(0xFF4A4F8A) else Color(0xFF3A3E6E)))
        }
        Box(Modifier.size(52.dp).background(Color(0x99121327), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Lucide.Lock, null, Modifier.size(24.dp), tint = Color.White)
        }
    }
}

/** A small lock over a locked notebook's or folder's corner. */
@Composable
fun LockBadge(size: Dp = 22.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(Color(0xE623264A), CircleShape), contentAlignment = Alignment.Center) {
        Icon(Lucide.Lock, "Locked", Modifier.size(size * 0.55f), tint = Color.White)
    }
}

/** Inside an opened locked folder: it locks again when the app closes; "Lock now" shuts it. */
@Composable
fun UnlockedFolderBanner(path: String) {
    val c = BnTheme.colors
    val book by NoteLocks.book.collectAsState()
    val unlocked by NoteLocks.unlocked.collectAsState()
    val keys = LockMath.folderChain(path).map(LockMath::folderKey)
    if (keys.none { it in book } || LockMath.toOpen(keys, book.keys, unlocked) != null) return
    Row(
        Modifier.padding(top = 14.dp).fillMaxWidth().background(c.successTint, RoundedCornerShape(12.dp)).padding(start = 12.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.LockOpen, null, Modifier.size(16.dp), tint = c.success)
        Spacer(Modifier.width(8.dp))
        Text("Folder unlocked — locks again when you close the app", Modifier.weight(1f), style = BnType.caption.copy(color = c.text))
        BnButton("Lock now", { keys.forEach(NoteLocks::relock) }, kind = BnButtonKind.Quiet)
    }
}

/** The fingerprint reader, where there is one (BadNotes `Biometrics`; the platform prompt, no library). */
object Biometrics {
    fun available(c: android.content.Context): Boolean {
        val m = c.getSystemService(android.hardware.biometrics.BiometricManager::class.java) ?: return false
        val r = if (android.os.Build.VERSION.SDK_INT >= 30) m.canAuthenticate(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG)
        else @Suppress("DEPRECATION") m.canAuthenticate()
        return r == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS
    }

    /** Asks for a fingerprint; [onOk] runs on the main thread when it matches. Cancel leaves the password. */
    fun authenticate(c: android.content.Context, title: String, onOk: () -> Unit) {
        runCatching {
            android.hardware.biometrics.BiometricPrompt.Builder(c).setTitle(title)
                .setNegativeButton("Use password", c.mainExecutor) { _, _ -> }
                .build()
                .authenticate(android.os.CancellationSignal(), c.mainExecutor, object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult?) { onOk() }
                })
        }
    }
}

/**
 * Covers note [id] with its lock screen while a lock in its way is shut: a note in Split View,
 * one restored when the app starts, or one left open past the minute-away relock.
 */
@Composable
fun NoteLockCover(id: String, onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val info = remember(id) { NoteLocks.loadNow(context); com.badnotes.ink.data.NoteRepository(context).info(id) } ?: return
    val book by NoteLocks.book.collectAsState()
    val unlocked by NoteLocks.unlocked.collectAsState()
    val chain = remember(info) { LockMath.noteChain(info.id, info.folder) }
    if (LockMath.toOpen(chain, book.keys, unlocked) == null) return
    LockScreen(LockGate(chain, info.title, info.cover) {}, onDone = {}, onClose = onClose)
}
