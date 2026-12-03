package com.psurvival.worker

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkerStepTraceTest {
    @Test fun recordsStepTimingAndAllowlistedNavigationTarget() {
        val event = WorkerStepTrace.create(
            index = 3,
            step = JSONObject().put("type", "tap_ocr_word").put("text", "Квесты"),
            startedAtMs = 1_000L,
            startedElapsedMs = 100L,
            finishedAtMs = 1_250L,
            finishedElapsedMs = 350L,
            outcome = "completed"
        )
        assertEquals(3, event.getInt("step_index"))
        assertEquals("tap_ocr_word", event.getString("step_type"))
        assertEquals("ui_navigation", event.getString("step_class"))
        assertEquals(250L, event.getLong("duration_ms"))
        assertEquals("Квесты", event.getString("target_token"))
        assertEquals("completed", event.getString("outcome"))
    }

    @Test fun neverPersistsArbitraryTextOrRawStepPayload() {
        val event = WorkerStepTrace.create(
            index = 0,
            step = JSONObject().put("type", "tap_ocr_word").put("text", "private chat text"),
            startedAtMs = 1L,
            startedElapsedMs = 1L,
            finishedAtMs = 2L,
            finishedElapsedMs = 2L,
            outcome = "completed"
        )
        assertFalse(event.has("target_token"))
        assertFalse(event.has("text"))
        assertFalse(event.has("payload"))
    }

    @Test fun recordsOnlyThePinnedShooterCampObservationTarget() {
        val event = WorkerStepTrace.create(
            index = 4,
            step = JSONObject()
                .put("type", "resolve_building_target")
                .put("building_name", "Лагерь Стрелков")
                .put("expected_level", 13),
            startedAtMs = 1L,
            startedElapsedMs = 1L,
            finishedAtMs = 10L,
            finishedElapsedMs = 10L,
            outcome = "completed"
        )
        assertEquals("Лагерь Стрелков", event.getString("target_building"))
        assertEquals(13, event.getInt("target_level"))
        assertTrue(event.has("duration_ms"))
    }

    @Test fun sanitizesFailureCodeAndBoundsCoordinateTargets() {
        val event = WorkerStepTrace.create(
            index = 1,
            step = JSONObject().put("type", "tap_coordinates").put("x", 300).put("y", 970),
            startedAtMs = 1L,
            startedElapsedMs = 1L,
            finishedAtMs = 3L,
            finishedElapsedMs = 3L,
            outcome = "failed",
            errorCode = "secret error text"
        )
        assertEquals("failed", event.getString("outcome"))
        assertEquals("step_failed", event.getString("error_code"))
        assertEquals(300, event.getInt("target_x_px"))
        assertEquals(970, event.getInt("target_y_px"))
    }
}
