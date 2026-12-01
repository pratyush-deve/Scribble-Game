package com.pratyush.scribble.feature.game.presentation.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pratyush.scribble.core.designsystem.theme.DarkBackground
import com.pratyush.scribble.core.designsystem.theme.DarkSurface
import com.pratyush.scribble.core.designsystem.theme.DarkSurfaceElevated
import com.pratyush.scribble.core.designsystem.theme.TextPrimary
import com.pratyush.scribble.core.designsystem.theme.TextSecondary
import com.pratyush.scribble.core.designsystem.theme.VibrantCyan
import com.pratyush.scribble.core.designsystem.theme.CorrectGreen
import com.pratyush.scribble.core.designsystem.theme.VibrantViolet
import kotlin.math.max

@Composable
fun WordRevealOverlay(
    revealedWord: String,
    round: Int,
    totalRounds: Int,
    correctGuessCount: Int,
    totalGuesserCount: Int,
    remainingSeconds: Int,
    modifier: Modifier = Modifier
) {
    val displaySeconds = max(1, remainingSeconds)
    val scale = remember { Animatable(0.55f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(revealedWord) {
        scale.snapTo(0.55f)
        alpha.snapTo(0f)
        alpha.animateTo(1f, animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing))
    }

    LaunchedEffect(revealedWord) {
        scale.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    val allGuessed = totalGuesserCount > 0 && correctGuessCount >= totalGuesserCount
    val statusText = when {
        allGuessed -> "Everyone guessed it!"
        correctGuessCount > 0 -> "$correctGuessCount of $totalGuesserCount guessed correctly"
        else -> "Time's up!"
    }
    val statusColor = when {
        allGuessed -> CorrectGreen
        correctGuessCount > 0 -> VibrantCyan
        else -> TextSecondary
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(DarkBackground.copy(alpha = 0.95f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(24.dp)
        ) {
            // Round Badge (matches GameCountdownOverlay)
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(DarkSurfaceElevated)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "ROUND $round OF $totalRounds",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = VibrantCyan,
                    letterSpacing = 2.sp
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "THE WORD WAS",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary,
                letterSpacing = 3.sp
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Dramatic Word Reveal Box
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .scale(scale.value)
                    .alpha(alpha.value)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.radialGradient(
                            listOf(
                                VibrantViolet.copy(alpha = 0.35f),
                                DarkSurface.copy(alpha = 0.9f)
                            )
                        )
                    )
                    .border(2.5.dp, VibrantCyan.copy(alpha = 0.75f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                val displayWord = revealedWord.ifBlank { "—" }.uppercase()
                var wordFontSize by remember(displayWord) { mutableStateOf(36.sp) }
                val dynamicLetterSpacing = (wordFontSize.value / 36f * 4f).coerceAtLeast(1f).sp

                Text(
                    text = displayWord,
                    fontSize = wordFontSize,
                    fontWeight = FontWeight.Black,
                    letterSpacing = dynamicLetterSpacing,
                    color = TextPrimary,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                    onTextLayout = { result ->
                        if (result.didOverflowWidth && wordFontSize.value > 14f) {
                            wordFontSize = (wordFontSize.value * 0.88f).coerceAtLeast(14f).sp
                        }
                    }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = statusText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = statusColor
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Continuing in ${displaySeconds}s...",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
        }
    }
}
