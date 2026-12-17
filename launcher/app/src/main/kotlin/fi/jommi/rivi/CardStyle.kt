package fi.jommi.rivi

import kotlin.math.roundToInt

/** Reference pixels at 1080p. The row and its scroll range must share the same stride. */
internal object CardStyle {
    const val CARD_RADIUS = 15
    const val APP_WIDTH = 208
    const val APP_GAP = 12
    const val LIBRARY_GAP = 16
    const val CONTINUATION_GAP = 16
    const val CARD_GAP = 20
    const val FOCUS_IN_MS = 160L
    const val FOCUS_OUT_MS = 110L

    fun radius(wide: Boolean, favorite: Boolean = false) = when {
        wide -> BalancedHomeLayout.CARD_RADIUS
        favorite -> 36
        else -> CARD_RADIUS
    }

    fun outlineWidth(unit: Float, focused: Boolean): Float =
        if (focused) (unit * 3f).roundToInt().coerceAtLeast(2).toFloat()
        else unit.roundToInt().coerceAtLeast(1).toFloat()

    /** Zoom only already-cropped stills. A contained portrait must keep every edge visible. */
    fun artworkDepth(amount: Float, enabled: Boolean, covers: Boolean): Float =
        if (enabled && covers) 1f + .028f * amount.coerceIn(0f, 1f) else 1f

    /** Keep a near-fit title intact. Multi-line headings wrap before making the type too small. */
    fun titleScale(measured: Float, width: Float, wraps: Boolean, fontScale: Float): Float {
        if (measured <= width || measured <= 0f || width <= 0f) return 1f
        val fit = width / measured
        val floor = if (fontScale > 1f) .95f else .88f
        return if (wraps && fit < floor) 1f else fit.coerceAtLeast(floor)
    }

    fun shortAction(action: String) = if (action.startsWith("Open ")) "Open" else action
}
