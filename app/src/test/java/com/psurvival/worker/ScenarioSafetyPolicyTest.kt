package com.psurvival.worker

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ScenarioSafetyPolicyTest {
    private fun step(type: String, values: Map<String, Any> = emptyMap()): JSONObject =
        JSONObject().put("type", type).also { target ->
            values.forEach { (key, value) -> target.put(key, value) }
        }

    private fun cityCheck(packageName: String = "com.global.ztmslg") = JSONArray()
        .put(step("launch_app", mapOf("package_name" to packageName)))
        .put(step("wait", mapOf("duration_ms" to 8_000)))
        .put(step("assert_screen", mapOf("category" to "city")))
        .put(step("capture_ui"))

    private fun snapshot(packageName: String = "com.global.ztmslg") = JSONArray()
        .put(step("launch_app", mapOf("package_name" to packageName)))
        .put(step("wait", mapOf("duration_ms" to 8_000)))
        .put(step("capture_ui"))

    private fun shooterCamp(packageName: String = "com.global.ztmslg") = JSONArray()
        .put(step("launch_app", mapOf("package_name" to packageName)))
        .put(step("wait", mapOf("duration_ms" to 12_000)))
        .put(step("assert_screen", mapOf("category" to "city")))
        .put(step("tap_coordinates", mapOf("x" to 300, "y" to 970)))
        .put(step("wait", mapOf("duration_ms" to 1_000)))
        .put(step("tap_coordinates", mapOf("x" to 255, "y" to 1_060)))
        .put(step("wait", mapOf("duration_ms" to 1_000)))
        .put(step("assert_screen", mapOf("category" to "building")))
        .put(step("capture_ui"))
        .put(step("back"))
        .put(step("wait", mapOf("duration_ms" to 500)))
        .put(step("assert_screen", mapOf("category" to "city")))
        .put(step("capture_ui"))

    private fun shooterCampSelectorObservation(packageName: String = "com.global.ztmslg") = JSONArray()
        .put(step("launch_app", mapOf("package_name" to packageName)))
        .put(step("wait", mapOf("duration_ms" to 12_000)))
        .put(step("assert_screen", mapOf("category" to "city")))
        .put(step("resolve_building_target", mapOf("building_name" to "Лагерь Стрелков", "expected_level" to 13)))

    private fun dailyQuests(packageName: String = "com.global.ztmslg") = JSONArray()
        .put(step("launch_app", mapOf("package_name" to packageName)))
        .put(step("wait", mapOf("duration_ms" to 8_000)))
        .put(step("ensure_city"))
        .put(step("tap_ocr_word", mapOf("text" to "Квесты")))
        .put(step("wait", mapOf("duration_ms" to 1_200)))
        .put(step("assert_screen", mapOf("category" to "quests")))
        .put(step("tap_ocr_word", mapOf("text" to "Суточный")))
        .put(step("wait", mapOf("duration_ms" to 1_200)))
        .put(step("assert_screen", mapOf("category" to "quests")))
        .put(step("daily_quest_claims", mapOf("max_claims" to 1)))
        .put(step("capture_ui"))

    @Test fun acceptsOnlyThePinnedDailyQuestClaimSequence() {
        assertNull(ScenarioSafetyPolicy.validate("daily_quests", dailyQuests(), "com.global.ztmslg"))
        val altered = dailyQuests().put(9, step("daily_quest_claims", mapOf("max_claims" to 50)))
        assertNotNull(ScenarioSafetyPolicy.validate("daily_quests", altered, "com.global.ztmslg"))
    }

    @Test fun acceptsReviewedBuiltInPresets() {
        assertNull(ScenarioSafetyPolicy.validate("city_check", cityCheck(), "com.global.ztmslg"))
        assertNull(ScenarioSafetyPolicy.validate("screen_snapshot", snapshot(), "com.global.ztmslg"))
    }

    @Test fun acceptsSelectedGamePackageForEveryPreset() {
        val selected = "com.example.selectedgame"
        assertNull(ScenarioSafetyPolicy.validate("city_check", cityCheck(selected), selected))
        assertNull(ScenarioSafetyPolicy.validate("screen_snapshot", snapshot(selected), selected))
    }

    @Test fun rejectsUnknownPresetAndInvalidStepCount() {
        assertNotNull(ScenarioSafetyPolicy.validate("upgrade_everything", cityCheck(), "com.global.ztmslg"))
        assertNotNull(ScenarioSafetyPolicy.validate("city_check", JSONArray(), "com.global.ztmslg"))
        assertNotNull(ScenarioSafetyPolicy.validate("custom", JSONArray().put(step("wait")), "com.global.ztmslg"))
    }

    @Test fun rejectsExtraStepsAndChangedTapCoordinates() {
        assertNotNull(ScenarioSafetyPolicy.validate("city_check", cityCheck().put(step("back")), "com.global.ztmslg"))
    }

    @Test fun rejectsUnexpectedActionAndChangedScreenAssertion() {
        val unsafe = cityCheck().put(3, step("tap_coordinates", mapOf("x" to 363, "y" to 625)))
        assertNotNull(ScenarioSafetyPolicy.validate("city_check", unsafe, "com.global.ztmslg"))
    }

    @Test fun rejectsLaunchOfAnotherPackage() {
        assertNotNull(ScenarioSafetyPolicy.validate("city_check", cityCheck("com.example.other"), "com.global.ztmslg"))
    }

    @Test fun blocksShooterCampRouteUntilItsLiveSelectorIsRevalidated() {
        assertNotNull(
            ScenarioSafetyPolicy.validate(
                "shooter_camp_roundtrip",
                shooterCamp(),
                "com.global.ztmslg",
                720,
                1650,
            )
        )
    }

    @Test fun acceptsOnlyReadOnlyShooterCampSelectorObservation() {
        assertNull(ScenarioSafetyPolicy.validate(
            "shooter_camp_selector_observation",
            shooterCampSelectorObservation(),
            "com.global.ztmslg",
            720,
            1650,
        ))
        val altered = shooterCampSelectorObservation()
        altered.put(3, step("resolve_building_target", mapOf("building_name" to "Казармы", "expected_level" to 13)))
        assertNotNull(ScenarioSafetyPolicy.validate(
            "shooter_camp_selector_observation",
            altered,
            "com.global.ztmslg",
            720,
            1650,
        ))
        assertNotNull(ScenarioSafetyPolicy.validate(
            "shooter_camp_selector_observation",
            shooterCampSelectorObservation(),
            "com.global.ztmslg",
            1080,
            2400,
        ))
    }
}
