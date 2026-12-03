package com.psurvival.worker

/**
 * Synchronous durable wrapper for the one-action dispatch ledger.
 *
 * The backend must provide an atomic, synchronous write (for Android use
 * SharedPreferences.Editor.commit(), never apply()). Every state transition is
 * reloaded and persisted before it is reported to the caller.
 *
 * Corrupt or oversized snapshots fail closed. They are never replaced with an
 * empty ledger, because that could make an uncertain action replayable.
 */
internal class DailyQuestDispatchLedgerStore(
    private val backend: Backend,
    private val maxReceipts: Int = 256
) {
    interface Backend {
        fun read(): String?
        fun write(value: String): Boolean
    }

    init {
        require(maxReceipts in 1..4096)
    }

    @Synchronized
    fun prepare(
        scopeId: String,
        questId: String,
        operation: String,
        before: Long,
        required: Long
    ): DailyQuestDispatchLedger.Receipt? {
        val ledger = load() ?: return null
        if (ledger.all().size >= maxReceipts) return null
        val receipt = ledger.prepare(scopeId, questId, operation, before, required) ?: return null
        return receipt.takeIf { persist(ledger) }
    }

    @Synchronized
    fun markDispatched(receiptId: String): DailyQuestDispatchLedger.Receipt? =
        transition { it.markDispatched(receiptId) }

    @Synchronized
    fun markVerified(
        receiptId: String,
        observedProgress: Long
    ): DailyQuestDispatchLedger.Receipt? =
        transition { it.markVerified(receiptId, observedProgress) }

    @Synchronized
    fun markUncertain(receiptId: String): DailyQuestDispatchLedger.Receipt? =
        transition { it.markUncertain(receiptId) }

    @Synchronized
    fun markBlocked(receiptId: String): DailyQuestDispatchLedger.Receipt? =
        transition { it.markBlocked(receiptId) }

    @Synchronized
    fun retryAllowed(scopeId: String, questId: String, operation: String, before: Long): Boolean {
        if (scopeId.isBlank()) return false
        val ledger = load() ?: return false
        return ledger.retryAllowed(scopeId, questId, operation, before)
    }

    @Synchronized
    fun snapshot(): List<DailyQuestDispatchLedger.Receipt>? = load()?.all()

    @Synchronized
    fun isHealthy(): Boolean = load() != null

    private fun transition(
        change: (DailyQuestDispatchLedger) -> DailyQuestDispatchLedger.Receipt?
    ): DailyQuestDispatchLedger.Receipt? {
        val ledger = load() ?: return null
        val updated = change(ledger) ?: return null
        return updated.takeIf { persist(ledger) }
    }

    private fun load(): DailyQuestDispatchLedger? = runCatching {
        DailyQuestDispatchLedger.restoreStrict(backend.read(), maxReceipts)
    }.getOrNull()

    private fun persist(ledger: DailyQuestDispatchLedger): Boolean {
        val encoded = ledger.toJson()
        if (encoded.length > 256 * 1024) return false
        return runCatching { backend.write(encoded) }.getOrDefault(false)
    }
}
