package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class DeskCatalogTest {
    private val first = Program(
        "e1", "North Star", "S1 E1", "first.jpg", "tv.one", "One", "one:1",
        position = 30_000, duration = 600_000, watchingSource = true, engagedAt = 5,
    )
    private val other = first.copy(packageName = "tv.two", app = "Two", title = " NORTH   STAR ")
    private val installed = setOf("tv.one", "tv.two")

    @Test fun repeatedRefreshesReuseOnlyIdsAndAlwaysOpenTheLatestEpisode() {
        var encoded = 0
        val desk = DeskCatalog { encoded++; AfterHoursModel.key(it) }
        val titles = (1..60).map { first.copy(title = "Show $it", engagedAt = it.toLong()) }
        val selectedKey = AfterHoursModel.key(titles.last())
        repeat(100) { episode ->
            val newest = titles.last().copy(id = "e$episode", intentUri = "one:$episode", art = "$episode.jpg",
                position = 40_000L + episode, engagedAt = 100L + episode)
            val page = desk.refresh(HomeContent(watching = titles.dropLast(1) + newest), emptyList(), installed)
            assertEquals(selectedKey, page.keys.first())
            assertSame(newest, page.queue.first())
            assertSame(newest, page.shows[selectedKey])
        }
        assertEquals(60, encoded)
        desk.clear()
        desk.refresh(HomeContent(watching = titles), emptyList(), installed)
        assertEquals(120, encoded)
    }

    @Test fun anOlderEpisodeInTheSameSnapshotCannotReplaceTheHeroDestination() {
        val newest = first.copy(id = "e2", engagedAt = 30, intentUri = "one:2")
        val page = DeskCatalog().refresh(HomeContent(watching = listOf(first, newest)), listOf(first), installed)
        assertSame(newest, page.queue.single())
        assertSame(newest, page.shows[page.keys.single()])
    }

    @Test fun hiddenTitlesAreRemovedFromEverySourceAndEvictedUntilVisibleAgain() {
        var encoded = 0
        val desk = DeskCatalog { encoded++; AfterHoursModel.key(it) }
        val base = HomeContent(watching = listOf(first), suggestions = listOf(other), discover = listOf(first))
        val hidden = setOf(" north    STAR ")
        for (blocked in listOf(base.copy(hiddenHeroTitles = hidden), base.copy(hiddenWatchingTitles = hidden))) {
            assertEquals(2, desk.refresh(base, emptyList(), installed).shows.size)
            val page = desk.refresh(blocked, listOf(first, other), installed)
            assertTrue(page.queue.isEmpty())
            assertTrue(page.shows.isEmpty())
            assertTrue(page.automatic.isEmpty())
            assertFalse(page.discovery)
        }
        assertEquals(4, encoded)
    }

    @Test fun automaticPinsAvoidRepeatsButExplicitProviderChoicesSurvive() {
        val film = first.copy(title = "South")
        val alt = film.copy(packageName = other.packageName, app = other.app)
        val page = DeskCatalog().refresh(HomeContent(watching = listOf(first, other)),
            listOf(film, alt), installed)
        assertEquals(1, page.queue.size)
        assertEquals(4, page.shows.size)
        assertEquals(listOf(AfterHoursModel.key(film)), page.automatic)
        val chosen = AfterHoursModel.key(alt)
        val pins = DeskPins().replace(2, chosen)
        val result = pins.resolve(page.shows.keys, page.automatic) { page.shows[it]?.titleKey }
        assertEquals(listOf(null, null, chosen), result)
        val both = pins.replace(0, AfterHoursModel.key(film))
        assertEquals(both.slots, both.resolve(page.shows.keys, page.automatic) { page.shows[it]?.titleKey })
    }

    @Test fun personalModeClearsSharedSuggestionsAndLocalOnlyDoesNotInventHistory() {
        val desk = DeskCatalog()
        val suggestions = HomeContent(suggestions = listOf(first.copy(catalog = true)), discover = listOf(other))
        assertTrue(desk.refresh(suggestions, emptyList(), installed).discovery)
        val local = desk.refresh(suggestions.copy(viewingHistoryMode = ViewingHistoryMode.THIS_TV_ONLY), emptyList(), installed)
        assertFalse(local.discovery)
        assertTrue(local.queue.isEmpty())
        val personal = desk.refresh(suggestions.copy(personalHome = true), emptyList(), installed)
        assertTrue(personal.shows.isEmpty())
        assertTrue(personal.queue.isEmpty())
        assertFalse(personal.discovery)
    }

    @Test fun liveEventsAlertsAndUnavailableProvidersDoNotBecomeShowPins() {
        val invalid = listOf(first.copy(id = "episode-alert:e1"), first.copy(liveSports = true),
            first.copy(title = "   "), first.copy(packageName = "tv.missing"))
        val page = DeskCatalog().refresh(HomeContent(discover = invalid), invalid, installed)
        assertTrue(page.shows.isEmpty())
        assertTrue(page.automatic.isEmpty())
    }
}
