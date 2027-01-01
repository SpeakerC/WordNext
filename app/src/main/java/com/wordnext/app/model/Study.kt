package com.wordnext.app.model

import java.time.LocalDate
import java.util.UUID
import kotlin.random.Random

enum class Mode { TODAY, DUE, SPECIAL, MISTAKES }

data class Progress(
    val level: Int = 0,
    val due: LocalDate? = null,
    val scheduled: LocalDate? = null,
    val mistakeId: String? = null,
    val streak: Int = 0,
    val lastQuestion: String? = null
)

data class Attempt(
    val id: String,
    val session: String,
    val mode: Mode,
    val senseId: String,
    val questionId: String?,
    val kind: Kind,
    val correct: Boolean,
    val day: LocalDate,
    val time: Long,
    val choice: String?
)

object Scheduler {
    val intervals = listOf(1, 1, 2, 4, 7, 15, 30, 60)

    fun setLevel(state: Progress, level: Int, today: LocalDate): Progress {
        require(level in intervals.indices)
        return state.copy(level = level, due = today.plusDays(intervals[level].toLong()), scheduled = today)
    }

    fun after(current: Progress, attempt: Attempt): Progress {
        var state = current
        if (attempt.kind != Kind.FLASH) {
            state = when {
                !attempt.correct -> current.copy(mistakeId = requireNotNull(attempt.questionId), streak = 0)
                current.mistakeId == null -> current
                current.streak == 0 -> current.copy(streak = 1)
                else -> current.copy(mistakeId = null, streak = 0)
            }
        }
        if (attempt.mode != Mode.TODAY && attempt.mode != Mode.DUE) return state
        val alreadyScheduled = state.scheduled == attempt.day
        if (attempt.correct && alreadyScheduled) return state
        val updated = if (attempt.correct) {
            setLevel(state, (state.level + 1).coerceAtMost(intervals.lastIndex), attempt.day)
        } else {
            // A second scheduled answer on the same day can undo only one level.
            val level = if (alreadyScheduled) (state.level - 1).coerceAtLeast(0) else 0
            state.copy(level = level, due = attempt.day.plusDays(1), scheduled = attempt.day)
        }
        return updated.copy(lastQuestion = attempt.questionId)
    }
}

data class Card(
    val sense: Sense,
    val question: Question?,
    val choices: List<String>,
    val attemptId: String = UUID.randomUUID().toString()
) {
    val kind get() = question?.type ?: Kind.FLASH
}

data class DayCount(val day: LocalDate, val total: Int, val objective: Int, val correct: Int)

data class Learning(
    val progress: Map<String, Progress>,
    val favorites: Set<String>,
    val week: List<DayCount>
) {
    val total get() = week.sumOf { it.total }
    val objective get() = week.sumOf { it.objective }
    val correct get() = week.sumOf { it.correct }
}

class Planner(private val catalog: Catalog, private val random: Random = Random.Default) {
    // Interleave new meanings across words so a fresh round starts with a wider vocabulary.
    private val order = catalog.words.flatMap { word -> word.senses.withIndex() }
        .sortedBy { it.index }.map { it.value }

    fun due(states: Map<String, Progress>, date: LocalDate): List<Sense> =
        order.filter { sense -> states[sense.id]?.due?.let { it <= date } == true }
            .sortedBy { states[it.id]?.due }

    fun newSenses(states: Map<String, Progress>) = order.filter { states[it.id]?.due == null }

    fun nextDate(states: Map<String, Progress>) = order.mapNotNull { states[it.id]?.due }.minOrNull()

    fun mistakes(states: Map<String, Progress>) =
        order.filter { states[it.id]?.mistakeId != null }

    fun plan(
        mode: Mode,
        states: Map<String, Progress>,
        date: LocalDate,
        special: Kind? = null,
        only: String? = null,
        limit: Int = 10
    ): List<Card> {
        val pool = when (mode) {
            Mode.TODAY -> due(states, date) + newSenses(states)
            Mode.DUE -> due(states, date)
            Mode.MISTAKES -> mistakes(states).filter { only == null || only == it.id }
            Mode.SPECIAL -> {
                requireNotNull(special)
                order.filter { sense ->
                    special == Kind.FLASH || catalog.bySense[sense.id].orEmpty().any { it.type == special }
                }.shuffled(random)
            }
        }
        val counts = mutableMapOf<Kind, Int>()
        return pool.take(limit).map { sense ->
            val state = states[sense.id]
            val candidates = catalog.bySense.getValue(sense.id)
            val question = when (mode) {
                Mode.SPECIAL -> candidates.filter { it.type == special }.randomOrNull(random)
                Mode.MISTAKES -> requireNotNull(catalog.forMistake(sense.id, state?.mistakeId))
                else -> mixed(sense, candidates, state, counts)
            }
            val card = Card(sense, question, question?.options.orEmpty().shuffled(random))
            counts[card.kind] = counts.getOrDefault(card.kind, 0) + 1
            card
        }
    }

    private fun mixed(
        sense: Sense, candidates: List<Question>, state: Progress?, counts: Map<Kind, Int>
    ): Question? {
        if (sense.rare && state?.due == null) return candidates.first { it.type == Kind.MEANING }
        val available = candidates.filter { it.id != state?.lastQuestion }
        val types = available.map { it.type }.distinct().toMutableList()
        if (state?.due == null || state.lastQuestion != null) types.add(Kind.FLASH)
        val kind = types.minByOrNull { counts.getOrDefault(it, 0) } ?: Kind.MEANING
        return available.filter { it.type == kind }.randomOrNull(random)
    }
}
