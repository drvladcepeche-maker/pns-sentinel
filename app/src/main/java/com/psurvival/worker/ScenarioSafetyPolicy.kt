package com.psurvival.worker

import org.json.JSONArray

/**
 * Defense-in-depth validation for Telegram built-in presets.
 * Custom routines retain the existing user-configured step support. Named presets
 * are pinned to reviewed step sequences so altered payloads cannot silently change them.
 */
internal object ScenarioSafetyPolicy {
    private data class Preset(
        val stepTypes: List<String>,
        val tapCoordinates: Map<Int, Pair<Int, Int>> = emptyMap(),
        val ocrTaps: Map<Int, String> = emptyMap(),
        val screenAssertions: Map<Int, String> = emptyMap(),
        val waits: Map<Int, Long> = emptyMap(),
        val dailyClaimMax: Int? = null,
        val requiredDisplaySize: Pair<Int, Int>? = null,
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
        "daily_quests_autonomous" to Preset(
            stepTypes = listOf(
                "launch_app", "wait", "ensure_city", "tap_ocr_word",
                "wait", "assert_screen", "tap_ocr_word", "wait",
                "assert_screen", "daily_quest_autonomous", "capture_ui",
            ),
            ocrTaps = mapOf(3 to "Квесты", 6 to "Суточный"),
            screenAssertions = mapOf(5 to "quests", 8 to "quests"),
            waits = mapOf(1 to 8_000L, 4 to 1_200L, 7 to 1_200L),
        ),
        "quests_overview" to inspectPreset("Квесты", "quests"),
        "events_overview" to inspectPreset("События", "events"),
        "heroes_overview" to inspectPreset("Герои", "heroes"),
        "world_map_overview" to inspectPreset("Карта", "map"),
        "shooter_camp_roundtrip" to Preset(
            stepTypes = listOf(
                "launch_app", "wait", "assert_screen", "tap_coordinates",
                "wait", "tap_coordinates", "wait", "assert_screen",
                "capture_ui", "back", "wait", "assert_screen", "capture_ui",
            ),
            tapCoordinates = mapOf(
                3 to (300 to 970),
                5 to (255 to 1060),
            ),
            screenAssertions = mapOf(
                2 to "city",
                7 to "building",
                11 to "city",
            ),
            waits = mapOf(
                1 to 12_000L,
                4 to 1_000L,
                6 to 1_000L,
                10 to 500L,
            ),
            requiredDisplaySize = 720 to 1650,
        ),
        "shooter_camp_selector_observation" to Preset(
            stepTypes = listOf("launch_app", "wait", "assert_screen", "resolve_building_target"),
            screenAssertions = mapOf(2 to "city"),
            waits = mapOf(1 to 12_000L),
            requiredDisplaySize = 720 to 1650,
        ),
    )

    fun validate(
        scenarioName: String,
        steps: JSONArray,
        selectedGamePackage: String,
        displayWidth: Int? = null,
        displayHeight: Int? = null,
    ): String? {
        if (steps.length() !in 1..30) return "Scenario step count must be between 1 and 30"
        if (scenarioName == "custom") return "Custom scenarios are disabled for the PnS worker"
        if (scenarioName == "shooter_camp_roundtrip") {
            return "Shooter Camp selector requires fresh live revalidation"
        }

        val preset = presets[scenarioName] ?: return "Unknown built-in scenario: $scenarioName"
        if (steps.length() != preset.stepTypes.size) return "Built-in scenario step count mismatch: $scenarioName"
        preset.requiredDisplaySize?.let { required ->
            if (displayWidth != required.first || displayHeight != required.second) {
                return "Built-in scenario requires display ${required.first}x${required.second}"
            }
        }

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
            if (scenarioName == "daily_quests_autonomous" && index == 9 &&
                step.optInt("max_actions", -1) != 12
            ) return "Daily quest autonomous action limit mismatch"
            if (scenarioName == "shooter_camp_selector_observation" && index == 3 &&
                (step.optString("building_name") != "Лагерь Стрелков" ||
                    step.optInt("expected_level", -1) != 13)
            ) return "Shooter Camp selector observation target mismatch"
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
