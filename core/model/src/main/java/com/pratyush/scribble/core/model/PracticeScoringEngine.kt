package com.pratyush.scribble.core.model

import kotlin.math.roundToInt

enum class PracticeFeedbackCategory(val title: String) {
    EXCELLENT("EXCELLENT"),
    GOOD("GOOD"),
    NEEDS_IMPROVEMENT("NEEDS IMPROVEMENT"),
    NOT_RECOGNIZED("NOT RECOGNIZED")
}

data class PracticeScoringConfig(
    val excellentMinProb: Float = 0.55f,
    val excellentMinMargin: Float = 0.20f,
    val excellentFallbackProb: Float = 0.42f,
    val goodTop1MinProb: Float = 0.15f,
    val goodTopKMaxRank: Int = 3,
    val goodTopKMinProb: Float = 0.12f,
    val needsImprovementMaxRank: Int = 10,
    val needsImprovementMinProb: Float = 0.03f
)

data class PracticeEvaluationResult(
    val scorePercent: Int,
    val category: PracticeFeedbackCategory,
    val feedbackMessage: String,
    val topGuessLabel: String,
    val alternativeGuessLabel: String?,
    val targetProbability: Float,
    val targetRank: Int,
    val inferenceTimeMs: Long
)

/**
 * Deterministic scoring engine for AI Drawing Practice Mode.
 *
 * Translates Quick, Draw! 345-class probability + rank + margin against competing
 * classes into an AI Recognition Score (0..100) and feedback category.
 * Thresholds in [PracticeScoringConfig] are configurable for empirical calibration.
 */
object PracticeScoringEngine {

    fun evaluate(
        targetLabel: String,
        targetProbability: Float,
        targetRank: Int,
        top1Label: String,
        top1Probability: Float,
        secondBestProbability: Float,
        inferenceTimeMs: Long = 0L,
        config: PracticeScoringConfig = PracticeScoringConfig()
    ): PracticeEvaluationResult {
        val prob = targetProbability.coerceIn(0f, 1f)
        val rank = targetRank.coerceAtLeast(1)
        val isTop1 = rank == 1 || top1Label.equals(targetLabel, ignoreCase = true)
        val competingMax = if (isTop1) secondBestProbability.coerceIn(0f, 1f) else top1Probability.coerceIn(0f, 1f)
        val margin = (prob - competingMax).coerceAtLeast(0f)

        val category = when {
            isTop1 && (prob >= config.excellentMinProb ||
                (prob >= config.excellentFallbackProb && margin >= config.excellentMinMargin)) -> {
                PracticeFeedbackCategory.EXCELLENT
            }
            (isTop1 && prob >= config.goodTop1MinProb) ||
                (rank <= config.goodTopKMaxRank && prob >= config.goodTopKMinProb) -> {
                PracticeFeedbackCategory.GOOD
            }
            rank <= config.needsImprovementMaxRank || prob >= config.needsImprovementMinProb -> {
                PracticeFeedbackCategory.NEEDS_IMPROVEMENT
            }
            else -> PracticeFeedbackCategory.NOT_RECOGNIZED
        }

        val score = when (category) {
            PracticeFeedbackCategory.EXCELLENT -> {
                val base = 80f
                val probBoost = ((prob - config.excellentFallbackProb) / (1f - config.excellentFallbackProb))
                    .coerceIn(0f, 1f) * 14f
                val marginBoost = (margin / 0.5f).coerceIn(0f, 1f) * 5f
                (base + probBoost + marginBoost).roundToInt().coerceIn(80, 99)
            }
            PracticeFeedbackCategory.GOOD -> {
                val rankFactor = when (rank) {
                    1 -> 1.0f
                    2 -> 0.6f
                    else -> 0.35f
                }
                val probNorm = (prob / config.excellentMinProb).coerceIn(0f, 1f)
                (60f + rankFactor * 10f + probNorm * 9f).roundToInt().coerceIn(60, 79)
            }
            PracticeFeedbackCategory.NEEDS_IMPROVEMENT -> {
                val rankScore = ((config.needsImprovementMaxRank + 1 - rank.coerceAtMost(config.needsImprovementMaxRank)) /
                    config.needsImprovementMaxRank.toFloat()).coerceIn(0f, 1f) * 18f
                val probScore = (prob / 0.25f).coerceIn(0f, 1f) * 11f
                (30f + rankScore + probScore).roundToInt().coerceIn(30, 59)
            }
            PracticeFeedbackCategory.NOT_RECOGNIZED -> {
                val rankProximity = (1f - (rank.coerceIn(1, 345) / 345f)) * 18f
                val probProximity = (prob / config.needsImprovementMinProb).coerceIn(0f, 1f) * 10f
                (rankProximity + probProximity).roundToInt().coerceIn(0, 29)
            }
        }

        val feedbackMessage = when (category) {
            PracticeFeedbackCategory.EXCELLENT ->
                "Spot on! The AI clearly recognized your drawing."
            PracticeFeedbackCategory.GOOD ->
                "Good work! The AI recognized your drawing."
            PracticeFeedbackCategory.NEEDS_IMPROVEMENT ->
                "Getting close! Try emphasizing the object's distinctive shape."
            PracticeFeedbackCategory.NOT_RECOGNIZED ->
                "Not quite there yet. Try drawing a clearer outline."
        }

        val alternativeGuess = if (!isTop1 && top1Label.isNotBlank()) {
            top1Label.uppercase()
        } else {
            null
        }

        return PracticeEvaluationResult(
            scorePercent = score,
            category = category,
            feedbackMessage = feedbackMessage,
            topGuessLabel = top1Label.uppercase(),
            alternativeGuessLabel = alternativeGuess,
            targetProbability = prob,
            targetRank = rank,
            inferenceTimeMs = inferenceTimeMs
        )
    }
}
