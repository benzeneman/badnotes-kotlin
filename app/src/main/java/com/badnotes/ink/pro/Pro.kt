package com.badnotes.ink.pro

import android.content.Context
import android.net.Uri
import com.badnotes.ink.BuildConfig
import com.badnotes.ink.data.NoteRepository
import com.badnotes.ink.sync.CloudSync
import com.badnotes.ink.sync.GoogleAuth
import com.badnotes.ink.sync.Placeholders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Asks for the paywall from anywhere (a gate, a menu row); [com.badnotes.ink.ui.pro.ProPaywallHost] shows it. */
object ProPaywall {
    private val _request = MutableStateFlow<ProFeature?>(null)
    val request: StateFlow<ProFeature?> = _request

    fun show(reason: ProFeature = ProFeature.UPGRADE) { _request.value = reason }
    fun dismiss() { _request.value = null }
}

/**
 * BadNotes Pro: one purchase, kept by the licence server against the Google account signed in
 * here (cloud sync's account), so it follows that account to every device.
 *
 * [isPro] is true while a licence signed by the server, for the signed-in email and not yet
 * expired, is stored on this device. It is asked for again on start, on sign-in and every 3 days,
 * so Pro keeps working offline until the licence's expiry (about 30 days). A refund shows up as
 * the server saying "no Pro": the stored licence goes.
 *
 * Pro never blocks opening, editing, exporting or syncing what's already there; only making
 * more than the free limits, and the Pro-only features.
 *
 * Prefs ("pro", this device): `licence`, `checkedMs`, `waiting` (a paid purchase the server hasn't
 * recorded yet: {token, order}), `devUnlock` (debug builds only).
 */
object Pro {
    private val _isPro = MutableStateFlow(false)
    val isPro: StateFlow<Boolean> = _isPro
    private val _licence = MutableStateFlow<Licence?>(null)
    val licence: StateFlow<Licence?> = _licence
    private val _devUnlock = MutableStateFlow(false)
    val devUnlock: StateFlow<Boolean> = _devUnlock

    /** Builds that show the paywall's "unlock on this device" switch: debug builds only. */
    val devBuild: Boolean get() = BuildConfig.DEBUG

    /** Whether Pro things are open right now. */
    val has: Boolean get() = _isPro.value

    /** The Google account Pro belongs to here (lowercase), or null when signed out. */
    val account: String? get() = CloudSync.email.value?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    private const val CHECK_EVERY_MS = 3L * 24 * 3600 * 1000
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val refreshing = Mutex()
    private var app: Context? = null

    private fun prefs(c: Context) = c.getSharedPreferences("pro", Context.MODE_PRIVATE)

    /** Reads the stored licence and follows the signed-in account (BadNotesApp, after CloudSync.init). */
    fun init(c: Context) {
        if (app != null) return
        val a = c.applicationContext
        app = a
        scope.launch {
            _devUnlock.value = devBuild && prefs(a).getBoolean("devUnlock", false)
            var first = true
            // sign-in, another account, sign-out: Pro follows the account (signed out = no Pro here)
            CloudSync.email.collect {
                recompute(a)
                val force = !first
                first = false
                refresh(a, force)
                ProBilling.retryWaiting(a)
            }
        }
    }

    /** Back to the app: a licence check if one is due, and a paid purchase not recorded yet. */
    fun onForeground(c: Context) {
        val a = c.applicationContext
        if (app == null) return
        scope.launch {
            refresh(a, force = false)
            ProBilling.retryWaiting(a)
        }
    }

    @Synchronized
    private fun recompute(c: Context) {
        val email = account
        val stored = prefs(c).getString("licence", null).orEmpty()
        val checked = if (email == null || stored.isEmpty()) null else Licence.check(stored, email)
        _licence.value = checked
        _isPro.value = checked != null || (devBuild && _devUnlock.value)
    }

    fun setDevUnlock(c: Context, on: Boolean) {
        if (!devBuild) return
        _devUnlock.value = on
        prefs(c).edit().putBoolean("devUnlock", on).apply()
        recompute(c)
    }

    /** A Google access token for the signed-in account without showing anything; null if there's none. */
    private suspend fun accessToken(c: Context): String? {
        val email = account ?: return null
        return (GoogleAuth.authorize(c, email) as? GoogleAuth.Outcome.Token)?.token
    }

