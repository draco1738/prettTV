package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class HomeUpgradesTest {
    private val row = Any()
    private val p = Program("id", "Show", "", "", "tv.service", "Service", watchingSource = true, engagedAt = 100)
    private val mb = 1024L * 1024

    @Test fun predictionFollowsSpeedDirectionAndShelf() {
        val prediction = ShelfPrediction()
        assertEquals(0, prediction.lead(row, 0, false))
        prediction.move(row, 1, 5)
        assertEquals(1, prediction.lead(row, 5, false))
        prediction.move(row, 1, 80)
        assertEquals(2, prediction.lead(row, 90, false))
        assertEquals(0, prediction.lead(Any(), 90, false))
        assertEquals(0, prediction.lead(row, 90, true))
        assertEquals(0, prediction.lead(row, 631, false))
        prediction.move(row, -1, 650)
        assertEquals(1, prediction.lead(row, 650, false))
        prediction.clear()
        assertEquals(0, prediction.lead(row, 650, false))
    }

    @Test fun heldKeyAndRapidReversalsCannotRunAway() {
        val prediction = ShelfPrediction()
        for (i in 0..10_000) {
            val direction = if (i % 5 < 3) 1 else -1
            val now = 20L * i
            prediction.move(row, direction, now)
            assertEquals(if (i % 5 == 0 || i % 5 == 3) 1 else 2, prediction.lead(row, now, false))
            assertEquals(direction, prediction.direction)
            val right = prediction.distance(1050, 1200, 400, 1000)
            val left = prediction.distance(200, 350, 400, 1000)
            assertEquals(50, if (direction == 1) right else left)
            assertTrue((if (direction == 1) left else right) < 0)
        }
    }

    @Test fun fastMovementShiftsTheBufferWithoutAllocatingMoreCards() {
        val window = ShelfWindow(60, 100)
        window.update(2000, 400, 20, bias = 1)
        assertEquals(19 until 27, window.first until window.end)
        window.update(2000, 400, 23, bias = -1)
        assertEquals(17 until 25, window.first until window.end)
        window.update(2000, 400, 15, bias = -1, compact = true)
        assertEquals(19 until 25, window.first until window.end)
        assertTrue(window.contains(15))
        window.update(2000, 400, 20, compact = true)
        assertFalse(window.contains(15))
    }

    @Test fun isolatedSlowFramesDoNotDisableBackgroundWork() {
        val load = HomeWorkload()
        repeat(100) {
            load.frame(it * 50L, if (it % 2 == 0) 48 else 12)
        }
        assertFalse(load.constrained(5000))
        load.frame(5010, 50)
        load.frame(5050, 55)
        load.frame(6050, 70)
        assertFalse(load.constrained(6050))
        load.frame(6100, 45)
        load.frame(6150, 40)
        assertTrue(load.constrained(8649))
        assertFalse(load.constrained(8650))
    }

    @Test fun memoryPressureOverridesFrameCooldownAndEventuallyExpires() {
        val load = HomeWorkload()
        assertFalse(load.checkHeap(0, 128 * mb, 111 * mb))
        assertTrue(load.checkHeap(10, 128 * mb, 112 * mb))
        repeat(3) { load.frame(20L + it, 100) }
        assertTrue(load.checkHeap(30_009, 128 * mb, 20 * mb))
        assertFalse(load.checkHeap(30_010, 128 * mb, 20 * mb))
    }

    @Test fun retainedHomeHonorsLowRamAndPressure() {
        assertEquals(10 * mb, ReturnArtworkPolicy.bytes(256 * mb, false, false))
        assertEquals(4 * mb, ReturnArtworkPolicy.bytes(64 * mb, false, false))
        assertEquals(3 * mb, ReturnArtworkPolicy.bytes(128 * mb, true, false))
        assertEquals(0L, ReturnArtworkPolicy.bytes(256 * mb, false, true))
        assertTrue(ReturnArtworkPolicy.EXPIRE_MS > ReturnArtworkPolicy.PRUNE_MS)
    }

    @Test fun reasonsRespectProviderBoundariesAndGuestSessions() {
        val prefs = HistoryPreferences()
        var mode = 1L
        var guest = false
        val store = PlaybackHistory(prefs, HomePrivacyGate(Any(), { mode }, { guest }))
        prefs.edit().putLong("providerObserved:" + p.packageName + "|" + p.titleKey, p.engagedAt).apply()
        assertEquals(p.engagedAt, store.reasonFor(p, false, mode)?.timestamp)
        assertNull(store.reasonFor(p.copy(packageName = "other"), false, mode)?.timestamp)
        assertNull(store.reasonFor(p, true, mode)?.timestamp)
        guest = true
        assertNull(store.reasonFor(p, false, mode))
        mode++
        guest = false
        assertNull(store.reasonFor(p, false, mode - 1))
    }

    @Test fun eachReasonMustMatchTheDisplayedTimestamp() {
        fun reason(local: Long, provider: Long, baseline: Long) =
            HistoryReason.forItem(p, local, provider, baseline, false, 200)
        assertTrue(reason(100, 15, 1).explanation.contains("this TV"))
        assertTrue(reason(90, 100, 1).explanation.contains("shared profile"))
        assertTrue(reason(0, 0, 100).explanation.contains("import"))
        assertNull(reason(0, 99, 3).timestamp)
        assertNull(HistoryReason.forItem(p, 0, 100, 0, true, 200).timestamp)
        assertNull(HistoryReason.forItem(p, 100, 0, 0, false, 99).timestamp)
        assertNull(HistoryReason.forItem(p.copy(catalog = true), 100, 0, 0, false, 200).timestamp)
    }

    @Test fun onlyAutomaticRecoveryCanRetryAndOnlyAfterTheCooldown() {
        assertFalse(StartupCrashPolicy.shouldRetry(0, 2_000_000))
        assertFalse(StartupCrashPolicy.shouldRetry(100, 99))
        assertFalse(StartupCrashPolicy.shouldRetry(100, 600_099))
        assertTrue(StartupCrashPolicy.shouldRetry(100, 600_100))
        val launches = listOf(10L, 20L, 30L)
        assertEquals(StartupCrashPolicy.LIMIT, StartupCrashPolicy.recent(40, 0, launches).size)
        assertTrue(StartupCrashPolicy.recent(600_100, 0, launches).isEmpty())
    }

    @Test fun audioRulesAreOptInAndIgnoredWhenPaused() {
        assertNull(AppAudioPolicy.target(null, false))
        assertNull(AppAudioPolicy.target("device address", false))
        for (route in TvAudioOutput.entries) {
            assertNull(AppAudioPolicy.target(route.name, true))
            assertEquals(route, AppAudioPolicy.target(route.name, false))
        }
    }

    @Test fun launchRequiresTwoMatchingReadbacksAndConnectedOutput() {
        for (route in TvAudioOutput.entries) {
            val result = BluetoothControlResult(true, "done", true, confirmedOutput = route)
            val inventory = AudioOutputInventory(setOf(route), setOf(route))
            val report = AudioOutputReport(route.label, inventory = inventory)
            assertTrue(AppAudioPolicy.verified(route, result, report))
            assertFalse(AppAudioPolicy.verified(route, result.copy(cancelled = true), report))
            assertFalse(AppAudioPolicy.verified(route, result.copy(confirmedOutput = null), report))
            assertFalse(AppAudioPolicy.verified(route, result, report.copy(output = "Unknown")))
            assertFalse(AppAudioPolicy.verified(route, result, report.copy(inventory = inventory.copy(connected = emptySet()))))
            assertFalse(AppAudioPolicy.verified(route, result, report.copy(inventory = inventory.copy(selectable = emptySet()))))
            assertFalse(AppAudioPolicy.verified(route, result, null))
            assertEquals(route != TvAudioOutput.BLUETOOTH,
                AppAudioPolicy.verified(route, result.copy(enabled = false), report))
        }
    }
}
