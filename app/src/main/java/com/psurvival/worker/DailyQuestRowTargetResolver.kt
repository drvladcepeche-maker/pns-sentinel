package com.psurvival.worker

/**
 * Resolves the navigation CTA belonging to one exact quest row.
 * It never chooses a button by screen position alone and never treats "Перейти"
 * as the gameplay action itself.
 */
internal object DailyQuestRowTargetResolver {
    data class TextBox(
        val text: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val confidence: Double
    )

    data class Target(val x: Int, val y: Int, val rowText: String)

    fun resolve(
        questTitle: String,
        current: Long,
        required: Long,
        lines: List<TextBox>,
        words: List<TextBox>
    ): Target? {
        if (questTitle.isBlank() || current < 0L || required <= 0L) return null
        val title = normalize(questTitle)
        val expectedProgress = "$current/$required"
        val rows = lines.filter { line ->
            valid(line) &&
                normalize(line.text).contains(title) &&
                normalize(line.text).replace(" ", "").contains(expectedProgress)
        }
        if (rows.size != 1) return null
        val row = rows.single()
        val rowCenterY = (row.top + row.bottom) / 2
        val tolerance = maxOf(220, (row.bottom - row.top) * 3)
        val buttons = words.filter { word ->
            valid(word) &&
                normalize(word.text) == "перейти" &&
                word.confidence >= 70.0 &&
                kotlin.math.abs((word.top + word.bottom) / 2 - rowCenterY) <= tolerance &&
                word.left >= 5000
        }
        if (buttons.size != 1) return null
        val button = buttons.single()
        return Target(
            x = ((button.left + button.right) / 2).coerceIn(0, 10000),
            y = ((button.top + button.bottom) / 2).coerceIn(0, 10000),
            rowText = row.text
        )
    }

    private fun valid(box: TextBox): Boolean =
        box.left in 0..9999 && box.top in 0..9999 &&
            box.right in 1..10000 && box.bottom in 1..10000 &&
            box.right > box.left && box.bottom > box.top

    private fun normalize(value: String): String =
        value.lowercase(java.util.Locale.ROOT)
            .replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}/]+"), " ")
            .trim()
}
