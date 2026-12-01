package com.pratyush.scribble.feature.game.ml

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import com.pratyush.scribble.core.model.DrawingStroke
import com.pratyush.scribble.core.model.DrawingTool
import kotlin.math.max
import kotlin.math.min

/**
 * Converts normalized vector [DrawingStroke]s into a centered, bounding-box-cropped
 * 28x28 grayscale [FloatArray] suitable for Quick, Draw! TFLite inference.
 *
 * Output convention: white background = 1.0f, black strokes = 0.0f.
 */
object StrokeBitmapRenderer {

    const val MODEL_INPUT_SIZE = 28
    private const val INTERMEDIATE_SIZE = 256
    private const val PADDING_RATIO = 0.12f
    private const val NORMALIZED_STROKE_PX = 16f
    private const val MIN_MEANINGFUL_POINTS = 5
    private const val MIN_MEANINGFUL_SPAN = 0.03f

    fun hasMeaningfulDrawing(strokes: List<DrawingStroke>): Boolean {
        val penStrokes = strokes.filter { it.tool == DrawingTool.PEN && it.points.isNotEmpty() }
        val totalPoints = penStrokes.sumOf { it.points.size }
        if (totalPoints < MIN_MEANINGFUL_POINTS) return false

        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE
        for (stroke in penStrokes) {
            for (pt in stroke.points) {
                minX = min(minX, pt.x)
                maxX = max(maxX, pt.x)
                minY = min(minY, pt.y)
                maxY = max(maxY, pt.y)
            }
        }
        return max(maxX - minX, maxY - minY) >= MIN_MEANINGFUL_SPAN
    }

    fun renderToFloatArray(strokes: List<DrawingStroke>): FloatArray? {
        val bitmap = renderTo28x28Bitmap(strokes) ?: return null
        return try {
            bitmapToFloatArray(bitmap)
        } finally {
            bitmap.recycle()
        }
    }

    fun renderTo28x28Bitmap(strokes: List<DrawingStroke>): Bitmap? {
        val penStrokes = strokes.filter { it.tool == DrawingTool.PEN && it.points.isNotEmpty() }
        val totalPoints = penStrokes.sumOf { it.points.size }
        if (totalPoints < 2) return null

        var minX = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxY = -Float.MAX_VALUE

        for (stroke in penStrokes) {
            for (pt in stroke.points) {
                minX = min(minX, pt.x)
                maxX = max(maxX, pt.x)
                minY = min(minY, pt.y)
                maxY = max(maxY, pt.y)
            }
        }

        val rawWidth = maxX - minX
        val rawHeight = maxY - minY
        val span = max(rawWidth, rawHeight).coerceAtLeast(0.05f)

        val centerX = (minX + maxX) / 2f
        val centerY = (minY + maxY) / 2f

        val drawableArea = INTERMEDIATE_SIZE * (1f - 2f * PADDING_RATIO)
        val scale = drawableArea / span
        val halfIntermediate = INTERMEDIATE_SIZE / 2f

        val intermediate = Bitmap.createBitmap(
            INTERMEDIATE_SIZE,
            INTERMEDIATE_SIZE,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(intermediate)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = NORMALIZED_STROKE_PX
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        for (stroke in penStrokes) {
            val pts = stroke.points
            if (pts.size == 1) {
                val x = (pts[0].x - centerX) * scale + halfIntermediate
                val y = (pts[0].y - centerY) * scale + halfIntermediate
                canvas.drawPoint(x, y, paint)
            } else {
                val path = Path()
                val startX = (pts[0].x - centerX) * scale + halfIntermediate
                val startY = (pts[0].y - centerY) * scale + halfIntermediate
                path.moveTo(startX, startY)
                for (i in 1 until pts.size) {
                    val x = (pts[i].x - centerX) * scale + halfIntermediate
                    val y = (pts[i].y - centerY) * scale + halfIntermediate
                    path.lineTo(x, y)
                }
                canvas.drawPath(path, paint)
            }
        }

        val scaled = Bitmap.createScaledBitmap(
            intermediate,
            MODEL_INPUT_SIZE,
            MODEL_INPUT_SIZE,
            true
        )
        intermediate.recycle()
        return scaled
    }

    private fun bitmapToFloatArray(bitmap: Bitmap): FloatArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val output = FloatArray(width * height)
        for (i in pixels.indices) {
            val px = pixels[i]
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            // Quick, Draw! bitmap polarity: black background = 0.0f, white strokes = 1.0f
            output[i] = 1.0f - ((0.299f * r + 0.587f * g + 0.114f * b) / 255.0f)
        }
        return output
    }
}
