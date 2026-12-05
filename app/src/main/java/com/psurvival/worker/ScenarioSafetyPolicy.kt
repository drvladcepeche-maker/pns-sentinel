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

    private fun validateFieldExploration(steps: JSONArray, selectedGamePackage: String): String? {
        val allowed = setOf(
            "launch_app", "wait", "back", "tap_text", "tap_description",
            "tap_ocr_word", "tap_coordinates", "tap_relative", "tap_point",
            "swipe", "assert_screen", "ensure_city", "capture_ui"
        )
        var observed = false
        var taps = 0
        for (index in 0 until steps.length()) {
            val step = steps.optJSONObject(index)
                ?: return "Field exploration contains an invalid step at index $index"
            val type = step.optString("type")
            if (type !in allowed) return "Unsupported field exploration step at index $index: $type"
            when (type) {
                "launch_app" -> {
                    val packageName = step.optString("package_name")
                    if (packageName != selectedGamePackage && packageName != "com.global.ztmslg") {
                        return "Field exploration may launch only the selected game package"
                    }
                    observed = false
                }
                "wait" -> {
                    val duration = step.optLong("duration_ms", -1L)
                    if (duration !in 250L..10_000L) return "Field exploration wait must be 250–10000 ms"
                }
                "capture_ui", "assert_screen", "ensure_city" -> observed = true
                "tap_text" -> {
                    if (step.optString("text").isBlank()) return "tap_text requires a non-empty text selector"
                    if (!observed) return "Capture or classify the screen before each interactive action"
                    taps++
                    observed = false
                }
                "tap_description" -> {
                    if (step.optString("description").isBlank()) return "tap_description requires a description"
                    if (!observed) return "Capture or classify the screen before each interactive action"
                    taps++
                    observed = false
                }
                "tap_ocr_word" -> {
                    val word = step.optString("text").trim()
                    if (word.isEmpty() || word.any { it.isWhitespace() }) return "tap_ocr_word requires one word"
                    if (!observed) return "Capture or classify the screen before each interactive action"
                    taps++
                    observed = false
                }
                "tap_coordinates", "tap_relative", "tap_point" -> {
                    val x = step.optInt("x", -1)
                    val y = step.optInt("y", -1)
                    val maxX = if (type == "tap_coordinates") Int.MAX_VALUE else 10_000
                    val maxY = if (type == "tap_coordinates") Int.MAX_VALUE else 10_000
                    if (x < 0 || y < 0 || x > maxX || y > maxY) return "Tap coordinates are out of range"
                    if (!observed) return "Capture or classify the screen before each interactive action"
                    taps++
                    observed = false
                }
                "swipe" -> {
                    val coords = listOf(
                        step.optInt("start_x", -1), step.optInt("start_y", -1),
                        step.optInt("end_x", -1), step.optInt("end_y", -1)
                    )
                    if (coords.any { it !in 0..10_000 }) return "Swipe coordinates must be 0–10000"
                    val duration = step.optLong("duration_ms", 500L)
                    if (duration !in 100L..10_000L) return "Swipe duration must be 100–10000 ms"
                    if (!observed) return "Capture or classify the screen before each interactive action"
                    taps++
                    observed = false
                }
                "back" -> {
                    if (!observed) return "Capture or classify the screen before each interactive action"
                    taps++
                    observed = false
                }
            }
            if (taps > 30) return "Field exploration action count exceeds the 30-step task envelope"
        }
        return null
    }

    fun validate(scenarioName: String, steps: JSONArray, selectedGamePackage: String): String? {
        if (steps.length() !in 1..30) return "Scenario step count must be between 1 and 30"
        if (scenarioName == "custom") return "Custom scenarios are disabled for the PNS Sentinel Worker"
        if (scenarioName in setOf("field_exploration", "resource_march", "daily_quest_action")) {
            val error = validateFieldExploration(steps, selectedGamePackage)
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
