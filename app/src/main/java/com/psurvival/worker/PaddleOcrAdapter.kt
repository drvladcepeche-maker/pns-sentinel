package com.psurvival.worker

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import com.paddle.ocr.EngineConfig
import com.paddle.ocr.PaddleOCR
import com.paddle.ocr.PaddleOCRConfig
import com.paddle.ocr.util.OpenCVUtils
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.runBlocking
import kotlin.math.floor

/**
 * On-device PaddleOCR adapter.
 *
 * Models are packaged as verified APK assets by scripts/prepare-ocr-models.sh.
 * Inference is CPU-only through the official PaddleOCR Android SDK / ONNX Runtime.
 */
internal class PaddleOcrAdapter(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()

    @Volatile
    private var engine: PaddleOCR? = null

    fun recognize(bitmap: Bitmap): JSONObject = synchronized(lock) {
        require(bitmap.width > 0 && bitmap.height > 0) { "Invalid screenshot bitmap" }
        val ocr = getOrCreateEngine()
        val startedAt = System.currentTimeMillis()
        val result = runBlocking { ocr.recognize(bitmap) }
        val elapsedMs = System.currentTimeMillis() - startedAt
        val lines = JSONArray()
        val fullText = StringBuilder()

        for (entry in result.results) {
            val text = entry.text.trim()
            if (text.isEmpty()) continue
            if (fullText.isNotEmpty()) fullText.append('\n')
            fullText.append(text)

            val points = entry.box.points
            val xs = points.map { it.x }
            val ys = points.map { it.y }
            val left = floor(xs.minOrNull() ?: 0f).toInt().coerceIn(0, bitmap.width)
            val top = floor(ys.minOrNull() ?: 0f).toInt().coerceIn(0, bitmap.height)
            val right = floor(xs.maxOrNull() ?: 0f).toInt().coerceIn(0, bitmap.width)
            val bottom = floor(ys.maxOrNull() ?: 0f).toInt().coerceIn(0, bitmap.height)
            val quad = JSONArray()
            for (point in points) {
                quad.put(JSONObject()
                    .put("x", (point.x * 10000.0 / bitmap.width).coerceIn(0.0, 10000.0))
                    .put("y", (point.y * 10000.0 / bitmap.height).coerceIn(0.0, 10000.0)))
            }

            lines.put(JSONObject()
                .put("text", text.take(160))
                .put("confidence", entry.confidence.toDouble())
                .put("bounds", JSONObject()
                    .put("left", (left * 10000 / bitmap.width).coerceIn(0, 10000))
                    .put("top", (top * 10000 / bitmap.height).coerceIn(0, 10000))
                    .put("right", (right * 10000 / bitmap.width).coerceIn(0, 10000))
                    .put("bottom", (bottom * 10000 / bitmap.height).coerceIn(0, 10000)))
                .put("quadrilateral", quad))
        }

        JSONObject()
            .put("status", "ok")
            .put("engine", "paddleocr_pp-ocrv5_eslav_onnxruntime")
            .put("model", "PP-OCRv5_mobile_det+eslav_PP-OCRv5_mobile_rec")
            .put("runtime", "onnxruntime_android_cpu")
            .put("language", "eslav_cyrillic_ru_en")
            .put("processed_on_device", true)
            .put("image_width", bitmap.width)
            .put("image_height", bitmap.height)
            .put("text", fullText.toString().take(12000))
            .put("lines", lines)
            .put("words", JSONArray())
            .put("line_count", result.lineCount)
            .put("cold_load_ms", ocr.coldLoadTimeMs)
            .put("detection_time_ms", result.detectionTimeMs)
            .put("recognition_time_ms", result.recognitionTimeMs)
            .put("total_time_ms", result.totalTimeMs)
            .put("adapter_elapsed_ms", elapsedMs)
            .put("det_input_shape", JSONArray(result.detInputShape))
            .put("rec_input_shapes", JSONArray().also { array ->
                result.recInputShapes.forEach { shape -> array.put(JSONArray(shape)) }
            })
            .put("device_profile", deviceProfile(bitmap))
    }

    private fun deviceProfile(bitmap: Bitmap): JSONObject {
        val metrics = DisplayMetrics()
        val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        val display = windowManager.defaultDisplay
        @Suppress("DEPRECATION")
        display.getRealMetrics(metrics)
        return JSONObject()
            .put("manufacturer", Build.MANUFACTURER)
            .put("model", Build.MODEL)
            .put("android_api", Build.VERSION.SDK_INT)
            .put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            .put("primary_abi", Build.SUPPORTED_ABIS.firstOrNull().orEmpty())
            .put("density_dpi", metrics.densityDpi)
            .put("display_width_px", metrics.widthPixels)
            .put("display_height_px", metrics.heightPixels)
            .put("rotation", display.rotation)
            .put("screenshot_width_px", bitmap.width)
            .put("screenshot_height_px", bitmap.height)
    }

    fun close() = synchronized(lock) {
        val current = engine
        engine = null
        if (current != null) runBlocking { current.release() }
    }

    private fun getOrCreateEngine(): PaddleOCR {
        engine?.let { return it }
        check(OpenCVUtils.init(appContext)) { "OpenCV native runtime failed to load" }
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        return runBlocking {
            PaddleOCR.create(
                context = appContext,
                config = PaddleOCRConfig(
                    detLimitSideLen = 1600,
                    detLimitType = "max",
                    detMaxSideLimit = 1920,
                    recBatchSize = 1,
                ),
                engineConfig = EngineConfig(numThreads = threads),
                detModelAssetPath = "ocr/models/det/inference.onnx",
                recModelAssetPath = "ocr/models/rec/inference.onnx",
                recConfigAssetPath = "ocr/models/rec/inference.yml",
            )
        }.also { engine = it }
    }
}
