package com.badnotes.ink.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** One tape in a quiz: the page it's on (uid) and the tape stroke's id. */
data class QuizCard(val page: Int, val tape: Long)

/**
 * Goes through what's hidden under tape like flashcards (BadNotes): anything not known comes
 * round again at the end, until everything has been known once.
 */
class TapeQuiz(queue: List<QuizCard>, val total: Int = queue.size, missed: Set<QuizCard> = emptySet()) {
    private val queue = ArrayDeque(queue)
    private val missed = missed.toMutableSet()

    val current: QuizCard? get() = queue.firstOrNull()
    val finished: Boolean get() = queue.isEmpty()

    /** How many cards have been known so far. */
    val done: Int get() = total - queue.size

    /** How many were known at the first try. */
    val firstTry: Int get() = total - missed.size

    fun answer(knewIt: Boolean) {
        val card = queue.removeFirstOrNull() ?: return
        if (knewIt) return
        missed.add(card)
        queue.addLast(card)
    }

    /** Drops cards whose tape is gone (erased, page deleted). */
    fun keepOnly(exists: (QuizCard) -> Boolean): TapeQuiz {
        val q = queue.filter(exists)
        val gone = queue.size - q.size
        return TapeQuiz(q, (total - gone).coerceAtLeast(q.size), missed.filter(exists).toSet())
    }

    fun toJson(): String = JSONObject()
        .put("total", total)
        .put("queue", JSONArray().apply { for (c in queue) put(JSONArray().put(c.page).put(c.tape)) })
        .put("missed", JSONArray().apply { for (c in missed) put(JSONArray().put(c.page).put(c.tape)) })
        .toString()

    companion object {
        fun fromJson(s: String): TapeQuiz? = runCatching {
            val o = JSONObject(s)
            fun cards(a: JSONArray) = (0 until a.length()).map { a.getJSONArray(it).let { c -> QuizCard(c.getInt(0), c.getLong(1)) } }
            TapeQuiz(cards(o.getJSONArray("queue")), o.getInt("total"), cards(o.getJSONArray("missed")).toSet())
        }.getOrNull()
    }
}

/**
 * Quizzes left halfway (to pick up again) and when each note's next revision is due: going
 * further apart the better a quiz goes, so it's revised just before it would be forgotten.
 */
object QuizStore {
    private fun prefs(context: Context) = context.getSharedPreferences("quiz", Context.MODE_PRIVATE)

    fun saved(context: Context, noteId: String): TapeQuiz? =
        prefs(context).getString("left:$noteId", null)?.let { TapeQuiz.fromJson(it) }

    fun save(context: Context, noteId: String, quiz: TapeQuiz?) {
        val e = prefs(context).edit()
        if (quiz == null || quiz.finished) e.remove("left:$noteId") else e.putString("left:$noteId", quiz.toJson())
        e.apply()
    }

    /** The next wait after a quiz with [firstTry] of [total] known at once (BadNotes). */
    fun nextDays(previousDays: Int, firstTry: Int, total: Int): Int {
        val share = if (total == 0) 0.0 else firstTry.toDouble() / total
        val days = when {
            share >= 0.9 -> maxOf(previousDays * 2.5, 3.0)
            share >= 0.6 -> maxOf(previousDays * 1.5, 2.0)
            else -> 1.0
        }
        return Math.round(days).toInt().coerceIn(1, 60)
    }

    /** Plans the note's next revision after a quiz; returns how many days away it is. */
    fun quizDone(context: Context, noteId: String, firstTry: Int, total: Int): Int {
        val p = prefs(context)
        val previous = p.getInt("days:$noteId", 0)
        val days = nextDays(previous, firstTry, total)
        p.edit()
            .putInt("days:$noteId", days)
            .putLong("due:$noteId", System.currentTimeMillis() + days * 86_400_000L)
            .remove("left:$noteId")
            .apply()
        return days
    }

    /** True if the note's revision is due (it had a quiz, and its wait is over). */
    fun isDue(context: Context, noteId: String): Boolean {
        val due = prefs(context).getLong("due:$noteId", 0L)
        return due != 0L && due <= System.currentTimeMillis()
    }
}
