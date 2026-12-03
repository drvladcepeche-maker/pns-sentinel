package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyQuestClaimVerifierTest {
    @Test fun parsesDailyPointsCounter() {
        assertEquals(0, DailyQuestClaimVerifier.parseDailyPoints("Пункты за Суточные Квесты: 0"))
        assertEquals(150, DailyQuestClaimVerifier.parseDailyPoints("Пункты за Суточные Квесты: 150"))
        assertEquals(25, DailyQuestClaimVerifier.parseDailyPoints("Пункты за Суточные Квесты:\n25"))
        assertEquals(null, DailyQuestClaimVerifier.parseDailyPoints("Пункты за Суточные Квесты: ?"))
        assertEquals(null, DailyQuestClaimVerifier.parseDailyPoints("Пункты за Основные Квесты: 5"))
    }

    @Test fun recognizesDailyPointsLabelAcrossOcrLineBreaks() {
        assertTrue(DailyQuestClaimVerifier.hasDailyPointsLabel("Пункты\\nза Суточные\\nКвесты: 15"))
    }

    @Test fun confirmsOnlyAnExactFivePointIncreaseOnTheQuestScreen() {
        val result = DailyQuestClaimVerifier.verify(
            "quests",
            "Пункты за Суточные Квесты: 15",
            10
        )
        assertTrue(result.uiConfirmed)
        assertEquals("ui_points_delta_plus_5", result.status)
        assertEquals(15, result.pointsAfter)
        assertEquals(5, result.delta)
    }

    @Test fun doesNotConfirmAnUnchangedOrUnexpectedCounter() {
        val unchanged = DailyQuestClaimVerifier.verify(
            "quests",
            "Суточный\nПункты за Суточные Квесты: 10",
            10
        )
        assertFalse(unchanged.uiConfirmed)
        assertEquals("post_claim_points_unchanged", unchanged.status)

        val unexpected = DailyQuestClaimVerifier.verify(
            "quests",
            "Суточный\nПункты за Суточные Квесты: 20",
            10
        )
        assertFalse(unexpected.uiConfirmed)
        assertEquals("post_claim_points_delta_unexpected", unexpected.status)
        assertEquals(10, unexpected.delta)
    }

    @Test fun rejectsUnknownScreensAndUnparseablePostconditions() {
        assertEquals(
            "post_claim_screen_not_quests",
            DailyQuestClaimVerifier.verify("city", "Пункты за Суточные Квесты: 15", 10).status
        )
        assertEquals(
            "post_claim_daily_tab_not_confirmed",
            DailyQuestClaimVerifier.verify("quests", "Основной\nПункты за Основные Квесты: 15", 10).status
        )
        assertEquals(
            "post_claim_points_unreadable",
            DailyQuestClaimVerifier.verify("quests", "Суточный\nПункты за Суточные Квесты: ?", 10).status
        )
    }

    @Test fun refusesClaimsWhenThePointsCounterIsAlreadyAtOrNearItsCap() {
        assertEquals(
            "points_before_out_of_range",
            DailyQuestClaimVerifier.verify("quests", "Суточный\nПункты за Суточные Квесты: 150", 150).status
        )
        assertEquals(
            "points_before_out_of_range",
            DailyQuestClaimVerifier.verify("quests", "Суточный\nПункты за Суточные Квесты: 150", 146).status
        )
    }
}
