package com.psurvival.worker

import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * Reads the building upgrade cost list by matching its resource icons against
 * the four resource icons in the same screenshot's HUD. Unknown icons fail closed.
 * Coordinates are normalized and calibrated for the verified Redmi 10C 720x1650 UI.
 */
internal object DailyQuestVisualResourceParser {
    private const val ICON_SIZE = 440
    private const val HUD_CENTER_Y = 460
    private const val COST_ICON_OFFSET_X = 470

    private val hudCenters = linkedMapOf(
        "food" to 540,
        "wood" to 2417,
        "steel" to 4111,
        "gas" to 6167
    )

    fun parseBuildingCosts(bitmap: Bitmap, ocr: JSONObject): JSONObject? {
        if (bitmap.width != 720 || bitmap.height != 1650) return null
        val text = ocr.optString("text").lowercase(java.util.Locale.ROOT).replace('ё', 'е')
        if (!text.contains("требуемые материалы")) return null
        val lines = ocr.optJSONArray("lines") ?: return null
        val words = ocr.optJSONArray("words") ?: return null
        val headingBottom = (0 until lines.length()).mapNotNull { index ->
            val line = lines.optJSONObject(index) ?: return@mapNotNull null
            val normalized = normalize(line.optString("text"))
            if (!normalized.contains("требуемые материалы")) return@mapNotNull null
            line.optJSONObject("bounds")?.optInt("bottom", -1)?.takeIf { it >= 0 }
        }.singleOrNull() ?: return null

        val templates = linkedMapOf<String, IntArray>()
        for ((resource, centerX) in hudCenters) {
            templates[resource] = sample(bitmap, centerX, HUD_CENTER_Y) ?: return null
        }

        val costs = JSONObject()
        var amountCount = 0
        for (index in 0 until words.length()) {
            val word = words.optJSONObject(index) ?: continue
            val bounds = word.optJSONObject("bounds") ?: continue
            val confidence = word.optDouble("confidence", -1.0)
            val token = word.optString("text").trim()
            val numericLike = Regex("""^[0-9][0-9,.]*[kKmMbBкКмМ]?$""").matches(token)
            if (!numericLike) continue
            val left = bounds.optInt("left", -1)
            val top = bounds.optInt("top", -1)
            val right = bounds.optInt("right", -1)
            val bottom = bounds.optInt("bottom", -1)
            if (left < 0 || top <= headingBottom || top > 9000 || right <= left || bottom <= top) continue
            if (left > 4200) continue
            if (confidence < 70.0) return null
            val amount = parseAmount(token) ?: return null
            val amountCenterX = (left + right) / 2
            val amountCenterY = (top + bottom) / 2
            val icon = sample(bitmap, amountCenterX - COST_ICON_OFFSET_X, amountCenterY) ?: return null
            val resource = classify(icon, templates) ?: return null
            if (costs.has(resource)) return null
            costs.put(resource, amount)
            amountCount++
        }
        return costs.takeIf { amountCount > 0 }
    }


    /**
     * Parses training/research-style resource rows displayed as current/required.
     * The amount to spend is the right side of each ratio. Any unknown icon,
     * duplicate resource, split OCR token or missing row makes the whole result unknown.
     */
    fun parseRatioCosts(bitmap: Bitmap, ocr: JSONObject): JSONObject? {
        if (bitmap.width != 720 || bitmap.height != 1650) return null
        val words = ocr.optJSONArray("words") ?: return null
        val text = normalize(ocr.optString("text"))
        val hasTrainingOrResearchPanel = listOf(
            "обучение", "тренировка", "тренировать", "исследование", "исследовать"
        ).any { text.contains(it) }
        if (!hasTrainingOrResearchPanel) return null
        val templates = linkedMapOf<String, IntArray>()
        for ((resource, centerX) in hudCenters) {
            templates[resource] = sample(bitmap, centerX, HUD_CENTER_Y) ?: return null
        }
        val costs = JSONObject()
        var count = 0
        for (index in 0 until words.length()) {
            val word = words.optJSONObject(index) ?: continue
            val bounds = word.optJSONObject("bounds") ?: continue
            val token = word.optString("text").trim()
            val ratioLike = Regex("""^[0-9][0-9,.]*[kKmMbBкКмМ]?/[0-9][0-9,.]*[kKmMbBкКмМ]?$""").matches(token)
            if (!ratioLike) continue
            val left = bounds.optInt("left", -1)
            val top = bounds.optInt("top", -1)
            val right = bounds.optInt("right", -1)
            val bottom = bounds.optInt("bottom", -1)
            if (left < 0 || top !in 1800..9000 || right <= left || bottom <= top || left > 5000) continue
            if (word.optDouble("confidence", -1.0) < 70.0) return null
            val ratio = Regex("""^([0-9][0-9,.]*[kKmMbBкКмМ]?)/([0-9][0-9,.]*[kKmMbBкКмМ]?)$""")
                .matchEntire(token) ?: return null
            val cost = parseAmount(ratio.groupValues[2]) ?: return null
            val icon = sample(bitmap, (left + right) / 2 - COST_ICON_OFFSET_X, (top + bottom) / 2) ?: return null
            val resource = classify(icon, templates) ?: return null
            if (costs.has(resource)) return null
            costs.put(resource, cost)
            count++
        }
        return costs.takeIf { count > 0 }
    }

