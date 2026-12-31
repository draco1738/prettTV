package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.ceil

class ShelfWindowTest {
    @Test fun onePixelScrollsOnlyReconcileAtCardBoundaries() {
        val shelf = ShelfWindow(60, 100)
        val changes = (0..4000).count { shelf.update(it, 400, -1) }
        // Initial mount, 40 new right edges and 38 left edges after the two-card buffer.
        assertEquals(79, changes)
        assertEquals(38, shelf.first)
        assertEquals(46, shelf.end)
    }

    @Test fun distantFocusSurvivesJumpAndIsReleasedAfterHandoff() {
        val shelf = ShelfWindow(60, 100)
        shelf.update(0, 400, 2)
        assertTrue(shelf.update(5000, 400, 2))
        assertTrue(shelf.contains(2))
        assertFalse(shelf.contains(3))
        assertTrue(shelf.contains(50))
        assertFalse(shelf.update(5000, 400, 2))
        assertTrue(shelf.update(5000, 400, 50))
        assertFalse(shelf.contains(2))
        assertFalse(shelf.update(5000, 400, 51))
        assertTrue(shelf.update(5000, 600, 51))
    }

    @Test fun membershipMatchesViewportInBothDirectionsAndAtBothDensities() {
        for ((width, step) in listOf(1768 to 450, 1179 to 300)) {
            val shelf = ShelfWindow(60, step)
            val points = (0..(60 * step - width) step 7).toList()
            for (x in points + points.asReversed()) {
                val focused = (x / 73) % 61 - 1
                shelf.update(x, width, focused)
                val from = x / step - 2
                val to = ceil((x + width).toDouble() / step).toInt() + 2
                for (i in 0 until 60) {
                    assertEquals(i == focused || i in from until to, shelf.contains(i))
                }
                assertFalse(shelf.contains(-1))
                assertFalse(shelf.contains(60))
            }
        }
    }

    @Test fun overscrollAndEmptyRowsCannotProduceInvalidIndices() {
        val empty = ShelfWindow(0, 120)
        assertFalse(empty.update(-1, 0, -1))
        assertFalse(empty.contains(-1))
        val small = ShelfWindow(4, 120)
        small.update(Int.MIN_VALUE, Int.MAX_VALUE, 9)
        assertEquals(0, small.first)
        assertEquals(4, small.end)
        small.update(Int.MAX_VALUE, Int.MAX_VALUE, 0)
        assertEquals(4, small.first)
        assertEquals(4, small.end)
        assertTrue(small.contains(0))
        assertFalse(small.contains(9))
    }
}
