package com.badnotes.ink.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface

/**
 * A ready-made layout for a whiteboard (BadNotes `BoardKit`): it goes on the board as a picture,
 * to move, resize and write on. BadNotes keeps each as an SVG; we draw the same shapes, with the
 * same helpers and numbers, straight on a canvas of [w]×[h] units.
 */
class BoardKit(val name: String, val w: Int, val h: Int, private val body: KitPen.() -> Unit) {
    /** The layout as a bitmap, [scale] pixels per unit (white is the kit's own fill only). */
    fun bitmap(scale: Float): Bitmap {
        val bmp = Bitmap.createBitmap((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        KitPen(c).body()
        return bmp
    }

    companion object {
        /** The layouts by what they're for, in BadNotes' order (`_kinds`). */
        val sections: Map<String, List<BoardKit>> by lazy {
            val byName = all.associateBy { it.name }
            linkedMapOf(
                "Study" to listOf("Cornell notes", "KWL chart", "Flash cards", "Formula sheet", "Exam checklist", "Lab report", "Book summary", "Reading log", "Study loop", "Timeline"),
                "Plan" to listOf("Daily planner", "Week plan", "Task board", "Habit tracker", "Weekly review", "Goal ladder"),
                "Think" to listOf("Mind map", "Concept map", "Two circles", "For and against", "Four squares", "Comparison table", "Storyboard"),
                "Diagrams" to listOf("Flow chart", "Decision tree", "Cause and effect"),
                "Work" to listOf("Meeting notes", "Priority matrix"),
            ).mapValues { (_, names) -> names.map(byName::getValue) }
        }

        private val STUDY5 = listOf("#CFE8FF", "#D8F3DC", "#FFE9C7", "#F7D6E6", "#E4DCFB")

        val all: List<BoardKit> = listOf(
            BoardKit("Mind map", 900, 600) {
                line(450, 300, 180, 110); line(450, 300, 720, 110)
                line(450, 300, 180, 490); line(450, 300, 720, 490)
                line(450, 300, 110, 300); line(450, 300, 790, 300)
                ellipse(450f, 300f, 130f, 72f, "#FFD27F", 3f)
                label(450, 308, "Main idea", size = 26)
                box(70, 70, 220, 80, "#CFE8FF"); box(610, 70, 220, 80, "#D8F3DC")
                box(70, 450, 220, 80, "#F7D6E6"); box(610, 450, 220, 80, "#E4DCFB")
                box(10, 260, 200, 80, "#FFE9C7"); box(690, 260, 200, 80, "#D3F4F4")
            },
            BoardKit("Task board", 960, 620) {
                box(10, 10, 300, 600, "#FBE4E4", title = "To do")
                box(330, 10, 300, 600, "#FFF2CC", title = "Doing")
                box(650, 10, 300, 600, "#DFF3E3", title = "Done")
                line(30, 56, 290, 56); line(350, 56, 610, 56); line(670, 56, 930, 56)
            },
            BoardKit("Flow chart", 640, 760) {
                box(210, 10, 220, 80, "#D8F3DC", radius = 40)
                label(320, 58, "Start")
                arrow(320, 90, 320, 150)
                box(190, 150, 260, 90, "#CFE8FF", radius = 8)
                arrow(320, 240, 320, 300)
                polygon("#FFE9C7", 320f, 300f, 460f, 390f, 320f, 480f, 180f, 390f)
                label(320, 398, "Yes or no?")
                arrow(460, 390, 510, 390); label(484, 376, "No", size = 18)
                box(510, 345, 120, 90, "#F7D6E6", radius = 8)
                arrow(320, 480, 320, 540); label(346, 520, "Yes", size = 18)
                box(190, 540, 260, 90, "#CFE8FF", radius = 8)
                arrow(320, 630, 320, 670)
                box(210, 670, 220, 80, "#E4DCFB", radius = 40)
                label(320, 718, "End")
            },
            BoardKit("Timeline", 1000, 340) {
                arrow(20, 170, 980, 170)
                for ((i, color) in STUDY5.withIndex()) {
                    val even = i % 2 == 0
                    circle(110f + i * 190, 170f, 14f, color)
                    line(110 + i * 190, if (even) 156 else 184, 110 + i * 190, if (even) 120 else 220)
                    box(30 + i * 190, if (even) 20 else 220, 160, 100, color)
                }
            },
            BoardKit("For and against", 800, 600) {
                box(10, 10, 380, 580, "#DFF3E3", title = "For")
                box(410, 10, 380, 580, "#FBE4E4", title = "Against")
                line(30, 56, 370, 56); line(430, 56, 770, 56)
            },
            BoardKit("Four squares", 800, 800) {
                box(10, 10, 380, 380, "#DFF3E3", title = "Strengths")
                box(410, 10, 380, 380, "#FBE4E4", title = "Weaknesses")
                box(10, 410, 380, 380, "#CFE8FF", title = "Chances")
                box(410, 410, 380, 380, "#FFE9C7", title = "Risks")
            },
            BoardKit("Week plan", 1000, 520) {
                for ((i, day) in listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").withIndex()) {
                    box(6 + i * 142, 6, 134, 508, if (i > 4) "#FFF2CC" else "#EEF3FB", title = day, radius = 10)
                }
            },
            BoardKit("Two circles", 840, 540) {
                circle(300f, 270f, 250f, "#CFE8FF", opacity = 0.65f)
                circle(540f, 270f, 250f, "#F7D6E6", opacity = 0.65f)
                label(170, 270, "First"); label(670, 270, "Second"); label(420, 270, "Both")
            },
            BoardKit("Cause and effect", 1000, 560) {
                arrow(30, 280, 800, 280)
                box(800, 220, 190, 120, "#FBE4E4", title = "Effect")
                line(200, 60, 320, 280); line(460, 60, 580, 280)
                line(200, 500, 320, 280); line(460, 500, 580, 280)
                box(90, 10, 220, 60, "#CFE8FF"); box(350, 10, 220, 60, "#D8F3DC")
                box(90, 490, 220, 60, "#FFE9C7"); box(350, 490, 220, 60, "#E4DCFB")
            },
            BoardKit("Study loop", 700, 700) {
                line(470, 70, 570, 70); arrow(570, 70, 570, 220)
                line(570, 320, 570, 600); arrow(570, 600, 470, 600)
                line(230, 600, 130, 600); arrow(130, 600, 130, 380)
                line(130, 280, 130, 70); arrow(130, 70, 230, 70)
                box(230, 20, 240, 100, "#CFE8FF", title = "Read")
                box(450, 220, 240, 100, "#D8F3DC", title = "Write it down")
                box(230, 550, 240, 100, "#FFE9C7", title = "Test yourself")
                box(10, 280, 240, 100, "#F7D6E6", title = "Fix the gaps")
            },
            BoardKit("Cornell notes", 820, 1000) {
                box(10, 10, 800, 980, "#FFFFFF", radius = 10)
                line(250, 10, 250, 760); line(10, 760, 810, 760)
                text(30, 50, "Cues"); text(270, 50, "Notes"); text(30, 800, "Summary")
                for (y in 100 until 750 step 44) rule(270, y, 790)
            },
            BoardKit("KWL chart", 960, 640) {
                box(10, 10, 300, 620, "#CFE8FF", title = "What I know")
                box(330, 10, 300, 620, "#FFF2CC", title = "What I want to know")
                box(650, 10, 300, 620, "#DFF3E3", title = "What I learned")
            },
            BoardKit("Priority matrix", 820, 820) {
                box(10, 10, 395, 395, "#FBE4E4", title = "Urgent, important")
                box(415, 10, 395, 395, "#FFF2CC", title = "Important, not urgent")
                box(10, 415, 395, 395, "#CFE8FF", title = "Urgent, not important")
                box(415, 415, 395, 395, "#EDEDEA", title = "Neither")
            },
            BoardKit("Habit tracker", 980, 520) {
                box(10, 10, 960, 500, "#FFFFFF", radius = 10)
                for ((i, d) in listOf("M", "T", "W", "T", "F", "S", "S").withIndex()) label(330 + i * 90, 50, d)
                for (r in 0 until 6) {
                    rule(30, 110 + r * 70, 270)
                    for (col in 0 until 7) tick(318 + col * 90, 88 + r * 70)
                }
            },
            BoardKit("Meeting notes", 820, 900) {
                box(10, 10, 800, 880, "#FFFFFF", radius = 10)
                text(30, 55, "Meeting", size = 26); rule(160, 55, 790)
                text(30, 105, "Date"); rule(100, 105, 400); text(420, 105, "People"); rule(520, 105, 790)
                box(30, 140, 760, 300, "#F0EDFC", title = "Notes")
                box(30, 460, 370, 410, "#FFF2CC", title = "Decisions")
                box(420, 460, 370, 410, "#DFF3E3", title = "To do")
            },
            BoardKit("Storyboard", 980, 700) {
                for (i in 0 until 6) {
                    val x = (i % 3) * 325; val y = (i / 3) * 345
                    box(10 + x, 10 + y, 305, 230, "#FFFFFF", radius = 8)
                    rule(20 + x, 280 + y, 305 + x)
                    rule(20 + x, 320 + y, 305 + x)
                }
            },
            BoardKit("Flash cards", 900, 620) {
                box(10, 10, 430, 290, "#FFF4CC", title = "Question"); box(460, 10, 430, 290, "#E9F1FB", title = "Answer")
                box(10, 320, 430, 290, "#FFF4CC", title = "Question"); box(460, 320, 430, 290, "#E9F1FB", title = "Answer")
            },
            BoardKit("Lab report", 820, 1040) {
                box(10, 10, 800, 150, "#DFF3E3", title = "Aim")
                box(10, 180, 390, 260, "#CFE8FF", title = "Apparatus")
                box(420, 180, 390, 260, "#FFF2CC", title = "Method")
                box(10, 460, 800, 300, "#FFFFFF", title = "Observations")
                box(10, 780, 800, 250, "#FBE4E4", title = "Result and conclusion")
            },
            BoardKit("Decision tree", 960, 620) {
                arrow(480, 120, 240, 270); arrow(480, 120, 720, 270)
                arrow(240, 360, 120, 480); arrow(240, 360, 360, 480)
                arrow(720, 360, 600, 480); arrow(720, 360, 840, 480)
                box(360, 20, 240, 100, "#FFE9C7", title = "Question")
                box(130, 270, 220, 90, "#CFE8FF", title = "Yes"); box(610, 270, 220, 90, "#FBE4E4", title = "No")
                box(30, 480, 180, 100, "#FFFFFF"); box(270, 480, 180, 100, "#FFFFFF")
                box(510, 480, 180, 100, "#FFFFFF"); box(750, 480, 180, 100, "#FFFFFF")
            },
            BoardKit("Daily planner", 900, 960) {
                box(10, 10, 880, 80, "#F0EDFC"); text(30, 60, "Today", size = 28)
                box(10, 110, 530, 840, "#FFFFFF", title = "Schedule")
                for (hr in 0 until 12) { text(26, 196 + hr * 62, "${(hr + 7) % 12 + 1}:00", size = 16); rule(100, 200 + hr * 62, 525) }
                box(560, 110, 330, 420, "#FFF2CC", title = "To do")
                for (i in 0 until 7) { tick(580, 168 + i * 50); rule(615, 190 + i * 50, 870) }
                box(560, 550, 330, 400, "#DFF3E3", title = "Notes")
            },
            BoardKit("Exam checklist", 820, 900) {
                box(10, 10, 800, 880, "#FFFFFF", radius = 10)
                text(30, 60, "Exam:", size = 28); rule(130, 60, 790)
                label(500, 115, "Read"); label(620, 115, "Revised"); label(740, 115, "Tested")
                for (i in 0 until 12) {
                    rule(30, 180 + i * 58, 430); tick(488, 158 + i * 58); tick(608, 158 + i * 58); tick(728, 158 + i * 58)
                }
            },
            BoardKit("Book summary", 820, 980) {
                box(10, 10, 800, 120, "#F0EDFC"); text(30, 60, "Title", size = 26); rule(120, 60, 790); text(30, 105, "Author"); rule(120, 105, 790)
                box(10, 150, 800, 260, "#FFFFFF", title = "In short")
                box(10, 430, 390, 300, "#CFE8FF", title = "Big ideas")
                box(420, 430, 390, 300, "#FFF2CC", title = "Quotes")
                box(10, 750, 800, 220, "#DFF3E3", title = "What I think")
            },
            BoardKit("Formula sheet", 900, 760) {
                val fills = listOf("#CFE8FF", "#FFF2CC", "#DFF3E3", "#FBE4E4", "#E4DCFB", "#FFE9C7")
                for (i in 0 until 6) box(10 + (i % 2) * 445, 10 + (i / 2) * 250, 435, 235, fills[i], title = "Topic")
            },
            BoardKit("Concept map", 960, 660) {
                line(480, 330, 200, 140); line(480, 330, 760, 140); line(480, 330, 200, 520); line(480, 330, 760, 520)
                line(200, 140, 200, 520); line(760, 140, 760, 520)
                box(360, 280, 240, 100, "#FFD27F", radius = 50, width = 3f)
                label(480, 338, "Concept", size = 24)
                box(90, 95, 220, 90, "#CFE8FF"); box(650, 95, 220, 90, "#D8F3DC")
                box(90, 475, 220, 90, "#F7D6E6"); box(650, 475, 220, 90, "#E4DCFB")
            },
            BoardKit("Comparison table", 960, 700) {
                box(10, 10, 940, 680, "#FFFFFF", radius = 10)
                box(10, 10, 940, 70, "#F0EDFC", radius = 10)
                line(250, 10, 250, 690); line(483, 10, 483, 690); line(716, 10, 716, 690)
                label(366, 55, "Option A"); label(600, 55, "Option B"); label(833, 55, "Option C")
                for (r in 1 until 7) line(10, 80 + r * 87, 950, 80 + r * 87)
            },
            BoardKit("Weekly review", 900, 820) {
                box(10, 10, 435, 390, "#DFF3E3", title = "Went well")
                box(455, 10, 435, 390, "#FBE4E4", title = "To do better")
                box(10, 420, 435, 390, "#CFE8FF", title = "Learned")
                box(455, 420, 435, 390, "#FFF2CC", title = "Next week")
            },
            BoardKit("Reading log", 960, 760) {
                box(10, 10, 940, 740, "#FFFFFF", radius = 10)
                box(10, 10, 940, 64, "#F0EDFC", radius = 10)
                text(30, 52, "Date"); text(180, 52, "Book"); text(560, 52, "Pages"); text(700, 52, "Thoughts")
                line(160, 10, 160, 750); line(540, 10, 540, 750); line(680, 10, 680, 750)
                for (r in 1 until 11) line(10, 74 + r * 67, 950, 74 + r * 67)
            },
            BoardKit("Goal ladder", 820, 900) {
                box(210, 10, 400, 110, "#FFD27F", title = "Goal")
                arrow(410, 230, 410, 130)
                box(160, 240, 500, 110, "#E4DCFB", title = "Step 3")
                arrow(410, 460, 410, 360)
                box(110, 470, 600, 110, "#CFE8FF", title = "Step 2")
                arrow(410, 690, 410, 590)
                box(60, 700, 700, 110, "#DFF3E3", title = "Step 1: start here")
            },
        )
    }
}

/** BadNotes' kit helpers (`_box`, `_label`, `_text`, `_tick`, `_rule`, `_line`, `_arrow`) on a canvas. */
class KitPen(private val c: Canvas) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = INK }
    private val type = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TEXT; typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private fun color(hex: String) = android.graphics.Color.parseColor(hex)

