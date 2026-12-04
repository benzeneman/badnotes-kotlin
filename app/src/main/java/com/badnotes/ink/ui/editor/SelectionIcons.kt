package com.badnotes.ink.ui.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * The selection bar's and selection menu's icons: one line family (Lucide geometry, 24 grid,
 * 1.8 stroke, round caps and joins), so every kind of selection shows the same set.
 */
object SelIcons {
    private fun icon(name: String, vararg paths: String): ImageVector = icon(name, paths.map { it to 1.8f })

    private fun icon(name: String, paths: List<Pair<String, Float>>): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for ((d, w) in paths) {
            b.addPath(
                PathParser().parsePathString(d).toNodes(),
                stroke = SolidColor(Color.Black), strokeLineWidth = w,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    /** Resize / rotate handles on or off: two diagonal arrows. */
    val Expand by lazy { icon("Expand", "M15 3h6v6", "m21 3-7 7", "m3 21 7-7", "M9 21H3v-6") }
    /** Open a folded sticky note: four corners of a frame (not the resize arrows). */
    val Unfold by lazy { icon("Unfold", "M8 3H5a2 2 0 0 0-2 2v3", "M21 8V5a2 2 0 0 0-2-2h-3", "M3 16v3a2 2 0 0 0 2 2h3", "M16 21h3a2 2 0 0 0 2-2v-3") }
    val Collapse by lazy { icon("Collapse", "m14 10 7-7", "M20 10h-6V4", "m3 21 7-7", "M4 14h6v6") }
    val Cut by lazy {
        icon(
            "Cut", "M3 6a3 3 0 1 0 6 0a3 3 0 1 0 -6 0", "M3 18a3 3 0 1 0 6 0a3 3 0 1 0 -6 0",
            "M20 4 8.12 15.88", "M14.47 14.48 20 20", "M8.12 8.12 12 12",
        )
    }
    val Copy by lazy {
        icon("Copy", "M10 8h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H10a2 2 0 0 1-2-2V10a2 2 0 0 1 2-2z", "M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2")
    }
    val Duplicate by lazy {
        icon(
            "Duplicate", "M15 12v6", "M12 15h6",
            "M10 8h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H10a2 2 0 0 1-2-2V10a2 2 0 0 1 2-2z",
            "M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2",
        )
    }
    /** Screenshot of the selection: a viewfinder round a lens. */
    val Screenshot by lazy {
        icon(
            "Screenshot", "M3 7V5a2 2 0 0 1 2-2h2", "M17 3h2a2 2 0 0 1 2 2v2", "M21 17v2a2 2 0 0 1-2 2h-2",
            "M7 21H5a2 2 0 0 1-2-2v-2", "M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0",
        )
    }
    val Camera by lazy {
        icon(
            "Camera",
            "M14.5 4h-5L7 7H4a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-3l-2.5-3z",
            "M9 13a3 3 0 1 0 6 0a3 3 0 1 0 -6 0",
        )
    }
    val Trash by lazy {
        icon("Trash", "M3 6h18", "M19 6v14c0 1-1 2-2 2H7c-1 0-2-1-2-2V6", "M8 6V4c0-1 1-2 2-2h4c1 0 2 1 2 2v2", "M10 11v6", "M14 11v6")
    }
    val More by lazy {
        icon("More", "M11 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M18 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0", "M4 12a1 1 0 1 0 2 0a1 1 0 1 0 -2 0")
    }
    val Front by lazy {
        icon(
            "Front", "M10 8h4a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2h-4a2 2 0 0 1-2-2v-4a2 2 0 0 1 2-2z",
            "M4 10a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2",
            "M14 20a2 2 0 0 0 2 2h4a2 2 0 0 0 2-2v-4a2 2 0 0 0-2-2",
        )
    }
    val Back by lazy {
        icon(
            "Back", "M16 14h4a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2h-4a2 2 0 0 1-2-2v-4a2 2 0 0 1 2-2z",
            "M4 2h4a2 2 0 0 1 2 2v4a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z",
            "M7 14v1a2 2 0 0 0 2 2h1", "M14 7h1a2 2 0 0 1 2 2v1",
        )
    }
    val Paste by lazy {
        icon(
            "Paste", "M9 2h6a1 1 0 0 1 1 1v2a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V3a1 1 0 0 1 1-1z",
            "M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2",
        )
    }
    /** Stroke settings: three lines, thin to thick. */
    val Stroke by lazy { icon("Stroke", listOf("M4 6h16" to 1.4f, "M4 12h16" to 2.4f, "M4 18h16" to 3.6f)) }
    /** Edit shape: a curve through its points. */
    val EditShape by lazy {
        icon("EditShape", "M3 19a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M17 5a2 2 0 1 0 4 0a2 2 0 1 0 -4 0", "M5 17A12 12 0 0 1 17 5")
    }
    val ChangeShape by lazy {
        icon(
            "ChangeShape", "M8.3 10a.7.7 0 0 1-.626-1.079L11.4 3a.7.7 0 0 1 1.198-.043L16.3 8.9a.7.7 0 0 1-.572 1.1Z",
            "M4 14h6a1 1 0 0 1 1 1v6a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-6a1 1 0 0 1 1-1z", "M14 17.5a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0",
        )
    }
    val EditText by lazy { icon("EditText", "M12 4v16", "M4 7V5a1 1 0 0 1 1-1h14a1 1 0 0 1 1 1v2", "M9 20h6") }
    val CopyText by lazy {
        icon("CopyText", "M10 8h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H10a2 2 0 0 1-2-2V10a2 2 0 0 1 2-2z", "M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2", "M12 12h6", "M15 12v6")
    }
    val ToText by lazy {
        icon("ToText", "M15 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7Z", "M14 2v4a2 2 0 0 0 2 2h4", "M10 9H8", "M16 13H8", "M16 17H8")
    }
    val Play by lazy { icon("Play", "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0", "m10 8 6 4-6 4Z") }
    val Options by lazy {
        icon("Options", "M21 4h-7", "M10 4H3", "M21 12h-9", "M8 12H3", "M21 20h-5", "M12 20H3", "M14 2v4", "M8 10v4", "M16 18v4")
    }
    val Lock by lazy { icon("Lock", "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z", "M7 11V7a5 5 0 0 1 10 0v4") }
    val Unlock by lazy { icon("Unlock", "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z", "M7 11V7a5 5 0 0 1 9.9-1") }
    val Crop by lazy { icon("Crop", "M6 2v14a2 2 0 0 0 2 2h14", "M18 22V8a2 2 0 0 0-2-2H2") }
    val Done by lazy { icon("Done", "M20 6 9 17l-5-5") }
    /** Sticky note folded down / opened up. */
    val Fold by lazy { icon("Fold", "M4 14h16", "M8 18l4 4 4-4", "M8 6l4-4 4 4", "M4 10h16") }
}
