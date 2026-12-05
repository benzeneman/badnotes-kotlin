package com.badnotes.ink.sync

import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.coroutineContext
import kotlin.random.Random

/** A file in the app's Drive folder. */
class DriveFile(val id: String, val name: String, val size: Long, val md5: String?, val created: Long)

/** Why a Drive call failed, after its retries. */
class DriveError(val kind: Kind, val code: Int, message: String) : IOException(message) {
    enum class Kind { AUTH, NOT_FOUND, STORAGE_FULL, RATE_LIMIT, SERVER, NETWORK, FORBIDDEN, BAD_REQUEST, CHANGED }

    /** Worth stopping the whole sync for (later notes would fail the same way). */
    val stopsSync: Boolean get() = kind == Kind.AUTH || kind == Kind.STORAGE_FULL || kind == Kind.NETWORK || kind == Kind.RATE_LIMIT || kind == Kind.FORBIDDEN
}

/** Google needs the user to sign in again (or sign-in isn't set up). */
class AuthRequired(message: String, val needsUi: Boolean = true) : IOException(message)

/** Access tokens for Drive: fetched silently, dropped when Drive says they're stale. */
interface TokenSource {
    suspend fun token(): String
    suspend fun invalidate(token: String)
}

/**
 * Google Drive v3 over plain HTTPS (scope drive.file: only files this app made). Every call is
 * retried: a stale token once after refreshing it, rate limits / server errors / dropped
 * connections with exponential backoff and jitter. Big files go up in resumable chunks and come
 * down resuming where they stopped; both are checked against their MD5. Blocking I/O: call it
 * from the sync's own background thread.
 */
class DriveClient(private val tokens: TokenSource, private val log: (String) -> Unit) {

    private class HttpFailure(val code: Int, val body: String) : Exception("HTTP $code")

    private class Response(val code: Int, val body: String, val headers: Map<String, List<String>>) {
        fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
    }

    // ---------------------------------------------------------------- retries

    private suspend fun <T> call(what: String, block: suspend (token: String) -> T): T {
        var authRetried = false
        var attempt = 0
        while (true) {
            coroutineContext.ensureActive()
            val token = tokens.token()
            try {
                return block(token)
            } catch (e: HttpFailure) {
                val err = classify(e)
                if (err.kind == DriveError.Kind.AUTH && !authRetried) {
                    authRetried = true
                    tokens.invalidate(token)
                    continue
                }
                if (retryable(e) && attempt < MAX_TRIES - 1) {
                    log("$what: HTTP ${e.code} (${err.message}), retry ${attempt + 1}")
                    backoff(attempt++)
                    continue
                }
                throw err
            } catch (e: DriveError) {
                throw e
            } catch (e: AuthRequired) {
                throw e
            } catch (e: IOException) {
                if (attempt < MAX_TRIES - 1) {
                    log("$what: ${e.javaClass.simpleName}, retry ${attempt + 1}")
                    backoff(attempt++)
                    continue
                }
                throw DriveError(DriveError.Kind.NETWORK, 0, "No connection to Google Drive")
            }
        }
    }

    private suspend fun backoff(attempt: Int) {
        val ms = (1000L shl attempt.coerceAtMost(5)).coerceAtMost(32_000L) + Random.nextLong(0, 1000)
        delay(ms)
    }

    private fun reason(body: String): String = runCatching {
        val e = JSONObject(body).getJSONObject("error")
        e.optJSONArray("errors")?.optJSONObject(0)?.optString("reason")?.takeIf { it.isNotEmpty() } ?: e.optString("status")
    }.getOrDefault("")

    private fun retryable(e: HttpFailure): Boolean = when (e.code) {
        408, 429, 500, 502, 503, 504 -> true
        403 -> reason(e.body) in RATE_REASONS || reason(e.body) == "backendError"
        else -> false
    }

    private fun classify(e: HttpFailure): DriveError {
        val r = reason(e.body)
        return when {
            e.code == 401 -> DriveError(DriveError.Kind.AUTH, 401, "Google sign-in expired")
            e.code == 404 -> DriveError(DriveError.Kind.NOT_FOUND, 404, "Not found on Google Drive")
            e.code == 403 && r == "storageQuotaExceeded" -> DriveError(DriveError.Kind.STORAGE_FULL, 403, "Your Google Drive is full")
            e.code == 403 && (r in RATE_REASONS || r == "dailyLimitExceeded") -> DriveError(DriveError.Kind.RATE_LIMIT, 403, "Google Drive is busy; try again later")
            e.code == 429 -> DriveError(DriveError.Kind.RATE_LIMIT, 429, "Google Drive is busy; try again later")
            e.code == 403 -> DriveError(DriveError.Kind.FORBIDDEN, 403, if (r == "accessNotConfigured") "The Google Drive API isn't enabled for this app" else "Google Drive refused access ($r)")
            e.code >= 500 -> DriveError(DriveError.Kind.SERVER, e.code, "Google Drive had a problem (${e.code})")
            else -> DriveError(DriveError.Kind.BAD_REQUEST, e.code, "Google Drive said ${e.code} ${r.ifEmpty { "" }}".trim())
        }
    }

