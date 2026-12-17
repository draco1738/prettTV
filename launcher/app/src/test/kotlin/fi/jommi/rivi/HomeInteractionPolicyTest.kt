package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class HomeInteractionPolicyTest {
    @Test fun firstPressIsImmediateAndBounceDoesNotCount() {
        val home = DoubleHome()
        assertFalse(home.press(1000))
        assertFalse(home.press(1030))
        assertTrue(home.press(1280))
        assertFalse(home.press(1430))
        assertFalse(home.press(1980))
        home.reset()
        assertFalse(home.press(2100))
    }
    @Test fun timeBoundariesAndClockReset() {
        val home = DoubleHome()
        assertFalse(home.press(500))
        assertTrue(home.press(980))
        assertFalse(home.press(1100))
        assertFalse(home.press(100))
        assertTrue(home.press(175))
    }
    @Test fun recentListNeverRevealsHiddenOrRemovedApps() {
        val history = (1..10).associate { "app$it" to it.toLong() }
        assertEquals(listOf("app8","app7","app6","app5","app4","app3"),
            RecentApps.keys(history, history.keys - "app9", setOf("app10")))
        assertTrue(RecentApps.keys(history, emptySet(), emptySet()).isEmpty())
    }
    private val ep = Program("x","Series","App · S2 E3 · The finale","image","package","App",
        "open", mediaType="series",posterArt="poster",summary="surprise")
    @Test fun spoilerGuardKeepsPlayableDestinationAndEpisodeNumber() {
        val masked = SpoilerPolicy.display(ep,true)
        assertEquals("S2 E3 · Spoilers hidden",masked.detail)
        assertEquals("",masked.summary+masked.art+masked.posterArt)
        assertEquals("open",masked.intentUri)
        assertSame(ep,SpoilerPolicy.display(ep,false))
        assertFalse(SpoilerPolicy.masked(ep.copy(position=18,duration=54),true))
        assertTrue(SpoilerPolicy.masked(ep.copy(position=-1,duration=54),true))
        assertFalse(SpoilerPolicy.masked(ep.copy(position=54,duration=54),true))
    }
    @Test fun alertsProtectedEvenWithoutNumericMetadataButOrdinaryTitlesRemainVisible() {
        assertTrue(SpoilerPolicy.masked(ep.copy(id="episode-alert:84",detail="New episode"),true))
        assertFalse(SpoilerPolicy.masked(ep.copy(detail="Season 1"),true))
        assertFalse(SpoilerPolicy.masked(ep.copy(mediaType="movie"),true))
        assertFalse(SpoilerPolicy.masked(ep.copy(liveSports=true),true))
        assertFalse(SpoilerPolicy.masked(null,true))
    }
}
