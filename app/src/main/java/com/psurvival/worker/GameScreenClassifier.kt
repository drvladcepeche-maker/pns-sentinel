package com.psurvival.worker

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

/**
 * Conservative screen classifier.
 *
 * Uses OCR line confidence, independent text regions and normalized geometry when available.
 * It reports evidence and uncertainty only; it never authorizes or performs an action.
 */
internal object GameScreenClassifier {
    private data class Rule(
        val category: String,
        val keywords: List<String>,
        val minScore: Int,
        val anchors: List<String> = emptyList(),
    )

    private data class OcrLine(
        val text: String,
        val confidence: Double,
        val left: Int? = null,
        val top: Int? = null,
        val right: Int? = null,
        val bottom: Int? = null,
    )

    private data class ScoredRule(
        val rule: Rule,
        val matches: List<String>,
        val score: Int,
        val evidenceLines: Set<Int>,
        val anchors: List<String>,
        val averageOcrConfidence: Double,
        val geometryRegions: Int,
    )

    private val rules = listOf(
        Rule("building", listOf("данные здания", "размер отряда", "вместимость лазарета", "разблокирует", "штаб-квартира", "эффект", "уровень", "building details", "building level"), 4),
        Rule("city", listOf("стро", "стром", "улучш", "казарм", "склад", "ферм", "завод", "лагер", "стрелков", "стрепк", "наук", "транспорт", "лаборатор", "штаб-квартир", "база", "город", "building", "upgrade", "barracks", "warehouse", "farm", "headquarters"), 3),
        Rule("quests", listOf("квест", "основной квест", "суточный квест", "основной", "суточный", "активность альянса", "рекомендация", "задан", "ежеднев", "награ", "мисси", "активност", "получить", "daily", "quest", "mission", "claim reward"), 4),
        Rule("map", listOf("мир", "карта", "координат", "ресурсная точка", "сбор", "пустош", "world", "map", "gather", "march"), 4),
        Rule(
            "heroes",
            listOf("геро", "оскол", "навык", "формац", "звезд", "сумка оружия", "heroes", "hero", "shards", "formation", "skill"),
            2,
            anchors = listOf("геройс состав", "сумка оружия"),
        ),
        Rule("alliance", listOf("альянс", "участник", "помощь альянса", "технолог", "донат альянса", "rally", "alliance", "members"), 4),
        Rule("mail", listOf("почта", "письмо", "входящие", "отправитель", "mail", "inbox", "sender"), 4),
        Rule("events", listOf("событи", "ивент", "этап", "очки события", "рейтинг", "event", "leaderboard", "ranking"), 4),
        Rule("battle", listOf("бой", "атака", "защит", "противник", "побед", "поражен", "battle", "attack", "enemy", "victory"), 4),
    )

    /** Compatibility entry point for legacy tests and the Tesseract fallback. */
    fun classify(rawText: String): JSONObject {
        val text = rawText.take(12000)
        val lines = text.split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { OcrLine(it, 1.0) }
        return classifyLines(lines, text, requireIndependentEvidence = false, source = "text_only")
    }

    /** Preferred entry point for detector-based OCR output. */
    fun classify(ocr: JSONObject): JSONObject {
        val sourceLines = ocr.optJSONArray("lines") ?: JSONArray()
        val lines = mutableListOf<OcrLine>()
        for (index in 0 until sourceLines.length()) {
            val item = sourceLines.optJSONObject(index) ?: continue
            val text = item.optString("text").trim().take(160)
            if (text.isEmpty()) continue
            val rawConfidence = item.optDouble("confidence", 1.0)
            val confidence = (if (rawConfidence > 1.0) rawConfidence / 100.0 else rawConfidence).coerceIn(0.0, 1.0)
            if (confidence < 0.25) continue
            val bounds = item.optJSONObject("bounds")
            lines.add(
                OcrLine(
                    text = text,
                    confidence = confidence,
                    left = bounds?.optInt("left"),
                    top = bounds?.optInt("top"),
                    right = bounds?.optInt("right"),
                    bottom = bounds?.optInt("bottom"),
                )
            )
        }
        val text = lines.joinToString("\n") { it.text }.take(12000)
        return classifyLines(lines, text, requireIndependentEvidence = true, source = ocr.optString("engine", "ocr"))
    }

