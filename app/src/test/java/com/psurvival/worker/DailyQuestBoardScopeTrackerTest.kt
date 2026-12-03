package com.psurvival.worker

import org.junit.Assert.*
import org.junit.Test

class DailyQuestBoardScopeTrackerTest {
    private class MemoryBackend(var value: String? = null) : DailyQuestBoardScopeTracker.Backend {
        var failWrites = false
        override fun read(): String? = value
        override fun write(value: String): Boolean {
            if (failWrites) return false
            this.value = value
            return true
        }
    }

    private class FakeClock(var now: Long = 100_000L) : DailyQuestBoardScopeTracker.Clock {
        override fun elapsedRealtime(): Long = now
        fun advance(seconds: Long) { now += seconds * 1_000L }
    }

    private fun board(timer: String) = "Пункты за Суточные Квесты: 0 Время Сброса: $timer"

    @Test fun parsesOnlyTheExplicitDailyResetCountdown() {
        assertEquals(76_486L, DailyQuestBoardScopeTracker.parseResetCountdownSeconds(board("21:14:46")))
        assertNull(DailyQuestBoardScopeTracker.parseResetCountdownSeconds("Суточные Квесты: 21:14:46"))
        assertNull(DailyQuestBoardScopeTracker.parseResetCountdownSeconds(board("24:00:00")))
        assertNull(DailyQuestBoardScopeTracker.parseResetCountdownSeconds(board("21:75:46")))
    }

    @Test fun scopeSurvivesTrackerRecreationWithinTheSameBoard() {
        val disk = MemoryBackend()
        val clock = FakeClock()
        val first = DailyQuestBoardScopeTracker(disk, clock)
        val initial = first.observe(board("21:14:46"))
        assertNotNull(initial.scopeId)
        assertEquals("board_scope_initialized", initial.status)

        clock.advance(33)
        val recreated = DailyQuestBoardScopeTracker(disk, clock)
        val next = recreated.observe(board("21:14:13"))
        assertEquals(initial.scopeId, next.scopeId)
        assertEquals("same_board", next.status)
    }

    @Test fun resetJumpNeedsASecondConsistentCountdownBeforeNewScope() {
        val disk = MemoryBackend()
        val clock = FakeClock()
        val tracker = DailyQuestBoardScopeTracker(disk, clock)
        val oldScope = tracker.observe(board("00:00:02")).scopeId
        assertNotNull(oldScope)

        clock.advance(1)
        val candidate = tracker.observe(board("23:59:58"))
        assertNull(candidate.scopeId)
        assertEquals("reset_candidate_pending", candidate.status)

        clock.advance(5)
        val confirmed = tracker.observe(board("23:59:53"))
        assertNotNull(confirmed.scopeId)
        assertNotEquals(oldScope, confirmed.scopeId)
        assertEquals("new_board_scope_confirmed", confirmed.status)
    }

    @Test fun inconsistentResetCandidateDoesNotRotateScope() {
        val disk = MemoryBackend()
        val clock = FakeClock()
        val tracker = DailyQuestBoardScopeTracker(disk, clock)
        val oldScope = tracker.observe(board("01:00:00")).scopeId!!
        clock.advance(10)
        assertNull(tracker.observe(board("23:59:50")).scopeId)
        clock.advance(10)
        val rejected = tracker.observe(board("00:59:40"))
        assertEquals(oldScope, rejected.scopeId)
        assertEquals("reset_candidate_rejected_same_board", rejected.status)
    }

    @Test fun rebootWithLowerCountdownConservativelyKeepsExistingScope() {
        val disk = MemoryBackend()
        val clock = FakeClock()
        val tracker = DailyQuestBoardScopeTracker(disk, clock)
        val oldScope = tracker.observe(board("10:00:00")).scopeId!!
        clock.now = 1_000L // elapsedRealtime reset after device reboot
        val afterReboot = tracker.observe(board("09:00:00"))
        assertEquals(oldScope, afterReboot.scopeId)
        assertEquals("same_board_reanchored_after_reboot", afterReboot.status)
    }

    @Test fun resetAfterRebootStillRequiresTwoConsistentSamples() {
        val disk = MemoryBackend()
        val clock = FakeClock()
        val tracker = DailyQuestBoardScopeTracker(disk, clock)
        val oldScope = tracker.observe(board("10:00:00")).scopeId!!
        clock.now = 1_000L
        val candidate = tracker.observe(board("23:59:58"))
        assertNull(candidate.scopeId)
        clock.advance(5)
        val confirmed = tracker.observe(board("23:59:53"))
        assertNotNull(confirmed.scopeId)
        assertNotEquals(oldScope, confirmed.scopeId)
        assertEquals("new_board_scope_confirmed_after_reboot", confirmed.status)
    }

    @Test fun corruptStorageFailsClosedWithoutOverwritingIt() {
        val disk = MemoryBackend("{broken")
        val tracker = DailyQuestBoardScopeTracker(disk, FakeClock())
        val result = tracker.observe(board("21:14:46"))
        assertNull(result.scopeId)
        assertEquals("scope_storage_corrupt", result.status)
        assertEquals("{broken", disk.value)
    }

    @Test fun storageWriteFailureNeverReturnsAUsableScope() {
        val disk = MemoryBackend().apply { failWrites = true }
        val tracker = DailyQuestBoardScopeTracker(disk, FakeClock())
        val result = tracker.observe(board("21:14:46"))
        assertNull(result.scopeId)
        assertEquals("scope_storage_write_failed", result.status)
        assertNull(disk.value)
    }

    @Test fun invalidCountdownAndUnexplainedTimerMovementFailClosed() {
        val disk = MemoryBackend()
        val clock = FakeClock()
        val tracker = DailyQuestBoardScopeTracker(disk, clock)
        val scope = tracker.observe(board("21:14:46")).scopeId
        assertNotNull(scope)
        clock.advance(10)
        val invalid = tracker.observe(board("25:00:00"))
        assertNull(invalid.scopeId)
        assertEquals("reset_countdown_not_verified", invalid.status)
        val inconsistent = tracker.observe(board("21:13:00"))
        assertNull(inconsistent.scopeId)
        assertEquals("reset_countdown_progress_inconsistent", inconsistent.status)
    }
}
