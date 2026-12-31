package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class AfterHoursModelTest {
    private val first = Program(
        "watch_next_program:1", "North Star", "Stream · S1 E2 · 9 min left", "art",
        "tv.stream", "Stream", intentUri = "stream://episode/2",
        position = 60_000, duration = 600_000, watchingSource = true, mediaType = "series", engagedAt = 10,
    )
    private val suggestion = first.copy(
        id = "catalog:3", title = "South", catalog = true, watchingSource = false, position = 0,
        duration = 0, engagedAt = 0, intentUri = "", detail = "Drama · Stream",
    )

    @Test fun panoramaMovesTheEpisodeCodeToTheQueueWithoutExposingProse() {
        val show = first.copy(detail = "Stream · S1 E2 · Return · 9 min left")
        assertEquals("S1 E2", AfterHoursModel.episodeLabel(show))
        assertEquals("Return", AfterHoursModel.panoramaCaption(show, false))
        assertEquals("", AfterHoursModel.panoramaCaption(show.copy(position = 0), true))
        assertEquals("", AfterHoursModel.panoramaCaption(first, false))
        assertEquals("", AfterHoursModel.episodeLabel(show.copy(mediaType = "movie")))
        assertEquals("", AfterHoursModel.episodeLabel(show.copy(detail = "Stream · Spoiler in S1 E2")))
        assertEquals("S1 E2 · Return", AfterHoursModel.caption(show, false))
    }

    @Test fun panoramaDoesNotRepeatQueueFieldsWhenTheServiceOmitsAnEpisodeName() {
        val row = first.copy(detail = "Stream · S1E2 · 9 min left")
        assertEquals("S1 E2", AfterHoursModel.episodeLabel(row))
        assertEquals("", AfterHoursModel.panoramaCaption(row, false))
        assertEquals("", AfterHoursModel.panoramaCaption(row.copy(detail = "Stream"), false))
        val movie = row.copy(detail = "Stream · Drama", mediaType = "movie", releaseYear = 2024)
        assertEquals("Drama", AfterHoursModel.panoramaCaption(movie, true))
        assertEquals("S1E2", AfterHoursModel.caption(row, false))
    }

    @Test fun finishTimeRequiresActualProgressAndHandlesClockChanges() {
        assertEquals(550_000L, AfterHoursModel.endTime(first, 10_000L))
        assertEquals(610_000L, AfterHoursModel.endTime(first, 70_000L))
        for (p in listOf(first.copy(duration = first.position), first.copy(duration = 0), first.copy(position = 0),
            first.copy(liveSports = true), first.copy(duration = Long.MAX_VALUE), suggestion)) {
            assertNull(AfterHoursModel.endTime(p, 0L))
        }
        assertNull(AfterHoursModel.endTime(first, Long.MAX_VALUE))
    }

    @Test fun metadataRefreshKeepsTheSelectionButNewViewingEvidenceResetsIt() {
        val home = HomeContent(watching = listOf(first))
        val changed = first.copy(title = "New viewing", engagedAt = 11)
        assertTrue(AfterHoursModel.moreRecent(home, home.copy(watching = listOf(first, changed))))
        assertFalse(AfterHoursModel.moreRecent(home, home.copy(watching = listOf(first.copy(art = "new")))))
        assertFalse(AfterHoursModel.moreRecent(home, home.copy(watching = listOf(first, changed),
            hiddenHeroTitles = setOf(changed.titleKey))))
        assertFalse(AfterHoursModel.moreRecent(home, HomeContent(suggestions = listOf(suggestion))))
    }

    @Test fun newestOriginalProgramWinsBeforeTakingFiveDistinctTitles() {
        val newer = first.copy(id = "local:other", title = " NORTH   STAR ", packageName = "tv.other",
            engagedAt = 90, intentUri = "other://episode/4")
        val shows = (1..6).map { first.copy(title = "Show $it", engagedAt = it * 10L) }
        val home = HomeContent(watching = listOf(first) + shows + newer, suggestions = listOf(suggestion))
        val queue = AfterHoursModel.queue(home)
        assertSame(newer, queue.first())
        assertEquals(listOf(newer) + shows.reversed().take(4), queue)
        assertFalse(AfterHoursModel.isDiscovery(home))
        assertSame(first, home.watching.first())
    }

    @Test fun shortWatchingQueuePreservesTiesAndNeverPadsWithSuggestions() {
        val other = first.copy(title = "Other", position = 0, intentUri = "")
        val home = HomeContent(watching = listOf(other, first), suggestions = listOf(suggestion))
        assertEquals(listOf(other, first), AfterHoursModel.queue(home))
        assertFalse(AfterHoursModel.isDiscovery(home))
    }

    @Test fun bothExclusionsApplyAcrossProvidersToHistoryAndDiscovery() {
        val other = first.copy(title = "East")
        val home = HomeContent(watching = listOf(first, other),
            suggestions = listOf(suggestion.copy(title = "east"), suggestion.copy(title = "North Star", packageName = "tv.other"), suggestion),
            hiddenHeroTitles = setOf("north star"), hiddenWatchingTitles = setOf(" EAST "))
        assertEquals(listOf(suggestion), AfterHoursModel.queue(home))
        assertTrue(AfterHoursModel.isDiscovery(home))
        val blocked = home.copy(hiddenHeroTitles = setOf("north star", "south"))
        assertTrue(AfterHoursModel.queue(blocked).isEmpty())
        assertFalse(AfterHoursModel.isDiscovery(blocked))
    }

    @Test fun personalAndThisTvOnlyKeepVisibleViewingButNeverUseSharedFallback() {
        for (restricted in listOf(HomeContent(personalHome = true),
                HomeContent(viewingHistoryMode = ViewingHistoryMode.THIS_TV_ONLY))) {
            val home = restricted.copy(watching = listOf(first), suggestions = listOf(suggestion))
            assertEquals(listOf(first), AfterHoursModel.queue(home))
            val hidden = home.copy(hiddenWatchingTitles = setOf(first.titleKey))
            assertTrue(AfterHoursModel.queue(hidden).isEmpty())
            assertFalse(AfterHoursModel.isDiscovery(hidden))
        }
    }

    @Test fun discoveryPreservesSuppliedRankAndNeverPullsFromOtherRows() {
        val ordered = (0..6).map { suggestion.copy(title = "Suggestion $it", engagedAt = it.toLong()) }
        val home = HomeContent(suggestions = listOf(ordered[0]) + ordered, trending = listOf(first))
        assertEquals(ordered.take(5), AfterHoursModel.queue(home))
        assertTrue(AfterHoursModel.isDiscovery(home))
        assertTrue(AfterHoursModel.queue(home.copy(suggestions = emptyList())).isEmpty())
        assertFalse(AfterHoursModel.isDiscovery(HomeContent()))
    }

    @Test fun malformedRowsAlertsCatalogAndSportsNeverManufactureHistory() {
        val unknown = first.copy(engagedAt = 0, position = 0, duration = 0, watchingSource = false)
        val invalid = listOf(first.copy(title = " "), first.copy(packageName = ""), first.copy(liveSports = true),
            first.copy(id = "episode-alert:12"), suggestion, unknown)
        val home = HomeContent(watching = invalid, suggestions = listOf(suggestion.copy(liveSports = true), suggestion))
        assertTrue(AfterHoursModel.isDiscovery(home))
        assertEquals(listOf(suggestion), AfterHoursModel.queue(home))
        val confirmed = unknown.copy(id = "local:show", watchingSource = true, engagedAt = 8)
        assertSame(confirmed, AfterHoursModel.queue(home.copy(watching = listOf(confirmed))).single())
    }

    @Test fun pinKeyUsesOnlyProviderAndNormalizedTitle() {
        val key = AfterHoursModel.key(first)
        assertEquals("show:386e95821ab31a6eb91fc688f4aa6e67570d070e8d180093b7f252cce4b1c7fd", key)
        assertEquals(key, AfterHoursModel.key(first.copy(id = "another", title = "  NORTH\tStar ", app = "Stream+",
            intentUri = "stream://episode/8", detail = "Spoiler", engagedAt = 88, position = 99)))
        assertNotEquals(key, AfterHoursModel.key(first.copy(packageName = "tv.other")))
        assertNotEquals(key, AfterHoursModel.key(first.copy(title = "Another show")))
    }

    @Test fun onlyNativeResumableDestinationsPromiseResume() {
        assertEquals("Resume", AfterHoursModel.action(first))
        for (row in listOf(first.copy(intentUri = " "), first.copy(position = 0), first.copy(duration = 0),
                first.copy(position = first.duration), first.copy(catalog = true))) {
            assertEquals("Open Stream", AfterHoursModel.action(row))
        }
        assertEquals("Open app", AfterHoursModel.action(suggestion.copy(app = " ")))
    }

    @Test fun unstartedEpisodesHideNamesAndNeverExposeSynopsisOrRepeatTheTitle() {
        val row = first.copy(detail = "Stream · North Star · S2 E8 · The Return · 9 min left", position = 0,
            summary = "An unexpected turn")
        assertEquals("S2 E8", AfterHoursModel.caption(row, spoilers = true))
        assertEquals("S2 E8 · The Return", AfterHoursModel.caption(row, spoilers = false))
        assertEquals("S1 E2", AfterHoursModel.caption(first, spoilers = true))
        assertEquals("Stream", AfterHoursModel.caption(row.copy(detail = "North Star · An unexpected turn"), spoilers = false))
    }

    @Test fun captionPrefersSuppliedFactsAndFallsBackToTheServiceWithoutGuessing() {
        assertEquals("2024 · Drama", AfterHoursModel.caption(suggestion.copy(mediaType = "movie", releaseYear = 2024), true))
        assertEquals("Stream", AfterHoursModel.caption(first.copy(detail = "NORTH   STAR · Stream · 9 min left"), true))
        assertEquals("", AfterHoursModel.caption(first.copy(detail = "", app = "North Star"), true))
    }
}
