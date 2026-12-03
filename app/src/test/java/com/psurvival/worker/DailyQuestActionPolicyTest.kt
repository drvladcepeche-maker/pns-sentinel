package com.psurvival.worker

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class DailyQuestActionPolicyTest {
    private fun intent(operation: String = "upgrade_building") = JSONObject()
        .put("operation", operation)
        .put("target", "Казармы")
        .put("target_unique", true)

    private fun evaluate(
        value: JSONObject = intent(),
        screen: String = "building",
        text: String = "Данные здания Казармы",
        costs: JSONObject? = JSONObject().put("food", 100).put("wood", 50),
        available: JSONObject? = JSONObject().put("food", 1000).put("wood", 500).put("steel", 200).put("gas", 100),
        freeProof: Boolean = false,
        costComplete: Boolean = true,
        balanceComplete: Boolean = true,
        capacityAvailable: Boolean? = true
    ) = DailyQuestActionPolicy.evaluate(
        value, screen, text, costs, available, freeProof,
        observedCostSnapshotComplete = costComplete,
        observedBalanceSnapshotComplete = balanceComplete,
        observedActionCapacityAvailable = capacityAvailable
    )

    @Test fun allowsReviewedOperationAfterIndependentChecks() {
        val result = evaluate()
        assertEquals(DailyQuestActionPolicy.DecisionKind.ALLOW_TO_ADAPTER, result.kind)
        assertEquals(DailyQuestActionPolicy.Operation.UPGRADE_BUILDING, result.operation)
    }

    @Test fun blocksPurchasePremiumRareResourcesAndConsumables() {
        assertEquals(DailyQuestActionPolicy.DecisionKind.BLOCKED,
            evaluate(intent().put("purchase_required", true)).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.BLOCKED,
            evaluate(intent().put("uses_premium_currency", true)).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.BLOCKED,
            evaluate(intent().put("uses_rare_resources", true)).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.BLOCKED,
            evaluate(intent().put("uses_speedups", true)).kind)
    }

    @Test fun rejectsUnknownOperationAndAmbiguousTarget() {
        assertEquals(DailyQuestActionPolicy.DecisionKind.BLOCKED,
            evaluate(intent("attack_enemy"), "map", "Карта").kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(intent().put("target_unique", false)).kind)
    }

    @Test fun rejectsTargetNotUniquelyVisibleAndWrongScreen() {
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(text = "Казармы Казармы").kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(screen = "map", text = "Казармы").kind)
    }

    @Test fun requiresFreshWorkerObservedCostsAndBalances() {
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(costs = null).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(costComplete = false).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(balanceComplete = false).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(capacityAvailable = null).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(available = null).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(available = JSONObject().put("food", 1000).put("wood", 500)
                .put("steel", 200)).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(costs = JSONObject()).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.BLOCKED,
            evaluate(available = JSONObject().put("food", 10).put("wood", 10)
                .put("steel", 200).put("gas", 100)).kind)
        assertEquals(DailyQuestActionPolicy.DecisionKind.BLOCKED,
            evaluate(costs = JSONObject().put("diamonds", 1)).kind)
    }


    @Test fun freeActionsRequireIndependentExplicitFreeProof() {
        val helpIntent = intent("alliance_help").put("target", "Помочь")
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(helpIntent, screen = "alliance", text = "Помощь Альянса Помочь", costs = JSONObject(), freeProof = false).kind
        )
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.ALLOW_TO_ADAPTER,
            evaluate(helpIntent, screen = "alliance", text = "Помощь Альянса Помочь", costs = JSONObject(), freeProof = true).kind
        )
    }


    @Test fun acceptsAnExplicitZeroCostOnlyWhenAllBalancesAreVerified() {
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.ALLOW_TO_ADAPTER,
            evaluate(costs = JSONObject().put("wood", 0)).kind
        )
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(costs = JSONObject()).kind
        )
    }

    @Test fun blocksMonetizationContextEvenIfIntentClaimsSafe() {
        assertEquals(DailyQuestActionPolicy.DecisionKind.BLOCKED,
            evaluate(text = "Казармы Специальный набор купить за алмазы").kind)
    }

    @Test fun unknownScreenNeedsObservation() {
        assertEquals(DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            evaluate(screen = "unknown", text = "").kind)
    }
}
