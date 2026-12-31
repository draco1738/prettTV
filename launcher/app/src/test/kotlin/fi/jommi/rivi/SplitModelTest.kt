package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class SplitModelTest {
    private val p = Program("1", "Title", "Service · S8 E3 · secret synopsis", "", "test", "Service",
        position = 30_000, duration = 150_000, watchingSource = true, engagedAt = 1)

    @Test fun splitDoesNotRepeatTheFeatureInTheQueue() {
        val items = (1..10).map { p.copy(title = "Show $it", id = "$it", engagedAt = it.toLong()) }
        val q = AfterHoursModel.queue(HomeContent(watching = items, hiddenWatchingTitles = setOf("show 9")))
        assertEquals("Show 10", q.first().title)
        assertEquals(SplitModel.ROWS, q.drop(1).size)
        assertEquals(listOf("8","7","6","5"), q.drop(1).map { it.id })
    }

    @Test fun factsAreCompactAndDoNotIncludePlotText() {
        val details = SplitModel.details(p)
        assertEquals("Service", details.source)
        assertEquals("S8 E3  ·  2 min left  ·  Ends 9:02", details.facts("Ends 9:02"))
        assertEquals(.2f, details.progress, .0001f)
    }

    @Test fun movieUsesYearAndUnknownTimeHasNoProgress() {
        val film = p.copy(mediaType = "movie", releaseYear = 2025, duration = 0)
        assertEquals("2025", SplitModel.details(film).facts(""))
        assertEquals("", SplitModel.details(null).facts(""))
        for (item in listOf(film, p.copy(position = p.duration), p.copy(catalog = true))) {
            assertEquals(0f, SplitModel.details(item).progress, 0f)
            assertEquals("", SplitModel.details(item).remaining)
        }
    }

    @Test fun appNavigationReachesAllShortcutsAndClampsBeyondFirstPage() {
        assertEquals(listOf(0,0,0,1,1,2,2,2), (0..7).map { SplitModel.pinAbove(it,null) })
        for (wide in 0..2) {
            val map = (0..7).map { SplitModel.pinAbove(it,wide) }
            assertEquals(listOf(0,1,2), map.distinct())
            assertEquals(map.sorted(), map)
            assertEquals(2, SplitModel.pinAbove(300,wide))
        }
    }
}
