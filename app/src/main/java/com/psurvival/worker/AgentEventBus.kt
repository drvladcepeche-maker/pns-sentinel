package com.psurvival.worker

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

/**
 * Bounded, process-local evidence timeline shared by APK, visual and network observers.
 * It stores only structural metadata and counters; never raw screen text or credentials.
 */
internal object AgentEventBus {
    private const val MAX_EVENTS = 512
    private val sequence = AtomicLong(0L)
    private val events = ArrayDeque<JSONObject>()

    @Synchronized
    fun publish(channel: String, kind: String, taskId: String?, attributes: JSONObject) {
        require(channel in setOf("apk", "visual", "network", "game"))
        val event = JSONObject()
            .put("sequence", sequence.incrementAndGet())
            .put("timestamp_ms", System.currentTimeMillis())
            .put("channel", channel)
            .put("kind", kind)
            .put("task_id", taskId ?: JSONObject.NULL)
            .put("attributes", JSONObject(attributes.toString()))
        events.addLast(event)
        while (events.size > MAX_EVENTS) events.removeFirst()
    }

    fun publishVisualObservation(snapshot: JSONObject, taskId: String?) {
        val ocr = snapshot.optJSONObject("screenshot_ocr") ?: JSONObject()
        val classification = snapshot.optJSONObject("screen_classification") ?: JSONObject()
        publish("visual", "game_ui_observation", taskId, JSONObject()
            .put("package_name", snapshot.optString("package_name"))
            .put("node_count", snapshot.optInt("node_count"))
            .put("screen_state", classification.optString("state", "unknown"))
            .put("ocr_status", ocr.optString("status", "unknown"))
            .put("ocr_engine", ocr.optString("engine", "unknown"))
            .put("ocr_line_count", ocr.optJSONArray("lines")?.length() ?: 0)
            .put("ocr_word_count", ocr.optJSONArray("words")?.length() ?: 0))
    }

    fun publishRuntimeSnapshot(snapshot: JSONObject) {
        val packageName = snapshot.optString("package")
        publish("apk", "installed_apk_inventory", null, JSONObject()
            .put("package_name", packageName)
            .put("version_name", snapshot.optString("version_name"))
            .put("version_code", snapshot.optLong("version_code"))
            .put("component_count", snapshot.optJSONArray("apk_components")?.length() ?: 0))
        val counters = snapshot.optJSONObject("network_counters") ?: JSONObject()
        publish("network", "per_uid_aggregate_counters", null, JSONObject()
            .put("package_name", packageName)
            .put("source", counters.optString("source", "unknown"))
            .put("status", counters.optString("status", "unknown"))
            .put("granularity", counters.optString("granularity", "unknown"))
            .put("rx_bytes_cumulative", counters.opt("rx_bytes_cumulative") ?: JSONObject.NULL)
            .put("tx_bytes_cumulative", counters.opt("tx_bytes_cumulative") ?: JSONObject.NULL)
            .put("rx_packets_cumulative", counters.opt("rx_packets_cumulative") ?: JSONObject.NULL)
            .put("tx_packets_cumulative", counters.opt("tx_packets_cumulative") ?: JSONObject.NULL))
    }

    @Synchronized
    fun snapshot(maxEvents: Int = MAX_EVENTS): JSONArray {
        require(maxEvents in 1..MAX_EVENTS)
        val result = JSONArray()
        events.takeLast(maxEvents).forEach { result.put(JSONObject(it.toString())) }
        return result
    }

    @Synchronized
    fun temporalCandidates(windowMs: Long = 5_000L, maxEvents: Int = MAX_EVENTS): JSONArray {
        require(windowMs in 1L..60_000L)
        require(maxEvents in 1..MAX_EVENTS)
        val all = events.takeLast(maxEvents).map { JSONObject(it.toString()) }
        val result = JSONArray()
        for (event in all) {
            val related = JSONArray()
            val task = event.optString("task_id").takeIf { it.isNotBlank() && it != "null" }
            val stamp = event.optLong("timestamp_ms")
            for (other in all) {
                if (other.optLong("sequence") == event.optLong("sequence")) continue
                if (kotlin.math.abs(other.optLong("timestamp_ms") - stamp) > windowMs) continue
                val otherTask = other.optString("task_id").takeIf { it.isNotBlank() && it != "null" }
                if (task != null && otherTask != null && task != otherTask) continue
                related.put(other.optLong("sequence"))
            }
            if (related.length() > 0) {
                result.put(JSONObject()
                    .put("event_sequence", event.optLong("sequence"))
                    .put("related_sequences", related)
                    .put("window_ms", windowMs)
                    .put("confidence", "temporal_candidate_only"))
            }
        }
        return result
}
}
