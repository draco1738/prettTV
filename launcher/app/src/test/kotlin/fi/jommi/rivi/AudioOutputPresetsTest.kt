package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class AudioOutputPresetsTest {
    private val store=mutableMapOf<AudioPreset,String>()
    private var paused=false
    private val all=TvAudioOutput.entries.toSet()
    private fun presets()=AudioOutputPresets(store::get,{ key,route -> store[key]=route.name;true },{ paused })
    private fun report(target:TvAudioOutput=TvAudioOutput.SPEAKERS,available:Set<TvAudioOutput> = all)=
        AudioOutputReport(target.label,false,AudioOutputInventory(available,available))

    @Test fun defaultsDoNotWriteOrInventATargetWhenDisconnected() {
        val presets=presets()
        val speakers=report(available=setOf(TvAudioOutput.SPEAKERS))
        val movies=presets.describe(AudioPreset.MOVIES,speakers,true,false)
        assertEquals(TvAudioOutput.HDMI_ARC,movies.output)
        assertFalse(movies.canApply)
        val headphones=presets.describe(AudioPreset.HEADPHONES,speakers,true,false)
        assertEquals(TvAudioOutput.BLUETOOTH,headphones.output)
        assertFalse(headphones.canApply)
        val gaming=presets.describe(AudioPreset.GAMING,speakers,true,false)
        assertEquals(TvAudioOutput.SPEAKERS,gaming.output)
        assertTrue(gaming.current);assertFalse(gaming.canApply)
        assertTrue(store.isEmpty())
    }
    @Test fun eachPresetCanRememberEachVerifiedTypeWithoutChangingOtherMappings() {
        for(key in AudioPreset.entries)for(target in all) {
            store.clear()
            val audio=report(target)
            assertTrue(presets().remember(key,audio,true,false).contains("saved"))
            assertEquals(mapOf(key to target.name),store)
            val current=presets().describe(key,audio,true,false)
            assertTrue(current.current);assertFalse(current.canApply)
            val different=report(all.first { it!=target })
            val next=presets().describe(key,different,true,false)
            assertEquals(target,next.output);assertTrue(next.canApply)
        }
    }
    @Test fun invalidOrStaleSelectionNeverOverwritesTheSavedRoute() {
        store[AudioPreset.GAMING]=TvAudioOutput.HDMI_ARC.name
        val presets=presets()
        for(audio in listOf(null,AudioOutputReport(),AudioOutputReport("TV speakers + HDMI ARC"),
            AudioOutputReport("USB audio"),AudioOutputReport("TV speakers"),
            report(available=emptySet()),AudioOutputReport("TV speakers",true,AudioOutputInventory(all,emptySet())))) {
            presets.remember(AudioPreset.GAMING,audio,true,false)
        }
        presets.remember(AudioPreset.GAMING,report(TvAudioOutput.BLUETOOTH),false,false)
        presets.remember(AudioPreset.GAMING,report(),null,false)
        presets.remember(AudioPreset.GAMING,report(),true,true)
        assertEquals(TvAudioOutput.HDMI_ARC.name,store[AudioPreset.GAMING])
    }
    @Test fun readyOutputRequiresVerifiedRadioAndAnAvailableTarget() {
        val presets=presets()
        assertTrue(presets.describe(AudioPreset.HEADPHONES,report(),true,false).canApply)
        assertFalse(presets.describe(AudioPreset.HEADPHONES,report(),false,false).canApply)
        assertFalse(presets.describe(AudioPreset.HEADPHONES,report(),null,false).canApply)
        assertFalse(presets.describe(AudioPreset.MOVIES,report(),true,true).canApply)
        assertFalse(presets.describe(AudioPreset.GAMING,AudioOutputReport("HDMI ARC"),true,false).canApply)
        assertTrue(presets.describe(AudioPreset.MOVIES,report(),false,false).canApply)
    }
    @Test fun guestAndSafeModesBlockReadingPersonalOverridesSwitchingAndSaving() {
        store[AudioPreset.HEADPHONES]=TvAudioOutput.HDMI_ARC.name
        paused=true
        val presets=presets()
        val blocked=presets.describe(AudioPreset.HEADPHONES,report(),true,false)
        assertFalse(blocked.canApply);assertEquals(TvAudioOutput.BLUETOOTH,blocked.output)
        presets.remember(AudioPreset.HEADPHONES,report(),true,false)
        paused=false
        assertEquals(TvAudioOutput.HDMI_ARC,presets.describe(AudioPreset.HEADPHONES,report(),true,false).output)
    }
    @Test fun failedWriteAndUnknownStoredValueDoNotClaimASave() {
        val presets=AudioOutputPresets({ "unrecognized" },{ _,_ -> false },{ false })
        assertEquals(TvAudioOutput.SPEAKERS,presets.describe(AudioPreset.GAMING,report(),true,false).output)
        assertTrue(presets.remember(AudioPreset.GAMING,report(),true,false).contains("Couldn’t save"))
    }
}
