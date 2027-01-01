package com.wordnext.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.sqlite.transaction
import com.wordnext.app.model.Attempt
import com.wordnext.app.model.DayCount
import com.wordnext.app.model.Kind
import com.wordnext.app.model.Learning
import com.wordnext.app.model.Progress
import com.wordnext.app.model.Scheduler
import java.time.LocalDate

class StudyStore(context: Context, name: String? = "wordnext.db") :
    SQLiteOpenHelper(context, name, null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE progress(
                sense_id TEXT PRIMARY KEY, level INTEGER NOT NULL CHECK (level BETWEEN 0 AND 7),
                due TEXT, scheduled TEXT, mistake_id TEXT, streak INTEGER NOT NULL, last_question TEXT
            )"""
        )
        db.execSQL(
            """CREATE TABLE attempts(
                id TEXT PRIMARY KEY, session TEXT NOT NULL, mode TEXT NOT NULL, sense_id TEXT NOT NULL,
                question_id TEXT, kind TEXT NOT NULL, correct INTEGER NOT NULL, day TEXT NOT NULL,
                timestamp INTEGER NOT NULL, choice TEXT
            )"""
        )
        db.execSQL("CREATE INDEX attempts_by_day ON attempts(day)")
        db.execSQL("CREATE TABLE favorites(word_id TEXT PRIMARY KEY, timestamp INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        error("Missing database migration from $oldVersion to $newVersion")
    }

    fun record(attempt: Attempt): Boolean = writableDatabase.transaction {
        // A retry after a successful commit must not change the streak or interval twice.
        val exists = rawQuery("SELECT 1 FROM attempts WHERE id = ?", arrayOf(attempt.id))
            .use { it.moveToFirst() }
        if (exists) return@transaction false
        val row = ContentValues().apply {
            put("id", attempt.id)
            put("session", attempt.session)
            put("mode", attempt.mode.name)
            put("sense_id", attempt.senseId)
            put("question_id", attempt.questionId)
            put("kind", attempt.kind.name)
            put("correct", attempt.correct)
            put("day", attempt.day.toString())
            put("timestamp", attempt.time)
            put("choice", attempt.choice)
        }
        insertOrThrow("attempts", null, row)
        val previous = progressOf(attempt.senseId)
        save(attempt.senseId, Scheduler.after(previous, attempt))
        true
    }

    fun setLevel(id: String, level: Int, today: LocalDate) {
        writableDatabase.transaction {
            save(id, Scheduler.setLevel(progressOf(id), level, today))
        }
    }

    fun setFavorite(wordId: String, enabled: Boolean) {
        val db = writableDatabase
        if (enabled) {
            db.execSQL("INSERT OR IGNORE INTO favorites VALUES(?, ?)", arrayOf(wordId, System.currentTimeMillis()))
        } else {
            db.delete("favorites", "word_id = ?", arrayOf(wordId))
        }
    }

    fun load(today: LocalDate): Learning = readableDatabase.transaction(exclusive = false) {
        val progress = mutableMapOf<String, Progress>()
        rawQuery("SELECT * FROM progress", null).use { rows ->
            while (rows.moveToNext()) progress[rows.text("sense_id")] = rows.progress()
        }
        val favorites = mutableSetOf<String>()
        rawQuery("SELECT word_id FROM favorites ORDER BY timestamp DESC", null).use { rows ->
            while (rows.moveToNext()) favorites.add(rows.getString(0))
        }
        val start = today.minusDays(6)
        val week = MutableList(7) { DayCount(start.plusDays(it.toLong()), 0, 0, 0) }
        rawQuery(
            """SELECT day, COUNT(*),
                SUM(CASE WHEN kind != ? THEN 1 ELSE 0 END),
                SUM(CASE WHEN kind != ? THEN correct ELSE 0 END)
                FROM attempts WHERE day BETWEEN ? AND ? GROUP BY day""",
            arrayOf(Kind.FLASH.name, Kind.FLASH.name, start.toString(), today.toString())
        ).use { rows ->
            while (rows.moveToNext()) {
                val day = LocalDate.parse(rows.getString(0))
                week[(day.toEpochDay() - start.toEpochDay()).toInt()] =
                    DayCount(day, rows.getInt(1), rows.getInt(2), rows.getInt(3))
            }
        }
        Learning(progress, favorites, week)
    }

    private fun SQLiteDatabase.progressOf(id: String) =
        rawQuery("SELECT * FROM progress WHERE sense_id = ?", arrayOf(id)).use { rows ->
            if (rows.moveToFirst()) rows.progress() else Progress()
        }

    private fun Cursor.text(column: String): String = getString(getColumnIndexOrThrow(column))
    private fun Cursor.optional(column: String): String? = getString(getColumnIndexOrThrow(column))

    private fun Cursor.progress() = Progress(
        level = getInt(getColumnIndexOrThrow("level")),
        due = optional("due")?.let(LocalDate::parse),
        scheduled = optional("scheduled")?.let(LocalDate::parse),
        mistakeId = optional("mistake_id"),
        streak = getInt(getColumnIndexOrThrow("streak")),
        lastQuestion = optional("last_question")
    )

    private fun SQLiteDatabase.save(id: String, state: Progress) {
        val row = ContentValues().apply {
            put("sense_id", id)
            put("level", state.level)
            put("due", state.due?.toString())
            put("scheduled", state.scheduled?.toString())
            put("mistake_id", state.mistakeId)
            put("streak", state.streak)
            put("last_question", state.lastQuestion)
        }
        if (replaceOrThrow("progress", null, row) < 0) error("Could not update progress")
    }
}
