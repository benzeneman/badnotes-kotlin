package com.badnotes.ink.ui.editor

import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.outlined.Flag
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.FreeBreakfast
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.AvTimer
import com.badnotes.ink.ui.components.BnM3AlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.badnotes.ink.ui.theme.Accent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val LastMinute = Color(0xFFF08C00)
private val PillColor = Color(0xFF17171A)
private val BreakColor = Color(0xFF2A7660) // BadNotes success

private fun two(n: Long) = n.toString().padStart(2, '0')

/** 05:00, or 1:05:00 past an hour. */
fun hms(seconds: Long): String {
    val h = seconds / 3600; val m = seconds / 60 % 60; val s = seconds % 60
    return if (h > 0) "$h:${two(m)}:${two(s)}" else "${two(m)}:${two(s)}"
}

private fun hundredths(ms: Long) = two(ms / 10 % 100)

/**
 * Time Keeper (GoodNotes) / the Flutter app's timer: one countdown and one stopwatch for the
 * whole app. They go by the wall clock, so they keep running with the note closed or the app in
 * the background; a countdown ending buzzes, plays the notification sound and shows "Time's up"
 * (and a notification). Sessions that ended are kept in History.
 */
object TimeKeeper {
    data class Countdown(
        val total: Long,
        /** When it ends (wall ms) while running; null while paused. */
        val endAt: Long?,
        val pausedLeft: Long,
        val isBreak: Boolean,
        val label: String,
        val startedAt: Long,
    ) {
        fun left(now: Long = System.currentTimeMillis()) = if (endAt != null) endAt - now else pausedLeft
        val paused get() = endAt == null
    }

    data class Stopwatch(
        val focus: Long = 0L,
        val breakMs: Long = 0L,
        /** Since when time isn't counted yet (wall ms), or null while paused. */
        val since: Long? = System.currentTimeMillis(),
        val onBreak: Boolean = false,
        /** Focus time at each lap. */
        val laps: List<Long> = emptyList(),
        val startedAt: Long = System.currentTimeMillis(),
    ) {
        fun counted(now: Long = System.currentTimeMillis()): Stopwatch {
            val s = since ?: return this
            val d = now - s
            return if (onBreak) copy(breakMs = breakMs + d, since = now) else copy(focus = focus + d, since = now)
        }
        val paused get() = since == null
    }

    /** A saved preset ("My modes"). */
    data class Mode(val name: String, val minutes: Int, val isBreak: Boolean)

    /** A finished session, for History. */
    data class Session(val kind: String, val ms: Long, val endedAt: Long, val laps: List<Long>)

    private val _countdown = MutableStateFlow<Countdown?>(null)
    val countdown: StateFlow<Countdown?> = _countdown
    private val _stopwatch = MutableStateFlow<Stopwatch?>(null)
    val stopwatch: StateFlow<Stopwatch?> = _stopwatch
    /** Set when a countdown ends: was it a break. Cleared when the banner goes. */
    val finished = MutableStateFlow<Boolean?>(null)

    private var app: Context? = null
    private var scope: CoroutineScope? = null
    private var watch: Job? = null

    fun init(context: Context, appScope: CoroutineScope) {
        if (app != null) return
        app = context.applicationContext
        scope = appScope
    }

    // ---- countdown ----

    fun start(ms: Long, isBreak: Boolean, label: String) {
        val now = System.currentTimeMillis()
        _countdown.value = Countdown(ms, now + ms, ms, isBreak, label, now)
        finished.value = null
        watchEnd()
    }

    fun pauseOrResume() {
        val c = _countdown.value ?: return
        val now = System.currentTimeMillis()
        _countdown.value = if (c.endAt != null) c.copy(endAt = null, pausedLeft = c.left(now)) else c.copy(endAt = now + c.pausedLeft)
    }

    fun add(minutes: Int) {
        val c = _countdown.value ?: return
        val extra = minutes * 60_000L
        _countdown.value = c.copy(total = c.total + extra, endAt = c.endAt?.plus(extra), pausedLeft = if (c.endAt == null) c.pausedLeft + extra else c.pausedLeft)
    }

