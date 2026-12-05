package com.badnotes.ink.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Google Drive sync: sign-in, settings, when to sync, and one sync at a time.
 *
 * Settings (SharedPreferences "cloud_sync", this device only): `email`, `auto` (sync after
 * changes, default on), `background` (every 30 min while the app is closed, default on),
 * `wifiOnly` (default on), `recordings` (default off), `lastSync`, `lastError`.
 *
 * When: after changes, by [SyncTrigger] (10 s after the pen rests, at most 2 min after the first
 * change, 2 s after leaving a note), in this process while the app is open; through WorkManager
 * when the app goes to the background or the network/battery isn't right yet (it waits for them).
 * Sync runs on its own low-priority thread; progress reaches the UI at most 4 times a second.
 * Every account display (header button, profile menu, Settings) reads [email] and [status].
 */
object CloudSync {
    enum class State { OFF, IDLE, SYNCING, OK, ERROR, SIGN_IN }

    data class Status(
        val state: State = State.OFF,
        val line: String = "",
        val done: Int = 0,
        val total: Int = 0,
        val lastSync: Long = 0L,
        val error: String? = null,
        /** While syncing: what is going on (the ring and "Uploading 3 of 12 notes"). */
        val progress: SyncProgress? = null,
        /** Changes wait for this (e.g. "Waiting for Wi-Fi"), or null. */
        val waiting: String? = null,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status
    private val _email = MutableStateFlow<String?>(null)
    val email: StateFlow<String?> = _email
    val auto = MutableStateFlow(true)
    val background = MutableStateFlow(true)
    val wifiOnly = MutableStateFlow(true)
    val recordings = MutableStateFlow(false)

    /** Each note's sync state for its badge (only notes with something to show). */
    private val _items = MutableStateFlow<Map<String, ItemSync>>(emptyMap())
    val items: StateFlow<Map<String, ItemSync>> = _items

    /** A placeholder the user opened: downloaded before the others. */
    @Volatile private var wanted: String? = null

    /** Goes up when sync changed notes here (home reloads its list). */
    private val _localChanges = MutableStateFlow(0)
    val localChanges: StateFlow<Int> = _localChanges

    private val thread = Executors.newSingleThreadExecutor { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "cloud-sync")
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + thread)
    private val mutex = Mutex()
    private val lock = Any()
    private var job: Job? = null
    @Volatile private var again = false
    private var timer: Job? = null
    private val trigger = SyncTrigger()
    private lateinit var app: Context
    private var lastEmit = 0L
    private var lastItemEmit = 0L

    private const val PERIODIC = "cloud-sync-periodic"
    private const val ONCE = "cloud-sync-soon"
    private const val CHANNEL = "cloud_sync"
    private const val NOTIFY_ID = 4107

    private fun prefs(c: Context) = c.getSharedPreferences("cloud_sync", Context.MODE_PRIVATE)

