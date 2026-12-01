package com.pratyush.scribble.feature.game.ml

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pratyush.scribble.core.model.DrawingStroke
import com.pratyush.scribble.core.model.DrawingTool
import com.pratyush.scribble.core.model.StrokeGeometry
import com.pratyush.scribble.feature.game.presentation.state.DrawingCanvasState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DebugRecognitionUiState(
    val targetWords: List<String> = DEFAULT_TEST_WORDS,
    val selectedTargetWord: String = DEFAULT_TEST_WORDS.first(),
    val isModelLoading: Boolean = false,
    val isRunningInference: Boolean = false,
    val predictions: List<ClassPrediction> = emptyList(),
    val inferenceTimeMs: Long? = null,
    val errorMessage: String? = null
) {
    companion object {
        val DEFAULT_TEST_WORDS = listOf(
            "cat", "apple", "house", "car", "tree", "fish",
            "sun", "pizza", "elephant", "guitar", "airplane", "bicycle"
        )
    }
}

class DebugRecognitionViewModel(
    appContext: Context
) : ViewModel() {

    private val engine = DrawingRecognitionEngine(appContext)

    private val _uiState = MutableStateFlow(DebugRecognitionUiState())
    val uiState: StateFlow<DebugRecognitionUiState> = _uiState.asStateFlow()

    private val _canvasState = MutableStateFlow(DrawingCanvasState())
    val canvasState: StateFlow<DrawingCanvasState> = _canvasState.asStateFlow()

    private val undoHistory = mutableListOf<List<DrawingStroke>>()
    private var preEraserGestureSnapshot: List<DrawingStroke>? = null

    init {
        viewModelScope.launch {
            _uiState.update { it.copy(isModelLoading = true, errorMessage = null) }
            try {
                engine.initialize()
                _uiState.update { it.copy(isModelLoading = false) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isModelLoading = false,
                        errorMessage = "Model init failed: ${e.message}"
                    )
                }
            }
        }
    }

    fun onTargetWordSelected(word: String) {
        _uiState.update { it.copy(selectedTargetWord = word) }
    }

    fun onStrokeCompleted(stroke: DrawingStroke) {
        val current = _canvasState.value.strokes
        undoHistory.add(current)
        _canvasState.update { it.copy(strokes = current + stroke, canUndo = true) }
    }

    fun onEraserDragSegment(p1x: Float, p1y: Float, p2x: Float, p2y: Float, radius: Float) {
        val current = _canvasState.value.strokes
        if (preEraserGestureSnapshot == null) {
            preEraserGestureSnapshot = current
        }
        val erasedIds = StrokeGeometry.findIntersectedStrokeIds(
            existingStrokes = current,
            p1x = p1x, p1y = p1y,
            p2x = p2x, p2y = p2y,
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
        _uiState.update { it.copy(predictions = emptyList(), inferenceTimeMs = null, errorMessage = null) }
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

    fun onRecognizeClicked() {
        val strokes = _canvasState.value.strokes
        if (strokes.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Draw something first!", predictions = emptyList()) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningInference = true, errorMessage = null) }
            try {
                val result = engine.recognize(strokes, topK = 5)
                if (result.predictions.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isRunningInference = false,
                            errorMessage = "Drawing too small or empty",
                            predictions = emptyList()
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            isRunningInference = false,
                            predictions = result.predictions,
                            inferenceTimeMs = result.inferenceTimeMs
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isRunningInference = false,
                        errorMessage = "Inference error: ${e.message}"
                    )
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        engine.close()
    }
}
