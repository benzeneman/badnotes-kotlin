package com.badnotes.ink.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** One lock: a salted PBKDF2-SHA256 hash of its password (the password is never kept) and a hint. */
data class LockEntry(val salt: String, val hash: String, val hint: String = "", val iterations: Int = LockMath.ITERATIONS, val updatedAt: Long = 0)

/**
 * The lock math, kept free of Android so it can be tested: keys are "n:<note id>" for a notebook
 * and "f:<folder path>" for a folder; a folder's lock covers the folders and notes inside it.
 */
object LockMath {
    const val ITERATIONS = 20000

    fun noteKey(id: String) = "n:$id"
    fun folderKey(path: String) = "f:$path"

    /** The folders around [folder] and [folder] itself, outermost first ("/a/b" → "/a", "/a/b"). */
    fun folderChain(folder: String): List<String> {
        if (folder.isEmpty()) return emptyList()
        val parts = folder.trim('/').split('/').filter { it.isNotEmpty() }
        return parts.indices.map { i -> "/" + parts.subList(0, i + 1).joinToString("/") }
    }

    /** The keys that guard a note, outermost first. */
    fun noteChain(id: String, folder: String) = folderChain(folder).map(::folderKey) + noteKey(id)

    /** The outermost lock in [chain] that isn't [unlocked]: what has to be opened first. */
    fun toOpen(chain: List<String>, locked: Set<String>, unlocked: Set<String>) = chain.firstOrNull { it in locked && it !in unlocked }

    fun hash(password: String, salt: ByteArray, iterations: Int = ITERATIONS): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }

    fun entry(password: String, hint: String, now: Long): LockEntry {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val b64 = Base64.getEncoder()
        return LockEntry(b64.encodeToString(salt), b64.encodeToString(hash(password, salt)), hint.trim(), ITERATIONS, now)
    }

    fun verify(e: LockEntry, password: String): Boolean {
        val d = Base64.getDecoder()
        return MessageDigest.isEqual(hash(password, d.decode(e.salt), e.iterations), d.decode(e.hash))
    }

    /** Locks on folder [from] and inside it follow it to [to]. */
    fun moved(book: Map<String, LockEntry>, from: String, to: String): Map<String, LockEntry> = book.mapKeys { (k, _) ->
        val f = folderKey(from)
        when {
            k == f -> folderKey(to)
            k.startsWith("$f/") -> folderKey(to) + k.removePrefix(f)
            else -> k
        }
    }

    /** Forgets the locks on folder [path] and inside it. */
    fun removed(book: Map<String, LockEntry>, path: String): Map<String, LockEntry> {
        val f = folderKey(path)
        return book.filterKeys { it != f && !it.startsWith("$f/") }
    }
}

/**
 * Lock notebook / Lock folder (BadNotes' NoteLocks): the locks, kept in `files/locks.json`, and
 * the ones opened this session. Opened locks close again when the app has been away a minute.
 */
object NoteLocks {
    private val _book = MutableStateFlow<Map<String, LockEntry>>(emptyMap())
    val book: StateFlow<Map<String, LockEntry>> = _book
    private val _unlocked = MutableStateFlow<Set<String>>(emptySet())
    val unlocked: StateFlow<Set<String>> = _unlocked
    private var loaded = false
    private var awaySince = 0L
    private const val RELOCK_AFTER_MS = 60_000L

    private fun file(c: Context) = File(c.filesDir, "locks.json")

    suspend fun load(c: Context) = withContext(Dispatchers.IO) { loadNow(c) }

    /** [load] on the calling thread (one small file): before a note restored on start shows. */
    @Synchronized fun loadNow(c: Context) {
        if (loaded) return
        loaded = true
        bio = c.getSharedPreferences("lock_biometric", Context.MODE_PRIVATE).getStringSet("keys", emptySet()).orEmpty()
        _book.value = runCatching {
            val o = JSONObject(file(c).readText())
            o.keys().asSequence().associateWith { k ->
                val e = o.getJSONObject(k)
                LockEntry(e.getString("salt"), e.getString("hash"), e.optString("hint"), e.optInt("iterations", LockMath.ITERATIONS), e.optLong("updatedAt"))
            }
        }.getOrDefault(emptyMap())
    }

