package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyQuestBuildingTargetResolverTest {
    private fun box(text: String, left: Int, top: Int, right: Int, bottom: Int, confidence: Double = 92.0) =
        DailyQuestBuildingTargetResolver.TextBox(text, left, top, right, bottom, confidence)

    @Test fun resolvesExactBuildingLabelAndNearbyLevelFromFreshCityFrame() {
        val target = DailyQuestBuildingTargetResolver.resolve(
            screenCategory = "city",
            imageWidth = 720,
            imageHeight = 1650,
            capturedAtElapsedMs = 1000L,
            nowElapsedMs = 1500L,
            buildingName = "Лагерь Стрелков",
            expectedLevel = 13,
            lines = listOf(box("Лагерь Стрелков", 3600, 6900, 5900, 7200)),
            words = listOf(box("13", 4450, 5400, 4850, 5700))
        )
        assertEquals(4750, target?.x)
        assertEquals(7050, target?.y)
        assertEquals("13", target?.levelText)
    }

    @Test fun acceptsLevelOnTheSameLineWhenSeparateBadgeWordIsNotAvailable() {
        val target = DailyQuestBuildingTargetResolver.resolve(
            "city", 720, 1650, 1000L, 1500L, "Лагерь Стрелков", 13,
            listOf(box("Лагерь Стрелков 13", 3600, 6900, 5900, 7200)),
            emptyList()
        )
        assertEquals(4750, target?.x)
        assertEquals("13", target?.levelText)
    }

    @Test fun rejectsWrongScreenMissingLevelAndWrongLevel() {
        val label = box("Лагерь Стрелков", 3600, 6900, 5900, 7200)
        val badge = box("13", 4450, 5400, 4850, 5700)
        assertNull(DailyQuestBuildingTargetResolver.resolve("quests", 720, 1650, 1000L, 1500L, "Лагерь Стрелков", 13, listOf(label), listOf(badge)))
        assertNull(DailyQuestBuildingTargetResolver.resolve("city", 720, 1650, 1000L, 1500L, "Лагерь Стрелков", 13, listOf(label), emptyList()))
        assertNull(DailyQuestBuildingTargetResolver.resolve("city", 720, 1650, 1000L, 1500L, "Лагерь Стрелков", 14, listOf(label), listOf(badge)))
    }

    @Test fun rejectsAmbiguousLabelsOrLevelBadges() {
        val label = box("Лагерь Стрелков", 3600, 6900, 5900, 7200)
        val badge = box("13", 4450, 5400, 4850, 5700)
        assertNull(DailyQuestBuildingTargetResolver.resolve("city", 720, 1650, 1000L, 1500L, "Лагерь Стрелков", 13, listOf(label, label.copy(left = 1000, right = 2500)), listOf(badge)))
        assertNull(DailyQuestBuildingTargetResolver.resolve("city", 720, 1650, 1000L, 1500L, "Лагерь Стрелков", 13, listOf(label), listOf(badge, badge.copy(left = 5000, right = 5400))))
    }

    @Test fun rejectsPartialBuildingNameMatch() {
        assertNull(DailyQuestBuildingTargetResolver.resolve(
            "city", 720, 1650, 1000L, 1500L, "Лагерь Стрелков", 13,
            listOf(box("Лагерь Стрелковый", 3600, 6900, 5900, 7200)),
            listOf(box("13", 4450, 5400, 4850, 5700))
        ))
    }


    @Test fun rejectsStaleOrFutureDatedFrames() {
        val label = box("Лагерь Стрелков", 3600, 6900, 5900, 7200)
        val badge = box("13", 4450, 5400, 4850, 5700)
        assertNull(DailyQuestBuildingTargetResolver.resolve(
            "city", 720, 1650, 1000L, 5001L, "Лагерь Стрелков", 13,
            listOf(label), listOf(badge)
        ))
        assertNull(DailyQuestBuildingTargetResolver.resolve(
            "city", 720, 1650, 2000L, 1500L, "Лагерь Стрелков", 13,
            listOf(label), listOf(badge)
        ))
    }

    @Test fun rejectsWeakOrOutOfBoundsOcrEvidence() {
        assertNull(DailyQuestBuildingTargetResolver.resolve(
            "city", 720, 1650, 1000L, 1500L, "Лагерь Стрелков", 13,
            listOf(box("Лагерь Стрелков", 3600, 6900, 5900, 7200, 35.0)),
            listOf(box("13", 4450, 5400, 4850, 5700))
        ))
        assertNull(DailyQuestBuildingTargetResolver.resolve(
            "city", 720, 1650, 1000L, 1500L, "Лагерь Стрелков", 13,
            listOf(box("Лагерь Стрелков", -1, 6900, 5900, 7200)),
            listOf(box("13", 4450, 5400, 4850, 5700))
        ))
    }
}
