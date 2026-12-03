package com.psurvival.worker

import org.junit.Assert.*
import org.junit.Test

class DailyQuestDispatchLedgerStoreTest {
    private class MemoryBackend(var value: String? = null) : DailyQuestDispatchLedgerStore.Backend {
        var failWrites = false
        override fun read(): String? = value
        override fun write(value: String): Boolean {
            if (failWrites) return false
            this.value = value
            return true
        }
    }

    @Test fun preparedAndDispatchedReceiptsSurviveStoreRecreation() {
        val disk = MemoryBackend()
        val first = DailyQuestDispatchLedgerStore(disk)
        val receipt = first.prepare("daily-board-2026-12-03", "quest-1", "upgrade_building", 0, 1)!!
        assertNotNull(first.markDispatched(receipt.id))

        val afterRestart = DailyQuestDispatchLedgerStore(disk)
        assertFalse(afterRestart.retryAllowed("daily-board-2026-12-03", "quest-1", "upgrade_building", 0))
        assertEquals(
            DailyQuestDispatchLedger.State.DISPATCHED,
            afterRestart.snapshot()!!.single().state
        )
    }

    @Test fun failedDurablePrepareDoesNotReturnAReceipt() {
        val disk = MemoryBackend().apply { failWrites = true }
        val store = DailyQuestDispatchLedgerStore(disk)
        assertNull(store.prepare("daily-board-2026-12-03", "quest-2", "train_troops", 0, 250))
        // No receipt was durably created, so the caller receives no dispatch token.
        // A later attempt may prepare again after storage recovers.
        assertTrue(store.retryAllowed("daily-board-2026-12-03", "quest-2", "train_troops", 0))
        assertTrue(store.snapshot()!!.isEmpty())
    }

    @Test fun failedDispatchCommitDoesNotAuthorizeTheCallerToTap() {
        val disk = MemoryBackend()
        val store = DailyQuestDispatchLedgerStore(disk)
        val receipt = store.prepare("daily-board-2026-12-03", "quest-3", "research_technology", 0, 1)!!
        disk.failWrites = true
        assertNull(store.markDispatched(receipt.id))
        assertEquals(
            DailyQuestDispatchLedger.State.PREPARED,
            DailyQuestDispatchLedger.restoreStrict(disk.value)!!.all().single().state
        )
    }

    @Test fun corruptSnapshotFailsClosedAndIsNeverOverwritten() {
        val disk = MemoryBackend("[{broken")
        val store = DailyQuestDispatchLedgerStore(disk)
        assertFalse(store.isHealthy())
        assertFalse(store.retryAllowed("daily-board-2026-12-03", "quest-4", "gather_resources", 0))
        assertNull(store.prepare("daily-board-2026-12-03", "quest-4", "gather_resources", 0, 30000))
        assertEquals("[{broken", disk.value)
    }

    @Test fun malformedReceiptInvalidatesTheWholeSnapshot() {
        val good = DailyQuestDispatchLedger()
        val receipt = good.prepare("daily-board-2026-12-03", "quest-5", "alliance_help", 0, 10)!!
        good.markDispatched(receipt.id)
        val valid = good.toJson()
        val corrupted = valid.replace(receipt.id, "not-a-valid-receipt-id")
        val disk = MemoryBackend(corrupted)
        val store = DailyQuestDispatchLedgerStore(disk)
        assertFalse(store.isHealthy())
        assertFalse(store.retryAllowed("daily-board-2026-12-03", "quest-5", "alliance_help", 0))
    }

    @Test fun receiptLimitStopsNewActionsWithoutDeletingOldReceipts() {
        val disk = MemoryBackend()
        val store = DailyQuestDispatchLedgerStore(disk, maxReceipts = 1)
        assertNotNull(store.prepare("daily-board-2026-12-03", "quest-6", "upgrade_building", 0, 1))
        val before = disk.value
        assertNull(store.prepare("daily-board-2026-12-03", "quest-7", "train_troops", 0, 250))
        assertEquals(before, disk.value)
    }

    @Test fun verifiedProgressAllowsOnlyANewProgressSnapshot() {
        val disk = MemoryBackend()
        val store = DailyQuestDispatchLedgerStore(disk)
        val receipt = store.prepare("daily-board-2026-12-03", "quest-8", "gather_resources", 0, 30000)!!
        assertNotNull(store.markDispatched(receipt.id))
        assertNotNull(store.markVerified(receipt.id, 12000))
        val restored = DailyQuestDispatchLedgerStore(disk)
        assertFalse(restored.retryAllowed("daily-board-2026-12-03", "quest-8", "gather_resources", 0))
        assertTrue(restored.retryAllowed("daily-board-2026-12-03", "quest-8", "gather_resources", 12000))
    }
}
