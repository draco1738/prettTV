package fi.jommi.rivi

import java.util.Locale

/** A failed attempt needs positive evidence. A missing clean shutdown is never a crash. */
internal object StartupCrashPolicy {
    const val STARTUP_MS = 12_000L
    const val WINDOW_MS = 120_000L
    const val LIMIT = 3
    const val RETRY_AFTER_MS = 10 * 60_000L

    // Manual Safe Home has no timestamp. Never eject someone from a running recovery screen.
    fun shouldRetry(automaticSince: Long, now: Long) =
        automaticSince > 0 && now >= automaticSince && now - automaticSince >= RETRY_AFTER_MS
    private const val MARKER = "pretttv:home:1:"

    fun marker(startedAt: Long) = (MARKER + startedAt).toByteArray(Charsets.US_ASCII)

    fun markedStart(summary: ByteArray?, crashed: Boolean, exitedAt: Long): Long? {
        if (!crashed || summary == null || summary.size !in 1..48) return null
        val value = String(summary, Charsets.US_ASCII)
        if (!value.startsWith(MARKER)) return null
        val start = value.substring(MARKER.length).toLongOrNull() ?: return null
        return start.takeIf { it > 0 && exitedAt >= it && exitedAt - it <= STARTUP_MS }
    }

    /** Both the local fallback and Android may describe the same launch. */
    fun recent(now: Long, ignoredThrough: Long, launches: Collection<Long>): List<Long> =
        launches.asSequence().filter {
            it > 0 && it > ignoredThrough && it <= now && now - it <= WINDOW_MS
        }.distinct().sortedDescending().take(LIMIT).toList()
}

/** One main-thread handler per normal startup. Never replace the default process handler. */
internal class StartupCrashRecorder(
    private val downstream: Thread.UncaughtExceptionHandler,
    private val withinStartup: () -> Boolean,
    private val record: () -> Unit
) : Thread.UncaughtExceptionHandler {
    @Volatile private var armed = true
    fun disarm() { armed = false }

    override fun uncaughtException(thread: Thread, failure: Throwable) {
        try {
            if (armed && withinStartup()) {
                disarm()
                record()
            }
        } catch (_: Throwable) {
            // Even a recording failure during an OOM must not consume the original exception.
        } finally {
            downstream.uncaughtException(thread, failure)
        }
    }
}

internal data class SafeHomeApp(
    val packageName: String, val activityName: String, val label: String, val leanback: Boolean
)

internal object SafeHomeApps {
    private val launchers = setOf(
        "dev.zane.pretttv", "dev.zane.pretttv.stability", "com.google.android.apps.tv.launcherx",
        "com.google.android.tvlauncher", "com.google.android.tungsten.setupwraith", "com.spocky.projengmenu"
    )
    fun select(candidates: List<SafeHomeApp>, homePackages: Set<String>, ownPackage: String): List<SafeHomeApp> =
        candidates.asSequence().filter {
            it.packageName.isNotBlank() && it.activityName.isNotBlank() &&
                it.packageName != ownPackage && it.packageName !in homePackages &&
                it.packageName !in launchers && !it.packageName.startsWith("com.leanbitlab.ltv", true)
        }.sortedByDescending { it.leanback }.distinctBy { it.packageName }
            .sortedWith(compareBy({ it.label.lowercase(Locale.ROOT) }, { it.packageName })).toList()
}
