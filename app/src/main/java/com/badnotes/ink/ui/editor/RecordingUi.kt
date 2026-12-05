package com.badnotes.ink.ui.editor

import com.badnotes.ink.ui.components.bnFrosted
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Speaker
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.badnotes.ink.audio.AudioNotes
import com.badnotes.ink.audio.PlaybackMode
import com.badnotes.ink.audio.Recording
import com.badnotes.ink.ui.theme.Accent
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val Danger = Color(0xFFD93025)

/** What the last recording took, remembered for the next one. */
object RecordingPrefs {
    private fun prefs(c: Context) = c.getSharedPreferences("recording", Context.MODE_PRIVATE)

    data class Choice(val audio: Boolean, val mic: Boolean, val device: Boolean)

    fun load(c: Context): Choice = prefs(c).let { Choice(it.getBoolean("audio", true), it.getBoolean("mic", true), it.getBoolean("device", false)) }

    fun save(c: Context, ch: Choice) = prefs(c).edit().putBoolean("audio", ch.audio).putBoolean("mic", ch.mic).putBoolean("device", ch.device).apply()

    fun mode(c: Context): PlaybackMode =
        runCatching { PlaybackMode.valueOf(prefs(c).getString("mode", PlaybackMode.REVEAL.name)!!) }.getOrDefault(PlaybackMode.REVEAL)

    fun saveMode(c: Context, m: PlaybackMode) = prefs(c).edit().putString("mode", m.name).apply()
}

/** Before recording (BadNotes): sound on or off, and from the microphone, the tablet's own sound, or both. */
@Composable
fun RecordOptionsDialog(initial: RecordingPrefs.Choice, onStart: (RecordingPrefs.Choice) -> Unit, onDismiss: () -> Unit) {
    var audio by remember { mutableStateOf(initial.audio) }
    var mic by remember { mutableStateOf(initial.mic) }
    var device by remember { mutableStateOf(initial.device) }
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    val t = com.badnotes.ink.ui.theme.BnType
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(380.dp).bnFrosted(c).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("New recording", style = t.title.copy(color = c.text, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
            Text("Everything you write is recorded, to play back later.", style = t.caption.copy(color = c.muted))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Record sound", style = t.body.copy(color = c.text))
                    Text(if (audio) "Choose where the sound comes from" else "Only the writing is recorded", style = t.caption.copy(color = c.muted))
                }
                com.badnotes.ink.ui.components.BnToggle(audio, { audio = it })
            }
            SourceRow(Icons.Outlined.Mic, "Microphone", "Your voice and the room", mic, enabled = audio) { mic = it }
            SourceRow(Icons.Outlined.Speaker, "Device audio", "What plays on the tablet: a video, a lecture", device, enabled = audio) { device = it }
            if (audio && !mic && !device) Text("Tick Microphone or Device audio to record sound.", style = t.caption.copy(color = c.danger))
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.badnotes.ink.ui.components.BnButton("Cancel", onDismiss, Modifier.weight(1f), expand = true)
                com.badnotes.ink.ui.components.BnButton(
                    "Start recording",
                    // sound on needs a source ticked
                    if (audio && !mic && !device) null else { { onStart(RecordingPrefs.Choice(audio, mic, device)) } },
                    Modifier.weight(1f), kind = com.badnotes.ink.ui.components.BnButtonKind.Primary,
                    icon = Icons.Filled.FiberManualRecord, expand = true,
                )
            }
        }
    }
}

@Composable
private fun SourceRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, caption: String, value: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    val t = com.badnotes.ink.ui.theme.BnType
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else 0.45f }.clip(shape)
            .background(if (value) c.accentTint else c.sunkenSoft)
            .clickable(enabled = enabled) { onChange(!value) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = c.text2)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = t.body.copy(color = c.text, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
            Text(caption, style = t.micro.copy(color = c.muted))
        }
        Checkbox(checked = value, onCheckedChange = if (enabled) onChange else null, enabled = enabled)
    }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}

