package com.pratyush.scribble.feature.game.practice

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pratyush.scribble.core.designsystem.theme.DarkSurfaceElevated
import com.pratyush.scribble.core.designsystem.theme.DarkSurfaceVariant
import com.pratyush.scribble.core.designsystem.theme.TextPrimary
import com.pratyush.scribble.core.designsystem.theme.TextSecondary
import com.pratyush.scribble.core.designsystem.theme.VibrantAmber
import com.pratyush.scribble.core.designsystem.theme.VibrantCoral
import com.pratyush.scribble.core.designsystem.theme.VibrantCyan
import com.pratyush.scribble.core.designsystem.theme.VibrantViolet
import com.pratyush.scribble.core.model.DrawingStroke
import com.pratyush.scribble.core.model.DrawingTool
import com.pratyush.scribble.core.model.PracticeEvaluationResult
import com.pratyush.scribble.core.model.PracticeFeedbackCategory
import com.pratyush.scribble.core.ui.insets.ScribbleScreenContainer
import com.pratyush.scribble.feature.game.presentation.component.DrawingToolBar
import com.pratyush.scribble.feature.game.presentation.component.ScribbleDrawingCanvas
import com.pratyush.scribble.feature.game.presentation.state.DrawingCanvasState

private val FeedbackGreen = Color(0xFF4CAF50)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PracticeScreen(
    uiState: PracticeUiState,
    canvasState: DrawingCanvasState,
    onNavigateBack: () -> Unit,
    onStrokeCompleted: (DrawingStroke) -> Unit,
    onEraserDragSegment: (Float, Float, Float, Float, Float) -> Unit,
    onEraserGestureCompleted: () -> Unit,
    onToolSelected: (DrawingTool) -> Unit,
    onColorSelected: (Color) -> Unit,
    onStrokeWidthSelected: (Float) -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onCheckDrawingClicked: () -> Unit,
    onRetryClicked: () -> Unit,
    onNextWordClicked: () -> Unit,
    onDismissResultSheet: () -> Unit,
    onReopenResultSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val view = LocalView.current

    DisposableEffect(isLandscape, view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (controller != null && isLandscape) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.navigationBars())
        }
        onDispose {
            if (isLandscape) {
                controller?.show(WindowInsetsCompat.Type.navigationBars())
            }
        }
    }

    ScribbleScreenContainer(
        modifier = modifier,
        applyStatusBarInset = true,
        applyNavigationBarInset = !isLandscape
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            // Top Bar: Back, Practice badge, Target Word, Skip/Next
            PracticeTopBar(
                targetWord = uiState.currentEntry.word,
                category = uiState.currentEntry.category,
                bestScore = uiState.bestScoreOnCurrentWord,
                isBusy = uiState.isEvaluating,
                onNavigateBack = onNavigateBack,
                onNextWordClicked = onNextWordClicked
            )

            Spacer(modifier = Modifier.height(6.dp))

            if (isLandscape) {
                // Landscape: 75% Canvas (left) / 25% Scrollable Grid Controls + Bottom Submit (right)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ScribbleDrawingCanvas(
                        strokes = canvasState.strokes,
                        isEditable = !uiState.isEvaluating,
                        onStrokeCompleted = onStrokeCompleted,
                        onEraserDragSegment = onEraserDragSegment,
                        onEraserGestureCompleted = onEraserGestureCompleted,
                        currentColor = canvasState.currentColor,
                        currentStrokeWidth = canvasState.currentStrokeWidth,
                        currentTool = canvasState.currentTool,
                        modifier = Modifier
                            .weight(0.75f)
                            .fillMaxHeight()
                    )

                    Column(
                        modifier = Modifier
                            .weight(0.25f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DrawingToolBar(
                                selectedTool = canvasState.currentTool,
                                onToolSelected = onToolSelected,
                                selectedColor = canvasState.currentColor,
                                onColorSelected = onColorSelected,
                                currentStrokeWidth = canvasState.currentStrokeWidth,
                                onStrokeWidthSelected = onStrokeWidthSelected,
                                canUndo = canvasState.canUndo,
                                onUndo = onUndo,
                                onClear = onClear,
                                isGridMode = true
                            )

                            PracticeErrorBanner(errorMessage = uiState.errorMessage)
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        PracticeSubmitRow(
                            uiState = uiState,
                            isCompact = true,
                            onCheckDrawingClicked = onCheckDrawingClicked,
                            onReopenResultSheet = onReopenResultSheet
                        )
                    }
                }
            } else {
                // Portrait: Full-width Canvas -> Toolbar (with popups above) -> Bottom Submit
                ScribbleDrawingCanvas(
                    strokes = canvasState.strokes,
                    isEditable = !uiState.isEvaluating,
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

                PracticeErrorBanner(errorMessage = uiState.errorMessage)

                DrawingToolBar(
                    selectedTool = canvasState.currentTool,
                    onToolSelected = onToolSelected,
                    selectedColor = canvasState.currentColor,
                    onColorSelected = onColorSelected,
                    currentStrokeWidth = canvasState.currentStrokeWidth,
                    onStrokeWidthSelected = onStrokeWidthSelected,
                    canUndo = canvasState.canUndo,
                    onUndo = onUndo,
                    onClear = onClear,
                    isGridMode = false
                )

                Spacer(modifier = Modifier.height(8.dp))

                PracticeSubmitRow(
                    uiState = uiState,
                    isCompact = false,
                    onCheckDrawingClicked = onCheckDrawingClicked,
                    onReopenResultSheet = onReopenResultSheet
                )
            }
        }

        // Evaluation Result Bottom Sheet (canvas stays visible behind scrim)
        val result = uiState.evaluationResult
        if (uiState.isResultSheetVisible && result != null) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = onDismissResultSheet,
                sheetState = sheetState,
                containerColor = DarkSurfaceElevated,
                contentColor = TextPrimary
            ) {
                PracticeEvaluationSheetContent(
                    targetWord = uiState.currentEntry.word,
                    result = result,
                    onRetryClicked = onRetryClicked,
                    onNextWordClicked = onNextWordClicked,
                    onInspectDrawingClicked = onDismissResultSheet
                )
            }
        }
    }
}

