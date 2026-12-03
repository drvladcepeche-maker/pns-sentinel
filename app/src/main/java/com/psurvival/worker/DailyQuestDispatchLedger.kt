package com.psurvival.worker

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Idempotency ledger for one-action-at-a-time gameplay dispatch.
 *
 * Once an action is marked DISPATCHED, an unchanged progress value never permits
 * a replay. The caller must re-observe and ask Orchestrator for a new plan.
 */
internal class DailyQuestDispatchLedger private constructor(
    private val receipts: LinkedHashMap<String, Receipt>
) {
    enum class State { PREPARED, DISPATCHED, VERIFIED, UNCERTAIN, BLOCKED }

    data class Receipt(
        val id: String,
        val scopeId: String,
        val questId: String,
        val operation: String,
        val before: Long,
        val required: Long,
        val state: State,
        val after: Long? = null
    )

    constructor() : this(linkedMapOf())

    @Synchronized
    fun prepare(scopeId: String, questId: String, operation: String, before: Long, required: Long): Receipt? {
        if (scopeId.isBlank() || scopeId.length > 160 || questId.isBlank() || operation.isBlank() || before < 0L || required <= 0L || before >= required) {
            return null
        }
        val id = digest("$scopeId|$questId|$operation|$before")
        if (receipts.containsKey(id)) return null
        val receipt = Receipt(id, scopeId, questId, operation, before, required, State.PREPARED)
        receipts[id] = receipt
        return receipt
    }

    @Synchronized
    fun markDispatched(receiptId: String): Receipt? =
        update(receiptId) { receipt ->
            if (receipt.state != State.PREPARED) null
            else receipt.copy(state = State.DISPATCHED)
        }

    @Synchronized
    fun markVerified(receiptId: String, observedProgress: Long): Receipt? =
        update(receiptId) { receipt ->
            if (receipt.state != State.DISPATCHED || observedProgress <= receipt.before) {
                receipt.copy(state = State.UNCERTAIN, after = observedProgress)
            } else {
                receipt.copy(state = State.VERIFIED, after = observedProgress)
            }
        }

    @Synchronized
    fun markUncertain(receiptId: String): Receipt? =
        update(receiptId) { receipt ->
            if (receipt.state != State.DISPATCHED) null
            else receipt.copy(state = State.UNCERTAIN)
        }

    @Synchronized
    fun markBlocked(receiptId: String): Receipt? =
        update(receiptId) { receipt ->
            if (receipt.state != State.PREPARED) null
            else receipt.copy(state = State.BLOCKED)
        }

    @Synchronized
    fun retryAllowed(scopeId: String, questId: String, operation: String, before: Long): Boolean =
        scopeId.isNotBlank() && digest("$scopeId|$questId|$operation|$before") !in receipts

    @Synchronized
    fun all(): List<Receipt> = receipts.values.toList()

    @Synchronized
    fun toJson(): String {
        val array = JSONArray()
        receipts.values.forEach { receipt ->
            val item = JSONObject()
                .put("id", receipt.id)
                .put("scope_id", receipt.scopeId)
                .put("quest_id", receipt.questId)
                .put("operation", receipt.operation)
                .put("before", receipt.before)
                .put("required", receipt.required)
                .put("state", receipt.state.name)
            if (receipt.after != null) item.put("after", receipt.after)
            array.put(item)
        }
        return array.toString()
    }

    private inline fun update(id: String, transform: (Receipt) -> Receipt?): Receipt? {
        val current = receipts[id] ?: return null
        val next = transform(current) ?: return null
        receipts[id] = next
        return next
    }

    companion object {

        /**
         * Strict restore for durable stores. Any malformed or duplicate receipt
         * invalidates the whole snapshot; silently dropping one could permit replay.
         */
        fun restoreStrict(raw: String?, maxReceipts: Int = 256): DailyQuestDispatchLedger? {
            if (maxReceipts < 1) return null
            if (raw.isNullOrBlank()) return DailyQuestDispatchLedger()
            val array = runCatching { JSONArray(raw) }.getOrNull() ?: return null
            if (array.length() > maxReceipts) return null
            val restored = linkedMapOf<String, Receipt>()
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: return null
                val scopeId = item.optString("scope_id").takeIf { it.isNotBlank() && it.length <= 160 } ?: return null
                val questId = item.optString("quest_id").takeIf { it.isNotBlank() } ?: return null
                val operation = item.optString("operation").takeIf { it.isNotBlank() } ?: return null
                val before = item.optLong("before", -1L)
                val required = item.optLong("required", -1L)
                val state = runCatching { State.valueOf(item.optString("state")) }.getOrNull() ?: return null
                val id = item.optString("id")
                if (before < 0L || required <= 0L ||
                    id != digest("$scopeId|$questId|$operation|$before") || restored.containsKey(id)
                ) return null
                val after = if (item.has("after")) item.optLong("after", -1L) else null
                if (after != null && after < 0L) return null
                if (state == State.VERIFIED && (after == null || after <= before)) return null
                if (state == State.UNCERTAIN && after != null && after < 0L) return null
                restored[id] = Receipt(id, scopeId, questId, operation, before, required, state, after)
            }
            return DailyQuestDispatchLedger(restored)
        }

        fun fromJson(raw: String?): DailyQuestDispatchLedger {
            val restored = linkedMapOf<String, Receipt>()
            val array = runCatching { JSONArray(raw ?: "[]") }.getOrNull()
                ?: return DailyQuestDispatchLedger(restored)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val scopeId = item.optString("scope_id").takeIf { it.isNotBlank() && it.length <= 160 } ?: continue
                val questId = item.optString("quest_id").takeIf { it.isNotBlank() } ?: continue
                val operation = item.optString("operation").takeIf { it.isNotBlank() } ?: continue
                val before = item.optLong("before", -1L)
                val required = item.optLong("required", -1L)
                val state = runCatching { State.valueOf(item.optString("state")) }.getOrNull() ?: continue
                val id = item.optString("id")
                if (before < 0L || required <= 0L || id != digest("$scopeId|$questId|$operation|$before")) continue
                restored[id] = Receipt(
                    id, scopeId, questId, operation, before, required, state,
                    if (item.has("after")) item.optLong("after") else null
                )
            }
            return DailyQuestDispatchLedger(restored)
        }

        private fun digest(value: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }

    private fun digest(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
