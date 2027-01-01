package com.wordnext.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.random.Random

class StudyTest {
    private val today = LocalDate.of(2025, 3, 10)
    private lateinit var catalog: Catalog
    private lateinit var planner: Planner

    @Before
    fun setUp() {
        catalog = Catalog.read(
            File("src/main/assets/words3500_pilot30.json").readText(),
            File("src/main/assets/questions.json").readText()
        )
        planner = Planner(catalog, Random(42))
    }

    private fun attempt(
        correct: Boolean,
        mode: Mode = Mode.TODAY,
        kind: Kind = Kind.MEANING,
        questionId: String? = "q-1",
        day: LocalDate = today
    ) = Attempt("a1", "s1", mode, "sense", questionId, kind, correct, day, 0L, null)

    // ---------- Scheduler ----------

    @Test
    fun intervalsCoverEightLevelsAndKeepMistakeState() {
        val days = listOf(1L, 1L, 2L, 4L, 7L, 15L, 30L, 60L)
        val base = Progress(level = 0, mistakeId = "m-0", streak = 1, lastQuestion = "q-0")
        days.forEachIndexed { level, days ->
            val state = Scheduler.setLevel(base, level, today)
            assertEquals(level, state.level)
            assertEquals(today.plusDays(days), state.due)
            assertEquals(today, state.scheduled)
            assertEquals("m-0", state.mistakeId)
            assertEquals(1, state.streak)
            assertEquals("q-0", state.lastQuestion)
        }
        assertTrue(runCatching { Scheduler.setLevel(base, 8, today) }.isFailure)
        assertTrue(runCatching { Scheduler.setLevel(base, -1, today) }.isFailure)
    }

    @Test
    fun topLevelStaysCappedAtSixtyDays() {
        val state = Progress(level = 7, due = today.minusDays(1), scheduled = today.minusDays(1))
        val next = Scheduler.after(state, attempt(correct = true))
        assertEquals(7, next.level)
        assertEquals(today.plusDays(60), next.due)
        assertEquals(today, next.scheduled)
        assertEquals("q-1", next.lastQuestion)
    }

    @Test
    fun firstWrongResetsLevelToZeroAndReviewsTomorrow() {
        val state = Progress(level = 5, due = today.minusDays(2), scheduled = today.minusDays(2))
        val next = Scheduler.after(state, attempt(correct = false))
        assertEquals(0, next.level)
        assertEquals(today.plusDays(1), next.due)
        assertEquals(today, next.scheduled)
        assertEquals("q-1", next.mistakeId)
        assertEquals(0, next.streak)
    }

    @Test
    fun sameDayUpgradeThenWrongDropsOnlyOneLevel() {
        val start = Progress(level = 2, due = today, scheduled = null)
        val upgraded = Scheduler.after(start, attempt(correct = true, questionId = "q-a"))
        assertEquals(3, upgraded.level)
        assertEquals(today.plusDays(4), upgraded.due)
        assertEquals(today, upgraded.scheduled)
        val downgraded = Scheduler.after(upgraded, attempt(correct = false, questionId = "q-b"))
        assertEquals(2, downgraded.level)
        assertEquals(today.plusDays(1), downgraded.due)
        assertEquals(today, downgraded.scheduled)
        assertEquals("q-b", downgraded.mistakeId)
        assertEquals(0, downgraded.streak)
    }

    @Test
    fun secondAnswerOnSameDayDoesNotUpgradeAgain() {
        val start = Progress(level = 1, due = today, scheduled = null)
        val first = Scheduler.after(start, attempt(correct = true, questionId = "q-a"))
        val second = Scheduler.after(first, attempt(correct = true, questionId = "q-b"))
        assertEquals(2, second.level)
        assertEquals(today.plusDays(2), second.due)
        assertEquals("q-a", second.lastQuestion)
        assertEquals(first, second)
    }

    @Test
    fun specialModeOnlyTracksMistakes() {
        val state = Progress(level = 3, due = today.plusDays(4), scheduled = today.minusDays(1), lastQuestion = "q-old")
        val wrong = Scheduler.after(state, attempt(correct = false, mode = Mode.SPECIAL, questionId = "q-new"))
        assertEquals(3, wrong.level)
        assertEquals(today.plusDays(4), wrong.due)
        assertEquals(today.minusDays(1), wrong.scheduled)
        assertEquals("q-new", wrong.mistakeId)
        assertEquals("q-old", wrong.lastQuestion)
        val right = Scheduler.after(wrong, attempt(correct = true, mode = Mode.SPECIAL, questionId = "q-ctx"))
        assertEquals(3, right.level)
        assertEquals("q-new", right.mistakeId)
        assertEquals(1, right.streak)
    }

