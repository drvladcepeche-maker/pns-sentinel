package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyQuestRowTargetResolverTest {
    private fun box(text: String, left: Int, top: Int, right: Int, bottom: Int, confidence: Double = 95.0) =
        DailyQuestRowTargetResolver.TextBox(text, left, top, right, bottom, confidence)

    @Test fun resolvesOnlyTheGoButtonBesideTheExactQuestRow() {
        val target = DailyQuestRowTargetResolver.resolve(
            "Соберите Еда x30000",
            0,
            30000,
            lines = listOf(box("Соберите Еда x30000 (0/30000)", 500, 3000, 6000, 3300)),
            words = listOf(
                box("Перейти", 7600, 3000, 9600, 3300),
                box("Перейти", 7600, 7000, 9600, 7300)
            )
        )
        assertEquals(8600, target?.x)
        assertEquals(3150, target?.y)
    }

    @Test fun rejectsAmbiguousQuestRowsAndAmbiguousButtons() {
        val row = box("Соберите Еда x30000 (0/30000)", 500, 3000, 6000, 3300)
        val button = box("Перейти", 7600, 3000, 9600, 3300)
        assertNull(DailyQuestRowTargetResolver.resolve(
            "Соберите Еда x30000", 0, 30000, listOf(row, row), listOf(button)
        ))
        assertNull(DailyQuestRowTargetResolver.resolve(
            "Соберите Еда x30000", 0, 30000, listOf(row), listOf(button, button)
        ))
    }

    @Test fun rejectsLowConfidenceOrWrongRowButtons() {
        val row = box("Соберите Еда x30000 (0/30000)", 500, 3000, 6000, 3300)
        assertNull(DailyQuestRowTargetResolver.resolve(
            "Соберите Еда x30000", 0, 30000, listOf(row),
            listOf(box("Перейти", 7600, 3000, 9600, 3300, 40.0))
        ))
        assertNull(DailyQuestRowTargetResolver.resolve(
            "Соберите Еда x30000", 0, 30000, listOf(row),
            listOf(box("Перейти", 7600, 7000, 9600, 7300))
        ))
    }
}
