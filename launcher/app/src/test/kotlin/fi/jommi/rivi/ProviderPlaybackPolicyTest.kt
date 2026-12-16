package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class ProviderPlaybackPolicyTest {
    private val original=Program("p:1","Show","Service · S1 E1 · 9 min left","art","service","Service",
        position=60_000,duration=600_000,watchingSource=true,engagedAt=100,mediaType="series")
    @Test fun initialImportDoesNotInventObservationTime() { assertFalse(ProviderPlaybackPolicy.changed(null,original)) }
    @Test fun unrelatedRecommendationsAndWatchlistRowsAreNotPlayback() {
        fun preview(channel:String,pos:Long=0L)=ProviderPlaybackPolicy.viewingRow("preview_program",0,channel,pos,600_000)
        assertFalse(preview("Worth watching"));assertFalse(preview("Watch now",1_000))
        assertTrue(preview("Continue watching"));assertTrue(preview("Resume playback"))
        assertTrue(preview("My movies",80_000))
        fun next(type:Long,pos:Long=0L)=ProviderPlaybackPolicy.viewingRow("watch_next_program",type,"",pos,600_000)
        assertTrue(next(0));assertFalse(next(1));assertFalse(next(2));assertFalse(next(3,60_000))
    }
    @Test fun feedSubstitutionsCannotBeComparedAsProgress() {
        val direct=original.copy(id="watch_next_program:1")
        val mirror=direct.copy(id="preview_program:1",position=140_000,engagedAt=1_000)
        assertFalse(ProviderPlaybackPolicy.changed(direct,mirror))
        assertFalse(ProviderPlaybackPolicy.changed(mirror,direct))
        assertTrue(ProviderPlaybackPolicy.changed(direct,direct.copy(id="watch_next_program:42",position=80_000)))
        assertFalse(ProviderPlaybackPolicy.changed(original,original.copy(watchingSource=false,position=90_000)))
        assertFalse(ProviderPlaybackPolicy.changed(original,original.copy(liveSports=true,position=90_000)))
        assertFalse(ProviderPlaybackPolicy.changed(original.copy(imdbId="tt1234567"),original.copy(imdbId="tt7654321",position=90_000)))
    }
    @Test fun authoritativeProgressBeatsMirroredRowsWithoutBiasingOtherServices() {
        val direct=original.copy(id="watch_next_program:1")
        val mirror=direct.copy(id="preview_program:2",position=140_000,engagedAt=1_000)
        val other=original.copy(packageName="other",engagedAt=101)
        val filtered=listOf(original.copy(title="Trailer",catalog=true),original.copy(title="Marketing",watchingSource=false),
            original.copy(title="Match",liveSports=true),original.copy(packageName="hidden"),original.copy(packageName="removed"))
        fun select(rows:List<Program>)=ProviderPlaybackPolicy.candidates(rows+filtered,setOf("service","other","hidden"),setOf("hidden"))
        assertEquals(listOf(other,direct),select(listOf(mirror,direct,other)))
        assertEquals(listOf(other,direct),select(listOf(other,direct,mirror)))
        assertEquals(listOf(mirror,other),select(listOf(direct.copy(position=0),mirror,other)))
    }
    @Test fun validProgressAdvanceCounts() { assertTrue(ProviderPlaybackPolicy.changed(original,original.copy(position=61_000))) }
    @Test fun validSeekBackCounts() { assertTrue(ProviderPlaybackPolicy.changed(original,original.copy(position=30_000))) }
    @Test fun timestampArtworkDescriptionAndDurationAloneDoNotCount() {
        assertFalse(ProviderPlaybackPolicy.changed(original,original.copy(engagedAt=999,art="new",summary="Changed",duration=700_000)))
        assertFalse(ProviderPlaybackPolicy.changed(original,original.copy(detail="Service · S1 E1 · Different description")))
    }
    @Test fun explicitEpisodeChangeWithProgressCounts() { assertTrue(ProviderPlaybackPolicy.changed(original,original.copy(detail="Service · S1 E2 · 9 min left"))) }
    @Test fun suppliedEpisodeTokenMustHaveKnownFormatterAndBothSides() {
        assertFalse(ProviderPlaybackPolicy.changed(original,original.copy(detail="A title mentioning S1 E2")))
        assertFalse(ProviderPlaybackPolicy.changed(original.copy(detail="Service"),original.copy(detail="Service · S1 E2")))
    }
    @Test fun zeroPositionNextEpisodeDoesNotCount() { assertFalse(ProviderPlaybackPolicy.changed(original,original.copy(detail="Service · S1 E2",position=0))) }
    @Test fun invalidShortOrOutOfRangeProgressDoesNotCount() {
        for(p in listOf(original.copy(position=1),original.copy(position=700_000),original.copy(duration=100_000),original.copy(catalog=true)))
            assertFalse(ProviderPlaybackPolicy.changed(original,p))
    }
    @Test fun unchangedRawSampleNeverRepeatsAnObservation() { assertFalse(ProviderPlaybackPolicy.changed(original,original.copy())) }
    @Test fun subsecondSamplesAccumulateAgainstTheRetainedAnchor() {
        val recent=original.copy(position=60_750)
        assertFalse(ProviderPlaybackPolicy.changed(original,recent))
        assertTrue(ProviderPlaybackPolicy.changed(recent,original.copy(position=61_000),original))
    }
    @Test fun unrelatedProviderOrTitleCannotShareAnAnchor() {
        assertFalse(ProviderPlaybackPolicy.changed(original,original.copy(packageName="other",position=100_000)))
        assertFalse(ProviderPlaybackPolicy.changed(original,original.copy(title="Different",position=100_000)))
    }
    @Test fun observationClockIsMonotonicAcrossClockRollbackAndSameMillisecond() {
        assertEquals(501L,ProviderPlaybackPolicy.nextObservedAt(100,500))
        assertEquals(501L,ProviderPlaybackPolicy.nextObservedAt(500,500))
        assertEquals(900L,ProviderPlaybackPolicy.nextObservedAt(900,500))
        assertEquals(Long.MAX_VALUE,ProviderPlaybackPolicy.nextObservedAt(100,Long.MAX_VALUE))
    }
    @Test fun laterNewTitleCanKeepACredibleFreshProviderTimestamp() {
        assertEquals(150L,ProviderPlaybackPolicy.lateBaseline(original.copy(engagedAt=150),100,200,false))
    }
    @Test fun initialImportsBackfillsUnknownFutureAndZeroProgressDoNotReceiveLatePromotion() {
        assertNull(ProviderPlaybackPolicy.lateBaseline(original.copy(engagedAt=150),100,200,true))
        for(p in listOf(original.copy(engagedAt=0),original.copy(engagedAt=50),original.copy(engagedAt=250),original.copy(engagedAt=150,position=0)))
            assertNull(ProviderPlaybackPolicy.lateBaseline(p,100,200,false))
    }
}
