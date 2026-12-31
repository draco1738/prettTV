package fi.jommi.rivi

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/**
 * Only the Home startup interval is armed. The fallback covers Android 8–10 and firmware
 * with disabled exit history. Its tiny record contains timestamps only, outside backups.
 */
internal class HomeStartupGuard(private val app: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val disarm = Runnable { stop() }
    private var recorder: StartupCrashRecorder? = null
    private var downstream: Thread.UncaughtExceptionHandler? = null
    private var marked = false
    private val history get() = File(app.noBackupFilesDir, "home-startup-v1")

    fun begin(): Boolean {
        val now = System.currentTimeMillis()
        val installedAt = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime }
            .getOrDefault(0L).takeIf { it in 1..now } ?: 0L
        val (resetAt, previous) = read()
        val cutoff = maxOf(installedAt, resetAt.takeIf { it in 1..now } ?: 0L)
        val recent = StartupCrashPolicy.recent(now, cutoff, previous + systemCrashes())
        if (recent.size >= StartupCrashPolicy.LIMIT) return true

        val started = SystemClock.elapsedRealtime()
        val thread = Looper.getMainLooper().thread
        thread.uncaughtExceptionHandler?.let { original ->
            val listener = StartupCrashRecorder(original, {
                SystemClock.elapsedRealtime() - started in 0..StartupCrashPolicy.STARTUP_MS
            }) { write(cutoff, listOf(now) + recent) }
            runCatching {
                thread.uncaughtExceptionHandler = listener
                downstream = original
                recorder = listener
            }
        }
        if (Build.VERSION.SDK_INT >= 30) {
            marked = runCatching {
                val manager = app.getSystemService(ActivityManager::class.java) ?: return@runCatching false
                manager.setProcessStateSummary(StartupCrashPolicy.marker(now))
                true
            }.getOrDefault(false)
        }
        main.postDelayed(disarm, StartupCrashPolicy.STARTUP_MS)
        return false
    }

    fun stop() {
        main.removeCallbacks(disarm)
        recorder?.let { current ->
            current.disarm()
            val thread = Looper.getMainLooper().thread
            if (thread.uncaughtExceptionHandler === current) {
                downstream?.let { original -> runCatching { thread.uncaughtExceptionHandler = original } }
            }
        }
        recorder = null
        downstream = null
        if (marked && Build.VERSION.SDK_INT >= 30) {
            marked = false
            runCatching { app.getSystemService(ActivityManager::class.java)?.setProcessStateSummary(null) }
        }
    }

    /** A deliberate retry must not immediately reenter Safe Home from the same records. */
    fun reset(): Boolean = runCatching { write(System.currentTimeMillis(), emptyList()) }.isSuccess

    private fun systemCrashes(): List<Long> {
        if (Build.VERSION.SDK_INT < 30) return emptyList()
        return runCatching {
            val service = app.getSystemService(ActivityManager::class.java) ?: return emptyList()
            service.getHistoricalProcessExitReasons(app.packageName, 0, 12).mapNotNull { exit ->
                val crash = exit.reason == ApplicationExitInfo.REASON_CRASH ||
                    exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE || exit.reason == ApplicationExitInfo.REASON_ANR
                StartupCrashPolicy.markedStart(exit.processStateSummary, crash, exit.timestamp)
            }
        }.getOrDefault(emptyList())
    }

    private fun read(): Pair<Long, List<Long>> = try {
        DataInputStream(history.inputStream().buffered()).use { input ->
            val cutoff = input.readLong()
            val count = input.readInt()
            require(count in 0..StartupCrashPolicy.LIMIT)
            cutoff to List(count) { input.readLong() }
        }
    } catch (_: Exception) {
        0L to emptyList()
    }

    private fun write(cutoff: Long, launches: List<Long>) {
        DataOutputStream(history.outputStream().buffered()).use { output ->
            output.writeLong(cutoff)
            output.writeInt(launches.size)
            launches.forEach(output::writeLong)
        }
    }
}
