package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test

class OledClockPolicyTest {
    private val now = 1_818_123_456_789L
    private val location = WeatherLocation("33141", "Miami Beach", "FL", 25.85, -80.13)
    private val reading = WeatherReading(25.0, now, WeatherCondition.CLEAR, "Airport", "Clear")
    private val cache = WeatherCache(location, emptyList(), now, reading, now)

    @Test fun alignedTickNeverReschedulesImmediatelyOrWaitsLongerThanOneMinute() {
        assertEquals(60_000L, OledClockPolicy.nextTick(60_000L))
        assertEquals(1L, OledClockPolicy.nextTick(59_999L))
        for (t in listOf(-1L, 1L, now, now + 60_001L)) {
            val wait = OledClockPolicy.nextTick(t)
            assertTrue(wait in 1L..60_000L)
            assertEquals(0L, (t + wait) % 60_000L)
        }
    }

    @Test fun clockMovesInBothAxesWithoutLeavingSafeBounds() {
        for (horizontal in listOf(true, false)) {
            val offsets = (0..1440).map { OledClockPolicy.offset(now + it * 60_000L, 500, horizontal) }
            assertEquals(0, offsets.minOrNull())
            assertEquals(500, offsets.maxOrNull())
            assertTrue(offsets.zipWithNext().all { (a, b) -> a != b && kotlin.math.abs(a - b) <= 56 })
            assertEquals(0, OledClockPolicy.offset(now, -4, horizontal))
            assertEquals(0, OledClockPolicy.offset(now, 0, horizontal))
        }
    }

    @Test fun temperatureHonorsUnitsAndNeverSurvivesGuestOrDisabledWeather() {
        fun show(enabled: Boolean, paused: Boolean, units: String = "F") =
            OledClockPolicy.temperature(now, cache, location, units, enabled, paused)
        assertEquals("77°F", show(true, false))
        assertEquals("25°C", show(true, false, "C"))
        assertNull(show(false, false))
        assertNull(show(true, true))
        assertNull(show(true, false, "K"))
    }

    @Test fun cacheMustBeFreshMatchingAndPlausible() {
        fun show(saved: WeatherCache?, whenMs: Long = now) =
            OledClockPolicy.temperature(whenMs, saved, location, "F", true, false)
        assertNull(show(null))
        assertNull(show(cache.copy(reading = null)))
        assertNull(show(cache.copy(location = location.copy(zip = "33140"))))
        assertNull(show(cache.copy(reading = reading.copy(temperatureCelsius = Double.NaN))))
        assertNull(show(cache, now + WeatherPolicy.FRESH_MS + 1))
        assertNull(show(cache, now - WeatherPolicy.FUTURE_SKEW_MS - 1))
    }
}
