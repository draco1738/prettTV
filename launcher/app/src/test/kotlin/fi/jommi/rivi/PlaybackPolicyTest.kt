package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class PlaybackPolicyTest {
    @Test fun timestampRefreshDoesNotReplaceBaseline() { assertEquals(100L,PlaybackPolicy.baseline(900,1000,100)) }
    @Test fun futureProviderClockIsCapped() { assertEquals(1000L,PlaybackPolicy.baseline(2000,1000,null)) }
    @Test fun missingTimestampIsNotInvented() { assertEquals(0L,PlaybackPolicy.baseline(-1,1000,null)) }
    @Test fun exactSeriesWithEpisodeMetadataMatches() { assertTrue(PlaybackPolicy.matches("The Night Agent","The Night Agent: S1 E4")) }
    @Test fun unrelatedAnimeDoesNotMatch() { assertFalse(PlaybackPolicy.matches("Re:ZERO","Solo Leveling")) }
    @Test fun missingMetadataDoesNotMatch() { assertFalse(PlaybackPolicy.matches("The Night Agent","")) }
    @Test fun partialTitleDoesNotMatch() { assertFalse(PlaybackPolicy.matches("The Night Agent","The Night")) }
    @Test fun arbitrarySuffixesCannotIdentifyASeriesFromItsTrailerOrSequel() {
        assertFalse(PlaybackPolicy.matches("The Bear","The Bear Trailer"))
        assertFalse(PlaybackPolicy.matches("First show","First show extended S2 E1"))
        assertTrue(PlaybackPolicy.matches("The Bear","The Bear: Season 2 Episode 4"))
        assertTrue(PlaybackPolicy.matches("The Bear","The Bear S2E4 · Honeydew"))
        assertEquals(PlaybackPolicy.episodeToken("The Bear","The Bear S2E4 · 8 min left"),
            PlaybackPolicy.episodeToken("The Bear","The Bear S2E4 · 7 min left"))
        assertNotEquals(PlaybackPolicy.episodeToken("The Bear","The Bear S2E4"),
            PlaybackPolicy.episodeToken("The Bear","The Bear S2E5"))
    }
    @Test fun unknownPositionNeverBecomesPlaybackThroughExtrapolation() {
        for(raw in listOf(-1L,-20_000L,Long.MIN_VALUE))assertNull(PlaybackObservation.positionAt(raw,1_000,21_000,1f))
        assertEquals(20_000L,PlaybackObservation.positionAt(0,1_000,21_000,1f))
        assertEquals(45_000L,PlaybackObservation.positionAt(45_000,0,61_000,1f))
        assertEquals(55_000L,PlaybackObservation.positionAt(45_000,1_000,21_000,0.5f))
    }
    @Test fun invalidClocksSpeedAndOverflowDoNotCreateProgress() {
        for(speed in listOf(0f,-1f,Float.NaN,Float.POSITIVE_INFINITY))
            assertNull(PlaybackObservation.positionAt(20_000,1_000,21_000,speed))
        assertNull(PlaybackObservation.positionAt(20_000,-1,21_000,1f))
        assertNull(PlaybackObservation.positionAt(20_000,21_001,21_000,1f))
        assertNull(PlaybackObservation.positionAt(Long.MAX_VALUE-1,1_000,21_000,1f))
    }
    @Test fun progressWindowRequiresMovementAndCoalescesRepeatedMetadataCallbacks() {
        val window=PlaybackWindow<String>()
        assertNull(window.observe("event",0,40_000))
        assertNull(window.observe("event",15_000,40_000))
        assertEquals(16_000L,window.observe("event",16_000,56_000))
        assertNull(window.observe("event",16_001,56_000))
        assertNull(window.observe("event",17_500,57_500))
        assertEquals(21_000L,window.observe("event",21_000,61_000))
        assertNull(window.observe("event",26_000,61_000))
    }
    @Test fun sessionEpisodePauseAndDiscontinuityCannotInheritAnEarlierStart() {
        val window=PlaybackWindow<String>()
        assertNull(window.observe("A:Title:E1",0,30_000))
        assertNull(window.observe("B:Title:E1",15_000,45_000))
        assertNull(window.observe("B:Title:E2",30_000,60_000))
        window.resetIf { it.startsWith("B:") }
        assertNull(window.observe("B:Title:E2",45_000,75_000))
        assertNull(window.observe("B:Title:E2",60_000,-1))
        assertNull(window.observe("B:Title:E2",75_000,90_000))
        window.resetIf { it.startsWith("A:") }
        assertEquals(15_000L,window.observe("B:Title:E2",90_000,105_000))
    }
}
