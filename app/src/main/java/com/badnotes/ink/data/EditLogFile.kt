package com.badnotes.ink.data

import androidx.ink.storage.decode
import androidx.ink.storage.encode
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInputBatch
import com.badnotes.ink.engine.Brushes
import com.badnotes.ink.model.EditLog
import com.badnotes.ink.model.EraseMask
import com.badnotes.ink.model.InkItem
import com.badnotes.ink.model.NoteDocument
import com.badnotes.ink.model.PageObject
import com.badnotes.ink.model.PenSettings
import com.badnotes.ink.model.Tool
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.IdentityHashMap

/**
 * A recording's [EditLog] on disk (`rec_N.log` next to its sound).
 *
 * The snapshot is kept as ids only (the note itself holds those strokes and objects). Strokes and
 * objects the events refer to are written once each, in tables the events point into; the
 * eraser's many versions of one stroke share its points (only the erased parts differ), so a
 * long erase stays small.
 */
object EditLogFile {
    private const val MAGIC = 0x424E4C31 // "BNL1"
    /** Adds what showed over the page (LIVE events: their matrix, reveal, and repeats). */
    private const val MAGIC2 = 0x424E4C32 // "BNL2"

    fun write(log: EditLog, file: File, repo: NoteRepository) {
        val events = log.events
        val inks = IdentityHashMap<InkItem, Int>()
        val inkList = ArrayList<InkItem>()
        val strokes = IdentityHashMap<Stroke, Int>()
        val strokeList = ArrayList<Stroke>()
        val objs = IdentityHashMap<PageObject, Int>()
        val objList = ArrayList<PageObject>()
        fun ink(item: InkItem) {
            if (inks.containsKey(item)) return
            if (!strokes.containsKey(item.stroke)) {
                strokes[item.stroke] = strokeList.size
                strokeList += item.stroke
            }
            inks[item] = inkList.size
            inkList += item
        }
        fun obj(o: PageObject) {
            if (objs.containsKey(o)) return
            objs[o] = objList.size
            objList += o
        }
        for (e in events) {
            for (it in e.removed) ink(it)
            for (it in e.added) ink(it)
            for (it in e.objRemoved) obj(it)
            for (it in e.objAdded) obj(it)
        }

        val tmp = File(file.path + ".tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC2)
            out.writeLong(log.startedAt)
            val buf = ByteArrayOutputStream()
            out.writeInt(strokeList.size)
            for (s in strokeList) {
                buf.reset()
                s.inputs.encode(buf)
                out.writeInt(buf.size())
                buf.writeTo(out)
            }
            out.writeInt(inkList.size)
            for (it in inkList) {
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
                out.writeLong(it.time)
                out.writeInt(strokes[it.stroke]!!)
            }
            out.writeInt(objList.size)
            for (o in objList) writeBytes(out, repo.writeObject(o).toString().toByteArray(Charsets.UTF_8))

            out.writeInt(log.snapshot.size)
            for ((index, content) in log.snapshot) {
                out.writeInt(index)
                out.writeInt(content.inks.size)
                for (it in content.inks) out.writeLong(it.id)
                out.writeInt(content.objects.size)
                for (it in content.objects) out.writeLong(it.id)
            }
            out.writeInt(events.size)
            // A dragged selection is logged many times a second with the same content: its lists
            // are written once, later events say "same as the last LIVE event of this page" (-1).
            val lastLive = HashMap<Int, EditLog.Event>()
            for (e in events) {
                out.writeLong(e.t)
                out.writeLong(e.start)
                out.writeInt(e.page)
                out.writeInt(e.kind.ordinal)
                val prev = if (e.kind == EditLog.Kind.LIVE) lastLive.put(e.page, e) else null
                out.writeInt(e.removed.size); for (it in e.removed) out.writeInt(inks[it]!!)
                if (prev != null && prev.added === e.added && e.added.isNotEmpty()) out.writeInt(-1)
                else { out.writeInt(e.added.size); for (it in e.added) out.writeInt(inks[it]!!) }
                out.writeInt(e.objRemoved.size); for (it in e.objRemoved) out.writeInt(objs[it]!!)
                if (prev != null && prev.objAdded === e.objAdded && e.objAdded.isNotEmpty()) out.writeInt(-1)
                else { out.writeInt(e.objAdded.size); for (it in e.objAdded) out.writeInt(objs[it]!!) }
                out.writeInt(if (e.reveal) 1 else 0)
                val m = e.matrix
                out.writeInt(m?.size ?: 0)
                if (m != null) for (v in m) out.writeFloat(v)
            }
        }
        if (!tmp.renameTo(file)) {
            tmp.delete()
            error("Could not save ${file.name}")
        }
    }

    private fun writeBytes(out: DataOutputStream, b: ByteArray) {
        out.writeInt(b.size)
        out.write(b)
    }

