package com.badnotes.ink.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.net.Uri
import androidx.ink.storage.decode
import androidx.ink.storage.encode
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInputBatch
import com.badnotes.ink.engine.Brushes
import com.badnotes.ink.model.Bounds
import com.badnotes.ink.model.EraseMask
import com.badnotes.ink.model.ImageItem
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.Page
import com.badnotes.ink.model.PageObject
import com.badnotes.ink.model.PenSettings
import com.badnotes.ink.model.TextItem
import com.badnotes.ink.model.Tool
import com.badnotes.ink.model.TrashedPage
import com.badnotes.ink.pdf.PdfEngine
import com.badnotes.ink.render.PageRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID

data class NoteInfo(
    val id: String,
    val title: String,
    val updated: Long,
    val pageCount: Int,
    val isPdf: Boolean,
    val thumb: File,
    /** The folder it is in: "" for the desk, else e.g. "/College/Physics". */
    val folder: String = "",
    /** A whiteboard (one endless sheet), listed apart from notebooks. */
    val board: Boolean = false,
    /** The cover chosen (BadNotes cover id), or "" to show the first page. */
    val cover: String = "",
    /** Whether the notebook's name is written on its [cover] ("Show notebook name"; off unless chosen). */
    val coverName: Boolean = false,
    /** Bookmarked pages (from 0), for Favorites › Pages. */
    val bookmarks: List<Int> = emptyList(),
    /** Only in the cloud so far: cloud sync is downloading it (a placeholder, see sync.Placeholders). */
    val remote: Boolean = false,
)

/**
 * Files on disk, one folder per note:
 *   meta.json   title, pages, placed objects (images, ...) with their z order
 *   ink.bin     strokes (Ink's compressed StrokeInputBatch encoding + tool/colour/size)
 *   source.pdf  original PDF (PDF notes only)
 *   thumb.jpg   first page preview for the home grid (loaded with Coil)
 *   times.bin   when each stroke was written (stroke id → wall-clock ms), for recordings. A
 *               file of its own so older app versions still open the note (they ignore it).
 *   recordings.json + rec_*.m4a   sound recorded while writing (see audio.Recordings)
 * All functions are suspend and run on Dispatchers.IO.
 */
