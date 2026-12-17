package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class ResumePolicyTest {
    private val first = Program(
        "watch_next_program:1", "A Winter Story", "Wave · S2 E4 · 12 min left", "", "tv.wave", "Wave",
        "wave://watch/2/4", position = 60_000, duration = 780_000, watchingSource = true, engagedAt = 200,
        mediaType = "series", releaseYear = 2020, imdbId = "tt0123456",
    )
    private val second = first.copy(
        id = "watch_next_program:2", app = "Lens", packageName = "tv.lens", detail = "Lens · S2 E4",
        intentUri = "lens://play/4", engagedAt = 100,
    )
    private val installed = setOf("tv.wave", "tv.lens")
    private fun choices(target: Program, vararg rows: Program) =
        ResumePolicy.choices(target, HomeContent(watching = rows.toList()), emptyList(), installed)

    @Test fun providerDataIsRebuiltWithoutExtrasFlagsOrExplicitComponents() {
        val raw = "intent://watch/2/4#Intent;scheme=wave;action=android.intent.action.VIEW;package=tv.wave;" +
            "component=tv.wave/.Viewer;launchFlags=0x1;S.browser_fallback_url=https%3A%2F%2Fother.invalid;end"
        assertEquals("wave://watch/2/4", ResumePolicy.data(first.copy(intentUri = raw)))
        assertEquals("https://wave.example/watch?episode=4#part", ResumePolicy.data(first.copy(intentUri = "https://wave.example/watch?episode=4#part")))
    }

    @Test fun selectorsCrossAppTargetsAndInvalidActionsAreRejected() {
        for (field in listOf("package=tv.lens", "component=tv.lens/.Other", "action=android.intent.action.SEND",
            "SEL;action=android.intent.action.VIEW", "scheme=wave;scheme=other", "scheme=javascript")) {
            val uri = "intent://watch/2/4#Intent;scheme=wave;$field;end"
            assertNull(field, ResumePolicy.data(first.copy(intentUri = uri)))
        }
    }

    @Test fun dangerousAndMalformedDataCannotBecomeAnAction() {
        for (uri in listOf("", "not a url", "intent://user", "wave://invalid\\path", "file:///etc/data", "content://private",
            "android-app://tv.other", "https://name:pass@invalid.example", "https:///no-host", "data:text/html,abc",
            "JAVASCRIPT://danger", "intent://x#Intent;scheme=file;end", "intent://x#Intent;scheme=wave;bad",
            "market://details", "wave://line\nbreak", "wave://" + "x".repeat(8200))) {
            assertNull(uri.take(50), ResumePolicy.data(first.copy(intentUri = uri)))
        }
    }

    @Test fun catalogCannotSupplyArbitraryIntentsOrMismatchedDetails() {
        assertNull(ResumePolicy.data(first.copy(catalog = true)))
        val item = first.copy(packageName = "com.stremio.one", catalog = true, detailUri = "stremio:///detail/series/tt0123456")
        assertEquals(item.detailUri, ResumePolicy.data(item))
        assertNull(ResumePolicy.data(item.copy(imdbId = "tt1122334")))
        assertNull(ResumePolicy.data(item.copy(mediaType = "movie")))
        assertNull(ResumePolicy.data(item.copy(detailUri = item.detailUri + "?other=true")))
    }

    @Test fun prefersExplicitServiceOnlyWhenItCanOpenTheCorrectEpisode() {
        val alternate = choices(first, second)
        assertEquals(first, ResumePolicy.default(first, alternate, null)?.program)
        assertEquals(second, ResumePolicy.default(first, alternate, "tv.lens")?.program)
        val stale = second.copy(detail = "Lens · S2 E3")
        val options = choices(first, stale)
        assertNull(options.last().data)
        assertEquals(first, ResumePolicy.default(first, options, "tv.lens")?.program)
    }

    @Test fun earlierLinkFromFollowedShowNeverBecomesANewEpisode() {
        val alert = ResumePolicy.choices(first, HomeContent(), listOf(second), installed, 2 to 5)
        assertTrue(alert.all { it.data == null && it.episode == null })
        val next = second.copy(detail = "Lens · S2 E5", intentUri = "lens://play/5")
        val available = ResumePolicy.choices(first, HomeContent(suggestions = listOf(next)), listOf(second), installed, 2 to 5)
        val match = ResumePolicy.default(first, available, "tv.wave")
        assertEquals("lens://play/5", match?.data)
        assertEquals(2 to 5, match?.episode)
    }

    @Test fun episodeFromCurrentHistoryBeatsAnUnrelatedPreviewOrGenericSeriesPage() {
        val selected = first.copy(watchingSource = false, detail = "Wave", position = 0, intentUri = "wave://show")
        val spotlight = second.copy(detail = "Lens · S4 E8", watchingSource = false, position = 0, engagedAt = 9999)
        val options = ResumePolicy.choices(selected, HomeContent(watching = listOf(second), discover = listOf(spotlight)), emptyList(), installed)
        assertEquals(second, ResumePolicy.default(selected, options, "tv.wave")?.program)
        val onlyPreview = ResumePolicy.choices(selected, HomeContent(discover = listOf(spotlight)), emptyList(), installed)
        assertNull(onlyPreview.last().data)
        assertEquals(selected, ResumePolicy.default(selected, onlyPreview, "tv.lens")?.program)
    }

    @Test fun localSnapshotNeverBorrowsSomebodyElsesEpisode() {
        val local = first.copy(id = "local:confirmed", detail = "Wave", intentUri = "")
        val options = choices(local, first, second)
        assertTrue(options.none { it.data != null })
    }

    @Test fun titleAloneRequiresManualSelectionAndCannotOverrideTheOwner() {
        val original = first.copy(imdbId = "", releaseYear = 0, intentUri = "")
        val guess = second.copy(imdbId = "", releaseYear = 0)
        val options = choices(original, guess)
        assertFalse(options.last().verifiedTitle)
        assertEquals(original, ResumePolicy.default(original, options, "tv.lens")?.program)
        assertNull(ResumePolicy.default(original, options.drop(1), "tv.lens"))
    }

    @Test fun rejectsConflictingEditionMediaTypeAndLiveSports() {
        val options = choices(first, second.copy(imdbId = "tt9123456"), second.copy(mediaType = "movie"),
            second.copy(releaseYear = 2026), second.copy(liveSports = true))
        assertEquals(listOf(first), options.map { it.program })
    }

    @Test fun editionAndNormalizedTitleCanOfferASecondProvider() {
        val a = first.copy(imdbId = "")
        val b = second.copy(imdbId = "", title = " A   WINTER STORY ")
        val options = choices(a, b)
        assertTrue(options.last().verifiedTitle)
        assertEquals(b, ResumePolicy.default(a, options, b.packageName)?.program)
        assertEquals(ResumePolicy.preferenceKey(a), ResumePolicy.preferenceKey(b))
        assertNotEquals(ResumePolicy.preferenceKey(a), ResumePolicy.preferenceKey(a.copy(releaseYear = 2010)))
        assertTrue(ResumePolicy.preferenceKey(a).matches(Regex("[a-f0-9]{64}")))
    }

    @Test fun providerMustBeInstalledAndAlternativesAreDeduplicated() {
        val options = ResumePolicy.choices(first, HomeContent(watching = listOf(second), trending = listOf(first, second)),
            listOf(second), setOf("tv.lens"))
        assertEquals(listOf(second), options.map { it.program })
        assertEquals(second, ResumePolicy.default(first, options, "tv.wave")?.program)
        assertTrue(ResumePolicy.choices(first, HomeContent(), emptyList(), emptySet()).isEmpty())
    }

    @Test fun hiddenViewingProgressIsNotResurfacedFromOtherProviders() {
        val hidden = HomeContent(watching = listOf(second), hiddenWatchingTitles = setOf(second.titleKey))
        assertEquals(listOf(first), ResumePolicy.choices(first, hidden, emptyList(), installed).map { it.program })
    }

    @Test fun translatedTitlesWithOneCanonicalIdAndYearHaveTheSamePreference() {
        val localized = second.copy(title = "Una historia de invierno")
        assertEquals(localized, ResumePolicy.default(first, choices(first, localized), localized.packageName)?.program)
        assertEquals(ResumePolicy.preferenceKey(first), ResumePolicy.preferenceKey(localized))
    }

    @Test fun selectedMovieUsesOnlyItsOwnInstalledAppWhenAllLinksFail() {
        val movie = first.copy(mediaType = "movie", intentUri = "file:///forbidden", detail = "Wave")
        val alternate = second.copy(mediaType = "movie", intentUri = "", detail = "Lens")
        val options = choices(movie, alternate)
        assertTrue(options.all { it.data == null })
        assertEquals(movie, ResumePolicy.default(movie, options, "tv.uninstalled")?.program)
        assertEquals(alternate, ResumePolicy.default(movie, options, "tv.lens")?.program)
    }
}
