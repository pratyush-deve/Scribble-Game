package com.pratyush.scribble.feature.game.practice

import com.pratyush.scribble.core.model.PracticeEvaluationResult
import com.pratyush.scribble.core.model.WordBankEntry

data class PracticeUiState(
    val currentEntry: WordBankEntry,
    val attemptsOnCurrentWord: Int = 0,
    val bestScoreOnCurrentWord: Int? = null,
    val isModelInitializing: Boolean = false,
    val isEvaluating: Boolean = false,
    val evaluationResult: PracticeEvaluationResult? = null,
    val isResultSheetVisible: Boolean = false,
    val errorMessage: String? = null
)
