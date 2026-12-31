package fi.jommi.rivi

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.ViewTreeObserver
import android.view.Window

/** Quiet, local measurements for the current Home instance. No polling, trace files or uploads. */
internal class HomeHealth(private val window:Window, private val worker:Handler, private val workload:HomeWorkload) {
    private val returns = HomeTimings()
    private val moves = HomeTimings()
    private val frames = HomeTimings(240)
    private var homeStart:Long? = null
    private var keyStart:Long? = null
    private var moved = false
    private var firstDraw:Long? = null
    private var warm = false
    private var recording = false
    @Volatile private var exits = "Checking Android exit history…"

    private val frameListener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        if (duration >= 0) {
            val ms = duration / 1_000_000
            frames.record(ms)
            workload.frame(SystemClock.uptimeMillis(), ms)
        }
    }
    private val drawListener = ViewTreeObserver.OnDrawListener {
        if (homeStart != null || moved) {
            val now = SystemClock.uptimeMillis()
            homeStart?.let {
                if (warm) returns.record(now-it) else firstDraw=now-it
                homeStart=null
            }
            if (moved) {
                keyStart?.let { moves.record(now-it) }
                resetInput()
            }
        }
    }

    fun start(isReturn:Boolean, startedAt:Long) {
        warm=isReturn
        homeStart=startedAt
        window.decorView.viewTreeObserver.addOnDrawListener(drawListener)
        recording=runCatching { window.addOnFrameMetricsAvailableListener(frameListener,worker) }.isSuccess
        if (!isReturn) {
            val app=window.context.applicationContext
            worker.post { exits=exitHistory(app) }
        }
    }
    fun stop() {
        homeStart=null
        resetInput()
        window.decorView.viewTreeObserver.removeOnDrawListener(drawListener)
        if (recording) runCatching { window.removeOnFrameMetricsAvailableListener(frameListener) }
        recording=false
    }

    // Only count a key that synchronously changed focus, through the next draw.
    fun beginKey(eventTime:Long) { if(!moved) keyStart=eventTime }
    fun focusChanged() { if(keyStart!=null) moved=true }
    fun finishKey() { if(!moved) keyStart=null }
    fun resetInput() { keyStart=null; moved=false }

    fun report():String {
        val frame=frames.snapshot()
        return listOf(
            "First Home draw   " + (firstDraw?.let { "$it ms" } ?: "No sample yet"),
            "Back to Home   " + returns.snapshot().label(),
            "D-pad to draw   " + moves.snapshot().label(),
            "Frame duration   " + frame.label(),
            "Frames of 50 ms or more   ${frame.slow} of ${frame.size}",
            if (workload.constrained(SystemClock.uptimeMillis())) "Artwork preloading paused" else "Artwork preloading adaptive",
            exits,
            "Timings stay in memory on this TV. Exit counts come from Android."
        ).joinToString("\n")
    }

    private fun exitHistory(app:Context):String {
        if (Build.VERSION.SDK_INT < 30) return "Exit history requires Android 11 or newer."
        return try {
            val manager=app.getSystemService(ActivityManager::class.java) ?: return "Exit history unavailable"
            val recent=manager.getHistoricalProcessExitReasons(app.packageName,0,16)
            val crashes=recent.count { it.reason==ApplicationExitInfo.REASON_CRASH ||
                it.reason==ApplicationExitInfo.REASON_CRASH_NATIVE }
            val hangs=recent.count { it.reason==ApplicationExitInfo.REASON_ANR }
            "Last ${recent.size} recorded exits   $crashes crashes · $hangs unresponsive"
        } catch (_:Exception) { "Exit history unavailable" }
    }
}
