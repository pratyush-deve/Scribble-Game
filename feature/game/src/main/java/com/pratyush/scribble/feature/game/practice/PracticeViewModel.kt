package com.pratyush.scribble.feature.game.practice

import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pratyush.scribble.core.model.DefaultWordBankDataSource
import com.pratyush.scribble.core.model.DrawingStroke
import com.pratyush.scribble.core.model.DrawingTool
import com.pratyush.scribble.core.model.PracticeScoringEngine
import com.pratyush.scribble.core.model.StrokeGeometry
import com.pratyush.scribble.feature.game.ml.DrawingRecognitionEngine
import com.pratyush.scribble.feature.game.ml.StrokeBitmapRenderer
import com.pratyush.scribble.feature.game.presentation.state.DrawingCanvasState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class PracticeViewModel(
    private val recognitionEngine: DrawingRecognitionEngine,
    private val sessionManager: PracticeSessionManager = PracticeSessionManager(DefaultWordBankDataSource())
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        PracticeUiState(currentEntry = sessionManager.startOrGetCurrent())
    )
    val uiState: StateFlow<PracticeUiState> = _uiState.asStateFlow()

    private val _canvasState = MutableStateFlow(DrawingCanvasState())
    val canvasState: StateFlow<DrawingCanvasState> = _canvasState.asStateFlow()

    private val undoHistory = mutableListOf<List<DrawingStroke>>()
    private var preEraserGestureSnapshot: List<DrawingStroke>? = null
    private var evaluationJob: Job? = null

    init {
        if (!recognitionEngine.isInitialized) {
            viewModelScope.launch {
                _uiState.update { it.copy(isModelInitializing = true, errorMessage = null) }
                try {
                    recognitionEngine.initialize()
                    _uiState.update { it.copy(isModelInitializing = false) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    _uiState.update {
                        it.copy(
                            isModelInitializing = false,
                            errorMessage = "Could not load AI model. Please try again."
                        )
                    }
                }
            }
        }
    }

    fun onStrokeCompleted(stroke: DrawingStroke) {
        val current = _canvasState.value.strokes
        undoHistory.add(current)
        _canvasState.update { it.copy(strokes = current + stroke, canUndo = true) }
        if (_uiState.value.errorMessage != null) {
            _uiState.update { it.copy(errorMessage = null) }
        }
    }

    fun onEraserDragSegment(p1x: Float, p1y: Float, p2x: Float, p2y: Float, radius: Float) {
        val current = _canvasState.value.strokes
        if (preEraserGestureSnapshot == null) {
            preEraserGestureSnapshot = current
        }
        val erasedIds = StrokeGeometry.findIntersectedStrokeIds(
            existingStrokes = current,
            p1x = p1x,
            p1y = p1y,
            p2x = p2x,
            p2y = p2y,
            eraserRadius = radius
        )
        if (erasedIds.isNotEmpty()) {
            val surviving = current.filterNot { it.id in erasedIds }
            _canvasState.update { it.copy(strokes = surviving, canUndo = true) }
        }
    }

    fun onEraserGestureCompleted() {
        preEraserGestureSnapshot?.let { snapshot ->
            if (snapshot != _canvasState.value.strokes) {
                undoHistory.add(snapshot)
            }
        }
        preEraserGestureSnapshot = null
        _canvasState.update { it.copy(canUndo = undoHistory.isNotEmpty()) }
    }

    fun onUndoClicked() {
        if (undoHistory.isNotEmpty()) {
            val previous = undoHistory.removeAt(undoHistory.lastIndex)
            _canvasState.update {
                it.copy(strokes = previous, canUndo = undoHistory.isNotEmpty())
            }
        }
    }

    fun onClearClicked() {
        if (_canvasState.value.strokes.isNotEmpty()) {
            undoHistory.add(_canvasState.value.strokes)
        }
        _canvasState.update { it.copy(strokes = emptyList(), canUndo = undoHistory.isNotEmpty()) }
        _uiState.update {
            it.copy(
                evaluationResult = null,
                isResultSheetVisible = false,
                errorMessage = null
            )
        }
    }

    fun onToolSelected(tool: DrawingTool) {
        _canvasState.update { it.copy(currentTool = tool) }
    }

    fun onColorSelected(color: Color) {
        _canvasState.update { it.copy(currentColor = color) }
    }

    fun onStrokeWidthSelected(width: Float) {
        _canvasState.update { it.copy(currentStrokeWidth = width) }
    }

    fun onCheckDrawingClicked() {
        val state = _uiState.value
        if (state.isEvaluating || state.isModelInitializing) return

        val strokes = _canvasState.value.strokes
        if (strokes.none { it.tool == DrawingTool.PEN && it.points.isNotEmpty() }) {
            _uiState.update {
                it.copy(errorMessage = "Canvas is empty. Draw \"${state.currentEntry.word}\" first!")
            }
            return
        }
        if (!StrokeBitmapRenderer.hasMeaningfulDrawing(strokes)) {
            _uiState.update {
                it.copy(errorMessage = "Draw a bit more so the AI can see your sketch.")
            }
            return
        }

        val targetLabel = state.currentEntry.quickDrawLabel ?: return

        evaluationJob?.cancel()
        evaluationJob = viewModelScope.launch {
            _uiState.update { it.copy(isEvaluating = true, errorMessage = null) }
            try {
                val recognition = recognitionEngine.recognizeForTarget(
                    strokes = strokes,
                    targetLabel = targetLabel,
                    topK = 5
                )
                if (recognition == null || recognition.topPredictions.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isEvaluating = false,
                            errorMessage = "Could not evaluate drawing. Try drawing a clearer outline."
                        )
                    }
                    return@launch
                }

                val top1 = recognition.topPredictions.first()
                val secondBestProb = recognition.topPredictions
                    .firstOrNull { !it.label.equals(targetLabel, ignoreCase = true) }
                    ?.confidence ?: 0f

                val evaluation = PracticeScoringEngine.evaluate(
                    targetLabel = recognition.targetLabel,
                    targetProbability = recognition.targetProbability,
                    targetRank = recognition.targetRank,
                    top1Label = top1.label,
                    top1Probability = top1.confidence,
                    secondBestProbability = secondBestProb,
                    inferenceTimeMs = recognition.inferenceTimeMs
                )

                sessionManager.recordAttempt(evaluation.scorePercent)

                _uiState.update {
                    it.copy(
                        isEvaluating = false,
                        evaluationResult = evaluation,
                        isResultSheetVisible = true,
                        attemptsOnCurrentWord = sessionManager.attemptsOnCurrentWord,
                        bestScoreOnCurrentWord = sessionManager.bestScoreOnCurrentWord
                    )
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _uiState.update {
                    it.copy(
                        isEvaluating = false,
                        errorMessage = "AI evaluation failed: ${e.localizedMessage ?: "Unknown error"}"
                    )
                }
            }
        }
    }

    fun onDismissResultSheet() {
        _uiState.update { it.copy(isResultSheetVisible = false) }
    }

    fun onReopenResultSheet() {
        if (_uiState.value.evaluationResult != null) {
            _uiState.update { it.copy(isResultSheetVisible = true) }
        }
    }

    fun onRetryClicked() {
        if (_uiState.value.isEvaluating) return
        resetCanvasAndEvaluation(nextEntry = null)
    }

    fun onNextWordClicked() {
        if (_uiState.value.isEvaluating) return
        val next = sessionManager.nextWord()
        resetCanvasAndEvaluation(nextEntry = next, resetToolToPen = true)
    }

    fun onDismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun resetCanvasAndEvaluation(
        nextEntry: com.pratyush.scribble.core.model.WordBankEntry?,
        resetToolToPen: Boolean = false
    ) {
        undoHistory.clear()
        preEraserGestureSnapshot = null
        _canvasState.update { current ->
            current.copy(
                strokes = emptyList(),
                canUndo = false,
                currentTool = if (resetToolToPen) DrawingTool.PEN else current.currentTool
            )
        }
        _uiState.update { current ->
            current.copy(
                currentEntry = nextEntry ?: current.currentEntry,
                attemptsOnCurrentWord = sessionManager.attemptsOnCurrentWord,
                bestScoreOnCurrentWord = sessionManager.bestScoreOnCurrentWord,
                evaluationResult = null,
                isResultSheetVisible = false,
                errorMessage = null
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        evaluationJob?.cancel()
    }
}
