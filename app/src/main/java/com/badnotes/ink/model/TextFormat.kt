package com.badnotes.ink.model

import android.content.res.AssetManager
import android.graphics.Typeface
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
        main.entries.firstOrNull { it.value == family }?.key ?: more[family] ?: family ?: "Default"

    /** Set by the activity; without it text uses the system font. */
    @Volatile var assets: AssetManager? = null

    private val cache = HashMap<String, Typeface?>()

    private fun file(name: String): Typeface? = synchronized(cache) {
        cache.getOrPut(name) {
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
            bold && !italic -> file("$family-Bold")
            italic && !bold -> file("$family-Italic")
            else -> null
        }
        if (own != null) return own
        val base = file(family) ?: return Typeface.defaultFromStyle(style)
        return if (style == 0) base else Typeface.create(base, style)
    }
}
