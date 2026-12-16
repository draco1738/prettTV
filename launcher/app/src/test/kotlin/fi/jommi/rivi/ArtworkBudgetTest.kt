package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class ArtworkBudgetTest {
    @Test fun neighbourWorkWaitsForVisibleJobsOnSmallDevices() {
        val normal = ArtworkBudget(false)
        val small = ArtworkBudget(true)
        assertTrue(normal.canPrefetch(0, 1))
        assertFalse(normal.canPrefetch(0, 2))
        assertFalse(small.canPrefetch(0, 1))
        assertTrue(small.canPrefetch(0, 0))
        assertEquals(6 * 1024 * 1024, small.maxCacheBytes)
    }

    @Test fun pressureSurvivesLateDecodesAndAWeakerSecondTrim() {
        val budget = ArtworkBudget(false)
        budget.trim(0, 1_000)
        budget.trim(3 * 1024 * 1024, 2_000)
        assertEquals(0, budget.cacheLimit(31_999))
        assertFalse(budget.canPrefetch(31_999, 0))
        assertTrue(budget.canPrefetch(32_000, 0))
        assertEquals(12 * 1024 * 1024, budget.cacheLimit(32_000))
    }

    @Test fun largeImagesAdaptWithoutReducingSmallImages() {
        val normal = ArtworkBudget(false)
        val small = ArtworkBudget(true)
        assertEquals(1, normal.sample(1600, 900, 1200, 600, 0))
        assertEquals(2, small.sample(1600, 900, 1200, 600, 0))
        normal.trim(0, 100)
        assertEquals(2, normal.sample(1600, 900, 1200, 600, 101))
        assertEquals(1, normal.sample(320, 180, 320, 180, 101))
        assertEquals(1, normal.sample(1600, 900, 1200, 600, 30_100))
    }

    @Test fun oddDimensionsAndExtremeBoundsStayWithinBudget() {
        val budget = ArtworkBudget(false)
        for ((w,h) in listOf(2049 to 2049, 4097 to 97, Int.MAX_VALUE to 1, Int.MAX_VALUE to Int.MAX_VALUE)) {
            val sample = budget.sample(w, h, 320, 180, 0)
            assertTrue(sample > 0 && (sample and (sample - 1)) == 0)
            val decodedW = (w.toLong() + sample - 1) / sample
            val decodedH = (h.toLong() + sample - 1) / sample
            assertTrue(decodedW <= 640 && decodedH <= 360 && decodedW * decodedH <= 2_000_000)
        }
    }
}
