package fi.jommi.rivi

/** Elapsed times only. Samples arrive on the metrics thread, decisions on the UI thread. */
internal class HomeWorkload {
    private var slowFrames = 0
    private var lastFrame = -1L
    @Volatile private var constrainedUntil = 0L

    @Synchronized fun frame(now: Long, duration: Long) {
        if (now - lastFrame !in 0..400) slowFrames = 0
        lastFrame = now
        slowFrames = if (duration >= 40) slowFrames + 1 else (slowFrames - 1).coerceAtLeast(0)
        if (slowFrames >= 3) {
            constrainedUntil = maxOf(constrainedUntil, now + 2_500)
            slowFrames = 0
        }
    }

    @Synchronized fun memoryPressure(now: Long) {
        constrainedUntil = maxOf(constrainedUntil, now + 30_000)
    }

    fun constrained(now: Long) = now < constrainedUntil

    fun checkHeap(now: Long, max: Long, used: Long): Boolean {
        if (max > 0 && used >= max - max / 8) memoryPressure(now)
        return constrained(now)
    }
}

/** Predict only along the shelf receiving the key. A pause, reversal or row change resets the lead. */
internal class ShelfPrediction {
    private var lastAt = -1L
    private var row: Any? = null
    var direction = 1
        private set
    private var depth = 1

    fun move(shelf: Any, delta: Int, now: Long) {
        depth = if (row === shelf && delta == direction && now - lastAt in 0..260) 2 else 1
        direction = delta
        lastAt = now
        row = shelf
    }

    fun clear() { row = null; depth = 1 }

    fun lead(shelf: Any, now: Long, constrained: Boolean): Int = when {
        constrained || row !== shelf || now - lastAt !in 0..550 -> 0
        else -> depth
    }

    /** Rank candidates from the leading viewport edge, independent of mounting order. */
    fun distance(left: Int, right: Int, start: Int, end: Int): Int =
        if (direction > 0) left - end else start - right
}
