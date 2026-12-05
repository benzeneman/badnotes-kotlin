package com.badnotes.ink.search

import android.content.Context
import android.graphics.RectF
import android.util.Log
import androidx.ink.strokes.StrokeInput
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.Tool
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognition
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModel
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognitionModelIdentifier
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizer
import com.google.mlkit.vision.digitalink.recognition.DigitalInkRecognizerOptions
import com.google.mlkit.vision.digitalink.recognition.Ink
import com.google.mlkit.vision.digitalink.recognition.RecognitionContext
import com.google.mlkit.vision.digitalink.recognition.WritingArea
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** The languages handwriting is read in for search (BadNotes: English and Hindi). */
object HandwritingLanguages {
    val all = linkedMapOf("en" to "English", "hi" to "हिन्दी (Hindi)")

    fun tag(code: String) = if (code == "hi") "hi-IN" else "en-US"

    fun chosen(context: Context): List<String> =
        context.getSharedPreferences("editor", Context.MODE_PRIVATE).getString("hwLangs", "en,hi")!!
            .split(',').filter { it in all }.ifEmpty { listOf("en") }

    fun set(context: Context, codes: List<String>) =
        context.getSharedPreferences("editor", Context.MODE_PRIVATE).edit()
            .putString("hwLangs", codes.filter { it in all }.ifEmpty { listOf("en") }.joinToString(",")).apply()
}

/**
 * A line of handwriting as it was read: its likeliest readings (best first, in every
 * language), where it is on its page, and where each of its words is (groups of strokes with
 * a gap between them), so a search can light up just the word.
 */
class OcrLine(val texts: List<String>, val rect: RectF, val words: List<RectF>)

/** A page's handwriting as read; [key] tells whether the page changed since. */
class OcrPage(val key: String, val lines: List<OcrLine>)

/**
 * ML Kit Digital Ink, shared by every note: one recognition at a time, models downloaded once
 * (~20 MB each), then fully on the device.
 */
object InkReader {
    private val mutex = Mutex()
    private val recognizers = HashMap<String, DigitalInkRecognizer>()
    private val models = HashMap<String, DigitalInkRecognitionModel>()

    private fun model(code: String): DigitalInkRecognitionModel? = models[code] ?: run {
        val id = DigitalInkRecognitionModelIdentifier.fromLanguageTag(HandwritingLanguages.tag(code)) ?: return null
        DigitalInkRecognitionModel.builder(id).build().also { models[code] = it }
    }

    /** Whether [code]'s model is on the device, downloading it first if [download]. */
    suspend fun ensureModel(code: String, download: Boolean = true): Boolean = withContext(Dispatchers.IO) {
        val m = mutex.withLock { model(code) } ?: return@withContext false
        val manager = RemoteModelManager.getInstance()
        if (manager.isModelDownloaded(m).await()) return@withContext true
        if (!download) return@withContext false
        runCatching { manager.download(m, DownloadConditions.Builder().build()).await() }.isSuccess &&
            manager.isModelDownloaded(m).await()
    }

    /** Up to three readings of [strokes] in [code], best first; [before] is the text written before them. */
    suspend fun read(code: String, strokes: List<InkItem>, before: String, width: Float, height: Float): List<String> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val m = model(code) ?: return@withLock emptyList()
                val r = recognizers.getOrPut(code) {
                    DigitalInkRecognition.getClient(DigitalInkRecognizerOptions.builder(m).build())
                }
                val ink = Ink.builder()
                var clock = 0L
                val tmp = StrokeInput()
                for (item in strokes) {
                    val sb = Ink.Stroke.builder()
                    val inputs = item.stroke.inputs
                    for (i in 0 until inputs.size) {
                        inputs.populate(i, tmp)
                        sb.addPoint(Ink.Point.create(tmp.x, tmp.y, clock + tmp.elapsedTimeMillis))
                    }
                    clock += inputs.getDurationMillis() + 100
                    ink.addStroke(sb.build())
                }
                val context = RecognitionContext.builder()
                    .setPreContext(before.takeLast(20))
                    .setWritingArea(WritingArea(width.coerceAtLeast(1f), height.coerceAtLeast(1f)))
                    .build()
                r.recognize(ink.build(), context).await().candidates.take(3).map { it.text }
            }
        }
}

/**
 * The note's handwriting, read for search and kept beside the note (`ocr.json`, by page uid).
 * Only pages that changed since are read again, one line at a time, never while the pen is
 * down, so writing doesn't stutter.
 */
class HandwritingIndex(private val app: Context, dir: File) {
    private val file = File(dir, "ocr.json")

    /** By page uid. */
    @Volatile var pages: Map<Int, OcrPage> = emptyMap()
        private set

