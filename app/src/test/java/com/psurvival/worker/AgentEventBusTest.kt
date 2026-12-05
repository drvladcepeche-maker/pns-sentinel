package com.psurvival.worker

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentEventBusTest {
    @Test
    fun publishesSanitizedVisualAndAggregateNetworkEvidence() {
        val visual = JSONObject()
            .put("package_name", "com.global.ztmslg")
            .put("node_count", 12)
            .put("screenshot_ocr", JSONObject()
                .put("status", "ok")
                .put("engine", "paddleocr+tesseract_fusion")
                .put("text", "PRIVATE SCREEN TEXT")
                .put("lines", org.json.JSONArray().put("line"))
                .put("words", org.json.JSONArray().put("word")))
            .put("screen_classification", JSONObject().put("state", "city"))
        AgentEventBus.publishVisualObservation(visual, "task-a")
        AgentEventBus.publishRuntimeSnapshot(JSONObject()
            .put("package", "com.global.ztmslg")
            .put("version_name", "7.0.301")
            .put("version_code", 371)
            .put("apk_components", org.json.JSONArray().put("base.apk"))
            .put("network_counters", JSONObject()
                .put("source", "network_stats_manager")
                .put("status", "ok")
                .put("granularity", "per_uid_bytes_and_packets_retained_history")
                .put("rx_bytes_cumulative", 1234)
                .put("tx_bytes_cumulative", 5678)))

        val snapshot = AgentEventBus.snapshot()
        val visualEvent = snapshot.getJSONObject(snapshot.length() - 3)
        assertEquals("visual", visualEvent.getString("channel"))
        assertEquals("city", visualEvent.getJSONObject("attributes").getString("screen_state"))
        assertTrue(!visualEvent.toString().contains("PRIVATE SCREEN TEXT"))

        val networkEvent = snapshot.getJSONObject(snapshot.length() - 1)
        assertEquals("network", networkEvent.getString("channel"))
        assertEquals("per_uid_bytes_and_packets_retained_history",
            networkEvent.getJSONObject("attributes").getString("granularity"))
        assertTrue(!networkEvent.toString().contains("payload"))
    }

    @Test
    fun temporalLinksAreExplicitlyHeuristic() {
        AgentEventBus.publish("visual", "test_visual", "same-task", JSONObject())
        AgentEventBus.publish("network", "test_network", "same-task", JSONObject())
        val candidates = AgentEventBus.temporalCandidates()
        assertTrue(candidates.length() > 0)
        assertEquals("temporal_candidate_only",
            candidates.getJSONObject(candidates.length() - 1).getString("confidence"))
    }
}
