package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyQuestVisualResourceParserTest {
    private fun color(value: Int) = IntArray(144) { value }

    @Test fun classifiesOnlyAConfidentlyMatchingResourceIcon() {
        val templates = mapOf(
            "food" to color(0xffff0000.toInt()),
            "wood" to color(0xff00ff00.toInt()),
            "steel" to color(0xff0000ff.toInt()),
            "gas" to color(0xffffff00.toInt())
        )
        assertEquals("wood", DailyQuestVisualResourceParser.classify(color(0xff00ff00.toInt()), templates))
        assertNull(DailyQuestVisualResourceParser.classify(color(0xff888888.toInt()), templates))
    }

    @Test fun rejectsAmbiguousResourceIconMatches() {
        val same = color(0xff00ff00.toInt())
        assertNull(DailyQuestVisualResourceParser.classify(
            same,
            mapOf("wood" to same, "food" to same)
        ))
    }
}
