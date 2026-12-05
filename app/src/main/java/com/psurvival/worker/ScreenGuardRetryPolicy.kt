package com.psurvival.worker

/** Bounded retry policy for transient OCR uncertainty; never retries a known mismatch. */
internal object ScreenGuardRetryPolicy {
    const val MAX_UNKNOWN_ATTEMPTS = 3
    const val RETRY_DELAY_MS = 650L

    fun shouldRetry(actualCategory: String, attemptIndex: Int): Boolean =
        actualCategory == "unknown" && attemptIndex < MAX_UNKNOWN_ATTEMPTS - 1

    fun canReturnToCityFrom(actualCategory: String): Boolean = actualCategory in setOf(
        "building", "quests", "map", "heroes", "alliance", "mail", "events",
    )
}
