package com.badnotes.ink.ui.home

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.badnotes.ink.data.AppLock
import com.badnotes.ink.ui.components.BnButton
import com.badnotes.ink.ui.components.BnButtonKind
import com.badnotes.ink.ui.icons.Lucide
import com.badnotes.ink.ui.theme.BnTheme
import com.badnotes.ink.ui.theme.BnType
import kotlinx.coroutines.flow.first

/** The device can check who's there: a screen lock is set (needed to turn the app lock on). */
fun deviceSecure(c: Context): Boolean = c.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

/**
 * Asks for the fingerprint, face or screen lock (the platform prompt, no library). [onOk] runs
 * when it matches, [onError] with the reason when the prompt closes without it. With no screen
 * lock left on the device there's nothing to ask for, so it opens.
 */
fun askToUnlock(c: Context, onOk: () -> Unit, onError: (String) -> Unit) {
    if (!deviceSecure(c)) { onOk(); return }
    AppLock.authenticating = true
    runCatching {
        val b = BiometricPrompt.Builder(c).setTitle("Unlock BadNotes")
        if (Build.VERSION.SDK_INT >= 30) {
            b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        }
        b.build().authenticate(CancellationSignal(), c.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                AppLock.authenticating = false
                onOk()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                AppLock.authenticating = false
                onError(errString?.toString() ?: "Not unlocked")
            }
        })
    }.onFailure {
        AppLock.authenticating = false
        onError(it.message ?: "Could not ask to unlock")
    }
}

/**
 * Covers the whole app while [AppLock] is shut: an opaque layer in the activity's window (there
 * from the first frame) and the lock in a window of its own above any dialog left open. The
 * screens under it stay as they were (a note, a recording, the feature tour), only hidden.
 * Asks to unlock once each time it shuts; Unlock asks again. Back leaves the app.
 */
@Composable
fun AppLockGate() {
    val locked by AppLock.locked.collectAsState()
    if (!locked) return
    val c = BnTheme.colors
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var message by remember { mutableStateOf<String?>(null) }
    fun ask() {
        if (AppLock.authenticating) return
        message = null
        askToUnlock(context, onOk = { AppLock.unlock() }, onError = { message = it })
    }
    LaunchedEffect(Unit) {
        // the prompt can only show once the app is in front
        owner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        ask()
    }
    val cover = Modifier.fillMaxSize().background(c.desk).pointerInput(Unit) {
        awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
    }
    Box(cover)
    Dialog(
        onDismissRequest = { (context as? android.app.Activity)?.moveTaskToBack(true) },
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(cover.safeDrawingPadding(), contentAlignment = Alignment.Center) {
            Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                BnLogo(56.dp)
                Spacer(Modifier.height(18.dp))
                Text("BadNotes is locked", style = BnType.title.copy(color = c.text))
                Spacer(Modifier.height(6.dp))
                Text(
                    message ?: "Use your fingerprint, face or screen lock", textAlign = TextAlign.Center,
                    style = BnType.caption.copy(color = c.muted),
                )
                Spacer(Modifier.height(22.dp))
                BnButton("Unlock", { ask() }, kind = BnButtonKind.Primary, icon = Lucide.Lock)
            }
        }
    }
}
