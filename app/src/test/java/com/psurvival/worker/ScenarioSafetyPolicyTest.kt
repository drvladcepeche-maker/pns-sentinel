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
        .put(step("wait", mapOf("duration_ms" to 8_000)))
        .put(step("assert_screen", mapOf("category" to "city")))
        .put(step("tap_coordinates", mapOf("x" to 363, "y" to 625)))
        .put(step("wait", mapOf("duration_ms" to 1_000)))
        .put(step("tap_coordinates", mapOf("x" to 234, "y" to 730)))
        .put(step("wait", mapOf("duration_ms" to 1_000)))
        .put(step("assert_screen", mapOf("category" to "building")))
        .put(step("capture_ui"))
        .put(step("back"))
        .put(step("back"))
        .put(step("wait", mapOf("duration_ms" to 500)))
        .put(step("tap_coordinates", mapOf("x" to 200, "y" to 900)))
        .put(step("wait", mapOf("duration_ms" to 800)))
        .put(step("assert_screen", mapOf("category" to "city")))
        .put(step("capture_ui"))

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
        .put(step("daily_quest_claims", mapOf("max_claims" to 5)))
        .put(step("capture_ui"))

    @Test fun acceptsOnlyPinnedDailyQuestScenarioAndClaimLimit() {
        assertNull(ScenarioSafetyPolicy.validate("daily_quests", dailyQuests(), "com.global.ztmslg"))
        val altered = dailyQuests().put(9, step("daily_quest_claims", mapOf("max_claims" to 6)))
        assertNotNull(ScenarioSafetyPolicy.validate("daily_quests", altered, "com.global.ztmslg"))
        val wrongTab = dailyQuests().put(6, step("tap_ocr_word", mapOf("text" to "Награда")))
        assertNotNull(ScenarioSafetyPolicy.validate("daily_quests", wrongTab, "com.global.ztmslg"))
    }

    @Test fun acceptsReviewedBuiltInPresets() {
        assertNull(ScenarioSafetyPolicy.validate("city_check", cityCheck(), "com.global.ztmslg"))
        assertNull(ScenarioSafetyPolicy.validate("screen_snapshot", snapshot(), "com.global.ztmslg"))
        assertNull(ScenarioSafetyPolicy.validate("shooter_camp_roundtrip", shooterCamp(), "com.global.ztmslg"))
        assertNull(ScenarioSafetyPolicy.validate("daily_quests", dailyQuests(), "com.global.ztmslg"))
    }

    @Test fun acceptsSelectedGamePackageForEveryPreset() {
        val selected = "com.example.selectedgame"
        assertNull(ScenarioSafetyPolicy.validate("city_check", cityCheck(selected), selected))
        assertNull(ScenarioSafetyPolicy.validate("screen_snapshot", snapshot(selected), selected))
        assertNull(ScenarioSafetyPolicy.validate("shooter_camp_roundtrip", shooterCamp(selected), selected))
        assertNull(ScenarioSafetyPolicy.validate("daily_quests", dailyQuests(selected), selected))
    }

    @Test fun rejectsUnknownPresetAndInvalidStepCount() {
        assertNotNull(ScenarioSafetyPolicy.validate("upgrade_everything", cityCheck(), "com.global.ztmslg"))
        assertNotNull(ScenarioSafetyPolicy.validate("city_check", JSONArray(), "com.global.ztmslg"))
        assertNotNull(ScenarioSafetyPolicy.validate("custom", JSONArray().put(step("wait")), "com.global.ztmslg"))
    }

    @Test fun rejectsExtraStepsAndChangedTapCoordinates() {
        assertNotNull(ScenarioSafetyPolicy.validate("city_check", cityCheck().put(step("back")), "com.global.ztmslg"))
        val altered = shooterCamp().put(3, step("tap_coordinates", mapOf("x" to 1_000, "y" to 1_000)))
        assertNotNull(ScenarioSafetyPolicy.validate("shooter_camp_roundtrip", altered, "com.global.ztmslg"))
    }

    @Test fun rejectsUnexpectedActionAndChangedScreenAssertion() {
        val unsafe = cityCheck().put(3, step("tap_coordinates", mapOf("x" to 363, "y" to 625)))
        assertNotNull(ScenarioSafetyPolicy.validate("city_check", unsafe, "com.global.ztmslg"))
        val wrongScreen = shooterCamp().put(7, step("assert_screen", mapOf("category" to "battle")))
        assertNotNull(ScenarioSafetyPolicy.validate("shooter_camp_roundtrip", wrongScreen, "com.global.ztmslg"))
    }

    @Test fun acceptsObservedInteractiveFieldExploration() {
        val steps = JSONArray()
            .put(step("launch_app", mapOf("package_name" to "com.global.ztmslg")))
            .put(step("wait", mapOf("duration_ms" to 2_000)))
            .put(step("capture_ui"))
            .put(step("tap_relative", mapOf("x" to 9_326, "y" to 9_854)))
            .put(step("wait", mapOf("duration_ms" to 1_000)))
            .put(step("capture_ui"))
            .put(step("swipe", mapOf("start_x" to 8_000, "start_y" to 5_000, "end_x" to 2_000, "end_y" to 5_000, "duration_ms" to 450)))
            .put(step("capture_ui"))
        assertNull(ScenarioSafetyPolicy.validate("field_exploration", steps, "com.global.ztmslg"))
    }

    @Test fun fieldExplorationRequiresFreshObservationBeforeEachAction() {
        val steps = JSONArray()
            .put(step("tap_relative", mapOf("x" to 5_000, "y" to 5_000)))
        assertNotNull(ScenarioSafetyPolicy.validate("field_exploration", steps, "com.global.ztmslg"))
    }

    @Test fun fieldExplorationRejectsExternalAppsAndExcessiveActions() {
        val external = JSONArray()
            .put(step("launch_app", mapOf("package_name" to "com.example.other")))
        assertNotNull(ScenarioSafetyPolicy.validate("field_exploration", external, "com.global.ztmslg"))

        val tooMany = JSONArray()
        repeat(16) {
            tooMany.put(step("capture_ui"))
            tooMany.put(step("tap_relative", mapOf("x" to 5_000, "y" to 5_000)))
        }
        assertNotNull(ScenarioSafetyPolicy.validate("field_exploration", tooMany, "com.global.ztmslg"))
    }

    @Test fun fieldExplorationRejectsUnboundedOrUnknownSteps() {
        val badWait = JSONArray()
            .put(step("wait", mapOf("duration_ms" to 60_000)))
        assertNotNull(ScenarioSafetyPolicy.validate("field_exploration", badWait, "com.global.ztmslg"))
        val unsupported = JSONArray().put(step("inject_packet"))
        assertNotNull(ScenarioSafetyPolicy.validate("field_exploration", unsupported, "com.global.ztmslg"))
    }


    @Test fun acceptsResourceMarchAndDailyQuestActionProfiles() {
        val resourceMarch = JSONArray()
            .put(step("launch_app", mapOf("package_name" to "com.global.ztmslg")))
            .put(step("wait", mapOf("duration_ms" to 2_000)))
            .put(step("ensure_city"))
            .put(step("tap_ocr_word", mapOf("text" to "Карта")))
            .put(step("wait", mapOf("duration_ms" to 1_000)))
            .put(step("assert_screen", mapOf("category" to "map")))
            .put(step("capture_ui"))
            .put(step("tap_relative", mapOf("x" to 5_000, "y" to 5_000)))
            .put(step("wait", mapOf("duration_ms" to 800)))
            .put(step("capture_ui"))
            .put(step("tap_ocr_word", mapOf("text" to "Собрать")))
            .put(step("wait", mapOf("duration_ms" to 1_000)))
            .put(step("assert_screen", mapOf("category" to "map")))
            .put(step("capture_ui"))
        assertNull(ScenarioSafetyPolicy.validate("resource_march", resourceMarch, "com.global.ztmslg"))

        val dailyQuestAction = JSONArray()
            .put(step("launch_app", mapOf("package_name" to "com.global.ztmslg")))
            .put(step("wait", mapOf("duration_ms" to 2_000)))
            .put(step("ensure_city"))
            .put(step("tap_ocr_word", mapOf("text" to "Квесты")))
            .put(step("wait", mapOf("duration_ms" to 800)))
            .put(step("assert_screen", mapOf("category" to "quests")))
            .put(step("capture_ui"))
            .put(step("back"))
            .put(step("assert_screen", mapOf("category" to "city")))
            .put(step("tap_ocr_word", mapOf("text" to "Карта")))
            .put(step("wait", mapOf("duration_ms" to 800)))
            .put(step("assert_screen", mapOf("category" to "map")))
            .put(step("capture_ui"))
            .put(step("tap_relative", mapOf("x" to 5_000, "y" to 5_000)))
            .put(step("capture_ui"))
            .put(step("tap_ocr_word", mapOf("text" to "Собрать")))
            .put(step("capture_ui"))
            .put(step("back"))
            .put(step("assert_screen", mapOf("category" to "city")))
            .put(step("tap_ocr_word", mapOf("text" to "Квесты")))
            .put(step("wait", mapOf("duration_ms" to 800)))
            .put(step("assert_screen", mapOf("category" to "quests")))
            .put(step("capture_ui"))
        assertNull(ScenarioSafetyPolicy.validate("daily_quest_action", dailyQuestAction, "com.global.ztmslg"))
    }

    @Test fun interactiveScenariosRequirePostActionObservationAndBlockPremiumSelectors() {
        val missingFinalObservation = JSONArray()
            .put(step("launch_app", mapOf("package_name" to "com.global.ztmslg")))
            .put(step("capture_ui"))
            .put(step("tap_relative", mapOf("x" to 5_000, "y" to 5_000)))
        assertNotNull(ScenarioSafetyPolicy.validate("field_exploration", missingFinalObservation, "com.global.ztmslg"))

        val premium = JSONArray()
            .put(step("launch_app", mapOf("package_name" to "com.global.ztmslg")))
            .put(step("capture_ui"))
            .put(step("tap_ocr_word", mapOf("text" to "Купить")))
            .put(step("capture_ui"))
        assertNotNull(ScenarioSafetyPolicy.validate("field_exploration", premium, "com.global.ztmslg"))
    }

    @Test fun resourceMarchRequiresGatherActionAndPostActionMapObservation() {
        val invalid = JSONArray()
            .put(step("launch_app", mapOf("package_name" to "com.global.ztmslg")))
            .put(step("ensure_city"))
            .put(step("tap_ocr_word", mapOf("text" to "Карта")))
            .put(step("assert_screen", mapOf("category" to "map")))
            .put(step("capture_ui"))
            .put(step("tap_relative", mapOf("x" to 5_000, "y" to 5_000)))
            .put(step("capture_ui"))
        assertNotNull(ScenarioSafetyPolicy.validate("resource_march", invalid, "com.global.ztmslg"))
    }


    @Test fun rejectsLaunchOfAnotherPackage() {
        assertNotNull(ScenarioSafetyPolicy.validate("city_check", cityCheck("com.example.other"), "com.global.ztmslg"))
    }
}
