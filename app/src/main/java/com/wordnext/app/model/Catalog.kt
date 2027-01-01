package com.wordnext.app.model

import org.json.JSONArray
import org.json.JSONObject

data class Phrase(val text: String, val meaning: String, val example: String, val chinese: String)
data class Word(val id: String, val text: String, val senses: List<Sense>, val phrases: List<Phrase>, val forms: Set<String> = emptySet())

data class Sense(
    val id: String,
    val wordId: String,
    val word: String,
    val part: String,
    val definition: String,
    val chinese: String,
    val example: String,
    val translation: String,
    val note: String,
    val rare: Boolean
)

enum class Kind { FLASH, MEANING, CONTEXT, COLLOCATION, LISTENING }

data class Question(
    val id: String,
    val senseId: String,
    val type: Kind,
    val prompt: String,
    val target: String,
    val options: List<String>,
    val answer: Int,
    val explanation: String,
    val audio: String?
) {
    val correct get() = options[answer]
    val sentence get() = prompt.replace("____", correct)
}

class Catalog(val words: List<Word>, val questions: List<Question>) {
    val senses = words.flatMap { it.senses }
    val sensesById = senses.associateBy { it.id }
    val wordsById = words.associateBy { it.id }
    val questionsById = questions.associateBy { it.id }
    val bySense = questions.groupBy { it.senseId }
    val practiceKinds = listOf(Kind.FLASH) + questions.map { it.type }.distinct().sorted()
    private val byHeadword = words.associateBy { it.text.lowercase() }
    private val byForm = words.flatMap { word -> word.forms.map { it.lowercase() to word } }
        .groupBy({ it.first }, { it.second })
    private val byDefinition = senses.groupBy { it.definition }

    fun findWord(token: String): Word? = token.lowercase().let { key ->
        byHeadword[key] ?: byForm[key]?.distinctBy { it.id }?.singleOrNull()
    }

    fun choiceTranslation(question: Question, choice: String): String? =
        (if (choice == question.correct) sensesById[question.senseId] else byDefinition[choice]?.singleOrNull())
            ?.chinese?.takeIf { it.isNotBlank() }

    init {
        require(senses.isNotEmpty() && sensesById.size == senses.size && wordsById.size == words.size)
        require(questions.size == questionsById.size)
        require(senses.all { sense -> bySense[sense.id].orEmpty().any { it.type == Kind.MEANING } })
        questions.forEach { q ->
            require(q.type != Kind.FLASH && q.senseId in sensesById) { q.id }
            require(q.options.size == 4 && q.options.distinct().size == 4 && q.answer in q.options.indices) { q.id }
            require(q.type != Kind.LISTENING || !q.audio.isNullOrBlank()) { q.id }
        }
    }

    fun forMistake(senseId: String, lastQuestionId: String?): Question? {
        val last = questionsById[lastQuestionId]
        return last?.takeIf { it.senseId == senseId }
            ?: bySense[senseId]?.firstOrNull { it.type == Kind.MEANING }
    }

    companion object {
        fun read(wordJson: String, questionJson: String): Catalog {
            val words = JSONArray(wordJson).objects { entry ->
                val id = entry.getString("word_id")
                val word = entry.getString("word")
                val senses = entry.getJSONArray("senses").objects { sense ->
                    val example = sense.getJSONArray("examples").getJSONObject(0)
                    Sense(
                        sense.getString("sense_id"), id, word, sense.getString("part_of_speech"),
                        sense.getString("definition_en"), sense.optString("definition_zh"),
                        example.getString("example_en"), example.optString("example_zh"),
                        sense.optString("usage_note"), sense.optString("sense_type") == "rare"
                    )
                }
                val phrases = entry.optJSONArray("phrases")?.objects { phrase ->
                    Phrase(phrase.getString("phrase_en"), phrase.getString("definition_en"),
                        phrase.getString("example_en"), phrase.optString("definition_zh"))
                }.orEmpty()
                val forms = entry.optJSONObject("forms")?.let { values ->
                    values.keys().asSequence().filterNot(values::isNull)
                        .flatMap { values.optString(it).split('/').asSequence() }
                        .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                }.orEmpty()
                Word(id, word, senses, phrases, forms)
            }
            val questions = JSONArray(questionJson).objects { row ->
                val options = row.getJSONArray("options")
                Question(
                    row.getString("id"), row.getString("senseId"), Kind.valueOf(row.getString("type")),
                    row.getString("prompt"), row.optString("target"),
                    List(options.length()) { options.getString(it) },
                    row.getInt("answer"), row.getString("explanation"), row.optString("audio").ifBlank { null }
                )
            }
            return Catalog(words, questions)
        }

        private fun <T> JSONArray.objects(read: (JSONObject) -> T): List<T> =
            List(length()) { read(getJSONObject(it)) }
    }
}
