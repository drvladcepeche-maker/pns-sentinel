package com.psurvival.worker

import org.junit.Assert.*
import org.junit.Test

class DailyQuestResourceParserTest {
    @Test fun parsesOnlyExplicitlyLabelledResourceCounters() {
        val parsed = DailyQuestResourceParser.parseExplicitAmounts(
            "Еда: 12 345\nДерево 6,000\nСталь: 700\nГаз 2.5k"
        )
        assertNotNull(parsed)
        assertEquals(12345L, parsed!!.getLong("food"))
        assertEquals(6000L, parsed.getLong("wood"))
        assertEquals(700L, parsed.getLong("steel"))
        assertEquals(25000L, parsed.getLong("gas"))
        assertTrue(DailyQuestResourceParser.hasAllOrdinaryResources(parsed))
    }

    @Test fun rejectsIconOnlyAndAmbiguousResourceAmounts() {
        assertNull(DailyQuestResourceParser.parseExplicitAmounts("12,345 6,000 700 2.5k"))
        assertNull(DailyQuestResourceParser.parseExplicitAmounts("Еда 12000 / 15000"))
        assertFalse(DailyQuestResourceParser.hasAllOrdinaryResources(
            DailyQuestResourceParser.parseExplicitAmounts("Еда 12000")
        ))
    }

    @Test fun doesNotInventMissingResources() {
        val parsed = DailyQuestResourceParser.parseExplicitAmounts("Food 1000\nWood 2000")
        assertNotNull(parsed)
        assertFalse(DailyQuestResourceParser.hasAllOrdinaryResources(parsed))
    }
}
