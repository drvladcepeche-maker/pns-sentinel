package com.psurvival.worker

import java.util.Locale

/**
 * Verifies a free +5 daily-point claim from the visible post-action UI.
 * A successful Android tap is only a dispatch; it is not counted as completed
 * until the daily-points counter increases by exactly five.
 */
internal object DailyQuestClaimVerifier {
    data class Verification(
        val status: String,
        val pointsAfter: Int? = null,
        val delta: Int? = null,
        val uiConfirmed: Boolean = false
    )

    fun parseDailyPoints(ocrText: String): Int? {
        val normalized = ocrText.lowercase(Locale.ROOT).replace('ё', 'е')
        val match = Regex(
            """пункты\s+за\s+суточные\s+квесты\s*[:：]?\s*([0-9][0-9,]*)"""
        ).find(normalized) ?: return null
        return match.groupValues[1]
            .replace(",", "")
            .toIntOrNull()
            ?.takeIf { it in 0..150 }
    }

    fun hasDailyPointsLabel(ocrText: String): Boolean {
        val normalized = ocrText.lowercase(Locale.ROOT).replace('ё', 'е')
        return Regex("""пункты\\s+за\\s+суточные\\s+квесты""").containsMatchIn(normalized)
    }

    fun verify(screenCategory: String, ocrText: String, pointsBefore: Int): Verification {
        if (pointsBefore !in 0..145) return Verification("points_before_out_of_range")
        if (screenCategory != "quests") return Verification("post_claim_screen_not_quests")
        if (!hasDailyPointsLabel(ocrText)) {
            return Verification("post_claim_daily_tab_not_confirmed")
        }
        val pointsAfter = parseDailyPoints(ocrText)
            ?: return Verification("post_claim_points_unreadable")
        val delta = pointsAfter - pointsBefore
        return when (delta) {
            5 -> Verification("ui_points_delta_plus_5", pointsAfter, delta, true)
            0 -> Verification("post_claim_points_unchanged", pointsAfter, delta, false)
            else -> Verification("post_claim_points_delta_unexpected", pointsAfter, delta, false)
        }
    }
}
