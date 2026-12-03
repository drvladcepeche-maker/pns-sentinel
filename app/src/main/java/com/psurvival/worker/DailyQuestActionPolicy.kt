package com.psurvival.worker

import org.json.JSONObject
import java.util.Locale

/**
 * Independent last-mile safety gate for Orchestrator-proposed daily-quest actions.
 *
 * This policy does not execute UI actions. It rejects an intent unless the plan
 * identifies a supported operation, unique target, verified screen, explicit
 * resource snapshot and fully-known ordinary-resource cost. The UI executor must
 * still re-observe the live screen and verify the resulting quest progress.
 */
internal object DailyQuestActionPolicy {
    enum class Operation {
        START_BUILDING,
        UPGRADE_BUILDING,
        RESEARCH_TECHNOLOGY,
        TRAIN_TROOPS,
        GATHER_RESOURCES,
        ALLIANCE_HELP,
        CLAIM_FREE_REWARD,
        COLLECT_PRODUCTION
    }

    enum class DecisionKind { ALLOW_TO_ADAPTER, BLOCKED, NEEDS_OBSERVATION }

    data class Decision(
        val kind: DecisionKind,
        val reason: String,
        val operation: Operation? = null,
        val target: String? = null
    )

    private val operationByWireName = mapOf(
        "start_building" to Operation.START_BUILDING,
        "upgrade_building" to Operation.UPGRADE_BUILDING,
        "research_technology" to Operation.RESEARCH_TECHNOLOGY,
        "train_troops" to Operation.TRAIN_TROOPS,
        "gather_resources" to Operation.GATHER_RESOURCES,
        "alliance_help" to Operation.ALLIANCE_HELP,
        "claim_free_reward" to Operation.CLAIM_FREE_REWARD,
        "collect_production" to Operation.COLLECT_PRODUCTION
    )

    private val ordinaryResources = setOf("food", "wood", "steel", "gas")
    private val allowedScreens = mapOf(
        Operation.START_BUILDING to setOf("city", "building"),
        Operation.UPGRADE_BUILDING to setOf("city", "building"),
        Operation.RESEARCH_TECHNOLOGY to setOf("city", "building"),
        Operation.TRAIN_TROOPS to setOf("city", "building"),
        Operation.GATHER_RESOURCES to setOf("map"),
        Operation.ALLIANCE_HELP to setOf("alliance"),
        Operation.CLAIM_FREE_REWARD to setOf("quests"),
        Operation.COLLECT_PRODUCTION to setOf("city", "building")
    )

    private val forbiddenSignals = listOf(
        "purchase", "buy", "payment", "shop", "premium", "diamond",
        "алмаз", "преми", "покуп", "магазин", "донат", "ускорител",
        "ускорение", "редк", "легендар", "золот"
    )

