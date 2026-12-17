package fi.jommi.rivi

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.service.dreams.DreamService
import android.text.format.DateFormat
import android.view.View
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

/** Opt-in via Android's screensaver picker. Never changes the configured dream or wake policy. */
class OledClockDreamService : DreamService() {
    private var face: OledClockFace? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isFullscreen = true
        isScreenBright = false
        isInteractive = false
        face = OledClockFace(this).also { setContentView(it) }
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        face?.start()
    }

    override fun onDreamingStopped() {
        face?.stop()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        face?.stop()
        face = null
        super.onDetachedFromWindow()
    }
}

/** Shared by the system dream and its local preview. Never starts the network weather repository. */
internal class OledClockFace(context: Context) : View(context) {
    private val prefs = WeatherPreferences(context.getSharedPreferences("pretttv", Context.MODE_PRIVATE))
    private val handler = Handler(Looper.getMainLooper())
    private val hour = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = resources.getFont(R.font.barlow_regular)
        textAlign = Paint.Align.CENTER
        color = PrettTvColors.SECONDARY
    }
    private val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = resources.getFont(R.font.barlow_semibold)
        textAlign = Paint.Align.CENTER
        color = PrettTvColors.DISABLED
    }
    private var now = 0L
    private var time = ""
    private var date = ""
    private var active = false
    private var session = 0L
    private var cache: WeatherCache? = null
    private val tick = Runnable { refresh() }

    init {
        setBackgroundColor(PrettTvColors.BACKGROUND)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    private fun paused() = HomeModes.paused(context) || SettingsBackupGuard.busy || SettingsBackupGuard.recoveryRequired

    fun start() {
        if (active) return
        active = true
        val token = ++session
        refresh()
        if (paused() || !prefs.enabled || prefs.location == null) return
        val store = WeatherCacheStore(File(context.filesDir, "weather-cache-v1.bin"))
        // A single bounded local read per session. An expired observation drops away on a tick.
        Thread({
            val saved = store.load() ?: return@Thread
            handler.post {
                if (active && session == token && !paused()) {
                    cache = saved
                    refresh()
                }
            }
        }, "prettTV-clock-cache").start()
    }

    fun stop() {
        active = false
        ++session
        handler.removeCallbacksAndMessages(null)
        cache = null
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    private fun refresh() {
        if (!active) return
        now = System.currentTimeMillis()
        val instant = Date(now)
        val locale = resources.configuration.locales[0]
        val pattern = DateFormat.getBestDateTimePattern(locale, "EEEMMMd")
        time = DateFormat.getTimeFormat(context).format(instant)
        val day = SimpleDateFormat(pattern, locale).format(instant)
        val temperature = OledClockPolicy.temperature(now, cache, prefs.location, prefs.units, prefs.enabled, paused())
        date = if (temperature == null) day else resources.getString(R.string.oled_clock_detail, day, temperature)
        contentDescription = "$time, $date"
        invalidate()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, OledClockPolicy.nextTick(now))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (time.isEmpty() || width == 0 || height == 0) return
        val scale = minOf(width / 1920f, height / 1080f) * resources.configuration.fontScale
        hour.textSize = 148f * scale
        detail.textSize = 40f * scale
        val clockWidth = maxOf(hour.measureText(time), detail.measureText(date)).coerceAtLeast(1f)
        val clockHeight = hour.descent() - hour.ascent() + detail.descent() - detail.ascent()
        val fit = minOf(1f, width * .72f / clockWidth, height * .62f / clockHeight)
        val roomX = width * .80f - clockWidth * fit
        val roomY = height * .80f - clockHeight * fit
        val x = width * .10f + OledClockPolicy.offset(now, roomX.toInt(), true)
        val y = height * .10f + OledClockPolicy.offset(now, roomY.toInt(), false)
        canvas.save()
        canvas.translate(x + clockWidth * fit / 2f, y)
        canvas.scale(fit, fit)
        canvas.drawText(time, 0f, -hour.ascent(), hour)
        canvas.drawText(date, 0f, hour.descent() - hour.ascent() - detail.ascent(), detail)
        canvas.restore()
    }
}
