package com.psurvival.worker

import org.json.JSONArray
import org.json.JSONObject

/**
 * Defense-in-depth validation for the PNS Sentinel-owned scenario catalog.
 * Only named, reviewed presets are accepted; custom steps fail closed.
 */
internal object ScenarioSafetyPolicy {
    private data class Preset(
        val stepTypes: List<String>,
        val tapCoordinates: Map<Int, Pair<Int, Int>> = emptyMap(),
        val ocrTaps: Map<Int, String> = emptyMap(),
        val screenAssertions: Map<Int, String> = emptyMap(),
        val waits: Map<Int, Long> = emptyMap(),
        val dailyClaimMax: Int? = null,
    )

    private fun inspectPreset(word: String, category: String) = Preset(
        stepTypes = listOf(
            "launch_app", "wait", "assert_screen", "tap_ocr_word", "wait",
            "assert_screen", "capture_ui", "back", "wait", "assert_screen", "capture_ui",
        ),
        ocrTaps = mapOf(3 to word),
        screenAssertions = mapOf(2 to "city", 5 to category, 9 to "city"),
        waits = mapOf(1 to 8_000L, 4 to 1_200L, 8 to 500L),
    )

    private val presets = mapOf(
        "city_check" to Preset(
            stepTypes = listOf("launch_app", "wait", "assert_screen", "capture_ui"),
            screenAssertions = mapOf(2 to "city"),
            waits = mapOf(1 to 8_000L),
        ),
        "screen_snapshot" to Preset(
            stepTypes = listOf("launch_app", "wait", "capture_ui"),
            waits = mapOf(1 to 8_000L),
        ),
        "daily_quests" to Preset(
            stepTypes = listOf(
                "launch_app", "wait", "ensure_city", "tap_ocr_word",
                "wait", "assert_screen", "tap_ocr_word", "wait",
                "assert_screen", "daily_quest_claims", "capture_ui",
            ),
            ocrTaps = mapOf(3 to "Квесты", 6 to "Суточный"),
            screenAssertions = mapOf(5 to "quests", 8 to "quests"),
            waits = mapOf(1 to 8_000L, 4 to 1_200L, 7 to 1_200L),
            dailyClaimMax = 5,
        ),
        "quests_overview" to inspectPreset("Квесты", "quests"),
        "events_overview" to inspectPreset("События", "events"),
        "heroes_overview" to inspectPreset("Герои", "heroes"),
        "world_map_overview" to inspectPreset("Карта", "map"),
        "shooter_camp_roundtrip" to Preset(
            stepTypes = listOf(
                "launch_app", "wait", "assert_screen", "tap_coordinates",
                "wait", "tap_coordinates", "wait", "assert_screen",
                "capture_ui", "back", "back", "wait", "tap_coordinates",
                "wait", "assert_screen", "capture_ui",
            ),
            tapCoordinates = mapOf(
                3 to (363 to 625),
                5 to (234 to 730),
                12 to (200 to 900),
            ),
            screenAssertions = mapOf(2 to "city", 7 to "building", 14 to "city"),
            waits = mapOf(1 to 8_000L, 4 to 1_000L, 6 to 1_000L, 11 to 500L, 13 to 800L),
        ),
    )