    private fun classifyLines(
        lines: List<OcrLine>,
        rawText: String,
        requireIndependentEvidence: Boolean,
        source: String,
    ): JSONObject {
        val normalizedText = normalize(rawText)
        val scores = rules.map { rule ->
            val matched = linkedSetOf<String>()
            val evidenceLines = linkedSetOf<Int>()
            val anchorMatches = linkedSetOf<String>()
            val confidenceValues = mutableListOf<Double>()
            var score = 0

            rule.anchors.forEach { anchor ->
                val matchIndex = lines.indexOfFirst { line ->
                    line.confidence >= 0.45 && fuzzyContains(normalize(line.text), normalize(anchor))
                }
                if (matchIndex >= 0) {
                    anchorMatches.add(anchor)
                    evidenceLines.add(matchIndex)
                    confidenceValues.add(lines[matchIndex].confidence)
                    score += 2
                }
            }

            rule.keywords.forEach { keyword ->
                val matchIndex = lines.indexOfFirst { line ->
                    line.confidence >= 0.35 && fuzzyContains(normalize(line.text), normalize(keyword))
                }
                if (matchIndex >= 0 && matched.add(keyword)) {
                    evidenceLines.add(matchIndex)
                    val confidence = lines[matchIndex].confidence
                    confidenceValues.add(confidence)
                    score += when {
                        confidence >= 0.75 -> if (keyword.length >= 7) 2 else 1
                        confidence >= 0.45 -> 1
                        else -> 0
                    }
                }
            }

            ScoredRule(
                rule = rule,
                matches = matched.toList(),
                score = score,
                evidenceLines = evidenceLines,
                anchors = anchorMatches.toList(),
                averageOcrConfidence = confidenceValues.average().takeIf { it.isFinite() } ?: 0.0,
                geometryRegions = countSpatialRegions(lines, evidenceLines),
            )
        }.sortedByDescending { it.score }

        val best = scores.firstOrNull()
        val secondScore = scores.getOrNull(1)?.score ?: 0
        val independentLines = best?.evidenceLines?.size ?: 0
        val independentRegions = best?.geometryRegions?.takeIf { it > 0 } ?: independentLines
        val hasAnchor = best?.anchors?.isNotEmpty() == true
        val enoughIndependentEvidence = !requireIndependentEvidence ||
            hasAnchor || independentRegions >= 2 || (best?.score ?: 0) >= ((best?.rule?.minScore ?: 0) + 2)
        val accepted = best != null &&
            best.score >= best.rule.minScore &&
            best.score - secondScore >= 1 &&
            enoughIndependentEvidence

        val result = JSONObject()
            .put("classifier", "pns_evidence_fusion_v2")
            .put("source", source)
            .put("category", if (accepted) best!!.rule.category else "unknown")
            .put("confidence", if (accepted) confidence(best!!.score, secondScore, best.averageOcrConfidence) else 0.0)
            .put("actionable", false)
            .put("ocr_line_count", lines.size)
            .put("evidence_line_count", independentLines)
            .put("evidence_region_count", independentRegions)
            .put("geometry_line_count", lines.count { it.left != null && it.top != null && it.right != null && it.bottom != null })
            .put("reason", when {
                normalizedText.isBlank() -> "empty_ocr_text"
                best == null || best.score == 0 -> "no_matching_evidence"
                !enoughIndependentEvidence -> "insufficient_independent_evidence"
                !accepted -> "low_or_ambiguous_score"
                else -> "matched_text_confidence_and_geometry"
            })

        val evidence = JSONArray()
        best?.matches?.forEach { evidence.put(it) }
        best?.anchors?.forEach { evidence.put("anchor:$it") }
        result.put("evidence", evidence)

        val ranked = JSONArray()
        scores.filter { it.score > 0 }.take(4).forEach { scored ->
            ranked.put(JSONObject()
                .put("category", scored.rule.category)
                .put("score", scored.score)
                .put("matches", JSONArray(scored.matches))
                .put("anchors", JSONArray(scored.anchors))
                .put("evidence_line_count", scored.evidenceLines.size)
                .put("evidence_region_count", scored.geometryRegions)
                .put("average_ocr_confidence", scored.averageOcrConfidence))
        }
        result.put("alternatives", ranked)
        return result
    }

    private fun countSpatialRegions(lines: List<OcrLine>, indices: Set<Int>): Int {
        val centers = mutableListOf<Pair<Int, Int>>()
        indices.forEach { index ->
            val line = lines.getOrNull(index) ?: return@forEach
            val left = line.left ?: return@forEach
            val top = line.top ?: return@forEach
            val right = line.right ?: return@forEach
            val bottom = line.bottom ?: return@forEach
            val center = ((left + right) / 2) to ((top + bottom) / 2)
            if (centers.none { abs(it.first - center.first) <= 150 && abs(it.second - center.second) <= 150 }) {
                centers.add(center)
            }
        }
        return centers.size
    }

    private fun fuzzyContains(text: String, phrase: String): Boolean {
        if (text.contains(phrase)) return true
        if (phrase.length < 6 || text.isBlank()) return false

        val phraseTokens = phrase.split(' ').filter { it.isNotBlank() }
        val textTokens = text.split(' ').filter { it.isNotBlank() }
        if (phraseTokens.isEmpty() || textTokens.size < phraseTokens.size) return false
        val maxDistance = when {
            phrase.length >= 12 -> 2
            phrase.length >= 7 -> 1
            else -> 0
        }
        if (maxDistance == 0) return false

        for (start in 0..(textTokens.size - phraseTokens.size)) {
            val candidate = textTokens.subList(start, start + phraseTokens.size).joinToString(" ")
            if (levenshtein(candidate, phrase) <= maxDistance) return true
        }
        return false
    }

    private fun levenshtein(left: String, right: String): Int {
        if (left == right) return 0
        if (left.isEmpty()) return right.length
        if (right.isEmpty()) return left.length
        var previous = IntArray(right.length + 1) { it }
        for (i in left.indices) {
            val current = IntArray(right.length + 1)
            current[0] = i + 1
            for (j in right.indices) {
                val substitution = previous[j] + if (left[i] == right[j]) 0 else 1
                current[j + 1] = minOf(previous[j + 1] + 1, current[j] + 1, substitution)
            }
            previous = current
        }
        return previous[right.length]
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace('ё', 'е')
        // Common OCR confusions between Latin and visually similar Cyrillic glyphs.
        .replace('a', 'а')
        .replace('b', 'в')
        .replace('c', 'с')
        .replace('e', 'е')
        .replace('h', 'н')
        .replace('k', 'к')
        .replace('m', 'м')
        .replace('o', 'о')
        .replace('p', 'р')
        .replace('t', 'т')
        .replace('x', 'х')
        .replace('y', 'у')
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    private fun confidence(best: Int, second: Int, ocrConfidence: Double): Double {
        val separation = (best - second).coerceAtLeast(0)
        return (0.48 + best.coerceAtMost(10) * 0.035 +
            separation.coerceAtMost(5) * 0.025 + ocrConfidence.coerceIn(0.0, 1.0) * 0.12)
            .coerceAtMost(0.95)
    }
}
