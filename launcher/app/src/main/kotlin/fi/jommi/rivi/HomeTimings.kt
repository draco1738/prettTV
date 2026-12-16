package fi.jommi.rivi

/** Fixed-size numeric window. No wall clock, app, title, URL or key identifiers. */
internal class HomeTimings(capacity:Int = 120) {
    private val samples = IntArray(capacity.also { require(it > 0) })
    private var next = 0
    private var count = 0

    @Synchronized fun record(milliseconds:Long) {
        if (milliseconds !in 0..Int.MAX_VALUE.toLong()) return
        samples[next] = milliseconds.toInt()
        next = (next + 1) % samples.size
        if (count < samples.size) count++
    }

    data class Stats(val size:Int, val median:Int, val p95:Int, val slow:Int) {
        fun label() = if (size == 0) "No samples yet" else "Median $median ms · 95th $p95 ms · $size samples"
    }

    @Synchronized fun snapshot():Stats {
        if (count == 0) return Stats(0,0,0,0)
        val sorted = samples.copyOf(count).also { it.sort() }
        return Stats(count, sorted[(count-1)/2], sorted[(count*95-1)/100], sorted.count { it >= 50 })
    }
}