    fun reset() {
        val c = _countdown.value ?: return
        val now = System.currentTimeMillis()
        _countdown.value = if (c.endAt != null) c.copy(endAt = now + c.total) else c.copy(pausedLeft = c.total)
    }

    fun stop() {
        _countdown.value?.let { c -> record(if (c.isBreak) "Break" else "Timer", c.total - c.left().coerceAtLeast(0L), emptyList()) }
        _countdown.value = null
        watch?.cancel()
    }

    private fun watchEnd() {
        watch?.cancel()
        watch = scope?.launch {
            while (true) {
                delay(250)
                val c = _countdown.value ?: return@launch
                if (c.endAt != null && c.left() <= 0L) {
                    _countdown.value = null
                    record(if (c.isBreak) "Break" else "Timer", c.total, emptyList())
                    finished.value = c.isBreak
                    alert(c.isBreak)
                    return@launch
                }
            }
        }
    }

    private fun alert(wasBreak: Boolean) {
        val ctx = app ?: return
        runCatching {
            val v = if (android.os.Build.VERSION.SDK_INT >= 31) {
                ctx.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION") ctx.getSystemService(android.os.Vibrator::class.java)
            }
            v?.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300), -1))
        }
        runCatching {
            val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION)
            android.media.RingtoneManager.getRingtone(ctx, uri)?.play()
        }
        runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) return@runCatching
            val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
            nm.createNotificationChannel(android.app.NotificationChannel("timer", "Timer", android.app.NotificationManager.IMPORTANCE_HIGH))
            val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
                android.app.PendingIntent.getActivity(ctx, 7, it, android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            }
            val n = android.app.Notification.Builder(ctx, "timer")
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle(if (wasBreak) "Break over" else "Time's up")
                .setContentText(if (wasBreak) "Back to work" else "Your timer has finished")
                .setAutoCancel(true)
                .apply { if (open != null) setContentIntent(open) }
                .build()
            nm.notify(7, n)
        }
    }

    // ---- stopwatch ----

    fun startStopwatch() { _stopwatch.value = Stopwatch() }

    fun stopwatchPause() {
        val s = _stopwatch.value ?: return
        _stopwatch.value = if (s.paused) s.copy(since = System.currentTimeMillis()) else s.counted().copy(since = null)
    }

    fun stopwatchLap() {
        val s = _stopwatch.value?.counted() ?: return
        _stopwatch.value = s.copy(laps = s.laps + s.focus)
    }

    fun stopwatchBreak() {
        val s = _stopwatch.value?.counted() ?: return
        _stopwatch.value = s.copy(onBreak = !s.onBreak)
    }

    fun stopwatchReset() {
        val s = _stopwatch.value ?: return
        _stopwatch.value = Stopwatch(since = if (s.paused) null else System.currentTimeMillis())
    }

    fun stopStopwatch() {
        _stopwatch.value?.counted()?.let { s -> record("Stopwatch", s.focus, s.laps) }
        _stopwatch.value = null
    }

    // ---- My modes and History (kept in prefs) ----

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("timekeeper", 0)

    fun modes(ctx: Context): List<Mode> = runCatching {
        val a = JSONArray(prefs(ctx).getString("modes", "[]"))
        List(a.length()) { i -> a.getJSONObject(i).let { Mode(it.getString("n"), it.getInt("m"), it.optBoolean("b")) } }
    }.getOrDefault(emptyList())

    fun saveModes(ctx: Context, modes: List<Mode>) {
        val a = JSONArray()
        for (m in modes) a.put(JSONObject().put("n", m.name).put("m", m.minutes).put("b", m.isBreak))
        prefs(ctx).edit().putString("modes", a.toString()).apply()
    }

    fun history(ctx: Context): List<Session> = runCatching {
        val a = JSONArray(prefs(ctx).getString("history", "[]"))
        List(a.length()) { i ->
            a.getJSONObject(i).let { o ->
                val l = o.optJSONArray("l") ?: JSONArray()
                Session(o.getString("k"), o.getLong("ms"), o.getLong("at"), List(l.length()) { l.getLong(it) })
            }
        }
    }.getOrDefault(emptyList())

    fun clearHistory(ctx: Context) = prefs(ctx).edit().remove("history").apply()

    private fun record(kind: String, ms: Long, laps: List<Long>) {
        val ctx = app ?: return
        if (ms < 1000L) return
        val list = (listOf(Session(kind, ms, System.currentTimeMillis(), laps)) + history(ctx)).take(50)
        val a = JSONArray()
        for (s in list) a.put(JSONObject().put("k", s.kind).put("ms", s.ms).put("at", s.endedAt).put("l", JSONArray().apply { s.laps.forEach { put(it) } }))
        prefs(ctx).edit().putString("history", a.toString()).apply()
    }
}