    // Set at once, then the newest book is written (see Folders.save).
    private suspend fun save(c: Context, book: Map<String, LockEntry>) {
        _book.value = book
        withContext(Dispatchers.IO) {
            synchronized(fileLock) {
                val o = JSONObject()
                for ((k, e) in _book.value) o.put(k, JSONObject().put("salt", e.salt).put("hash", e.hash).put("hint", e.hint).put("iterations", e.iterations).put("updatedAt", e.updatedAt))
                val tmp = File(file(c).path + ".tmp")
                tmp.writeText(o.toString())
                tmp.renameTo(file(c))
            }
        }
    }

    private val fileLock = Any()

    /** Cloud sync: the locks become [book] (main thread, after [load]). Biometric choices stay per device. */
    suspend fun replaceFromSync(c: Context, book: Map<String, LockEntry>) = save(c, book)

    /** Locks this device also opens with a fingerprint (BadNotes `lockBiometricPaths`; not synced). */
    private var bio = emptySet<String>()

    fun usesBiometric(key: String) = key in bio

    fun setBiometric(c: Context, key: String, on: Boolean) {
        bio = if (on) bio + key else bio - key
        saveBio(c)
    }

    private fun saveBio(c: Context) = c.getSharedPreferences("lock_biometric", Context.MODE_PRIVATE).edit().putStringSet("keys", bio).apply()

    /** Opens [key] for this session after a fingerprint matched. */
    fun unlockTrusted(key: String) { _unlocked.value += key }

    fun isLocked(key: String) = key in _book.value
    fun hint(key: String) = _book.value[key]?.hint.orEmpty()

    /** A note behind a lock of its own or of a folder around it (locked look, kept out of search). */
    fun isProtected(id: String, folder: String) = LockMath.noteChain(id, folder).any { it in _book.value }

    /** The lock to open before note [id] in [folder] opens; null when nothing is in the way. */
    fun toOpenNote(id: String, folder: String) = LockMath.toOpen(LockMath.noteChain(id, folder), _book.value.keys, _unlocked.value)

    /** The lock to open before folder [path] opens. */
    fun toOpenFolder(path: String) = LockMath.toOpen(LockMath.folderChain(path).map(LockMath::folderKey), _book.value.keys, _unlocked.value)

    suspend fun verify(key: String, password: String): Boolean {
        val e = _book.value[key] ?: return true
        return withContext(Dispatchers.Default) { LockMath.verify(e, password) }
    }

    /** Opens [key] for this session when [password] is right. */
    suspend fun unlock(key: String, password: String): Boolean = verify(key, password).also { if (it) _unlocked.value += key }

    fun relock(key: String) { _unlocked.value -= key }

    fun relockAll() { _unlocked.value = emptySet() }

    suspend fun setLock(c: Context, key: String, password: String, hint: String) {
        load(c)
        val e = withContext(Dispatchers.Default) { LockMath.entry(password, hint, System.currentTimeMillis()) }
        save(c, _book.value + (key to e))
        _unlocked.value -= key
    }

    suspend fun removeLock(c: Context, key: String) {
        load(c)
        setBiometric(c, key, false)
        save(c, _book.value - key)
        _unlocked.value -= key
    }

    suspend fun folderMoved(c: Context, from: String, to: String) {
        load(c)
        if (from == to) return
        val moved = LockMath.moved(_book.value, from, to)
        if (moved != _book.value) save(c, moved)
        // the fingerprint setting follows the folder (and the folders inside it) too
        val bioMoved = LockMath.moved(bio.associateWith { LockEntry("", "") }, from, to).keys
        if (bioMoved != bio) { bio = bioMoved; saveBio(c) }
        _unlocked.value = _unlocked.value.map { LockMath.moved(mapOf(it to LockEntry("", "")), from, to).keys.first() }.toSet()
    }

    suspend fun folderRemoved(c: Context, path: String) {
        load(c)
        val left = LockMath.removed(_book.value, path)
        if (left != _book.value) save(c, left)
        val bioLeft = LockMath.removed(bio.associateWith { LockEntry("", "") }, path).keys
        if (bioLeft != bio) { bio = bioLeft; saveBio(c) }
    }

    /** The app went to the background / came back: a minute away closes every opened lock. */
    fun away() { awaySince = System.currentTimeMillis() }
    fun back() {
        if (awaySince != 0L && System.currentTimeMillis() - awaySince >= RELOCK_AFTER_MS) relockAll()
        awaySince = 0L
    }
}
