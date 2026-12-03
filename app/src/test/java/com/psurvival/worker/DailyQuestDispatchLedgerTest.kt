package com.psurvival.worker

import org.junit.Assert.*
import org.junit.Test

class DailyQuestDispatchLedgerTest {
    @Test fun dispatchIsSingleUseForTheSameQuestProgress() {
        val ledger = DailyQuestDispatchLedger()
        val receipt = ledger.prepare("daily-board-2026-12-03", "quest-1", "upgrade_building", 0, 1)!!
        assertNull(ledger.prepare("daily-board-2026-12-03", "quest-1", "upgrade_building", 0, 1))
        assertTrue(ledger.retryAllowed("daily-board-2026-12-03", "quest-1", "upgrade_building", 1))
        assertNotNull(ledger.markDispatched(receipt.id))
        assertFalse(ledger.retryAllowed("daily-board-2026-12-03", "quest-1", "upgrade_building", 0))
        assertNull(ledger.markDispatched(receipt.id))
    }

    @Test fun uncertainDispatchCannotBeReplayed() {
        val ledger = DailyQuestDispatchLedger()
        val receipt = ledger.prepare("daily-board-2026-12-03", "quest-2", "train_troops", 0, 250)!!
        ledger.markDispatched(receipt.id)
        val uncertain = ledger.markVerified(receipt.id, 0)
        assertEquals(DailyQuestDispatchLedger.State.UNCERTAIN, uncertain?.state)
        assertFalse(ledger.retryAllowed("daily-board-2026-12-03", "quest-2", "train_troops", 0))
    }

    @Test fun verifiedProgressAllowsANewPlanFromTheNewProgress() {
        val ledger = DailyQuestDispatchLedger()
        val receipt = ledger.prepare("daily-board-2026-12-03", "quest-3", "gather_resources", 0, 30000)!!
        ledger.markDispatched(receipt.id)
        val verified = ledger.markVerified(receipt.id, 12000)
        assertEquals(DailyQuestDispatchLedger.State.VERIFIED, verified?.state)
        assertFalse(ledger.retryAllowed("daily-board-2026-12-03", "quest-3", "gather_resources", 0))
        assertTrue(ledger.retryAllowed("daily-board-2026-12-03", "quest-3", "gather_resources", 12000))
        assertNotNull(ledger.prepare("daily-board-2026-12-03", "quest-3", "gather_resources", 12000, 30000))
    }

    @Test fun receiptLedgerSurvivesSerializationAndRestore() {
        val first = DailyQuestDispatchLedger()
        val receipt = first.prepare("daily-board-2026-12-03", "quest-4", "research_technology", 0, 1)!!
        first.markDispatched(receipt.id)
        val restored = DailyQuestDispatchLedger.restoreStrict(first.toJson())!!
        assertFalse(restored.retryAllowed("daily-board-2026-12-03", "quest-4", "research_technology", 0))
        assertEquals(DailyQuestDispatchLedger.State.DISPATCHED, restored.all().single().state)
    }

    @Test fun invalidOrBlockedPlansCannotBeDispatched() {
        val ledger = DailyQuestDispatchLedger()
        assertNull(ledger.prepare("", "quest-5", "upgrade_building", 0, 1))
        assertNull(ledger.prepare("daily-board-2026-12-03", "quest-5", "upgrade_building", 1, 1))
        val receipt = ledger.prepare("daily-board-2026-12-03", "quest-5", "upgrade_building", 0, 1)!!
        assertNotNull(ledger.markBlocked(receipt.id))
        assertNull(ledger.markDispatched(receipt.id))
    }
    @Test fun sameQuestCanBePreparedInANewDailyBoardScope() {
        val ledger = DailyQuestDispatchLedger()
        val first = ledger.prepare("board-day-1", "quest-9", "upgrade_building", 0, 1)!!
        ledger.markDispatched(first.id)
        assertFalse(ledger.retryAllowed("board-day-1", "quest-9", "upgrade_building", 0))
        assertTrue(ledger.retryAllowed("board-day-2", "quest-9", "upgrade_building", 0))
        assertNotNull(ledger.prepare("board-day-2", "quest-9", "upgrade_building", 0, 1))
    }

    @Test fun negativeObservedProgressBecomesUncertainWithoutCorruptingSnapshot() {
        val ledger = DailyQuestDispatchLedger()
        val receipt = ledger.prepare("board-day-3", "quest-10", "train_troops", 0, 250)!!
        ledger.markDispatched(receipt.id)
        val uncertain = ledger.markVerified(receipt.id, -1)
        assertEquals(DailyQuestDispatchLedger.State.UNCERTAIN, uncertain?.state)
        assertNull(uncertain?.after)
        assertNotNull(DailyQuestDispatchLedger.restoreStrict(ledger.toJson()))
    }

    @Test fun receiptIdentityRejectsAmbiguousTokens() {
        val ledger = DailyQuestDispatchLedger()
        assertNull(ledger.prepare("board|day", "quest-11", "upgrade_building", 0, 1))
        assertNull(ledger.prepare("board-day-4", "quest|11", "upgrade_building", 0, 1))
        assertNull(ledger.prepare("board-day-4", "quest-11", "upgrade|building", 0, 1))
        assertFalse(ledger.retryAllowed("board|day", "quest-11", "upgrade_building", 0))
    }

}
