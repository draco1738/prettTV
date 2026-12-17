package fi.jommi.rivi

/** A preset remembers a route type on this TV. It never stores device identities or sound settings. */
internal enum class AudioPreset(val title:String,val defaultOutput:TvAudioOutput) {
    HEADPHONES("Headphones",TvAudioOutput.BLUETOOTH),
    MOVIES("Movies",TvAudioOutput.HDMI_ARC),
    GAMING("Gaming",TvAudioOutput.SPEAKERS),
}

internal class AudioOutputPresets(
    private val read:(AudioPreset)->String?,
    private val write:(AudioPreset,TvAudioOutput)->Boolean,
    private val paused:()->Boolean,
) {
    data class Choice(val output:TvAudioOutput,val detail:String,val canApply:Boolean=false,val current:Boolean=false)

    fun describe(preset:AudioPreset,audio:AudioOutputReport?,radio:Boolean?,working:Boolean):Choice {
        if(paused())return Choice(preset.defaultOutput,"Presets are paused")
        val saved=read(preset)
        val target=TvAudioOutput.entries.firstOrNull { it.name==saved } ?: preset.defaultOutput
        val route=AudioOutputChoice.describe(target,audio,radio,working)
        if(working || radio==null)return Choice(target,if(working)"Checking output…" else "Check audio devices first")
        if(route.selected)return Choice(target,route.detail,current=true)
        if(!route.canSelect)return Choice(target,route.detail)
        // The direct control verifies the live route again before dispatch. Never substitute
        // another output if a mapping is unavailable, even when Bluetooth is powered on.
        if(audio?.inventory?.selectable?.contains(target)!=true)return Choice(target,"Couldn’t verify devices")
        return Choice(target,route.detail,canApply=true)
    }

    fun remember(preset:AudioPreset,audio:AudioOutputReport?,radio:Boolean?,working:Boolean):String {
        if(paused())return "Presets are paused"
        if(working || radio==null)return "Wait for audio verification"
        val target=TvAudioOutput.entries.singleOrNull {
            audio?.inventory?.selectable?.contains(it)==true &&
                AudioOutputChoice.describe(it,audio,radio,false).selected
        } ?: return "Choose a verified output above first"
        if(!write(preset,target))return "Couldn’t save this preset. Try again."
        return "${preset.title} saved · ${target.label}"
    }
}