    /** Goes up each time something new was read. */
    val version = MutableStateFlow(0)

    /** Pages read so far of those to read, while reading. */
    private val _progress = MutableStateFlow<Pair<Int, Int>?>(null)
    val progress: StateFlow<Pair<Int, Int>?> = _progress

    /** Why handwriting can't be read now (e.g. a model not downloaded yet, offline), or null. */
    val problem = MutableStateFlow<String?>(null)

    private val running = Mutex()
    @Volatile private var again = false
    @Volatile private var loaded = false

    /** Reads the saved index. Called off the main thread. */
    fun load() {
        if (loaded) return
        loaded = true
        if (!file.exists()) return
        runCatching {
            val o = JSONObject(file.readText())
            val ps = o.getJSONObject("pages")
            val out = HashMap<Int, OcrPage>()
            for (k in ps.keys()) {
                val p = ps.getJSONObject(k)
                val lines = ArrayList<OcrLine>()
                val h = p.optJSONArray("h") ?: JSONArray()
                for (i in 0 until h.length()) {
                    val l = h.getJSONObject(i)
                    val t = l.getJSONArray("t")
                    val texts = (0 until t.length()).map { TextMatch.dropJunkWords(t.getString(it)) }.filter { it.isNotEmpty() }
                    if (texts.isEmpty()) continue
                    val w = l.optJSONArray("w") ?: JSONArray()
                    lines.add(OcrLine(texts, rectOf(l.getJSONArray("r")), (0 until w.length()).map { rectOf(w.getJSONArray(it)) }))
                }
                out[k.toInt()] = OcrPage(p.optString("k"), lines)
            }
            pages = out
        }.onFailure { Log.w(TAG, "index unreadable", it) }
    }

    private fun rectOf(a: JSONArray) = RectF(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(), a.getDouble(3).toFloat())
    private fun arr(r: RectF) = JSONArray().put(r.left.toDouble()).put(r.top.toDouble()).put(r.right.toDouble()).put(r.bottom.toDouble())

    /** The handwriting of [page] as read, if read since it last changed. */
    fun linesOf(page: Page): List<OcrLine> {
        val p = pages[page.uid] ?: return emptyList()
        return if (p.key == keyOf(page, HandwritingLanguages.chosen(app))) p.lines else emptyList()
    }

    /** True if some page with writing on it isn't read yet. */
    fun stale(all: List<Page>): Boolean {
        val langs = HandwritingLanguages.chosen(app)
        return all.any { p -> pages[p.uid]?.key != keyOf(p, langs) && p.inks.any { isWriting(it) } }
    }

    /**
     * Reads the pages of [all] that changed since they were last read, and saves the index.
     * [busy] is true while the pen is down: reading waits. A call while one runs makes that
     * one go round again when done.
     */
    suspend fun update(all: List<Page>, busy: () -> Boolean) {
        if (!running.tryLock()) { again = true; return }
        try {
            do {
                again = false
                runOnce(all, busy)
            } while (again)
        } finally {
            running.unlock()
        }
    }

    private suspend fun runOnce(all: List<Page>, busy: () -> Boolean) {
        load()
        val langs = HandwritingLanguages.chosen(app)
        val todo = all.filter { p -> pages[p.uid]?.key != keyOf(p, langs) }
        if (todo.isEmpty()) return
        val ready = langs.filter { InkReader.ensureModel(it) }
        problem.value = when {
            ready.isEmpty() -> "Handwriting can't be read yet: connect to the internet once to get the language models"
            ready.size < langs.size -> "Some handwriting languages are still downloading"
            else -> null
        }
        var done = 0
        try {
            for (page in todo) {
                _progress.value = done to todo.size
                val key = keyOf(page, langs)
                val writing = page.inks.filter { isWriting(it) }
                val lines = groupIntoLines(writing)
                val read = ArrayList<Pair<MutableList<String>, Int>>() // readings, line number
                var readAny = lines.isEmpty()
                for (code in ready) {
                    var before = ""
                    var failed = false
                    for ((j, line) in lines.withIndex()) {
                        while (busy()) delay(300) // writing comes first
                        val box = boundsOf(line)
                        val texts = try {
                            InkReader.read(code, line, before, maxOf(page.width, box.width()), box.height())
                        } catch (t: Throwable) {
                            Log.w(TAG, "read failed ($code)", t)
                            failed = true
                            break
                        }
                        // a stray dot or dash read as "\" or "_" is no word; readings that differ only in capitals once
                        val seen = HashSet<String>()
                        val kept = texts.filter { t -> t.any(TextMatch::isWordChar) && seen.add(t.lowercase()) }
                        if (kept.isNotEmpty()) {
                            before = "$before ${kept.first()}"
                            val same = read.indexOfFirst { it.second == j }
                            if (same >= 0) read[same].first.addAll(kept) else read.add(kept.toMutableList() to j)
                        }
                    }
                    if (!failed) readAny = true
                }
                val ocr = read.sortedBy { it.second }.map { (texts, j) ->
                    OcrLine(texts, boundsOf(lines[j]), wordsOf(lines[j]))
                }
                // not read (no model yet): no key, so it's read again next time
                pages = pages + (page.uid to OcrPage(if (readAny) key else "", ocr))
                done++
                version.value++
                save() // a note closed halfway keeps what was read
            }
        } finally {
            _progress.value = null
        }
        // pages gone from the note are dropped from the index
        val uids = all.map { it.uid }.toHashSet()
        pages = pages.filterKeys { it in uids }
        save()
    }

