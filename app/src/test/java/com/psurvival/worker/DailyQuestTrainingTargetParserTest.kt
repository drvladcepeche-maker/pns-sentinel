package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyQuestTrainingTargetParserTest {
    @Test fun mapsDisplayedTroopNamesToVerifiedInternalTypes() {
        val rows = DailyQuestPlanner.parseQuestRows(
            "Обучите Боец х250 (0/250)\n" +
                "Обучите Стрелок х250 (0/250)\n" +
                "Обучите Наездник х250 (10/250)\n" +
                "Обучите Транспорт х250 (250/250)"
        )
        val targets = rows.map { DailyQuestTrainingTargetParser.parse(it)!! }
        assertEquals(listOf(1, 2, 3, 4), targets.map { it.troopType })
        assertEquals(listOf("fighter", "shooter", "rider", "transport"), targets.map { it.troopClass })
        assertEquals(240L, targets[2].remaining)
        assertEquals(0L, targets[3].remaining)
    }

    @Test fun refusesUnknownOrNonTrainingRows() {
        val unknown = DailyQuestPlanner.parseQuestRows("Обучите Спецотряд х250 (0/250)").single()
        val building = DailyQuestPlanner.parseQuestRows("Улучшите Здание (0/1)").single()
        assertNull(DailyQuestTrainingTargetParser.parse(unknown))
        assertNull(DailyQuestTrainingTargetParser.parse(building))
    }
}
