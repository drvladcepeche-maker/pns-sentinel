package com.psurvival.worker

import java.util.Locale

/**
 * Bounded, read-only startup normalization policy.
 * Unknown OCR is treated as transient during startup, never as permission to tap.
 */
internal object GameStartupWaitPolicy {
    enum class Decision {
        READY,
        RETURN_TO_CITY,
        WAIT,
        BLOCKED,
        TIMEOUT
    }

    const val DEFAULT_TIMEOUT_MS = 45_000L

    fun decide(
        category: String,
        elapsedMs: Long,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): Decision {
        if (elapsedMs < 0L || timeoutMs !in 1L..120_000L) return Decision.BLOCKED
        val normalized = category.trim().lowercase(Locale.ROOT)
        return when (normalized) {
            "city" -> Decision.READY
            "quests" -> if (elapsedMs < timeoutMs) Decision.RETURN_TO_CITY else Decision.TIMEOUT
            "unknown", "loading" -> if (elapsedMs < timeoutMs) Decision.WAIT else Decision.TIMEOUT
            else -> Decision.BLOCKED
        }
    }
}
