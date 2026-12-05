package com.badnotes.ink.sync

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Google sign-in for Drive through the Identity Authorization API: scope drive.file only (the
 * files this app makes). No client secret in the app: Google matches the app by its package name
 * and signing certificate (an Android OAuth client in Google Cloud Console). Tokens live in
 * memory only.
 */
object GoogleAuth {
    const val DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"

    sealed interface Outcome {
        data class Token(val token: String) : Outcome
        /** Google wants the user to choose an account or allow access: show [intent]. */
        data class NeedsUi(val intent: PendingIntent) : Outcome
        data class Failed(val message: String, val cancelled: Boolean = false) : Outcome
    }

    private fun request(email: String?): AuthorizationRequest {
        val b = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_FILE)))
        if (email != null) b.setAccount(Account(email, "com.google"))
        return b.build()
    }

    /** A token for [email] (null: let Google ask which account), or what's in the way. Never throws. */
    suspend fun authorize(c: Context, email: String?): Outcome = try {
        outcome(Identity.getAuthorizationClient(c).authorize(request(email)).await())
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        Outcome.Failed(message(e.statusCode), cancelled = e.statusCode == CommonStatusCodes.CANCELED)
    } catch (e: Exception) {
        Outcome.Failed("Google sign-in isn't available on this device (${e.javaClass.simpleName})")
    }

    /** The result of the sign-in screen opened from [Outcome.NeedsUi]. */
    fun fromIntent(c: Context, data: Intent?): Outcome {
        if (data == null) return Outcome.Failed("Sign-in was cancelled", cancelled = true)
        return try {
            outcome(Identity.getAuthorizationClient(c).getAuthorizationResultFromIntent(data))
        } catch (e: ApiException) {
            Outcome.Failed(message(e.statusCode), cancelled = e.statusCode == CommonStatusCodes.CANCELED)
        } catch (e: Exception) {
            Outcome.Failed("Google sign-in failed (${e.javaClass.simpleName})")
        }
    }

    private fun outcome(r: AuthorizationResult): Outcome {
        val pending = r.pendingIntent
        val token = r.accessToken
        return when {
            r.hasResolution() && pending != null -> Outcome.NeedsUi(pending)
            token.isNullOrEmpty() -> Outcome.Failed("Google didn't give access to Drive")
            r.grantedScopes.none { it == DRIVE_FILE } -> Outcome.Failed("Allow BadNotes to see the Google Drive files it makes, to sync")
            else -> Outcome.Token(token)
        }
    }

    /** Forgets a token Drive no longer takes, so the next [authorize] gets a fresh one. */
    suspend fun clearToken(c: Context, token: String) {
        try {
            Identity.getAuthorizationClient(c).clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun message(code: Int): String = when (code) {
        CommonStatusCodes.CANCELED -> "Sign-in was cancelled"
        CommonStatusCodes.NETWORK_ERROR -> "No internet connection"
        CommonStatusCodes.DEVELOPER_ERROR ->
            "Google sign-in isn't set up for this version of the app yet (its Android OAuth client in Google Cloud Console)"
        CommonStatusCodes.SIGN_IN_REQUIRED -> "Sign in again to keep syncing"
        else -> "Google sign-in failed (code $code)"
    }
}
