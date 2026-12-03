package com.psurvival.worker

import org.json.JSONObject
import java.util.Locale

/**
 * Resolves only target identities directly supported by the APK quest catalog
 * and exact live quest title. It does not infer a building from a guide waypoint.
 */
internal object DailyQuestTargetResolver {
    data class Identity(
        val catalogId: Int,
        val kind: String,
        val value: String,
        val source: String = "apk_catalog_exact"
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("catalog_id", catalogId)
            .put("kind", kind)
            .put("value", value)
            .put("source", source)
    }

    private val catalogTargets = mapOf(
        3 to ("troop_class" to "Fighter"),
        4 to ("troop_class" to "Rider"),
        5 to ("troop_class" to "Shooter"),
        6 to ("troop_class" to "Transport"),
        24 to ("resource" to "food"),
        25 to ("resource" to "wood"),
        26 to ("resource" to "steel"),
        20 to ("operation" to "alliance_help")
    )

    fun resolve(questId: String, title: String): Identity? {
        val catalogId = Regex("^apk_([0-9]{1,3})$").matchEntire(questId.trim())
            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
        catalogTargets[catalogId]?.let { (kind, value) ->
            return Identity(catalogId, kind, value)
        }
        if (catalogId == 1) {
            val normalized = normalize(title)
            val match = Regex("""улучшите\s+(.+?)\s+до\s+[0-9]+""")
                .find(normalized) ?: return null
            val building = match.groupValues[1].trim()
            // The currently observed quest explicitly names Shooter Camp. Other
            // building names require their own APK/OCR evidence before acceptance.
            if (building != "лагерь стрелков") return null
            return Identity(catalogId, "building", "Лагерь Стрелков")
        }
        // Technology quests do not expose a specific technology name in the
        // current known board evidence; generic "technology" is not a target.
        return null
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).replace('ё', 'е')
            .replace(Regex("[^\\\\p{L}\\\\p{N}]+"), " ").trim()
}
