package com.badnotes.ink.model

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/**
 * How typed text looks (BadNotes' text format): font, bold/italic/underline/strike, alignment,
 * a list, line height, and the box's own style (background, border, corners, shadow, padding).
 * Text from before has [font] null: the system font, as it always looked.
 */
data class TextFormat(
    val font: String? = null,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    /** [ALIGN_LEFT], [ALIGN_CENTER] or [ALIGN_RIGHT]. */
    val align: Int = ALIGN_LEFT,
    /** [LIST_NONE], [LIST_BULLETS] or [LIST_NUMBERS]. */
    val list: Int = LIST_NONE,
    /** Line height as a multiple of the font size; null: the font's own (Automatic). */
    val lineHeight: Float? = null,
    val boxFill: Int? = null,
    val boxBorder: Int? = null,
    val boxBorderWidth: Float = 0f,
    val boxRadius: Float = 0f,
    val boxShadow: Boolean = false,
    /** Inside margin; null: BadNotes' 4. */
    val boxPadding: Float? = null,
) {
    /** The box is drawn (a background, a border or a shadow). */
    val boxed: Boolean get() = boxFill != null || boxBorderWidth > 0f || boxShadow

    /** Room between the box's edge and its text. */
    val padding: Float get() = if (boxed) boxPadding ?: PADDING else 0f

    fun toJson(): JSONObject = JSONObject().apply {
        font?.let { put("font", it) }
        if (bold) put("b", true)
        if (italic) put("i", true)
        if (underline) put("u", true)
        if (strike) put("s", true)
        if (align != ALIGN_LEFT) put("align", align)
        if (list != LIST_NONE) put("list", list)
        lineHeight?.let { put("lh", it.toDouble()) }
        boxFill?.let { put("fill", it) }
        boxBorder?.let { put("border", it) }
        if (boxBorderWidth > 0f) put("bw", boxBorderWidth.toDouble())
        if (boxRadius > 0f) put("r", boxRadius.toDouble())
        if (boxShadow) put("shadow", true)
        boxPadding?.let { put("pad", it.toDouble()) }
    }

    companion object {
        const val ALIGN_LEFT = 0
        const val ALIGN_CENTER = 1
        const val ALIGN_RIGHT = 2
        const val LIST_NONE = 0
        const val LIST_BULLETS = 1
        const val LIST_NUMBERS = 2
        const val PADDING = 4f

        /** New text boxes before any format was chosen (BadNotes: the "Modern" font). */
        val DEFAULT = TextFormat(font = "AtkinsonHyperlegibleNext")

        fun fromJson(o: JSONObject?): TextFormat {
            if (o == null) return TextFormat()
            fun f(k: String) = if (o.has(k)) o.optDouble(k).toFloat() else null
            fun i(k: String) = if (o.has(k)) o.optInt(k) else null
            return TextFormat(
                font = o.optString("font").takeIf { it.isNotEmpty() },
                bold = o.optBoolean("b"), italic = o.optBoolean("i"), underline = o.optBoolean("u"), strike = o.optBoolean("s"),
                align = o.optInt("align", ALIGN_LEFT), list = o.optInt("list", LIST_NONE), lineHeight = f("lh"),
                boxFill = i("fill"), boxBorder = i("border"), boxBorderWidth = f("bw") ?: 0f, boxRadius = f("r") ?: 0f,
                boxShadow = o.optBoolean("shadow"), boxPadding = f("pad"),
            )
        }
    }
}

/** The fonts typed text can use (BadNotes' 18), loaded from the app's assets once. */
object TextFonts {
    /** The three offered first: shown name to family. */
    val main = linkedMapOf("Modern" to "AtkinsonHyperlegibleNext", "Classic" to "PlayfairDisplay", "Technical" to "FiraMono")

    /** "More Fonts": family to shown name. */
    val more = linkedMapOf(
        "AtkinsonHyperlegibleNext" to "Clean", "Inter" to "Inter", "Poppins" to "Poppins", "Nunito" to "Nunito",
        "Lora" to "Lora", "Kalam" to "Kalam", "PatrickHand" to "Patrick Hand", "JetBrainsMono" to "JetBrains Mono",
        "Caveat" to "Caveat", "IndieFlower" to "Indie Flower", "ShadowsIntoLight" to "Shadows", "Neucha" to "Neucha",
        "Dekko" to "Dekko", "DancingScript" to "Dancing", "Pacifico" to "Pacifico", "Lobster" to "Lobster",
        "PlayfairDisplay" to "Playfair", "FiraMono" to "Mono",
    )

