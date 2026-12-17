package fi.jommi.rivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UnifiedHomeSearchTest {
    private val history = Program(
        id = "provider:1", title = "The Bear", detail = "spoiler text", art = "",
        packageName = "one", app = "Service One", mediaType = "series", imdbId = "tt14452776",
        releaseYear = 2022, genres = "Comedy, Drama", position = 10, duration = 100,
        summary = "revealed ending", intentUri = "example://private/secret",
    )
    private val saved = history.copy(id = "saved", title = "Bear Country", imdbId = "tt1234567")
    private val catalog = history.copy(id = "catalog", title = "Bears", imdbId = "tt7654321")
    private val app = HomeSearchResult("app/key", "Bear TV", "Apps", isApp = true) {}
    private fun index() = LocalSearchIndex(listOf(app), listOf(history), listOf(saved), listOf(catalog)) {}

    @Test fun allFourSourcesAndTheCorrectLaunchActionAreAvailable() {
        val opened = mutableListOf<String>()
        val entry = app.copy(open = { opened += app.key })
        val source = LocalSearchIndex(listOf(entry), listOf(history), listOf(saved), listOf(catalog)) { opened += it.id }
        val results = source.find("bear")
        assertEquals(setOf("Apps", "Viewing history", "Watchlist", "Catalog"), results.map { it.group }.toSet())
        assertTrue(opened.isEmpty())
        results.forEach { it.open() }
        assertEquals(setOf(app.key, history.id, saved.id, catalog.id), opened.toSet())
    }

    @Test fun canonicalDuplicatesKeepProgressAndCanBeDisambiguatedByProvider() {
        var opened: Program? = null
        val alternate = history.copy(id = "other", packageName = "two", app = "Alternate", position = 0)
        val source = LocalSearchIndex(emptyList(), listOf(history), listOf(history.copy(position = 0)),
            listOf(alternate, alternate)) { opened = it }
        val hit = source.find("the bear").single()
        assertEquals("Viewing history", hit.group)
        hit.open()
        assertEquals(history, opened)
        source.find("bear alternate").single().open()
        assertEquals(alternate, opened)
    }

    @Test fun metadataSearchDoesNotReadPlotEpisodeOrIntentText() {
        val index = index()
        assertEquals(3, index.find("comedy bear 2022").size)
        assertEquals(3, index.find("service one").size)
        for (query in listOf("private", "secret", "spoiler", "ending", "missing", "", "  ", " + - ")) {
            assertTrue(query, index.find(query).isEmpty())
        }
    }

    @Test fun titleAndAppMatchingFoldsCaseAccentsPunctuationAndWhitespace() {
        val index = LocalSearchIndex(listOf(app.copy(label = "HBO Max")),
            listOf(history.copy(title = "Les Misérables")), emptyList(), emptyList()) {}
        assertEquals("app/key", index.find("HBOMAX").single().key)
        assertEquals("app/key", index.find("  hbo -   max ").single().key)
        assertEquals("Viewing history", index.find("miserables les").single().group)
        assertEquals("Viewing history", index.find("LES mis").single().group)
    }

    @Test fun anExactCatalogTitleWinsOverAPrefixInOtherSources() {
        val index = LocalSearchIndex(listOf(app), listOf(history), listOf(saved),
            listOf(catalog.copy(title = "Bear"))) {}
        assertEquals("Catalog", index.find("bear").first().group)
    }

    @Test fun remakesAndDistinctMediaKindsRemainSeparate() {
        val rows = listOf(history, history.copy(imdbId = "tt7654321", releaseYear = 1997),
            history.copy(mediaType = "movie"))
        val index = LocalSearchIndex(emptyList(), emptyList(), emptyList(), rows) {}
        assertEquals(3, index.find("the bear").size)
        assertEquals("The Bear · 1997 · Service One", index.find("1997").single().label)
    }

    @Test fun searchRunsBeforePaginationAndRetainsHistoryOrderForTies() {
        val rows = (100 downTo 1).map { history.copy(title = "Show $it", imdbId = "tt10000$it") }
        val index = LocalSearchIndex(emptyList(), rows, emptyList(), emptyList()) {}
        assertEquals(rows.map(ContentIdentity::key), index.find("show").map { it.key })
        assertEquals(ContentIdentity.key(rows.last()), index.find("Show 1").first().key)
    }

    @Test fun noSuppliedHistoryWatchlistOrCatalogMeansNoPersonalHits() {
        val index = LocalSearchIndex(listOf(app), emptyList(), emptyList(), emptyList()) {}
        assertEquals(listOf(app), index.find("bear"))
        assertTrue(index.find("country").isEmpty())
    }

    @Test fun aCombinedSnapshotCannotLeakSharedHistoryIntoLocalOnlySearch() {
        val home = HomeContent(watching = listOf(history))
        val result = SearchSources.from(home, listOf(saved), emptyList(), setOf("one"),
            emptySet(), ViewingHistoryMode.THIS_TV_ONLY, true)
        assertEquals(listOf(saved), result.history)
    }

    @Test fun visibilityAppliesToAllSourcesEvenIfACachedRowWasOnceAllowed() {
        val removed = history.copy(title = "Uninstalled", packageName = "gone")
        val rows = listOf(history, saved, catalog, removed)
        val home = HomeContent(watching = rows, suggestions = rows,
            hiddenWatchingTitles = setOf(history.titleKey), hiddenHeroTitles = setOf(saved.titleKey))
        val result = SearchSources.from(home, rows, rows, setOf("one"), setOf(catalog.titleKey),
            ViewingHistoryMode.COMBINED, true)
        assertTrue(result.history.isEmpty() && result.watchlist.isEmpty() && result.catalog.isEmpty())
    }

    @Test fun searchProtectsEpisodeDetailsOnAllSourcesAndPreservesDestinations() {
        val episode = history.copy(detail = "S2 E4 · Ending", art = "revealing", posterArt = "poster")
        val home = HomeContent(discover = listOf(episode))
        val result = SearchSources.from(home, listOf(episode), listOf(episode), setOf("one"),
            emptySet(), ViewingHistoryMode.COMBINED, true)
        listOf(result.history, result.catalog, result.watchlist).forEach { rows ->
            val hit = rows.single()
            assertTrue(hit.summary.isEmpty() && hit.art.isEmpty() && hit.posterArt.isEmpty())
            assertTrue(!hit.detail.contains("Ending"))
            assertEquals(episode.intentUri, hit.intentUri)
        }
    }

    @Test fun unstartedEpisodeNeverExposesItsPreviewWhileProtectionIsOn() {
        val episode = history.copy(position = 0, detail = "S2 E4 · Ending", art = "revealing")
        fun result(protect: Boolean) = SearchSources.from(HomeContent(), emptyList(), listOf(episode),
            setOf("one"), emptySet(), ViewingHistoryMode.COMBINED, protect).watchlist.single()
        assertEquals("S2 E4 · Spoilers hidden", result(true).detail)
        assertTrue(result(true).art.isEmpty())
        assertEquals(episode, result(false))
    }

    @Test fun newestActualLocalSnapshotWinsOverStaleMatchingProviderRows() {
        val current = history.copy(engagedAt = 45, position = 70)
        val home = HomeContent(watching = listOf(history.copy(engagedAt = 12)))
        val sources = SearchSources.from(home, listOf(current), emptyList(), setOf("one"),
            emptySet(), ViewingHistoryMode.COMBINED, true)
        var opened: Program? = null
        LocalSearchIndex(emptyList(), sources.history, emptyList(), emptyList()) { opened = it }
            .find("The Bear").single().open()
        assertEquals(current, opened)
    }
}
