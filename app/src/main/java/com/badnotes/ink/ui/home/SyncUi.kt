package com.badnotes.ink.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.badnotes.ink.sync.CloudSync
import com.badnotes.ink.sync.ItemSync
import com.badnotes.ink.ui.components.BnAnchor
import com.badnotes.ink.ui.components.bnAnchor
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType

/*
 * Cloud sync on the home screens: the header's cloud button (a ring while syncing), the account
 * part of the profile menu, the small badges on notebooks, boards and folders, and the
 * "Downloading…" card of a note that isn't here yet. Everything reads CloudSync's flows; the
 * rings animate in the draw phase only, so nothing around them recomposes.
 */

/** Settings › Account & Sync starts Google sign-in when it opens (asked from a menu). */
object SignInRequest {
    var pending by mutableStateOf(false)
}

/** CloudSync.items, collected once by home (never read there, so home doesn't recompose). */
val LocalSyncItems = staticCompositionLocalOf<State<Map<String, ItemSync>>> { mutableStateOf(emptyMap()) }

/** "Synced 3 minutes ago", the error, or what is going on now. */
fun syncCaption(email: String?, s: CloudSync.Status): String = when {
    email == null -> "Notes stay on this device"
    s.state == CloudSync.State.SYNCING -> s.line.ifEmpty { "Syncing…" }
    s.state == CloudSync.State.SIGN_IN -> "Sign in again to keep syncing"
    s.state == CloudSync.State.ERROR -> "Sync problem"
    s.waiting != null -> s.waiting
    s.lastSync > 0 -> "Synced " + android.text.format.DateUtils.getRelativeTimeSpanString(
        s.lastSync, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
    )
    else -> "Not synced yet"
}

/**
 * A progress ring filling [size]: [fraction] (read while drawing only) from 0 to 1, or a turning
 * arc when [endless].
 */
@Composable
fun SyncRing(fraction: () -> Float, endless: Boolean, color: Color, track: Color, stroke: Dp, modifier: Modifier = Modifier) {
    fun DrawScope.ring(start: Float, sweep: Float) {
        val w = stroke.toPx()
        val topLeft = Offset(w / 2, w / 2)
        val box = Size(size.width - w, size.height - w)
        drawArc(track, 0f, 360f, false, topLeft, box, style = Stroke(w))
        drawArc(color, start, sweep, false, topLeft, box, style = Stroke(w, cap = StrokeCap.Round))
    }
    if (endless) {
        val turn = rememberInfiniteTransition(label = "syncRing").animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "turn")
        Canvas(modifier) { ring(turn.value - 90f, 100f) }
    } else {
        Canvas(modifier) { ring(-90f, 360f * fraction().coerceIn(0.02f, 1f)) }
    }
}

/**
 * The header's sync button (BadNotes `CloudStatusButton`): the state's cloud, or while syncing a
 * small cloud in a progress ring; its panel says what is syncing, with Cancel.
 */
