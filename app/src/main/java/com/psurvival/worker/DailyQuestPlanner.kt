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

    enum class QuestOperation { BUILD, UPGRADE, RESEARCH_TECHNOLOGY, TRAIN, GATHER, COLLECT_PRODUCTION, ALLIANCE_HELP, FORBIDDEN, UNKNOWN }
    enum class ProgressState { COMPLETE, IN_PROGRESS, INVALID }

    data class QuestRow(
        val title: String,
        val current: Long,
        val required: Long,
        val state: ProgressState,
        val operation: QuestOperation,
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
    /**
     * Parses only OCR lines that contain both a recognizable task verb and a
     * numeric current/required fraction. It never turns an unrecognized row
     * into an executable operation.
     */
    fun parseQuestRows(ocrText: String): List<QuestRow> {
        return ocrText.lineSequence().mapNotNull { rawLine ->
            val line = rawLine.trim()
            val open = line.lastIndexOf('(')
            val close = line.lastIndexOf(')')
            if (open <= 0 || close <= open) return@mapNotNull null
            val fraction = line.substring(open + 1, close).trim().split('/')
            if (fraction.size != 2) return@mapNotNull null
            val current = fraction[0].trim().replace(",", "").toLongOrNull()
                ?: return@mapNotNull null
            val required = fraction[1].trim().replace(",", "").toLongOrNull()
                ?: return@mapNotNull null
            val title = line.substring(0, open).trim().trim('-', '•', ':')
            if (title.isBlank() || required <= 0L || current < 0L) return@mapNotNull null
            val normalized = normalize(title)
            val operation = when {
                listOf("купите", "совершите покупку", "покупка в руинном магазине", "покупка в редкоземельном магазине", "покупка в магазине альянса", "ускорьте предметами")
                    .any { normalized.contains(normalize(it)) } -> QuestOperation.FORBIDDEN
                listOf("стимулируйте производство ресурсного здания", "collect production")
                    .any { normalized.contains(normalize(it)) } -> QuestOperation.COLLECT_PRODUCTION
                listOf("помогите союзникам", "помощь альянсу", "help allies", "alliance help")
                    .any { normalized.contains(normalize(it)) } -> QuestOperation.ALLIANCE_HELP
                listOf("соберите", "сбор ресурсов", "gather", "collect resources")
                    .any { normalized.contains(normalize(it)) } -> QuestOperation.GATHER
                listOf("улучшите технологию", "исследуйте технологию", "research technology")
                    .any { normalized.contains(normalize(it)) } -> QuestOperation.RESEARCH_TECHNOLOGY
                listOf("улучшите здание", "улучшение здания", "upgrade building")
                    .any { normalized.contains(normalize(it)) } -> QuestOperation.UPGRADE
                listOf("постройте", "строительство", "build")
                    .any { normalized.contains(normalize(it)) } -> QuestOperation.BUILD
                listOf("обучите", "тренировка войск", "train troops")
                    .any { normalized.contains(normalize(it)) } -> QuestOperation.TRAIN
                else -> QuestOperation.UNKNOWN
            }
            QuestRow(
                title = title,
                current = current,
                required = required,
                state = if (current >= required) ProgressState.COMPLETE else ProgressState.IN_PROGRESS,
                operation = operation
            )
        }.toList()
    }

    fun toOrchestratorObservations(rows: List<QuestRow>): org.json.JSONArray {
        val observations = org.json.JSONArray()
        rows.forEach { row ->
            val operation = when (row.operation) {
                QuestOperation.BUILD -> "build"
                QuestOperation.UPGRADE -> "upgrade"
                QuestOperation.RESEARCH_TECHNOLOGY -> "research"
                QuestOperation.TRAIN -> "train"
                QuestOperation.GATHER -> "gather"
                QuestOperation.ALLIANCE_HELP -> "alliance_help"
                QuestOperation.COLLECT_PRODUCTION -> "collect"
                QuestOperation.FORBIDDEN -> "forbidden"
                QuestOperation.UNKNOWN -> "unknown"
            }
            val normalizedTitle = normalize(row.title)
            val digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(normalizedTitle.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            observations.put(
                org.json.JSONObject()
                    .put("quest_id", "ocr_${digest.take(24)}")
                    .put("title", row.title.take(200))
                    .put("current", row.current)
                    .put("required", row.required)
                    .put("recognized_operation", operation)
            )
        }
        return observations
    }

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