    private fun save() = runCatching {
        val ps = JSONObject()
        for ((uid, p) in pages) {
            val h = JSONArray()
            for (l in p.lines) {
                val w = JSONArray()
                for (r in l.words) w.put(arr(r))
                h.put(JSONObject().put("t", JSONArray(l.texts)).put("r", arr(l.rect)).put("w", w))
            }
            ps.put(uid.toString(), JSONObject().put("k", p.key).put("h", h))
        }
        val tmp = File(file.parentFile, "ocr.json.tmp")
        tmp.writeText(JSONObject().put("v", 1).put("pages", ps).toString())
        tmp.renameTo(file)
    }.onFailure { Log.w(TAG, "index not saved", it) }

    companion object {
        private const val TAG = "HandwritingIndex"

        /** A pen's or pencil's stroke: writing, not a highlighter, tape or shape. */
        fun isWriting(item: InkItem): Boolean =
            item.stroke.inputs.size > 1 && when (item.tool) {
                Tool.FOUNTAIN, Tool.BALL, Tool.PENCIL, Tool.BRUSH, Tool.CALLIGRAPHY -> true
                else -> false
            }

        /** A page's fingerprint: its writing and the languages it's read in. */
        fun keyOf(page: Page, langs: List<String>): String {
            var count = 0
            var points = 0
            var sum = 0.0
            for (s in page.inks) {
                if (!isWriting(s)) continue
                count++
                points += s.stroke.inputs.size
                sum += s.bounds.left * 3.0 + s.bounds.top * 7.0 + s.bounds.right + (s.id % 9973)
            }
            return "${langs.joinToString(",")}:$count:$points:${Math.round(sum)}"
        }

        private fun boundsOf(strokes: List<InkItem>): RectF {
            val r = RectF(strokes[0].bounds.left, strokes[0].bounds.top, strokes[0].bounds.right, strokes[0].bounds.bottom)
            for (s in strokes) r.union(s.bounds.left, s.bounds.top, s.bounds.right, s.bounds.bottom)
            return r
        }

        /** Lines of writing by vertical overlap, top to bottom; each line left to right. */
        fun groupIntoLines(strokes: List<InkItem>): List<List<InkItem>> {
            class Line(val items: MutableList<InkItem>, var top: Float, var bottom: Float)
            val lines = ArrayList<Line>()
            for (s in strokes.sortedBy { (it.bounds.top + it.bounds.bottom) / 2f }) {
                val b = s.bounds
                val l = lines.firstOrNull { l ->
                    val overlap = minOf(l.bottom, b.bottom) - maxOf(l.top, b.top)
                    overlap > 0.5f * minOf(l.bottom - l.top, b.height).coerceAtLeast(1f)
                }
                if (l == null) lines.add(Line(mutableListOf(s), b.top, b.bottom))
                else { l.items.add(s); l.top = minOf(l.top, b.top); l.bottom = maxOf(l.bottom, b.bottom) }
            }
            return lines.sortedBy { it.top }.map { l -> l.items.sortedBy { it.bounds.left } }
        }

        /**
         * A line's words: strokes left to right, a new word wherever the gap to what's before
         * is wider than about half a letter's height.
         */
        fun wordsOf(line: List<InkItem>): List<RectF> {
            if (line.isEmpty()) return emptyList()
            val heights = line.map { it.bounds.height }.sorted()
            val gap = maxOf(heights[heights.size / 2] * 0.45f, 4f)
            val out = ArrayList<RectF>()
            for (s in line) {
                val b = s.bounds
                val last = out.lastOrNull()
                if (last != null && b.left - last.right <= gap) last.union(b.left, b.top, b.right, b.bottom)
                else out.add(RectF(b.left, b.top, b.right, b.bottom))
            }
            return out
        }
    }
}
