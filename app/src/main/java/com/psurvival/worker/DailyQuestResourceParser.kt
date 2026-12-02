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

    fun hasAllOrdinaryResources(snapshot: JSONObject?): Boolean =
        snapshot != null && labels.keys.all { snapshot.has(it) && snapshot.optLong(it, -1L) >= 0L }
}
