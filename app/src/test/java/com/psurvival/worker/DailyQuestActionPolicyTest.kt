package com.psurvival.worker

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class DailyQuestActionPolicyTest {
    private fun validIntent(operation: String = "upgrade_building") = JSONObject()
        .put("operation", operation)
        .put("target", "Казармы")
        .put("target_unique", true)
        .put("costs_verified", true)
        .put("ordinary_resource_cost", JSONObject().put("food", 100).put("wood", 50))
        .put("verified_available_resources", JSONObject().put("food", 1000).put("wood", 500))

    @Test fun allowsOnlyReviewedOperationAfterAllIndependentChecks() {
        val result = DailyQuestActionPolicy.evaluate(validIntent(), "building", "Данные здания Казармы")
        assertEquals(DailyQuestActionPolicy.DecisionKind.ALLOW_TO_ADAPTER, result.kind)
        assertEquals(DailyQuestActionPolicy.Operation.UPGRADE_BUILDING, result.operation)
    }

    @Test fun blocksPurchaseAndPremiumCurrency() {
        val purchase = validIntent().put("purchase_required", true)
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.BLOCKED,
            DailyQuestActionPolicy.evaluate(purchase, "building", "Казармы").kind
        )
        val premium = validIntent().put("uses_premium_currency", true)
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.BLOCKED,
            DailyQuestActionPolicy.evaluate(premium, "building", "Казармы").kind
        )
    }

    @Test fun blocksRareResourcesAndConsumables() {
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.BLOCKED,
            DailyQuestActionPolicy.evaluate(
                validIntent().put("uses_rare_resources", true), "city", "Город"
            ).kind
        )
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.BLOCKED,
            DailyQuestActionPolicy.evaluate(
                validIntent().put("uses_speedups", true), "city", "Город"
            ).kind
        )
    }

    @Test fun rejectsUnknownOperationAndAmbiguousTarget() {
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.BLOCKED,
            DailyQuestActionPolicy.evaluate(validIntent("attack_enemy"), "map", "Карта").kind
        )
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            DailyQuestActionPolicy.evaluate(
                validIntent().put("target_unique", false), "building", "Казармы"
            ).kind
        )
    }

    @Test fun refusesMissingCostOrBalanceAndInsufficientResources() {
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            DailyQuestActionPolicy.evaluate(
                validIntent().put("ordinary_resource_cost", JSONObject()), "building", "Казармы"
            ).kind
        )
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.BLOCKED,
            DailyQuestActionPolicy.evaluate(
                validIntent().put("verified_available_resources", JSONObject().put("food", 10).put("wood", 10)),
                "building", "Казармы"
            ).kind
        )
    }

    @Test fun blocksMonetizationContextEvenIfIntentClaimsSafe() {
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.BLOCKED,
            DailyQuestActionPolicy.evaluate(validIntent(), "building", "Специальный набор купить за алмазы").kind
        )
    }

    @Test fun unknownScreenNeedsObservation() {
        assertEquals(
            DailyQuestActionPolicy.DecisionKind.NEEDS_OBSERVATION,
            DailyQuestActionPolicy.evaluate(validIntent(), "unknown", "").kind
        )
    }
}
