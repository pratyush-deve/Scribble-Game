package com.pratyush.scribble.feature.game.ml

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.pratyush.scribble.core.model.DrawingPoint
import com.pratyush.scribble.core.model.DrawingStroke
import com.pratyush.scribble.core.model.DrawingTool
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.cos
import kotlin.math.sin

@RunWith(AndroidJUnit4::class)
class DrawingRecognitionEngineTest {

    private lateinit var engine: DrawingRecognitionEngine

    @Before
    fun setup() {
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            engine = DrawingRecognitionEngine(context)
            val startMem = usedMemoryBytes()
            val t0 = System.currentTimeMillis()
            engine.initialize()
            val loadMs = System.currentTimeMillis() - t0
            val afterMem = usedMemoryBytes()
            Log.i(TAG, "Model initialized in ${loadMs}ms, JVM heap delta=${(afterMem - startMem) / 1024}KB")
        }
    }

    @After
    fun tearDown() {
        engine.close()
    }

    @Test
    fun testRepresentativeDrawings() {
        runBlocking {
        assertTrue("Engine should be initialized", engine.isInitialized)

        val cases = listOf(
            "clear_apple" to appleStrokes(scale = 0.6f, offsetX = 0.2f, offsetY = 0.2f, width = 8f),
            "clear_house" to houseStrokes(scale = 0.6f, offsetX = 0.2f, offsetY = 0.2f, width = 8f),
            "clear_sun" to sunStrokes(scale = 0.6f, offsetX = 0.2f, offsetY = 0.2f, width = 8f),
            "clear_tree" to treeStrokes(scale = 0.6f, offsetX = 0.2f, offsetY = 0.2f, width = 8f),
            "small_apple_corner" to appleStrokes(scale = 0.08f, offsetX = 0.05f, offsetY = 0.05f, width = 8f),
            "thin_brush_house" to houseStrokes(scale = 0.6f, offsetX = 0.2f, offsetY = 0.2f, width = 4f),
            "thick_brush_house" to houseStrokes(scale = 0.6f, offsetX = 0.2f, offsetY = 0.2f, width = 16f),
            "incomplete_house_no_door" to houseStrokes(scale = 0.6f, offsetX = 0.2f, offsetY = 0.2f, width = 8f, includeDoor = false),
            "messy_sun" to sunStrokes(scale = 0.6f, offsetX = 0.2f, offsetY = 0.2f, width = 8f, jitter = 0.03f)
        )

        for ((name, strokes) in cases) {
            val result = engine.recognize(strokes, topK = 5)
            val formatted = result.predictions.joinToString { "${it.label}=${"%.1f".format(it.confidence * 100)}%" }
            Log.i(TAG, "CASE [$name] (${result.inferenceTimeMs}ms): $formatted")
            assertTrue("Predictions should not be empty for $name", result.predictions.isNotEmpty())
        }

        // Empty canvas guard
        val emptyResult = engine.recognize(emptyList(), topK = 5)
        assertTrue("Empty strokes should return empty predictions", emptyResult.predictions.isEmpty())
        }
    }

    private fun usedMemoryBytes(): Long {
        val rt = Runtime.getRuntime()
        return rt.totalMemory() - rt.freeMemory()
    }

    private fun stroke(id: String, width: Float, pts: List<Pair<Float, Float>>): DrawingStroke {
        return DrawingStroke(
            id = id,
            points = pts.map { (x, y) -> DrawingPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f)) },
            colorArgb = 0xFF000000L,
            strokeWidth = width,
            tool = DrawingTool.PEN
        )
    }

    private fun circlePoints(cx: Float, cy: Float, r: Float, steps: Int = 36, jitter: Float = 0f): List<Pair<Float, Float>> {
        return (0..steps).map { i ->
            val angle = (2.0 * Math.PI * i / steps).toFloat()
            val jx = if (jitter > 0f && i % 2 == 0) jitter else 0f
            val jy = if (jitter > 0f && i % 2 == 1) -jitter else 0f
            (cx + r * cos(angle) + jx) to (cy + r * sin(angle) + jy)
        }
    }

    private fun appleStrokes(scale: Float, offsetX: Float, offsetY: Float, width: Float): List<DrawingStroke> {
        fun pt(nx: Float, ny: Float) = (offsetX + nx * scale) to (offsetY + ny * scale)
        val body = circlePoints(offsetX + 0.5f * scale, offsetY + 0.58f * scale, 0.34f * scale)
        val stem = listOf(pt(0.5f, 0.24f), pt(0.52f, 0.10f), pt(0.56f, 0.05f))
        val leaf = listOf(pt(0.52f, 0.14f), pt(0.68f, 0.08f), pt(0.72f, 0.18f), pt(0.52f, 0.14f))
        return listOf(
            stroke("a1", width, body),
            stroke("a2", width, stem),
            stroke("a3", width, leaf)
        )
    }

    private fun houseStrokes(
        scale: Float,
        offsetX: Float,
        offsetY: Float,
        width: Float,
        includeDoor: Boolean = true
    ): List<DrawingStroke> {
        fun pt(nx: Float, ny: Float) = (offsetX + nx * scale) to (offsetY + ny * scale)
        val walls = listOf(pt(0.2f, 0.45f), pt(0.8f, 0.45f), pt(0.8f, 0.9f), pt(0.2f, 0.9f), pt(0.2f, 0.45f))
        val roof = listOf(pt(0.15f, 0.45f), pt(0.5f, 0.15f), pt(0.85f, 0.45f))
        val door = listOf(pt(0.43f, 0.9f), pt(0.43f, 0.65f), pt(0.57f, 0.65f), pt(0.57f, 0.9f))
        return buildList {
            add(stroke("h1", width, walls))
            add(stroke("h2", width, roof))
            if (includeDoor) add(stroke("h3", width, door))
        }
    }

    private fun sunStrokes(scale: Float, offsetX: Float, offsetY: Float, width: Float, jitter: Float = 0f): List<DrawingStroke> {
        val cx = offsetX + 0.5f * scale
        val cy = offsetY + 0.5f * scale
        val r = 0.22f * scale
        val circle = circlePoints(cx, cy, r, jitter = jitter)
        val rays = (0 until 8).map { i ->
            val a = (2.0 * Math.PI * i / 8).toFloat()
            val x1 = cx + (r * 1.3f) * cos(a)
            val y1 = cy + (r * 1.3f) * sin(a)
            val x2 = cx + (r * 2.0f) * cos(a)
            val y2 = cy + (r * 2.0f) * sin(a)
            stroke("sr_$i", width, listOf(x1 to y1, x2 to y2))
        }
        return listOf(stroke("sc", width, circle)) + rays
    }

    private fun treeStrokes(scale: Float, offsetX: Float, offsetY: Float, width: Float): List<DrawingStroke> {
        fun pt(nx: Float, ny: Float) = (offsetX + nx * scale) to (offsetY + ny * scale)
        val trunk = listOf(pt(0.45f, 0.9f), pt(0.45f, 0.55f), pt(0.55f, 0.55f), pt(0.55f, 0.9f))
        val canopy = circlePoints(offsetX + 0.5f * scale, offsetY + 0.35f * scale, 0.26f * scale)
        return listOf(
            stroke("t1", width, trunk),
            stroke("t2", width, canopy)
        )
    }

    companion object {
        private const val TAG = "QuickDrawPoC"
    }
}