/** While recording (BadNotes): a white pill with a red stop square, the time, and what's being recorded. */
@Composable
fun RecordingPill(live: AudioNotes.Live, onStop: () -> Unit) {
    val c = com.badnotes.ink.ui.theme.BnTheme.colors
    var now by remember { mutableLongStateOf(android.os.SystemClock.uptimeMillis()) }
    LaunchedEffect(live) {
        while (true) {
            now = android.os.SystemClock.uptimeMillis()
            delay(250)
        }
    }
    val red = Color(0xFFE5483B)
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.shadow(6.dp, shape, ambientColor = Color(0x42000000), spotColor = Color(0x42000000))
            .background(c.surface, shape).padding(start = 6.dp, top = 6.dp, end = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(red).clickable(onClickLabel = "Stop recording", onClick = onStop),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(14.dp).background(Color.White, RoundedCornerShape(3.dp))) }
        Spacer(Modifier.width(10.dp))
        Text(
            if (live.starting) "00:00" else clock(now - live.sinceUptime),
            style = com.badnotes.ink.ui.theme.BnType.bodyLarge.copy(
                color = red, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(1.dp, 22.dp).background(c.hairline))
        Spacer(Modifier.width(10.dp))
        Icon(if (live.audio) Icons.Outlined.MicNone else Icons.Outlined.Gesture, null, tint = c.text2, modifier = Modifier.size(20.dp))
    }
}

/** The playing position, updated about 10 times a second. */
@Composable
private fun rememberPosition(audio: AudioNotes, key: Any?): Long {
    var pos by remember { mutableLongStateOf(0L) }
    LaunchedEffect(key) {
        while (true) {
            pos = audio.positionMs() ?: 0L
            delay(100)
        }
    }
    return pos
}

/** Play/pause, time, seek bar, speed: for the recording loaded. */
@Composable
private fun PlayerControls(audio: AudioNotes, player: AudioNotes.Player, rec: Recording, compact: Boolean) {
    val pos = rememberPosition(audio, player)
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (player.playing) audio.pause() else audio.resume() }) {
                Icon(if (player.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (player.playing) "Pause" else "Play", tint = Accent)
            }
            Text(clock(if (dragging) dragValue.toLong() else pos), style = MaterialTheme.typography.labelMedium)
            Slider(
                value = if (dragging) dragValue else pos.toFloat().coerceIn(0f, rec.durationMs.toFloat()),
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = { audio.seek(dragValue.toLong()); dragging = false },
                valueRange = 0f..rec.durationMs.toFloat().coerceAtLeast(1f),
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text(clock(rec.durationMs), style = MaterialTheme.typography.labelMedium, color = Color.Gray)
        }
        if (!compact) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Speed", style = MaterialTheme.typography.labelMedium, color = Color.Gray, modifier = Modifier.padding(start = 12.dp, end = 4.dp))
                for (s in floatArrayOf(0.5f, 1f, 1.5f, 2f)) {
                    FilterChip(
                        selected = player.speed == s,
                        onClick = { audio.setSpeed(s) },
                        label = { Text(if (s == 1f) "1×" else "${s}×") },
                    )
                }
            }
        }
    }
}

/**
 * The note's recordings (Audio Clip 1, 2…); tapped, one plays and opens with its seek bar and
 * speed. Under them how the notes play back, each way shown by a small preview that plays on
 * its own; New recording last.
 */