    @Test
    fun mistakesModeNeverReschedules() {
        val state = Progress(level = 4, due = today, scheduled = today.minusDays(1), mistakeId = "q-1")
        val right = Scheduler.after(state, attempt(correct = true, mode = Mode.MISTAKES, questionId = "q-1"))
        assertEquals(4, right.level)
        assertEquals(today, right.due)
        assertEquals(today.minusDays(1), right.scheduled)
        assertEquals(1, right.streak)
        val wrong = Scheduler.after(state, attempt(correct = false, mode = Mode.MISTAKES, questionId = "q-2"))
        assertEquals(4, wrong.level)
        assertEquals(today, wrong.due)
        assertEquals(today.minusDays(1), wrong.scheduled)
        assertEquals("q-2", wrong.mistakeId)
    }

    @Test
    fun mistakeKeepsLatestQuestionAndTwoCorrectsClearIt() {
        val start = Progress(level = 2, due = today.plusDays(2))
        val wrong = Scheduler.after(start, attempt(correct = false, mode = Mode.SPECIAL, questionId = "q-1"))
        val wrongAgain = Scheduler.after(wrong, attempt(correct = false, mode = Mode.SPECIAL, questionId = "q-2"))
        assertEquals("q-2", wrongAgain.mistakeId)
        assertEquals(0, wrongAgain.streak)
        val once = Scheduler.after(wrongAgain, attempt(correct = true, mode = Mode.SPECIAL, questionId = "q-3"))
        assertEquals("q-2", once.mistakeId)
        assertEquals(1, once.streak)
        val reset = Scheduler.after(once, attempt(correct = false, mode = Mode.SPECIAL, questionId = "q-4"))
        assertEquals("q-4", reset.mistakeId)
        assertEquals(0, reset.streak)
        val cleared = Scheduler.after(once, attempt(correct = true, mode = Mode.SPECIAL, questionId = "q-3"))
        assertNull(cleared.mistakeId)
        assertEquals(0, cleared.streak)
    }

    @Test
    fun flashCardsLeaveMistakeStateAlone() {
        val state = Progress(level = 3, due = today.plusDays(4), mistakeId = "q-1", streak = 1, lastQuestion = "q-1")
        val wrong = attempt(correct = false, mode = Mode.SPECIAL, kind = Kind.FLASH, questionId = null)
        val right = attempt(correct = true, mode = Mode.SPECIAL, kind = Kind.FLASH, questionId = null)
        assertEquals(state, Scheduler.after(state, wrong))
        assertEquals(state, Scheduler.after(state, right))
        val scheduled = Scheduler.after(
            Progress(level = 2, due = today, mistakeId = "q-1", streak = 1),
            attempt(correct = true, mode = Mode.TODAY, kind = Kind.FLASH, questionId = null)
        )
        assertEquals(3, scheduled.level)
        assertEquals("q-1", scheduled.mistakeId)
        assertEquals(1, scheduled.streak)
    }

    // ---------- Planner over the real catalog ----------

    @Test
    fun catalogHasNinetySensesWithAnswerableQuestions() {
        assertEquals(90, catalog.senses.size)
        catalog.senses.forEach { sense ->
            val questions = catalog.bySense.getValue(sense.id)
            assertTrue(sense.id, questions.any { it.type == Kind.MEANING })
            assertTrue(sense.id, questions.all { it.senseId == sense.id })
        }
        assertEquals(listOf(Kind.FLASH, Kind.MEANING, Kind.LISTENING), catalog.practiceKinds)
        assertEquals(90, catalog.questions.count { it.type == Kind.MEANING })
        assertEquals(19, catalog.questions.count { it.type == Kind.LISTENING })
        val dictionaryDefinitions = catalog.senses.map { it.definition }.toSet()
        catalog.questions.forEach { question ->
            val sense = catalog.sensesById.getValue(question.senseId)
            assertEquals(sense.example, question.prompt)
            assertEquals(sense.definition, question.correct)
            assertTrue(question.options.all { it in dictionaryDefinitions })
        }
    }

    @Test
    fun dueComesFirstByDateThenUnseenMeaningsFillIn() {
        val senses = catalog.senses
        val states = mapOf(
            senses[3].id to Progress(level = 2, due = today.minusDays(3), scheduled = today.minusDays(3)),
            senses[11].id to Progress(level = 0, due = today.minusDays(1), scheduled = today.minusDays(2)),
            senses[7].id to Progress(level = 1, due = today, scheduled = today.minusDays(1)),
            senses[20].id to Progress(level = 4, due = today.plusDays(6), scheduled = today)
        )
        val due = planner.due(states, today)
        assertEquals(listOf(senses[3], senses[11], senses[7]), due)
        val unseen = planner.newSenses(states)
        assertEquals(catalog.senses.size - 4, unseen.size)
        assertTrue(unseen.none { it.id in states })
        val cards = planner.plan(Mode.TODAY, states, today, limit = 5)
        assertEquals(due + unseen.take(2), cards.map { it.sense })
        assertEquals(5, cards.map { it.sense.id }.distinct().size)
        assertEquals(listOf(senses[3], senses[11]), planner.plan(Mode.TODAY, states, today, limit = 2).map { it.sense })
    }

