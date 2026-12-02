package com.badnotes.ink.ui.editor

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * BadNotes' voice typing in a text box: the mic listens (English or Hindi, India) and each
 * phrase heard is added to the text. Stops by itself after a pause, or when tapped again.
 */
@Stable
class VoiceTyping internal constructor(private val start: () -> Unit, private val stop: () -> Unit) {
    var listening by mutableStateOf(false)
        internal set
    var hindi by mutableStateOf(false)
    val available: Boolean get() = true
    fun toggle() = if (listening) stop() else start()
}

@Composable
fun rememberVoiceTyping(onText: (String) -> Unit, onError: (String) -> Unit): VoiceTyping {
    val context = LocalContext.current
    val onTextNow = rememberUpdatedState(onText)
    val onErrorNow = rememberUpdatedState(onError)
    var recognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    lateinit var voice: VoiceTyping
    voice = remember {
        VoiceTyping(
            start = start@{
                if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                    onErrorNow.value("Voice typing isn't available on this device")
                    return@start
                }
                if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    onErrorNow.value("Allow the microphone for BadNotes Ink to type by voice")
                    return@start
                }
                val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
                r.setRecognitionListener(object : RecognitionListener {
                    override fun onResults(results: Bundle?) {
                        results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                            ?.takeIf { it.isNotBlank() }?.let { onTextNow.value(it) }
                        voice.listening = false
                    }
                    override fun onError(error: Int) {
                        voice.listening = false
                        if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT &&
                            error != SpeechRecognizer.ERROR_CLIENT
                        ) onErrorNow.value("Couldn't hear that")
                    }
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val lang = if (voice.hindi) "hi-IN" else "en-IN"
                r.startListening(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang),
                )
                voice.listening = true
            },
            stop = {
                recognizer?.stopListening()
                voice.listening = false
            },
        )
    }
    DisposableEffect(Unit) { onDispose { recognizer?.destroy() } }
    return voice
}
