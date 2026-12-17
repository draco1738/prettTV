package fi.jommi.rivi

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** Real stores and serialization, with an in-memory mode boundary. No device or account data. */
class PersonalHomeTest {
    private var epoch=0L
    private var paused=false
    private val state=HistoryPreferences()
    private val playback=HistoryPreferences()
    private val checkpoint=HistoryPreferences()
    private val gate=HomePrivacyGate(Any(),{ epoch },{ paused },checkpoint)
    private val personal=PersonalizationStore(state,playback,gate)
    private val history=PlaybackHistory(playback,gate,personal)
    private val a=Program("watch_next_program:10","First show","Service · S1 E1","art","service.one","Service",
        position=60_000,duration=600_000,engagedAt=100,mediaType="series",watchingSource=true)
    private val b=a.copy(id="preview_program:2",title="Second show",packageName="service.two",engagedAt=200)
    private val rows=listOf(b,a)
    private fun pause() { paused=true;epoch++ }
    private fun resume() { paused=false;epoch++ }

    @Test fun localEvidenceOnlyAndManualChoicesCannotManufacturePlaybackOrChangeChronology() {
        assertEquals(rows,history.merge(rows))
        assertTrue(personal.setPersonalHomeEnabled(true))
        assertTrue(history.merge(rows).isEmpty())
        assertTrue(history.merge(listOf(b.copy(position=100_000),a)).isEmpty())
        assertFalse(personal.isMine(b))
        assertNull(personal.filterHome(HomeContent(watching=rows,suggestions=listOf(b))).feature)
        assertTrue(history.observe(a,80_000,600_000,42))
        assertTrue(personal.isMine(a))
        assertFalse(personal.isMine(a.copy(packageName=b.packageName)))
        val provider=listOf(b.copy(position=100_000),a)
        val confirmed=history.merge(provider).single()
        val before=playback.all
        assertTrue(personal.setOwnership(b,TitleOwnership.MINE))
        assertEquals(before,playback.all)
        val merged=history.merge(provider)
        assertEquals(listOf(a.title,b.title),merged.map { it.title })
        assertEquals(confirmed.engagedAt,merged.first().engagedAt)
        assertEquals(listOf(a.title),history.merge(provider,mode=ViewingHistoryMode.THIS_TV_ONLY).map { it.title })
        assertNotNull(personal.undo())
        assertEquals(TitleOwnership.AUTO,personal.ownership(b))
        assertTrue(personal.undo()!=null)
        assertFalse(personal.personalHomeEnabled())
    }

    @Test fun exclusionSurvivesProviderChangesAndRestartDoesNotDeleteWatchlistAndIsReversible() {
        history.merge(rows)
        assertTrue(personal.save(a,1))
        assertTrue(history.confirm(a,eventAt=2))
        assertTrue(personal.setOwnership(a,TitleOwnership.NOT_MINE))
        val other=a.copy(packageName=b.packageName,title="  First   SHOW ")
        assertEquals(TitleOwnership.NOT_MINE,personal.ownership(other))
        assertFalse(personal.isMine(a))
        assertFalse(history.observe(a,120_000,600_000,3))
        assertNull(history.match(a.packageName,listOf(a.title)))
        assertEquals(0,personal.consumePlaybackHistory(rows))
        assertTrue(personal.watchlist().isEmpty())
        assertEquals(listOf(b.title),history.merge(rows).map { it.title })
        val restored=PersonalizationStore(state,playback,gate)
        val excluded=restored.excludedTitles().single()
        assertEquals(a.title,excluded.second)
        assertTrue(restored.resetOwnership(excluded.first))
        assertEquals(a.title,restored.watchlist().single().title)
        assertTrue(restored.isMine(a))
        assertNotNull(restored.undo())
        assertEquals(TitleOwnership.NOT_MINE,personal.ownership(a))
    }

    @Test fun exclusionsApplyToPreviouslyDeliveredRowsAndDoNotChangeIndependentHideChoices() {
        val snapshot=HomeContent(watching=rows,suggestions=rows,discover=rows,trending=rows,newReleases=rows,
            hiddenHeroTitles=setOf(b.titleKey),hiddenWatchingTitles=setOf(a.titleKey))
        personal.setOwnership(a,TitleOwnership.NOT_MINE)
        val filtered=personal.filterHome(snapshot)
        assertNull(filtered.feature)
        assertEquals(listOf(b),filtered.visibleWatching)
        assertEquals(snapshot.hiddenHeroTitles,filtered.hiddenHeroTitles)
        assertEquals(snapshot.hiddenWatchingTitles,filtered.hiddenWatchingTitles)
        for(list in listOf(filtered.suggestions,filtered.discover,filtered.trending,filtered.newReleases))
            assertEquals(listOf(b),list)
        personal.undo()
        assertEquals(snapshot,personal.filterHome(snapshot))
    }

