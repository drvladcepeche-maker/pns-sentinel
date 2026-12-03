package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyQuestPlannerTest {
    @Test fun requiresConfirmedQuestScreen() {
        assertEquals(DailyQuestPlanner.DecisionKind.OBSERVE_MORE, DailyQuestPlanner.decide("city", "Получить", listOf("Получить")).kind)
    }

    @Test fun identifiesOnlyAnExactUniqueClaimLabelAsCandidate() {
        val result = DailyQuestPlanner.decide("quests", "Суточный квест 10/10", listOf("Получить"))
        assertEquals(DailyQuestPlanner.DecisionKind.FREE_CLAIM_CANDIDATE, result.kind)
        assertEquals("получить", result.targetText)
    }

    @Test fun refusesAmbiguousClaimTargets() {
        assertEquals(DailyQuestPlanner.DecisionKind.OBSERVE_MORE, DailyQuestPlanner.decide("quests", "Квесты", listOf("Получить", "Получить")).kind)
    }

    @Test fun blocksMonetizationContext() {
        assertEquals(DailyQuestPlanner.DecisionKind.BLOCKED, DailyQuestPlanner.decide("quests", "Набор 449 рублей Получить", listOf("Набор", "Получить")).kind)
    }

    @Test fun blocksPotentialPremiumResourceContext() {
        assertEquals(DailyQuestPlanner.DecisionKind.BLOCKED, DailyQuestPlanner.decide("quests", "Награда: ускорители Получить", listOf("Ускорители", "Получить")).kind)
    }

    @Test fun permitsOrdinaryFreeResourceRewards() {
        val result = DailyQuestPlanner.decide("quests", "Награда: дерево и еда Получить", listOf("Получить"))
        assertEquals(DailyQuestPlanner.DecisionKind.FREE_CLAIM_CANDIDATE, result.kind)
    }

    @Test fun permitsOnlyCompletedDailyRowsWithExplicitFivePointReward() {
        assertEquals(true, DailyQuestPlanner.isCompletedDailyPointReward("(10/10)", "Награда: +5 Пкт"))
        assertEquals(true, DailyQuestPlanner.isCompletedDailyPointReward("(318744/6000)", "Награда: +5 Пкт"))
        assertEquals(false, DailyQuestPlanner.isCompletedDailyPointReward("(0/1)", "Награда: +5 Пкт"))
        assertEquals(false, DailyQuestPlanner.isCompletedDailyPointReward("(10/10)", "Награда: 5 ускорителей"))
        assertEquals(false, DailyQuestPlanner.isCompletedDailyPointReward("(10/10)", "Награда: +5 Пкт купить пакет"))
        assertEquals(false, DailyQuestPlanner.isCompletedDailyPointReward("(10/10)", "Награда: +50 Пкт"))
    }

    @Test fun parsesRecognizedQuestRowsAndCurrentProgress() {
        val rows = DailyQuestPlanner.parseQuestRows("Помогите Союзникам 10 раз(а) (3/10)\nСоберите Сталь x6000 (1200/6000)\nУлучшите Здание 1 раз(а) (0/1)\nУлучшите Технологию 1 раз(а) (0/1)")
        assertEquals(4, rows.size)
        assertEquals(DailyQuestPlanner.QuestOperation.ALLIANCE_HELP, rows[0].operation)
        assertEquals(3L, rows[0].current)
        assertEquals(DailyQuestPlanner.ProgressState.IN_PROGRESS, rows[0].state)
        assertEquals(DailyQuestPlanner.QuestOperation.GATHER, rows[1].operation)
        assertEquals(DailyQuestPlanner.QuestOperation.UPGRADE, rows[2].operation)
        assertEquals(DailyQuestPlanner.ProgressState.IN_PROGRESS, rows[2].state)
        assertEquals(DailyQuestPlanner.QuestOperation.RESEARCH_TECHNOLOGY, rows[3].operation)
        assertEquals(0L, rows[2].current)
        assertEquals(1L, rows[2].required)
    }

    @Test fun serializesRecognizedRowsForOrchestratorPlanning() {
        val rows = DailyQuestPlanner.parseQuestRows("Улучшите Технологию 1 раз(а) (0/1)")
        val first = DailyQuestPlanner.toOrchestratorObservations(rows)
        val second = DailyQuestPlanner.toOrchestratorObservations(rows)
        assertEquals(1, first.length())
        assertEquals(first.toString(), second.toString())
        assertEquals("research", first.getJSONObject(0).getString("recognized_operation"))
        assertEquals(0, first.getJSONObject(0).getInt("current"))
        assertEquals(1, first.getJSONObject(0).getInt("required"))
    }

    @Test fun keepsProductionStimulationUnknownAndExplicitlyBlocksPurchasesAndSpeedups() {
        val rows = DailyQuestPlanner.parseQuestRows("Стимулируйте Производство Ресурсного Здания 1 раз(а) (0/1)\nКупите Ящик x1 (0/1)\nСовершите покупку в Магазине Альянса 1 раз(а) (0/1)\nУскорьте предметами на 180 мин. (0/180)")
        assertEquals(4, rows.size)
        assertEquals(DailyQuestPlanner.QuestOperation.UNKNOWN, rows[0].operation)
        assertEquals(DailyQuestPlanner.QuestOperation.FORBIDDEN, rows[1].operation)
        assertEquals(DailyQuestPlanner.QuestOperation.FORBIDDEN, rows[2].operation)
        assertEquals(DailyQuestPlanner.QuestOperation.FORBIDDEN, rows[3].operation)
        val plan = DailyQuestPlanner.toOrchestratorObservations(rows)
        assertEquals("unknown", plan.getJSONObject(0).getString("recognized_operation"))
        assertEquals("forbidden", plan.getJSONObject(1).getString("recognized_operation"))
    }

    @Test fun keepsInvalidProgressOutOfTheActionPlan() {
        assertEquals(0, DailyQuestPlanner.parseQuestRows("Соберите Еду (10/0)").size)
        assertEquals(0, DailyQuestPlanner.parseQuestRows("Соберите Еду (-1/5)").size)
    }


    @Test fun recognizesOverTargetProgressAsComplete() {
        val rows = DailyQuestPlanner.parseQuestRows(
            "Обучите Боец х250 (810/250)\nПолучите припасы со Склада Снабжения 5 раз(а) (5/5)\nПомогите Союзникам 10 раз(а) (12/10)"
        )
        assertEquals(3, rows.size)
        assertEquals(DailyQuestPlanner.ProgressState.COMPLETE, rows[0].state)
        assertEquals(DailyQuestPlanner.ProgressState.COMPLETE, rows[1].state)
        assertEquals(DailyQuestPlanner.ProgressState.COMPLETE, rows[2].state)
        assertEquals(DailyQuestPlanner.QuestOperation.UNKNOWN, rows[1].operation)
    }

    @Test fun blocksConsumableAndActionPointQuests() {
        val rows = DailyQuestPlanner.parseQuestRows(
            "Используйте ресурсный предмет x1 (0/1)\nИспользуйте Выносливость х20 (0/20)\nИспользуйте Очки Действия x20 (0/20)"
        )
        assertEquals(3, rows.size)
        rows.forEach { assertEquals(DailyQuestPlanner.QuestOperation.FORBIDDEN, it.operation) }
    }

    @Test fun assignsDifferentIdsToDuplicateQuestRows() {
        val rows = DailyQuestPlanner.parseQuestRows("Соберите Еду x30000 (0/30000)\nСоберите Еду x30000 (0/30000)")
        val observations = DailyQuestPlanner.toOrchestratorObservations(rows)
        assertEquals(2, observations.length())
        assertNotEquals(observations.getJSONObject(0).getString("quest_id"), observations.getJSONObject(1).getString("quest_id"))
    }

    @Test fun leavesUnrecognizedQuestOperationNonExecutable() {
        val rows = DailyQuestPlanner.parseQuestRows("Проведите исследование (0/1)")
        assertEquals(1, rows.size)
        assertEquals(DailyQuestPlanner.QuestOperation.UNKNOWN, rows.single().operation)
    }

    @Test fun neverClaimsToHaveExecutedAnAction() {
        val result = DailyQuestPlanner.decide("quests", "Суточный квест", listOf("Получить"))
        assertEquals("candidate_requires_executor_verification", result.reason)
    }
    @Test fun stableQuestReceiptIdDoesNotDependOnProgressOrVisualIndex() {
        val row = DailyQuestPlanner.QuestRow(
            title = "Помогите Союзникам 10 раз(а)",
            current = 10,
            required = 10,
            state = DailyQuestPlanner.ProgressState.COMPLETE,
            operation = DailyQuestPlanner.QuestOperation.ALLIANCE_HELP,
            catalogId = 20
        )
        val changedProgress = row.copy(current = 7, state = DailyQuestPlanner.ProgressState.IN_PROGRESS)
        val first = DailyQuestPlanner.stableQuestReceiptId(row)
        assertEquals(first, DailyQuestPlanner.stableQuestReceiptId(changedProgress))
        assertTrue(first.startsWith("quest-"))
        assertTrue(first.all { it.isLetterOrDigit() || it in "._:-" })

        val differentQuest = row.copy(title = "Соберите Сталь 6000 раз(а)", catalogId = 21)
        assertNotEquals(first, DailyQuestPlanner.stableQuestReceiptId(differentQuest))
    }

}