@Composable
fun RecordingsPanel(
    audio: AudioNotes,
    recordings: List<Recording>,
    player: AudioNotes.Player?,
    recording: Boolean,
    mode: PlaybackMode,
    onMode: (PlaybackMode) -> Unit,
    onPlay: (Int) -> Unit,
    onRecord: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** Inside the pages panel's Audio tab: no card of its own, no title, fills the tab. */
    embedded: Boolean = false,
) {
    var confirmDelete by remember { mutableStateOf<Int?>(null) }
    val frame: @Composable (@Composable () -> Unit) -> Unit = if (embedded) { body -> Box(modifier.fillMaxSize()) { body() } }
    else { body -> Surface(modifier.width(380.dp), shape = RoundedCornerShape(20.dp), shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) { body() } }
    frame {
        Column(
            (if (embedded) Modifier.fillMaxSize() else Modifier.heightIn(max = 620.dp)).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = if (embedded) 4.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!embedded) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Recordings", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
            }
            if (recordings.isEmpty()) {
                Text(
                    "No recordings yet. Record while you write, then play it back with the ink.",
                    style = MaterialTheme.typography.bodyMedium, color = Color.Gray,
                )
            }
            recordings.forEachIndexed { i, r ->
                val open = player?.index == i
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (open) Accent.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceVariant,
                    border = if (open) BorderStroke(1.dp, Accent.copy(alpha = 0.5f)) else null,
                ) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !recording) { if (!open) onPlay(i) }.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(34.dp).background(Accent.copy(alpha = 0.15f), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(if (r.hasAudio) Icons.Filled.PlayArrow else Icons.Outlined.Gesture, null, tint = Accent)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Audio Clip ${i + 1}", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    whenText(r.startedAt) + " · " + clock(r.durationMs) + if (r.hasAudio) "" else " · Writing only",
                                    style = MaterialTheme.typography.bodySmall, color = Color.Gray,
                                )
                            }
                            IconButton(onClick = { confirmDelete = i }) { Icon(Icons.Outlined.Delete, "Delete clip", tint = Color.Gray) }
                        }
                        if (open && player != null) {
                            Box(Modifier.padding(start = 4.dp, end = 8.dp, bottom = 8.dp)) {
                                PlayerControls(audio, player, r, compact = false)
                            }
                        }
                    }
                }
            }
            Text("Notes playback", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
            for (m in PlaybackMode.entries) {
                val selected = m == mode
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) Accent.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Accent else Color(0x22000000)),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onMode(m) },
                ) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PlaybackPreview(m)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.title, style = MaterialTheme.typography.titleSmall)
                            Text(m.caption, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                        if (m != PlaybackMode.STATIC) com.badnotes.ink.ui.pro.ProLockBadge()
                    }
                }
            }
            FilledTonalButton(onClick = onRecord, modifier = Modifier.fillMaxWidth()) {
                Icon(if (recording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord, null, tint = Danger, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (recording) "Stop recording" else "New recording")
            }
        }
    }
    confirmDelete?.let { i ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete Audio Clip ${i + 1}?") },
            text = { Text("Its sound is deleted. The ink stays on the page.") },
            confirmButton = { TextButton(onClick = { confirmDelete = null; audio.delete(i) }) { Text("Delete", color = Danger) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

/** A small floating player while a clip is loaded and the panel is closed. */
@Composable
fun PlayerBar(audio: AudioNotes, player: AudioNotes.Player, rec: Recording, index: Int, mode: PlaybackMode, onOpen: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.width(460.dp), shape = RoundedCornerShape(18.dp), shadowElevation = 6.dp, color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.clickable(onClick = onOpen).padding(start = 8.dp, end = 4.dp)) {
                Text("Clip ${index + 1}", style = MaterialTheme.typography.labelLarge)
                Text(mode.title, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
            Box(Modifier.weight(1f)) { PlayerControls(audio, player, rec, compact = true) }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Stop playing") }
        }
    }
}

private val months = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** "Today, 14:20", "Yesterday, 18:02" or "21 Nov, 09:15". */
private fun whenText(ms: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val midnight = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    val time = "%02d:%02d".format(c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE))
    return when {
        ms >= midnight -> "Today, $time"
        ms >= midnight - 86_400_000L -> "Yesterday, $time"
        else -> "${c.get(java.util.Calendar.DAY_OF_MONTH)} ${months[c.get(java.util.Calendar.MONTH)]}, $time"
    }
}

/** A handwritten loop line written over and over, the way [mode] plays notes back. */
@Composable
fun PlaybackPreview(mode: PlaybackMode) {
    val t by rememberInfiniteTransition(label = "preview").animateFloat(
        0f, 1.25f, infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    val ink = MaterialTheme.colorScheme.onSurface
    Box(Modifier.size(width = 92.dp, height = 52.dp).clip(RoundedCornerShape(10.dp)).background(Color.White)) {
        Canvas(Modifier.size(width = 92.dp, height = 52.dp)) {
            val n = 120
            val pts = List(n + 1) { i ->
                // A prolate trochoid: a row of handwriting-like loops.
                val u = i / n.toFloat()
                val a = u * 4f * 2f * PI.toFloat()
                Offset(
                    size.width * (0.1f + 0.8f * u) - 6.dp.toPx() * sin(a),
                    size.height * 0.52f - 10.dp.toPx() * cos(a) * 0.9f,
                )
            }
            fun path(upTo: Float): Path {
                val p = Path()
                val k = (upTo.coerceIn(0f, 1f) * n).toInt()
                p.moveTo(pts[0].x, pts[0].y)
                for (i in 1..k) p.lineTo(pts[i].x, pts[i].y)
                return p
            }
            val style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            val progress = t.coerceAtMost(1f)
            when (mode) {
                PlaybackMode.STATIC -> drawPath(path(1f), ink, style = style)
                PlaybackMode.REVEAL -> drawPath(path(progress), ink, style = style)
                PlaybackMode.SPOTLIGHT -> {
                    drawPath(path(1f), ink.copy(alpha = 0.28f), style = style)
                    drawPath(path(progress), ink, style = style)
                }
            }
        }
    }
}