    @Test
    fun emptyPoolsAndTightLimits() {
        assertTrue(planner.plan(Mode.DUE, emptyMap(), today).isEmpty())
        assertTrue(planner.plan(Mode.MISTAKES, emptyMap(), today).isEmpty())
        val future = mapOf(catalog.senses[1].id to Progress(level = 1, due = today.plusDays(5), scheduled = today))
        assertTrue(planner.plan(Mode.DUE, future, today).isEmpty())
        assertTrue(planner.plan(Mode.MISTAKES, future, today).isEmpty())
        assertEquals(3, planner.plan(Mode.TODAY, emptyMap(), today, limit = 3).size)
        assertEquals(2, planner.plan(Mode.TODAY, emptyMap(), today, limit = 2).size)
        assertEquals(catalog.senses.size, planner.plan(Mode.TODAY, emptyMap(), today, limit = 1000).size)
        val twoDue = mapOf(
            catalog.senses[0].id to Progress(due = today.minusDays(1)),
            catalog.senses[2].id to Progress(due = today)
        )
        assertEquals(2, planner.plan(Mode.DUE, twoDue, today, limit = 10).size)
    }

    @Test
    fun specialModeServesOnlyTheRequestedKind() {
        Kind.values().forEach { kind ->
            val pool = catalog.senses.filter { sense ->
                kind == Kind.FLASH || catalog.bySense.getValue(sense.id).any { it.type == kind }
            }
            val cards = planner.plan(Mode.SPECIAL, emptyMap(), today, special = kind, limit = 6)
            assertEquals(pool.size.coerceAtMost(6), cards.size)
            assertTrue(cards.all { it.kind == kind })
            cards.forEach { card ->
                if (kind == Kind.FLASH) {
                    assertNull(card.question)
                    assertTrue(card.choices.isEmpty())
                } else {
                    assertEquals(kind, card.question?.type)
                    assertEquals(card.sense.id, card.question?.senseId)
                    assertEquals(card.question?.options?.toSet(), card.choices.toSet())
                }
            }
        }
    }

    @Test
    fun mistakeModeListsOnlyMarkedSenses() {
        val senses = catalog.senses
        val states = mapOf(
            senses[5].id to Progress(level = 1, due = today, scheduled = today.minusDays(1), mistakeId = "q-a"),
            senses[9].id to Progress(level = 0, due = null, mistakeId = "q-b", streak = 1),
            senses[13].id to Progress(level = 2, due = today.minusDays(1), scheduled = today.minusDays(1))
        )
        assertEquals(listOf(senses[5], senses[9]), planner.mistakes(states))
        val cards = planner.plan(Mode.MISTAKES, states, today, limit = 10)
        assertEquals(listOf(senses[5], senses[9]), cards.map { it.sense })
        assertTrue(cards.all { it.kind == Kind.MEANING })
        assertEquals(listOf(senses[9]), planner.plan(Mode.MISTAKES, states, today, only = senses[9].id).map { it.sense })
        assertTrue(planner.plan(Mode.MISTAKES, states, today, only = senses[13].id).isEmpty())
    }

    @Test
    fun mistakeQuestionFallsBackToMeaning() {
        val sense = catalog.senses.first()
        val own = catalog.bySense.getValue(sense.id).last()
        assertEquals(own, catalog.forMistake(sense.id, own.id))
        val other = catalog.questions.first { it.senseId != sense.id }
        val fallback = catalog.forMistake(sense.id, other.id)
        assertEquals(Kind.MEANING, fallback?.type)
        assertEquals(sense.id, fallback?.senseId)
        assertEquals(Kind.MEANING, catalog.forMistake(sense.id, null)?.type)
        assertEquals(Kind.MEANING, catalog.forMistake(sense.id, sense.id + "-C1")?.type)
        assertEquals(Kind.MEANING, catalog.forMistake(sense.id, sense.id + "-K1")?.type)
        val recent = mapOf(sense.id to Progress(level = 2, due = today, mistakeId = own.id, lastQuestion = own.id))
        assertEquals(own, planner.plan(Mode.MISTAKES, recent, today).single().question)
        val stale = mapOf(sense.id to Progress(level = 2, due = today, mistakeId = other.id, lastQuestion = other.id))
        assertEquals(fallback, planner.plan(Mode.MISTAKES, stale, today).single().question)
    }
}
