package fi.jommi.rivi

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.roundToInt

/** A bounded window over the full queue. Index refers to the source list, never to a visible slot. */
internal data class AfterHoursWindow(val count: Int, val index: Int, val start: Int, val slots: Int) {
    fun canStep(delta: Int) = (delta == -1 || delta == 1) && index + delta in 0 until count

    companion object {
        fun from(count: Int, requested: Int, fontScale: Float): AfterHoursWindow {
            val index = requested.coerceIn(0, (count - 1).coerceAtLeast(0))
            val slots = when {
                fontScale > 1.35f -> 3
                fontScale > 1.1f -> 4
                else -> 5
            }
            val start = (index - slots / 2).coerceIn(0, (count - slots).coerceAtLeast(0))
            return AfterHoursWindow(count, index, start, slots)
        }
    }
}

/**
 * One D-pad stop for the queue. The parent commits selection, artwork and playback together
 * in response to onStep. The 551 × 669 design frame includes the 31-unit focus gutter.
 */
@android.annotation.SuppressLint("ViewConstructor") // Created in code with the current Home scale, never inflated from XML.
internal class AfterHoursList(context: Context, private val scale: Float, private val panorama: Boolean) : View(context) {
    var onStep: ((Int) -> Unit)? = null
    var accentColor: Int? = null
        set(value) { field = value; invalidate() }

    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = resources.getFont(R.font.oswald)
        setFontVariationSettings("'wght' 500")
    }
    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = resources.getFont(R.font.barlow_semibold)
        color = 0xffbabec2.toInt()
        letterSpacing = 3.5f / 22f
    }
    private val meta = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = resources.getFont(R.font.barlow_regular)
        color = PrettTvColors.TEXT
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glyphBounds = Rect()
    private val sublabel = TextPaint(meta).apply {
        textAlign = Paint.Align.RIGHT
        color = 0xffb8bcc2.toInt()
        setShadowLayer(5f, 0f, 1f, 0xff000000.toInt())
    }
    private data class Line(val text: String, val size: Float, val top: Float, val bottom: Float, val selected: Boolean,
        val code: String = "")
    private var items = emptyList<Program>()
    private var heading = "Continue watching"
    private var header = ""
    private var window = AfterHoursWindow.from(0, 0, 1f)
    private var selected = Line("", 0f, 0f, 0f, true)
    private var lines = emptyList<Line>()
    private var details = emptyList<String>()
    private var progress = 0f

    init {
        isFocusable = true
        isClickable = true
        setDefaultFocusHighlightEnabled(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        bind(emptyList(), 0)
    }

    fun bind(items: List<Program>, index: Int, heading: String = "Continue watching") {
        val font = resources.configuration.fontScale.coerceIn(.85f, 1.55f)
        val previous = window.index
        window = AfterHoursWindow.from(items.size, index, font)
        this.items = items
        this.heading = heading
        val current = items.getOrNull(window.index)
        // Keep episode identifiers, never free-form provider descriptions or summaries.
        val fields = if (current == null) listOf("Open a streaming app to get started") else {
            val text = ProgramPresentation.from(current)
            listOfNotNull(
                text.source.trim().ifBlank { null },
                (if (panorama) AfterHoursModel.episodeLabel(current).ifBlank { null }
                    else EPISODE.find(text.compactMetadata)?.value) ?: current.releaseYear.takeIf { it > 0 }?.toString(),
                text.remaining.ifBlank { null }
            )
        }
        header = fit(label, heading.uppercase(), 22f * font, 19f)
        progress = current?.progress ?: 0f
        val selectedTitle = if (current == null) "Your apps" else current.title.ifBlank { "Untitled" }
        contentDescription = if (current == null) "$heading, $selectedTitle, ${fields.single()}" else
            (listOf(heading, "${window.index + 1} of ${items.size}", selectedTitle) + fields).joinToString(", ")
        prepareDetails(fields, font)
        val first = window.start
        val visible = maxOf(1, minOf(items.size - first, window.slots))
        val rows = ArrayList<Line>(visible)
        val top = 67f
        val unselectedHeight = 54f * 1.2f * font
        val metaHeight = if (details.isEmpty()) 0f else 27f + meta.textSize * 1.2f
        val lower = metaHeight + 23f + 5f
        val maxSize = (HEIGHT - top - lower - (window.slots - 1) * (unselectedHeight + 12f)) / 1.2f
        val selectedText = fit(title, selectedTitle, minOf((if (panorama) 94f else 99f) * font, maxSize), 56f * font, -3.5f)
        sublabel.textSize = 26f * font
        val selectedSize = title.textSize
        val activeHeight = selectedSize * 1.2f + lower
        val spacing = (HEIGHT - top - activeHeight) / (window.slots - 1) - unselectedHeight
        var y = top
        repeat(visible) { slot ->
            val active = first + slot == window.index
            val bottom = y + if (active) activeHeight else unselectedHeight
            val line = if (active) Line(selectedText, selectedSize, y, bottom, true).also { selected = it }
            else {
                val program = items[first + slot]
                val name = program.title.ifBlank { "Untitled" }
                val code = if (panorama) AfterHoursModel.episodeLabel(program) else ""
                val reserve = if (code.isEmpty()) 0f else sublabel.measureText(code) + 28f
                val dim = fit(title, name, (if (panorama) 51f else 54f) * font, 38f * font, -1.8f, CONTENT - reserve)
                Line(dim, title.textSize, y, bottom, false, code)
            }
            rows += line
            y = bottom + spacing
        }
        lines = rows
        invalidate()
        if (previous != window.index && isFocused) sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
    }

    private fun fit(paint: TextPaint, raw: String, preferred: Float, minimum: Float, tracking: Float? = null,
                    limit: Float = CONTENT): String {
        val value = raw.take(512).replace('\n', ' ').replace('\r', ' ')
        paint.textSize = preferred
        if (tracking != null) paint.letterSpacing = tracking / preferred
        val measured = paint.measureText(value)
        if (measured <= limit) return value
        paint.textSize = maxOf(minOf(minimum, preferred), preferred * (limit - 4f) / measured)
        if (tracking != null) paint.letterSpacing = tracking / paint.textSize
        return TextUtils.ellipsize(value, paint, limit.coerceAtLeast(1f), TextUtils.TruncateAt.END).toString()
    }

    private fun prepareDetails(fields: List<String>, font: Float) {
        meta.textSize = 30f * font
        details = fields.map { it.take(128).replace('\n', ' ').replace('\r', ' ') }
        if (details.isEmpty()) return
        val gap = (details.size - 1) * 38f
        val used = details.sumOf { meta.measureText(it).toDouble() }.toFloat()
        if (used + gap <= CONTENT) return
        meta.textSize = maxOf(23f, meta.textSize * (CONTENT - gap) / used)
        // Reserve room for the episode and remaining time even with a very long service name.
        val rest = details.drop(1).sumOf { meta.measureText(it).toDouble() }.toFloat()
        val available = CONTENT - gap - rest
        if (available >= 68f) {
            details = listOf(TextUtils.ellipsize(details.first(), meta, available, TextUtils.TruncateAt.END).toString()) + details.drop(1)
        } else {
            details = listOf(TextUtils.ellipsize(details.joinToString(" · "), meta, CONTENT, TextUtils.TruncateAt.END).toString())
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.scale(width / WIDTH, height / HEIGHT)
        canvas.drawText(header, LEFT, 30f + (label.textSize - 22f) / 2f, label)
        val tint = accentColor ?: ACCENTS[window.index % ACCENTS.size]
        if (isFocused) {
            ink.color = tint
            canvas.drawRoundRect(0f, selected.top + 10f, 5f, selected.bottom, 2.5f, 2.5f, ink)
        }
        for (line in lines) {
            title.textSize = line.size
            title.letterSpacing = (if (line.selected) -3.5f else -1.8f) / line.size
            title.color = when {
                !line.selected -> if (panorama) 0xffaaadb2.toInt() else 0xff999ca2.toInt()
                isFocused -> PrettTvColors.TEXT
                else -> 0xffd0d1d3.toInt()
            }
            val baseline = if (line.selected) line.top + 1.04f * line.size
                else (line.top + line.bottom) / 2 + .44f * line.size
            // The last Oswald row sits close to the bottom edge. Leave descenders intact,
            // including when the font falls back to another script.
            title.getTextBounds(line.text, 0, line.text.length, glyphBounds)
            canvas.drawText(line.text, LEFT, minOf(baseline, HEIGHT - glyphBounds.bottom - 1f), title)
            if (line.code.isNotEmpty()) canvas.drawText(line.code, WIDTH - 4f,
                (line.top + line.bottom - sublabel.ascent() - sublabel.descent()) * .5f, sublabel)
        }
        var x = LEFT
        val baseline = selected.bottom - 28f - meta.textSize * .2f
        for (i in details.indices) {
            if (i > 0) {
                ink.color = 0xffa3a6aa.toInt()
                canvas.drawCircle(x + 19f, baseline - meta.textSize * .4f, 2f, ink)
                x += 38f
            }
            val value = details[i]
            canvas.drawText(value, x, baseline, meta)
            x += meta.measureText(value)
        }
        if (progress > 0f) {
            ink.color = 0xff363638.toInt()
            canvas.drawRoundRect(LEFT, selected.bottom - 5f, WIDTH, selected.bottom, 2.5f, 2.5f, ink)
            ink.color = tint
            canvas.drawRoundRect(LEFT, selected.bottom - 5f, LEFT + CONTENT * progress, selected.bottom, 2.5f, 2.5f, ink)
        }
        canvas.restore()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize((WIDTH * scale).roundToInt(), widthMeasureSpec),
            resolveSize((HEIGHT * scale).roundToInt(), heightMeasureSpec))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bind(items, window.index, heading)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    private fun step(delta: Int): Boolean {
        val listener = onStep ?: return false
        if (!window.canStep(delta)) return false
        listener(delta)
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && step(-1)) return true
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && step(1)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isScrollable = window.count > 1 && onStep != null
        if (!info.isScrollable) return
        if (window.canStep(-1)) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP)
        }
        if (window.canStep(1)) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN)
        }
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id -> step(1)
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id -> step(-1)
        else -> super.performAccessibilityAction(action, arguments)
    }

    private companion object {
        const val LEFT = 31f
        const val CONTENT = 520f
        const val WIDTH = LEFT + CONTENT
        const val HEIGHT = 669f
        val ACCENTS = intArrayOf(0xffc2e4ce.toInt(), 0xffc6d8f0.toInt(), 0xffffe0af.toInt(),
            0xffe1ddc2.toInt(), 0xffc3dfff.toInt())
        val EPISODE = Regex("""\bS\d{1,4}\s*E\d{1,5}\b""", RegexOption.IGNORE_CASE)
    }
}
