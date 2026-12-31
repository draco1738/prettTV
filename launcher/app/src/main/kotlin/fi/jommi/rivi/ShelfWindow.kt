package fi.jommi.rivi

/**
 * The visible cards plus up to four neighbours split by travel direction. Track a focused card outside the
 * window until focus has moved. The same pixel range needs no view work on the next frame.
 */
internal class ShelfWindow(private val count: Int, private val step: Int) {
    var first = 0
        private set
    var end = 0
        private set
    private var retained = -1

    init { require(count >= 0 && step > 0) }

    fun update(scrollX: Int, width: Int, focused: Int, bias: Int = 0, compact: Boolean = false): Boolean {
        // Trade one trailing card for a third leading card on repeated input. Keep a
        // neighbour on both sides so reversing direction never detaches the next target.
        val shift = if (compact) 0 else bias.coerceIn(-1, 1)
        val buffer = if (compact) 1 else 2
        val x = scrollX.coerceAtLeast(0)
        val start = (x / step - buffer + shift).coerceIn(0, count)
        val right = x.toLong() + width.coerceAtLeast(1)
        val stop = minOf(count.toLong(), (right + step - 1) / step + buffer + shift).toInt()
        val keep = if (focused in 0 until count && focused !in start until stop) focused else -1
        if (start == first && stop == end && keep == retained) return false
        first = start
        end = stop
        retained = keep
        return true
    }

    fun contains(index: Int) = index in first until end || (index >= 0 && index == retained)
}
