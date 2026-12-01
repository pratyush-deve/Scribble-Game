package com.pratyush.scribble.feature.results.presentation.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pratyush.scribble.core.designsystem.component.AvatarBadge
import com.pratyush.scribble.core.designsystem.theme.DarkSurfaceElevated
import com.pratyush.scribble.core.designsystem.theme.TextPrimary
import com.pratyush.scribble.core.designsystem.theme.TextSecondary
import com.pratyush.scribble.core.designsystem.theme.VibrantAmber
import com.pratyush.scribble.core.designsystem.theme.VibrantCyan
import com.pratyush.scribble.core.designsystem.theme.VibrantViolet
import com.pratyush.scribble.core.designsystem.theme.VibrantVioletLight
import com.pratyush.scribble.core.model.PlayerScore

@Composable
fun WinnerPodium(
    rankings: List<PlayerScore>,
    modifier: Modifier = Modifier
) {
    val eligibleRankings = rankings.filter { !it.isDeparted && !it.player.isDeparted }
    val tiedWinners = eligibleRankings.filter { it.rank == 1 }

    if (tiedWinners.size > 1) {
        Column(
            modifier = modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // "It's a Tie!" pill badge
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(VibrantViolet.copy(alpha = 0.18f))
                    .border(1.5.dp, VibrantViolet, RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Handshake,
                    contentDescription = "Tie",
                    tint = VibrantVioletLight,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "It's a Tie!",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom
            ) {
                tiedWinners.take(3).forEachIndexed { index, winner ->
                    PodiumStep(
                        playerScore = winner,
                        stepHeight = 96,
                        crownColor = VibrantVioletLight,
                        scoreColor = if (index % 2 == 0) TextSecondary else VibrantAmber,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        return
    }

    val first = eligibleRankings.firstOrNull()
    val second = eligibleRankings.getOrNull(1)
    val third = eligibleRankings.getOrNull(2)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Bottom
    ) {
        // Second place (Silver)
        if (second != null) {
            PodiumStep(
                playerScore = second,
                stepHeight = 90,
                crownColor = TextSecondary,
                modifier = Modifier.weight(1f)
            )
        }

        // First place (Gold)
        if (first != null) {
            PodiumStep(
                playerScore = first,
                stepHeight = 130,
                crownColor = VibrantAmber,
                modifier = Modifier.weight(1.1f)
            )
        }

        // Third place (Bronze — or equal height if tied for #2)
        if (third != null) {
            val isTiedForSecond = third.rank == 2
            PodiumStep(
                playerScore = third,
                stepHeight = if (isTiedForSecond) 90 else 70,
                crownColor = if (isTiedForSecond) TextSecondary else VibrantCyan,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun PodiumStep(
    playerScore: PlayerScore,
    stepHeight: Int,
    crownColor: Color,
    scoreColor: Color = crownColor,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (playerScore.rank == 1) {
            Icon(
                imageVector = Icons.Default.EmojiEvents,
                contentDescription = "Winner Trophy",
                tint = VibrantAmber,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.height(4.dp))
        }

        AvatarBadge(
            emoji = playerScore.player.avatarId.emoji,
            size = if (playerScore.rank == 1) 56.dp else 44.dp
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = playerScore.player.name,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Text(
            text = "${playerScore.score} pts",
            style = MaterialTheme.typography.bodySmall,
            color = scoreColor,
            fontWeight = FontWeight.SemiBold
        )

        Spacer(modifier = Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(stepHeight.dp)
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(DarkSurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "#${playerScore.rank}",
                style = MaterialTheme.typography.displayMedium,
                fontWeight = FontWeight.Black,
                color = crownColor.copy(alpha = 0.85f)
            )
        }
    }
}