@Composable
fun CloudStatusButton(onSettings: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val anchor = remember { BnAnchor() }
    var open by remember { mutableStateOf(false) }
    val email by CloudSync.email.collectAsState()
    val statusState = CloudSync.status.collectAsState()
    // the button itself only changes with the state and whether the total is known
    val look by remember { derivedStateOf { statusState.value.state to ((statusState.value.progress?.fraction ?: -1f) < 0f) } }
    val (st, endless) = look
    val syncing = email != null && st == CloudSync.State.SYNCING
    val bad = st == CloudSync.State.ERROR || st == CloudSync.State.SIGN_IN
    val icon = when {
        email == null -> Lucide.CloudOff
        bad -> Lucide.CloudAlert
        st == CloudSync.State.OK -> Lucide.CloudCheck
        else -> Lucide.Cloud
    }
    val tint = if (email != null && bad) c.danger else c.text2
    Box(
        Modifier.bnAnchor(anchor).size(40.dp).clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = "Cloud sync status") { open = true },
        contentAlignment = Alignment.Center,
    ) {
        if (syncing) {
            SyncRing({ statusState.value.progress?.fraction ?: 0f }, endless, c.accent, c.hairline, 2.dp, Modifier.size(30.dp))
            Icon(Lucide.Cloud, "Syncing", Modifier.size(14.dp), tint = c.text2)
        } else {
            Icon(icon, "Cloud sync status", Modifier.size(20.dp), tint = tint)
        }
    }
    HomePanel(open, anchor, { open = false }, width = 350.dp, padding = PaddingValues(18.dp)) {
        val status = statusState.value
        val p = status.progress
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(c.accentTint).border(1.dp, c.hairline, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                if (syncing) {
                    SyncRing({ status.progress?.fraction ?: 0f }, endless, c.accent, c.hairline, 2.5.dp, Modifier.size(34.dp))
                    Icon(Lucide.Cloud, null, Modifier.size(16.dp), tint = c.text)
                } else Icon(icon, null, Modifier.size(24.dp), tint = if (tint == c.danger) c.danger else c.text)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        email == null -> "Not syncing"
                        syncing -> "Syncing…"
                        st == CloudSync.State.SIGN_IN -> "Sign in again"
                        st == CloudSync.State.ERROR -> "Sync problem"
                        else -> "Google Drive"
                    },
                    style = BnType.title.copy(color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold),
                )
                Spacer(Modifier.height(2.dp))
                Text(syncCaption(email, status), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.caption.copy(color = c.muted))
            }
        }
        Spacer(Modifier.height(16.dp))
        if (syncing && p != null) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.sunkenSoft).padding(14.dp)) {
                if (p.title.isNotEmpty() && p.phase != com.badnotes.ink.sync.SyncProgress.Phase.OTHER) {
                    Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold))
                    Spacer(Modifier.height(2.dp))
                }
                val f = p.fraction
                Text(
                    listOf(if (f >= 0f) "${(f * 100).toInt()}%" else "", p.bytesLine).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "Working…" },
                    style = BnType.caption.copy(color = c.muted),
                )
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(c.hairline)) {
                    if (f >= 0f) Box(Modifier.fillMaxWidth(f).height(4.dp).clip(CircleShape).background(c.accent))
                }
            }
        } else {
            Text(
                when {
                    email == null -> "Your notes are only on this device. Sign in to Google Drive to back them up and use them on your other devices."
                    status.error != null -> status.error
                    status.waiting != null -> "${status.waiting}. Your changes are saved here and go up as soon as it can."
                    else -> "Your notes are kept in the “BadNotes Ink” folder of $email."
                },
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.sunkenSoft).padding(14.dp),
                style = BnType.body.copy(color = c.text2, fontWeight = FontWeight.Normal, lineHeight = 19.sp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val signedIn = email != null && st != CloudSync.State.SIGN_IN
            PanelButton(
                when { !signedIn -> "Sign In"; syncing -> "Cancel"; else -> "Sync Now" },
                Modifier.weight(1f), primary = true,
            ) {
                when {
                    !signedIn -> { open = false; SignInRequest.pending = true; onSettings() }
                    syncing -> CloudSync.cancel()
                    else -> CloudSync.syncNow(context)
                }
            }
            PanelButton("Settings", Modifier) { open = false; onSettings() }
        }
    }
}

@Composable
private fun PanelButton(label: String, modifier: Modifier, primary: Boolean = false, onTap: () -> Unit) {
    val c = BnTheme.colors
    Box(
        modifier.height(44.dp).clip(CircleShape)
            .background(if (primary) c.accentTint else c.surface)
            .border(1.dp, if (primary) c.accentTintBorder else c.hairline, CircleShape)
            .clickable(onClick = onTap).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = BnType.section.copy(color = c.text)) }
}

/**
 * The top of the profile menu: the Google account (its initial, email, when it last synced) with
 * Sync now and Account & Sync, or "Sign in with Google".
 */
