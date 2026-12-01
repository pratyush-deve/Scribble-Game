package com.pratyush.scribble.feature.game.ml

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pratyush.scribble.core.designsystem.theme.DarkSurfaceElevated
import com.pratyush.scribble.core.designsystem.theme.TextPrimary
import com.pratyush.scribble.core.designsystem.theme.TextSecondary
import com.pratyush.scribble.core.designsystem.theme.VibrantCyan
import com.pratyush.scribble.core.designsystem.theme.VibrantViolet
import com.pratyush.scribble.core.model.DrawingStroke
import com.pratyush.scribble.core.model.DrawingTool
import com.pratyush.scribble.core.ui.insets.ScribbleScreenContainer
import com.pratyush.scribble.feature.game.presentation.component.DrawingToolBar
import com.pratyush.scribble.feature.game.presentation.component.ScribbleDrawingCanvas
import com.pratyush.scribble.feature.game.presentation.state.DrawingCanvasState
import java.util.Locale

@Composable
fun DebugRecognitionScreen(
    uiState: DebugRecognitionUiState,
    canvasState: DrawingCanvasState,
    onNavigateBack: () -> Unit,
    onTargetWordSelected: (String) -> Unit,
    onStrokeCompleted: (DrawingStroke) -> Unit,
    onEraserDragSegment: (Float, Float, Float, Float, Float) -> Unit,
    onEraserGestureCompleted: () -> Unit,
    onToolSelected: (DrawingTool) -> Unit,
    onColorSelected: (Color) -> Unit,
    onStrokeWidthSelected: (Float) -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onRecognizeClicked: () -> Unit,
    modifier: Modifier = Modifier
) {
    ScribbleScreenContainer(
        modifier = modifier,
        applyStatusBarInset = true,
        applyNavigationBarInset = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Text(
                    text = "AI Recognition PoC (Debug)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                uiState.targetWords.forEach { word ->
                    FilterChip(
                        selected = word == uiState.selectedTargetWord,
                        onClick = { onTargetWordSelected(word) },
                        label = { Text(word.uppercase()) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            ScribbleDrawingCanvas(
                strokes = canvasState.strokes,
                isEditable = true,
                onStrokeCompleted = onStrokeCompleted,
                onEraserDragSegment = onEraserDragSegment,
                onEraserGestureCompleted = onEraserGestureCompleted,
                currentColor = canvasState.currentColor,
                currentStrokeWidth = canvasState.currentStrokeWidth,
                currentTool = canvasState.currentTool,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )

            Spacer(modifier = Modifier.height(8.dp))

            DrawingToolBar(
                selectedTool = canvasState.currentTool,
                onToolSelected = onToolSelected,
                selectedColor = canvasState.currentColor,
                onColorSelected = onColorSelected,
                currentStrokeWidth = canvasState.currentStrokeWidth,
                onStrokeWidthSelected = onStrokeWidthSelected,
                canUndo = canvasState.canUndo,
                onUndo = onUndo,
                onClear = onClear
            )

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = onRecognizeClicked,
                enabled = !uiState.isModelLoading && !uiState.isRunningInference,
                colors = ButtonDefaults.buttonColors(containerColor = VibrantViolet),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (uiState.isModelLoading || uiState.isRunningInference) {
                    CircularProgressIndicator(
                        color = TextPrimary,
                        modifier = Modifier.height(18.dp).width(18.dp),
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = when {
                        uiState.isModelLoading -> "Loading Model..."
                        uiState.isRunningInference -> "Analyzing..."
                        else -> "Recognize Drawing (${uiState.selectedTargetWord.uppercase()})"
                    }
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = DarkSurfaceElevated,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    uiState.errorMessage?.let { error ->
                        Text(text = error, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodySmall)
                    }
                    if (uiState.predictions.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Top-5 Predictions",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondary
                            )
                            uiState.inferenceTimeMs?.let { ms ->
                                Text(
                                    text = "${ms} ms",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = VibrantCyan
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        uiState.predictions.forEachIndexed { index, pred ->
                            val isTarget = pred.label.equals(uiState.selectedTargetWord, ignoreCase = true)
                            val pct = String.format(Locale.US, "%.1f%%", pred.confidence * 100f)
                            val highlightGreen = Color(0xFF4CAF50)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isTarget) highlightGreen.copy(alpha = 0.15f) else Color.Transparent,
                                        RoundedCornerShape(6.dp)
                                    )
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${index + 1}. ${pred.label}",
                                    color = if (isTarget) highlightGreen else TextPrimary,
                                    fontWeight = if (isTarget) FontWeight.Bold else FontWeight.Normal,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Text(
                                    text = pct,
                                    color = if (isTarget) highlightGreen else VibrantCyan,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    } else if (uiState.errorMessage == null) {
                        Text(
                            text = "Draw a doodle above and tap Recognize Drawing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }
    }
}
