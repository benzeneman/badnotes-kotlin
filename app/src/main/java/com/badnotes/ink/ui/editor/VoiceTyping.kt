package com.badnotes.ink.ui.editor

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * BadNotes' voice typing in a text box: the mic listens (English or Hindi, India) and what is
 * heard goes into the text as it is spoken (partial results replace each other, the final one
 * stays). Stops by itself after a pause, or when tapped again. The first tap asks for the
 * microphone and starts once it is allowed. [message] is shown by the bar (it sits above the
 * keyboard, where a snackbar would be hidden).
 */
@Stable
class VoiceTyping internal constructor(private val start: () -> Unit, private val stop: () -> Unit) {
    var listening by mutableStateOf(false)
        internal set
    var hindi by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
        internal set
    fun toggle() = if (listening) stop() else start()
}

@Composable
fun rememberVoiceTyping(read: () -> String, write: (String) -> Unit): VoiceTyping {
    val context = LocalContext.current
    val readNow = rememberUpdatedState(read)
    val writeNow = rememberUpdatedState(write)
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    lateinit var voice: VoiceTyping
    // the text before this phrase; what is heard is put after it
    var base = ""

    fun join(heard: String): String =
        if (base.isEmpty() || base.endsWith(" ") || base.endsWith("\n")) base + heard else "$base $heard"

    fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            voice.message = "Voice typing isn't available on this device"
            return
        }
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onPartialResults(partialResults: Bundle?) {
                partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }?.let { writeNow.value(join(it)) }
            }
            override fun onResults(results: Bundle?) {
                val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
                writeNow.value(if (heard != null) join(heard) else base)
                voice.listening = false
            }
            override fun onError(error: Int) {
                voice.listening = false
                voice.message = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that. Tap the mic and speak again."
                    SpeechRecognizer.ERROR_CLIENT -> null
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow the microphone to type by voice"
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice typing needs the internet (or an offline language pack)"
                    else -> "Voice typing stopped (error $error)"
                }
            }
            override fun onReadyForSpeech(params: Bundle?) { voice.message = null }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        base = readNow.value()
        val lang = if (voice.hindi) "hi-IN" else "en-IN"
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true),
        )
        voice.listening = true
        voice.message = "Listening…"
    }

    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) listen() else voice.message = "Allow the microphone to type by voice"
    }
    voice = remember {
        VoiceTyping(
            start = {
                voice.message = null
                if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
                else askMic.launch(android.Manifest.permission.RECORD_AUDIO)
            },
            stop = {
                recognizer?.stopListening()
                voice.listening = false
                voice.message = null
            },
        )
    }
    // a note fades away after a few seconds (not "Listening…", which goes when listening does)
    val msg = voice.message
    LaunchedEffect(msg, voice.listening) {
        if (msg != null && !voice.listening) { kotlinx.coroutines.delay(3500); voice.message = null }
        if (!voice.listening && msg == "Listening…") voice.message = null
    }
    DisposableEffect(Unit) { onDispose { recognizer?.destroy() } }
    return voice
}
