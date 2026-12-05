package com.badnotes.ink.pro

import com.badnotes.ink.BuildConfig
import com.google.crypto.tink.subtle.Ed25519Verify
import org.json.JSONObject
import java.util.Base64

/**
 * A BadNotes Pro licence as the licence server signs it:
 * `base64url(payload) "." base64url(Ed25519 signature of the payload)`, without padding. The
 * payload is `{email, pro, src, iat, exp}` (seconds); exp is about 30 days after iat, so Pro keeps
 * working offline until then.
 */
data class Licence(
    val email: String,
    /** Where it was bought: `play`, `play-test`, `manual`, … */
    val source: String,
    val issuedSec: Long,
    val expiresSec: Long,
) {
    companion object {
        /** The server's public key, base64 (public: committed, CI may override it, see build.gradle.kts). */
        val PUBLIC_KEY: String get() = BuildConfig.LICENCE_PUBKEY

        /**
         * The licence in [text] if its signature is good (made with [key]), it belongs to [email]
         * and it hasn't run out at [nowMs]; otherwise null. Never throws.
         */
        fun check(text: String, email: String, nowMs: Long = System.currentTimeMillis(), key: String = PUBLIC_KEY): Licence? {
            return try {
                val parts = text.trim().split('.')
                if (parts.size != 2 || parts[0].isEmpty() || parts[1].isEmpty()) return null
                val payload = Base64.getUrlDecoder().decode(parts[0])
                val signature = Base64.getUrlDecoder().decode(parts[1])
                // throws GeneralSecurityException when the signature isn't the key's
                Ed25519Verify(Base64.getDecoder().decode(key.trim())).verify(signature, payload)
                val j = JSONObject(String(payload, Charsets.UTF_8))
                if (j.opt("pro") != true) return null
                val owner = j.optString("email").trim().lowercase()
                if (owner.isEmpty() || owner != email.trim().lowercase()) return null
                if (!j.has("iat") || !j.has("exp")) return null
                val licence = Licence(owner, j.optString("src"), j.getLong("iat"), j.getLong("exp"))
                if (nowMs >= licence.expiresSec * 1000L) null else licence
            } catch (e: Exception) {
                null
            }
        }
    }
}
