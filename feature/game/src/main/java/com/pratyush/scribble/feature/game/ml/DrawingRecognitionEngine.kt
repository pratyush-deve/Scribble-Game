package com.pratyush.scribble.feature.game.ml

import android.content.Context
import android.os.SystemClock
import com.pratyush.scribble.core.model.DrawingStroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * Standalone offline Quick, Draw! recognition engine backed by LiteRT.
 * Completely independent of GameViewModel and multiplayer infrastructure.
 */
class DrawingRecognitionEngine(
    private val context: Context,
    private val modelAssetName: String = DEFAULT_MODEL_ASSET,
    private val labelsAssetName: String = DEFAULT_LABELS_ASSET
) {
    private val mutex = Mutex()
    private var interpreter: Interpreter? = null
    private var labels: List<String> = emptyList()

    val isInitialized: Boolean
        get() = interpreter != null && labels.isNotEmpty()

    suspend fun initialize() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isInitialized) return@withLock
            labels = context.assets.open(labelsAssetName).bufferedReader().useLines { lines ->
                lines.map { it.trim() }.filter { it.isNotEmpty() }.toList()
            }
            val modelBuffer = loadMappedAssetFile(modelAssetName)
            val options = Interpreter.Options().apply {
                setNumThreads(4)
            }
            interpreter = Interpreter(modelBuffer, options)
        }
    }

    suspend fun recognize(
        strokes: List<DrawingStroke>,
        topK: Int = 5
    ): RecognitionResult = withContext(Dispatchers.Default) {
        val (probabilities, elapsedMs) = runInference(strokes)
            ?: return@withContext RecognitionResult(emptyList(), 0L)

        val count = minOf(labels.size, probabilities.size)
        val topPredictions = (0 until count)
            .map { idx -> ClassPrediction(label = labels[idx], confidence = probabilities[idx]) }
            .sortedByDescending { it.confidence }
            .take(topK)

        RecognitionResult(
            predictions = topPredictions,
            inferenceTimeMs = elapsedMs
        )
    }

    /**
     * Evaluates [strokes] against [targetLabel] using the full 345-class distribution,
     * returning the exact target probability and 1-based rank even when outside Top-K.
     */
    suspend fun recognizeForTarget(
        strokes: List<DrawingStroke>,
        targetLabel: String,
        topK: Int = 5
    ): TargetRecognitionResult? = withContext(Dispatchers.Default) {
        val (probabilities, elapsedMs) = runInference(strokes) ?: return@withContext null

        val count = minOf(labels.size, probabilities.size)
        if (count == 0) {
            throw IllegalStateException("Model returned empty output distribution")
        }

        val targetIndex = labels.indexOfFirst { it.equals(targetLabel, ignoreCase = true) }
        if (targetIndex !in 0 until count) {
            throw IllegalArgumentException("Target label '$targetLabel' not found in model labels")
        }

        val targetProb = probabilities[targetIndex].coerceIn(0f, 1f)
        var betterCount = 0
        for (i in 0 until count) {
            if (probabilities[i] > targetProb) betterCount++
        }
        val targetRank = betterCount + 1

        val topPredictions = (0 until count)
            .map { idx -> ClassPrediction(label = labels[idx], confidence = probabilities[idx]) }
            .sortedByDescending { it.confidence }
            .take(topK)

        TargetRecognitionResult(
            topPredictions = topPredictions,
            targetLabel = labels[targetIndex],
            targetProbability = targetProb,
            targetRank = targetRank,
            inferenceTimeMs = elapsedMs
        )
    }

    private suspend fun runInference(strokes: List<DrawingStroke>): Pair<FloatArray, Long>? {
        val inputFloats = StrokeBitmapRenderer.renderToFloatArray(strokes) ?: return null

        if (!isInitialized) {
            initialize()
        }

        val inputBuffer = ByteBuffer.allocateDirect(inputFloats.size * 4).apply {
            order(ByteOrder.nativeOrder())
            asFloatBuffer().put(inputFloats)
            rewind()
        }

        val startMs = SystemClock.elapsedRealtime()
        val probabilities = mutex.withLock {
            val activeInterpreter = interpreter
                ?: throw IllegalStateException("LiteRT Interpreter failed to initialize")
            val numClasses = activeInterpreter.getOutputTensor(0).shape().lastOrNull() ?: labels.size
            val outputArray = Array(1) { FloatArray(numClasses) }
            activeInterpreter.run(inputBuffer, outputArray)
            outputArray[0]
        }
        val elapsedMs = SystemClock.elapsedRealtime() - startMs
        return probabilities to elapsedMs
    }

    fun close() {
        interpreter?.close()
        interpreter = null
    }

    private fun loadMappedAssetFile(assetPath: String): MappedByteBuffer {
        val assetFd = context.assets.openFd(assetPath)
        return FileInputStream(assetFd.fileDescriptor).use { inputStream ->
            inputStream.channel.map(
                FileChannel.MapMode.READ_ONLY,
                assetFd.startOffset,
                assetFd.declaredLength
            )
        }
    }

    companion object {
        const val DEFAULT_MODEL_ASSET = "quickdraw_model.tflite"
        const val DEFAULT_LABELS_ASSET = "labels.txt"
    }
}
