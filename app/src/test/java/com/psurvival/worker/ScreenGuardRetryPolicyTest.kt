package com.psurvival.worker

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenGuardRetryPolicyTest {
    @Test fun retriesUnknownOnlyWithinBoundedAttempts() {
        assertTrue(ScreenGuardRetryPolicy.shouldRetry("unknown", 0))
        assertTrue(ScreenGuardRetryPolicy.shouldRetry("unknown", 1))
        assertFalse(ScreenGuardRetryPolicy.shouldRetry("unknown", 2))
        assertFalse(ScreenGuardRetryPolicy.shouldRetry("unknown", 3))
    }

    @Test fun neverRetriesRecognizedUnexpectedScreens() {
        assertFalse(ScreenGuardRetryPolicy.shouldRetry("heroes", 0))
        assertFalse(ScreenGuardRetryPolicy.shouldRetry("quests", 1))
        assertFalse(ScreenGuardRetryPolicy.shouldRetry("city", 0))
    }

    @Test fun onlyReturnsFromKnownNonBattleScreens() {
        assertTrue(ScreenGuardRetryPolicy.canReturnToCityFrom("heroes"))
        assertTrue(ScreenGuardRetryPolicy.canReturnToCityFrom("quests"))
        assertTrue(ScreenGuardRetryPolicy.canReturnToCityFrom("building"))
        assertFalse(ScreenGuardRetryPolicy.canReturnToCityFrom("battle"))
        assertFalse(ScreenGuardRetryPolicy.canReturnToCityFrom("unknown"))
        assertFalse(ScreenGuardRetryPolicy.canReturnToCityFrom("city"))
    }
}
