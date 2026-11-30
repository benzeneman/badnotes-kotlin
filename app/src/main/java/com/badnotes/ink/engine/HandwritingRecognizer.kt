package com.badnotes.ink.engine

import androidx.ink.strokes.StrokeInput
import com.badnotes.ink.model.InkItem
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * ML Kit Digital Ink: turns selected handwriting into text, fully on-device once the
 * language model (~20 MB) has been downloaded the first time.
 */
class HandwritingRecognizer(private val languageTag: String = "en-US") {

    private val mutex = Mutex()
    private var model: DigitalInkRecognitionModel? = null
    private var recognizer: DigitalInkRecognizer? = null

    suspend fun isModelReady(): Boolean = withContext(Dispatchers.IO) {
        val m = model() ?: return@withContext false
        RemoteModelManager.getInstance().isModelDownloaded(m).await()
    }

    private fun model(): DigitalInkRecognitionModel? {
        model?.let { return it }
        val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(languageTag) ?: return null
        return DigitalInkRecognitionModel.builder(id).build().also { model = it }
    }

    /** Downloads the model if needed, then recognises. Returns the best candidates (best first). */
    suspend fun recognize(items: List<InkItem>): List<String> = mutex.withLock {
        withContext(Dispatchers.IO) {
            val m = model() ?: error("No handwriting model for $languageTag")
            val manager = RemoteModelManager.getInstance()
            if (!manager.isModelDownloaded(m).await()) {
                manager.download(m, DownloadConditions.Builder().build()).await()
            }
            val r = recognizer ?: DigitalInkRecognition.getClient(
                DigitalInkRecognizerOptions.builder(m).build(),
            ).also { recognizer = it }

            val ink = Ink.builder()
            // Strokes in reading order: top-to-bottom lines, then left-to-right.
            val ordered = items.filter { it.layer == com.badnotes.ink.model.Layer.INK }
                .sortedWith(compareBy({ (it.bounds.centerY / 40f).toInt() }, { it.bounds.left }))
            var clock = 0L
            val tmp = StrokeInput()
            for (item in ordered) {
                val sb = Ink.Stroke.builder()
                val inputs = item.stroke.inputs
                for (i in 0 until inputs.size) {
                    inputs.populate(i, tmp)
                    sb.addPoint(Ink.Point.create(tmp.x, tmp.y, clock + tmp.elapsedTimeMillis))
                }
                clock += inputs.getDurationMillis() + 100
                ink.addStroke(sb.build())
            }
            val result = r.recognize(ink.build()).await()
            result.candidates.map { it.text }
        }
    }

    fun close() {
        recognizer?.close()
        recognizer = null
    }
}
