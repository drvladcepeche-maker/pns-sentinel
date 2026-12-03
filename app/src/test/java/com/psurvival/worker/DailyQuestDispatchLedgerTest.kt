package com.psurvival.worker

import org.junit.Assert.*
import org.junit.Test

class DailyQuestDispatchLedgerTest {
    @Test fun dispatchIsSingleUseForTheSameQuestProgress() {
        val ledger = DailyQuestDispatchLedger()
        val receipt = ledger.prepare("quest-1", "upgrade_building", 0, 1)!!
        assertNull(ledger.prepare("quest-1", "upgrade_building", 0, 1))
        assertTrue(ledger.retryAllowed("quest-1", "upgrade_building", 1))
        assertNotNull(ledger.markDispatched(receipt.id))
        assertFalse(ledger.retryAllowed("quest-1", "upgrade_building", 0))
        assertNull(ledger.markDispatched(receipt.id))
    }

    @Test fun uncertainDispatchCannotBeReplayed() {
        val ledger = DailyQuestDispatchLedger()
        val receipt = ledger.prepare("quest-2", "train_troops", 0, 250)!!
        ledger.markDispatched(receipt.id)
        val uncertain = ledger.markVerified(receipt.id, 0)
        assertEquals(DailyQuestDispatchLedger.State.UNCERTAIN, uncertain?.state)
        assertFalse(ledger.retryAllowed("quest-2", "train_troops", 0))
    }

    @Test fun verifiedProgressAllowsANewPlanFromTheNewProgress() {
        val ledger = DailyQuestDispatchLedger()
        val receipt = ledger.prepare("quest-3", "gather_resources", 0, 30000)!!
        ledger.markDispatched(receipt.id)
        val verified = ledger.markVerified(receipt.id, 12000)
        assertEquals(DailyQuestDispatchLedger.State.VERIFIED, verified?.state)
        assertFalse(ledger.retryAllowed("quest-3", "gather_resources", 0))
        assertTrue(ledger.retryAllowed("quest-3", "gather_resources", 12000))
        assertNotNull(ledger.prepare("quest-3", "gather_resources", 12000, 30000))
    }

    @Test fun receiptLedgerSurvivesSerializationAndRestore() {
        val first = DailyQuestDispatchLedger()
        val receipt = first.prepare("quest-4", "research_technology", 0, 1)!!
        first.markDispatched(receipt.id)
        val restored = DailyQuestDispatchLedger.fromJson(first.toJson())
        assertFalse(restored.retryAllowed("quest-4", "research_technology", 0))
        assertEquals(DailyQuestDispatchLedger.State.DISPATCHED, restored.all().single().state)
    }

    @Test fun invalidOrBlockedPlansCannotBeDispatched() {
        val ledger = DailyQuestDispatchLedger()
        assertNull(ledger.prepare("", "upgrade_building", 0, 1))
        assertNull(ledger.prepare("quest-5", "upgrade_building", 1, 1))
        val receipt = ledger.prepare("quest-5", "upgrade_building", 0, 1)!!
        assertNotNull(ledger.markBlocked(receipt.id))
        assertNull(ledger.markDispatched(receipt.id))
    }
}