    /** At app start (BadNotesApp). Cheap: reads a few settings. */
    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        SyncLog.init(app)
        val p = prefs(app)
        _email.value = p.getString("email", null)
        auto.value = p.getBoolean("auto", true)
        background.value = p.getBoolean("background", true)
        wifiOnly.value = p.getBoolean("wifiOnly", true)
        recordings.value = p.getBoolean("recordings", false)
        val error = p.getString("lastError", null)
        _status.value = Status(
            state = when {
                _email.value == null -> State.OFF
                p.getBoolean("needsSignIn", false) -> State.SIGN_IN
                error != null -> State.ERROR
                else -> State.IDLE
            },
            lastSync = p.getLong("lastSync", 0L), error = error,
        )
        schedule(app)
        if (_email.value != null) scope.launch { Placeholders.refresh(app) }
        // the library (folders, tags, stars, quick notes, locks) changed here: sync after a rest.
        // While a sync runs it is that sync applying the cloud's library: not a change of ours.
        scope.launch {
            combine(
                com.badnotes.ink.data.Folders.all, com.badnotes.ink.data.NoteTags.book, com.badnotes.ink.data.Favorites.ids,
                com.badnotes.ink.ui.home.QuickBoard.items, com.badnotes.ink.data.NoteLocks.book,
            ) { _, _, _, _, _ -> Unit }.drop(1).collect { if (job?.isActive != true) localEdit(app) }
        }
    }

    val signedIn: Boolean get() = _email.value != null

    // ------------------------------------------------------------------ settings

    fun setAuto(c: Context, on: Boolean) {
        auto.value = on
        prefs(c).edit().putBoolean("auto", on).apply()
        if (on) requestSoon(c, 3_000) else synchronized(lock) { timer?.cancel(); trigger.started() }
    }

    fun setBackground(c: Context, on: Boolean) {
        background.value = on
        prefs(c).edit().putBoolean("background", on).apply()
        schedule(c)
    }

    fun setWifiOnly(c: Context, on: Boolean) {
        wifiOnly.value = on
        prefs(c).edit().putBoolean("wifiOnly", on).apply()
        schedule(c)
    }

    fun setRecordings(c: Context, on: Boolean) {
        recordings.value = on
        prefs(c).edit().putBoolean("recordings", on).apply()
        if (on) requestSoon(c, 3_000)
    }

    // ------------------------------------------------------------------ sign-in

    sealed interface SignIn {
        data object Done : SignIn
        data class NeedsUi(val intent: PendingIntent) : SignIn
        data class Failed(val message: String) : SignIn
    }

    /** Starts signing in (or signing in again): Google's screen is needed unless access was given before. */
    suspend fun beginSignIn(c: Context): SignIn = when (val o = GoogleAuth.authorize(c, null)) {
        is GoogleAuth.Outcome.Token -> finish(c, o.token)
        is GoogleAuth.Outcome.NeedsUi -> SignIn.NeedsUi(o.intent)
        is GoogleAuth.Outcome.Failed -> SignIn.Failed(o.message).also { SyncLog.add("sign-in failed: ${o.message}") }
    }

    /** Google's screen closed with [data]. */
    suspend fun finishSignIn(c: Context, data: Intent?): SignIn = when (val o = GoogleAuth.fromIntent(c, data)) {
        is GoogleAuth.Outcome.Token -> finish(c, o.token)
        is GoogleAuth.Outcome.NeedsUi -> SignIn.Failed("Google sign-in didn't finish")
        is GoogleAuth.Outcome.Failed -> SignIn.Failed(o.message)
    }

    private suspend fun finish(c: Context, token: String): SignIn {
        val drive = DriveClient(object : TokenSource {
            override suspend fun token() = token
            override suspend fun invalidate(token: String) { throw AuthRequired("Google sign-in expired") }
        }) { SyncLog.add(it) }
        val found: String? = try {
            kotlinx.coroutines.withContext(thread) { drive.about().first }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return SignIn.Failed(e.message ?: "Could not reach Google Drive")
        }
        val email = found ?: return SignIn.Failed("Google didn't say which account this is")
        val before = prefs(c).getString("email", null)
        if (before != null && !before.equals(email, ignoreCase = true)) {
            // another account: what was remembered about the old one's Drive goes (notes stay)
            cancelAndWait()
            kotlinx.coroutines.withContext(thread) { SyncStore(c).dir.deleteRecursively() }
        }
        prefs(c).edit().putString("email", email).putBoolean("needsSignIn", false).remove("lastError").apply()
        _email.value = email
        cancelNotification(c)
        _status.value = _status.value.copy(state = State.IDLE, error = null)
        SyncLog.add("signed in")
        schedule(c)
        syncNow(c)
        return SignIn.Done
    }

    /** Signs out: sync stops and forgets this Drive; every note stays on this device. */
    suspend fun signOut(c: Context) {
        cancelAndWait()
        WorkManager.getInstance(c).cancelUniqueWork(PERIODIC)
        WorkManager.getInstance(c).cancelUniqueWork(ONCE)
        kotlinx.coroutines.withContext(thread) {
            Placeholders.clear(c)
            SyncStore(c).dir.deleteRecursively()
        }
        prefs(c).edit().remove("email").remove("lastSync").remove("lastError").remove("needsSignIn").apply()
        _email.value = null
        _items.value = emptyMap()
        _localChanges.value++
        cancelNotification(c)
        _status.value = Status()
        SyncLog.add("signed out")
    }

    /** Drive space: (used, limit) in bytes (limit -1: unlimited); null if it can't be had now. */
    suspend fun usage(c: Context): Pair<Long, Long>? {
        val email = _email.value ?: return null
        return runCatching {
            kotlinx.coroutines.withContext(thread) {
                val t = Tokens(c, email)
                DriveClient(t) { }.about().let { it.second to it.third }
            }
        }.getOrNull()
    }

    // ------------------------------------------------------------------ when to sync

    /** "Sync in background": WorkManager every 30 min with the right network, not on low battery. */
    fun schedule(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (!signedIn || !background.value) {
            wm.cancelUniqueWork(PERIODIC)
            return
        }
        val req = PeriodicWorkRequest.Builder(SyncWorker::class.java, 30, TimeUnit.MINUTES)
            .setConstraints(constraints())
            .setInputData(Data.Builder().putBoolean(SyncWorker.PERIODIC, true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    private fun constraints() = Constraints.Builder()
        .setRequiredNetworkType(if (wifiOnly.value) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    private fun now() = SystemClock.elapsedRealtime()

    /** An automatic sync in [delayMs] at the latest. */
    fun requestSoon(c: Context, delayMs: Long) {
        if (!signedIn || !auto.value) return
        synchronized(lock) { trigger.soon(now(), delayMs) }
        arm(c.applicationContext)
    }

    /** Note [id] was saved (each autosave while writing): it syncs once the pen rests a moment. */
    fun noteSaved(c: Context, id: String) {
        OpenNotes.touch()
        if (!signedIn || !auto.value) return
        _items.update { m -> if (m[id]?.active == true) m else m + (id to ItemSync(ItemSync.State.WAITING, m[id]?.folder.orEmpty())) }
        synchronized(lock) { trigger.changed(now()) }
        arm(c.applicationContext)
    }

    /** Something else changed here (a note to the Trash, a copy, the library): synced after the same rest. */
    fun localEdit(c: Context) {
        if (!signedIn || !auto.value) return
        synchronized(lock) { trigger.changed(now()) }
        arm(c.applicationContext)
    }

    /** The user left a note: what was written goes up in a moment. */
    fun noteClosed(c: Context) {
        if (!signedIn || !auto.value) return
        synchronized(lock) { trigger.left(now()) }
        arm(c.applicationContext)
    }

    fun onForeground(c: Context) = requestSoon(c, 3_000)

    /** The app left the screen: what waits goes now, through WorkManager so it finishes in the background. */
    fun onBackground(c: Context) {
        if (!signedIn || !auto.value) return
        val pending = synchronized(lock) {
            timer?.cancel()
            trigger.pending.also { trigger.started() }
        }
        if (job?.isActive == true) again = true else if (pending) enqueueNow(c.applicationContext)
    }

    /** (Re)sets the timer for the trigger's next due time. */
    private fun arm(c: Context) = synchronized(lock) {
        timer?.cancel()
        val due = trigger.dueAt() ?: return@synchronized
        timer = scope.launch {
            delay((due - now()).coerceAtLeast(0))
            fire(c)
        }
    }

    /** The trigger is due: sync here now, or hand it to WorkManager to wait for network/battery. */
    private fun fire(c: Context) {
        if (!signedIn || !auto.value) return
        synchronized(lock) {
            if (!trigger.isDue(now())) return
            trigger.started()
            if (job?.isActive == true) { again = true; return }
        }
        val why = blocked(c)
        if (why != null) {
            SyncLog.add("auto sync waits: $why")
            emit(_status.value.copy(waiting = why), force = true)
            enqueueNow(c)
            return
        }
        start(c, manual = false)
    }

    /** Why an automatic sync can't run now (the same rules WorkManager waits for), or null. */
    private fun blocked(c: Context): String? {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        if (cm != null && (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))) return "Waiting for a connection"
        if (wifiOnly.value && caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) return "Waiting for Wi-Fi"
        val bm = c.getSystemService(BatteryManager::class.java)
        if (bm != null && !bm.isCharging && bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 0..15) return "Paused: battery low"
        return null
    }

    private fun enqueueNow(c: Context) {
        val req = OneTimeWorkRequest.Builder(SyncWorker::class.java)
            .setConstraints(constraints())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        // KEEP: one waiting is enough, it syncs everything; never replaces (that would stop a running sync)
        WorkManager.getInstance(c).enqueueUniqueWork(ONCE, ExistingWorkPolicy.KEEP, req)
    }

    /** Placeholder [id] was opened: it downloads next (a sync starts if none is going). */
    fun want(c: Context, id: String) {
        wanted = id
        if (job?.isActive != true) syncNow(c)
    }

    // ------------------------------------------------------------------ running

    /** Sync now (the button): any network, joins a sync already going. */
    fun syncNow(c: Context): Job? {
        if (!signedIn) return null
        if (!online(c)) {
            fail(c, "No internet connection", needsSignIn = false)
            return null
        }
        return start(c.applicationContext, manual = true)
    }

    /** Stops the sync going on (everything done so far is kept; the rest waits for next time). */
    fun cancel() {
        synchronized(lock) { job?.cancel() }
    }

    private suspend fun cancelAndWait() {
        val j = synchronized(lock) { timer?.cancel(); trigger.started(); job }
        j?.cancel()
        j?.join()
    }

    /**
     * Starts a sync, or joins the one going; that one then runs once more at its end (it may have
     * read the notes before the change that asks for this one).
     */
    fun start(c: Context, manual: Boolean): Job = synchronized(lock) {
        job?.takeIf { it.isActive }?.let { again = true; return it }
        scope.launch { runLoop(c, manual) }.also { job = it }
    }

    /**
     * What WorkManager runs ([periodic]: "Sync in background", skipped on battery saver; else
     * changes handed over when the app closed or the network wasn't right). Never asks to be retried: a note open in the editor is safe to sync (its
     * saved state goes up, nothing replaces it), so there is nothing to wait for.
     */
    suspend fun runAutomatic(c: Context, periodic: Boolean): Boolean {
        init(c)
        if (!signedIn) return true
        if (if (periodic) !background.value else !auto.value) return true
        val power = c.getSystemService(PowerManager::class.java)
        if (periodic && power?.isPowerSaveMode == true) { SyncLog.add("skipped: battery saver"); return true }
        val j = start(c, manual = false)
        try {
            j.join()
        } catch (e: CancellationException) {
            j.cancel()
            throw e
        }
        return true
    }

    private suspend fun runLoop(c: Context, manual: Boolean) = mutex.withLock {
        val email = _email.value ?: return@withLock
        var rounds = 0
        var ok = true
        do {
            again = false
            rounds++
            ok = runOnce(c, email, manual)
        } while (ok && again && rounds < 3)
        // still more to do (asked again during the last round): soon, not lost
        if (ok && again) { again = false; requestSoon(c, 5_000) }
    }

    /** One sync; false when it failed. */
    private suspend fun runOnce(c: Context, email: String, manual: Boolean): Boolean {
        emit(Status(State.SYNCING, "Starting…", 0, 0, _status.value.lastSync, progress = SyncProgress(SyncProgress.Phase.CHECKING)), force = true)
        val started = System.currentTimeMillis()
        SyncLog.add("sync start (${if (manual) "manual" else "auto"})")
        try {
            val store = SyncStore(c)
            val drive = DriveClient(Tokens(c, email)) { SyncLog.add(it) }
            val r = SyncEngine(c, drive, store, recordings.value, Reporter).run()
            wanted = null
            if (r.localChanged) _localChanges.value++
            if (r.again) again = true
            val now = System.currentTimeMillis()
            SyncLog.add("sync done in ${now - started} ms: $r")
            val error = if (r.failed > 0) "${r.failed} note${if (r.failed == 1) "" else "s"} couldn't sync (${r.firstError}). They'll be tried again." else null
            prefs(c).edit().putLong("lastSync", now).putBoolean("needsSignIn", false).apply {
                if (error == null) remove("lastError") else putString("lastError", error)
            }.apply()
            cancelNotification(c)
            emit(Status(if (error == null) State.OK else State.ERROR, conflictsLine(r), lastSync = now, error = error), force = true)
            settleItems()
            return error == null
        } catch (e: CancellationException) {
            SyncLog.add("sync cancelled")
            emit(_status.value.copy(state = State.IDLE, line = "Cancelled", done = 0, total = 0, progress = null), force = true)
            _items.update { m -> m.filterValues { it.state == ItemSync.State.ERROR } }
            throw e
        } catch (e: AuthRequired) {
            SyncLog.add("sync needs sign-in: ${e.message}")
            fail(c, e.message ?: "Sign in again to keep syncing", needsSignIn = true)
            if (!manual) notifySignIn(c)
        } catch (e: SyncAbort) {
            SyncLog.add("sync stopped for safety: ${e.message}")
            fail(c, e.message ?: "Sync stopped", needsSignIn = false)
        } catch (e: DriveError) {
            SyncLog.add("sync failed: ${e.kind} ${e.code} ${e.message}")
            fail(c, e.message ?: "Google Drive error", needsSignIn = false)
        } catch (e: Exception) {
            SyncLog.add("sync failed: ${e.javaClass.simpleName}")
            fail(c, "Sync failed (${e.javaClass.simpleName})", needsSignIn = false)
        }
        return false
    }

    private fun conflictsLine(r: SyncEngine.Result) = when {
        r.conflicts > 0 -> "${r.conflicts} note${if (r.conflicts == 1) " was" else "s were"} changed on two devices: both kept (conflict copy)"
        r.deferred > 0 -> "Open notes sync after you close them"
        else -> ""
    }

    private fun fail(c: Context, message: String, needsSignIn: Boolean) {
        prefs(c).edit().putString("lastError", message).putBoolean("needsSignIn", needsSignIn).apply()
        emit(Status(if (needsSignIn) State.SIGN_IN else State.ERROR, "", lastSync = _status.value.lastSync, error = message), force = true)
        _items.update { m -> m.filterValues { it.state == ItemSync.State.ERROR } }
    }

    /** After a sync: errors stay, ticks show a moment, nothing else is left waiting. */
    private fun settleItems() {
        _items.update { m -> m.filterValues { it.state == ItemSync.State.ERROR || it.state == ItemSync.State.SYNCED } }
        scope.launch {
            delay(3_000)
            _items.update { m -> m.filterValues { it.state != ItemSync.State.SYNCED } }
        }
    }

    /** At most 4 updates a second reach the UI (state changes always do). */
    private fun emit(s: Status, force: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (!force && s.state == _status.value.state && now - lastEmit < 250) return
        lastEmit = now
        _status.value = s
    }

    /** The engine's reports, turned into [status] and [items] (both throttled to 4 a second). */
    private object Reporter : SyncReporter {
        private var lastPhase: SyncProgress.Phase? = null

        override fun progress(p: SyncProgress) {
            // a new phase always shows; notes and bytes at most 4 times a second
            val force = p.phase != lastPhase
            lastPhase = p.phase
            CloudSync.emit(CloudSync._status.value.copy(state = State.SYNCING, line = p.line, done = p.done, total = p.total, progress = p, waiting = null), force)
        }

        override fun item(id: String, s: ItemSync?) {
            val now = SystemClock.uptimeMillis()
            val old = CloudSync._items.value[id]
            // only progress inside the same state is throttled
            if (s != null && old != null && s.state == old.state && now - CloudSync.lastItemEmit < 250) return
            CloudSync.lastItemEmit = now
            CloudSync._items.update { m -> if (s == null) m - id else m + (id to s) }
        }

        override fun localChanged() {
            CloudSync._localChanges.value++
        }

        override fun priority(): String? = CloudSync.wanted
    }

    private fun online(c: Context): Boolean {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ------------------------------------------------------------------ "sign in again" notification

    private fun notifySignIn(c: Context) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(c, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Cloud sync", NotificationManager.IMPORTANCE_LOW))
        val open = c.packageManager.getLaunchIntentForPackage(c.packageName)?.let {
            PendingIntent.getActivity(c, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val n = androidx.core.app.NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("Sign in again to keep syncing")
            .setContentText("BadNotes can't reach your Google Drive. Open Settings › Account & Sync.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIFY_ID, n) }
    }

    private fun cancelNotification(c: Context) {
        c.getSystemService(NotificationManager::class.java)?.cancel(NOTIFY_ID)
    }

    /** Silent tokens for [email]; a needed sign-in screen becomes [AuthRequired], never UI. */
    private class Tokens(private val c: Context, private val email: String) : TokenSource {
        @Volatile private var cached: String? = null

        override suspend fun token(): String = cached ?: when (val o = GoogleAuth.authorize(c, email)) {
            is GoogleAuth.Outcome.Token -> o.token.also { cached = it }
            is GoogleAuth.Outcome.NeedsUi -> throw AuthRequired("Sign in again to keep syncing")
            is GoogleAuth.Outcome.Failed ->
                if (o.message.startsWith("No internet")) throw DriveError(DriveError.Kind.NETWORK, 0, o.message)
                else throw AuthRequired(o.message)
        }

        override suspend fun invalidate(token: String) {
            cached = null
            GoogleAuth.clearToken(c, token)
        }
    }
}

/** WorkManager's entry point for automatic syncs. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if (CloudSync.runAutomatic(applicationContext, inputData.getBoolean(PERIODIC, false))) Result.success() else Result.retry()

    companion object {
        const val PERIODIC = "periodic"
    }
}
