package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Test

class DailyQuestPlannerTest {
    @Test fun requiresConfirmedQuestScreen() {
        assertEquals(
            DailyQuestPlanner.DecisionKind.OBSERVE_MORE,
            DailyQuestPlanner.decide("city", "Получить", listOf("Получить")).kind
        )
    }

    @Test fun identifiesOnlyAnExactUniqueClaimLabelAsCandidate() {
        val result = DailyQuestPlanner.decide("quests", "Суточный квест 10/10", listOf("Получить"))
        assertEquals(DailyQuestPlanner.DecisionKind.FREE_CLAIM_CANDIDATE, result.kind)
        assertEquals("получить", result.targetText)
    }

    @Test fun refusesAmbiguousClaimTargets() {
        assertEquals(
            DailyQuestPlanner.DecisionKind.OBSERVE_MORE,
            DailyQuestPlanner.decide("quests", "Квесты", listOf("Получить", "Получить")).kind
        )
    }

    @Test fun blocksMonetizationContext() {
        assertEquals(
            DailyQuestPlanner.DecisionKind.BLOCKED,
            DailyQuestPlanner.decide("quests", "Набор 449 рублей Получить", listOf("Получить")).kind
        )
    }

    @Test fun blocksPotentialPremiumResourceContext() {
        assertEquals(
            DailyQuestPlanner.DecisionKind.BLOCKED,
            DailyQuestPlanner.decide("quests", "Награда: ускорители Получить", listOf("Получить")).kind
        )
    }


    @Test fun permitsOrdinaryFreeResourceRewards() {
        val result = DailyQuestPlanner.decide(
            "quests",
            "Награда: дерево и еда Получить",
            listOf("Получить")
        )
        assertEquals(DailyQuestPlanner.DecisionKind.FREE_CLAIM_CANDIDATE, result.kind)
    }

    @Test fun permitsOnlyCompletedDailyRowsWithExplicitFivePointReward() {
        assertEquals(
            true,
            DailyQuestPlanner.isCompletedDailyPointReward("(10/10)", "Награда: +5 Пкт")
        )
        assertEquals(
            true,
            DailyQuestPlanner.isCompletedDailyPointReward("(318744/6000)", "Награда: +5 Пкт")
        )
        assertEquals(
            false,
            DailyQuestPlanner.isCompletedDailyPointReward("(0/1)", "Награда: +5 Пкт")
        )
        assertEquals(
            false,
            DailyQuestPlanner.isCompletedDailyPointReward("(10/10)", "Награда: 5 ускорителей")
        )
        assertEquals(
            false,
            DailyQuestPlanner.isCompletedDailyPointReward("(10/10)", "Награда: +5 Пкт купить пакет")
        )
        assertEquals(
            false,
            DailyQuestPlanner.isCompletedDailyPointReward("(10/10)", "Награда: +50 Пкт")
        )
    }

    @Test fun neverClaimsToHaveExecutedAnAction() {
        val result = DailyQuestPlanner.decide("quests", "Суточный квест", listOf("Получить"))
        assertEquals("candidate_requires_executor_verification", result.reason)
    }
}

[executed on device: Debian (eb4108a3-7d1c-4c16-8ebb-3e44f93e76dc)]