// ---------------------------------------------------------------- UI

/** Accessories → Timer: a new session (Timer or Stopwatch), and History. */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TimerDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var isBreak by remember { mutableStateOf(false) }
    var minutes by remember { mutableIntStateOf(25) }
    /** A typed length (ms), which can have hours and seconds. */
    var custom by remember { mutableStateOf<Long?>(null) }
    var typing by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var modes by remember { mutableStateOf(TimeKeeper.modes(context)) }
    var history by remember { mutableStateOf(TimeKeeper.history(context)) }
    var label by remember { mutableStateOf("Timer") }
    var more by remember { mutableStateOf(false) }
    val length = custom ?: (minutes * 60_000L)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current

    val bc = com.badnotes.ink.ui.theme.BnTheme.colors
    Dialog(onDismissRequest = onDismiss) {
        val cardShape = RoundedCornerShape(18.dp)
        Box(
            Modifier.widthIn(max = 340.dp).padding(16.dp)
                .shadow(16.dp, cardShape, ambientColor = Color(0x2E000000), spotColor = Color(0x2E000000))
                .background(bc.surface, cardShape).border(1.dp, bc.hairline, cardShape),
        ) {
            Column(Modifier.padding(16.dp).heightIn(max = 640.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                com.badnotes.ink.ui.components.BnSegmented(
                    listOf(com.badnotes.ink.ui.components.BnSegment(0, "Timer"), com.badnotes.ink.ui.components.BnSegment(1, "Stopwatch")),
                    if (tab == 2) 0 else tab, { tab = it }, Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))
                when (tab) {
                    0 -> {
                        TimerDial(
                            minutes = minutes,
                            reading = hms(length / 1000),
                            color = if (isBreak) BreakColor else Accent,
                            onChanged = { m ->
                                val next = m.coerceIn(1, DIAL_MAX)
                                if (next != minutes || custom != null) {
                                    if (next % 5 == 0) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                    minutes = next; custom = null; label = if (isBreak) "Break" else "Timer"
                                }
                            },
                            onTapCenter = { typing = true },
                        )
                        Spacer(Modifier.height(16.dp))
                        androidx.compose.foundation.layout.FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (m in listOf(5, 10, 25, 45)) {
                                com.badnotes.ink.ui.components.BnChip(if (m == 5) "5 min" else "$m", selected = custom == null && minutes == m) {
                                    minutes = m; custom = null; label = if (isBreak) "Break" else "Timer"
                                }
                            }
                            com.badnotes.ink.ui.components.BnChip("+ custom", selected = custom != null) { typing = true }
                            com.badnotes.ink.ui.components.BnChip("Break", selected = isBreak, icon = Icons.Outlined.FreeBreakfast) {
                                isBreak = !isBreak; minutes = if (isBreak) 5 else 25; custom = null; label = if (isBreak) "Break" else "Timer"
                            }
                        }
                        // this app's own modes and history, out of the way
                        if (more) Text("MY MODES", style = MaterialTheme.typography.labelSmall, color = Color.Gray, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
                        if (more) Row(Modifier.horizontalScroll(rememberScrollState()).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            for (mode in modes) {
                                var menu by remember(mode) { mutableStateOf(false) }
                                Box {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (mode.isBreak) BreakColor.copy(alpha = 0.14f) else Accent.copy(alpha = 0.12f),
                                        modifier = Modifier.combinedClickable(
                                            onClick = { minutes = mode.minutes; custom = null; isBreak = mode.isBreak; label = mode.name },
                                            onLongClick = { menu = true },
                                        ),
                                    ) {
                                        Text("${mode.name} · ${mode.minutes}m", Modifier.padding(horizontal = 10.dp, vertical = 7.dp), style = MaterialTheme.typography.labelLarge)
                                    }
                                    com.badnotes.ink.ui.components.BnM3DropdownMenu(menu, onDismissRequest = { menu = false }) {
                                        androidx.compose.material3.DropdownMenuItem(text = { Text("Delete mode") }, onClick = {
                                            menu = false
                                            modes = modes - mode
                                            TimeKeeper.saveModes(context, modes)
                                        })
                                    }
                                }
                            }
                            TextButton(onClick = { naming = true }) { Text("+ Save as mode") }
                        }
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            com.badnotes.ink.ui.components.BnButton("Reset", { minutes = if (isBreak) 5 else 25; custom = null })
                            com.badnotes.ink.ui.components.BnButton(
                                "Start", { TimeKeeper.start(length, isBreak, label); onDismiss() },
                                kind = com.badnotes.ink.ui.components.BnButtonKind.Primary, icon = Icons.Filled.PlayArrow,
                            )
                        }
                    }
                    1 -> {
                        StopwatchReading(0L)
                        Text(
                            "Counts your focus time, with laps and breaks.", style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 8.dp),
                        )
                        com.badnotes.ink.ui.components.BnButton(
                            "Start", { TimeKeeper.startStopwatch(); onDismiss() },
                            kind = com.badnotes.ink.ui.components.BnButtonKind.Primary, icon = Icons.Filled.PlayArrow,
                        )
                    }
                    else -> {
                        if (history.isEmpty()) {
                            Text("No sessions yet.", color = Color.Gray, modifier = Modifier.padding(16.dp))
                        } else {
                            val fmt = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT) }
                            for (s in history) {
                                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(s.kind, style = MaterialTheme.typography.bodyMedium)
                                        Text(fmt.format(java.util.Date(s.endedAt)) + if (s.laps.isNotEmpty()) " · ${s.laps.size} laps" else "", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                    }
                                    Text(hms(s.ms / 1000), style = MaterialTheme.typography.titleMedium)
                                }
                                HorizontalDivider()
                            }
                            TextButton(onClick = { TimeKeeper.clearHistory(context); history = emptyList() }) { Text("Clear history") }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                com.badnotes.ink.ui.components.BnButton(
                    if (tab == 2) "Back" else if (more) "Fewer options" else "More options",
                    {
                        if (tab == 2) tab = 0 else if (!more) more = true else { tab = 2; history = TimeKeeper.history(context) }
                    },
                    kind = com.badnotes.ink.ui.components.BnButtonKind.Quiet, height = 32.dp,
                )
                if (more && tab != 2) com.badnotes.ink.ui.components.BnButton(
                    "History", { tab = 2; history = TimeKeeper.history(context) },
                    kind = com.badnotes.ink.ui.components.BnButtonKind.Quiet, height = 32.dp,
                )
            }
        }
    }

    if (typing) {
        CustomTimeDialog(onDone = { ms -> typing = false; if (ms > 0) { custom = ms; minutes = (ms / 60_000L).toInt().coerceAtLeast(1) } }, onDismiss = { typing = false })
    }
    if (naming) {
        var name by remember { mutableStateOf("Pomodoro") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save as mode") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name") }) },
            confirmButton = {
                TextButton(onClick = {
                    naming = false
                    modes = modes + TimeKeeper.Mode(name.trim().ifEmpty { "Mode" }.take(20), (length / 60_000L).toInt().coerceAtLeast(1), isBreak)
                    TimeKeeper.saveModes(context, modes)
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
}

private const val DIAL_MAX = 720

/** A ring to drag round (once round = 12 hours, in 5-minute steps); tap the middle to type a time. */
@Composable
private fun TimerDial(minutes: Int, reading: String, color: Color, onChanged: (Int) -> Unit, onTapCenter: () -> Unit) {
    val track = com.badnotes.ink.ui.theme.BnTheme.colors.accentTint
    val tickColor = com.badnotes.ink.ui.theme.BnTheme.colors.faint
    var size by remember { mutableIntStateOf(1) }
    fun drag(o: Offset) {
        val c = size / 2f
        // The middle is for typing a time, not for turning.
        if (kotlin.math.hypot(o.x - c, o.y - c) < c * 0.55f) return
        val turn = ((atan2(o.y - c, o.x - c) + PI / 2) % (2 * PI) + 2 * PI) % (2 * PI) / (2 * PI)
        val next = ((turn * DIAL_MAX / 5).roundToInt() * 5)
        if (abs(next - minutes) > DIAL_MAX / 2) return
        onChanged(next)
    }
    Box(
        Modifier.size(210.dp)
            .onSizeChanged { size = it.width }
            .pointerInputDial(onDrag = { drag(it) }),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(210.dp)) {
            val stroke = 14.dp.toPx()
            val r = this.size.minDimension / 2 - stroke
            val cc = center
            drawCircle(track, r, cc, style = Stroke(stroke))
            val turn = minutes.coerceAtMost(DIAL_MAX) / DIAL_MAX.toFloat()
            drawArc(color, -90f, turn * 360f, false, topLeft = Offset(cc.x - r, cc.y - r), size = androidx.compose.ui.geometry.Size(2 * r, 2 * r), style = Stroke(stroke, cap = StrokeCap.Round))
            for (i in 0 until 12) {
                val a = -PI / 2 + i * PI / 6
                val dx = cos(a).toFloat(); val dy = sin(a).toFloat()
                val len = if (i % 3 == 0) 8.dp.toPx() else 4.dp.toPx()
                drawLine(tickColor, Offset(cc.x + dx * (r - stroke), cc.y + dy * (r - stroke)), Offset(cc.x + dx * (r - stroke - len), cc.y + dy * (r - stroke - len)), 2.dp.toPx(), StrokeCap.Round)
            }
            val ka = -PI / 2 + turn * 2 * PI
            val k = Offset(cc.x + cos(ka).toFloat() * r, cc.y + sin(ka).toFloat() * r)
            drawCircle(Color.White, stroke * 0.85f, k)
            drawCircle(color, stroke * 0.5f, k)
        }
        Column(
            Modifier.padding(16.dp).clickable(onClick = onTapCenter),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                reading, fontSize = if (reading.length > 5) 34.sp else 44.sp, fontWeight = FontWeight.Bold,
                lineHeight = if (reading.length > 5) 34.sp else 44.sp, letterSpacing = (-1).sp,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
            )
            Text("tap to type", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
    }
}

private fun Modifier.pointerInputDial(onDrag: (Offset) -> Unit): Modifier =
    this.then(
        Modifier.pointerInput(Unit) {
            detectTapGestures(onPress = { onDrag(it) })
        }.pointerInput(Unit) {
            detectDragGestures(onDragStart = { onDrag(it) }) { change, _ -> onDrag(change.position) }
        },
    )

@Composable
private fun CustomTimeDialog(onDone: (Long) -> Unit, onDismiss: () -> Unit) {
    var h by remember { mutableStateOf("") }
    var m by remember { mutableStateOf("") }
    var s by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom time") },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val kb = KeyboardOptions(keyboardType = KeyboardType.Number)
                OutlinedTextField(h, { h = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f), label = { Text("Hours") }, singleLine = true, keyboardOptions = kb)
                OutlinedTextField(m, { m = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f), label = { Text("Minutes") }, singleLine = true, keyboardOptions = kb)
                OutlinedTextField(s, { s = it.filter(Char::isDigit).take(3) }, Modifier.weight(1f), label = { Text("Seconds") }, singleLine = true, keyboardOptions = kb)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val ms = ((h.toLongOrNull() ?: 0) * 3600 + (m.toLongOrNull() ?: 0) * 60 + (s.toLongOrNull() ?: 0)) * 1000
                onDone(ms)
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun StopwatchReading(ms: Long) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(hms(ms / 1000), fontSize = 52.sp, fontWeight = FontWeight.Bold)
        Text(".${hundredths(ms)}", fontSize = 26.sp, color = Color.Gray, modifier = Modifier.padding(bottom = 6.dp))
    }
}

/**
 * The running timer and stopwatch as dark pills (orange in a countdown's last minute) with a
 * pause button; tap for its card, drag it anywhere. Shown at the top of the editor.
 */
@Composable
fun TimeKeeperPills(modifier: Modifier = Modifier) {
    val countdown by TimeKeeper.countdown.collectAsState()
    val stopwatch by TimeKeeper.stopwatch.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(countdown != null || stopwatch != null) {
        while (countdown != null || stopwatch != null) {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    var card by remember { mutableIntStateOf(0) } // 1 = timer card, 2 = stopwatch card
    var dx by remember { mutableStateOf(0f) }
    var dy by remember { mutableStateOf(0f) }
    Row(
        modifier.offset { IntOffset(dx.roundToInt(), dy.roundToInt()) }
            .pointerInput(Unit) { detectDragGestures { _, d -> dx += d.x; dy += d.y } },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        countdown?.let { c ->
            val left = c.left(now).coerceAtLeast(0L)
            val last = !c.paused && left < 60_000L
            Pill(
                icon = if (c.isBreak) Icons.Outlined.FreeBreakfast else Icons.Outlined.Timer,
                text = hms((left + 999) / 1000),
                color = if (last) LastMinute else PillColor,
                paused = c.paused,
                onPause = TimeKeeper::pauseOrResume,
                onTap = { card = 1 },
            )
        }
        stopwatch?.let { s0 ->
            val s = s0.counted(now)
            Pill(
                icon = if (s.onBreak) Icons.Outlined.FreeBreakfast else Icons.Outlined.AvTimer,
                text = hms((if (s.onBreak) s.breakMs else s.focus) / 1000),
                color = PillColor,
                paused = s.paused,
                onPause = TimeKeeper::stopwatchPause,
                onTap = { card = 2 },
            )
        }
    }
    if (card == 1) {
        val c = countdown
        if (c == null) card = 0 else CountdownCard(c, now) { card = 0 }
    }
    if (card == 2) {
        val s = stopwatch
        if (s == null) card = 0 else StopwatchCard(s) { card = 0 }
    }
}

@Composable
private fun Pill(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color, paused: Boolean, onPause: () -> Unit, onTap: () -> Unit) {
    Surface(shape = RoundedCornerShape(50), color = color, shadowElevation = 4.dp, modifier = Modifier.height(34.dp).clickable(onClick = onTap)) {
        Row(Modifier.padding(start = 12.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"))
            IconButton(onClick = onPause, modifier = Modifier.size(32.dp)) {
                Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, if (paused) "Resume" else "Pause", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun CountdownCard(c: TimeKeeper.Countdown, now: Long, onClose: () -> Unit) {
    val left = c.left(now).coerceAtLeast(0L)
    val last = !c.paused && left < 60_000L
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.widthIn(max = 340.dp)) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(c.label, style = MaterialTheme.typography.titleMedium)
                Box(Modifier.size(200.dp).padding(top = 12.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { if (c.total == 0L) 0f else (left.toFloat() / c.total).coerceIn(0f, 1f) },
                        modifier = Modifier.size(188.dp), strokeWidth = 12.dp, strokeCap = StrokeCap.Round,
                        color = if (last) LastMinute else Accent, trackColor = com.badnotes.ink.ui.theme.BnTheme.colors.accentTint,
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(hms((left + 999) / 1000), fontSize = 40.sp, fontWeight = FontWeight.Bold)
                        Text("of ${hms(c.total / 1000)}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                }
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (m in listOf(1, 5, 10)) com.badnotes.ink.ui.components.BnChip("+$m min") { TimeKeeper.add(m) }
                }
                Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.badnotes.ink.ui.components.BnButton("Reset", TimeKeeper::reset)
                    com.badnotes.ink.ui.components.BnButton(
                        if (c.paused) "Resume" else "Pause", TimeKeeper::pauseOrResume,
                        kind = com.badnotes.ink.ui.components.BnButtonKind.Primary,
                        icon = if (c.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    )
                    com.badnotes.ink.ui.components.BnButton("Stop", { TimeKeeper.stop(); onClose() }, kind = com.badnotes.ink.ui.components.BnButtonKind.Destructive)
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun StopwatchCard(s0: TimeKeeper.Stopwatch, onClose: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(40) } }
    val s = s0.counted(now)
    Dialog(onDismissRequest = onClose) {
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.widthIn(max = 360.dp)) {
            Column(Modifier.padding(16.dp).heightIn(max = 560.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (s.onBreak) "On a break" else "Stopwatch", style = MaterialTheme.typography.titleMedium)
                StopwatchReading(s.focus)
                Text("${hms(s.breakMs / 1000)} break", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                for (i in s.laps.indices.reversed()) {
                    HorizontalDivider(Modifier.padding(top = 6.dp))
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text("Lap ${i + 1}", Modifier.weight(1f))
                        val lap = s.laps[i] - (if (i > 0) s.laps[i - 1] else 0L)
                        Text("${hms(lap / 1000)}.${hundredths(lap)}")
                    }
                }
                androidx.compose.foundation.layout.FlowRow(
                    Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    com.badnotes.ink.ui.components.BnButton("Lap", if (s.paused) null else TimeKeeper::stopwatchLap, icon = Icons.Outlined.Flag)
                    com.badnotes.ink.ui.components.BnButton(
                        if (s.paused) "Resume" else "Pause", TimeKeeper::stopwatchPause,
                        kind = com.badnotes.ink.ui.components.BnButtonKind.Primary,
                        icon = if (s.paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    )
                    com.badnotes.ink.ui.components.BnButton(
                        if (s.onBreak) "Focus" else "Break", TimeKeeper::stopwatchBreak,
                        icon = if (s.onBreak) Icons.Outlined.Timer else Icons.Outlined.FreeBreakfast,
                    )
                    com.badnotes.ink.ui.components.BnButton("Reset", TimeKeeper::stopwatchReset, icon = Icons.Filled.Replay)
                    com.badnotes.ink.ui.components.BnButton("Stop", { TimeKeeper.stopStopwatch(); onClose() }, kind = com.badnotes.ink.ui.components.BnButtonKind.Destructive)
                }
            }
        }
    }
}

/** "Time's up" for 10 seconds, with "Break 5 min" (or "Break over"). */
@Composable
fun TimeUpBanner(modifier: Modifier = Modifier) {
    val wasBreak by TimeKeeper.finished.collectAsState()
    val b = wasBreak ?: return
    LaunchedEffect(b) {
        delay(10_000)
        TimeKeeper.finished.value = null
    }
    Surface(shape = RoundedCornerShape(14.dp), color = PillColor, shadowElevation = 6.dp, modifier = modifier) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Timer, null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(if (b) "Break over" else "Time's up", color = Color.White, fontWeight = FontWeight.Bold)
            if (!b) {
                TextButton(onClick = { TimeKeeper.start(5 * 60_000L, true, "Break") }) { Text("Break 5 min", color = Color(0xFF9DB2FF)) }
            }
            TextButton(onClick = { TimeKeeper.finished.value = null }) { Text("OK", color = Color.White) }
        }
    }
}
