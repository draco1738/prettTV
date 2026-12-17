package fi.jommi.rivi

/** Whole-minute updates keep the idle screen still and avoid a permanent clock-shaped hotspot. */
internal object OledClockPolicy {
    private const val MINUTE = 60_000L

    fun nextTick(now: Long) = MINUTE - Math.floorMod(now, MINUTE)

    /** Each axis travels between the safe edges and back at a different speed. */
    fun offset(now: Long, available: Int, horizontal: Boolean): Int {
        if (available <= 0) return 0
        val steps = if (horizontal) 13L else 9L
        val phase = Math.floorMod(Math.floorDiv(now, MINUTE), 2L * steps)
        val position = minOf(phase, 2L * steps - phase)
        return (available * position / steps).toInt()
    }

    fun temperature(
        now: Long,
        cache: WeatherCache?,
        location: WeatherLocation?,
        units: String,
        enabled: Boolean,
        paused: Boolean
    ): String? {
        if (paused || !enabled || location == null || cache?.location != location) return null
        val reading = cache.reading ?: return null
        if (WeatherPolicy.stale(reading.observedAt, now) ||
            !WeatherPolicy.validTemperatureCelsius(reading.temperatureCelsius) ||
            units !in setOf("C", "F")
        ) return null
        return WeatherPolicy.formatTemperature(reading.temperatureCelsius, units)
    }
}
