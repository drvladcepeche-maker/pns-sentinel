package com.psurvival.worker

/**
 * Conservative decision layer for daily-quest observations.
 *
 * This decision layer only identifies a potential free reward. The executor must
 * independently verify the active screen, exact OCR target, uniqueness, bounds,
 * and post-action state before it dispatches any tap.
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
        "редк", "преми", "золот"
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
        val claims = labels.filter { it in claimLabels }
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

    /**
     * A daily quest row is claimable only when OCR finds a completed numeric
     * progress fraction and the adjacent reward line explicitly says +5 Pkt.
     * This avoids treating a red "Перейти" action or a resource/purchase offer
     * as a reward claim when Unity fails to OCR the gold button caption.
     */
    fun isCompletedDailyPointReward(progressText: String, rewardLineText: String): Boolean {
        val progress = Regex("""([0-9][0-9,]*)\s*/\s*([0-9][0-9,]*)""")
            .find(progressText) ?: return false
        val current = progress.groupValues[1].replace(",", "").toLongOrNull() ?: return false
        val required = progress.groupValues[2].replace(",", "").toLongOrNull() ?: return false
        if (required <= 0L || current < required) return false
        val reward = normalize(rewardLineText)
        return Regex("""награда\s+5\s+пкт""").containsMatchIn(reward) &&
            !purchaseSignals.any { normalize(rewardLineText).contains(normalize(it)) } &&
            !premiumSignals.any { normalize(rewardLineText).contains(normalize(it)) }
    }

    private fun normalize(value: String): String =
        value.lowercase(java.util.Locale.ROOT)
            .replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}₽€$]+"), " ")
            .trim()
}

[executed on device: Debian (eb4108a3-7d1c-4c16-8ebb-3e44f93e76dc)]