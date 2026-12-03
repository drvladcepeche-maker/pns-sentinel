package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Test

class GameStartupWaitPolicyTest {
    @Test fun acceptsCityImmediately() {
        assertEquals(GameStartupWaitPolicy.Decision.READY, GameStartupWaitPolicy.decide("city", 0L))
    }

    @Test fun waitsOnUnknownOrLoadingStartupScreensWithoutTapping() {
        assertEquals(GameStartupWaitPolicy.Decision.WAIT, GameStartupWaitPolicy.decide("unknown", 1_000L))
        assertEquals(GameStartupWaitPolicy.Decision.WAIT, GameStartupWaitPolicy.decide("loading", 1_000L))
    }

    @Test fun returnsToCityOnlyFromTheKnownQuestScreen() {
        assertEquals(GameStartupWaitPolicy.Decision.RETURN_TO_CITY, GameStartupWaitPolicy.decide("quests", 1_000L))
    }

    @Test fun stopsWaitingWhenTheStartupDeadlineExpires() {
        assertEquals(
            GameStartupWaitPolicy.Decision.TIMEOUT,
            GameStartupWaitPolicy.decide("unknown", GameStartupWaitPolicy.DEFAULT_TIMEOUT_MS)
        )
        assertEquals(
            GameStartupWaitPolicy.Decision.TIMEOUT,
            GameStartupWaitPolicy.decide("quests", GameStartupWaitPolicy.DEFAULT_TIMEOUT_MS)
        )
    }

    @Test fun blocksUnexpectedKnownScreensAndInvalidTiming() {
        assertEquals(GameStartupWaitPolicy.Decision.BLOCKED, GameStartupWaitPolicy.decide("building", 1_000L))
        assertEquals(GameStartupWaitPolicy.Decision.BLOCKED, GameStartupWaitPolicy.decide("city", -1L))
        assertEquals(GameStartupWaitPolicy.Decision.BLOCKED, GameStartupWaitPolicy.decide("unknown", 0L, 0L))
    }
}
