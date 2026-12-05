package com.badnotes.ink.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Google Drive sync: sign-in, settings, when to sync, and one sync at a time.
 *
 * Settings (SharedPreferences "cloud_sync", this device only): `email`, `auto` (default on),
 * `wifiOnly` (default on), `recordings` (default off), `lastSync`, `lastError`.
 * Sync runs on its own low-priority thread; progress reaches the UI at most 4 times a second.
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
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status
    private val _email = MutableStateFlow<String?>(null)
    val email: StateFlow<String?> = _email
    val auto = MutableStateFlow(true)
    val wifiOnly = MutableStateFlow(true)
    val recordings = MutableStateFlow(false)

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
    private var soon: Job? = null
    private lateinit var app: Context
    private var lastEmit = 0L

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
    }

    val signedIn: Boolean get() = _email.value != null

    // ------------------------------------------------------------------ settings

    fun setAuto(c: Context, on: Boolean) {
        auto.value = on
        prefs(c).edit().putBoolean("auto", on).apply()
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
        kotlinx.coroutines.withContext(thread) { SyncStore(c).dir.deleteRecursively() }
        prefs(c).edit().remove("email").remove("lastSync").remove("lastError").remove("needsSignIn").apply()
        _email.value = null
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

    /** WorkManager: every 30 min with a network (Wi-Fi only if set), not on low battery. */
    fun schedule(c: Context) {
        val wm = WorkManager.getInstance(c)
        if (!signedIn || !auto.value) {
            wm.cancelUniqueWork(PERIODIC)
            return
        }
        val req = PeriodicWorkRequest.Builder(SyncWorker::class.java, 30, TimeUnit.MINUTES)
            .setConstraints(constraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    private fun constraints() = Constraints.Builder()
        .setRequiredNetworkType(if (wifiOnly.value) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .setRequiresBatteryNotLow(true)
        .build()

    /** An automatic sync in [delayMs] (later requests push it back: a debounce). */
    fun requestSoon(c: Context, delayMs: Long = 30_000) {
        if (!signedIn || !auto.value) return
        val ctx = c.applicationContext
        synchronized(lock) {
            if (job?.isActive == true) { again = true; return }
            soon?.cancel()
            soon = scope.launch {
                delay(delayMs)
                enqueueNow(ctx)
            }
        }
    }

    private fun enqueueNow(c: Context) {
        val req = OneTimeWorkRequest.Builder(SyncWorker::class.java)
            .setConstraints(constraints())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(c).enqueueUniqueWork(ONCE, ExistingWorkPolicy.KEEP, req)
    }

    /** A note was saved: sync a while after writing stops. */
    fun noteSaved(c: Context) {
        OpenNotes.touch()
        requestSoon(c)
    }

    fun noteClosed(c: Context) = requestSoon(c)

    fun onForeground(c: Context) = requestSoon(c, 3_000)

    /** The app left the screen: sync now, through WorkManager so it finishes in the background. */
    fun onBackground(c: Context) {
        if (!signedIn || !auto.value) return
        synchronized(lock) { soon?.cancel() }
        if (job?.isActive == true) again = true else enqueueNow(c.applicationContext)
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
        val j = synchronized(lock) { soon?.cancel(); job }
        j?.cancel()
        j?.join()
    }

    /** Starts a sync, or joins the one going (it then runs once more at its end). */
    fun start(c: Context, manual: Boolean): Job = synchronized(lock) {
        job?.takeIf { it.isActive }?.let { again = again || manual; return it }
        scope.launch { runLoop(c, manual) }.also { job = it }
    }

    /** What WorkManager runs: skipped on battery saver and while a note is being written. */
    suspend fun runAutomatic(c: Context): Boolean {
        init(c)
        if (!signedIn || !auto.value) return true
        val power = c.getSystemService(PowerManager::class.java)
        if (power?.isPowerSaveMode == true) { SyncLog.add("skipped: battery saver"); return true }
        if (OpenNotes.busy(45_000)) return false // writing: try again a little later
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
        do {
            again = false
            rounds++
            if (!runOnce(c, email, manual)) break
        } while (again && rounds < 3)
    }

    /** One sync; false when it failed. */
    private suspend fun runOnce(c: Context, email: String, manual: Boolean): Boolean {
        emit(Status(State.SYNCING, "Starting…", 0, 0, _status.value.lastSync), force = true)
        val started = System.currentTimeMillis()
        SyncLog.add("sync start (${if (manual) "manual" else "auto"})")
        try {
            val store = SyncStore(c)
            val drive = DriveClient(Tokens(c, email)) { SyncLog.add(it) }
            val r = SyncEngine(c, drive, store, recordings.value) { line, done, total ->
                emit(_status.value.copy(state = State.SYNCING, line = if (total > 0) "$line $done of $total" else line, done = done, total = total))
            }.run()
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
            return error == null
        } catch (e: CancellationException) {
            SyncLog.add("sync cancelled")
            emit(_status.value.copy(state = State.IDLE, line = "Cancelled", done = 0, total = 0), force = true)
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
    }

    /** At most 4 updates a second reach the UI (state changes always do). */
    private fun emit(s: Status, force: Boolean = false) {
        val now = android.os.SystemClock.uptimeMillis()
        if (!force && s.state == _status.value.state && now - lastEmit < 250) return
        lastEmit = now
        _status.value = s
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
    override suspend fun doWork(): Result = if (CloudSync.runAutomatic(applicationContext)) Result.success() else Result.retry()
}
