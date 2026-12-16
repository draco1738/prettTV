package fi.jommi.rivi

/** Per-loader limits. Low-RAM devices still get two workers, with smaller decoded images. */
internal class ArtworkBudget(private val lowRam: Boolean) {
    val maxCacheBytes = (if (lowRam) 6 else 12) * 1024 * 1024
    private var limit = maxCacheBytes
    private var constrainedUntil = 0L

    fun trim(bytes: Int, now: Long) {
        limit = minOf(cacheLimit(now), bytes.coerceIn(0, maxCacheBytes))
        constrainedUntil = now + 30_000L
    }

    fun cacheLimit(now: Long) = if (now < constrainedUntil) limit else maxCacheBytes

    fun canPrefetch(now: Long, visible: Int) =
        now >= constrainedUntil && visible < 2 && (!lowRam || visible == 0)

    fun sample(sourceWidth: Int, sourceHeight: Int, width: Int, height: Int, now: Long): Int {
        require(sourceWidth > 0 && sourceHeight > 0 && width > 0 && height > 0)
        val maxPixels = if (lowRam || now < constrainedUntil) 1_000_000 else 2_000_000
        var sample = 1
        while (true) {
            val w = (sourceWidth.toLong() + sample - 1) / sample
            val h = (sourceHeight.toLong() + sample - 1) / sample
            if (w <= width * 2L && h <= height * 2L && w * h <= maxPixels) return sample
            sample *= 2
        }
    }
}
