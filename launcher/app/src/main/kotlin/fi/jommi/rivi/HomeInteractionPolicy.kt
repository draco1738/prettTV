package fi.jommi.rivi

/** Observe delivered Home intents only. Single presses never wait for a timer. */
internal class DoubleHome {
    private var previous: Long? = null
    fun reset() { previous = null }
    fun press(now: Long): Boolean {
        val delta = previous?.let { now - it }
        if (delta != null && delta in 0L..74L) return false // duplicate delivery
        if (delta != null && delta in 75L..480L) {
            reset()
            return true
        }
        previous = now
        return false
    }
}

internal object RecentApps {
    fun keys(recent: Map<String, Long>, installed: Set<String>, hidden: Set<String>) =
        recent.entries.asSequence().filter { it.value > 0 && it.key in installed && it.key !in hidden }
            .sortedByDescending { it.value }.take(6).map { it.key }.toList()
}

/** Program identity and launch targets never change when a title is masked for display. */
internal object SpoilerPolicy {
    private val episode = Regex("""(?i)\bS\d{1,4}\s*E\d{1,5}\b""")
    fun masked(p: Program?, enabled: Boolean, includeInProgress: Boolean = false): Boolean {
        if (!enabled || p == null || p.liveSports || p.mediaType == "movie") return false
        if (p.id.startsWith("episode-alert:")) return true
        if (!episode.containsMatchIn(p.detail)) return false
        // Keep the owner's current episode recognizable. A missing position is not proof of playback.
        return p.position <= 0 || (includeInProgress && (p.duration <= 0 || p.position < p.duration))
    }

    fun display(p: Program, enabled: Boolean, includeInProgress: Boolean = false): Program {
        if (!masked(p, enabled, includeInProgress)) return p
        val code = episode.find(p.detail)?.value
        return p.copy(art = "", posterArt = "", summary = "",
            detail = listOfNotNull(code, "Spoilers hidden").joinToString(" · "))
    }
}