    /** [call] with a token; a token the server rejected (401) is dropped and [call] tried once more. */
    private suspend fun withToken(c: Context, call: suspend (String) -> LicenceReply): LicenceReply? {
        val token = accessToken(c) ?: return null
        val reply = call(token)
        if (reply is LicenceReply.Refused && reply.code == "unauthorized") {
            GoogleAuth.clearToken(c, token)
            val again = accessToken(c) ?: return reply
            return call(again)
        }
        return reply
    }

    /**
     * Asks the server whether this account has Pro, at most every 3 days while Pro is on unless
     * [force]d. Returns what it said, or null if it wasn't asked (signed out, Google wants the user).
     */
    suspend fun refresh(c: Context, force: Boolean = false): LicenceReply? = refreshing.withLock {
        val p = prefs(c)
        val now = System.currentTimeMillis()
        if (!force && _isPro.value && _licence.value != null && now - p.getLong("checkedMs", 0) in 0 until CHECK_EVERY_MS) return@withLock null
        val reply = withToken(c) { LicenceApi.status(it) }
        when (reply) {
            is LicenceReply.Granted -> p.edit().putString("licence", reply.licence).putLong("checkedMs", now).apply()
            // no Pro (never bought, refunded or revoked): the stored licence goes
            LicenceReply.None -> p.edit().remove("licence").putLong("checkedMs", now).apply()
            // offline or a server hiccup: what's stored stays until it expires
            is LicenceReply.Refused, null -> Unit
        }
        recompute(c)
        reply
    }

    /** Stores a licence the server just gave. */
    fun accept(c: Context, licence: String) {
        prefs(c).edit().putString("licence", licence).putLong("checkedMs", System.currentTimeMillis()).apply()
        recompute(c)
    }

    /** Sends a Play purchase to the server; null on success (Pro is on), else why not. */
    suspend fun verifyPlay(c: Context, productId: String, purchaseToken: String, orderId: String?): LicenceReply.Refused? {
        val reply = withToken(c) { LicenceApi.verifyPlay(it, productId, purchaseToken, orderId) }
            ?: return LicenceReply.Refused("unauthorized", "Sign in with Google to finish turning on Pro.")
        return when (reply) {
            is LicenceReply.Granted -> {
                accept(c, reply.licence)
                if (has) null else LicenceReply.Refused("invalid_purchase", "This purchase couldn't be checked.")
            }
            LicenceReply.None -> LicenceReply.Refused("invalid_purchase", "This purchase couldn't be checked.")
            is LicenceReply.Refused -> reply
        }
    }

    /** A paid purchase the server hasn't recorded yet: (token, order id). */
    fun waiting(c: Context): Pair<String, String?>? = runCatching {
        val j = JSONObject(prefs(c).getString("waiting", null) ?: return null)
        j.getString("token") to j.optString("order").ifEmpty { null }
    }.getOrNull()

    fun setWaiting(c: Context, token: String?, order: String?) {
        val e = prefs(c).edit()
        if (token == null) e.remove("waiting") else e.putString("waiting", JSONObject().put("token", token).put("order", order.orEmpty()).toString())
        e.commit()
    }

    // ------------------------------------------------------------------ gates

    /** True if Pro is on; otherwise opens the paywall for [feature] and returns false. */
    fun require(feature: ProFeature): Boolean {
        if (has) return true
        ProPaywall.show(feature)
        return false
    }

    /**
     * Every note of the account, as the free limits count them: here (desk and folders), in the
     * Trash, and still downloading from cloud sync. Quick notes' handwriting isn't a note.
     */
    suspend fun counts(c: Context): NoteCounts = withContext(Dispatchers.IO) {
        val repo = NoteRepository(c)
        val local = repo.list().map { LimitMath.Counted(it.id, NoteKind.of(it.board, it.isPdf)) }
        val trash = File(c.filesDir, "trash").listFiles().orEmpty().filter { it.isDirectory }
            .mapNotNull { d -> repo.infoOf(d)?.let { LimitMath.Counted(null, NoteKind.of(it.board, it.isPdf)) } }
        runCatching { Placeholders.refresh(c) }
        val remote = Placeholders.list.value.map { LimitMath.Counted(it.id, NoteKind.of(it.board, it.isPdf)) }
        LimitMath.count(local, trash, remote)
    }

    /** True if notes of [kinds] may be added (Pro, or within the free limits); else the paywall. */
    suspend fun mayAdd(c: Context, vararg kinds: NoteKind): Boolean = mayAdd(c, kinds.toList())