    private fun validateFieldExploration(
        scenarioName: String,
        steps: JSONArray,
        selectedGamePackage: String
    ): String? {
        val allowedScreenCategories = setOf(
            "city", "building", "quests", "map", "heroes", "alliance", "mail", "events", "battle"
        )
        val blockedTerms = listOf(
            "купить", "покуп", "магазин", "премиум", "алмаз",
            "diamond", "gem", "buy", "purchase", "store", "shop", "vip", "pack", "bundle"
        )
        fun exactKeys(step: JSONObject, required: Set<String>, optional: Set<String> = emptySet()): Boolean {
            val keys = mutableSetOf<String>()
            val iterator = step.keys()
            while (iterator.hasNext()) keys.add(iterator.next())
            return keys.containsAll(required) && keys.all { it in required || it in optional }
        }
        fun safeSelector(value: String): Boolean {
            val normalized = value.lowercase(java.util.Locale.ROOT).replace('ё', 'е')
            return blockedTerms.none { normalized.contains(it) }
        }

        var observed = false
        var observationAgeMs = 0L
        var actions = 0
        var observations = 0
        var postActionObservation = false
        var gatherActionSeen = false
        var mapBeforeGather = false
        var mapAfterGather = false
        var questBeforeGather = false
        var questAfterGather = false

        fun observe(category: String? = null) {
            observed = true
            observationAgeMs = 0L
            observations++
            if (actions > 0) postActionObservation = true
            when (category) {
                "map" -> if (gatherActionSeen) mapAfterGather = true else mapBeforeGather = true
                "quests" -> if (gatherActionSeen) questAfterGather = true else questBeforeGather = true
            }
        }
        fun consumeAction(): String? {
            if (!observed || observationAgeMs > 5_000L) {
                return "Capture or classify a fresh screen before every interactive action"
            }
            actions++
            observed = false
            observationAgeMs = 0L
            postActionObservation = false
            return null
        }
        fun validateSelector(value: String): String? {
            if (value.isBlank() || value.length > 120) return "Interactive selectors must be 1–120 characters"
            if (!safeSelector(value)) return "Purchase, premium, shop, and currency selectors are blocked"
            val normalized = value.lowercase(java.util.Locale.ROOT).replace('ё', 'е')
            if (listOf("собрать", "сбор", "gather").any { normalized.contains(it) }) {
                gatherActionSeen = true
            }
            return null
        }

        if (steps.length() !in 1..30) return "Interactive scenario must contain 1–30 steps"
        for (index in 0 until steps.length()) {
            val step = steps.optJSONObject(index)
                ?: return "Interactive scenario contains an invalid step at index $index"
            when (step.optString("type")) {
                "launch_app" -> {
                    if (!exactKeys(step, setOf("type", "package_name")) ||
                        step.optString("package_name") != selectedGamePackage
                    ) return "launch_app must target only the selected game package"
                    observed = false
                    observationAgeMs = 0L
                }
                "wait" -> {
                    if (!exactKeys(step, setOf("type", "duration_ms")) ||
                        step.opt("duration_ms") !is Number
                    ) return "Interactive wait has missing or unexpected fields"
                    val duration = step.optLong("duration_ms", -1L)
                    if (duration !in 250L..10_000L) return "Interactive wait must be 250–10000 ms"
                    if (observed) {
                        observationAgeMs += duration
                        if (observationAgeMs > 5_000L) observed = false
                    }
                }
                "capture_ui" -> {
                    if (!exactKeys(step, setOf("type"))) return "capture_ui has unexpected fields"
                    observe()
                }
                "ensure_city" -> {
                    if (!exactKeys(step, setOf("type"))) return "ensure_city has unexpected fields"
                    observe("city")
                }
                "assert_screen" -> {
                    if (!exactKeys(step, setOf("type", "category"))) {
                        return "assert_screen has missing or unexpected fields"
                    }
                    val category = step.optString("category").trim().lowercase(java.util.Locale.ROOT)
                    if (category !in allowedScreenCategories) return "assert_screen category is unsupported"
                    observe(category)
                }
                "tap_text", "tap_description", "tap_ocr_word" -> {
                    val type = step.optString("type")
                    val selectorKey = if (type == "tap_description") "description" else "text"
                    val optional = if (type == "tap_ocr_word") setOf("offset_x_px", "offset_y_px") else emptySet()
                    if (!exactKeys(step, setOf("type", selectorKey), optional)) {
                        return "$type has missing or unexpected fields"
                    }
                    val selector = step.optString(selectorKey).trim()
                    val selectorError = validateSelector(selector)
                    if (selectorError != null) return selectorError
                    if (type == "tap_ocr_word") {
                        if (selector.any { it.isWhitespace() } ||
                            (step.has("offset_x_px") && step.optInt("offset_x_px", Int.MIN_VALUE) != 0) ||
                            (step.has("offset_y_px") && step.optInt("offset_y_px", Int.MIN_VALUE) != 0)
                        ) return "tap_ocr_word requires one word and zero offsets"
                    }
                    val actionError = consumeAction()
                    if (actionError != null) return actionError
                }
                "tap_coordinates", "tap_relative", "tap_point" -> {
                    if (!exactKeys(step, setOf("type", "x", "y")) ||
                        step.opt("x") !is Number || step.opt("y") !is Number
                    ) return "Tap coordinates have missing or unexpected fields"
                    val x = step.optInt("x", -1)
                    val y = step.optInt("y", -1)
                    if (x !in 0..10_000 || y !in 0..10_000) return "Tap coordinates must be in the normalized 0–10000 range"
                    val actionError = consumeAction()
                    if (actionError != null) return actionError
                }
                "swipe" -> {
                    if (!exactKeys(
                        step,
                        setOf("type", "start_x", "start_y", "end_x", "end_y", "duration_ms")
                    )) return "swipe has missing or unexpected fields"
                    val coordinates = listOf(
                        step.optInt("start_x", -1), step.optInt("start_y", -1),
                        step.optInt("end_x", -1), step.optInt("end_y", -1)
                    )
                    if (coordinates.any { it !in 0..10_000 }) return "Swipe coordinates must be 0–10000"
                    val duration = step.optLong("duration_ms", -1L)
                    if (duration !in 100L..10_000L) return "Swipe duration must be 100–10000 ms"
                    val actionError = consumeAction()
                    if (actionError != null) return actionError
                }
                "back" -> {
                    if (!exactKeys(step, setOf("type"))) return "back has unexpected fields"
                    val actionError = consumeAction()
                    if (actionError != null) return actionError
                }
                else -> return "Unsupported interactive step at index $index: ${step.optString("type")}"
            }
            if (actions > 30) return "Interactive action count exceeds the 30-step envelope"
        }

        if (actions < 1) return "Interactive scenario must contain at least one action"
        if (!observed || !postActionObservation) {
            return "Interactive scenario must finish with a fresh observation after its last action"
        }
        if (scenarioName == "resource_march") {
            if (actions < 2 || observations < 2 || !mapBeforeGather ||
                !mapAfterGather || !gatherActionSeen
            ) return "Resource march requires a reviewed map, a gather action, and a post-action map observation"
        }
        if (scenarioName == "daily_quest_action") {
            if (actions < 2 || !questBeforeGather || !mapBeforeGather ||
                !gatherActionSeen || !questAfterGather
            ) return "Daily quest action requires quest and map observations, a resource gather action, and a post-action quest observation"
        }
        return null
    }