    private fun outline(width: Float, draw: (Paint) -> Unit) {
        stroke.strokeWidth = width; stroke.strokeCap = Paint.Cap.BUTT; stroke.color = INK
        draw(stroke)
    }

    fun box(x: Int, y: Int, w: Int, h: Int, fillHex: String, title: String = "", radius: Int = 14, width: Float = 2.5f) {
        val r = RectF(x.toFloat(), y.toFloat(), (x + w).toFloat(), (y + h).toFloat())
        fill.color = color(fillHex)
        c.drawRoundRect(r, radius.toFloat(), radius.toFloat(), fill)
        outline(width) { c.drawRoundRect(r, radius.toFloat(), radius.toFloat(), it) }
        if (title.isNotEmpty()) label(x + w / 2f, y + 30f, title)
    }

    fun label(x: Int, y: Int, s: String, size: Int = 22) = label(x.toFloat(), y.toFloat(), s, size)

    fun label(x: Float, y: Float, s: String, size: Int = 22) {
        type.textSize = size.toFloat(); type.textAlign = Paint.Align.CENTER
        c.drawText(s, x, y, type)
    }

    fun text(x: Int, y: Int, s: String, size: Int = 20) {
        type.textSize = size.toFloat(); type.textAlign = Paint.Align.LEFT
        c.drawText(s, x.toFloat(), y.toFloat(), type)
    }

