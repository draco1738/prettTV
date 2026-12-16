package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class HomeReturnPolicyTest {
    private val mib=1024*1024
    private val program=Program("id","Example","","provider-wide","p","app",posterArt="provider-poster")
    private val display=PresentationArtwork(poster="verified-poster",backdrop="verified-wide")

    @Test fun sameBitmapOnlyConsumesBudgetOnce() {
        val budget=HomeArtBudget<String>(32L*mib)
        budget.offer("feature",mib)
        budget.offer("feature",mib)
        budget.offer("logo",mib)
        budget.offer("extra",1)
        assertEquals(setOf("feature","logo"),budget.contents())
    }
    @Test fun largeHeapsStillHaveAnAbsoluteCap() {
        val budget=HomeArtBudget<String>(Long.MAX_VALUE)
        budget.offer("oversize",6*mib+1)
        budget.offer("unknown",-1)
        budget.offer("empty",0)
        budget.offer("fits",6*mib)
        assertEquals(setOf("fits"),budget.contents())
    }
    @Test fun lowMemoryDeviceNeverExceedsOneSixteenthOfHeap() {
        val budget=HomeArtBudget<String>(16L*mib)
        budget.offer("large",mib+1)
        budget.offer("small",mib)
        assertEquals(setOf("small"),budget.contents())
    }
    @Test fun balancedDiscoverUsesAndRecognizesLandscapeInsteadOfPortrait() {
        val url=HomeArtwork.source(true,"next-1",program,display)
        assertEquals("verified-wide",url)
        assertTrue(HomeArtwork.enriched(url,display))
        assertEquals(url,HomeArtwork.source(true,"feature",program,display))
    }
    @Test fun missingWideImageUsesProviderThenPortraitForDiscoverOnly() {
        val onlyPoster=display.copy(backdrop="")
        val withoutArt=program.copy(art="")
        val url=HomeArtwork.source(true,"next-2",program,onlyPoster)
        assertEquals("provider-wide",url)
        assertFalse(HomeArtwork.enriched(url,onlyPoster))
        assertEquals("verified-poster",HomeArtwork.source(true,"next-2",withoutArt,onlyPoster))
        assertEquals("provider-poster",HomeArtwork.source(true,"next-0",withoutArt,null))
        assertEquals("",HomeArtwork.source(true,"feature",withoutArt,onlyPoster))
        assertFalse(HomeArtwork.enriched("",onlyPoster))
    }
    @Test fun ordinaryRowsAndOtherLayoutsKeepProviderSource() {
        assertEquals(program.art,HomeArtwork.source(false,"next-1",program,display))
        assertEquals(program.art,HomeArtwork.source(true,"shows",program,display))
        assertEquals("",HomeArtwork.source(true,"feature",null,display))
    }
    @Test fun searchCanRestoreBeyondTheFirstPageAndFallsBackWhenMissing() {
        assertEquals(60,SearchPage.limit(-1))
        assertEquals(60,SearchPage.limit(59))
        assertEquals(120,SearchPage.limit(60))
        assertEquals(180,SearchPage.limit(120))
    }
    @Test fun dashboardNeverInventsSamplesOrCountsInvalidTimings() {
        val times=HomeTimings()
        times.record(-1)
        times.record(Long.MAX_VALUE)
        assertEquals("No samples yet",times.snapshot().label())
        times.record(0)
        assertEquals(HomeTimings.Stats(1,0,0,0),times.snapshot())
    }
    @Test fun boundedWindowDropsTheOldestInsteadOfSortingInPlace() {
        val times=HomeTimings(4)
        listOf(70L,20L,50L,10L).forEach(times::record)
        assertEquals(HomeTimings.Stats(4,20,70,2),times.snapshot())
        times.record(15)
        assertEquals(HomeTimings.Stats(4,15,50,1),times.snapshot())
    }
    @Test fun nearestRank95thPercentileUsesRecentSamples() {
        val times=HomeTimings(100)
        (0L..200L).forEach(times::record)
        assertEquals(HomeTimings.Stats(100,150,195,100),times.snapshot())
    }
}
