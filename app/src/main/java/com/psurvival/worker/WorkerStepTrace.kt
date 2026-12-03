package com.psurvival.worker

import org.json.JSONObject

/**
 * Minimal per-step telemetry for correlating Worker execution with passive
 * device-side socket observations. Never stores arbitrary OCR, chat or form text.
 */
internal object WorkerStepTrace {
    private val allowedScreenCategories = setOf(
        "city", "building", "quests", "map", "heroes", "alliance", "mail", "events", "battle"
    )

    fun create(
        index: Int,
        step: JSONObject,
        startedAtMs: Long,
        startedElapsedMs: Long,
        finishedAtMs: Long,
        finishedElapsedMs: Long,
        outcome: String,
        errorCode: String? = null
    ): JSONObject {
        val type = step.optString("type").take(48)
        val event = JSONObject()
            .put("schema_version", 1)
            .put("step_index", index.coerceAtLeast(0))
            .put("step_type", type)
            .put("step_class", stepClass(type))
            .put("started_at_ms", startedAtMs.coerceAtLeast(0L))
            .put("started_elapsed_ms", startedElapsedMs.coerceAtLeast(0L))
            .put("finished_at_ms", finishedAtMs.coerceAtLeast(0L))
            .put("finished_elapsed_ms", finishedElapsedMs.coerceAtLeast(0L))
            .put("duration_ms", (finishedElapsedMs - startedElapsedMs).coerceAtLeast(0L))
            .put("outcome", if (outcome == "failed") "failed" else "completed")

        when (type) {
            "launch_app" -> {
                val packageName = step.optString("package_name")
                if (packageName == "com.global.ztmslg") event.put("target_package", packageName)
            }
            "wait" -> {
                val duration = step.optLong("duration_ms", -1L)
                if (duration in 250L..10_000L) event.put("requested_wait_ms", duration)
            }
            "assert_screen" -> {
                val category = step.optString("category")
                if (category in allowedScreenCategories) event.put("expected_screen", category)
            }
            "tap_ocr_word" -> {
                val token = step.optString("text")
                if (token == "Квесты" || token == "Суточный") event.put("target_token", token)
            }
            "tap_coordinates" -> {
                val x = step.optInt("x", -1)
                val y = step.optInt("y", -1)
                if (x in 0..719 && y in 0..1649) {
                    event.put("target_x_px", x)
                        .put("target_y_px", y)
                }
            }
            "resolve_building_target" -> {
                val name = step.optString("building_name")
                val level = step.optInt("expected_level", -1)
                if (name == "Лагерь Стрелков" && level == 13) {
                    event.put("target_building", name)
                        .put("target_level", level)
                }
            }
        }

        if (outcome == "failed") {
            val safeCode = if (errorCode == "invalid_step") "invalid_step" else "step_failed"
            event.put("error_code", safeCode)
        }
        return event
    }

    private fun stepClass(type: String): String = when (type) {
        "launch_app" -> "app_launch"
        "wait" -> "wait"
        "assert_screen", "capture_ui", "resolve_building_target" -> "observation"
        "back", "tap_ocr_word", "tap_text", "tap_description", "tap_coordinates" -> "ui_navigation"
        "daily_quest_claims" -> "bounded_claims"
        "daily_quest_autonomous" -> "planner"
        else -> "unknown"
    }
}
