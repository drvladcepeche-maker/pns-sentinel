package com.psurvival.worker

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

/**
 * Produces a durable scope for one observed daily-quest board generation.
 *
 * The game-provided "Время Сброса" countdown is the only reset signal. Task IDs,
 * local calendar dates and guessed reset hours are deliberately not used.
 * A timer jump is only accepted after a second observation confirms that the
 * new countdown is decreasing as expected. Any ambiguous state fails closed.
 */
internal class DailyQuestBoardScopeTracker(
    private val backend: Backend,
    private val clock: Clock = SystemClockSource,
    private val newScopeId: () -> String = { UUID.randomUUID().toString() },
    private val toleranceSeconds: Long = 90L,
    private val resetJumpThresholdSeconds: Long = 180L
) {
    interface Backend {
        fun read(): String?
        fun write(value: String): Boolean
    }

    interface Clock {
        fun elapsedRealtime(): Long
    }

    data class Observation(val scopeId: String?, val status: String)

    private data class Snapshot(
        val scopeId: String,
        val remainingSeconds: Long,
        val observedElapsedMs: Long,
        val pendingResetRemainingSeconds: Long? = null,
        val pendingResetElapsedMs: Long? = null
    )

    private object SystemClockSource : Clock {
        override fun elapsedRealtime(): Long = SystemClock.elapsedRealtime()
    }

    fun observe(ocrText: String): Observation {
        val remaining = parseResetCountdownSeconds(ocrText)
            ?: return Observation(null, "reset_countdown_not_verified")
        val now = clock.elapsedRealtime()
        if (now < 0L) return Observation(null, "monotonic_clock_invalid")

        val raw = runCatching { backend.read() }.getOrElse {
            return Observation(null, "scope_storage_read_failed")
        }
        if (raw == null) {
            val initial = Snapshot(newScopeId(), remaining, now)
            return if (persist(initial)) Observation(initial.scopeId, "board_scope_initialized")
            else Observation(null, "scope_storage_write_failed")
        }

        val previous = decodeStrict(raw)
            ?: return Observation(null, "scope_storage_corrupt")

        if (now < previous.observedElapsedMs) {
            // A reboot reset elapsedRealtime. If a reset candidate was already
            // pending on this boot, require one more decreasing-timer sample.
            val pendingRemaining = previous.pendingResetRemainingSeconds
            val pendingElapsed = previous.pendingResetElapsedMs
            if (pendingRemaining != null && pendingElapsed != null && now >= pendingElapsed) {
                val pendingExpected = (pendingRemaining - (now - pendingElapsed) / 1000L).coerceAtLeast(0L)
                if (abs(remaining - pendingExpected) <= toleranceSeconds) {
                    val next = Snapshot(newScopeId(), remaining, now)
                    return if (persist(next)) Observation(next.scopeId, "new_board_scope_confirmed_after_reboot")
                    else Observation(null, "scope_storage_write_failed")
                }
            }
            // A lower countdown conservatively preserves the existing scope.
            // If it is higher, start/restart a candidate; never accept it once.
            if (remaining <= previous.remainingSeconds + toleranceSeconds) {
                val reanchored = Snapshot(previous.scopeId, remaining, now)
                return if (persist(reanchored)) {
                    Observation(previous.scopeId, "same_board_reanchored_after_reboot")
                } else Observation(null, "scope_storage_write_failed")
            }
            val pending = previous.copy(
                pendingResetRemainingSeconds = remaining,
                pendingResetElapsedMs = now
            )
            return if (persist(pending)) Observation(null, "reset_candidate_pending_after_reboot")
            else Observation(null, "scope_storage_write_failed")
        }

        val pendingRemaining = previous.pendingResetRemainingSeconds
        val pendingElapsed = previous.pendingResetElapsedMs
        if (pendingRemaining != null && pendingElapsed != null) {
            if (now < pendingElapsed) {
                return Observation(null, "reset_confirmation_waiting_after_reboot")
            }
            val pendingExpected = (pendingRemaining - (now - pendingElapsed) / 1000L).coerceAtLeast(0L)
            if (abs(remaining - pendingExpected) <= toleranceSeconds) {
                val next = Snapshot(newScopeId(), remaining, now)
                return if (persist(next)) Observation(next.scopeId, "new_board_scope_confirmed")
                else Observation(null, "scope_storage_write_failed")
            }

            val oldExpected = (previous.remainingSeconds -
                (now - previous.observedElapsedMs) / 1000L).coerceAtLeast(0L)
            if (abs(remaining - oldExpected) <= toleranceSeconds) {
                val same = Snapshot(previous.scopeId, remaining, now)
                return if (persist(same)) Observation(previous.scopeId, "reset_candidate_rejected_same_board")
                else Observation(null, "scope_storage_write_failed")
            }
            return Observation(null, "reset_confirmation_inconsistent")
        }

        val expected = (previous.remainingSeconds -
            (now - previous.observedElapsedMs) / 1000L).coerceAtLeast(0L)
        val delta = remaining - expected
        if (abs(delta) <= toleranceSeconds) {
            val same = Snapshot(previous.scopeId, remaining, now)
            return if (persist(same)) Observation(previous.scopeId, "same_board")
            else Observation(null, "scope_storage_write_failed")
        }
        if (delta > resetJumpThresholdSeconds) {
            val pending = previous.copy(
                pendingResetRemainingSeconds = remaining,
                pendingResetElapsedMs = now
            )
            return if (persist(pending)) Observation(null, "reset_candidate_pending")
            else Observation(null, "scope_storage_write_failed")
        }
        return Observation(null, "reset_countdown_progress_inconsistent")
    }

    private fun persist(snapshot: Snapshot): Boolean {
        if (!isValidScopeId(snapshot.scopeId) ||
            snapshot.remainingSeconds !in 0L..MAX_COUNTDOWN_SECONDS ||
            snapshot.observedElapsedMs < 0L ||
            (snapshot.pendingResetRemainingSeconds != null &&
                snapshot.pendingResetRemainingSeconds !in 0L..MAX_COUNTDOWN_SECONDS) ||
            (snapshot.pendingResetElapsedMs != null && snapshot.pendingResetElapsedMs < 0L) ||
            (snapshot.pendingResetRemainingSeconds == null) != (snapshot.pendingResetElapsedMs == null)
        ) return false
        val json = JSONObject()
            .put("version", 1)
            .put("scope_id", snapshot.scopeId)
            .put("remaining_seconds", snapshot.remainingSeconds)
            .put("observed_elapsed_ms", snapshot.observedElapsedMs)
        if (snapshot.pendingResetRemainingSeconds != null && snapshot.pendingResetElapsedMs != null) {
            json.put("pending_reset_remaining_seconds", snapshot.pendingResetRemainingSeconds)
                .put("pending_reset_elapsed_ms", snapshot.pendingResetElapsedMs)
        }
        return runCatching { backend.write(json.toString()) }.getOrDefault(false)
    }

    private fun decodeStrict(raw: String): Snapshot? {
        if (raw.length > 4_096) return null
        return runCatching {
        val json = JSONObject(raw)
        if (json.optInt("version", -1) != 1) return null
        val scopeId = json.optString("scope_id")
        val remaining = json.optLong("remaining_seconds", -1L)
        val elapsed = json.optLong("observed_elapsed_ms", -1L)
        if (!isValidScopeId(scopeId) || remaining !in 0L..MAX_COUNTDOWN_SECONDS || elapsed < 0L) {
            return null
        }
        val hasPendingRemaining = json.has("pending_reset_remaining_seconds")
        val hasPendingElapsed = json.has("pending_reset_elapsed_ms")
        if (hasPendingRemaining != hasPendingElapsed) return null
        val pendingRemaining = if (hasPendingRemaining) {
            json.optLong("pending_reset_remaining_seconds", -1L)
        } else null
        val pendingElapsed = if (hasPendingElapsed) json.optLong("pending_reset_elapsed_ms", -1L) else null
        if (pendingRemaining != null && pendingRemaining !in 0L..MAX_COUNTDOWN_SECONDS) return null
        if (pendingElapsed != null && pendingElapsed < 0L) return null
        Snapshot(scopeId, remaining, elapsed, pendingRemaining, pendingElapsed)
        }.getOrNull()
    }

    companion object {
        private const val MAX_COUNTDOWN_SECONDS = 23L * 60L * 60L + 59L * 60L + 59L
        private val resetPattern = Regex(
            """Время\s+Сброса\s*:\s*(\d{1,2}):([0-5]\d):([0-5]\d)""",
            RegexOption.IGNORE_CASE
        )

        fun parseResetCountdownSeconds(ocrText: String): Long? {
            val match = resetPattern.find(ocrText) ?: return null
            val hours = match.groupValues[1].toLongOrNull() ?: return null
            val minutes = match.groupValues[2].toLongOrNull() ?: return null
            val seconds = match.groupValues[3].toLongOrNull() ?: return null
            if (hours !in 0L..23L || minutes !in 0L..59L || seconds !in 0L..59L) return null
            return hours * 3600L + minutes * 60L + seconds
        }

        private fun isValidScopeId(value: String): Boolean =
            value.length in 1..160 && value.all { it.isLetterOrDigit() || it in "._:-" }
    }
}

/** App-private, synchronous persistence for the observed board-generation anchor. */
internal class AndroidDailyQuestBoardScopeBackend(context: Context) :
    DailyQuestBoardScopeTracker.Backend {
    private val preferences = context.applicationContext.getSharedPreferences(
        "pns_daily_quest_scope",
        Context.MODE_PRIVATE
    )

    override fun read(): String? = preferences.getString(KEY_SCOPE, null)

    override fun write(value: String): Boolean =
        preferences.edit().putString(KEY_SCOPE, value).commit()

    private companion object {
        const val KEY_SCOPE = "board_scope_v1"
    }
}
