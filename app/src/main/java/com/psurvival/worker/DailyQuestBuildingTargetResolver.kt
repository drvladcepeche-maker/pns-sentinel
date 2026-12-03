package com.psurvival.worker

import java.util.Locale
import kotlin.math.abs

/**
 * Resolves a building label from one fresh city-screen OCR frame.
 *
 * The returned point is the centre of the OCR label, never a remembered map
 * coordinate. A unique exact building name and its expected level must both
 * be visible in the same frame. Missing, stale, weak or ambiguous evidence
 * fails closed. This resolver is deliberately a pure primitive; callers must
 * still re-capture and revalidate immediately before any gesture.
 */
internal object DailyQuestBuildingTargetResolver {
    data class TextBox(
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val confidence: Double
    )

    data class Target(
        val x: Int,
        val y: Int,
        val labelText: String,
        val levelText: String,
        val evidence: String = "fresh_city_ocr_exact_label_and_level"
    )

    fun resolve(
        screenCategory: String,
        imageWidth: Int,
        imageHeight: Int,
        capturedAtElapsedMs: Long,
        nowElapsedMs: Long,
        buildingName: String,
        expectedLevel: Int,
        lines: List<TextBox>,
        words: List<TextBox>,
        minimumConfidence: Double = 70.0,
        maxAgeMs: Long = 3_000L
    ): Target? {
        if (screenCategory != "city" || imageWidth !in 320..4096 || imageHeight !in 480..8192 ||
            capturedAtElapsedMs < 0L || nowElapsedMs < capturedAtElapsedMs ||
            maxAgeMs !in 1L..10_000L || nowElapsedMs - capturedAtElapsedMs > maxAgeMs ||
            buildingName.isBlank() || expectedLevel !in 1..99 ||
            minimumConfidence !in 0.0..100.0
        ) return null

        val normalizedName = normalize(buildingName)
        val exactName = Regex("(?:^| )${Regex.escape(normalizedName)}(?: |$)")
        val labelCandidates = lines.filter { box ->
            valid(box) && box.confidence >= minimumConfidence &&
                exactName.containsMatchIn(normalize(box.text))
        }
        if (labelCandidates.size != 1) return null
        val label = labelCandidates.single()
        val labelNormalized = normalize(label.text)
        val levelToken = expectedLevel.toString()

        // Prefer level text on the same OCR line. Otherwise require one nearby
        // numeric OCR word; proximity is measured in normalized screen units.
        val levelCandidates = if (Regex("(?:^|\\s)$levelToken(?:$|\\s)").containsMatchIn(labelNormalized)) {
            listOf(label)
        } else {
            val labelCenterX = (label.left + label.right) / 2
            val labelCenterY = (label.top + label.bottom) / 2
            words.filter { word ->
                valid(word) && word.confidence >= minimumConfidence &&
                    normalize(word.text) == levelToken &&
                    abs((word.left + word.right) / 2 - labelCenterX) <= 1800 &&
                    abs((word.top + word.bottom) / 2 - labelCenterY) <= 2200
            }
        }
        if (levelCandidates.size != 1) return null
        val level = levelCandidates.single()

        return Target(
            x = ((label.left + label.right) / 2).coerceIn(0, 10000),
            y = ((label.top + label.bottom) / 2).coerceIn(0, 10000),
            labelText = label.text,
            levelText = if (level === label) levelToken else level.text
        )
    }

    private fun valid(box: TextBox): Boolean =
        box.text.isNotBlank() && box.left in 0..9999 && box.top in 0..9999 &&
            box.right in 1..10000 && box.bottom in 1..10000 &&
            box.right > box.left && box.bottom > box.top &&
            box.confidence in 0.0..100.0

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}
