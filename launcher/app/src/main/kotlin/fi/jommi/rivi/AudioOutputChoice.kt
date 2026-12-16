package fi.jommi.rivi

/** UI labels never infer an active route from Bluetooth power or a focused row. */
internal data class AudioOutputChoice(val selected:Boolean,val detail:String,val canSelect:Boolean=false) {
    companion object {
        fun describe(target:TvAudioOutput,audio:AudioOutputReport?,radio:Boolean?,working:Boolean):AudioOutputChoice {
            if(working)return AudioOutputChoice(false,"Checking output…")
            if(target==TvAudioOutput.BLUETOOTH && radio!=true) {
                return AudioOutputChoice(false,if(radio==false)"Turn Bluetooth on first" else "Check Bluetooth or manage devices")
            }
            if(audio?.output==target.label)return AudioOutputChoice(true,
                if(audio.muted==true)"Currently selected · muted" else "Currently selected")
            val inventory=audio?.inventory
            if(inventory!=null) {
                if(inventory.connected==null)return AudioOutputChoice(false,"Couldn’t verify devices")
                if(target !in inventory.connected)return AudioOutputChoice(false,when(target) {
                    TvAudioOutput.SPEAKERS->"Speakers unavailable"
                    TvAudioOutput.HDMI_ARC->"No ARC device detected"
                    TvAudioOutput.BLUETOOTH->"Connect headphones or a speaker"
                })
                if(target !in inventory.selectable)return AudioOutputChoice(false,"Use TV audio settings")
            }
            if(inventory==null) {
                if(target==TvAudioOutput.BLUETOOTH)return AudioOutputChoice(false,"Use a connected audio device")
                if(target==TvAudioOutput.HDMI_ARC || audio==null || audio==AudioOutputReport())
                    return AudioOutputChoice(false,"Couldn’t verify devices")
            }
            return AudioOutputChoice(false,when(target) {
                TvAudioOutput.SPEAKERS->"Built-in"
                TvAudioOutput.HDMI_ARC->"ARC device connected"
                TvAudioOutput.BLUETOOTH->"Audio device connected"
            },canSelect=true)
        }
    }
}
