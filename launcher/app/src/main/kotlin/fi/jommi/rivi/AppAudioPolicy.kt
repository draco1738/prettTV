package fi.jommi.rivi

/** An output rule never implies permission to power on the radio or use a fallback device. */
internal object AppAudioPolicy {
    fun target(saved: String?, paused: Boolean): TvAudioOutput? =
        if (paused || saved == null) null else TvAudioOutput.entries.firstOrNull { it.name == saved }

    fun verified(target: TvAudioOutput, result: BluetoothControlResult, report: AudioOutputReport?): Boolean {
        if (result.cancelled || result.confirmedOutput != target || report?.output != target.label) return false
        if (target == TvAudioOutput.BLUETOOTH && result.enabled != true) return false
        val inventory = report.inventory ?: return false
        return inventory.connected?.contains(target) == true && target in inventory.selectable
    }
}
