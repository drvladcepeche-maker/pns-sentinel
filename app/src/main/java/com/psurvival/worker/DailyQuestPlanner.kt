package com.psurvival.worker

/**
 * Conservative decision layer for daily-quest observations.
 *
 * This first iteration is intentionally advisory: it may identify a free reward
 * candidate, but it never dispatches a tap. The executor must independently
 * verify the active screen, exact target bounds, uniqueness and post-action state.
 */
internal object DailyQuestPlanner {
    enum class DecisionKind { OBSERVE_MORE, FREE_CLAIM_CANDIDATE, BLOCKED }

    data class Decision(
        val kind: DecisionKind,
        val reason: String,
        val targetText: String? = null,
    )

    private val claimLabels = setOf("получить", "забрать", "claim")
    private val purchaseSignals = listOf(
        "руб", "₽", "купить", "покупка", "пакет", "набор", "vip",
        "алмаз", "алмазы", "diamond", "purchase", "buy", "$", "€"
    )
    private val premiumSignals = listOf(
        "ускорител", "ускорение", "энерг", "вынослив", "алмаз",
        "редк", "преми", "ресурс", "золот"
    )

    fun decide(screenCategory: String, ocrText: String, visibleLabels: List<String>): Decision {
        if (screenCategory != "quests") {
            return Decision(DecisionKind.OBSERVE_MORE, "quest_screen_not_confirmed")
        }
        val normalized = normalize(ocrText)
        if (normalized.isBlank()) {
            return Decision(DecisionKind.OBSERVE_MORE, "empty_quest_observation")
        }
        if (purchaseSignals.any { normalized.contains(it) }) {
            return Decision(DecisionKind.BLOCKED, "purchase_or_monetization_context")
        }

        val labels = visibleLabels.map(::normalize)
        val claims = labels.filter { it in claimLabels }.distinct()
        if (claims.size != 1) {
            return Decision(
                DecisionKind.OBSERVE_MORE,
                if (claims.isEmpty()) "no_exact_claim_target" else "ambiguous_claim_targets"
            )
        }
        if (premiumSignals.any { normalized.contains(it) }) {
            return Decision(DecisionKind.BLOCKED, "potential_premium_or_rare_resource_context")
        }
        return Decision(
            DecisionKind.FREE_CLAIM_CANDIDATE,
            "candidate_requires_executor_verification",
            claims.single()
        )
    }

    private fun normalize(value: String): String =
        value.lowercase(java.util.Locale.ROOT)
            .replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}₽€$]+"), " ")
            .trim()
}
