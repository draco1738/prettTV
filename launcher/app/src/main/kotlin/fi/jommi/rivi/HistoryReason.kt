package fi.jommi.rivi

/** Describe only the evidence that agrees with this displayed item's ranking timestamp. */
internal data class HistoryReason(val explanation: String, val timestamp: Long? = null) {
    companion object {
        fun forItem(p: Program, local: Long, provider: Long, baseline: Long, localOnly: Boolean, now: Long): HistoryReason {
            val time = p.engagedAt.takeIf { it in 1..now }
            return when {
                p.catalog -> HistoryReason("A recommendation from the catalog. There is no playback claim for this card.")
                time == null -> HistoryReason("This service supplied a title without a reliable viewing time.")
                time == local -> HistoryReason("Playback or a manual confirmation on this TV moved this title up.", time)
                localOnly -> HistoryReason("Only activity on this TV is included. A matching time is unavailable.")
                time == provider -> HistoryReason("The service reported a progress or episode change. It may come from a shared profile.", time)
                time == baseline -> HistoryReason("This title came from the service’s existing history. The time may reflect an import.", time)
                else -> HistoryReason("The service supplied this title. Its last viewing time could not be confirmed.")
            }
        }
    }
}
