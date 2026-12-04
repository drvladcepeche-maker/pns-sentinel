package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveGameStateEngineTest {
    private val engine = LiveGameStateEngine("com.global.ztmslg")
    private val observation = LiveGameStateEngine.Observation(
        packageName = "com.global.ztmslg",
        observedAtMs = 10_000L,
        screenCategory = "quests",
        ocrText = "Суточный квест Пункты за суточные квесты Награда +5 Пкт",
        fingerprint = "screen-a"
    )
    private val candidate = LiveGameStateEngine.Candidate(
        type = LiveGameStateEngine.ActionType.CLAIM_VERIFIED_FREE_DAILY_POINTS,
        selector = "Получить",
        progressText = "10/10",
        rewardText = "Награда +5 Пкт",
        confidence = 92.0,
        normalizedX = 8_400,
        normalizedY = 4_200,
        uniqueTarget = true
    )

    private fun evaluate(
        observation: LiveGameStateEngine.Observation = this.observation,
        candidate: LiveGameStateEngine.Candidate? = this.candidate,
        now: Long = 10_500L,
        started: Long = 9_000L,
        verified: Int = 0,
        attempted: Set<String> = emptySet()
    ) = engine.evaluate(observation, candidate, now, started, verified, attempted)

    @Test fun allowsOnlyFreshVerifiedFreeDailyPointClaim() {
        assertTrue(evaluate() is LiveGameStateEngine.Decision.Execute)
    }

    @Test fun blocksWrongGamePackage() {
        val wrong = observation.copy(packageName = "another.game")
        val result = evaluate(observation = wrong)
        assertEquals("selected_game_package_mismatch", (result as LiveGameStateEngine.Decision.Stop).reason)
    }

    @Test fun requiresFreshObservation() {
        val stale = observation.copy(observedAtMs = 1L)
        val result = evaluate(observation = stale)
        assertEquals("observation_stale_or_from_future", (result as LiveGameStateEngine.Decision.ObserveAgain).reason)
    }

    @Test fun refusesUnverifiedReward() {
        val incomplete = candidate.copy(progressText = "2/10")
        val result = evaluate(candidate = incomplete)
        assertEquals("free_daily_point_reward_not_verified", (result as LiveGameStateEngine.Decision.Stop).reason)
    }

    @Test fun blocksMonetizationContext() {
        val paid = observation.copy(ocrText = "Суточный квест Набор 449 рублей Получить")
        val result = evaluate(observation = paid)
        assertEquals("purchase_or_monetization_context", (result as LiveGameStateEngine.Decision.Stop).reason)
    }

    @Test fun refusesAmbiguousTargets() {
        val ambiguous = candidate.copy(uniqueTarget = false)
        val result = evaluate(candidate = ambiguous)
        assertEquals("action_target_not_unique", (result as LiveGameStateEngine.Decision.ObserveAgain).reason)
    }

    @Test fun refusesLowConfidenceAndOutOfBoundsTargets() {
        val low = candidate.copy(confidence = 40.0)
        assertEquals("action_confidence_below_threshold",
            (evaluate(candidate = low) as LiveGameStateEngine.Decision.ObserveAgain).reason)
        val outside = candidate.copy(normalizedX = 10_001)
        assertEquals("action_target_out_of_bounds",
            (evaluate(candidate = outside) as LiveGameStateEngine.Decision.Stop).reason)
    }

    @Test fun enforcesActionAndTimeLimits() {
        assertEquals("verified_action_limit_reached",
            (evaluate(verified = 5) as LiveGameStateEngine.Decision.Stop).reason)
        assertEquals("live_run_time_limit_reached",
            (evaluate(observation = observation.copy(observedAtMs = 99_900L), now = 100_000L, started = 9_000L) as LiveGameStateEngine.Decision.Stop).reason)
    }

    @Test fun blocksRepeatedObservationFingerprint() {
        val result = evaluate(attempted = setOf("screen-a"))
        assertEquals("duplicate_observation_action_blocked", (result as LiveGameStateEngine.Decision.Stop).reason)
    }

    @Test fun tapAloneIsNotAConfirmedClaim() {
        val unchanged = observation.copy(observedAtMs = 10_400L)
        assertFalse(engine.verifyTransition(observation, unchanged, candidate, 10_500L))
    }

    @Test fun confirmsOnlyFreshChangedQuestStateWhereRewardRowDisappears() {
        val after = observation.copy(
            observedAtMs = 10_400L,
            ocrText = "Суточный квест Пункты за суточные квесты",
            fingerprint = "screen-b"
        )
        assertTrue(engine.verifyTransition(observation, after, candidate, 10_500L))
    }

    @Test fun refusesPostActionMonetizationOrNonDailyScreen() {
        val after = observation.copy(
            observedAtMs = 10_400L,
            ocrText = "Суточный квест Пункты за суточные квесты Набор 449 рублей",
            fingerprint = "screen-b"
        )
        assertFalse(engine.verifyTransition(observation, after, candidate, 10_500L))
    }

    @Test fun refusesTransitionThatLeavesTheSameRewardVisible() {
        val after = observation.copy(observedAtMs = 10_400L, fingerprint = "screen-b")
        assertFalse(engine.verifyTransition(observation, after, candidate, 10_500L))
    }
}