class NoteRepository(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "notes").apply { mkdirs() }

    fun dirOf(id: String) = File(root, id)

    /** A picked or shared file's own name ("Lecture 3.pdf"), not the provider's id ("msf:1000004405"). */
    fun displayName(uri: Uri): String? = runCatching {
        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
            if (cur.moveToFirst()) cur.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** [displayName] without its .pdf / .note / image extension: a title for what it becomes. */
    fun titleOf(uri: Uri): String? = displayName(uri)?.replace(Regex("\\.(pdf|note|badnotes|png|jpe?g|webp|heic)$", RegexOption.IGNORE_CASE), "")?.trim()?.takeIf { it.isNotEmpty() }

    suspend fun list(): List<NoteInfo> = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty().mapNotNull(::infoOf).sortedByDescending { it.updated }
    }

    /** Note [id]'s info, read on the calling thread (one small file); null if it isn't a listed note. */
    fun info(id: String): NoteInfo? = infoOf(dirOf(id))

    /** The info of the note kept in [dir] (also a note in the Trash). */
    fun infoOf(dir: File): NoteInfo? {
        val meta = File(dir, META).takeIf { it.exists() } ?: return null
        return runCatching {
            val j = JSONObject(meta.readText())
            // A quick note's handwriting lives in a note of its own, shown only on the board.
            if (j.optBoolean("quick")) return null
            NoteInfo(
                id = dir.name,
                title = j.getString("title"),
                updated = j.optLong("updated"),
                pageCount = j.getJSONArray("pages").length(),
                isPdf = j.optString("pdf").isNotEmpty(),
                thumb = File(dir, THUMB),
                folder = j.optString("folder", ""),
                // "cover" was used for covers once, but it is also the two-page view's cover-alone flag.
                cover = j.optString("coverDesign", "").ifEmpty { ((j.opt("cover") as? String) ?: "") },
                coverName = j.optBoolean("coverName", false),
                board = j.getJSONArray("pages").let { p -> p.length() == 1 && p.getJSONObject(0).optDouble("w") >= com.badnotes.ink.model.BOARD_SIDE },
                bookmarks = j.getJSONArray("pages").let { p -> (0 until p.length()).filter { p.getJSONObject(it).optBoolean("fav") } },
            )
        }.getOrNull()
    }

    /**
     * The handwriting of a quick note: a one-page note of the note's shape and colour, written in
     * the same editor as notebooks, kept off the desk (meta "quick").
     */
    suspend fun createQuickInk(color: Int): String {
        val id = createBlank(
            "Quick note", pageCount = 1,
            paper = com.badnotes.ink.model.Paper(pattern = com.badnotes.ink.model.PaperPattern.PLAIN, color = color),
            w = 840.0, h = 720.0,
        )
        withContext(Dispatchers.IO) {
            val dir = dirOf(id)
            val meta = JSONObject(File(dir, META).readText()).put("quick", true)
            writeMeta(dir, meta)
        }
        return id
    }

    /** A quick note's handwriting page takes the note's colour (it may have changed since). */
    suspend fun setQuickPaper(id: String, color: Int) = withContext(Dispatchers.IO) {
        NoteFileLock.write(id) {
            val dir = dirOf(id)
            val meta = runCatching { JSONObject(File(dir, META).readText()) }.getOrNull() ?: return@write
            val page = meta.optJSONArray("pages")?.optJSONObject(0) ?: return@write
            val paper = page.optJSONObject("paper") ?: JSONObject().also { page.put("paper", it) }
            if (paper.optInt("c", com.badnotes.ink.model.Paper.WHITE) == color) return@write
            paper.put("c", color)
            writeMeta(dir, meta)
        }
        changed(id)
    }

    /** Cloud sync goes up a moment after the user changed note [id]. */
    private fun changed(id: String) = com.badnotes.ink.sync.CloudSync.noteSaved(app, id)

    /** A new whiteboard: one endless sheet with dots, opened in its middle. */
    suspend fun createBoard(title: String): String = createBlank(
        title, pageCount = 1, paper = com.badnotes.ink.model.Paper.CLASSIC,
        w = com.badnotes.ink.model.BOARD_SIDE.toDouble(), h = com.badnotes.ink.model.BOARD_SIDE.toDouble(),
    )

    /**
     * A new notebook of [pageCount] pages of [w]×[h] page units on [paper]. A picture template
     * ([paper].image, a library file) is copied into the note.
     */
    suspend fun createBlank(
        title: String, pageCount: Int = 1,
        paper: com.badnotes.ink.model.Paper = com.badnotes.ink.model.Paper.CLASSIC,
        w: Double = A4_W, h: Double = A4_H,
    ): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val dir = dirOf(id).apply { mkdirs() }
        val pp = paper.image?.let { src -> paper.copy(image = copyTemplateInto(dir, File(src))) } ?: paper
        val pages = JSONArray()
        repeat(pageCount) { pages.put(JSONObject().put("w", w).put("h", h).put("pdf", -1).put("paper", pp.toJson())) }
        writeMeta(dir, JSONObject().put("title", title).put("pdf", "").put("pages", pages).put("objects", JSONArray()))
        id
    }

    /**
     * [uri]'s picture, upright (camera photos carry their turn in EXIF), at most [maxSide] px a
     * side. Null when it isn't a picture.
     */
    suspend fun decodeUpright(uri: Uri, maxSide: Int = 2400): Bitmap? = withContext(Dispatchers.IO) {
        val tmp = File(app.cacheDir, "pic_${System.currentTimeMillis()}")
        try {
            app.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Cannot open image" }
                tmp.outputStream().use { input.copyTo(it) }
            }
            val bmp = com.badnotes.ink.render.PaperImages.decode(tmp, maxSide) ?: return@withContext null
            val turn = when (android.media.ExifInterface(tmp.path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (turn == 0f) bmp
            else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { setRotate(turn) }, true).also { if (it !== bmp) bmp.recycle() }
        } finally {
            tmp.delete()
        }
    }

    /**
     * A new notebook starting with the picture at [uri] (BadNotes Import image / Take photo / Scan
     * documents): one page of the picture's shape, the picture as its paper. [crop] is the part to
     * keep, as fractions of the upright picture (null = all of it).
     */
    suspend fun createFromImage(uri: Uri, title: String, crop: android.graphics.RectF? = null): String = withContext(Dispatchers.IO) {
        val full = decodeUpright(uri) ?: error("Not a picture")
        val bmp = if (crop == null) full else {
            val l = (crop.left * full.width).toInt().coerceIn(0, full.width - 1)
            val t = (crop.top * full.height).toInt().coerceIn(0, full.height - 1)
            val w = (crop.width() * full.width).toInt().coerceIn(1, full.width - l)
            val h = (crop.height() * full.height).toInt().coerceIn(1, full.height - t)
            Bitmap.createBitmap(full, l, t, w, h).also { if (it !== full) full.recycle() }
        }
        val id = UUID.randomUUID().toString()
        val dir = dirOf(id).apply { mkdirs() }
        val pic = File(dir, "paper_photo_${System.currentTimeMillis()}.jpg")
        pic.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        val h = A4_W * bmp.height / bmp.width
        bmp.recycle()
        val paper = com.badnotes.ink.model.Paper(com.badnotes.ink.model.PaperPattern.PLAIN, image = pic.path)
        val pages = JSONArray().put(JSONObject().put("w", A4_W).put("h", h).put("pdf", -1).put("paper", paper.toJson()))
        writeMeta(dir, JSONObject().put("title", title).put("pdf", "").put("pages", pages).put("objects", JSONArray()))
        id
    }

    /** A picture saved for a page of a note: its path and pixel size. */
    data class PagePicture(val path: String, val width: Int, val height: Int)

    /**
     * Add Page from a picture, a photo, a scan or an imported file: the picture at [uri] (upright),
     * or every page of a PDF (up to [max]) drawn at 1600 px, each saved as a JPEG in note folder
     * [dir] to be a page's paper.
     */
    suspend fun pagePictures(dir: File, uri: Uri, max: Int = 60): List<PagePicture> = withContext(Dispatchers.IO) {
        val head = app.contentResolver.openInputStream(uri)?.use { i -> ByteArray(4).also { b -> i.read(b) } } ?: ByteArray(0)
        val stamp = System.currentTimeMillis()
        fun save(bmp: Bitmap, k: Int): PagePicture {
            val f = File(dir, "paper_page_${stamp}_$k.jpg")
            f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            return PagePicture(f.path, bmp.width, bmp.height).also { bmp.recycle() }
        }
        if (String(head, Charsets.US_ASCII) != "%PDF") {
            return@withContext listOf(save(decodeUpright(uri) ?: error("Not a picture"), 0))
        }
        val tmp = File(app.cacheDir, "add_${stamp}.pdf")
        app.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open PDF" }
            tmp.outputStream().use { input.copyTo(it) }
        }
        try {
            PdfEngine.open(app, tmp).use { pdf ->
                List(minOf(pdf.pageCount, max)) { i ->
                    val (pw, ph) = pdf.pageSize(i)
                    val scale = 1600f / maxOf(pw, ph)
                    val bmp = Bitmap.createBitmap((pw * scale).toInt().coerceAtLeast(1), (ph * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(0xFFFFFFFF.toInt())
                    pdf.render(i, bmp, Matrix().apply { setScale(scale, scale) })
                    save(bmp, i)
                }
            }
        } finally {
            tmp.delete()
        }
    }

    /** Puts [kit] on new whiteboard [id] as a picture in the middle of the board (BadNotes `layoutSvg`). */
    suspend fun addBoardKit(id: String, kit: BoardKit) = withContext(Dispatchers.IO) {
        val dir = dirOf(id)
        val name = "img_${System.currentTimeMillis()}"
        val bmp = kit.bitmap(2f)
        File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        placeInMiddle(dir, name, kit.w.toFloat(), kit.h.toFloat())
    }

    /** Copies a picked picture onto new whiteboard [id], in the middle of the board (BadNotes `imagePath`). */
    suspend fun addBoardImage(id: String, uri: Uri) = withContext(Dispatchers.IO) {
        val dir = dirOf(id)
        val name = "img_${System.currentTimeMillis()}"
        val f = File(dir, name)
        app.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open image" }
            f.outputStream().use { input.copyTo(it) }
        }
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) { f.delete(); error("Not a picture") }
        placeInMiddle(dir, name, o.outWidth.toFloat(), o.outHeight.toFloat())
    }

    /** Adds picture [file] (w×h) to page 0's objects, fitted in 640×560 units round the page's middle (the opening view). */
    private fun placeInMiddle(dir: File, file: String, w: Float, h: Float) {
        val meta = JSONObject(File(dir, META).readText())
        val page = meta.getJSONArray("pages").getJSONObject(0)
        val cx = page.getDouble("w").toFloat() / 2
        val cy = page.getDouble("h").toFloat() / 2
        val k = minOf(640f / w, 560f / h)
        val hw = w * k / 2
        val hh = h * k / 2
        val objs = meta.optJSONArray("objects") ?: JSONArray()
        objs.put(writeObject(ImageItem(objs.length() + 1L, file, Bounds(cx - hw, cy - hh, cx + hw, cy + hh))).put("page", 0))
        writeMeta(dir, meta.put("objects", objs))
    }

    /** Copies the PDF into the note folder and reads page sizes with PDFium. */
    suspend fun importPdf(uri: Uri, title: String): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val dir = dirOf(id).apply { mkdirs() }
        val pdfFile = File(dir, PDF)
        app.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open PDF" }
            pdfFile.outputStream().use { input.copyTo(it) }
        }
        val pages = JSONArray()
        try {
            PdfEngine.open(app, pdfFile).use { pdf ->
                for (i in 0 until pdf.pageCount) {
                    val (w, h) = pdf.pageSize(i)
                    pages.put(JSONObject().put("w", w.toDouble()).put("h", h.toDouble()).put("pdf", i))
                }
            }
        } catch (t: Throwable) {
            dir.deleteRecursively()
            throw t
        }
        writeMeta(dir, JSONObject().put("title", title).put("pdf", PDF).put("pages", pages).put("objects", JSONArray()))
        id
    }

    /** Imports a BadNotes Ink note file (see export.NoteExporter.noteFile) as a new note. */
    suspend fun importNoteFile(uri: Uri): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val dir = dirOf(id).apply { mkdirs() }
        val root = dir.canonicalPath + File.separator
        try {
            app.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Cannot open the file" }
                java.util.zip.ZipInputStream(input).use { zip ->
                    var e = zip.nextEntry
                    while (e != null) {
                        val f = File(dir, e.name).canonicalFile
                        require(f.path.startsWith(root)) { "Not a BadNotes Ink note" } // no writing outside the note
                        if (e.isDirectory) f.mkdirs() else {
                            f.parentFile?.mkdirs()
                            f.outputStream().use { zip.copyTo(it) }
                        }
                        e = zip.nextEntry
                    }
                }
            }
            require(File(dir, META).exists()) { "Not a BadNotes Ink note" }
        } catch (t: Throwable) {
            dir.deleteRecursively()
            throw t
        }
        id
    }

    /** A PDF becomes a new note; a BadNotes Ink note file is imported as one. */
    suspend fun importAny(uri: Uri, title: String): String {
        val head = withContext(Dispatchers.IO) {
            app.contentResolver.openInputStream(uri)?.use { i -> ByteArray(4).also { b -> i.read(b) } } ?: ByteArray(0)
        }
        return if (head.size >= 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) importNoteFile(uri)
        else importPdf(uri, title)
    }

    /** Loads the whole note. Rebuilding stroke meshes is native work, kept off the UI thread. */
    suspend fun load(id: String): NoteDocument = withContext(Dispatchers.Default) {
        val dir = dirOf(id)
        val meta = JSONObject(File(dir, META).readText())
        val pj = meta.getJSONArray("pages")
        fun pageOf(o: JSONObject, i: Int) = Page(
            i, o.getDouble("w").toFloat(), o.getDouble("h").toFloat(), o.optInt("pdf", -1),
            com.badnotes.ink.model.Paper.fromJson(o.optJSONObject("paper"), dir),
            uid = o.optInt("uid", i),
            pdfRotation = o.optInt("rot", 0),
        ).also { it.favorite = o.optBoolean("fav") }
        val live = List(pj.length()) { i -> pageOf(pj.getJSONObject(i), i) }
        // The note's page trash: after the pages, in the ink file and in "objects" too.
        val tj = meta.optJSONArray("trash") ?: JSONArray()
        val trash = List(tj.length()) { i ->
            val o = tj.getJSONObject(i)
            // A uid is always saved for trashed pages (pages could only be trashed since uids).
            TrashedPage(pageOf(o, live.size + i), o.optInt("from", live.size), o.optLong("time"))
        }
        // Every page in file order: the note's, then the trash's.
        val pages = live + trash.map { it.page }
        val pdfName = meta.optString("pdf")
        val doc = NoteDocument(id, meta.getString("title"), dir, live, if (pdfName.isNotEmpty()) File(dir, pdfName) else null, trash)
        // How this note is laid out (absent: the app's default scrolling, one page across).
        doc.horizontalScroll = when (meta.optString("scroll")) { "h" -> true; "v" -> false; else -> null }
        doc.twoPages = meta.optBoolean("two")
        doc.coverAlone = meta.optBoolean("cover")

        var maxId = 0L
        val times = readTimes(File(dir, TIMES))
        val inkFile = File(dir, INK)
        if (inkFile.exists()) {
            DataInputStream(inkFile.inputStream().buffered()).use { input ->
                val version = when (input.readInt()) {
                    MAGIC_V1 -> 1
                    MAGIC_V2 -> 2
                    MAGIC_V3 -> 3
                    MAGIC -> 4
                    else -> error("Not a BadNotes ink file")
                }
                val pageCount = input.readInt()
                for (p in 0 until pageCount) {
                    val n = input.readInt()
                    val items = ArrayList<InkItem>(n)
                    repeat(n) {
                        val itemId = input.readLong()
                        val z = input.readLong()
                        val tool = Tool.entries[input.readInt()]
                        val color = input.readInt()
                        val size = input.readFloat()
                        val flags = if (version >= 2) input.readInt() else 3
                        val taperStart = flags and 1 != 0
                        val taperEnd = flags and 2 != 0
                        val masks = if (version >= 3) List(input.readInt()) {
                            val r = input.readFloat()
                            EraseMask(r, FloatArray(input.readInt()) { input.readFloat() })
                        } else emptyList()
                        // Strokes from before pen settings keep the original pens (and pencil).
                        val pen = if (version >= 4) PenSettings.fromFloats(FloatArray(input.readInt()) { input.readFloat() })
                        else PenSettings.LEGACY
                        val bytes = ByteArray(input.readInt()).also { input.readFully(it) }
                        val batch = StrokeInputBatch.decode(ByteArrayInputStream(bytes))
                        items += InkItem(
                            itemId, z, tool, color, size,
                            Stroke(Brushes.create(tool, color, size, taperStart, taperEnd, pen), batch),
                            taperStart, taperEnd, masks, pen = pen, time = times[itemId] ?: 0L,
                        )
                        maxId = maxOf(maxId, itemId, z)
                    }
                    pages.getOrNull(p)?.update(emptyList(), items)
                }
            }
        }
        // "objects" (with z) since page objects; older notes have "images" (z 0 = under all ink).
        val objs = meta.optJSONArray("objects") ?: meta.optJSONArray("images") ?: JSONArray()
        val byPage = HashMap<Int, ArrayList<PageObject>>()
        for (i in 0 until objs.length()) {
            val o = objs.getJSONObject(i)
            val obj = readObject(o) ?: continue
            maxId = maxOf(maxId, obj.id, obj.z)
            byPage.getOrPut(o.getInt("page")) { ArrayList() } += obj
        }
        for ((p, list) in byPage) pages.getOrNull(p)?.updateObjects(emptyList(), list)
        NoteDocument.ensureIdsAbove(maxId)
        doc
    }

    /** Writes ink + meta atomically (temp file then rename), then refreshes the thumbnail. */
    suspend fun save(doc: NoteDocument, pdf: PdfEngine?) = withContext(Dispatchers.IO) {
        // under the note's lock: cloud sync never reads ink and meta from two different saves
        NoteFileLock.write(doc.id) { saveLocked(doc, pdf) }
        changed(doc.id)
    }

    private fun saveLocked(doc: NoteDocument, pdf: PdfEngine?) {
        val tmp = File(doc.dir, "$INK.tmp")
        // One consistent snapshot: the note's pages, then the trash's (same order as "pages" +
        // "trash" in meta and as the "page" of each object).
        val (livePages, trashed) = synchronized(doc) { doc.pages to doc.trash }
        val all = livePages + trashed.map { it.page }
        DataOutputStream(tmp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(all.size)
            val buf = ByteArrayOutputStream()
            for (page in all) {
                val items = page.inks
                out.writeInt(items.size)
                for (it in items) {
                    out.writeLong(it.id)
                    out.writeLong(it.z)
                    out.writeInt(it.tool.ordinal)
                    out.writeInt(it.color)
                    out.writeFloat(it.size)
                    out.writeInt((if (it.taperStart) 1 else 0) or (if (it.taperEnd) 2 else 0))
                    out.writeInt(it.eraseMask.size)
                    for (m in it.eraseMask) {
                        out.writeFloat(m.radius)
                        out.writeInt(m.points.size)
                        for (v in m.points) out.writeFloat(v)
                    }
                    val pen = it.pen.toFloats()
                    out.writeInt(pen.size)
                    for (v in pen) out.writeFloat(v)
                    buf.reset()
                    it.stroke.inputs.encode(buf)
                    out.writeInt(buf.size())
                    buf.writeTo(out)
                }
            }
        }
        tmp.renameTo(File(doc.dir, INK))
        writeTimes(doc)

        val meta = JSONObject(File(doc.dir, META).readText())
        fun pageJson(page: Page) = JSONObject()
            .put("w", page.width.toDouble()).put("h", page.height.toDouble()).put("pdf", page.pdfPageIndex)
            .put("uid", page.uid)
            .also {
                if (page.pdfRotation != 0) it.put("rot", page.pdfRotation)
                // Each page's paper (template); older versions ignore it.
                if (page.paper != com.badnotes.ink.model.Paper.CLASSIC) it.put("paper", page.paper.toJson())
                if (page.favorite) it.put("fav", true)
            }
        meta.put("pages", JSONArray().apply { for (page in livePages) put(pageJson(page)) })
        when (doc.horizontalScroll) { true -> meta.put("scroll", "h"); false -> meta.put("scroll", "v"); null -> meta.remove("scroll") }
        if (doc.twoPages) meta.put("two", true) else meta.remove("two")
        if (doc.coverAlone) meta.put("cover", true) else meta.remove("cover")
        if (trashed.isEmpty()) meta.remove("trash")
        else meta.put("trash", JSONArray().apply {
            for (t in trashed) put(pageJson(t.page).put("from", t.from).put("time", t.time))
        })
        val objs = JSONArray()
        for ((i, page) in all.withIndex()) for (obj in page.objects) objs.put(writeObject(obj).put("page", i))
        meta.remove("images")
        writeMeta(doc.dir, meta.put("objects", objs))
        writeThumbnail(doc, pdf)
    }

    private fun readTimes(file: File): Map<Long, Long> {
        if (!file.exists()) return emptyMap()
        return runCatching {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != TIMES_MAGIC) return emptyMap()
                val n = input.readInt()
                val out = HashMap<Long, Long>(n * 2)
                repeat(n) { out[input.readLong()] = input.readLong() }
                out
            }
        }.getOrDefault(emptyMap())
    }

    private fun writeTimes(doc: NoteDocument) {
        val all = doc.pages.flatMap { p -> p.inks.filter { it.time != 0L } }
        val file = File(doc.dir, TIMES)
        if (all.isEmpty()) {
            file.delete()
            return
        }
        val tmp = File(doc.dir, "$TIMES.tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { out ->
            out.writeInt(TIMES_MAGIC)
            out.writeInt(all.size)
            for (it in all) {
                out.writeLong(it.id)
                out.writeLong(it.time)
            }
        }
        tmp.renameTo(file)
    }

    private fun writeThumbnail(doc: NoteDocument, pdf: PdfEngine?) {
        val page = doc.pages.firstOrNull() ?: return
        if (page.isBoard) { writeBoardThumbnail(doc, page); return }
        writePicture(page, pdf, 360, File(doc.dir, THUMB))
    }

    /** [page] (PDF, paper, everything on it) [w] px wide, as a JPEG at [out]. */
    private fun writePicture(page: com.badnotes.ink.model.Page, pdf: PdfEngine?, w: Int, out: File) {
        val scale = w / page.width
        val h = (page.height * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply { setScale(scale, scale) }
        var paper = false
        if (page.pdfPageIndex >= 0 && pdf != null) {
            pdf.render(page, bmp, m)
            paper = true
        }
        PageRenderer.draw(Canvas(bmp), page, m, page.pageBounds, paper, ignorePlayback = true)
        out.parentFile?.mkdirs()
        val tmp = File(out.path + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        tmp.renameTo(out)
        bmp.recycle()
    }

    private val picturesLock = kotlinx.coroutines.sync.Mutex()

    /** Where page [index] of note [id]'s small picture is kept (see [pagePicture]). */
    private fun pictureFile(id: String, index: Int) = File(dirOf(id), "$PICTURES/$index.jpg")

    /**
     * A small picture of page [index] of [n] (Home's page tiles), drawn when missing or older
     * than the note: the note is loaded once and [also] (its other bookmarked pages) drawn with it.
     */
    suspend fun pagePicture(n: NoteInfo, index: Int, also: Collection<Int> = n.bookmarks): File? = withContext(Dispatchers.IO) {
        fun fresh(i: Int) = pictureFile(n.id, i).takeIf { it.exists() && it.lastModified() >= n.updated }
        fresh(index)?.let { return@withContext it }
        picturesLock.withLock {
            fresh(index)?.let { return@withLock it }
            val doc = runCatching { load(n.id) }.getOrNull() ?: return@withLock null
            val pdf = doc.pdfFile?.takeIf { it.exists() }?.let { f -> runCatching { PdfEngine.open(app, f) }.getOrNull() }
            try {
                for (i in (also + index).toSet()) {
                    val page = doc.pages.getOrNull(i)?.takeIf { !it.isBoard } ?: continue
                    if (fresh(i) == null) runCatching { writePicture(page, pdf, 300, pictureFile(n.id, i)) }
                }
            } finally { pdf?.close() }
            fresh(index)
        }
    }

    /** A whiteboard's picture: what's on it (with a margin) in a 4:3 frame, or its middle when empty. */
    private fun writeBoardThumbnail(doc: NoteDocument, page: com.badnotes.ink.model.Page) {
        var l = Float.MAX_VALUE; var t = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var b = -Float.MAX_VALUE
        fun add(x: com.badnotes.ink.model.Bounds) { if (x.isEmpty) return; l = minOf(l, x.left); t = minOf(t, x.top); r = maxOf(r, x.right); b = maxOf(b, x.bottom) }
        for (i in page.inks) add(i.bounds)
        for (o in page.objects) add(o.bounds)
        if (l > r) { val c = page.width / 2f; l = c - 400f; r = c + 400f; t = c - 300f; b = c + 300f }
        // a margin, then grown to 4:3 around its middle
        var w = (r - l) * 1.1f + 60f
        var h = (b - t) * 1.1f + 60f
        if (w / h > 4f / 3f) h = w * 3f / 4f else w = h * 4f / 3f
        val cx = (l + r) / 2f; val cy = (t + b) / 2f
        val bw = 480; val bh = 360
        val scale = bw / w
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val m = Matrix().apply { setScale(scale, scale); postTranslate(-(cx - w / 2f) * scale, -(cy - h / 2f) * scale) }
        val area = com.badnotes.ink.model.Bounds(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
        PageRenderer.draw(Canvas(bmp), page, m, area, false, ignorePlayback = true)
        val tmp = File(doc.dir, "$THUMB.tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        tmp.renameTo(File(doc.dir, THUMB))
        bmp.recycle()
    }

    internal fun readObject(o: JSONObject): PageObject? {
        val id = o.getLong("id")
        val z = o.optLong("z", 0L)
        val locked = o.optBoolean("locked", false)
        // l/t/r/b: the object's upright box; "rot": its turn in degrees (absent = 0).
        val b = Bounds(o.getDouble("l").toFloat(), o.getDouble("t").toFloat(), o.getDouble("r").toFloat(), o.getDouble("b").toFloat())
        val rot = o.optDouble("rot", 0.0).toFloat()
        return when (o.optString("type", "image")) {
            "image" -> ImageItem(
                id, o.getString("file"), b, z, locked, sticker = o.optBoolean("sticker", false), rotation = rot,
                crop = o.optJSONArray("crop")?.let { c -> Bounds(c.getDouble(0).toFloat(), c.getDouble(1).toFloat(), c.getDouble(2).toFloat(), c.getDouble(3).toFloat()) }
                    ?: ImageItem.FULL,
                clip = o.optJSONArray("clip")?.let { c -> FloatArray(c.length()) { c.getDouble(it).toFloat() } },
            )
            "sticker" -> com.badnotes.ink.model.StickerItem(id, o.getString("name"), b, z, locked, rot)
            "sticky" -> com.badnotes.ink.model.StickyItem(
                id, o.getInt("color"), o.optString("text"), b, z, locked, rot,
                o.optDouble("ts", com.badnotes.ink.model.StickyItem.TEXT_SIZE.toDouble()).toFloat(),
                o.optInt("style", -1),
                if (o.has("fw")) o.getDouble("fw").toFloat() to o.getDouble("fh").toFloat() else null,
            )
            "text" -> TextItem.of(
                id, o.getString("text"), o.getDouble("size").toFloat(), o.getInt("color"), b.left, b.top,
                o.optDouble("w", b.width.toDouble()).toFloat(), z, locked, rot,
                com.badnotes.ink.model.TextFormat.fromJson(o.optJSONObject("fmt")),
            )
            "shape" -> {
                val st = o.getJSONObject("style")
                val pts = o.getJSONArray("pts")
                com.badnotes.ink.model.ShapeItem(
                    id, b, FloatArray(pts.length()) { pts.getDouble(it).toFloat() }, o.optBoolean("closed", true),
                    com.badnotes.ink.model.ShapeStyle(
                        color = st.getInt("c"), width = st.getDouble("w").toFloat(), fill = st.optInt("f", 0),
                        line = enumOr(st.optString("l"), com.badnotes.ink.model.LineStyle.SOLID),
                        rounded = st.optBoolean("r", true),
                        arrowStart = enumOr(st.optString("as"), com.badnotes.ink.model.ArrowHead.NONE),
                        arrowEnd = enumOr(st.optString("ae"), com.badnotes.ink.model.ArrowHead.NONE),
                    ),
                    z, locked, rot,
                    o.optString("kind").takeIf { it.isNotEmpty() }?.let { k -> com.badnotes.ink.model.ShapeKind.entries.firstOrNull { it.name == k } },
                    o.optJSONArray("erase")?.let { arr ->
                        List(arr.length()) { i ->
                            val e = arr.getJSONObject(i)
                            val ep = e.getJSONArray("p")
                            com.badnotes.ink.model.ShapeErase(
                                e.getDouble("r").toFloat(), FloatArray(ep.length()) { ep.getDouble(it).toFloat() },
                                e.getDouble("w").toFloat(), e.getDouble("h").toFloat(),
                            )
                        }
                    } ?: emptyList(),
                )
            }
            else -> null // written by a newer version
        }
    }

    internal fun writeObject(obj: PageObject): JSONObject {
        val o = JSONObject().put("id", obj.id).put("z", obj.z).put("locked", obj.locked)
            .put("l", obj.box.left.toDouble()).put("t", obj.box.top.toDouble())
            .put("r", obj.box.right.toDouble()).put("b", obj.box.bottom.toDouble())
        if (obj.rotation != 0f) o.put("rot", obj.rotation.toDouble())
        when (obj) {
            is ImageItem -> {
                o.put("type", "image").put("file", obj.fileName).put("sticker", obj.sticker)
                if (obj.crop != ImageItem.FULL) {
                    o.put("crop", JSONArray().put(obj.crop.left.toDouble()).put(obj.crop.top.toDouble()).put(obj.crop.right.toDouble()).put(obj.crop.bottom.toDouble()))
                }
                obj.clip?.let { c -> o.put("clip", JSONArray().apply { for (v in c) put(v.toDouble()) }) }
            }
            is com.badnotes.ink.model.StickerItem -> o.put("type", "sticker").put("name", obj.name)
            is com.badnotes.ink.model.ShapeItem -> {
                val st = obj.style
                o.put("type", "shape").put("closed", obj.closed)
                    .put("pts", JSONArray().apply { for (v in obj.points) put(v.toDouble()) })
                    .put(
                        "style",
                        JSONObject().put("c", st.color).put("w", st.width.toDouble()).put("f", st.fill).put("l", st.line.name)
                            .put("r", st.rounded).put("as", st.arrowStart.name).put("ae", st.arrowEnd.name),
                    )
                obj.kind?.let { o.put("kind", it.name) }
                if (obj.erase.isNotEmpty()) {
                    o.put("erase", JSONArray().apply {
                        for (e in obj.erase) put(
                            JSONObject().put("r", e.radius.toDouble()).put("w", e.refW.toDouble()).put("h", e.refH.toDouble())
                                .put("p", JSONArray().apply { for (v in e.points) put(v.toDouble()) }),
                        )
                    })
                }
            }
            is com.badnotes.ink.model.StickyItem -> o.put("type", "sticky").put("color", obj.color).put("text", obj.text).put("ts", obj.textSize.toDouble()).put("style", obj.style).apply {
                obj.fullSize?.let { (w, h) -> put("fw", w.toDouble()).put("fh", h.toDouble()) }
            }
            is TextItem -> o.put("type", "text").put("text", obj.text).put("size", obj.size.toDouble()).put("color", obj.color).put("w", obj.wrapWidth.toDouble()).also { if (obj.format != com.badnotes.ink.model.TextFormat()) it.put("fmt", obj.format.toJson()) }
        }
        return o
    }

    // ---- "My templates": pictures (an image, a PDF page, a saved page) used as paper ----

    private val templateDir = File(app.filesDir, "templates").apply { mkdirs() }

    /** The user's picture templates, newest first. */
    suspend fun myTemplates(): List<File> = withContext(Dispatchers.IO) {
        templateDir.listFiles().orEmpty().filter { it.isFile && (it.name.endsWith(".png") || it.name.endsWith(".jpg")) }
            .sortedByDescending { it.lastModified() }
    }

    /** Adds a picked image as a template (stored as JPEG, at most 2400 px a side). */
    suspend fun addTemplateImage(uri: Uri, name: String): File = withContext(Dispatchers.IO) {
        val tmp = File(templateDir, "tmp_${System.currentTimeMillis()}")
        app.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open image" }
            tmp.outputStream().use { input.copyTo(it) }
        }
        try {
            val bmp = requireNotNull(com.badnotes.ink.render.PaperImages.decode(tmp)) { "Not an image" }
            saveTemplate(bmp, name).also { bmp.recycle() }
        } finally {
            tmp.delete()
        }
    }

    /** Adds every page of a picked PDF (up to [max]) as templates. */
    suspend fun addTemplatePdf(uri: Uri, name: String, max: Int = 20): List<File> = withContext(Dispatchers.IO) {
        val tmp = File(templateDir, "tmp_${System.currentTimeMillis()}.pdf")
        app.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open PDF" }
            tmp.outputStream().use { input.copyTo(it) }
        }
        try {
            PdfEngine.open(app, tmp).use { pdf ->
                val n = minOf(pdf.pageCount, max)
                List(n) { i ->
                    val (pw, ph) = pdf.pageSize(i)
                    val scale = 1600f / maxOf(pw, ph)
                    val bmp = Bitmap.createBitmap((pw * scale).toInt().coerceAtLeast(1), (ph * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(0xFFFFFFFF.toInt())
                    pdf.render(i, bmp, Matrix().apply { setScale(scale, scale) })
                    saveTemplate(bmp, if (n > 1) "$name ${i + 1}" else name).also { bmp.recycle() }
                }
            }
        } finally {
            tmp.delete()
        }
    }

    /** Stores [bmp] as a template named [name]. */
    fun saveTemplate(bmp: Bitmap, name: String): File {
        val safe = name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "Template" }.take(40)
        val file = File(templateDir, "${safe}__${System.currentTimeMillis()}.jpg")
        val tmp = File(templateDir, "${file.name}.tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        tmp.renameTo(file)
        return file
    }

    suspend fun renameTemplate(file: File, name: String): File = withContext(Dispatchers.IO) {
        if (file.parentFile != templateDir) return@withContext file
        val safe = name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "Template" }.take(40)
        val to = File(templateDir, "${safe}__${file.name.substringAfterLast("__")}")
        if (file.renameTo(to)) to else file
    }

    suspend fun removeTemplate(file: File) = withContext(Dispatchers.IO) {
        if (file.parentFile == templateDir) file.delete()
    }

    /** Copies a library template into note folder [dir] (once per picture); the note's path. */
    fun copyTemplateInto(dir: File, src: File): String {
        if (src.parentFile == dir) return src.path
        val to = File(dir, "paper_${src.name}")
        if (!to.exists()) src.copyTo(to)
        return to.path
    }

    // ---- "My stickers": the user's own pictures, shared by all notes ----

    private val stickerDir = File(app.filesDir, "stickers").apply { mkdirs() }

    suspend fun myStickers(): List<File> = withContext(Dispatchers.IO) {
        stickerDir.listFiles().orEmpty().filter { it.isFile }.sortedByDescending { it.lastModified() }
    }

    /** Copies a picked picture (PNG/WebP keep their transparency) into the sticker library. */
    suspend fun addSticker(uri: Uri): File = withContext(Dispatchers.IO) {
        val file = File(stickerDir, "st_${System.currentTimeMillis()}")
        app.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open image" }
            file.outputStream().use { input.copyTo(it) }
        }
        file
    }

    suspend fun removeSticker(file: File) = withContext(Dispatchers.IO) {
        if (file.parentFile == stickerDir) file.delete()
    }

    /** Copies a library sticker into the note folder (the note keeps working if it is removed from the library). */
    suspend fun stickerIntoNote(doc: NoteDocument, file: File): String = withContext(Dispatchers.IO) {
        val name = "sticker_${System.currentTimeMillis()}"
        file.copyTo(File(doc.dir, name))
        name
    }

    /** Copies a picked image into the note folder, returns the stored file name. */
    suspend fun importImage(doc: NoteDocument, uri: Uri): String = withContext(Dispatchers.IO) {
        val name = "img_${System.currentTimeMillis()}"
        app.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open image" }
            File(doc.dir, name).outputStream().use { input.copyTo(it) }
        }
        name
    }

    suspend fun rename(id: String, title: String) = withContext(Dispatchers.IO) {
        NoteFileLock.write(id) {
            val dir = dirOf(id)
            writeMeta(dir, JSONObject(File(dir, META).readText()).put("title", title))
        }
        changed(id)
    }

    /** The size of note [id]'s first page (page units), or null when it can't be read. */
    fun firstPageSize(id: String): Pair<Float, Float>? = runCatching {
        val p = JSONObject(File(dirOf(id), META).readText()).getJSONArray("pages").getJSONObject(0)
        p.getDouble("w").toFloat() to p.getDouble("h").toFloat()
    }.getOrNull()

    /**
     * Sets the note's cover ("" = its first page) and whether its name is on it, keeping when it
     * was edited. With a [picture] of the cover, the notebook gets (or keeps, redrawn) a cover page
     * as its first page, as GoodNotes does; without one, a cover page it had goes (or, if written
     * on, turns into a plain page). Whiteboards get no cover page.
     */
    suspend fun setCover(id: String, cover: String, showName: Boolean = false, picture: Bitmap? = null) = withContext(Dispatchers.IO) {
        NoteFileLock.write(id) { setCoverLocked(id, cover, showName, picture) }
        changed(id)
    }

    private fun setCoverLocked(id: String, cover: String, showName: Boolean, picture: Bitmap?) {
        val dir = dirOf(id)
        val meta = JSONObject(File(dir, META).readText())
        val keep = meta.optLong("updated")
        meta.put("coverDesign", cover)
        meta.put("coverName", showName)
        if (meta.opt("cover") is String) meta.remove("cover")
        val pages = meta.getJSONArray("pages")
        val board = pages.length() == 1 && pages.getJSONObject(0).optDouble("w") >= com.badnotes.ink.model.BOARD_SIDE
        if (!board) setCoverPage(dir, meta, picture)
        val tmp = File(dir, "$META.tmp")
        tmp.writeText(meta.put("updated", keep).toString())
        tmp.renameTo(File(dir, META))
    }

    /** Adds, redraws or takes away [meta]'s cover page (see [setCover]); the ink file follows. */
    private fun setCoverPage(dir: File, meta: JSONObject, picture: Bitmap?) {
        val pages = meta.getJSONArray("pages")
        val trash = meta.optJSONArray("trash") ?: JSONArray()
        val first = pages.optJSONObject(0)
        val oldImage = first?.optJSONObject("paper")?.optString("img").orEmpty()
        val hasCoverPage = oldImage.startsWith(COVER_PAGE)
        fun dropOldImage() { if (hasCoverPage) File(dir, oldImage).delete() }
        if (picture != null) {
            val file = File(dir, "$COVER_PAGE${System.currentTimeMillis()}.jpg")
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            val paper = com.badnotes.ink.model.Paper(com.badnotes.ink.model.PaperPattern.PLAIN, image = file.path).toJson()
            if (hasCoverPage) {
                dropOldImage()
                first!!.put("paper", paper)
                return
            }
            // every page keeps its id (recordings point at it) when the others move up one
            for (i in 0 until pages.length()) pages.getJSONObject(i).let { it.put("uid", it.optInt("uid", i)) }
            var uid = -1
            for (i in 0 until pages.length()) uid = maxOf(uid, pages.getJSONObject(i).getInt("uid"))
            for (i in 0 until trash.length()) uid = maxOf(uid, trash.getJSONObject(i).optInt("uid", -1))
            val page = JSONObject().put("w", first?.optDouble("w", A4_W) ?: A4_W).put("h", first?.optDouble("h", A4_H) ?: A4_H)
                .put("pdf", -1).put("uid", uid + 1).put("paper", paper)
            meta.put("pages", JSONArray().put(page).also { for (i in 0 until pages.length()) it.put(pages.get(i)) })
            shiftPages(dir, meta, +1)
            return
        }
        if (!hasCoverPage) return
        dropOldImage()
        val objs = meta.optJSONArray("objects") ?: JSONArray()
        val written = (0 until objs.length()).any { objs.getJSONObject(it).optInt("page") == 0 } || !inkPageEmpty(dir)
        if (written || pages.length() < 2) {
            // what's on it stays, on plain paper
            first!!.put("paper", com.badnotes.ink.model.Paper(com.badnotes.ink.model.PaperPattern.PLAIN).toJson())
            return
        }
        meta.put("pages", JSONArray().also { for (i in 1 until pages.length()) it.put(pages.get(i)) })
        shiftPages(dir, meta, -1)
    }

    /** After a page went in (+1) or out (-1) at the front: objects, trash places and the ink file follow. */
    private fun shiftPages(dir: File, meta: JSONObject, by: Int) {
        meta.optJSONArray("objects")?.let { o -> for (i in 0 until o.length()) o.getJSONObject(i).let { it.put("page", it.getInt("page") + by) } }
        meta.optJSONArray("trash")?.let { t -> for (i in 0 until t.length()) t.getJSONObject(i).let { it.put("from", (it.optInt("from") + by).coerceAtLeast(0)) } }
        File(dir, PICTURES).deleteRecursively() // page pictures are kept by index
        val ink = File(dir, INK)
        if (!ink.exists()) return
        val bytes = ink.readBytes()
        if (bytes.size < 8) return
        val head = java.nio.ByteBuffer.wrap(bytes)
        val magic = head.getInt(0)
        val count = head.getInt(4)
        val out = ByteArrayOutputStream(bytes.size + 4)
        DataOutputStream(out).use { o ->
            o.writeInt(magic)
            o.writeInt(count + by)
            if (by > 0) { o.writeInt(0); o.write(bytes, 8, bytes.size - 8) }
            else o.write(bytes, 12, bytes.size - 12) // the first page's stroke count (0: checked before)
        }
        val tmp = File(dir, "$INK.tmp")
        tmp.writeBytes(out.toByteArray())
        tmp.renameTo(ink)
    }

    /** Whether the first page has no strokes in the ink file (no file: none). */
    private fun inkPageEmpty(dir: File): Boolean {
        val ink = File(dir, INK)
        if (!ink.exists()) return true
        return runCatching {
            DataInputStream(ink.inputStream().buffered()).use { i -> i.readInt(); i.readInt() <= 0 || i.readInt() == 0 }
        }.getOrDefault(false)
    }

    /** Moves note [id] into [folder] ("" for the desk). */
    suspend fun setFolder(id: String, folder: String) = withContext(Dispatchers.IO) {
        NoteFileLock.write(id) {
            val dir = dirOf(id)
            val meta = JSONObject(File(dir, META).readText())
            val keep = meta.optLong("updated")
            meta.put("folder", folder)
            val tmp = File(dir, "$META.tmp")
            tmp.writeText(meta.put("updated", keep).toString())
            tmp.renameTo(File(dir, META))
        }
        changed(id)
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        dirOf(id).deleteRecursively()
        NoteVersions.forget(app, id)
        NoteTags.update(app) { it.forget(id) }
    }

    private fun writeMeta(dir: File, meta: JSONObject) {
        meta.put("updated", System.currentTimeMillis())
        if (!meta.has("created")) meta.put("created", System.currentTimeMillis())
        val tmp = File(dir, "$META.tmp")
        tmp.writeText(meta.toString())
        tmp.renameTo(File(dir, META))
    }

    companion object {
        const val META = "meta.json"
        const val PICTURES = "pictures"
        /** A cover page's picture in the note folder starts with this (its paper's image). */
        const val COVER_PAGE = "paper_cover_"
        const val INK = "ink.bin"
        const val PDF = "source.pdf"
        const val THUMB = "thumb.jpg"
        const val TIMES = "times.bin"
        private const val TIMES_MAGIC = 0x424E5431 // "BNT1"
        private const val MAGIC_V1 = 0x424E4B31 // "BNK1"
        private const val MAGIC_V2 = 0x424E4B32 // "BNK2": adds taper flags
        private const val MAGIC_V3 = 0x424E4B33 // "BNK3": adds precise-eraser masks
        private const val MAGIC = 0x424E4B34 // "BNK4": adds each stroke's pen settings
        const val A4_W = 595.0
        const val A4_H = 842.0
    }

    /** The enum value named [name], or [default] (missing, or written by a newer version). */
    private inline fun <reified E : Enum<E>> enumOr(name: String, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default
}
