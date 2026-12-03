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

    private data class CatalogTarget(
        val kind: String,
        val value: String,
        val titleMarkers: List<String>
    )

    private val catalogTargets = mapOf(
        3 to CatalogTarget("troop_class", "Fighter", listOf("обучите бойцов", "обучите боец", "train fighter")),
        4 to CatalogTarget("troop_class", "Rider", listOf("обучите наездников", "обучите наездник", "train rider")),
        5 to CatalogTarget("troop_class", "Shooter", listOf("обучите стрелков", "обучите стрелок", "train shooter")),
        6 to CatalogTarget("troop_class", "Transport", listOf("обучите транспорт", "train transport")),
        24 to CatalogTarget("resource", "food", listOf("соберите еду", "сбор еды", "gather food")),
        25 to CatalogTarget("resource", "wood", listOf("соберите дерево", "сбор дерева", "gather wood")),
        26 to CatalogTarget("resource", "steel", listOf("соберите сталь", "сбор стали", "gather steel")),
        20 to CatalogTarget("operation", "alliance_help", listOf("помогите союзникам", "помощь альянсу", "help allies", "alliance help"))
    )

    fun resolve(questId: String, title: String): Identity? {
        val catalogId = Regex("^apk_([0-9]{1,3})$").matchEntire(questId.trim())
            ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
        val normalized = normalize(title)
        catalogTargets[catalogId]?.let { rule ->
            if (rule.titleMarkers.none { normalized.contains(normalize(it)) }) return null
            return Identity(catalogId, rule.kind, rule.value)
        }
        if (catalogId == 1) {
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
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}
