package com.badnotes.ink.pro

import com.badnotes.ink.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** What the licence server said. */
sealed interface LicenceReply {
    /** Pro, with a fresh signed [licence]. */
    data class Granted(val licence: String) : LicenceReply

    /** No Pro for this account. */
    data object None : LicenceReply

    /**
     * Turned down: [code] is one of `unauthorized`, `invalid_purchase`, `refunded`, `pending`,
     * `other_account`, `not_ready`, `slow_down`, `server_error`, `bad_request`, or `offline` when
     * the server couldn't be reached; [message] is for people.
     */
    data class Refused(val code: String, val message: String, val status: Int = 0) : LicenceReply {
        /** Worth trying again later with the same purchase. */
        val retryLater: Boolean get() = code in RETRY

        private companion object {
            val RETRY = setOf("not_ready", "slow_down", "server_error", "pending", "offline")
        }
    }
}

/** The two calls to the licence server (https://api.badnotes.space, see its README). */
object LicenceApi {
    val base: String get() = BuildConfig.LICENCE_API.trimEnd('/')

    /** Whether [accessToken]'s Google account has Pro. */
    suspend fun status(accessToken: String): LicenceReply =
        post("/v1/status", JSONObject().put("accessToken", accessToken))

    /** Records a Google Play purchase for [accessToken]'s account. */
    suspend fun verifyPlay(accessToken: String, productId: String, purchaseToken: String, orderId: String?): LicenceReply =
        post(
            "/v1/play/verify",
            JSONObject().put("accessToken", accessToken).put("productId", productId).put("purchaseToken", purchaseToken)
                .apply { if (!orderId.isNullOrEmpty()) put("orderId", orderId) },
        )

    private suspend fun post(path: String, body: JSONObject): LicenceReply = withContext(Dispatchers.IO) {
        val (code, text) = try {
            val c = URL(base + path).openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.connectTimeout = 15_000
                c.readTimeout = 20_000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("Accept", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val status = c.responseCode
                val stream = if (status in 200..299) c.inputStream else c.errorStream
                status to stream?.use { s -> s.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            } finally {
                c.disconnect()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext LicenceReply.Refused("offline", "Couldn't reach BadNotes. Check your connection.")
        }
        parse(code, text)
    }

    /** The server's answer [text] with HTTP [code]. */
    fun parse(code: Int, text: String): LicenceReply {
        val j = runCatching { JSONObject(text) }.getOrNull() ?: JSONObject()
        if (code == 200) {
            val licence = j.optString("licence")
            return if (j.opt("pro") == true && licence.isNotEmpty()) LicenceReply.Granted(licence) else LicenceReply.None
        }
        return LicenceReply.Refused(
            j.optString("error").ifEmpty { if (code == 401) "unauthorized" else "server_error" },
            j.optString("message").ifEmpty { "Something went wrong. Try again later." },
            code,
        )
    }
}
