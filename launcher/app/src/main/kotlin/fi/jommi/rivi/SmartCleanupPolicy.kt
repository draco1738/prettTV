package fi.jommi.rivi

/** Missing measurements are unknown. Launcher history covers only launches from prettTV. */
internal object SmartCleanupPolicy {
    const val DAY = 86_400_000L
    const val STALE_DAYS = 30
    const val LARGE_CACHE = 100_000_000L

    data class Space(val available: Long, val total: Long) {
        val low get() = available < 1_000_000_000L || available <= (total - 1) / 10
    }

    fun space(available: Long, total: Long): Space? =
        if (total > 0 && available in 0..total) Space(available, total) else null

    data class Usage(val days: Long, val launcherOnly: Boolean)

    fun usage(now: Long, installed: Long, system: Long?, launcher: Long?): Usage? {
        if (installed !in 1..now) return null
        val lastUse = system?.takeIf { it in installed..now }
        val openedHere = launcher?.takeIf { it in installed..now }
        val latest = maxOf(lastUse ?: 0L, openedHere ?: 0L)
        return if (latest == 0L) null else Usage((now - latest) / DAY, latest != lastUse)
    }

    data class App(
        val packageName: String,
        val label: String,
        val uid: Int,
        val installed: Long,
        val usage: Usage?,
        val cache: Long?,
    ) {
        val large get() = cache != null && cache >= LARGE_CACHE
        val stale get() = usage != null && usage.days >= STALE_DAYS
    }

    // Show every available app for manual review, even on TVs that hide both measurements.
    val order = compareByDescending<App> { it.large }
        .thenByDescending { if (it.large) it.cache else 0L }
        .thenByDescending { if (it.stale) it.usage?.days else 0L }
        .thenBy { it.label.lowercase() }
        .thenBy { it.packageName }
}
