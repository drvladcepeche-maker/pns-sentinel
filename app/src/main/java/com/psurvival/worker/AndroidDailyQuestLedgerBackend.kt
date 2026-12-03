package com.psurvival.worker

import android.content.Context

/**
 * Android persistence backend. commit() is intentionally synchronous so a
 * DISPATCHED receipt is durable before the executor is allowed to send a tap.
 */
internal class AndroidDailyQuestLedgerBackend(context: Context) :
    DailyQuestDispatchLedgerStore.Backend {

    private val preferences = context.applicationContext.getSharedPreferences(
        "pns_daily_quest_dispatch",
        Context.MODE_PRIVATE
    )

    override fun read(): String? = preferences.getString(KEY_RECEIPTS, null)

    override fun write(value: String): Boolean =
        preferences.edit().putString(KEY_RECEIPTS, value).commit()

    private companion object {
        const val KEY_RECEIPTS = "receipts_v1"
    }
}
