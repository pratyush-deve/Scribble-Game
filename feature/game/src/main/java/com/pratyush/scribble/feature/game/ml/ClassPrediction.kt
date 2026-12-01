package com.pratyush.scribble.feature.game.ml

data class ClassPrediction(
    val label: String,
    val confidence: Float
)

data class RecognitionResult(
    val predictions: List<ClassPrediction>,
    val inferenceTimeMs: Long
)

data class TargetRecognitionResult(
    val topPredictions: List<ClassPrediction>,
    val targetLabel: String,
    val targetProbability: Float,
    val targetRank: Int,
    val inferenceTimeMs: Long
)
