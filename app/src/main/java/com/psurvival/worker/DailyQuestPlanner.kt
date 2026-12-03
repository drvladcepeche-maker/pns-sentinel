package com.psurvival.worker

/**
 * Daily-quest observation normalizer.
 *
 * Quest identity is taken from the APK-derived catalog only when the visible
 * title matches a known task family. Unresolved and held task families remain
 * UNKNOWN; the planner must not infer an executable action from fuzzy OCR.
 */
internal object DailyQuestPlanner {
    enum class DecisionKind { OBSERVE_MORE, FREE_CLAIM_CANDIDATE, BLOCKED }
    data class Decision(val kind: DecisionKind, val reason: String, val targetText: String? = null)
    enum class QuestOperation { BUILD, UPGRADE, RESEARCH_TECHNOLOGY, TRAIN, GATHER, COLLECT_PRODUCTION, ALLIANCE_HELP, FORBIDDEN, UNKNOWN }
    enum class ProgressState { COMPLETE, IN_PROGRESS, INVALID }
    data class QuestRow(
        val title: String,
        val current: Long,
        val required: Long,
        val state: ProgressState,
        val operation: QuestOperation,
        val catalogId: Int? = null,
    )

    private val claimLabels = setOf("получить", "забрать", "claim")
    private val purchaseSignals = listOf("руб", "₽", "купить", "покупка", "пакет", "набор", "vip", "алмаз", "алмазы", "diamond", "purchase", "buy", "$", "€")
    private val premiumSignals = listOf("ускорител", "ускорение", "энерг", "вынослив", "алмаз", "редк", "преми", "золот")

    fun decide(screenCategory: String, ocrText: String, visibleLabels: List<String>): Decision {
        if (screenCategory != "quests") return Decision(DecisionKind.OBSERVE_MORE, "quest_screen_not_confirmed")
        val normalized = normalize(ocrText)
        if (normalized.isBlank()) return Decision(DecisionKind.OBSERVE_MORE, "empty_quest_observation")
        // Quest-board rows may describe purchases or premium actions as objectives.
        // They do not make the entire quest screen a shop. Inspect actual visible
        // controls here; each quest row is classified separately by classifyQuest().
        val normalizedLabels = visibleLabels.map(::normalize)
        if (normalizedLabels.any { label ->
                purchaseSignals.any { label.contains(normalize(it)) } ||
                    premiumSignals.any { label.contains(normalize(it)) }
            }
        ) return Decision(DecisionKind.BLOCKED, "purchase_or_premium_control_visible")
        val claims = normalizedLabels.filter { it in claimLabels }
        if (claims.size != 1) return Decision(DecisionKind.OBSERVE_MORE, if (claims.isEmpty()) "no_exact_claim_target" else "ambiguous_claim_targets")
        return Decision(DecisionKind.FREE_CLAIM_CANDIDATE, "candidate_requires_executor_verification", claims.single())
    }

    /**
     * Canonical APK quest IDs:
     * 1 building, 2 technology, 3-6 troop classes, 8/9/17/18 consumables,
     * 10-15 social/hero/combat, 19-21 alliance/supply, 23-38 special tasks.
     * Held or unresolved rows deliberately map to UNKNOWN.
     */
    private fun classifyQuest(title: String): Pair<Int?, QuestOperation> {
        val value = normalize(title)
        fun has(vararg markers: String) = markers.any { value.contains(normalize(it)) }

        return when {
            has("купите ящик", "купить ящик", "buy one crate") ->
                23 to QuestOperation.FORBIDDEN
            has("покупка в руинном магазине", "покупка в магазине руин", "купить в руинном магазине", "buy in ruins shop") ->
                30 to QuestOperation.FORBIDDEN
            has("покупка в магазине альянса", "купить в магазине альянса", "buy in alliance shop") ->
                34 to QuestOperation.FORBIDDEN
            has("покупка в редкоземельном магазине", "купить в редкоземельном магазине") ->
                null to QuestOperation.FORBIDDEN
            has("покупка", "совершите покупку", "купите", "купить", "purchase", "buy") ->
                null to QuestOperation.FORBIDDEN
            has("ускорьте предметами", "используйте ускорители", "используйте ускорение", "use speedups") ->
                8 to QuestOperation.FORBIDDEN
            has("используйте ресурсный предмет", "use resource item") ->
                9 to QuestOperation.FORBIDDEN
            has("используйте выносливость", "используйте 20 энергии", "use stamina") ->
                17 to QuestOperation.FORBIDDEN
            has("используйте очки действия", "use action points") ->
                18 to QuestOperation.FORBIDDEN
            has("испытание руин", "участвуйте в руинах", "participate in ruins trial") ->
                14 to QuestOperation.FORBIDDEN
            has("логово зомби", "победите зомби", "defeat zombie lair") ->
                15 to QuestOperation.FORBIDDEN
            has("дуэли героев", "дуэль героев", "hero duel") ->
                32 to QuestOperation.FORBIDDEN
            has("главном испытании", "главное испытание", "main challenge") ->
                35 to QuestOperation.FORBIDDEN
            has("улучшите лагерь стрелков", "улучшите здание", "upgrade building") ->
                1 to QuestOperation.UPGRADE
            has("улучшите технологию", "исследуйте технологию", "research technology") ->
                2 to QuestOperation.RESEARCH_TECHNOLOGY
            has("обучите боец", "обучите бойцов", "train fighter") ->
                3 to QuestOperation.TRAIN
            has("обучите наездник", "обучите наездников", "train rider") ->
                4 to QuestOperation.TRAIN
            has("обучите стрелок", "обучите стрелков", "train shooter") ->
                5 to QuestOperation.TRAIN
            has("обучите транспорт", "обучите транспорт", "train transport") ->
                6 to QuestOperation.TRAIN
            has("соберите еду", "сбор еды", "gather food") ->
                24 to QuestOperation.GATHER
            has("соберите дерево", "сбор дерева", "gather wood") ->
                25 to QuestOperation.GATHER
            has("соберите сталь", "сбор стали", "gather steel") ->
                26 to QuestOperation.GATHER
            has("соберите газ", "сбор газа", "gather gas", "resource type 5") ->
                27 to QuestOperation.UNKNOWN
            has("помогите союзникам", "помощь альянсу", "help allies", "alliance help") ->
                20 to QuestOperation.ALLIANCE_HELP
            has("наем в ноевой таверне", "наём в ноевой таверне", "recruit in noah") ->
                10 to QuestOperation.UNKNOWN
            has("похвалите игрока", "похвала игрока", "praise a player") ->
                11 to QuestOperation.UNKNOWN
            has("улучшите героя", "улучшение героя", "upgrade hero") ->
                12 to QuestOperation.UNKNOWN
            has("улучшите чип", "улучшение чипа", "upgrade chip") ->
                13 to QuestOperation.UNKNOWN
            has("склад снабжения", "припасы со склада", "supply warehouse") ->
                19 to QuestOperation.UNKNOWN
            has("пожертвуйте в технологию альянса", "вклад в технологию альянса", "donate to alliance technology") ->
                21 to QuestOperation.UNKNOWN
            has("улучшите экипировку", "улучшение экипировки", "upgrade equipment") ->
                28 to QuestOperation.UNKNOWN
            has("стимулируйте производство ресурсного здания", "стимулируйте производство", "stimulate resource building production") ->
                29 to QuestOperation.UNKNOWN
            has("улучшите модуль", "улучшение модуля", "upgrade module") ->
                33 to QuestOperation.UNKNOWN
            has("биомодификатор", "biomodifier research") ->
                36 to QuestOperation.UNKNOWN
            has("создайте нано оружие", "создайте нанооружие", "nano weapon") ->
                37 to QuestOperation.UNKNOWN
            has("тренировочная симуляция", "training simulation") ->
                38 to QuestOperation.UNKNOWN
            else -> null to QuestOperation.UNKNOWN
        }
    }