    fun evaluate(
        intent: JSONObject,
        observedScreenCategory: String,
        observedScreenText: String,
        observedOrdinaryResourceCost: JSONObject?,
        observedAvailableResources: JSONObject?,
        observedFreeActionProof: Boolean = false,
        observedCostSnapshotComplete: Boolean = false,
        observedBalanceSnapshotComplete: Boolean = false,
        observedActionCapacityAvailable: Boolean? = null
    ): Decision {
        val operationName = intent.optString("operation").trim().lowercase(Locale.ROOT)
        val operation = operationByWireName[operationName]
            ?: return Decision(DecisionKind.BLOCKED, "unsupported_or_unknown_operation")

        if (intent.optBoolean("purchase_required", false)) {
            return Decision(DecisionKind.BLOCKED, "purchase_required")
        }
        if (intent.optBoolean("uses_premium_currency", false)) {
            return Decision(DecisionKind.BLOCKED, "premium_currency_spend_forbidden")
        }
        if (intent.optBoolean("uses_rare_resources", false)) {
            return Decision(DecisionKind.BLOCKED, "rare_resource_spend_forbidden")
        }
        if (intent.optBoolean("uses_speedups", false) ||
            intent.optBoolean("uses_healing_items", false) ||
            intent.optBoolean("uses_teleport_items", false)
        ) {
            return Decision(DecisionKind.BLOCKED, "consumable_spend_forbidden")
        }

        val target = intent.optString("target").trim()
        if (target.isBlank() || target.length > 100) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "target_not_uniquely_identified")
        }
        if (!intent.optBoolean("target_unique", false)) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "target_not_uniquely_identified")
        }
        if (observedScreenCategory == "unknown" || observedScreenCategory.isBlank()) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "screen_not_classified")
        }
        if (observedScreenCategory !in allowedScreens.getValue(operation)) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "operation_not_supported_on_current_screen")
        }

        val normalizedScreen = normalize(observedScreenText)
        val normalizedTarget = normalize(target)
        if (normalizedTarget.isBlank() || Regex("\\b" + Regex.escape(normalizedTarget) + "\\b")
                .findAll(normalizedScreen).count() != 1
        ) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "target_not_uniquely_visible")
        }
        if (forbiddenSignals.any { normalizedScreen.contains(normalize(it)) }) {
            return Decision(DecisionKind.BLOCKED, "forbidden_purchase_or_premium_context")
        }
        val requiresCapacity = operation in setOf(
            Operation.START_BUILDING,
            Operation.UPGRADE_BUILDING,
            Operation.RESEARCH_TECHNOLOGY,
            Operation.TRAIN_TROOPS,
            Operation.GATHER_RESOURCES
        )
        if (requiresCapacity && observedActionCapacityAvailable == null) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "queue_or_march_capacity_not_verified")
        }
        if (requiresCapacity && observedActionCapacityAvailable == false) {
            return Decision(DecisionKind.BLOCKED, "queue_or_march_capacity_unavailable")
        }

        // Cost and balance must come from the worker's fresh OCR observation,
        // never from the Orchestrator payload.
        val costs = observedOrdinaryResourceCost
            ?: return Decision(DecisionKind.NEEDS_OBSERVATION, "resource_cost_not_fully_known")
        if (!observedCostSnapshotComplete) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "resource_cost_snapshot_incomplete")
        }
        val freeEligible = operation in setOf(
            Operation.ALLIANCE_HELP,
            Operation.CLAIM_FREE_REWARD,
            Operation.COLLECT_PRODUCTION
        )
        if (costs.length() == 0) {
            if (!freeEligible || !observedFreeActionProof) {
                return Decision(DecisionKind.NEEDS_OBSERVATION, "empty_resource_cost_not_verified")
            }
            return Decision(
                DecisionKind.ALLOW_TO_ADAPTER,
                "explicit_free_action_proof_verified_ui_adapter_must_reverify",
                operation,
                target
            )
        }
        val available = observedAvailableResources
            ?: return Decision(DecisionKind.NEEDS_OBSERVATION, "resource_balance_not_verified")
        if (!observedBalanceSnapshotComplete) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "resource_balance_snapshot_incomplete")
        }
        if (ordinaryResources.any { resource ->
                !available.has(resource) || available.optLong(resource, -1L) < 0L
            }
        ) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "ordinary_resource_balance_incomplete")
        }

        val keys = costs.keys().asSequence().toList()
        for (resource in keys) {
            if (resource !in ordinaryResources) {
                return Decision(DecisionKind.BLOCKED, "non_ordinary_resource_cost_forbidden")
            }
            val cost = costs.optLong(resource, -1L)
            val balance = available.optLong(resource, -1L)
            if (cost < 0L || balance < 0L) {
                return Decision(DecisionKind.NEEDS_OBSERVATION, "resource_amount_not_verified")
            }
            if (balance < cost) {
                return Decision(DecisionKind.BLOCKED, "insufficient_ordinary_resources")
            }
        }

        return Decision(
            DecisionKind.ALLOW_TO_ADAPTER,
            "safety_checks_passed_ui_adapter_must_reverify",
            operation,
            target
        )
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}