    /**
     * Reads a log for [doc]. Snapshot ids are matched to what the note holds now; strokes and
     * objects the note still has unchanged are shared with it (nothing rebuilt), the rest is
     * rebuilt from the file. Something gone from the note since, and not in the events, is left
     * out. Native work (stroke meshes): call off the main thread.
     */
    fun read(file: File, doc: NoteDocument, repo: NoteRepository): EditLog {
        DataInputStream(file.inputStream().buffered()).use { input ->
            val magic = input.readInt()
            require(magic == MAGIC || magic == MAGIC2) { "Not a BadNotes recording log" }
            val v2 = magic == MAGIC2
            val startedAt = input.readLong()
            val strokeBytes = List(input.readInt()) { ByteArray(input.readInt()).also { b -> input.readFully(b) } }
            val decoded = HashMap<Int, StrokeInputBatch>()

            // What the note holds now, by id: shared when it is the same item.
            val noteInks = HashMap<Long, InkItem>()
            val noteObjs = HashMap<Long, PageObject>()
            for (p in doc.pages) {
                for (it in p.inks) noteInks[it.id] = it
                for (it in p.objects) noteObjs[it.id] = it
            }

            val inkList = List(input.readInt()) {
                val id = input.readLong()
                val z = input.readLong()
                val tool = Tool.entries[input.readInt()]
                val color = input.readInt()
                val size = input.readFloat()
                val flags = input.readInt()
                val masks = List(input.readInt()) {
                    val r = input.readFloat()
                    EraseMask(r, FloatArray(input.readInt()) { input.readFloat() })
                }
                val pen = PenSettings.fromFloats(FloatArray(input.readInt()) { input.readFloat() })
                val time = input.readLong()
                val strokeIndex = input.readInt()
                val same = noteInks[id]
                if (same != null && same.z == z && same.eraseMask.size == masks.size && same.time == time) same
                else {
                    val taperStart = flags and 1 != 0
                    val taperEnd = flags and 2 != 0
                    val batch = decoded.getOrPut(strokeIndex) { StrokeInputBatch.decode(ByteArrayInputStream(strokeBytes[strokeIndex])) }
                    InkItem(
                        id, z, tool, color, size, Stroke(Brushes.create(tool, color, size, taperStart, taperEnd, pen), batch),
                        taperStart, taperEnd, masks, pen = pen, time = time,
                    )
                }
            }
            val objList = List(input.readInt()) {
                val json = JSONObject(String(ByteArray(input.readInt()).also { b -> input.readFully(b) }, Charsets.UTF_8))
                val obj = repo.readObject(json)
                val same = noteObjs[json.optLong("id")]
                if (obj != null && same != null && same.javaClass == obj.javaClass && same.bounds == obj.bounds && same.z == obj.z) same else obj
            }

            // Strokes/objects known to the events by id, for snapshot ids the note no longer has.
            val byId = HashMap<Long, InkItem>()
            for (it in inkList) byId.putIfAbsent(it.id, it)
            val objById = HashMap<Long, PageObject>()
            for (it in objList) if (it != null) objById.putIfAbsent(it.id, it)

            val snapshot = HashMap<Int, EditLog.PageContent>()
            repeat(input.readInt()) {
                val index = input.readInt()
                val inks = List(input.readInt()) { input.readLong() }.mapNotNull { noteInks[it] ?: byId[it] }
                val objs = List(input.readInt()) { input.readLong() }.mapNotNull { noteObjs[it] ?: objById[it] }
                snapshot[index] = EditLog.PageContent(inks, objs)
            }
            val log = EditLog(startedAt, snapshot)
            val lastLive = HashMap<Int, EditLog.Event>()
            repeat(input.readInt()) {
                val t = input.readLong()
                val start = input.readLong()
                val page = input.readInt()
                val kind = EditLog.Kind.entries[input.readInt()]
                val prev = lastLive[page]
                val removed = List(input.readInt()) { inkList[input.readInt()] }
                val addedN = input.readInt()
                val added = if (addedN < 0) prev?.added ?: emptyList() else List(addedN) { inkList[input.readInt()] }
                val objRemoved = List(input.readInt()) { objList[input.readInt()] }.filterNotNull()
                val objAddedN = input.readInt()
                val objAdded = if (objAddedN < 0) prev?.objAdded ?: emptyList() else List(objAddedN) { objList[input.readInt()] }.filterNotNull()
                var reveal = false
                var matrix: FloatArray? = null
                if (v2) {
                    reveal = input.readInt() != 0
                    val n = input.readInt()
                    if (n > 0) matrix = FloatArray(n) { input.readFloat() }
                }
                val e = EditLog.Event(t, start, page, kind, removed, added, objRemoved, objAdded, matrix, reveal)
                if (kind == EditLog.Kind.LIVE) lastLive[page] = e
                log.addLoaded(e)
            }
            return log
        }
    }
}
