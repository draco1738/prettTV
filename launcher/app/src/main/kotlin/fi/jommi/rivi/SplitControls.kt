package fi.jommi.rivi

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** Only the four secondary titles are focusable on the left. The feature stays chronological. */
internal class SplitControls(
    private val stage: FrameLayout, private val scale: Float, private val feature: AfterHoursTile,
    private val pins: List<AfterHoursTile>, play: (Program) -> Unit,
    options: (Program, View) -> Unit, toggle: (Program) -> Unit,
) {
    private val context = stage.context
    val rows = List(SplitModel.ROWS) { AfterHoursTile(context, scale, false, SplitPainter.Kind.ROW) }
    val watch = SplitSaveButton(context)
    private val heading = TextView(context).apply {
        typeface = resources.getFont(R.font.barlow_semibold)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(35)*resources.configuration.fontScale.coerceIn(.85f, 1.35f))
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER_VERTICAL
        includeFontPadding = false
        isSingleLine = true
    }
    private var history = emptyList<Program>()
    private var navId = View.NO_ID
    private var lastRow = 0
    private data class Routes(val count: Int, val expanded: Boolean, val wide: Int?)
    private var routes: Routes? = null

    private fun px(n: Int) = (scale*n).roundToInt()
    private fun at(x: Int, y: Int, width: Int, height: Int) =
        FrameLayout.LayoutParams(px(width), px(height)).apply { leftMargin = px(x); topMargin = px(y) }

    init {
        stage.addView(heading, at(0, 24, 633, 48))
        rows.forEachIndexed { i, row ->
            stage.addView(row, at(0, 90 + i*128, 633, 108))
            row.setOnClickListener { history.getOrNull(i+1)?.let(play) }
            row.setOnLongClickListener { view -> history.getOrNull(i+1)?.let { options(it, view) }; true }
            row.setOnFocusChangeListener { _, focused ->
                if (focused) { lastRow = i; feature.nextFocusLeftId = row.id }
            }
        }
        stage.addView(feature, at(688, 32, 1080, 551))
        stage.addView(watch, at(1668, 458, 63, 63))
        watch.setOnClickListener { history.firstOrNull()?.let(toggle) }
    }

    fun bind(items: List<Program>, label: String, saved: Boolean) {
        history = items
        val text = when (items.size) {
            0 -> "Open an app to get started"
            1 -> "No other titles yet"
            else -> label
        }
        if (heading.text != text) heading.text = text
        val lostFocus = (watch.isFocused && items.isEmpty()) ||
            rows.withIndex().any { (i, row) -> row.isFocused && i+1 >= items.size }
        if (lostFocus) feature.requestFocus()
        watch.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        watch.setSaved(saved, items.firstOrNull()?.title.orEmpty())
        rows.forEachIndexed { i, row -> row.visibility = if (i+1 < items.size) View.VISIBLE else View.GONE }
    }

    fun connect(nav: View) {
        navId = nav.id
        routes = null // The app row may have been rebuilt, even when the item count is unchanged.
    }

    fun arrange(config: DeskPins, apps: List<View>) {
        val full = config.expanded
        val next = Routes(history.size, full, config.wide)
        // A metadata refresh must not overwrite the last app remembered by a shortcut.
        if (routes == next) return
        if (routes?.expanded != full) watch.layoutParams = at(1668, if (full) 636 else 458, 63, 63)
        if (apps.isEmpty()) return
        routes = next
        val visible = rows.take((history.size - 1).coerceAtLeast(0))
        lastRow = lastRow.coerceAtMost(visible.lastIndex.coerceAtLeast(0))
        val bottom = if (full) apps.first() else pins.first()
        visible.forEachIndexed { i, row ->
            row.nextFocusUpId = visible.getOrNull(i-1)?.id ?: navId
            row.nextFocusDownId = (visible.getOrNull(i+1) ?: bottom).id
            row.nextFocusLeftId = row.id
            row.nextFocusRightId = feature.id
        }
        feature.nextFocusLeftId = visible.getOrNull(lastRow)?.id ?: feature.id
        feature.nextFocusRightId = if (watch.visibility == View.VISIBLE) watch.id else feature.id
        feature.nextFocusDownId = if (full) apps[minOf(5, apps.lastIndex)].id else pins[1].id
        watch.nextFocusLeftId = feature.id
        watch.nextFocusRightId = watch.id
        watch.nextFocusUpId = feature.nextFocusUpId
        watch.nextFocusDownId = if (full) apps[minOf(7, apps.lastIndex)].id else pins.last().id
        pins.forEachIndexed { i, pin ->
            pin.nextFocusUpId = if (i == 0) visible.lastOrNull()?.id ?: feature.id else feature.id
            pin.nextFocusLeftId = pins.getOrNull(i-1)?.id ?: pin.id
            pin.nextFocusDownId = apps[minOf(1 + 3 * i, apps.lastIndex)].id
        }
        apps.forEachIndexed { i, app ->
            app.nextFocusUpId = when {
                !full -> pins[SplitModel.pinAbove(i, config.wide)].id
                i < 3 -> visible.lastOrNull()?.id ?: feature.id
                else -> feature.id
            }
        }
    }
}

@android.annotation.SuppressLint("ViewConstructor")
internal class SplitSaveButton(context: Context) : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var saved = false
    init {
        isFocusable = true
        setDefaultFocusHighlightEnabled(false)
    }
    fun setSaved(value: Boolean, title: String) {
        saved = value
        contentDescription = (if (saved) "Remove from Watchlist, " else "Add to Watchlist, ") + title
        invalidate()
    }
    override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previous: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previous)
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        val r = width * .5f
        ink.style = Paint.Style.FILL
        ink.color = Color.BLACK
        canvas.drawCircle(r, r, r, ink)
        ink.style = Paint.Style.STROKE
        ink.strokeWidth = r * if (isFocused) .12f else .05f
        ink.color = if (isFocused) Color.WHITE else 0x75ffffff
        canvas.drawCircle(r, r, r - ink.strokeWidth/2, ink)
        ink.color = Color.WHITE
        ink.strokeWidth = r * .085f
        if (saved) {
            canvas.drawLine(.62f*r, r, .9f*r, 1.28f*r, ink)
            canvas.drawLine(.9f*r, 1.28f*r, 1.41f*r, .7f*r, ink)
        } else {
            canvas.drawLine(.6f*r, r, 1.4f*r, r, ink)
            canvas.drawLine(r, .6f*r, r, 1.4f*r, ink)
        }
    }
}