@Composable
private fun PracticeTopBar(
    targetWord: String,
    category: String,
    bestScore: Int?,
    isBusy: Boolean,
    onNavigateBack: () -> Unit,
    onNextWordClicked: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onNavigateBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = TextPrimary
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.weight(1f)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(VibrantCyan.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "PRACTICE",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = VibrantCyan
                    )
                }
                Text(
                    text = category,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                if (bestScore != null) {
                    Text(
                        text = "• Best: $bestScore%",
                        style = MaterialTheme.typography.labelSmall,
                        color = VibrantAmber,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = targetWord.uppercase(),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = TextPrimary,
                letterSpacing = 1.5.sp
            )
        }

        TextButton(
            onClick = onNextWordClicked,
            enabled = !isBusy
        ) {
            Text(
                text = "Skip",
                color = VibrantCyan,
                fontWeight = FontWeight.SemiBold
            )
            Icon(
                imageVector = Icons.Default.SkipNext,
                contentDescription = "Next Word",
                tint = VibrantCyan,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun PracticeEvaluationSheetContent(
    targetWord: String,
    result: PracticeEvaluationResult,
    onRetryClicked: () -> Unit,
    onNextWordClicked: () -> Unit,
    onInspectDrawingClicked: () -> Unit
) {
    val accentColor = when (result.category) {
        PracticeFeedbackCategory.EXCELLENT -> FeedbackGreen
        PracticeFeedbackCategory.GOOD -> VibrantCyan
        PracticeFeedbackCategory.NEEDS_IMPROVEMENT -> VibrantAmber
        PracticeFeedbackCategory.NOT_RECOGNIZED -> VibrantCoral
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "AI RECOGNITION",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary,
            letterSpacing = 1.4.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "${result.scorePercent}%",
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.ExtraBold,
            color = accentColor
        )

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(accentColor.copy(alpha = 0.16f))
                .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 5.dp)
        ) {
            Text(
                text = result.category.title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = accentColor
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = result.feedbackMessage,
            style = MaterialTheme.typography.bodyLarge,
            color = TextPrimary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(10.dp))

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = DarkSurfaceVariant,
            modifier = Modifier.fillMaxWidth()
        ) {
            val guessLine = if (result.alternativeGuessLabel != null) {
                "The AI thought your drawing looked most like: ${result.alternativeGuessLabel}"
            } else {
                "AI identified: ${targetWord.uppercase()}"
            }
            Text(
                text = guessLine,
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onRetryClicked,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "TRY AGAIN", fontWeight = FontWeight.Bold)
            }

            Button(
                onClick = onNextWordClicked,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = VibrantViolet,
                    contentColor = TextPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text(text = "NEXT WORD", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        TextButton(onClick = onInspectDrawingClicked) {
            Text(
                text = "View Drawing",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun PracticeErrorBanner(errorMessage: String?) {
    AnimatedVisibility(
        visible = errorMessage != null,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        errorMessage?.let { message ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = VibrantCoral.copy(alpha = 0.16f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            ) {
                Text(
                    text = message,
                    color = VibrantCoral,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun PracticeSubmitRow(
    uiState: PracticeUiState,
    isCompact: Boolean,
    onCheckDrawingClicked: () -> Unit,
    onReopenResultSheet: () -> Unit
) {
    val buttonHeight = if (isCompact) 44.dp else 50.dp
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (uiState.evaluationResult != null && !uiState.isResultSheetVisible) {
            OutlinedButton(
                onClick = onReopenResultSheet,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.height(buttonHeight)
            ) {
                Text(
                    text = "${uiState.evaluationResult.scorePercent}%",
                    fontWeight = FontWeight.Bold,
                    color = VibrantCyan
                )
            }
        }

        Button(
            onClick = onCheckDrawingClicked,
            enabled = !uiState.isEvaluating && !uiState.isModelInitializing,
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = VibrantViolet,
                contentColor = TextPrimary
            ),
            modifier = Modifier
                .weight(1f)
                .height(buttonHeight)
        ) {
            if (uiState.isEvaluating || uiState.isModelInitializing) {
                CircularProgressIndicator(
                    color = TextPrimary,
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(6.dp))
            } else if (!isCompact) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = when {
                    uiState.isModelInitializing -> "LOADING..."
                    uiState.isEvaluating -> "CHECKING..."
                    isCompact -> "SUBMIT"
                    else -> "CHECK DRAWING"
                },
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
                maxLines = 1
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
