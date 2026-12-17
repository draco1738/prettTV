package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class AfterHoursWindowTest {
    @Test fun emptyAndSingleItemQueuesPassNavigationToTheParent() {
        for (size in listOf(0, 1)) {
            val window = AfterHoursWindow.from(size, 100, 1f)
            assertEquals(0, window.index)
            assertEquals(0, window.start)
            assertFalse(window.canStep(-1))
            assertFalse(window.canStep(1))
        }
    }

    @Test fun firstFiveItemsMatchTheReferenceAndNeverWrap() {
        val first = AfterHoursWindow.from(5, -2, 1f)
        assertEquals(0, first.start)
        assertEquals(0, first.index)
        assertEquals(5, first.slots)
        assertFalse(first.canStep(-1))
        assertTrue(first.canStep(1))
        val last = AfterHoursWindow.from(5, 8, 1f)
        assertEquals(0, last.start)
        assertEquals(4, last.index)
        assertTrue(last.canStep(-1))
        assertFalse(last.canStep(1))
        assertFalse(last.canStep(-2))
    }

    @Test fun largerTypeReducesVisibleCountWithoutDroppingAnyTitle() {
        for ((scale, count) in listOf(1f to 5, 1.3f to 4, 1.5f to 3)) {
            for (index in 0 until 60) {
                val window = AfterHoursWindow.from(60, index, scale)
                assertEquals(count, window.slots)
                assertTrue(index in window.start until window.start + count)
                assertTrue(window.start in 0..60 - count)
                assertEquals(index < 59, window.canStep(1))
                assertEquals(index > 0, window.canStep(-1))
            }
        }
    }
}