@Composable
fun ProfileAccount(onAccount: () -> Unit) {
    val c = BnTheme.colors
    val context = LocalContext.current
    val email by CloudSync.email.collectAsState()
    val status by CloudSync.status.collectAsState()
    val e = email
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(50.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) {
            if (e != null) Text(e.take(1).uppercase(), style = BnType.title.copy(color = c.accentStrong, fontSize = 20.sp))
            else Icon(Lucide.User, null, Modifier.size(22.dp), tint = c.accentStrong)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e ?: "Not signed in", maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.section.copy(color = c.text))
            val bad = e != null && (status.state == CloudSync.State.ERROR || status.state == CloudSync.State.SIGN_IN)
            Text(syncCaption(e, status), maxLines = 1, overflow = TextOverflow.Ellipsis, style = BnType.caption.copy(color = if (bad) c.danger else c.muted))
            Text(if (e != null) "Google Drive sync" else "Free version", style = BnType.micro.copy(color = c.highlightText, fontWeight = FontWeight.SemiBold))
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (e == null) {
            SmallPill("Sign in with Google", Modifier.weight(1f), primary = true) { SignInRequest.pending = true; onAccount() }
        } else {
            val syncing = status.state == CloudSync.State.SYNCING
            SmallPill(if (syncing) "Syncing…" else "Sync now", Modifier.weight(1f), primary = true, enabled = !syncing) { CloudSync.syncNow(context) }
            SmallPill("Account & Sync", Modifier.weight(1f)) { onAccount() }
        }
    }
}

@Composable
private fun SmallPill(label: String, modifier: Modifier, primary: Boolean = false, enabled: Boolean = true, onTap: () -> Unit) {
    val c = BnTheme.colors
    Box(
        modifier.height(36.dp).clip(CircleShape)
            .background(if (primary) c.accentTint else c.surface)
            .border(1.dp, if (primary) c.accentTintBorder else c.hairline, CircleShape)
            .clickable(enabled = enabled, onClick = onTap).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, maxLines = 1, style = BnType.body.copy(color = if (enabled) c.text else c.muted, fontWeight = FontWeight.Medium)) }
}

/** What a badge shows. */
private enum class BadgeLook(val ring: Boolean = false, val endless: Boolean = false) {
    NONE, WAITING, REMOTE, SYNCED, ERROR,
    UPLOADING(ring = true), UPLOADING_ENDLESS(ring = true, endless = true),
    DOWNLOADING(ring = true), DOWNLOADING_ENDLESS(ring = true, endless = true),
}

/**
 * A note's sync badge (corner of its card): waiting, uploading or downloading (ring), synced (a
 * tick for a moment) or a problem. [remote]: a placeholder still to download. Reads the shared
 * items map in a derived state keyed by [id]: only this badge redraws when its note changes.
 */