    fun tick(x: Int, y: Int) {
        val r = RectF(x.toFloat(), y.toFloat(), x + 24f, y + 24f)
        fill.color = android.graphics.Color.WHITE
        c.drawRoundRect(r, 5f, 5f, fill)
        outline(2.5f) { c.drawRoundRect(r, 5f, 5f, it) }
    }

    fun rule(x1: Int, y: Int, x2: Int) {
        stroke.strokeWidth = 2f; stroke.strokeCap = Paint.Cap.BUTT; stroke.color = RULE
        c.drawLine(x1.toFloat(), y.toFloat(), x2.toFloat(), y.toFloat(), stroke)
    }

    fun line(x1: Int, y1: Int, x2: Int, y2: Int) {
        stroke.strokeWidth = 3f; stroke.strokeCap = Paint.Cap.ROUND; stroke.color = INK
        c.drawLine(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), stroke)
    }

    /** A line with a filled head at its end (horizontal when y1 == y2, else vertical, as in BadNotes). */
    fun arrow(x1: Int, y1: Int, x2: Int, y2: Int) {
        line(x1, y1, x2, y2)
        val horizontal = y1 == y2
        val sign = if (if (horizontal) x2 > x1 else y2 > y1) 1 else -1
        val head = if (horizontal) floatArrayOf((x2 - 14 * sign).toFloat(), y2 - 8f, (x2 - 14 * sign).toFloat(), y2 + 8f)
        else floatArrayOf(x2 - 8f, (y2 - 14 * sign).toFloat(), x2 + 8f, (y2 - 14 * sign).toFloat())
        fill.color = INK
        c.drawPath(path(x2.toFloat(), y2.toFloat(), *head), fill)
    }

    fun polygon(fillHex: String, vararg pts: Float) {
        val p = path(*pts)
        fill.color = color(fillHex)
        c.drawPath(p, fill)
        outline(2.5f) { c.drawPath(p, it) }
    }

    fun ellipse(cx: Float, cy: Float, rx: Float, ry: Float, fillHex: String, width: Float) {
        val r = RectF(cx - rx, cy - ry, cx + rx, cy + ry)
        fill.color = color(fillHex)
        c.drawOval(r, fill)
        outline(width) { c.drawOval(r, it) }
    }

    fun circle(cx: Float, cy: Float, r: Float, fillHex: String, opacity: Float = 1f) {
        fill.color = color(fillHex)
        fill.alpha = (opacity * 255).toInt()
        c.drawCircle(cx, cy, r, fill)
        fill.alpha = 255
        outline(3f) { c.drawCircle(cx, cy, r, it) }
    }

    private fun path(vararg pts: Float) = Path().apply {
        moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) { lineTo(pts[i], pts[i + 1]); i += 2 }
        close()
    }

    private companion object {
        val INK = android.graphics.Color.parseColor("#3D4356")
        val TEXT = android.graphics.Color.parseColor("#2A2F3F")
        val RULE = android.graphics.Color.parseColor("#B9C3D6")
    }
}
