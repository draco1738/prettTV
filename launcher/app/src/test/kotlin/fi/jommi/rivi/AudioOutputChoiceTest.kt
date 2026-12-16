package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class AudioOutputChoiceTest {
    @Test fun speakerFallbackRequiresBothAnExactNullDescriptorAndAnAndroidSpeaker() {
        val nulls="TclAudioDevicesUtils Info:\r\n    Speaker: null\r\n    Arc: null\r\n    Bluetooth: null\r\n"
        val all=TvAudioOutput.entries.toSet()
        assertEquals(setOf(TvAudioOutput.SPEAKERS),AudioOutputInventory.inspect(nulls,all,true).selectable)
        assertTrue(AudioOutputInventory.inspect(nulls,all-TvAudioOutput.SPEAKERS,true).selectable.isEmpty())
        assertTrue(AudioOutputInventory.inspect(nulls,all,false).selectable.isEmpty())
        for(value in listOf("",nulls+nulls,nulls+"    Speaker: null\n",nulls.replace("Speaker: null","Speaker: unknown"),
            nulls.replace("Speaker: null","Speaker: AudioDeviceAttributes: role:input type:speaker addr:tcl:"),
            nulls.replace("Speaker: null","Speaker: AudioDeviceAttributes: role:output type:speaker type:hdmi_arc"))) {
            assertTrue(AudioOutputInventory.inspect(value,all,true).selectable.isEmpty())
        }
    }
    @Test fun outputActionsDescribeTheDifferencesBetweenConnectedSelectedAndUnavailable() {
        val ports=setOf(TvAudioOutput.SPEAKERS,TvAudioOutput.BLUETOOTH)
        val audio=AudioOutputReport("TV speakers",false,AudioOutputInventory(ports,ports))
        fun choice(target:TvAudioOutput)=AudioOutputChoice.describe(target,audio,true,false)
        assertTrue(choice(TvAudioOutput.SPEAKERS).selected)
        assertFalse(choice(TvAudioOutput.SPEAKERS).canSelect)
        assertTrue(choice(TvAudioOutput.BLUETOOTH).canSelect)
        assertFalse(choice(TvAudioOutput.BLUETOOTH).selected)
        assertFalse(choice(TvAudioOutput.HDMI_ARC).canSelect)
        assertEquals("No ARC device detected",choice(TvAudioOutput.HDMI_ARC).detail)
        assertFalse(AudioOutputChoice.describe(TvAudioOutput.BLUETOOTH,audio,false,false).canSelect)
        val unknown=AudioOutputReport(inventory=AudioOutputInventory(null,emptySet()))
        for(target in TvAudioOutput.entries)assertFalse(AudioOutputChoice.describe(target,unknown,true,false).canSelect)
    }
    @Test fun arcRequiresMatchingVendorModeEvenWhenAndroidStillReportsArc() {
        val dump="- STREAM_MUSIC:\n  Devices: hdmi_arc(40000)\nTclDevModeManager Info:\n  mCurrentDevMode:1\n"
        assertEquals(AudioOutputReport(),AudioOutputReport.parse(dump))
        assertEquals("HDMI ARC",AudioOutputReport.parse(dump.replace(":1\n",":16\n")).output)
    }
    @Test fun bluetoothPowerDoesNotSelectBluetoothAudio() {
        val report=AudioOutputReport("HDMI ARC",false)
        assertTrue(AudioOutputChoice.describe(TvAudioOutput.HDMI_ARC,report,true,false).selected)
        assertFalse(AudioOutputChoice.describe(TvAudioOutput.BLUETOOTH,report,true,false).selected)
        assertFalse(AudioOutputChoice.describe(TvAudioOutput.SPEAKERS,report,true,false).selected)
    }
    @Test fun unknownConflictingOrCombinedRoutesNeverAcquireAFalseCheckmark() {
        for(report in listOf(null,AudioOutputReport(),AudioOutputReport("TV speakers + HDMI ARC")))
            for(target in TvAudioOutput.entries)assertFalse(AudioOutputChoice.describe(target,report,true,false).selected)
    }
    @Test fun checkingDoesNotPresentThePreviousRouteAsCurrent() {
        val choice=AudioOutputChoice.describe(TvAudioOutput.SPEAKERS,AudioOutputReport("TV speakers"),true,true)
        assertFalse(choice.selected);assertEquals("Checking output…",choice.detail)
    }
    @Test fun mutedRouteIsStillSelectedWithoutClaimingItIsPlaying() {
        val choice=AudioOutputChoice.describe(TvAudioOutput.SPEAKERS,AudioOutputReport("TV speakers",true),false,false)
        assertTrue(choice.selected);assertEquals("Currently selected · muted",choice.detail)
    }
    @Test fun bluetoothOffExplainsTheRequiredNextStep() {
        assertEquals("Turn Bluetooth on first",AudioOutputChoice.describe(TvAudioOutput.BLUETOOTH,AudioOutputReport("TV speakers"),false,false).detail)
    }
    @Test fun bluetoothOnDoesNotClaimPairedOrConnectedHeadphones() {
        assertEquals("Use a connected audio device",AudioOutputChoice.describe(TvAudioOutput.BLUETOOTH,null,true,false).detail)
        assertEquals("Check Bluetooth or manage devices",AudioOutputChoice.describe(TvAudioOutput.BLUETOOTH,null,null,false).detail)
    }
}
