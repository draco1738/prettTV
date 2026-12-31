package fi.jommi.rivi

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/** Decorative only. Borrow the feature tile's decoded frame, so cancellation, trimming,
 * spoiler protection and the memory budget have just one owner. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed by AfterHoursStage with its existing tile, never inflated from XML.
internal class PanoramaBackdrop(context: Context, private val feature: AfterHoursTile) : View(context) {
    private val fade = Paint()
    private val foot = Paint()
    private val sky = Paint()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val source = Rect()
    private val destination = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= 0 || h <= 0) return
        fade.shader = LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(Color.BLACK, 0xFA000000.toInt(), 0xDB000000.toInt(), 0x38000000, Color.TRANSPARENT),
            floatArrayOf(0f, .09f, .21f, .42f, .62f), Shader.TileMode.CLAMP)
        foot.shader = LinearGradient(0f, h.toFloat(), 0f, h * .55f,
            intArrayOf(Color.BLACK, Color.BLACK, 0xC0000000.toInt(), 0x38000000, Color.TRANSPARENT),
            floatArrayOf(0f, .045f, .32f, .77f, 1f), Shader.TileMode.CLAMP)
        sky.shader = LinearGradient(0f, 0f, 0f, h * .22f, 0x66000000, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val bitmap = feature.frameFor(canvas) ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        feature.sourceRect(bitmap, source)
        val poster = source.width() < source.height()
        val ratio = if (poster) minOf(.43f * w / source.width(), .75f * h / source.height())
            else maxOf(w / source.width(), h / source.height())
        val dw = source.width() * ratio
        val dh = source.height() * ratio
        val x = if (poster) w * .64f - dw * .5f else (w - dw) * .5f
        val y = if (poster) .05f * h else (h - dh) * .34f
        destination.set(x, y, x + dw, y + dh)
        // The parent lets focus rings draw outside tiles. A center-cropped bitmap
        // can be much taller than our fade, so constrain the image locally.
        val checkpoint = canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        canvas.drawBitmap(bitmap, source, destination, bitmapPaint)
        canvas.drawRect(0f, 0f, w, h, fade)
        canvas.drawRect(0f, 0f, w, h, sky)
        canvas.drawRect(0f, 0f, w, h, foot)
        canvas.restoreToCount(checkpoint)
    }
}