    fun validate(scenarioName: String, steps: JSONArray, selectedGamePackage: String): String? {
        if (steps.length() !in 1..30) return "Scenario step count must be between 1 and 30"
        if (scenarioName == "custom") return "Custom scenarios are disabled for the PNS Sentinel Worker"
        if (scenarioName in setOf("field_exploration", "resource_march", "daily_quest_action")) {
            val error = validateFieldExploration(scenarioName, steps, selectedGamePackage)
            if (error != null) return error
            if (scenarioName == "resource_march") {
                val actions = (0 until steps.length()).mapNotNull { steps.optJSONObject(it) }
                    .count { it.optString("type") in setOf("tap_text", "tap_description", "tap_ocr_word", "tap_coordinates", "tap_relative", "tap_point", "swipe", "back") }
                val observations = (0 until steps.length()).mapNotNull { steps.optJSONObject(it) }
                    .count { it.optString("type") in setOf("capture_ui", "assert_screen", "ensure_city") }
                if (actions < 2 || observations < 2) return "Resource march requires at least two observed UI actions and two observations"
            }
            if (scenarioName == "daily_quest_action") {
                val actions = (0 until steps.length()).mapNotNull { steps.optJSONObject(it) }
                    .count { it.optString("type") in setOf("tap_text", "tap_description", "tap_ocr_word", "tap_coordinates", "tap_relative", "tap_point", "swipe", "back") }
                if (actions < 1) return "Daily quest action requires at least one observed UI action"
            }
            return null
        }

        val preset = presets[scenarioName] ?: return "Unknown built-in scenario: $scenarioName"
        if (steps.length() != preset.stepTypes.size) return "Built-in scenario step count mismatch: $scenarioName"

        for (index in preset.stepTypes.indices) {
            val step = steps.optJSONObject(index)
                ?: return "Built-in scenario contains an invalid step at index $index"
            if (step.optString("type") != preset.stepTypes[index]) {
                return "Built-in scenario step type mismatch at index $index"
            }
            if (index == 0 && step.optString("package_name") != selectedGamePackage) {
                return "Built-in scenario launch package does not match the selected game"
            }
            preset.waits[index]?.let { expected ->
                if (step.optLong("duration_ms", Long.MIN_VALUE) != expected) {
                    return "Built-in scenario wait mismatch at index $index"
                }
            }
            preset.screenAssertions[index]?.let { expected ->
                if (step.optString("category") != expected) {
                    return "Built-in scenario screen assertion mismatch at index $index"
                }
            }
            preset.tapCoordinates[index]?.let { expected ->
                if (step.optInt("x", Int.MIN_VALUE) != expected.first ||
                    step.optInt("y", Int.MIN_VALUE) != expected.second
                ) return "Built-in scenario tap target mismatch at index $index"
            }
            if (preset.dailyClaimMax != null && index == 9 &&
                step.optInt("max_claims", -1) != preset.dailyClaimMax
            ) return "Daily quest claim limit mismatch"
            preset.ocrTaps[index]?.let { expected ->
                if (step.optString("text") != expected) {
                    return "Built-in scenario OCR target mismatch at index $index"
                }
                if (step.optInt("offset_x_px", 0) != 0 || step.optInt("offset_y_px", 0) != 0) {
                    return "Built-in scenario OCR tap offsets must remain zero at index $index"
                }
            }
        }
        return null
    }
}
