package com.psurvival.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DailyQuestGuideTargetResolverTest {
    @Test fun resolvesOneUniqueYellowGuideMarker() {
        val width = 100
        val height = 200
        val pixels = IntArray(width * height) { 0xff303030.toInt() }
        for (y in 82..96) for (x in 45..55) pixels[y * width + x] = 0xffffdf00.toInt()
        val target = DailyQuestGuideTargetResolver.resolve(width, height, pixels)
        assertEquals(5000, target?.x)
        assertEquals(5200, target?.y)
    }

    @Test fun rejectsNoMarkerAndTwoAmbiguousMarkers() {
        val width = 100
        val height = 200
        val blank = IntArray(width * height) { 0xff303030.toInt() }
        assertNull(DailyQuestGuideTargetResolver.resolve(width, height, blank))
        val ambiguous = blank.copyOf()
        for (y in 82..96) for (x in 25..35) ambiguous[y * width + x] = 0xffffdf00.toInt()
        for (y in 82..96) for (x in 65..75) ambiguous[y * width + x] = 0xffffdf00.toInt()
        assertNull(DailyQuestGuideTargetResolver.resolve(width, height, ambiguous))
    }
}