    internal fun classify(sample: IntArray, templates: Map<String, IntArray>): String? {
        if (sample.isEmpty() || templates.isEmpty()) return null
        val ranked = templates.map { (name, template) ->
            name to distance(sample, template)
        }.sortedBy { it.second }
        if (ranked.isEmpty() || ranked[0].second > 0.22) return null
        if (ranked.size > 1 && ranked[1].second - ranked[0].second < 0.035) return null
        return ranked[0].first
    }

    private fun sample(bitmap: Bitmap, centerX: Int, centerY: Int): IntArray? {
        val left = ((centerX - ICON_SIZE / 2) * bitmap.width / 10000).coerceAtLeast(0)
        val top = ((centerY - ICON_SIZE / 2) * bitmap.height / 10000).coerceAtLeast(0)
        val right = ((centerX + ICON_SIZE / 2) * bitmap.width / 10000).coerceAtMost(bitmap.width)
        val bottom = ((centerY + ICON_SIZE / 2) * bitmap.height / 10000).coerceAtMost(bitmap.height)
        if (right - left < 8 || bottom - top < 8) return null
        val crop = runCatching { Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top) }.getOrNull()
            ?: return null
        return try {
            val scaled = Bitmap.createScaledBitmap(crop, 12, 12, true)
            try {
                IntArray(144).also { scaled.getPixels(it, 0, 12, 0, 0, 12, 12) }
            } finally {
                if (scaled !== crop) scaled.recycle()
            }
        } finally {
            crop.recycle()
        }
    }

    private fun distance(left: IntArray, right: IntArray): Double {
        if (left.size != right.size || left.isEmpty()) return Double.POSITIVE_INFINITY
        var total = 0L
        for (index in left.indices) {
            val a = left[index]
            val b = right[index]
            total += abs(((a shr 16) and 0xff) - ((b shr 16) and 0xff))
            total += abs(((a shr 8) and 0xff) - ((b shr 8) and 0xff))
            total += abs((a and 0xff) - (b and 0xff))
        }
        return total.toDouble() / (left.size * 3.0 * 255.0)
    }

    private fun parseAmount(value: String): Long? {
        val normalized = value.trim()
            .replace('к', 'k').replace('К', 'K')
            .replace('м', 'm').replace('М', 'M')
        val match = Regex("""^([0-9][0-9,.]*)([kKmMbB])?$""").matchEntire(normalized) ?: return null
        val suffix = match.groupValues[2].lowercase(java.util.Locale.ROOT)
        val multiplier = when (suffix) {
            "k" -> 1_000L
            "m" -> 1_000_000L
            "b" -> 1_000_000_000L
            else -> 1L
        }
        val raw = match.groupValues[1]
        val numeric = if (suffix.isNotEmpty()) raw.replace(',', '.') else raw.replace(",", "").replace(".", "")
        return runCatching {
            java.math.BigDecimal(numeric)
                .multiply(java.math.BigDecimal.valueOf(multiplier))
                .longValueExact()
        }.getOrNull()
    }

    private fun normalize(value: String): String =
        value.lowercase(java.util.Locale.ROOT).replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}
