package com.psurvival.worker

import org.json.JSONObject
import java.util.Locale

/**
 * Parses only explicitly labelled ordinary resources. Icon-only counters, compact
 * ambiguous numbers and inferred values are intentionally rejected.
 */
internal object DailyQuestResourceParser {
    private val labels = mapOf(
        "food" to listOf("еда", "food"),
        "wood" to listOf("дерево", "древесина", "wood"),
        "steel" to listOf("сталь", "steel"),
        "gas" to listOf("газ", "gas")
    )

    fun parseExplicitAmounts(ocrText: String): JSONObject? {
        val found = JSONObject()
        for (line in ocrText.lineSequence()) {
            val normalized = line.lowercase(Locale.ROOT).replace('ё', 'е')
            val matched = labels.filterValues { variants ->
                variants.any { Regex("(?<![\\p{L}])" + Regex.escape(it) + "(?![\\p{L}])")
                    .containsMatchIn(normalized) }
            }.keys
            if (matched.size != 1) continue
            val amountMatches = Regex("(?<![\\p{L}\\d])([0-9][0-9\\s,.]*)([kKmMbB])?(?![\\p{L}])")
                .findAll(normalized).toList()
            if (amountMatches.size != 1) continue
            val raw = amountMatches.single().groupValues[1].replace(" ", "")
            val suffix = amountMatches.single().groupValues[2].lowercase(Locale.ROOT)
            val multiplier = when (suffix) {
                "k" -> 1_000L
                "m" -> 1_000_000L
                "b" -> 1_000_000_000L
                else -> 1L
            }
            val numeric = if (suffix.isNotEmpty()) {
                raw.replace(',', '.')
            } else {
                raw.replace(",", "").replace(".", "")
            }
            val amount = runCatching {
                java.math.BigDecimal(numeric)
                    .multiply(java.math.BigDecimal.valueOf(multiplier))
                    .longValueExact()
            }.getOrNull() ?: continue
            found.put(matched.single(), amount)
        }
        if (found.length() == 0) return null
        return found
    }

    /**
     * Parses the fixed four-resource HUD row on the verified 720x1650 Redmi 10C
     * layout. Values are selected by normalized horizontal slots and top-row
     * bounds; the premium-currency slot is deliberately excluded. This is not
     * a generic parser for arbitrary screens or resolutions.
     */
    fun parseHudAmounts(words: org.json.JSONArray?): JSONObject? {
        if (words == null) return null
        val slots = linkedMapOf(
            "food" to 800..2200,
            "wood" to 2500..4100,
            "steel" to 4300..5700,
            "gas" to 6000..7800
        )
        val result = JSONObject()
        for ((resource, range) in slots) {
            val matches = (0 until words.length()).mapNotNull { index ->
                val word = words.optJSONObject(index) ?: return@mapNotNull null
                val bounds = word.optJSONObject("bounds") ?: return@mapNotNull null
                val confidence = word.optDouble("confidence", -1.0)
                val left = bounds.optInt("left", -1)
                val top = bounds.optInt("top", -1)
                val right = bounds.optInt("right", -1)
                val bottom = bounds.optInt("bottom", -1)
                if (confidence < 70.0 || left < 0 || top < 0 || right <= left || bottom <= top) {
                    return@mapNotNull null
                }
                val centerX = (left + right) / 2
                val centerY = (top + bottom) / 2
                if (centerX !in range || centerY !in 0..900) return@mapNotNull null
                val amount = parseCompactAmount(word.optString("text")) ?: return@mapNotNull null
                amount
            }
            if (matches.size != 1) return null
            result.put(resource, matches.single())
        }
        return result
    }

    private fun parseCompactAmount(value: String): Long? {
        val normalized = value.trim().replace('к', 'k').replace('К', 'K').replace('м', 'm').replace('М', 'M')
        val match = Regex("""^([0-9][0-9,.]*)([kKmMbB])?$""").matchEntire(normalized)
            ?: return null
        val raw = match.groupValues[1]
        val suffix = match.groupValues[2].lowercase(Locale.ROOT)
        val multiplier = when (suffix) {
            "k" -> 1_000L
            "m" -> 1_000_000L
            "b" -> 1_000_000_000L
            else -> 1L
        }
        val numeric = if (suffix.isNotEmpty()) raw.replace(',', '.') else raw.replace(",", "").replace(".", "")
        return runCatching {
            java.math.BigDecimal(numeric)
                .multiply(java.math.BigDecimal.valueOf(multiplier))
                .longValueExact()
        }.getOrNull()
    }

    fun hasAllOrdinaryResources(snapshot: JSONObject?): Boolean =
        snapshot != null && labels.keys.all { snapshot.has(it) && snapshot.optLong(it, -1L) >= 0L }
}