    // ---------------------------------------------------------------- plain HTTP

    private fun open(method: String, url: String, token: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.instanceFollowRedirects = true
        c.useCaches = false
        c.setRequestProperty("Authorization", "Bearer $token")
        return c
    }

    private fun readBody(c: HttpURLConnection, code: Int): String {
        val s = if (code >= 400) c.errorStream else runCatching { c.inputStream }.getOrNull()
        return s?.use { it.readBytes().decodeToString() } ?: ""
    }

    /** One request with an optional small body; throws [HttpFailure] for an error status. */
    private fun request(method: String, url: String, token: String, body: ByteArray? = null, type: String? = null, headers: Map<String, String> = emptyMap(), ok: Set<Int> = emptySet()): Response {
        val c = open(method, url, token)
        try {
            for ((k, v) in headers) c.setRequestProperty(k, v)
            if (body != null) {
                c.doOutput = true
                if (type != null) c.setRequestProperty("Content-Type", type)
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val text = readBody(c, code)
            if (code >= 400 && code !in ok) throw HttpFailure(code, text)
            return Response(code, text, c.headerFields.filterKeys { it != null })
        } finally {
            c.disconnect()
        }
    }

    private fun q(s: String) = URLEncoder.encode(s, "UTF-8")

    // ---------------------------------------------------------------- folders and listing

    /** The oldest folder [name] in [parent] ("root" for My Drive): the same one on every device. */
    suspend fun findFolder(name: String, parent: String): String? = call("find folder") { t ->
        val query = "name = '$name' and mimeType = '$FOLDER_MIME' and '$parent' in parents and trashed = false"
        val r = request("GET", "$API/files?q=${q(query)}&orderBy=createdTime&pageSize=10&fields=${q("files(id)")}&spaces=drive", t)
        JSONObject(r.body).optJSONArray("files")?.optJSONObject(0)?.optString("id")?.takeIf { it.isNotEmpty() }
    }

    suspend fun createFolder(name: String, parent: String): String = call("create folder") { t ->
        val meta = JSONObject().put("name", name).put("mimeType", FOLDER_MIME).put("parents", JSONArray().put(parent))
        val r = request("POST", "$API/files?fields=id", t, meta.toString().toByteArray(), "application/json; charset=UTF-8")
        JSONObject(r.body).getString("id")
    }

    /** Folder [name] in [parent], made if missing. Two devices making it at once settle on the oldest. */
    suspend fun ensureFolder(name: String, parent: String): String {
        findFolder(name, parent)?.let { return it }
        val made = createFolder(name, parent)
        return findFolder(name, parent) ?: made
    }

    /** Whether folder [id] is still there (not deleted or in the bin). */
    suspend fun folderExists(id: String): Boolean = try {
        call("check folder") { t ->
            val r = request("GET", "$API/files/$id?fields=${q("id,trashed")}", t)
            !JSONObject(r.body).optBoolean("trashed")
        }
    } catch (e: DriveError) {
        if (e.kind == DriveError.Kind.NOT_FOUND) false else throw e
    }

    /** Everything in folder [id] (not in the bin). */
    suspend fun list(id: String): List<DriveFile> {
        val out = ArrayList<DriveFile>()
        var page: String? = null
        do {
            val p = page
            val json = call("list") { t ->
                val query = "'$id' in parents and trashed = false"
                val url = "$API/files?q=${q(query)}&pageSize=1000&spaces=drive&fields=${q("nextPageToken,files(id,name,size,md5Checksum,createdTime)")}" +
                    (if (p != null) "&pageToken=${q(p)}" else "")
                JSONObject(request("GET", url, t).body)
            }
            val files = json.optJSONArray("files") ?: JSONArray()
            for (i in 0 until files.length()) {
                val f = files.getJSONObject(i)
                out += DriveFile(
                    f.getString("id"), f.getString("name"), f.optString("size", "0").toLongOrNull() ?: 0L,
                    f.optString("md5Checksum").takeIf { it.isNotEmpty() },
                    runCatching { java.time.Instant.parse(f.getString("createdTime")).toEpochMilli() }.getOrDefault(0L),
                )
            }
            page = json.optString("nextPageToken").takeIf { it.isNotEmpty() }
        } while (page != null)
        return out
    }

    // ---------------------------------------------------------------- reading

    /** A small file's bytes (a manifest). */
    suspend fun readSmall(id: String): ByteArray = call("read") { t ->
        val c = open("GET", "$API/files/$id?alt=media", t)
        try {
            val code = c.responseCode
            if (code >= 400) throw HttpFailure(code, readBody(c, code))
            c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    /**
     * Downloads file [id] into [dest] (whole or not at all: written to `.part`, checked against
     * [md5] and [size], then renamed). A dropped connection, or a later call for the same file
     * after the app stopped, resumes where it stopped (the `.part` is named after the MD5).
     */
    suspend fun download(id: String, dest: File, md5: String, size: Long, onBytes: (Long) -> Unit = {}) {
        val part = partOf(dest, md5)
        part.parentFile?.mkdirs()
        if (part.length() > size) part.delete()
        call("download") { t ->
            val have = if (part.exists()) part.length() else 0L
            val c = open("GET", "$API/files/$id?alt=media", t)
            try {
                if (have in 1 until size) c.setRequestProperty("Range", "bytes=$have-")
                val code = c.responseCode
                if (code >= 400) throw HttpFailure(code, readBody(c, code))
                val append = code == 206 && have > 0
                c.inputStream.use { input -> java.io.FileOutputStream(part, append).use { out -> copy(input, out, onBytes) } }
            } finally {
                c.disconnect()
            }
        }
        val got = Hashing.md5(part)
        if (part.length() != size || got != md5) {
            part.delete()
            throw DriveError(DriveError.Kind.CHANGED, 0, "A download didn't match its checksum")
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) {
            part.delete()
            throw IOException("Could not save a downloaded file")
        }
    }

    private suspend fun copy(input: InputStream, out: OutputStream, onBytes: (Long) -> Unit) {
        val buf = ByteArray(64 * 1024)
        while (true) {
            coroutineContext.ensureActive()
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            onBytes(n.toLong())
        }
    }

    // ---------------------------------------------------------------- writing

    /** Uploads [bytes] as a new file [name] in [parent]; its id. Drive's MD5 must match. */
    suspend fun uploadBytes(name: String, parent: String, bytes: ByteArray, mime: String): String {
        val md5 = Hashing.md5(bytes)
        return call("upload") { t ->
            val boundary = "bn${Manifest.newRev()}"
            val meta = JSONObject().put("name", name).put("parents", JSONArray().put(parent)).put("mimeType", mime).toString()
            val head = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n--$boundary\r\nContent-Type: $mime\r\n\r\n"
            val tail = "\r\n--$boundary--\r\n"
            val body = head.toByteArray() + bytes + tail.toByteArray()
            val r = request("POST", "$UPLOAD/files?uploadType=multipart&fields=${q("id,md5Checksum,size")}", t, body, "multipart/related; boundary=$boundary")
            checked(JSONObject(r.body), md5, name)
        }
    }

    /**
     * Uploads [file] (a snapshot that doesn't change) as a new file [name] in [parent]; its id.
     * Small files go in one request, big ones in resumable chunks. Drive's MD5 must equal [md5].
     */
    suspend fun uploadFile(name: String, parent: String, file: File, md5: String, onBytes: (Long) -> Unit = {}): String {
        val size = file.length()
        if (size <= SIMPLE_MAX) {
            val bytes = file.readBytes()
            if (Hashing.md5(bytes) != md5) throw DriveError(DriveError.Kind.CHANGED, 0, "A file changed while it was sent")
            return uploadBytes(name, parent, bytes, BLOB_MIME).also { onBytes(size) }
        }
        var restarts = 0
        while (true) {
            val session = call("start upload") { t ->
                val meta = JSONObject().put("name", name).put("parents", JSONArray().put(parent)).put("mimeType", BLOB_MIME).toString().toByteArray()
                val r = request(
                    "POST", "$UPLOAD/files?uploadType=resumable&fields=${q("id,md5Checksum,size")}", t, meta, "application/json; charset=UTF-8",
                    mapOf("X-Upload-Content-Type" to BLOB_MIME, "X-Upload-Content-Length" to size.toString()),
                )
                r.header("Location") ?: throw IOException("No upload session")
            }
            try {
                return resume(session, name, file, size, md5, onBytes)
            } catch (e: DriveError) {
                // the session expired or was lost: start again a couple of times
                if (e.kind == DriveError.Kind.NOT_FOUND && restarts++ < 2) continue
                throw e
            }
        }
    }

    /** Sends [file] through upload [session] from wherever Drive has it up to. */
    private suspend fun resume(session: String, name: String, file: File, size: Long, md5: String, onBytes: (Long) -> Unit): String {
        var offset = 0L
        var failures = 0
        while (true) {
            coroutineContext.ensureActive()
            val end = minOf(offset + CHUNK, size) - 1
            val token = tokens.token()
            val result: JSONObject? = try {
                val c = open("PUT", session, token)
                try {
                    c.doOutput = true
                    c.setRequestProperty("Content-Range", "bytes $offset-$end/$size")
                    c.setFixedLengthStreamingMode(end - offset + 1)
                    java.io.RandomAccessFile(file, "r").use { raf ->
                        raf.seek(offset)
                        c.outputStream.use { out ->
                            val buf = ByteArray(64 * 1024)
                            var left = end - offset + 1
                            while (left > 0) {
                                val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                                if (n < 0) throw IOException("The file got shorter")
                                out.write(buf, 0, n)
                                left -= n
                            }
                        }
                    }
                    val code = c.responseCode
                    when {
                        code == 308 -> {
                            val next = rangeEnd(c.getHeaderField("Range"))
                            onBytes((next - offset).coerceAtLeast(0))
                            offset = next
                            null
                        }
                        code == 200 || code == 201 -> JSONObject(readBody(c, code))
                        code == 404 || code == 410 -> throw DriveError(DriveError.Kind.NOT_FOUND, code, "Upload session gone")
                        else -> throw HttpFailure(code, readBody(c, code))
                    }
                } finally {
                    c.disconnect()
                }
            } catch (e: DriveError) {
                throw e
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e is HttpFailure && e.code == 401) tokens.invalidate(token)
                else if (e is HttpFailure && !retryable(e)) throw classify(e)
                if (failures++ >= MAX_TRIES) throw if (e is HttpFailure) classify(e) else DriveError(DriveError.Kind.NETWORK, 0, "No connection to Google Drive")
                log("upload chunk: ${e.javaClass.simpleName}, asking where to go on")
                backoff(failures - 1)
                // ask Drive how much it has
                when (val s = status(session, size)) {
                    is JSONObject -> s
                    is Long -> { offset = s; null }
                    else -> null
                }
            }
            if (result != null) return checked(result, md5, name)
        }
    }

    /** How far upload [session] got: the next byte (Long), or the finished file (JSONObject). */
    private suspend fun status(session: String, size: Long): Any? = runCatching {
        val t = tokens.token()
        val c = open("PUT", session, t)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Range", "bytes */$size")
            c.setFixedLengthStreamingMode(0)
            c.outputStream.close()
            when (val code = c.responseCode) {
                308 -> rangeEnd(c.getHeaderField("Range"))
                200, 201 -> JSONObject(readBody(c, code))
                404, 410 -> throw DriveError(DriveError.Kind.NOT_FOUND, code, "Upload session gone")
                else -> null
            }
        } finally {
            c.disconnect()
        }
    }.getOrElse { if (it is DriveError) throw it else null }

    /** "bytes=0-1234" → 1235 (no header: nothing yet). */
    private fun rangeEnd(range: String?): Long = range?.substringAfterLast('-')?.trim()?.toLongOrNull()?.plus(1) ?: 0L

    /** The new file's id, once Drive's MD5 is the expected one (else the file is removed). */
    private suspend fun checked(o: JSONObject, md5: String, name: String): String {
        val id = o.getString("id")
        val got = o.optString("md5Checksum")
        if (got.isNotEmpty() && got != md5) {
            runCatching { delete(id) }
            throw DriveError(DriveError.Kind.CHANGED, 0, "Upload of $name didn't match its checksum")
        }
        return id
    }

    /** Deletes file [id] for good (already gone: fine). */
    suspend fun delete(id: String) {
        call("delete") { t -> request("DELETE", "$API/files/$id", t, ok = setOf(404)) }
    }

    /** The account's email and Drive space (used, limit; limit -1 when unlimited). */
    suspend fun about(): Triple<String?, Long, Long> = call("about") { t ->
        val o = JSONObject(request("GET", "$API/about?fields=${q("user(emailAddress),storageQuota(limit,usage)")}", t).body)
        val quota = o.optJSONObject("storageQuota")
        Triple(
            o.optJSONObject("user")?.optString("emailAddress")?.takeIf { it.isNotEmpty() },
            quota?.optString("usage")?.toLongOrNull() ?: -1L,
            quota?.optString("limit")?.toLongOrNull() ?: -1L,
        )
    }

    companion object {
        const val API = "https://www.googleapis.com/drive/v3"
        const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
        const val FOLDER_MIME = "application/vnd.google-apps.folder"
        const val BLOB_MIME = "application/octet-stream"
        private const val MAX_TRIES = 6
        /** Resumable chunks: a multiple of 256 KiB. */
        private const val CHUNK = 8L * 1024 * 1024
        /** Up to this, a file goes in one request. */
        private const val SIMPLE_MAX = 4L * 1024 * 1024
        private val RATE_REASONS = setOf("rateLimitExceeded", "userRateLimitExceeded", "sharingRateLimitExceeded")

        /** Where a download of [dest] with [md5] is written until it is complete. */
        fun partOf(dest: File, md5: String) = File(dest.path + "." + md5.take(8) + ".part")
    }
}
