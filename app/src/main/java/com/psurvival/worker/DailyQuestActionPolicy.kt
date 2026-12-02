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
        "train_troops" to Operation.TRAIN_TROOPS,
        "gather_resources" to Operation.GATHER_RESOURCES,
        "alliance_help" to Operation.ALLIANCE_HELP,
        "claim_free_reward" to Operation.CLAIM_FREE_REWARD,
        "collect_production" to Operation.COLLECT_PRODUCTION
    )

    private val forbiddenSignals = listOf(
        "purchase", "buy", "payment", "shop", "premium", "diamond",
        "алмаз", "преми", "покуп", "магазин", "донат", "ускорител",
        "ускорение", "редк", "легендар", "золот"
    )

    fun evaluate(
        intent: JSONObject,
        observedScreenCategory: String,
        observedScreenText: String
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

        val normalizedScreen = normalize(observedScreenText)
        if (forbiddenSignals.any { normalizedScreen.contains(normalize(it)) }) {
            return Decision(DecisionKind.BLOCKED, "forbidden_purchase_or_premium_context")
        }

        val costs = intent.optJSONObject("ordinary_resource_cost")
            ?: return Decision(DecisionKind.NEEDS_OBSERVATION, "resource_cost_not_fully_known")
        val available = intent.optJSONObject("verified_available_resources")
            ?: return Decision(DecisionKind.NEEDS_OBSERVATION, "resource_balance_not_verified")
        if (costs.length() == 0) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "empty_resource_cost_not_verified")
        }

        val keys = costs.keys().asSequence().toList()
        for (resource in keys) {
            val cost = costs.optLong(resource, -1L)
            val balance = available.optLong(resource, -1L)
            if (cost < 0L || balance < 0L) {
                return Decision(DecisionKind.NEEDS_OBSERVATION, "resource_amount_not_verified")
            }
            if (balance < cost) {
                return Decision(DecisionKind.BLOCKED, "insufficient_ordinary_resources")
            }
        }

        if (!intent.optBoolean("costs_verified", false)) {
            return Decision(DecisionKind.NEEDS_OBSERVATION, "resource_cost_not_verified")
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
