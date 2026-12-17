package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class SafeHomePolicyTest {
    private val now = 2_000_000L
    private val launch = now - 5_000L

    @Test fun backgroundKillsAndConfigurationChangesNeverImplyACrash() {
        val marker = StartupCrashPolicy.marker(launch)
        repeat(10) {
            assertNull(StartupCrashPolicy.markedStart(marker, false, now))
        }
        assertTrue(StartupCrashPolicy.recent(now, 0, emptyList()).isEmpty())
    }

    @Test fun unrelatedCrashesAndBadSummariesAreIgnored() {
        assertNull(StartupCrashPolicy.markedStart(null, true, now))
        assertNull(StartupCrashPolicy.markedStart(byteArrayOf(), true, now))
        assertNull(StartupCrashPolicy.markedStart(ByteArray(2048), true, now))
        assertNull(StartupCrashPolicy.markedStart("other:$launch".toByteArray(), true, now))
        assertNull(StartupCrashPolicy.markedStart("pretttv:home:1:bad".toByteArray(), true, now))
        assertNull(StartupCrashPolicy.markedStart(StartupCrashPolicy.marker(-3), true, now))
    }

    @Test fun anExitNeedsToFallInsideTheMarkedStartup() {
        val summary = StartupCrashPolicy.marker(launch)
        assertEquals(launch, StartupCrashPolicy.markedStart(summary, true, now))
        assertEquals(launch, StartupCrashPolicy.markedStart(summary, true, launch + StartupCrashPolicy.STARTUP_MS))
        assertNull(StartupCrashPolicy.markedStart(summary, true, launch + StartupCrashPolicy.STARTUP_MS + 1))
        assertNull(StartupCrashPolicy.markedStart(summary, true, launch - 1))
    }

    @Test fun twoReportsForOneLaunchCountOnceAndThreeDistinctCrashesTripTheLimit() {
        val previous = listOf(launch, launch, launch - 900L, launch - 900L)
        assertEquals(2, StartupCrashPolicy.recent(now, 0, previous).size)
        val failing = StartupCrashPolicy.recent(now, 0, previous + (launch - 15_000L))
        assertEquals(3, StartupCrashPolicy.LIMIT)
        assertEquals(StartupCrashPolicy.LIMIT, failing.size)
        assertEquals(failing, StartupCrashPolicy.recent(now, 0, failing.reversed() + (launch - 30_000L)))
    }

    @Test fun manualExitAndAppUpdatesDoNotImmediatelyRetriggerRecovery() {
        val launches = listOf(launch, launch - 1_000, launch - 2_000)
        assertTrue(StartupCrashPolicy.recent(now, launch, launches).isEmpty())
        assertEquals(listOf(launch), StartupCrashPolicy.recent(now, launch - 1_000, launches))
    }

    @Test fun oldOrFutureTimestampsDoNotCountAfterClockChanges() {
        val edge = now - StartupCrashPolicy.WINDOW_MS
        val values = listOf(0L, Long.MIN_VALUE, Long.MAX_VALUE, now + 1, edge, edge - 1)
        assertEquals(listOf(edge), StartupCrashPolicy.recent(now, 0, values))
    }

    @Test fun mainThreadRecorderAlwaysForwardsTheOriginalFailure() {
        val failures = mutableListOf<Throwable>()
        val recorder = StartupCrashRecorder({ thread, failure ->
            assertSame(Thread.currentThread(), thread)
            failures += failure
        }, { true }, { throw IllegalStateException("I/O failure") })
        val crash = IllegalArgumentException("startup failure")
        recorder.uncaughtException(Thread.currentThread(), crash)
        assertEquals(listOf(crash), failures)
    }

    @Test fun disarmedExpiredAndRepeatedCallbacksDoNotCreateMoreEntries() {
        var recorded = 0
        var forwarded = 0
        fun handler(inside: Boolean) = StartupCrashRecorder({ _, _ -> forwarded++ }, { inside }, { recorded++ })
        val normal = handler(true)
        val stopped = handler(true).apply { disarm() }
        val expired = handler(false)
        for (listener in listOf(stopped, expired, normal, normal)) {
            listener.uncaughtException(Thread.currentThread(), RuntimeException())
        }
        assertEquals(4, forwarded)
        assertEquals(1, recorded)
    }

    private fun app(pkg: String, label: String = pkg, tv: Boolean = true) =
        SafeHomeApp(pkg, if (tv) "Tv" else "Mobile", label, tv)

    @Test fun installedActivitiesOnlyPreferTvAndIncludeSideloadedMobileEntries() {
        val mobile = app("mobile", "Zoom", false)
        val preferred = app("dual", "Alpha")
        val actual = SafeHomeApps.select(listOf(mobile, app("dual", "Alt", false), preferred),
            emptySet(), "own")
        assertEquals(listOf(preferred, mobile), actual)
    }

    @Test fun excludesSystemAndThirdPartyLaunchersOwnVariantsAndInvalidTargets() {
        val candidates = listOf("own", "dev.zane.pretttv.stability", "dev.zane.pretttv",
            "com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher",
            "com.google.android.tungsten.setupwraith", "com.spocky.projengmenu",
            "com.leanbitlab.ltvlauncher", "other.launcher", "").map { app(it) } +
            app("ghost").copy(activityName = "")
        assertTrue(SafeHomeApps.select(candidates, setOf("other.launcher"), "own").isEmpty())
    }
}
