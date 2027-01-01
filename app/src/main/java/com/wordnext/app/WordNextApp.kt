package com.wordnext.app

import android.app.Application
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wordnext.app.data.StudyStore
import com.wordnext.app.model.*
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WordNextApp : Application()

data class Result(val card: Card, val correct: Boolean, val choice: String?)

data class Round(
    val mode: Mode,
    val cards: List<Card>,
    val id: String = UUID.randomUUID().toString(),
    val index: Int = 0,
    val results: List<Result> = emptyList(),
    val skipped: Int = 0,
    val feedback: Result? = null,
    val flipped: Boolean = false,
    val fromMistake: Boolean = false
) {
    val card get() = cards.getOrNull(index)
}

enum class Playback { IDLE, PLAYING, FAILED }

class WordNextModel(private val app: Application) : AndroidViewModel(app) {
    private val store = StudyStore(app)
    private val preferences = app.getSharedPreferences("study-settings", 0)
    private var media: MediaPlayer? = null
    var catalog by mutableStateOf<Catalog?>(null)
        private set
    var learning by mutableStateOf<Learning?>(null)
        private set
    var round by mutableStateOf<Round?>(null)
        private set
    var day by mutableStateOf(LocalDate.now())
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var chinese by mutableStateOf(preferences.getBoolean("chinese", false))
        private set
    var playback by mutableStateOf(Playback.IDLE)
        private set

    init { refresh() }

    fun planner() = Planner(requireNotNull(catalog))

    fun refresh() = update("无法读取学习数据") {
        val today = LocalDate.now()
        val loaded = catalog ?: withContext(Dispatchers.IO) {
            fun read(name: String) = app.assets.open(name).bufferedReader().use { it.readText() }
            Catalog.read(read("words3500_pilot30.json"), read("questions.json"))
        }
        learning = withContext(Dispatchers.IO) { store.load(today) }
        catalog = loaded
        day = today
    }

    fun start(mode: Mode, kind: Kind? = null, senseId: String? = null) {
        val states = learning?.progress ?: return
        val cards = planner().plan(mode, states, day, kind, senseId)
        if (cards.isNotEmpty()) round = Round(mode, cards, fromMistake = senseId != null)
    }

    fun flip() { round = round?.copy(flipped = true) }

    fun answer(choice: String? = null, remembered: Boolean = false) {
        val current = round ?: return
        val card = current.card ?: return
        if (current.feedback != null) return
        val correct = card.question?.let { it.correct == choice } ?: remembered
        val result = Result(card, correct, choice)
        update("无法保存本次作答，请重试") {
            val today = LocalDate.now()
            val attempt = Attempt(card.attemptId, current.id, current.mode, card.sense.id, card.question?.id,
                card.kind, correct, today, System.currentTimeMillis(), choice)
            learning = withContext(Dispatchers.IO) {
                store.record(attempt)
                store.load(today)
            }
            day = today
            val results = current.results + result
            round = if (card.kind == Kind.FLASH) {
                current.copy(index = current.index + 1, results = results, flipped = false)
            } else current.copy(results = results, feedback = result)
        }
    }

    fun next(skip: Boolean = false) {
        val current = round ?: return
        stopAudio()
        round = current.copy(index = current.index + 1, feedback = null, flipped = false,
            skipped = current.skipped + if (skip) 1 else 0)
    }

    fun closeRound() {
        if (busy) return
        stopAudio()
        round = null
    }

    fun favorite(word: Word) = update("无法更新收藏") {
        val today = LocalDate.now()
        val added = word.id !in requireNotNull(learning).favorites
        learning = withContext(Dispatchers.IO) {
            store.setFavorite(word.id, added)
            store.load(today)
        }
        day = today
    }

    fun setLevel(sense: Sense, level: Int) = update("无法更新掌握等级") {
        val today = LocalDate.now()
        learning = withContext(Dispatchers.IO) {
            store.setLevel(sense.id, level, today)
            store.load(today)
        }
        day = today
    }

    fun changeChinesePreference(value: Boolean) {
        chinese = value
        preferences.edit().putBoolean("chinese", value).apply()
    }

    fun clearError() { error = null }

    fun play(path: String) {
        stopAudio()
        val player = MediaPlayer()
        media = player
        try {
            app.assets.openFd(path).use { player.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            player.setOnPreparedListener { if (media === it) it.start() }
            player.setOnCompletionListener { if (media === it) stopAudio() }
            player.setOnErrorListener { failed, _, _ ->
                if (media === failed) stopAudio(Playback.FAILED)
                true
            }
            playback = Playback.PLAYING
            player.prepareAsync()
        } catch (_: Exception) {
            stopAudio(Playback.FAILED)
        }
    }

    fun stopAudio(state: Playback = Playback.IDLE) {
        media?.release()
        media = null
        playback = state
    }

    private fun update(message: String, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                block()
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (failure: Exception) {
                android.util.Log.e("WordNext", message, failure)
                error = message
            } finally {
                busy = false
            }
        }
    }

    override fun onCleared() {
        stopAudio()
    }
}
