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
        assertEquals(2500L, parsed.getLong("gas"))
        assertTrue(DailyQuestResourceParser.hasAllOrdinaryResources(parsed))
    }

    @Test fun rejectsIconOnlyAndAmbiguousResourceAmounts() {
        assertNull(DailyQuestResourceParser.parseExplicitAmounts("12,345 6,000 700 2.5k"))
        assertNull(DailyQuestResourceParser.parseExplicitAmounts("Еда 12000 / 15000"))
        assertFalse(DailyQuestResourceParser.hasAllOrdinaryResources(
            DailyQuestResourceParser.parseExplicitAmounts("Еда 12000")
        ))
    }


    @Test fun parsesFourOrdinaryResourcesFromVerifiedHudSlots() {
        fun word(text: String, left: Int, right: Int) = org.json.JSONObject()
            .put("text", text)
            .put("confidence", 95)
            .put("bounds", org.json.JSONObject()
                .put("left", left).put("top", 350).put("right", right).put("bottom", 550))
        val words = org.json.JSONArray()
            .put(word("26.2к", 1100, 1800))
            .put(word("632K", 2900, 3600))
            .put(word("450к", 4700, 5400))
            .put(word("176к", 6500, 7200))
            .put(word("3,242", 8500, 9300))
        val parsed = DailyQuestResourceParser.parseHudAmounts(words)
        assertNotNull(parsed)
        assertEquals(26200L, parsed!!.getLong("food"))
        assertEquals(632000L, parsed.getLong("wood"))
        assertEquals(450000L, parsed.getLong("steel"))
        assertEquals(176000L, parsed.getLong("gas"))
        assertFalse(parsed.has("diamonds"))
        assertTrue(DailyQuestResourceParser.hasAllOrdinaryResources(parsed))
    }

    @Test fun rejectsMissingDuplicateOrLowConfidenceHudSlots() {
        val incomplete = org.json.JSONArray()
            .put(org.json.JSONObject().put("text", "26.2K").put("confidence", 95)
                .put("bounds", org.json.JSONObject().put("left", 1100).put("top", 350).put("right", 1800).put("bottom", 550)))
        assertNull(DailyQuestResourceParser.parseHudAmounts(incomplete))
    }

    @Test fun doesNotInventMissingResources() {
        val parsed = DailyQuestResourceParser.parseExplicitAmounts("Food 1000\nWood 2000")
        assertNotNull(parsed)
        assertFalse(DailyQuestResourceParser.hasAllOrdinaryResources(parsed))
    }
}