    /** The name a font goes by in the text bar. */
    fun nameOf(family: String?): String =
        main.entries.firstOrNull { it.value == family }?.key ?: more[family] ?: customName(family) ?: family ?: "Default"

    /** Set by the activity; without it text uses the system font. */
    @Volatile var assets: AssetManager? = null

    // ---- custom fonts: .ttf / .otf files the user imported, kept in the app's files ----

    /** A custom font's family is this prefix and its file's name, e.g. "custom:My Hand.ttf". */
    const val CUSTOM = "custom:"

    /** Where imported fonts live (files/fonts); set at start. */
    @Volatile var customDir: File? = null

    /** The imported fonts' families, A to Z; the font panel lists them. */
    val custom = MutableStateFlow<List<String>>(emptyList())

    fun init(context: Context) {
        val dir = File(context.filesDir, "fonts")
        customDir = dir
        custom.value = listCustom(dir)
    }

    private fun listCustom(dir: File): List<String> =
        dir.listFiles { f -> f.isFile && f.extension.lowercase() in FONT_EXTENSIONS }.orEmpty()
            .sortedBy { it.name.lowercase() }.map { CUSTOM + it.name }

    private val FONT_EXTENSIONS = setOf("ttf", "otf")

    private fun customName(family: String?): String? =
        family?.takeIf { it.startsWith(CUSTOM) }?.removePrefix(CUSTOM)?.substringBeforeLast('.')

    /**
     * Copies the font at [uri] into the app and returns its family, or null when it isn't a
     * font Android can read. Run off the main thread.
     */
    fun import(context: Context, uri: Uri): String? {
        val dir = customDir ?: File(context.filesDir, "fonts").also { customDir = it }
        dir.mkdirs()
        val shown = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "Font.ttf"
        val ext = shown.substringAfterLast('.', "ttf").lowercase().takeIf { it in FONT_EXTENSIONS } ?: "ttf"
        val base = shown.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifEmpty { "Font" }.take(40)
        val tmp = File(dir, ".import.tmp")
        try {
            context.contentResolver.openInputStream(uri)?.use { i -> tmp.outputStream().use { i.copyTo(it) } } ?: return null
            // Builder gives null for a file that isn't a usable font (createFromFile would fall back silently)
            Typeface.Builder(tmp).build() ?: return null
            var name = "$base.$ext"
            var n = 2
            while (File(dir, name).exists()) name = "$base $n.$ext".also { n++ }
            if (!tmp.renameTo(File(dir, name))) return null
            synchronized(cache) { cache.remove(CUSTOM + name) }
            custom.value = listCustom(dir)
            return CUSTOM + name
        } catch (e: Exception) {
            return null
        } finally {
            tmp.delete()
        }
    }

    private val cache = HashMap<String, Typeface?>()

    private fun file(name: String): Typeface? = synchronized(cache) {
        cache.getOrPut(name) {
            if (name.startsWith(CUSTOM)) {
                val f = File(customDir ?: return@getOrPut null, name.removePrefix(CUSTOM))
                return@getOrPut if (f.isFile) runCatching { Typeface.Builder(f).build() }.getOrNull() else null
            }
            val a = assets ?: return@getOrPut null
            runCatching { Typeface.createFromAsset(a, "fonts/$name.ttf") }.getOrNull()
        }
    }

    /** [family] in [bold]/[italic]: its own bold or italic file when there is one, else made so. */
    fun typeface(family: String?, bold: Boolean, italic: Boolean): Typeface {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        if (family == null) return Typeface.defaultFromStyle(style)
        val own = when {
            family.startsWith(CUSTOM) -> null
            bold && !italic -> file("$family-Bold")
            italic && !bold -> file("$family-Italic")
            else -> null
        }
        if (own != null) return own
        val base = file(family) ?: return Typeface.defaultFromStyle(style)
        return if (style == 0) base else Typeface.create(base, style)
    }
}