    @Test fun privateModesHideAndFreezeOwnerDataAndBlockDelayedWorkAfterReturningToOwner() {
        history.merge(rows);personal.save(a,1);history.confirm(a,eventAt=10)
        val previous=epoch
        val before=state.all to playback.all
        pause()
        assertFalse(personal.canUndo())
        assertTrue(personal.watchlist().isEmpty())
        assertEquals(HomeContent(),personal.filterHome(HomeContent(watching=rows,suggestions=rows)))
        assertFalse(personal.setOwnership(a,TitleOwnership.MINE))
        assertFalse(personal.setPersonalHomeEnabled(true))
        assertFalse(personal.save(b))
        assertFalse(personal.removeSaved(a))
        assertEquals(0,personal.consumePlaybackHistory(rows))
        assertEquals(0,personal.consumeConfirmedPlayback(a,11))
        assertFalse(personal.importJson("{}"))
        assertTrue(history.merge(rows).isEmpty())
        assertNull(history.match(a.packageName,listOf(a.title)))
        assertFalse(history.confirm(b))
        assertFalse(history.observe(b,100_000))
        assertEquals(before,state.all to playback.all)
        resume()
        assertFalse(history.confirm(b,modeGeneration=previous))
        assertFalse(PlaybackObservation.record(history,b,15_000,100_000,600_000,{ 20 },modeGeneration=previous))
        assertTrue(history.merge(rows,modeGeneration=previous).isEmpty())
        assertEquals(0,personal.consumePlaybackHistory(rows,modeGeneration=previous))
        assertEquals(before,state.all to playback.all)
        assertEquals(listOf(a),personal.watchlist())
        assertFalse(personal.canUndo())
        assertEquals(1,personal.consumePlaybackHistory(rows))
    }

    @Test fun completeModeRoundTripBetweenValidationAndCommitRevokesPublication() {
        val old=gate.generation
        assertTrue(gate.allowed(old))
        pause();resume()
        assertFalse(gate.publish(old) { fail("Queued owner publication crossed private mode") })
        assertTrue(gate.publish(epoch) { })
        val before=playback.all
        assertFalse(PlaybackObservation.record(history,a,15_000,60_000,600_000,
            eventAt={ pause();resume();200L }))
        assertEquals(before,playback.all)
    }

    @Test fun privateSharedRowsAreRebaselinedOnceWithoutSavingTheirTitlesOrAdvancingOwnerProgress() {
        val first=history.merge(listOf(a)).single()
        pause();resume()
        val during=listOf(b,a.copy(position=320_000,detail="Service · S2 E5",engagedAt=900))
        val restored=history.merge(during).single()
        assertEquals(first.position,restored.position)
        assertEquals(first.detail,restored.detail)
        assertEquals(first.engagedAt,restored.engagedAt)
        assertFalse(playback.all.toString().contains(b.title))
        assertFalse(checkpoint.all.toString().contains(b.title))
        val again=PlaybackHistory(playback,gate,personal)
        assertEquals(first.engagedAt,again.merge(during.map { it.copy(engagedAt=1_500) }).single().engagedAt)
        assertEquals(b.title,again.merge(listOf(b.copy(position=100_000,engagedAt=1_600),during.last())).first().title)
    }

    @Test fun cachedRowsCannotExhaustTheFirstLiveReadBarrier() {
        history.merge(listOf(a))
        pause();resume()
        val snapshot=listOf(a,b)
        assertEquals(a.title,history.merge(snapshot,cachedFeeds=setOf("preview_program")).single().title)
        assertEquals(a.title,history.merge(snapshot).single().title)
        assertEquals(a.title,history.merge(snapshot).single().title)
        assertTrue(personal.setOwnership(b,TitleOwnership.MINE))
        assertEquals(2,history.merge(snapshot).size)
    }

    @Test fun ownershipAndOptInArePortableButPrivateModeTokensAreNot() {
        personal.setPersonalHomeEnabled(true)
        personal.setOwnership(a,TitleOwnership.NOT_MINE)
        val export=personal.exportJson()
        val restored=PersonalizationStore(HistoryPreferences(),HistoryPreferences())
        assertTrue(restored.importJson(export))
        assertTrue(restored.personalHomeEnabled())
        assertEquals(TitleOwnership.NOT_MINE,restored.ownership(a))
        val broken=JSONObject(export).put("personalHome","yes")
        assertFalse(restored.importJson(broken.toString()))
        val wrong=JSONObject(export)
        wrong.getJSONObject("ownership").getJSONObject(a.titleKey).put("choice","UNRECOGNIZED")
        assertFalse(restored.importJson(wrong.toString()))
        assertEquals(TitleOwnership.NOT_MINE,restored.ownership(a))
        assertTrue(restored.importJson("""{"version":1}"""))
        assertFalse(restored.personalHomeEnabled())
        assertEquals(TitleOwnership.AUTO,restored.ownership(a))
    }

    @Test fun localSearchReadsOnlyConfirmedSnapshotsAndRejectsStaleOrPrivateRequests() {
        val ownerEpoch=epoch
        val settings=SettingsBackupGuard.generation
        fun search()=history.searchHistory(ownerEpoch,settings)
        history.merge(rows)
        personal.setOwnership(b,TitleOwnership.MINE)
        assertTrue(search().isEmpty())
        history.observe(a.copy(intentUri="shared://episode/37"),90_000,600_000,1)
        history.confirm(b,eventAt=2)
        history.merge(emptyList())
        val before=playback.all
        assertEquals(listOf(b.title,a.title),search().map { it.title })
        assertEquals("",search().last().intentUri)
        assertEquals(before,playback.all)
        personal.setOwnership(b,TitleOwnership.NOT_MINE)
        assertEquals(a.title,search().single().title)
        assertTrue(history.searchHistory(epoch,settings-1).isEmpty())
        pause()
        assertTrue(history.searchHistory(epoch,settings).isEmpty())
        resume()
        assertTrue(search().isEmpty())
    }
}
