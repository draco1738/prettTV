package fi.jommi.rivi

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import java.util.Locale
import kotlin.math.min

/** Artwork and type in 1920-wide design units. Each tile owns its paints and clipping path. */
internal class SplitPainter(context: Context, private val scale: Float, val kind: Kind) {
    enum class Kind { FEATURE, ROW, PIN }
    private val font = context.resources.configuration.fontScale.coerceIn(.85f, 1.5f)
    private val sans = context.resources.getFont(R.font.barlow_semibold)
    private val regular = context.resources.getFont(R.font.barlow_regular)
    private val display = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.resources.getFont(R.font.oswald)
        setFontVariationSettings("'wght' 650")
    }.typeface
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val photo = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val arrow = Path()
    private val frame = RectF()
    private val crop = RectF()
    private var w = 0f
    private var h = 0f
    private var details = SplitModel.details(null)
    private var bound: Program? = null
    private var title = ""
    private var action = ""
    private var finish = ""
    private var code = ""
    private var source = ""
    private var name = ""
    private var facts = ""
    private var button = ""
    private var titleSize = 0f
    private val pill = RectF()
    private var tint = Color.WHITE
    private var shade: Shader? = null
    private val radius = when(kind) { Kind.FEATURE -> 19f; Kind.PIN -> 16f; Kind.ROW -> 12f }

    fun resize(width: Int, height: Int) {
        w = width / scale
        h = height / scale
        frame.set(0f, 0f, if (kind == Kind.ROW) 192f else w, h)
        clip.rewind()
        clip.addRoundRect(frame, radius, radius, Path.Direction.CW)
        shade = when (kind) {
            Kind.ROW -> null
            Kind.PIN -> LinearGradient(.38f*w, 0f, .72f*w, 0f, 0xff090909.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            Kind.FEATURE -> LinearGradient(0f, h, 0f, h * .41f, intArrayOf(Color.BLACK,
                0xc5000000.toInt(), Color.TRANSPARENT), floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP)
        }
        prepare()
    }

    fun bind(name: String, action: String, program: Program?, ends: String) {
        if (program == bound && title == name && this.action == action && finish == ends) return
        title = name
        this.action = action
        finish = ends
        if (program != bound) {
            bound = program
            details = SplitModel.details(program)
        }
        tint = if (program?.packageName?.contains("crunchyroll", true) == true) 0xffff8a46.toInt() else 0xffd4e6f5.toInt()
        prepare()
    }

    private fun type(face: Typeface, size: Float, color: Int = Color.WHITE, tracking: Float = 0f) {
        text.typeface = face
        text.textSize = size
        text.color = color
        text.letterSpacing = tracking
    }

    private fun fit(value: String, width: Float): String =
        TextUtils.ellipsize(value.take(512), text, width.coerceAtLeast(1f), TextUtils.TruncateAt.END).toString()

    private val rowFont = min(font, 1.2f)
    private val metaFont = min(font, 1.22f)
    private fun prepare() {
        if (w <= 0 || h <= 0) return
        when (kind) {
            Kind.ROW -> {
                type(sans, 33f * rowFont, tracking = -.016f)
                name = fit(title, w - 217f)
                type(regular, 24f * rowFont)
                code = fit(details.code, .34f * w)
                val reserve = if (code.isEmpty()) 0f else text.measureText(code) + 18f
                type(regular, 26f * rowFont)
                source = fit(details.source, w - 217f - reserve)
            }
            Kind.PIN -> {
                type(sans, 33f * metaFont)
                name = fit(title, w * .64f - 72f)
            }
            Kind.FEATURE -> {
                type(sans, 30f * metaFont)
                button = fit(action, 235f)
                val right = w - if (action == "Library") 37f else 117f
                pill.set(right - 83f - text.measureText(button), h - 125f, right, h - 62f)
                arrow.rewind()
                arrow.moveTo(pill.left + 27f, pill.centerY() - 10f)
                arrow.lineTo(pill.left + 44f, pill.centerY())
                arrow.lineTo(pill.left + 27f, pill.centerY() + 10f)
                arrow.close()
                val available = pill.left - 63f
                type(regular, 30f * metaFont)
                val all = details.facts(finish)
                facts = fit(if (text.measureText(all) > available) details.facts("") else all, available)
                type(sans, 24f * metaFont, tracking = .14f)
                source = fit(details.source.uppercase(Locale.ROOT), w - 76f)
                type(display, 94f * metaFont, tracking = -.032f)
                val label = title.take(512).uppercase(Locale.ROOT)
                titleSize = text.textSize * ((available - 4f) / text.measureText(label).coerceAtLeast(1f)).coerceIn(.58f, 1f)
                text.textSize = titleSize
                name = fit(label, available)
            }
        }
    }

    private fun drawImage(canvas: Canvas, bitmap: Bitmap, src: Rect, mark: Boolean) {
        val left = if (kind == Kind.PIN) .38f*w else 0f
        val right = frame.right
        val cx = (right + left) * .5f
        val logo = mark || (src.height() > src.width() && kind != Kind.ROW)
        val ratio = if (logo) min((right-left)*.65f/src.width(), h*.62f/src.height())
            else maxOf((right-left)/src.width(), h/src.height())
        val half = src.width()*ratio*.5f
        val height = src.height()*ratio
        val top = (h-height) * when {
            logo -> if (kind == Kind.FEATURE) .12f else .5f
            src.height() > src.width() -> .12f
            kind == Kind.ROW -> .5f
            else -> .30f
        }
        crop.set(cx-half, top, cx+half, top+height)
        canvas.drawBitmap(bitmap, src, crop, photo)
    }

    private fun progress(c: Canvas, left: Float, right: Float, bottom: Float, color: Int) {
        if (details.progress <= 0f) return
        val size = if (kind == Kind.ROW) 4f else 5f
        fill.color = 0xff303134.toInt()
        c.drawRoundRect(left, bottom-size, right, bottom, 3f, 3f, fill)
        fill.color = color
        c.drawRoundRect(left, bottom-size, left+(right-left)*details.progress, bottom, 3f, 3f, fill)
    }

    private fun stroke(c: Canvas, r: RectF, radius: Float, color: Int, width: Float) {
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = width
        fill.color = color
        c.drawRoundRect(r, radius, radius, fill)
        fill.style = Paint.Style.FILL
    }

    fun draw(c: Canvas, art: Bitmap?, src: Rect, mark: Boolean, icon: Drawable?, focused: Boolean) {
        val save = c.save()
        c.scale(scale, scale)
        val cut = c.save()
        c.clipPath(clip)
        c.drawColor(0xff090909.toInt())
        if (art != null) drawImage(c, art, src, mark)
        shade?.let {
            fill.shader = it
            fill.color = Color.WHITE
            c.drawRect(frame, fill)
            fill.shader = null
        }
        c.restoreToCount(cut)
        stroke(c, frame, radius, 0x36ffffff, 1.25f)
        when (kind) {
            Kind.ROW -> {
                val y = if (details.progress > 0f) 0f else 7f
                type(sans, 33f * rowFont, tracking = -.016f)
                c.drawText(name, 217f, y+39f, text)
                type(regular, 26f * rowFont, 0xffbcbec3.toInt())
                c.drawText(source, 217f, y+77f, text)
                type(regular, 24f * rowFont, 0xffd1d2d5.toInt())
                c.drawText(code, w-text.measureText(code), y+77f, text)
                progress(c, 217f, w, h-8f, 0xfff4f5f6.toInt())
            }
            Kind.PIN -> {
                icon?.apply { setBounds(30, (h/2).toInt()-13, 56, (h/2).toInt()+13); draw(c) }
                type(sans, 33f * metaFont)
                c.drawText(name, 70f, (h-text.ascent()-text.descent())*.5f, text)
            }
            Kind.FEATURE -> {
                val baseline = h - if (facts.isBlank()) 64f else 126f
                type(sans, 24f * metaFont, tracking = .14f)
                c.drawText(source, 37f, baseline - titleSize - 9f, text)
                type(display, titleSize, tracking = -.032f)
                c.drawText(name, 34f, baseline, text)
                type(regular, 30f * metaFont)
                c.drawText(facts, 37f, h-65f, text)
                progress(c, 37f, w-37f, h-30f, tint)
                fill.color = Color.BLACK
                c.drawRoundRect(pill, 32f, 32f, fill)
                stroke(c, pill, 32f, if (focused) Color.WHITE else 0x99ffffff.toInt(), if (focused) 3f else 1.5f)
                fill.color = Color.WHITE
                c.drawPath(arrow, fill)
                type(sans, 30f * metaFont)
                c.drawText(button, pill.left+56f, pill.centerY()-(text.ascent()+text.descent())*.5f, text)
            }
        }
        if (focused && kind != Kind.FEATURE) {
            crop.set(-6f, -6f, w+6f, h+6f)
            stroke(c, crop, radius+6f, Color.WHITE, 3.5f)
        }
        c.restoreToCount(save)
    }
}
