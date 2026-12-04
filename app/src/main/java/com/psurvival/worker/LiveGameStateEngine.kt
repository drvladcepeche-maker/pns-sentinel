package com.psurvival.worker

/**
 * State-driven action gate. Recognition proposes a candidate; this engine decides
 * whether the candidate is safe to dispatch. It never performs Android actions.
 *
 * The first live-control vertical slice intentionally supports only verified,
 * free daily-point reward claims. Other action types remain unavailable until
 * separately specified and tested.
 */
internal class LiveGameStateEngine(
    private val selectedGamePackage: String,
    private val policy: Policy = Policy()
) {
    data class Policy(
        val maxActions: Int = 5,
        val maxObservationAgeMs: Long = 5_000L,
        val maxRunDurationMs: Long = 90_000L,
        val minConfidence: Double = 70.0
    )

    enum class ActionType { CLAIM_VERIFIED_FREE_DAILY_POINTS }

    data class Observation(
        val packageName: String,
        val observedAtMs: Long,
        val screenCategory: String,
        val ocrText: String,
        val fingerprint: String
    )

    data class Candidate(
        val type: ActionType,
        val selector: String,
        val progressText: String,
        val rewardText: String,
        val confidence: Double,
        val normalizedX: Int,
        val normalizedY: Int,
        val uniqueTarget: Boolean
    )

    sealed class Decision {
        data class Execute(val candidate: Candidate) : Decision()
        data class ObserveAgain(val reason: String) : Decision()
        data class Stop(val reason: String) : Decision()
    }

    fun evaluate(
        observation: Observation,
        candidate: Candidate?,
        nowMs: Long,
        startedAtMs: Long,
        verifiedActions: Int,
        attemptedFingerprints: Set<String>
    ): Decision {
        if (selectedGamePackage.isBlank() || observation.packageName != selectedGamePackage) {
            return Decision.Stop("selected_game_package_mismatch")
        }
        if (observation.observedAtMs > nowMs || nowMs - observation.observedAtMs > policy.maxObservationAgeMs) {
            return Decision.ObserveAgain("observation_stale_or_from_future")
        }
        if (startedAtMs > nowMs || nowMs - startedAtMs > policy.maxRunDurationMs) {
            return Decision.Stop("live_run_time_limit_reached")
        }
        if (verifiedActions >= policy.maxActions) {
            return Decision.Stop("verified_action_limit_reached")
        }
        if (observation.screenCategory != "quests") {
            return Decision.ObserveAgain("daily_quest_screen_not_confirmed")
        }
        if (observation.fingerprint.isBlank()) {
            return Decision.ObserveAgain("observation_fingerprint_missing")
        }
        if (observation.fingerprint in attemptedFingerprints) {
            return Decision.Stop("duplicate_observation_action_blocked")
        }

        val safety = DailyQuestPlanner.decide(
            observation.screenCategory,
            observation.ocrText,
            listOf("Получить")
        )
        if (safety.kind == DailyQuestPlanner.DecisionKind.BLOCKED) {
            return Decision.Stop(safety.reason)
        }
        val proposed = candidate ?: return Decision.ObserveAgain("no_action_candidate")
        if (proposed.type != ActionType.CLAIM_VERIFIED_FREE_DAILY_POINTS) {
            return Decision.Stop("action_type_not_allowed")
        }
        if (proposed.selector != "Получить" && proposed.selector != "Забрать" && proposed.selector != "Claim") {
            return Decision.Stop("action_selector_not_allowed")
        }
        if (!proposed.uniqueTarget) return Decision.ObserveAgain("action_target_not_unique")
        if (proposed.confidence < policy.minConfidence) return Decision.ObserveAgain("action_confidence_below_threshold")
        if (proposed.normalizedX !in 0..10_000 || proposed.normalizedY !in 0..10_000) {
            return Decision.Stop("action_target_out_of_bounds")
        }
        if (!DailyQuestPlanner.isCompletedDailyPointReward(proposed.progressText, proposed.rewardText)) {
            return Decision.Stop("free_daily_point_reward_not_verified")
        }
        return Decision.Execute(proposed)
    }

    /**
     * A tap is not a successful claim. Count it only after a fresh observation
     * proves the UI changed and the exact reward row is no longer present.
     */
    fun verifyTransition(
        before: Observation,
        after: Observation,
        candidate: Candidate,
        nowMs: Long
    ): Boolean {
        if (before.packageName != selectedGamePackage || after.packageName != selectedGamePackage) return false
        if (after.observedAtMs <= before.observedAtMs || after.observedAtMs > nowMs) return false
        if (nowMs - after.observedAtMs > policy.maxObservationAgeMs) return false
        if (after.screenCategory != "quests") return false
        if (before.fingerprint.isBlank() || after.fingerprint.isBlank()) return false
        if (before.fingerprint == after.fingerprint) return false
        val afterSafety = DailyQuestPlanner.decide(after.screenCategory, after.ocrText, emptyList())
        if (afterSafety.kind == DailyQuestPlanner.DecisionKind.BLOCKED) return false
        val afterText = after.ocrText.lowercase(java.util.Locale.ROOT).replace('ё', 'е')
        if (!afterText.contains("суточный") || !afterText.contains("пункты за суточные квесты")) return false
        val rewardText = candidate.rewardText.lowercase(java.util.Locale.ROOT).replace('ё', 'е')
        return rewardText.isNotBlank() && !afterText.contains(rewardText)
    }
}
