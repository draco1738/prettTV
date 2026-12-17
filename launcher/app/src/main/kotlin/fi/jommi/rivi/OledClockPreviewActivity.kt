package fi.jommi.rivi

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast

internal object OledClockSettings {
    fun show(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val panel = AlertDialog.Builder(activity)
            .setTitle(R.string.oled_clock_name)
            .setMessage(R.string.oled_clock_intro)
            .setPositiveButton(R.string.oled_clock_preview) { _, _ ->
                activity.startActivity(Intent(activity, OledClockPreviewActivity::class.java))
            }
            .setNegativeButton(R.string.oled_clock_settings) { _, _ -> openSettings(activity) }
            .show()
        AppReadability.styleDialog(panel)
    }

    private fun openSettings(activity: Activity) {
        val settings = Intent(Settings.ACTION_DREAM_SETTINGS)
        // Keep the selection entirely in Android. Some TV builds have no public picker.
        val opened = runCatching {
            val flags = PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY
            val systemPicker = activity.packageManager.queryIntentActivities(settings, flags)
                .mapNotNull { it.activityInfo }.firstOrNull { it.exported } ?: return@runCatching false
            activity.startActivity(settings.setClassName(systemPicker.packageName, systemPicker.name))
            true
        }.getOrDefault(false)
        if (!opened) Toast.makeText(activity, R.string.oled_clock_missing, Toast.LENGTH_LONG).show()
    }
}

/** This is an ordinary no-history screen. It cannot activate a dream or alter system settings. */
class OledClockPreviewActivity : Activity() {
    private lateinit var face: OledClockFace

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        face = OledClockFace(this)
        setContentView(face)
    }

    override fun onStart() {
        super.onStart()
        face.start()
    }

    override fun onStop() {
        face.stop()
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
            finish()
            true
        }
        else -> super.onKeyDown(keyCode, event)
    }
}
