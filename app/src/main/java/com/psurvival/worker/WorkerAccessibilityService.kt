package com.psurvival.worker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Bitmap
import android.view.Display
import android.os.Build
import android.os.SystemClock
import com.googlecode.tesseract.android.TessBaseAPI
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class WorkerAccessibilityService : AccessibilityService() {
    private val executor = Executors.newScheduledThreadPool(2)
    // Isolate potentially large APK hashing from task execution and keep it at background priority.
    private val runtimeMonitorExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
            runnable.run()
        }, "pns-runtime-monitor")
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ocrLock = Any()
    @Volatile private var tesseractApi: TessBaseAPI? = null
    @Volatile private var activeTaskId: String? = null
    @Volatile private var lastHeartbeatAt = 0L
    private val latestGameUiObservation = AtomicReference<JSONObject?>(null)
    private val observationSequence = AtomicLong(0L)
    private val lastObservationScheduleAt = AtomicLong(0L)
    private val capturedUiSnapshots = mutableListOf<JSONObject>()
    @Volatile private var selectedGameForeground = false
    private var dailyQuestClaimsCompleted = 0
    private var dailyQuestStopReason = "not_run"

    override fun onServiceConnected() {
        super.onServiceConnected()
        // One baseline snapshot per Worker service start; no periodic polling.
        runtimeMonitorExecutor.execute { monitorInstalledGameRuntime() }
        // If accessibility attaches while the game is already open, capture its session start too.
        val selectedPackage = getSharedPreferences("worker", MODE_PRIVATE)
            .getString("selected_game_package", "com.global.ztmslg")
            .orEmpty().ifBlank { "com.global.ztmslg" }
        val visiblePackage = rootInActiveWindow?.packageName?.toString().orEmpty()
        if (GameForegroundGuard.isSelectedGame(visiblePackage, selectedPackage)) {
            selectedGameForeground = true
            runtimeMonitorExecutor.execute { monitorInstalledGameRuntime() }
        }
        // While the selected game is foregrounded, sample package inventory and
        // per-UID aggregate counters every 15 seconds. This is not packet capture.
        runtimeMonitorExecutor.scheduleWithFixedDelay({
            if (selectedGameForeground) monitorInstalledGameRuntime()
        }, 15, 15, TimeUnit.SECONDS)
        executor.scheduleWithFixedDelay({ pollOrHeartbeat() }, 2, 10, TimeUnit.SECONDS)
    }

    override fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) {
        if (event == null) return
        val prefs = getSharedPreferences("worker", MODE_PRIVATE)
        val selectedPackage = prefs.getString("selected_game_package", "com.global.ztmslg")
            .orEmpty().ifBlank { "com.global.ztmslg" }
        val activePackage = event.packageName?.toString().orEmpty()
        val isSelectedGame = GameForegroundGuard.isSelectedGame(activePackage, selectedPackage)
        if (!isSelectedGame) {
            if (event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                selectedGameForeground = false
            }
            return
        }
        if (event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            !selectedGameForeground) {
            selectedGameForeground = true
            // One snapshot when the game enters foreground, before any Worker scenario starts.
            runtimeMonitorExecutor.execute { monitorInstalledGameRuntime() }
        }

        // While a task is active, window/content events invalidate the current view.
        // A debounced on-device capture refreshes the latest observation cache.
        if (activeTaskId != null && (
            event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        )) {
            scheduleGameObservationCapture()
        }

        if (!prefs.getBoolean("record_game_actions", false)) return
        // Record only explicit accessibility click events. No screenshots, text fields,
        // passwords, chat contents, or events from other apps are captured.
        if (event.eventType != android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED) return
        val source = event.source ?: return
        if (source.isEditable || source.className?.toString().orEmpty().contains("EditText", true)) return
        val bounds = android.graphics.Rect()
        source.getBoundsInScreen(bounds)
        if (bounds.isEmpty || bounds.centerX() < 0 || bounds.centerY() < 0) return

        val metrics = resources.displayMetrics
        if (metrics.widthPixels <= 0 || metrics.heightPixels <= 0) return
        val x = (bounds.centerX() * 10000 / metrics.widthPixels).coerceIn(0, 10000)
        val y = (bounds.centerY() * 10000 / metrics.heightPixels).coerceIn(0, 10000)
        synchronized(recordingLock) {
            val current = System.currentTimeMillis()
            val recordedAt = event.eventTime
            val steps = runCatching {
                JSONArray(prefs.getString("recorded_game_steps", "[]").orEmpty())
            }.getOrDefault(JSONArray())
            if (steps.length() >= 500) return
            val previous = prefs.getLong("record_last_event_time", 0L)
            val gap = if (previous > 0L && recordedAt > previous) recordedAt - previous else 0L
            if (gap >= 700L) {
                steps.put(JSONObject().put("type", "wait").put("duration_ms", gap.coerceIn(700L, 10_000L)))
            }
            val textLabel = source.text?.toString()?.trim()?.take(120).orEmpty()
            val descriptionLabel = source.contentDescription?.toString()?.trim()?.take(120).orEmpty()
            // Prefer semantic selectors so recorded scenarios survive small layout changes.
            // Fall back to normalized coordinates when Unity exposes no accessible label.
            val step = when {
                textLabel.isNotEmpty() -> JSONObject()
                    .put("type", "tap_text")
                    .put("text", textLabel)
                descriptionLabel.isNotEmpty() -> JSONObject()
                    .put("type", "tap_description")
                    .put("description", descriptionLabel)
                else -> JSONObject()
                    .put("type", "tap_relative")
                    .put("x", x)
                    .put("y", y)
            }
            steps.put(step)
            prefs.edit()
                .putString("recorded_game_steps", steps.toString())
                .putLong("record_last_event_time", recordedAt)
                .putLong("record_last_saved_at", current)
                .apply()
        }
    }

    private val recordingLock = Any()

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        executor.shutdownNow()
        runtimeMonitorExecutor.shutdownNow()
        synchronized(ocrLock) {
            runCatching { paddleOcrAdapter.close() }
            runCatching { tesseractApi?.recycle() }
            tesseractApi = null
        }
        super.onDestroy()
    }

    /**
     * Samples only Package Manager APK inventory and Android's per-UID byte counters.
     * No sockets are opened and no game traffic is intercepted or redirected.
     * Updates are buffered locally and attached to the next authenticated task report.
     */
    private fun monitorInstalledGameRuntime() {
        try {
            val prefs = getSharedPreferences("worker", MODE_PRIVATE)
            val packageName = prefs.getString("selected_game_package", "com.global.ztmslg")
                .orEmpty().trim().ifBlank { "com.global.ztmslg" }
            val current = InstalledGameRuntimeSnapshot.capture(this, packageName)
            // Feed the shared timeline from the actual runtime monitor. The bus stores
            // package/version metadata and aggregate counters only, never APK contents,
            // screen text, packet payloads or credentials.
            AgentEventBus.publishRuntimeSnapshot(current)
            val monitorPrefs = getSharedPreferences("game_runtime_monitor", MODE_PRIVATE)
            val previousRaw = monitorPrefs.getString("last_snapshot", null)
            val now = System.currentTimeMillis()
            val previous = previousRaw?.let { runCatching { JSONObject(it) }.getOrNull() }

            val currentRx = current.optJSONObject("network_counters")
                ?.optLong("rx_bytes_cumulative", -1L) ?: -1L
            val currentTx = current.optJSONObject("network_counters")
                ?.optLong("tx_bytes_cumulative", -1L) ?: -1L
            val previousRx = previous?.optJSONObject("network_counters")
                ?.optLong("rx_bytes_cumulative", -1L) ?: -1L
            val previousTx = previous?.optJSONObject("network_counters")
                ?.optLong("tx_bytes_cumulative", -1L) ?: -1L

            val samePackageBaseline = previous?.optString("package") == packageName
            val pending = if (samePackageBaseline) {
                runCatching {
                    JSONObject(monitorPrefs.getString("pending_telemetry", "{}").orEmpty())
                }.getOrDefault(JSONObject())
            } else {
                // A changed selected package starts a new counter baseline; never mix UIDs.
                monitorPrefs.edit().remove("pending_telemetry").apply()
                JSONObject()
            }
            if (previous != null && samePackageBaseline) {
                val rxDelta = if (currentRx >= 0L && previousRx >= 0L && currentRx >= previousRx) currentRx - previousRx else 0L
                val txDelta = if (currentTx >= 0L && previousTx >= 0L && currentTx >= previousTx) currentTx - previousTx else 0L
                pending.put("rx_delta_bytes", pending.optLong("rx_delta_bytes") + rxDelta)
                pending.put("tx_delta_bytes", pending.optLong("tx_delta_bytes") + txDelta)
                pending.put("network_samples", pending.optInt("network_samples") + 1)
                if (rxDelta > 0L || txDelta > 0L) {
                    AgentEventBus.publish(
                        "network",
                        "per_uid_network_delta",
                        activeTaskId,
                        JSONObject()
                            .put("package_name", packageName)
                            .put("source", "network_stats_manager_uid")
                            .put("granularity", "per_uid_bytes")
                            .put("rx_delta_bytes", rxDelta)
                            .put("tx_delta_bytes", txDelta)
                            .put("sample_window_ms", (now - previous.optLong("captured_at", now)).coerceAtLeast(0L))
                    )
                }
                if (!pending.has("first_sample_at")) pending.put("first_sample_at", previous.optLong("captured_at", now))
                pending.put("last_sample_at", now)

                val apkChanged = previous.optString("version_code") != current.optString("version_code") ||
                    previous.optString("last_update_time") != current.optString("last_update_time") ||
                    previous.optJSONArray("apk_sha256")?.toString() != current.optJSONArray("apk_sha256")?.toString()
                if (apkChanged) {
                    pending.put("apk_update_detected", true)
                    pending.put("previous_game_version", previous.optString("version_name"))
                    pending.put("current_game_version", current.optString("version_name"))
                    pending.put("previous_version_code", previous.optLong("version_code"))
                    pending.put("current_version_code", current.optLong("version_code"))
                    pending.put("previous_last_update_time", previous.optLong("last_update_time"))
                    pending.put("current_last_update_time", current.optLong("last_update_time"))
                    pending.put("current_apk_sha256", current.optJSONArray("apk_sha256") ?: JSONArray())
                }
                if (pending.optLong("rx_delta_bytes") > 0L || pending.optLong("tx_delta_bytes") > 0L ||
                    pending.optBoolean("apk_update_detected")) {
                    pending.put("package", packageName)
                    pending.put("telemetry_type", "installed_game_runtime")
                    pending.put("network_source", "network_stats_manager_uid")
                    pending.put("network_granularity", "per_uid_byte_deltas")
                    monitorPrefs.edit().putString("pending_telemetry", pending.toString()).apply()
                }
            }
            monitorPrefs.edit().putString("last_snapshot", current.toString()).apply()
        } catch (_: Throwable) {
            // Monitoring is best-effort and must never interfere with task execution or heartbeat.
        }
    }

    private fun workerCapabilities(): JSONObject {
        val selectedPackage = getSharedPreferences("worker", MODE_PRIVATE)
            .getString("selected_game_package", "com.global.ztmslg")
            .orEmpty().trim().ifBlank { "com.global.ztmslg" }
        // Heartbeat may refresh descriptive build metadata only. Feature grants
        // are controlled by owner enrollment and are never self-declared by the APK.
        return JSONObject()
            .put("protocol", "pns-worker/0.1")
            .put("app_version", BuildConfig.VERSION_NAME)
            .put("game_package", selectedPackage)
    }

    private fun settings(): String? {
        val token = getSharedPreferences("worker", MODE_PRIVATE)
            .getString("token", "").orEmpty().trim()
        return token.takeIf { PnsWorkerTokenValidator.isValidForAuthentication(it) }
    }

    @Synchronized
    private fun pollOrHeartbeat() {
        val token = settings() ?: return
        val current = activeTaskId
        if (current != null) {
            if (System.currentTimeMillis() - lastHeartbeatAt > 25_000) {
                runCatching {
                    api(token, JSONObject().put("action", "heartbeat_task").put("task_id", current))
                }
                lastHeartbeatAt = System.currentTimeMillis()
            }
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastHeartbeatAt > 25_000) {
            // Refresh server-side capabilities on every heartbeat. The APK can be
            // upgraded in place without re-enrollment, so the enrollment-time
            // app_version must not remain stale in pns_workers.capabilities.
            val capabilities = workerCapabilities()
            if (runCatching {
                api(token, JSONObject()
                    .put("action", "heartbeat")
                    .put("capabilities", capabilities))
            }.isSuccess) {
                lastHeartbeatAt = now
            }
        }
        val response = runCatching {
            api(token, JSONObject().put("action", "claim"))
        }.getOrNull() ?: return
        if (!response.optBoolean("ok")) return
        val task = response.optJSONObject("task") ?: return
        val taskId = task.optString("id")
        if (taskId.isBlank()) return
        activeTaskId = taskId
        lastHeartbeatAt = System.currentTimeMillis()
        executor.execute { executeTask(token, task) }
    }

    private fun evidencePayloadBytesFor(evidence: JSONArray): Int =
        (0 until evidence.length()).sumOf { index ->
            evidence.optJSONObject(index)?.optJSONObject("payload")?.toString()
                ?.toByteArray(Charsets.UTF_8)?.size ?: 0
        }

    private fun executeTask(token: String, task: JSONObject) {
        val taskId = task.optString("id")
        try {
            latestGameUiObservation.set(null)
            lastObservationScheduleAt.set(0L)
            capturedUiSnapshots.clear()
            dailyQuestClaimsCompleted = 0
            dailyQuestStopReason = "not_run"
            val steps = task.optJSONArray("steps") ?: JSONArray()
            val scenarioName = task.optString("scenario_name").ifBlank { "unknown" }
            val taskPackage = task.optString("game_package").trim()
            val selectedPackage = getSharedPreferences("worker", MODE_PRIVATE)
                .getString("selected_game_package", "com.global.ztmslg")
                .orEmpty().trim().ifBlank { "com.global.ztmslg" }
            if (taskPackage.isBlank() || taskPackage != selectedPackage) {
                throw IllegalArgumentException("Задание предназначено для другого экземпляра игры: $taskPackage")
            }
            val expectedSafetyClass = when (scenarioName) {
                "daily_quests" -> "bounded_claims"
                "field_exploration", "resource_march", "daily_quest_action" -> "interactive_ui"
                else -> "read_only"
            }
            if (task.optString("safety_class") != expectedSafetyClass) {
                throw IllegalArgumentException("Task safety class does not match the pinned scenario")
            }
            val safetyError = ScenarioSafetyPolicy.validate(scenarioName, steps, taskPackage)
            if (safetyError != null) throw IllegalArgumentException(safetyError)
            awaitRuntimeSnapshotForActiveGame(selectedPackage)
            val result = JSONObject()
                .put("executed_steps", steps.length())
                .put("task_type", task.optString("task_type"))
                .put("scenario_name", scenarioName)
                .put("game_package", taskPackage)
            for (i in 0 until steps.length()) {
                val step = steps.optJSONObject(i) ?: throw IllegalArgumentException("Некорректный шаг #$i")
                executeStep(step)
            }
            result.put("safety_class", expectedSafetyClass)
                .put("daily_claims_completed", dailyQuestClaimsCompleted)
                .put("daily_claim_stop_reason", dailyQuestStopReason)
            if (expectedSafetyClass == "interactive_ui") {
                val finalObservation = capturedUiSnapshots.lastOrNull()
                    ?: throw IllegalStateException("Interactive task has no post-action UI observation")
                val finalCategory = finalObservation.optJSONObject("screen_classification")
                    ?.optString("category", "unknown") ?: "unknown"
                result.put("interaction_sequence_status", "completed")
                    .put("post_action_observation_status", "captured")
                    .put("post_action_screen_category", finalCategory)
                    .put("semantic_action_verification", "not_performed")
            }
            val evidence = JSONArray()
            capturedUiSnapshots.takeLast(4).forEach { snapshot ->
                evidence.put(
                    JSONObject()
                        .put("evidence_type", "ui_snapshot")
                        .put("payload", snapshot),
                )
            }
            val monitorPrefs = getSharedPreferences("game_runtime_monitor", MODE_PRIVATE)
            val pendingTelemetryRaw = monitorPrefs.getString("pending_telemetry", null)
            if (!pendingTelemetryRaw.isNullOrBlank()) {
                val pendingTelemetry = runCatching { JSONObject(pendingTelemetryRaw) }.getOrNull()
                if (pendingTelemetry != null) {
                    // The Edge Function accepts at most 128 KiB of evidence payloads.
                    // Leave telemetry buffered when existing UI evidence leaves insufficient room.
                    val evidencePayloadBytes = (0 until evidence.length()).sumOf { index ->
                        evidence.optJSONObject(index)?.optJSONObject("payload")?.toString()
                            ?.toByteArray(Charsets.UTF_8)?.size ?: 0
                    }
                    val telemetryBytes = pendingTelemetry.toString().toByteArray(Charsets.UTF_8).size
                    if (evidence.length() < 5 && evidencePayloadBytes + telemetryBytes <= 120 * 1024) {
                        evidence.put(JSONObject()
                            .put("evidence_type", "worker_diagnostic")
                            .put("payload", pendingTelemetry))
                        result.put("runtime_telemetry_included", true)
                    }
                }
            }
            val eventTimeline = AgentEventBus.snapshot(32)
            val timelinePayload = JSONObject()
                .put("events", eventTimeline)
                .put("temporal_candidates", AgentEventBus.temporalCandidates(5_000L, 32))
            val timelineBytes = timelinePayload.toString().toByteArray(Charsets.UTF_8).size
            if (eventTimeline.length() > 0 && evidence.length() < 5 &&
                evidencePayloadBytesFor(evidence) + timelineBytes <= 120 * 1024) {
                evidence.put(JSONObject()
                    .put("evidence_type", "agent_event_timeline")
                    .put("payload", timelinePayload))
                result.put("agent_event_timeline_included", true)
                    .put("agent_event_count", eventTimeline.length())
            }
            api(
                token,
                JSONObject()
                    .put("action", "complete")
                    .put("task_id", taskId)
                    .put("result", result)
                    .put("evidence", evidence),
            )
            if (result.optBoolean("runtime_telemetry_included") &&
                !pendingTelemetryRaw.isNullOrBlank() &&
                monitorPrefs.getString("pending_telemetry", null) == pendingTelemetryRaw) {
                monitorPrefs.edit().remove("pending_telemetry").apply()
            }
        } catch (error: Throwable) {
            runCatching {
                val failure = JSONObject()
                    .put("action", "fail")
                    .put("task_id", taskId)
                    .put("error", (error.message ?: "Executor error").take(500))
                    .put("retryable", error !is IllegalArgumentException)
                val failureEvidence = JSONArray()
                var evidenceBytes = 0
                capturedUiSnapshots.takeLast(2).forEach { snapshot ->
                    val item = JSONObject()
                        .put("evidence_type", "ui_snapshot")
                        .put("payload", snapshot)
                    val itemBytes = item.optJSONObject("payload")?.toString()
                        ?.toByteArray(Charsets.UTF_8)?.size ?: 0
                    if (failureEvidence.length() < 2 && evidenceBytes + itemBytes <= 120 * 1024) {
                        failureEvidence.put(item)
                        evidenceBytes += itemBytes
                    }
                }
                if (failureEvidence.length() > 0) failure.put("evidence", failureEvidence)
                api(token, failure)
            }
        } finally {
            activeTaskId = null
            latestGameUiObservation.set(null)
            lastHeartbeatAt = 0L
        }
    }

    /** Drain lifecycle snapshots already queued for the active game before scenario actions. */
    private fun awaitRuntimeSnapshotForActiveGame(selectedPackage: String) {
        // Monitoring must remain best-effort: an executor/window failure cannot fail a game task.
        runCatching {
            val activePackage = rootInActiveWindow?.packageName?.toString().orEmpty()
            if (!GameForegroundGuard.isSelectedGame(activePackage, selectedPackage)) return
            if (!selectedGameForeground) {
                selectedGameForeground = true
                runtimeMonitorExecutor.execute { monitorInstalledGameRuntime() }
            }
            // Wait for queued read-only work, not a new sample.
            runtimeMonitorExecutor.submit {}.get()
        }
    }

    private fun executeDailyQuestClaims(maxClaims: Int) {
        requireSelectedGameForeground()
        val selectedPackage = getSharedPreferences("worker", MODE_PRIVATE)
            .getString("selected_game_package", "com.global.ztmslg")
            .orEmpty().trim().ifBlank { "com.global.ztmslg" }
        val engine = LiveGameStateEngine(selectedPackage)
        val startedAt = System.currentTimeMillis()
        val attemptedFingerprints = mutableSetOf<String>()

        data class OcrWord(
            val text: String,
            val left: Float,
            val top: Float,
            val right: Float,
            val bottom: Float,
            val confidence: Double,
        ) {
            val centerY: Float get() = (top + bottom) / 2f
        }
        data class OcrLine(val items: MutableList<OcrWord>) {
            val centerY: Float get() = items.map { it.centerY }.average().toFloat()
            val text: String get() = items.sortedBy { it.left }.joinToString(" ") { it.text }
            val confidence: Double get() = items.minOfOrNull { it.confidence } ?: 0.0
        }
        data class RewardRow(
            val progressText: String,
            val rewardText: String,
            val targetY: Float,
            val confidence: Double,
        )

        repeat(maxClaims) {
            requireSelectedGameForeground()
            val beforeSnapshot = captureLatestGameUiSnapshot(800L)
            capturedUiSnapshots.add(beforeSnapshot)
            val category = beforeSnapshot.optJSONObject("screen_classification")
                ?.optString("category").orEmpty()
            val ocr = beforeSnapshot.optJSONObject("screenshot_ocr")
                ?.optString("text").orEmpty()
            val observedAt = beforeSnapshot.optLong("captured_at_ms", System.currentTimeMillis())
            val fingerprintInput = "$category|$ocr"
            val fingerprint = java.security.MessageDigest.getInstance("SHA-256")
                .digest(fingerprintInput.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            val observation = LiveGameStateEngine.Observation(
                packageName = beforeSnapshot.optString("package_name"),
                observedAtMs = observedAt,
                screenCategory = category,
                ocrText = ocr,
                fingerprint = fingerprint
            )

            if (category != "quests") {
                dailyQuestStopReason = "quest_screen_not_confirmed"
                return
            }
            val normalized = ocr.lowercase(java.util.Locale.ROOT).replace('ё', 'е')
            if (!normalized.contains("суточный") || !normalized.contains("пункты за суточные квесты")) {
                dailyQuestStopReason = "daily_quest_tab_not_confirmed"
                return
            }

            val ocrWordsArray = beforeSnapshot.optJSONObject("screenshot_ocr")
                ?.optJSONArray("words") ?: JSONArray()
            val displaySize = realDisplaySize()
            val parsedWords = (0 until ocrWordsArray.length()).mapNotNull { index ->
                val item = ocrWordsArray.optJSONObject(index) ?: return@mapNotNull null
                val bounds = item.optJSONObject("bounds") ?: return@mapNotNull null
                val confidence = item.optDouble("confidence", -1.0)
                if (confidence < 70.0) return@mapNotNull null
                val left = bounds.optInt("left", -1)
                val top = bounds.optInt("top", -1)
                val right = bounds.optInt("right", -1)
                val bottom = bounds.optInt("bottom", -1)
                if (left < 0 || top < 0 || right <= left || bottom <= top) return@mapNotNull null
                OcrWord(
                    item.optString("text"),
                    left * displaySize.x / 10000f,
                    top * displaySize.y / 10000f,
                    right * displaySize.x / 10000f,
                    bottom * displaySize.y / 10000f,
                    confidence
                )
            }.sortedBy { it.centerY }

            val lines = mutableListOf<OcrLine>()
            for (word in parsedWords) {
                val line = lines.firstOrNull { kotlin.math.abs(it.centerY - word.centerY) <= 12f }
                if (line != null) line.items.add(word) else lines.add(OcrLine(mutableListOf(word)))
            }

            val rewardRows = mutableListOf<RewardRow>()
            for (line in lines.sortedBy { it.centerY }) {
                val progressWord = line.items.firstOrNull { it.text.contains('/') } ?: continue
                val rewardLines = lines.filter { candidate ->
                    candidate.centerY > line.centerY + 20f &&
                        candidate.centerY < line.centerY + 65f &&
                        candidate.text.contains("Награда", ignoreCase = true) &&
                        candidate.text.contains("+5") &&
                        candidate.text.contains("Пкт", ignoreCase = true)
                }
                if (rewardLines.size != 1) continue
                val rewardLine = rewardLines.single()
                if (!DailyQuestPlanner.isCompletedDailyPointReward(progressWord.text, rewardLine.text)) continue
                val anchor = line.items.minByOrNull { it.left } ?: continue
                if (anchor.left > displaySize.x * 0.35f) continue

                // The observed gold claim button is right-aligned in the verified
                // daily-task row. Its caption is not exposed by Unity OCR, so row
                // progress + adjacent +5 Pkt evidence determine the bounded target.
                val targetY = (line.centerY + 22f * displaySize.y / 1650f)
                    .coerceIn(0f, (displaySize.y - 1).toFloat())
                rewardRows.add(
                    RewardRow(
                        progressText = progressWord.text,
                        rewardText = rewardLine.text,
                        targetY = targetY,
                        confidence = minOf(line.confidence, rewardLine.confidence)
                    )
                )
            }

            val row = rewardRows.minByOrNull { it.targetY }
            val candidate = row?.let {
                LiveGameStateEngine.Candidate(
                    type = LiveGameStateEngine.ActionType.CLAIM_VERIFIED_FREE_DAILY_POINTS,
                    selector = "Получить",
                    progressText = it.progressText,
                    rewardText = it.rewardText,
                    confidence = it.confidence,
                    normalizedX = 8_400,
                    normalizedY = (it.targetY * 10_000f / displaySize.y).toInt().coerceIn(0, 10_000),
                    uniqueTarget = true
                )
            }
            val decision = engine.evaluate(
                observation = observation,
                candidate = candidate,
                nowMs = System.currentTimeMillis(),
                startedAtMs = startedAt,
                verifiedActions = dailyQuestClaimsCompleted,
                attemptedFingerprints = attemptedFingerprints
            )
            when (decision) {
                is LiveGameStateEngine.Decision.ObserveAgain -> {
                    dailyQuestStopReason = when (decision.reason) {
                        "no_action_candidate" -> "no_verified_completed_daily_point_reward"
                        else -> decision.reason
                    }
                    return
                }
                is LiveGameStateEngine.Decision.Stop -> {
                    dailyQuestStopReason = decision.reason
                    return
                }
                is LiveGameStateEngine.Decision.Execute -> {
                    attemptedFingerprints.add(fingerprint)
                    val x = displaySize.x * decision.candidate.normalizedX / 10_000f
                    val y = displaySize.y * decision.candidate.normalizedY / 10_000f
                    latestGameUiObservation.set(null)
                    val tapStartedAt = System.currentTimeMillis()
                    if (!tapCoordinates(x, y)) {
                        throw IllegalStateException("Daily quest reward tap was not completed by Android")
                    }
                    Thread.sleep(1_200L)
                    requireSelectedGameForeground()
                    val afterSnapshot = captureLatestGameUiSnapshot(1_500L, tapStartedAt)
                    capturedUiSnapshots.add(afterSnapshot)
                    val afterOcr = afterSnapshot.optJSONObject("screenshot_ocr")
                        ?.optString("text").orEmpty()
                    val afterCategory = afterSnapshot.optJSONObject("screen_classification")
                        ?.optString("category").orEmpty()
                    val afterFingerprintInput = "$afterCategory|$afterOcr"
                    val afterFingerprint = java.security.MessageDigest.getInstance("SHA-256")
                        .digest(afterFingerprintInput.toByteArray(Charsets.UTF_8))
                        .joinToString("") { "%02x".format(it) }
                    val afterObservation = LiveGameStateEngine.Observation(
                        packageName = afterSnapshot.optString("package_name"),
                        observedAtMs = afterSnapshot.optLong("captured_at_ms", System.currentTimeMillis()),
                        screenCategory = afterCategory,
                        ocrText = afterOcr,
                        fingerprint = afterFingerprint
                    )
                    val verified = engine.verifyTransition(
                        before = observation,
                        after = afterObservation,
                        candidate = decision.candidate,
                        nowMs = System.currentTimeMillis()
                    )
                    if (!verified) {
                        dailyQuestStopReason = "post_claim_state_not_verified"
                        return
                    }
                    dailyQuestClaimsCompleted++
                    dailyQuestStopReason = "claim_verified_reobserve"
                }
            }
        }
        if (dailyQuestClaimsCompleted >= maxClaims) dailyQuestStopReason = "claim_limit_reached"
    }

    private fun executeStep(step: JSONObject) {
        when (step.optString("type")) {
            "daily_quest_claims" -> {
                if (dailyQuestClaimsCompleted != 0 || dailyQuestStopReason != "not_run") {
                    throw IllegalStateException("Daily quest claim step may run only once per task")
                }
                val maxClaims = step.optInt("max_claims", -1)
                if (maxClaims != 5) throw IllegalArgumentException("Daily quest claim limit mismatch")
                executeDailyQuestClaims(maxClaims)
            }
            "wait" -> {
                val millis = step.optLong("duration_ms", 1000L).coerceIn(250L, 10_000L)
                Thread.sleep(millis)
            }
            "back" -> {
                requireSelectedGameForeground()
                if (!performGlobalAction(GLOBAL_ACTION_BACK)) throw IllegalStateException("Не удалось выполнить Back")
            }
            "tap_text" -> {
                requireSelectedGameForeground()
                val needle = step.optString("text").trim()
                if (needle.isEmpty() || !tapMatchingNode(needle, false)) throw IllegalStateException("Не найден кликабельный текст: $needle")
            }
            "tap_ocr_word" -> {
                requireSelectedGameForeground()
                val needle = step.optString("text").trim()
                val normalizedNeedle = needle.lowercase(java.util.Locale.ROOT).filter { it.isLetterOrDigit() }
                if (normalizedNeedle.isEmpty() || needle.any { it.isWhitespace() }) {
                    throw IllegalArgumentException("tap_ocr_word requires one word in text")
                }
                val snapshot = captureGameUiSnapshot()
                capturedUiSnapshots.add(snapshot)
                val words = snapshot.optJSONObject("screenshot_ocr")?.optJSONArray("words")
                    ?: throw IllegalStateException("OCR word boxes are unavailable")
                val matches = (0 until words.length()).mapNotNull { index ->
                    words.optJSONObject(index)?.takeIf { item ->
                        item.optString("text").lowercase(java.util.Locale.ROOT)
                            .filter { it.isLetterOrDigit() } == normalizedNeedle
                    }
                }
                if (matches.size != 1) {
                    throw IllegalStateException("OCR word match must be unique: $needle (matches=${matches.size})")
                }
                val match = matches.single()
                val confidence = match.optDouble("confidence", -1.0)
                if (confidence < 55.0) {
                    throw IllegalStateException("OCR confidence too low for tap: $needle ($confidence)")
                }
                val bounds = match.optJSONObject("bounds")
                    ?: throw IllegalStateException("OCR word has no bounding box: $needle")
                val displaySize = realDisplaySize()
                val left = bounds.optInt("left", -1)
                val top = bounds.optInt("top", -1)
                val right = bounds.optInt("right", -1)
                val bottom = bounds.optInt("bottom", -1)
                if (left < 0 || top < 0 || right <= left || bottom <= top) {
                    throw IllegalStateException("Invalid OCR word bounds: $needle")
                }
                val offsetX = step.optInt("offset_x_px", 0)
                val offsetY = step.optInt("offset_y_px", 0)
                val x = ((left + right) / 2f * displaySize.x / 10000f + offsetX)
                    .coerceIn(0f, (displaySize.x - 1).toFloat())
                val y = ((top + bottom) / 2f * displaySize.y / 10000f + offsetY)
                    .coerceIn(0f, (displaySize.y - 1).toFloat())
                val windowBounds = snapshot.optJSONObject("window_bounds")
                    ?: throw IllegalStateException("Active game window bounds are unavailable")
                val windowLeft = windowBounds.optInt("left", 0)
                val windowTop = windowBounds.optInt("top", 0)
                val windowRight = windowBounds.optInt("right", 0)
                val windowBottom = windowBounds.optInt("bottom", 0)
                if (x < windowLeft || x >= windowRight || y < windowTop || y >= windowBottom) {
                    throw IllegalStateException("OCR target is outside the interactive game window: $needle")
                }
                if (!tapCoordinates(x, y)) throw IllegalStateException("OCR word tap failed: $needle")
            }
            "tap_description" -> {
                requireSelectedGameForeground()
                val needle = step.optString("description").trim()
                if (needle.isEmpty() || !tapMatchingNode(needle, true)) throw IllegalStateException("Не найдено описание: $needle")
            }
            "tap_coordinates" -> {
                requireSelectedGameForeground()
                val x = step.optInt("x", -1)
                val y = step.optInt("y", -1)
                val metrics = resources.displayMetrics
                if (x !in 0 until metrics.widthPixels || y !in 0 until metrics.heightPixels) {
                    throw IllegalArgumentException("tap_coordinates must be within the active display bounds")
                }
                if (!tapCoordinates(x.toFloat(), y.toFloat())) throw IllegalStateException("Не удалось нажать координаты")
            }
            "tap_relative", "tap_point" -> {
                requireSelectedGameForeground()
                val x = step.optInt("x", -1)
                val y = step.optInt("y", -1)
                if (x !in 0..10000 || y !in 0..10000) throw IllegalArgumentException("x и y должны быть долями экрана 0–10000")
                val metrics = resources.displayMetrics
                val px = x * metrics.widthPixels / 10000f
                val py = y * metrics.heightPixels / 10000f
                if (!tapCoordinates(px, py)) throw IllegalStateException("Не удалось нажать относительную точку")
            }
            "swipe" -> {
                requireSelectedGameForeground()
                val metrics = resources.displayMetrics
                val sx = step.optInt("start_x", -1)
                val sy = step.optInt("start_y", -1)
                val ex = step.optInt("end_x", -1)
                val ey = step.optInt("end_y", -1)
                val duration = step.optLong("duration_ms", 500L).coerceIn(100L, 10000L)
                if (listOf(sx, sy, ex, ey).any { it !in 0..10000 }) throw IllegalArgumentException("Координаты swipe должны быть 0–10000")
                val path = Path().apply {
                    moveTo(sx * metrics.widthPixels / 10000f, sy * metrics.heightPixels / 10000f)
                    lineTo(ex * metrics.widthPixels / 10000f, ey * metrics.heightPixels / 10000f)
                }
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 0, duration))
                    .build()
                requireSelectedGameForeground()
                if (!dispatchGestureAndWait(gesture, duration + 2_000L)) throw IllegalStateException("Не удалось выполнить swipe")
            }
            "launch_app" -> {
                val requestedPackage = step.optString("package_name").trim()
                if (requestedPackage.isEmpty()) throw IllegalArgumentException("package_name обязателен")
                val prefs = getSharedPreferences("worker", MODE_PRIVATE)
                val selectedGamePackage = prefs.getString("selected_game_package", "com.global.ztmslg")
                    .orEmpty().trim().ifBlank { "com.global.ztmslg" }
                if (requestedPackage != "com.global.ztmslg" && requestedPackage != selectedGamePackage) {
                    throw IllegalArgumentException("launch_app is restricted to the selected game package")
                }
                val packageName = selectedGamePackage
                val launch = packageManager.getLaunchIntentForPackage(packageName)
                    ?: throw IllegalStateException("Приложение не найдено: $packageName")
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
            }
            "ensure_city" -> {
                requireSelectedGameForeground()
                var actual = captureClassifiedScreenWithUnknownRetry(capturedUiSnapshots).first
                if (actual != "city") {
                    var backPresses = 0
                    while (ScreenGuardRetryPolicy.canReturnToCityFrom(actual) && backPresses < 2) {
                        requireSelectedGameForeground()
                        if (!performGlobalAction(GLOBAL_ACTION_BACK)) {
                            throw IllegalStateException("Не удалось выполнить безопасный возврат в город")
                        }
                        Thread.sleep(700L)
                        actual = captureClassifiedScreenWithUnknownRetry(capturedUiSnapshots).first
                        backPresses++
                        if (actual == "city") break
                    }
                }
                if (actual != "city") {
                    throw IllegalStateException("City normalization blocked: actual=$actual")
                }
            }
            "assert_screen" -> {
                val expected = step.optString("category").trim().lowercase(java.util.Locale.ROOT)
                val allowed = setOf("city", "building", "quests", "map", "heroes", "alliance", "mail", "events", "battle")
                if (expected !in allowed) {
                    throw IllegalArgumentException("assert_screen category must be one of: ${allowed.joinToString()}")
                }
                val (actual, snapshot) = captureClassifiedScreenWithUnknownRetry(capturedUiSnapshots)
                if (actual != expected) {
                    val classification = snapshot.optJSONObject("screen_classification")
                    val reason = classification?.optString("reason", "classification_missing") ?: "classification_missing"
                    throw IllegalStateException("Screen guard failed: expected=$expected actual=$actual reason=$reason")
                }
            }
            "capture_ui" -> {
                capturedUiSnapshots.add(captureGameUiSnapshot())
            }
            else -> throw IllegalArgumentException("Неизвестный тип шага: ${step.optString("type")}")
        }
    }

    /**
     * Retries only an unknown OCR classification. A recognized but unexpected screen
     * is returned immediately so callers fail closed instead of navigating blindly.
     */
    private fun captureClassifiedScreenWithUnknownRetry(
        capturedUiSnapshots: MutableList<JSONObject>,
    ): Pair<String, JSONObject> {
        var lastSnapshot = JSONObject()
        repeat(ScreenGuardRetryPolicy.MAX_UNKNOWN_ATTEMPTS) { attempt ->
            requireSelectedGameForeground()
            lastSnapshot = captureGameUiSnapshot()
            val category = lastSnapshot.optJSONObject("screen_classification")
                ?.optString("category", "unknown") ?: "unknown"
            if (!ScreenGuardRetryPolicy.shouldRetry(category, attempt)) {
                lastSnapshot.put("screen_guard_attempts", attempt + 1)
                capturedUiSnapshots.add(lastSnapshot)
                return category to lastSnapshot
            }
            Thread.sleep(ScreenGuardRetryPolicy.RETRY_DELAY_MS)
        }
        val category = lastSnapshot.optJSONObject("screen_classification")
            ?.optString("category", "unknown") ?: "unknown"
        lastSnapshot.put("screen_guard_attempts", ScreenGuardRetryPolicy.MAX_UNKNOWN_ATTEMPTS)
        capturedUiSnapshots.add(lastSnapshot)
        return category to lastSnapshot
    }

    private fun requireSelectedGameForeground() {
        val prefs = getSharedPreferences("worker", MODE_PRIVATE)
        val selectedPackage = prefs.getString("selected_game_package", "com.global.ztmslg")
            .orEmpty().trim().ifBlank { "com.global.ztmslg" }
        val root = rootInActiveWindow ?: throw IllegalStateException("Нет активного окна для игрового действия")
        val activePackage = try {
            root.packageName?.toString().orEmpty()
        } finally {
            root.recycle()
        }
        if (!GameForegroundGuard.isSelectedGame(activePackage, selectedPackage)) {
            throw IllegalStateException("Игровое действие заблокировано вне выбранной игры: active=$activePackage selected=$selectedPackage")
        }
    }

    /**
     * Captures only visible, non-editable accessibility labels from the selected game window.
     * Avoids screenshots, input fields, account credentials, and unrelated apps.
     */
    /**
     * Captures visible game accessibility labels and performs on-device OCR on a screenshot.
     * The bitmap is processed in memory only; no screenshot file is written to disk.
     */
    private fun scheduleGameObservationCapture() {
        val now = SystemClock.elapsedRealtime()
        while (true) {
            val previous = lastObservationScheduleAt.get()
            if (now - previous < 500L) return
            if (lastObservationScheduleAt.compareAndSet(previous, now)) break
        }
        runCatching {
            executor.schedule({
                if (activeTaskId == null) return@schedule
                runCatching {
                    requireSelectedGameForeground()
                    val snapshot = captureGameUiSnapshot()
                    snapshot.put("observation_sequence", observationSequence.incrementAndGet())
                    snapshot.put("observation_source", "accessibility_event")
                    latestGameUiObservation.set(snapshot)
                }
            }, 300L, TimeUnit.MILLISECONDS)
        }
    }

    /**
     * Uses a recent event-triggered observation when available; otherwise performs
     * a fresh capture. The cache is memory-only and scoped to the active task.
     */
    private fun captureLatestGameUiSnapshot(maxAgeMs: Long, notBeforeMs: Long = 0L): JSONObject {
        val now = System.currentTimeMillis()
        val cached = latestGameUiObservation.get()
        val capturedAt = cached?.optLong("captured_at_ms", 0L) ?: 0L
        if (cached != null && capturedAt >= notBeforeMs && capturedAt > 0L && now >= capturedAt && now - capturedAt <= maxAgeMs) {
            return JSONObject(cached.toString())
        }
        requireSelectedGameForeground()
        val fresh = captureGameUiSnapshot()
        fresh.put("observation_sequence", observationSequence.incrementAndGet())
        fresh.put("observation_source", "direct_capture")
        latestGameUiObservation.set(fresh)
        return JSONObject(fresh.toString())
    }

    private fun captureGameUiSnapshot(): JSONObject {
        val root = rootInActiveWindow ?: throw IllegalStateException("Нет активного окна для capture_ui")
        val activePackage = root.packageName?.toString().orEmpty()
        val windowBounds = android.graphics.Rect()
        root.getBoundsInScreen(windowBounds)
        val prefs = getSharedPreferences("worker", MODE_PRIVATE)
        val selectedPackage = prefs.getString("selected_game_package", "com.global.ztmslg")
            .orEmpty().ifBlank { "com.global.ztmslg" }
        if (!GameForegroundGuard.isSelectedGame(activePackage, selectedPackage)) {
            root.recycle()
            throw IllegalStateException("capture_ui заблокирован вне игры: $activePackage")
        }

        val labels = JSONArray()
        var visited = 0
        try {
            fun walk(node: AccessibilityNodeInfo) {
                if (visited >= 100 || labels.length() >= 60) return
                visited++
                val className = node.className?.toString().orEmpty()
                val isEditable = node.isEditable || className.contains("EditText", ignoreCase = true)
                if (!isEditable) {
                    val text = node.text?.toString()?.trim().orEmpty().take(120)
                    val description = node.contentDescription?.toString()?.trim().orEmpty().take(120)
                    if (text.isNotEmpty() || description.isNotEmpty()) {
                        val item = JSONObject().put("clickable", node.isClickable)
                        if (text.isNotEmpty()) item.put("text", text)
                        if (description.isNotEmpty()) item.put("description", description)
                        labels.put(item)
                    }
                }
                for (i in 0 until node.childCount) {
                    if (visited >= 100 || labels.length() >= 60) break
                    val child = node.getChild(i) ?: continue
                    walk(child)
                }
            }
            walk(root)
        } finally {
            root.recycle()
        }

        val ocr = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            JSONObject()
                .put("status", "unsupported")
                .put("reason", "screen_capture_requires_android_11_api_30")
        } else {
            runCatching {
                requireSelectedGameForeground()
                val bitmap = captureGameScreenshot()
                try {
                    requireSelectedGameForeground()
                    recognizeScreenshot(bitmap)
                } finally {
                    bitmap.recycle()
                }
            }.getOrElse { error ->
                JSONObject()
                    .put("status", "failed")
                    .put("error", (error.message ?: "Screenshot OCR failed").take(240))
            }
        }

        val screenClassification = GameScreenClassifier.classify(
            if (ocr.optString("status") == "ok") ocr else JSONObject()
        )

        val observation = JSONObject()
            .put("package_name", activePackage)
            .put("window_bounds", JSONObject()
                .put("left", windowBounds.left)
                .put("top", windowBounds.top)
                .put("right", windowBounds.right)
                .put("bottom", windowBounds.bottom))
            .put("captured_at_ms", System.currentTimeMillis())
            .put("node_count", visited)
            .put("labels", labels)
            .put("screenshot_ocr", ocr)
            .put("screen_classification", screenClassification)
            .put("note", if (labels.length() == 0 && ocr.optString("status") != "ok") {
                "No accessibility labels and screenshot OCR unavailable; Unity-rendered UI may not be readable."
            } else "")
        AgentEventBus.publishVisualObservation(observation, activeTaskId)
        return observation
    }

    @android.annotation.TargetApi(30)
    private fun captureGameScreenshot(): Bitmap {
        val latch = CountDownLatch(1)
        val result = AtomicReference<Bitmap?>(null)
        val failure = AtomicReference<String?>(null)

        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                try {
                    val hardwareBuffer = screenshot.hardwareBuffer
                    try {
                        val hardwareBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                        if (hardwareBitmap == null) {
                            failure.set("Не удалось преобразовать screenshot HardwareBuffer в Bitmap")
                        } else {
                            result.set(hardwareBitmap.copy(Bitmap.Config.ARGB_8888, false))
                            hardwareBitmap.recycle()
                        }
                    } finally {
                        hardwareBuffer.close()
                    }
                } catch (error: Throwable) {
                    failure.set(error.message ?: "Screenshot conversion failed")
                } finally {
                    latch.countDown()
                }
            }

            override fun onFailure(errorCode: Int) {
                failure.set("takeScreenshot error=$errorCode")
                latch.countDown()
            }
        })

        if (!latch.await(12, TimeUnit.SECONDS)) {
            throw IllegalStateException("Тайм-аут получения снимка экрана")
        }
        return result.get() ?: throw IllegalStateException(failure.get() ?: "Screenshot bitmap is empty")
    }

    private val paddleOcrAdapter by lazy { PaddleOcrAdapter(this) }

    private fun recognizeScreenshot(bitmap: Bitmap): JSONObject = synchronized(ocrLock) {
        val paddle = runCatching { paddleOcrAdapter.recognize(bitmap) }
        val paddleResult = paddle.getOrNull()
        val paddleWords = paddleResult?.optJSONArray("words")?.length() ?: 0
        val paddleLines = paddleResult?.optJSONArray("lines")?.length() ?: 0

        // PaddleOCR currently supplies reliable line boxes but may return no word boxes.
        // Tesseract is therefore a complementary geometry pass, not merely an exception fallback.
        val needsTesseract = paddleResult == null || paddleWords == 0 || paddleLines == 0
        val tesseract = if (needsTesseract) {
            runCatching { recognizeScreenshotWithTesseract(bitmap) }
        } else null

        if (paddleResult == null && tesseract?.isSuccess != true) {
            return@synchronized JSONObject()
                .put("status", "failed")
                .put("engine", "none")
                .put("error", (tesseract?.exceptionOrNull()?.message ?: "All OCR engines failed").take(240))
                .put("primary_engine_error", (paddle.exceptionOrNull()?.message ?: "PaddleOCR failed").take(240))
                .put("capture_method", "AccessibilityService.takeScreenshot")
        }

        val primary = paddleResult ?: tesseract!!.getOrThrow()
        val fallback = tesseract?.getOrNull()
        val merged = JSONObject(primary.toString())
        if ((merged.optJSONArray("words")?.length() ?: 0) == 0 && fallback != null) {
            merged.put("words", fallback.optJSONArray("words") ?: JSONArray())
        }
        if ((merged.optJSONArray("lines")?.length() ?: 0) == 0 && fallback != null) {
            merged.put("lines", fallback.optJSONArray("lines") ?: JSONArray())
        }
        merged.put("engine", when {
            paddleResult != null && fallback != null -> "paddleocr+tesseract_fusion"
            paddleResult != null -> "paddleocr"
            else -> "tesseract_fallback"
        })
        merged.put("primary_engine", if (paddleResult != null) "paddleocr" else "tesseract")
        merged.put("secondary_engine", if (fallback != null) "tesseract" else JSONObject.NULL)
        merged.put("word_boxes_source", if (paddleWords > 0) "paddleocr" else if (fallback != null) "tesseract" else "none")
        merged.put("paddle_line_count", paddleLines)
        merged.put("paddle_word_count", paddleWords)
        merged.put("tesseract_used", fallback != null)
        if (paddle.isFailure) merged.put("primary_engine_error", (paddle.exceptionOrNull()?.message ?: "PaddleOCR failed").take(240))
        merged.put("capture_method", "AccessibilityService.takeScreenshot")
    }

    private fun recognizeScreenshotWithTesseract(bitmap: Bitmap): JSONObject = synchronized(ocrLock) {
        val api = getOrCreateTesseract()
        api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
        api.setImage(bitmap)
        try {
            val text = api.getUTF8Text().orEmpty().take(12000)
            val width = bitmap.width.coerceAtLeast(1)
            val height = bitmap.height.coerceAtLeast(1)
            val lines = extractOcrItems(api, TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE, width, height, 250)
            val words = extractOcrItems(api, TessBaseAPI.PageIteratorLevel.RIL_WORD, width, height, 500)

            JSONObject()
                .put("status", "ok")
                .put("engine", "tesseract4android_5.5.1")
                .put("language", "rus")
                .put("page_segmentation", "single_block")
                .put("processed_on_device", true)
                .put("image_width", width)
                .put("image_height", height)
                .put("text", text)
                .put("lines", lines)
                .put("words", words)
        } finally {
            api.clear()
        }
    }

    private fun extractOcrItems(
        api: TessBaseAPI,
        level: Int,
        width: Int,
        height: Int,
        limit: Int
    ): JSONArray {
        val items = JSONArray()
        val iterator = api.getResultIterator() ?: return items
        try {
            iterator.begin()
            do {
                val itemText = iterator.getUTF8Text(level)?.trim().orEmpty().take(160)
                if (itemText.isNotEmpty()) {
                    val bounds = iterator.getBoundingRect(level)
                    val item = JSONObject()
                        .put("text", itemText)
                        .put("bounds", JSONObject()
                            .put("left", (bounds.left * 10000 / width).coerceIn(0, 10000))
                            .put("top", (bounds.top * 10000 / height).coerceIn(0, 10000))
                            .put("right", (bounds.right * 10000 / width).coerceIn(0, 10000))
                            .put("bottom", (bounds.bottom * 10000 / height).coerceIn(0, 10000)))
                    val confidence = iterator.confidence(level)
                    if (confidence >= 0f) item.put("confidence", confidence.toDouble())
                    items.put(item)
                }
            } while (items.length() < limit && iterator.next(level))
        } finally {
            iterator.delete()
        }
        return items
    }

    private fun getOrCreateTesseract(): TessBaseAPI {
        tesseractApi?.let { return it }

        val dataDirectory = File(filesDir, "tesseract")
        val tessdataDirectory = File(dataDirectory, "tessdata")
        if (!tessdataDirectory.exists() && !tessdataDirectory.mkdirs()) {
            throw IllegalStateException("Cannot create private Tesseract data directory")
        }

        val russianModel = File(tessdataDirectory, "rus.traineddata")
        assets.open("tessdata/rus.traineddata").use { input ->
            FileOutputStream(russianModel, false).use { output -> input.copyTo(output) }
        }
        if (russianModel.length() < 1_000_000L) {
            throw IllegalStateException("Russian Tesseract model is missing or incomplete")
        }

        val api = TessBaseAPI()
        val initialized = runCatching {
            api.init(dataDirectory.absolutePath, "rus", TessBaseAPI.OEM_LSTM_ONLY)
        }.getOrDefault(false)
        if (!initialized) {
            api.recycle()
            throw IllegalStateException("Tesseract initialization failed for rus.traineddata")
        }
        tesseractApi = api
        return api
    }

    private fun tapMatchingNode(needle: String, description: Boolean): Boolean {
        requireSelectedGameForeground()
        val root = rootInActiveWindow ?: return false
        val target = findNode(root, needle, description) ?: return false
        var node: AccessibilityNodeInfo? = target
        while (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            node = node.parent
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun findNode(node: AccessibilityNodeInfo, needle: String, description: Boolean): AccessibilityNodeInfo? {
        val own = if (description) node.contentDescription?.toString() else node.text?.toString()
        if (!own.isNullOrBlank() && own.contains(needle, ignoreCase = true)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findNode(child, needle, description)
            if (found != null) return found
        }
        return null
    }

    private fun realDisplaySize(): android.graphics.Point {
        val size = android.graphics.Point()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as android.view.WindowManager)
            .defaultDisplay.getRealSize(size)
        if (size.x <= 0 || size.y <= 0) {
            throw IllegalStateException("Unable to determine physical display dimensions")
        }
        return size
    }

    private fun tapCoordinates(x: Float, y: Float): Boolean {
        requireSelectedGameForeground()
        if (android.os.Build.VERSION.SDK_INT < 24) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        return dispatchGestureAndWait(gesture, 3_000L)
    }

    // dispatchGesture() only confirms that Android accepted the gesture, not that it finished.
    // Wait for the callback so sequential scenario steps cannot race each other.
    private fun dispatchGestureAndWait(
        gesture: GestureDescription,
        timeoutMs: Long
    ): Boolean {
        val latch = CountDownLatch(1)
        val completed = AtomicBoolean(false)
        val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                completed.set(true)
                latch.countDown()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                latch.countDown()
            }
        }, mainHandler)
        if (!accepted) return false
        return try {
            latch.await(timeoutMs.coerceIn(500L, 15_000L), TimeUnit.MILLISECONDS) && completed.get()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    private fun api(token: String, body: JSONObject): JSONObject {
        val connection = URL("${BuildConfig.SUPABASE_URL}/functions/v1/pns-worker")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.doOutput = true
            connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Worker API HTTP $code")
            val parsed = JSONObject(raw)
            if (!parsed.optBoolean("ok")) {
                throw IllegalStateException(parsed.optString("error", "Worker API rejected the request"))
            }
            return parsed
        } finally {
            connection.disconnect()
        }
    }
}