    suspend fun mayAdd(c: Context, kinds: List<NoteKind>): Boolean {
        if (has || kinds.isEmpty()) return true
        val over = LimitMath.blocked(counts(c), kinds) ?: return true
        if (has) return true
        withContext(Dispatchers.Main) { ProPaywall.show(over) }
        return false
    }

    /** Copies of [ids] (Duplicate) fit the free limits, else the paywall. */
    suspend fun mayDuplicate(c: Context, ids: List<String>): Boolean {
        if (has) return true
        val repo = NoteRepository(c)
        val kinds = withContext(Dispatchers.IO) { ids.map { id -> repo.info(id)?.let { NoteKind.of(it.board, it.isPdf) } ?: NoteKind.NOTEBOOK } }
        return mayAdd(c, kinds)
    }

    /**
     * Before importing [uri] (a PDF, or a BadNotes note file): room for its kind and, for a PDF,
     * the free size; else the paywall. The page count is checked after with [keepImported].
     */
    suspend fun mayImport(c: Context, uri: Uri): Boolean {
        if (has) return true
        val (kind, bytes) = withContext(Dispatchers.IO) { importKind(c, uri) to sizeOf(c, uri) }
        if (!mayAdd(c, kind)) return false
        if (kind == NoteKind.PDF && !LimitMath.pdfFits(bytes, null)) {
            withContext(Dispatchers.Main) { ProPaywall.show(ProFeature.BIG_PDF) }
            return false
        }
        return true
    }

    /** A PDF scanned or made in the app: room for one more PDF note (no size limit for these). */
    suspend fun mayAddPdf(c: Context): Boolean = mayAdd(c, NoteKind.PDF)

    /**
     * After importing note [id] from a picked PDF: a free PDF over the page limit is taken back
     * (deleted, it was only just made) and the paywall says why. True if it stays.
     */
    suspend fun keepImported(c: Context, id: String): Boolean {
        if (has) return true
        val info = withContext(Dispatchers.IO) { NoteRepository(c).info(id) } ?: return true
        if (!info.isPdf || info.board || LimitMath.pdfFits(null, info.pageCount)) return true
        withContext(Dispatchers.IO) { NoteRepository(c).dirOf(id).deleteRecursively() }
        withContext(Dispatchers.Main) { ProPaywall.show(ProFeature.BIG_PDF) }
        return false
    }

    /** True if a colour row of [current] own colours may get one more, else the paywall. */
    fun mayAddColor(current: Int): Boolean = current < ProLimits.COLORS || require(ProFeature.COLORS)

    /** What [uri] becomes when imported: a note file's own kind (from its meta.json), else a PDF note. */
    private fun importKind(c: Context, uri: Uri): NoteKind = try {
        val input = c.contentResolver.openInputStream(uri)
        if (input == null) NoteKind.PDF else java.io.BufferedInputStream(input).use { head -> kindOfStream(head) }
    } catch (e: Exception) {
        NoteKind.PDF
    }

    private fun kindOfStream(head: java.io.BufferedInputStream): NoteKind {
        head.mark(4)
        val b0 = head.read()
        val b1 = head.read()
        head.reset()
        if (b0 != 'P'.code || b1 != 'K'.code) return NoteKind.PDF
        val zip = java.util.zip.ZipInputStream(head)
        var e = zip.nextEntry
        while (e != null) {
            if (e.name == NoteRepository.META) return kindOfMeta(String(zip.readBytes(), Charsets.UTF_8))
            e = zip.nextEntry
        }
        return NoteKind.NOTEBOOK
    }

    /** A note's kind from its meta.json text (the same rules as NoteRepository.infoOf). */
    fun kindOfMeta(meta: String): NoteKind = runCatching {
        val j = JSONObject(meta)
        val pages = j.optJSONArray("pages") ?: JSONArray()
        val board = pages.length() == 1 && pages.getJSONObject(0).optDouble("w") >= com.badnotes.ink.model.BOARD_SIDE
        NoteKind.of(board, j.optString("pdf").isNotEmpty())
    }.getOrDefault(NoteKind.NOTEBOOK)

    private fun sizeOf(c: Context, uri: Uri): Long? = runCatching {
        c.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { cur ->
            if (cur.moveToFirst() && !cur.isNull(0)) cur.getLong(0) else null
        }
    }.getOrNull()?.takeIf { it > 0 }
}