@Composable
fun NoteSyncBadge(id: String, remote: Boolean, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val items = LocalSyncItems.current
    val look by remember(id, remote) {
        derivedStateOf {
            val s = items.value[id]
            when (s?.state) {
                null -> if (remote) BadgeLook.REMOTE else BadgeLook.NONE
                ItemSync.State.WAITING -> if (remote) BadgeLook.REMOTE else BadgeLook.WAITING
                ItemSync.State.UPLOADING -> if ((s?.progress ?: -1f) < 0f) BadgeLook.UPLOADING_ENDLESS else BadgeLook.UPLOADING
                ItemSync.State.DOWNLOADING -> if ((s?.progress ?: -1f) < 0f) BadgeLook.DOWNLOADING_ENDLESS else BadgeLook.DOWNLOADING
                ItemSync.State.SYNCED -> BadgeLook.SYNCED
                ItemSync.State.ERROR -> BadgeLook.ERROR
            }
        }
    }
    if (look == BadgeLook.NONE) return
    val c = BnTheme.colors
    Box(
        modifier.size(size).shadow(2.dp, CircleShape, ambientColor = Color(0x1F000000), spotColor = Color(0x1F000000)).background(Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        val inner = size * 0.55f
        if (look.ring) {
            SyncRing({ items.value[id]?.progress ?: 0f }, look.endless, c.accent, Color(0xFFE7E6E1), 2.dp, Modifier.fillMaxSize().padding(1.dp))
            val up = look == BadgeLook.UPLOADING || look == BadgeLook.UPLOADING_ENDLESS
            Icon(if (up) Lucide.CloudUpload else Lucide.Download, if (up) "Uploading" else "Downloading", Modifier.size(inner * 0.85f), tint = Color(0xFF3A3A3F))
        }
        when (look) {
            BadgeLook.WAITING -> Icon(Lucide.Cloud, "Waiting to sync", Modifier.size(inner), tint = Color(0xFF8A8A90))
            BadgeLook.REMOTE -> Icon(Lucide.Download, "In the cloud, downloading soon", Modifier.size(inner), tint = Color(0xFF6B6B70))
            BadgeLook.SYNCED -> Icon(Lucide.CloudCheck, "Synced", Modifier.size(inner), tint = c.success)
            BadgeLook.ERROR -> Icon(Lucide.CloudAlert, "Couldn't sync", Modifier.size(inner), tint = c.danger)
            else -> {}
        }
    }
}

/** A folder's badge: a ring while any note in it (or its subfolders) syncs. */
@Composable
fun FolderSyncBadge(path: String, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    val items = LocalSyncItems.current
    val busy by remember(path) {
        derivedStateOf { items.value.values.any { it.active && (it.folder == path || it.folder.startsWith("$path/")) } }
    }
    if (!busy) return
    val c = BnTheme.colors
    Box(
        modifier.size(size).shadow(2.dp, CircleShape, ambientColor = Color(0x1F000000), spotColor = Color(0x1F000000)).background(Color.White, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        SyncRing({ 0f }, true, c.accent, Color(0xFFE7E6E1), 2.dp, Modifier.fillMaxSize().padding(1.dp))
        Icon(Lucide.Cloud, "Syncing", Modifier.size(size * 0.45f), tint = Color(0xFF3A3A3F))
    }
}

/**
 * A note that is still downloading was opened: its progress, then it opens by itself
 * ([onDismiss] closes the card; the download goes on).
 */
@Composable
fun DownloadingNoteDialog(title: String?, id: String?, onDismiss: () -> Unit) {
    val c = BnTheme.colors
    val items = LocalSyncItems.current
    val status by CloudSync.status.collectAsState()
    val email by CloudSync.email.collectAsState()
    com.badnotes.ink.ui.components.BnDialog(
        visible = id != null, title = "Downloading…", onDismiss = onDismiss, icon = Lucide.Download,
        actions = listOf(com.badnotes.ink.ui.components.BnDialogAction("Close") { onDismiss() }),
    ) {
        val s = id?.let { items.value[it] }
        Text(
            title.orEmpty(), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = BnType.body.copy(color = c.text, fontWeight = FontWeight.SemiBold),
        )
        Spacer(Modifier.height(6.dp))
        val problem = when {
            email == null -> "Sign in to Google Drive to download it."
            s?.state == ItemSync.State.ERROR -> "It couldn't be downloaded yet. It will be tried again."
            status.state == CloudSync.State.ERROR || status.state == CloudSync.State.SIGN_IN -> status.error
            else -> null
        }
        Text(
            problem ?: when (s?.state) {
                ItemSync.State.DOWNLOADING -> (s?.progress ?: -1f).let { f -> if (f >= 0f) "${(f * 100).toInt()}% · it opens when it's here" else "Starting · it opens when it's here" }
                else -> "Waiting its turn · it opens when it's here"
            },
            style = BnType.caption.copy(color = if (problem != null) c.danger else c.muted),
        )
        Spacer(Modifier.height(12.dp))
        val f = if (s?.state == ItemSync.State.DOWNLOADING) s?.progress ?: -1f else -1f
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(c.hairline)) {
            if (f >= 0f) Box(Modifier.fillMaxWidth(f.coerceIn(0.02f, 1f)).height(4.dp).clip(CircleShape).background(c.accent))
        }
    }
}
