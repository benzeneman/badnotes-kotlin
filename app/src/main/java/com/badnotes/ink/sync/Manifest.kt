package com.badnotes.ink.sync

import org.json.JSONObject

/**
 * One revision of a unit as stored in the cloud: `notes/<unit>.<rev>.json` in the app's Drive
 * folder. Files point at blobs (`blobs/<unit>_<md5>`) by Drive file id; a blob never changes, so
 * revisions share unchanged files.
 */
class Manifest(
    val unit: String,
    val rev: String,
    val parents: List<String>,
    val time: Long,
    val deleted: Boolean,
    val quick: Boolean = false,
    /** Whether the device that wrote it synced recordings (its recording entries are then exact). */
    val recordings: Boolean = false,
    val files: Map<String, Entry> = emptyMap(),
    /** Kept versions: name ("<ms>_<pages>") → its files. */
    val versions: Map<String, Map<String, Entry>> = emptyMap(),
    /** The library unit's data: section → key → value. */
    val library: Map<String, Map<String, String>>? = null,
) {
    class Entry(val md5: String, val size: Long, val blob: String) {
        val sig: FileSig get() = FileSig(md5, size)
    }

    val fileName: String get() = fileName(unit, rev)

    fun toRev(): Rev = Rev(
        rev, parents, time, deleted,
        NoteState(files.mapValues { it.value.sig }, versions.keys, quick),
    )

    /** Every blob it points at. */
    fun blobs(): Sequence<String> = files.values.asSequence().map { it.blob } + versions.values.asSequence().flatMap { it.values }.map { it.blob }

    fun toJson(): JSONObject = JSONObject().apply {
        put("format", FORMAT)
        put("unit", unit)
        put("rev", rev)
        put("parents", org.json.JSONArray(parents))
        put("time", time)
        put("deleted", deleted)
        if (quick) put("quick", true)
        put("recordings", recordings)
        put("files", entries(files))
        if (versions.isNotEmpty()) put("versions", JSONObject().apply { for ((v, f) in versions) put(v, entries(f)) })
        library?.let { lib -> put("library", JSONObject().apply { for ((s, m) in lib) put(s, JSONObject().apply { for ((k, v) in m) put(k, v) }) }) }
    }

    companion object {
        const val FORMAT = 1
        private val NAME = Regex("""^(.+)\.([0-9a-f]{16})\.json$""")

        fun fileName(unit: String, rev: String) = "$unit.$rev.json"

        /** (unit, rev) from a manifest's file name, or null for anything else. */
        fun parseName(name: String): Pair<String, String>? = NAME.matchEntire(name)?.let { it.groupValues[1] to it.groupValues[2] }

        /** A new revision id: 16 random hex digits. */
        fun newRev(): String {
            val b = ByteArray(8).also { java.security.SecureRandom().nextBytes(it) }
            return Hashing.hex(b)
        }

        private fun entries(m: Map<String, Entry>) = JSONObject().apply {
            for ((p, e) in m) put(p, JSONObject().put("m", e.md5).put("s", e.size).put("b", e.blob))
        }

        private fun readEntries(o: JSONObject?): Map<String, Entry> {
            if (o == null) return emptyMap()
            val out = LinkedHashMap<String, Entry>()
            for (k in o.keys()) {
                val e = o.getJSONObject(k)
                out[k] = Entry(e.getString("m"), e.getLong("s"), e.getString("b"))
            }
            return out
        }

        /** Reads a manifest; throws when it isn't one (or is from a newer, incompatible format). */
        fun fromJson(o: JSONObject): Manifest {
            require(o.optInt("format", 0) in 1..FORMAT) { "Unknown manifest format" }
            val parents = o.optJSONArray("parents")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
            val versions = LinkedHashMap<String, Map<String, Entry>>()
            o.optJSONObject("versions")?.let { v -> for (k in v.keys()) versions[k] = readEntries(v.getJSONObject(k)) }
            val library = o.optJSONObject("library")?.let { lib ->
                val out = LinkedHashMap<String, Map<String, String>>()
                for (s in lib.keys()) {
                    val sec = lib.getJSONObject(s)
                    val m = LinkedHashMap<String, String>()
                    for (k in sec.keys()) m[k] = sec.getString(k)
                    out[s] = m
                }
                out
            }
            return Manifest(
                o.getString("unit"), o.getString("rev"), parents, o.getLong("time"), o.getBoolean("deleted"),
                o.optBoolean("quick"), o.optBoolean("recordings"), readEntries(o.optJSONObject("files")), versions, library,
            )
        }
    }
}
