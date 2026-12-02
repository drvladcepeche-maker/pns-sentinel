package com.psurvival.worker

/**
 * Parses the troop class and remaining quantity from a live daily-quest row.
 * Internal troop type IDs follow the client mapping, not visual list order.
 */
internal object DailyQuestTrainingTargetParser {
    data class Target(
        val troopType: Int,
        val troopClass: String,
        val current: Long,
        val required: Long,
        val remaining: Long
    )

    fun parse(row: DailyQuestPlanner.QuestRow): Target? {
        if (row.operation != DailyQuestPlanner.QuestOperation.TRAIN ||
            row.required <= 0L || row.current < 0L
        ) return null
        val title = row.title.lowercase(java.util.Locale.ROOT).replace('ё', 'е')
        val troop = when {
            title.contains("боец") || title.contains("fighter") || title.contains("infantry") ->
                Triple(1, "fighter", listOf("боец", "fighter", "infantry"))
            title.contains("стрелок") || title.contains("shooter") ->
                Triple(2, "shooter", listOf("стрелок", "shooter"))
            title.contains("наездник") || title.contains("rider") || title.contains("cavalry") ->
                Triple(3, "rider", listOf("наездник", "rider", "cavalry"))
            title.contains("транспорт") || title.contains("transport") ->
                Triple(4, "transport", listOf("транспорт", "transport"))
            else -> return null
        }
        if (troop.third.none { title.contains(it) }) return null
        return Target(
            troopType = troop.first,
            troopClass = troop.second,
            current = row.current,
            required = row.required,
            remaining = (row.required - row.current).coerceAtLeast(0L)
        )
    }
}
