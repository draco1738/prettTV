package fi.jommi.rivi

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Button

/** A single remote target. Null number selects the wide episode still, otherwise a Desk shortcut. */
@android.annotation.SuppressLint("ViewConstructor") // Created in code with the current Home scale, never inflated from XML.
internal class AfterHoursTile(context: Context, private val scale: Float, private val panorama: Boolean,
    split: SplitPainter.Kind? = null,
) : View(context) {
    private val painter = split?.let { SplitPainter(context, scale, it) }
    private var program: Program? = null
    fun setProgram(value: Program?) { program = value }
    private val font = resources.getFont(R.font.barlow_semibold)
    private val fontScale = resources.configuration.fontScale.coerceIn(.85f, 1.5f)
    private val quiet = context.getSharedPreferences("pretttv", Context.MODE_PRIVATE).getBoolean("quietMotion", false)
    private val caption = labelPaint().apply { setShadowLayer(px(6f), 0f, px(1f), 0x99000000.toInt()) }
    private val actionText = labelPaint()
    private val finishPaint = labelPaint().apply {
        textSize = px(23f) * fontScale
        letterSpacing = .08f
        color = 0xFFD4E6F5.toInt()
        setShadowLayer(px(5f), 0f, px(1f), Color.BLACK)
    }
    private var finish = ""
    private var icon: android.graphics.drawable.Drawable? = null
    private var iconRes = 0
    var refreshBackdrop: (() -> Unit)? = null

    fun setFinish(value: String) {
        if (value == finish) return
        finish = value
        painter?.bind(title, action, program, finish)
        invalidate()
    }

    fun pinIcon(res: Int) {
        if (iconRes == res) return
        iconRes = res
        icon = context.getDrawable(res)?.mutate()
        invalidate()
    }
    private val badgeText = labelPaint().apply {
        textAlign = Paint.Align.CENTER
        textSize = px(24f) * fontScale.coerceAtMost(1.24f)
    }
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val backgroundPaint = Paint()
    private val shade = Paint()
    private val sideShade = Paint()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bounds = RectF()
    private val destination = RectF()
    private val sceneRect = Rect()
    private var scene: Int? = null
    fun keepMark(keep: Set<Bitmap>) {
        if (mark !in keep) { mark = null; invalidate() }
    }
    fun offerMark(budget: HomeArtBudget<Bitmap>) {
        mark?.takeUnless { it.isRecycled }?.let { budget.offer(it, it.allocationByteCount) }
    }
    private val outline = RectF()
    private val pill = RectF()
    private val clip = Path()
    private val triangle = Path()
    private var image: Bitmap? = null
    private var mark: Bitmap? = null
    private var title = ""
    private var action = ""
    private var badge: String? = null
    private val hero get() = badge == null
    private var visibleTitle = ""
    private var visibleAction = ""
    private var labelX = 0f
    private var labelY = 0f
    private var actionX = 0f
    private var actionY = 0f
    private var depth = 1f
    private var focusAnimation: ValueAnimator? = null
    private val ease = DecelerateInterpolator()

    init {
        id = generateViewId()
        isFocusable = true
        isClickable = true
        setDefaultFocusHighlightEnabled(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    fun bind(title: String, action: String?, number: Int?, image: Bitmap?, mark: Bitmap? = null, scene: Int? = null) {
        this.scene = scene
        val wasHero = hero
        this.title = title.trim().replace('\n', ' ').replace('\r', ' ')
        this.action = action.orEmpty().trim().replace('\n', ' ').replace('\r', ' ')
        badge = number?.toString()
        this.mark = mark?.takeUnless { it.isRecycled }
        this.image = image?.takeUnless { it.isRecycled }
        refreshBackdrop?.invoke()
        contentDescription = listOfNotNull(badge?.let { "Shortcut $it" }, this.title, this.action)
            .filter(String::isNotBlank).joinToString(", ")
        painter?.bind(this.title, this.action, program, finish)
        if (wasHero != hero) prepareSurface()
        prepareLabels()
        invalidate()
    }

    /** The artwork cache owns these bitmaps. Rebinding or trimming a tile only drops its reference. */
    fun setArtwork(image: Bitmap?) {
        val next = image?.takeUnless { it.isRecycled }
        if (this.image === next) return
        this.image = next
        refreshBackdrop?.invoke()
        invalidate()
    }

    private fun px(value: Float) = value * scale
    private fun labelPaint() = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Color.WHITE
        typeface = font
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        bounds.set(0f, 0f, w.toFloat(), h.toFloat())
        painter?.resize(w, h)
        prepareSurface()
        prepareLabels()
    }

    private fun prepareSurface() {
        if (painter != null) return
        if (bounds.isEmpty) return
        val w = bounds.width()
        val h = bounds.height()
        clip.rewind()
        clip.addRoundRect(bounds, px(13f), px(13f), Path.Direction.CW)
        backgroundPaint.shader = RadialGradient(w * .5f, h * .35f, w * .62f,
            0xFF1A1C20.toInt(), 0xFF070709.toInt(), Shader.TileMode.CLAMP)
        shade.shader = LinearGradient(0f, h, 0f, h * if (hero) .62f else .31f,
            if (hero) 0xBB000000.toInt() else 0xEE000000.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        sideShade.shader = LinearGradient(0f, 0f, w * .4f, 0f, 0x33000000, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }

    /** Measure only on bind or resize. Long labels shrink modestly, then end with an ellipsis. */
    private fun prepareLabels() {
        if (painter != null) return
        if (bounds.isEmpty) return
        val w = bounds.width()
        val h = bounds.height()
        pill.setEmpty()
        triangle.rewind()
        if (hero && action.isNotEmpty()) {
            actionText.textSize = px(if (panorama) 27f else 29f) * fontScale
            val limit = minOf(w * .4f, px(365f)) - px(92f)
            visibleAction = TextUtils.ellipsize(action, actionText, limit.coerceAtLeast(1f), TextUtils.TruncateAt.END).toString()
            val pillWidth = px(92f) + actionText.measureText(visibleAction)
            val right = w - px(if (panorama) 12f else 31f)
            val bottom = h - px(if (panorama) 35f else 28f)
            pill.set(right - pillWidth, bottom - maxOf(px(if (panorama) 56f else 61f), actionText.textSize + px(24f)), right, bottom)
            val x = pill.left + px(28.5f)
            val y = pill.centerY()
            triangle.moveTo(x + px(3f), y - px(9f))
            triangle.lineTo(x + px(19f), y)
            triangle.lineTo(x + px(3f), y + px(9f))
            triangle.close()
            actionX = x + px(35f)
            actionY = y - (actionText.ascent() + actionText.descent()) * .5f
        }
        labelX = px(when { panorama && hero -> 28f; panorama -> 65f; hero -> 33f; else -> 21f })
        val right = if (pill.isEmpty) w - px(if (hero) 33f else 14f) else pill.left - px(28f)
        val available = (right - labelX).coerceAtLeast(1f)
        caption.letterSpacing = if (hero) -.01f else -.0167f
        caption.textSize = px(when { panorama && hero -> 47f; hero -> 35f; panorama -> 32f; else -> 33f }) * fontScale
        val measured = caption.measureText(title)
        if (measured > available) caption.textSize *= (available / measured).coerceAtLeast(.79f)
        visibleTitle = TextUtils.ellipsize(title, caption, available, TextUtils.TruncateAt.END).toString()
        val centerY = if (hero && !pill.isEmpty) pill.centerY() else
            h - px(if (hero) 37f else 18f) - caption.textSize * .6f
        labelY = centerY - (caption.ascent() + caption.descent()) * .5f
    }

    fun frameFor(canvas: Canvas) = image.usableOn(canvas)

    fun sourceRect(art: Bitmap, rect: Rect) {
        val panel = scene
        if (panel == null || art.width < 2 || art.height < 2) rect.set(0, 0, art.width, art.height) else {
            val left = panel % 2 * (art.width / 2)
            val top = panel / 2 * (art.height / 2)
            rect.set(left, top, left + art.width / 2, top + art.height / 2)
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (bounds.isEmpty) return
        painter?.let {
            val art = frameFor(canvas)
            val bitmap = art ?: mark.usableOn(canvas)
            if (bitmap != null) sourceRect(bitmap, sceneRect)
            it.draw(canvas, bitmap, sceneRect, art == null, icon, isFocused)
            return
        }
        if (panorama && hero) {
            if (finish.isNotEmpty()) {
                if (visibleTitle.isEmpty() && !pill.isEmpty) {
                    val x = pill.left - px(28f) - finishPaint.measureText(finish)
                    val y = pill.centerY() - (finishPaint.ascent() + finishPaint.descent()) * .5f
                    canvas.drawText(finish, x, y, finishPaint)
                } else canvas.drawText(finish, labelX, labelY + caption.ascent() - px(9f), finishPaint)
            }
            canvas.drawText(visibleTitle, labelX, labelY, caption)
            if (!pill.isEmpty) drawAction(canvas)
            return
        }
        val saved = canvas.save()
        canvas.clipPath(clip)
        canvas.drawColor(0xFF0B0B0D.toInt())
        val art = frameFor(canvas)
        val appPin = panorama && art == null && mark != null
        if (art != null && art.width >= art.height) {
            sourceRect(art, sceneRect)
            val ratio = maxOf(width.toFloat() / sceneRect.width(), height.toFloat() / sceneRect.height()) * depth
            val w = sceneRect.width() * ratio
            val h = sceneRect.height() * ratio
            // Keep faces in the upper third on the shallow stage. Cinema and pins center the crop.
            val yBias = if (hero && width > height * 2f) .35f else .5f
            val x = (width - w) * .5f
            val y = (height - h) * yBias
            destination.set(x, y, x + w, y + h)
            canvas.drawBitmap(art, sceneRect, destination, imagePaint)
        } else {
            if (appPin) canvas.drawColor(Color.BLACK) else canvas.drawRect(bounds, backgroundPaint)
            // Fit portrait posters and app marks without slicing off lettering or faces.
            val logo = art ?: mark.usableOn(canvas)
            if (logo != null) {
                val maxW = width * if (hero) .54f else .64f
                val maxH = height * if (art != null) .69f else .45f
                val ratio = minOf(maxW / logo.width, maxH / logo.height)
                val x = bounds.centerX()
                val y = height * .4f
                val dx = logo.width * ratio * .5f
                val dy = logo.height * ratio * .5f
                destination.set(x - dx, y - dy, x + dx, y + dy)
                canvas.drawBitmap(logo, null, destination, imagePaint)
            }
        }
        if (!appPin) {
            canvas.drawRect(bounds, shade)
            if (!hero) canvas.drawRect(bounds, sideShade)
        }
        canvas.drawText(visibleTitle, labelX, labelY, caption)
        val number = badge
        if (panorama) {
            val cy = labelY + (caption.ascent() + caption.descent()) * .5f
            icon?.apply {
                setBounds(px(22f).toInt(), (cy - px(15f)).toInt(), px(52f).toInt(), (cy + px(15f)).toInt())
                draw(canvas)
            }
        } else if (number != null) drawBadge(canvas, number) else if (!pill.isEmpty) drawAction(canvas)
        canvas.restoreToCount(saved)
        drawOutline(canvas)
    }

    private fun Bitmap?.usableOn(canvas: Canvas): Bitmap? = this?.takeIf {
        !it.isRecycled && (canvas.isHardwareAccelerated || it.config != Bitmap.Config.HARDWARE)
    }

    private fun drawBadge(canvas: Canvas, value: String) {
        val x = px(38.5f)
        val y = px(37.5f)
        fill.color = 0xCC000000.toInt()
        canvas.drawCircle(x, y, px(20.5f), fill)
        stroke.color = 0xB3FFFFFF.toInt()
        stroke.strokeWidth = px(1.5f)
        canvas.drawCircle(x, y, px(19.75f), stroke)
        canvas.drawText(value, x, y - (badgeText.ascent() + badgeText.descent()) * .5f, badgeText)
    }

    private fun drawAction(canvas: Canvas) {
        val radius = pill.height() * .5f
        if (isFocused && panorama) {
            outline.set(pill)
            outline.inset(-px(6f), -px(6f))
            stroke.color = finishPaint.color
            stroke.strokeWidth = px(3f)
            canvas.drawRoundRect(outline, radius + px(6f), radius + px(6f), stroke)
        }
        fill.color = if (isFocused) (if (panorama) finishPaint.color else Color.WHITE) else 0xDD060707.toInt()
        canvas.drawRoundRect(pill, radius, radius, fill)
        stroke.color = 0x9BFFFFFF.toInt()
        stroke.strokeWidth = px(1.5f)
        canvas.drawRoundRect(pill, radius, radius, stroke)
        fill.color = if (isFocused) Color.BLACK else Color.WHITE
        actionText.color = fill.color
        canvas.drawPath(triangle, fill)
        canvas.drawText(visibleAction, actionX, actionY, actionText)
    }

    private fun drawOutline(canvas: Canvas) {
        val focused = isFocused && isEnabled
        val outside = focused && (parent as? ViewGroup)?.clipChildren == false
        stroke.strokeWidth = if (focused) px(4f) else px(1.5f).coerceAtLeast(1f)
        stroke.color = if (focused) Color.WHITE else 0x24FFFFFF
        val inset = if (outside) -px(6f) else stroke.strokeWidth * .5f
        outline.set(bounds)
        outline.inset(inset, inset)
        canvas.drawRoundRect(outline, px(13f) - inset, px(13f) - inset, stroke)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        focusAnimation?.cancel()
        val animate = painter == null && !(panorama && hero) && !quiet && ValueAnimator.areAnimatorsEnabled() && isAttachedToWindow && isShown
        val target = if (animate && gainFocus) 1.016f else 1f
        if (animate && image != null && depth != target) {
            focusAnimation = ValueAnimator.ofFloat(depth, target).apply {
                duration = if (gainFocus) CardStyle.FOCUS_IN_MS else CardStyle.FOCUS_OUT_MS
                interpolator = ease
                addUpdateListener { depth = it.animatedValue as Float; invalidate() }
                start()
            }
        } else depth = target
        invalidate()
    }

    override fun onDetachedFromWindow() {
        focusAnimation?.cancel()
        focusAnimation = null
        depth = 1f
        super.onDetachedFromWindow()
    }
}
