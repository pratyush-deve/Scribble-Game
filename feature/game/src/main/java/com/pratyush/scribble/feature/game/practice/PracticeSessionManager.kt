package com.pratyush.scribble.feature.game.practice

import com.pratyush.scribble.core.model.DefaultWordBankDataSource
import com.pratyush.scribble.core.model.WordBankDataSource
import com.pratyush.scribble.core.model.WordBankEntry
import kotlin.random.Random

/**
 * Manages word selection and per-word session state for Practice Mode.
 * Uses [WordBankDataSource.getPracticeEntries] so the 480-word bank remains
 * the single source of truth.
 */
class PracticeSessionManager(
    wordBankDataSource: WordBankDataSource = DefaultWordBankDataSource()
) {
    private val supportedPool: List<WordBankEntry> = wordBankDataSource.getPracticeEntries()

    var currentEntry: WordBankEntry? = null
        private set

    var attemptsOnCurrentWord: Int = 0
        private set

    var bestScoreOnCurrentWord: Int? = null
        private set

    fun startOrGetCurrent(): WordBankEntry {
        return currentEntry ?: nextWord()
    }

    fun nextWord(): WordBankEntry {
        require(supportedPool.isNotEmpty()) {
            "No Quick, Draw! supported entries available in WordBankDataSource"
        }

        val selected = synchronized(historyLock) {
            val previousId = currentEntry?.id ?: lastWordId
            var candidates = supportedPool.filter { it.id !in recentIds && it.id != previousId }

            if (candidates.isEmpty()) {
                recentIds.clear()
                if (previousId != null && supportedPool.size > 1) {
                    recentIds.addLast(previousId)
                }
                candidates = supportedPool.filter { it.id != previousId }.ifEmpty { supportedPool }
            }

            val pick = candidates[Random(System.nanoTime()).nextInt(candidates.size)]
            lastWordId = pick.id
            recentIds.addLast(pick.id)
            if (recentIds.size > MAX_RECENT_HISTORY) {
                recentIds.removeFirst()
            }
            pick
        }

        currentEntry = selected
        attemptsOnCurrentWord = 0
        bestScoreOnCurrentWord = null

        return selected
    }

    fun recordAttempt(scorePercent: Int) {
        attemptsOnCurrentWord += 1
        val currentBest = bestScoreOnCurrentWord
        if (currentBest == null || scorePercent > currentBest) {
            bestScoreOnCurrentWord = scorePercent
        }
    }

    companion object {
        private const val MAX_RECENT_HISTORY = 30
        private val historyLock = Any()
        private val recentIds = ArrayDeque<String>()
        private var lastWordId: String? = null
    }
}