    /** Parses rows with a complete numeric progress fraction; incomplete OCR rows are discarded. */
    fun parseQuestRows(ocrText: String): List<QuestRow> {
        return ocrText.lineSequence().mapNotNull { rawLine ->
            val line = rawLine.trim()
            val open = line.lastIndexOf('(')
            val close = line.lastIndexOf(')')
            if (open <= 0 || close <= open) return@mapNotNull null
            val fraction = line.substring(open + 1, close).trim().split('/')
            if (fraction.size != 2) return@mapNotNull null
            val current = fraction[0].trim().replace(",", "").toLongOrNull() ?: return@mapNotNull null
            val required = fraction[1].trim().replace(",", "").toLongOrNull() ?: return@mapNotNull null
            val title = line.substring(0, open).trim().trim('-', '•', ':')
            if (title.isBlank() || required <= 0L || current < 0L) return@mapNotNull null
            val (catalogId, operation) = classifyQuest(title)
            QuestRow(
                title = title,
                current = current,
                required = required,
                state = if (current >= required) ProgressState.COMPLETE else ProgressState.IN_PROGRESS,
                operation = operation,
                catalogId = catalogId,
            )
        }.toList()
    }

    fun toOrchestratorObservations(rows: List<QuestRow>): org.json.JSONArray {
        val observations = org.json.JSONArray()
        rows.forEachIndexed { index, row ->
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
            val questId = row.catalogId?.let { "apk_${it}_$index" } ?: run {
                val identityMaterial = normalize(row.title) + "|" + row.required + "|" + index
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(identityMaterial.toByteArray(Charsets.UTF_8))
                    .joinToString("") { "%02x".format(it) }
                "ocr_" + digest.take(24)
            }
            observations.put(org.json.JSONObject()
                .put("quest_id", questId)
                .put("title", row.title.take(200))
                .put("current", row.current)
                .put("required", row.required)
                .put("recognized_operation", operation))
        }
        return observations
    }

    /**
     * Stable receipt identity for a quest row within one observed daily-board scope.
     * Current progress and visual row index are excluded so a retry cannot replay
     * the same claim after the points counter changes.
     */
    fun stableQuestReceiptId(row: QuestRow): String {
        val identityMaterial = (row.catalogId?.let { "catalog:$it" } ?: normalize(row.title)) + "|" + row.required
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(identityMaterial.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return "quest-" + digest.take(32)
    }

    fun isCompletedDailyPointReward(progressText: String, rewardLineText: String): Boolean {
        val progress = Regex("""([0-9][0-9,]*)\s*/\s*([0-9][0-9,]*)""").find(progressText) ?: return false
        val current = progress.groupValues[1].replace(",", "").toLongOrNull() ?: return false
        val required = progress.groupValues[2].replace(",", "").toLongOrNull() ?: return false
        if (required <= 0L || current < required) return false
        val reward = normalize(rewardLineText)
        return Regex("""награда\s+5\s+пкт""").containsMatchIn(reward) &&
            !purchaseSignals.any { normalize(rewardLineText).contains(normalize(it)) } &&
            !premiumSignals.any { normalize(rewardLineText).contains(normalize(it)) }
    }

    private fun normalize(value: String): String =
        value.lowercase(java.util.Locale.ROOT).replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}₽€$]+"), " ").trim()
}
