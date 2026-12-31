package fi.jommi.rivi

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast

/** Only runs for an explicitly configured launch from Home. No background app monitoring. */
internal class AppAudioRouter(
    private val host: Activity,
    private val panel: HomeSettingsController,
    private val usable: () -> Boolean,
) {
    private val prefs by lazy { host.getSharedPreferences("prett-app-audio", Context.MODE_PRIVATE) }
    private val ui = Handler(Looper.getMainLooper())
    private var sequence = 0L
    private var dialog: AlertDialog? = null
    private var switching = false

    private fun target(app: AppEntry): TvAudioOutput? {
        if (HomeModes.paused(host)) return null
        return AppAudioPolicy.target(prefs.getString(app.packageName, null), false)
    }

    fun label(app: AppEntry) = "Audio on launch · " + (target(app)?.label ?: "Keep current")

    fun configure(app: AppEntry) {
        if (!usable() || HomeModes.paused(host)) return
        val generation = SettingsBackupGuard.generation
        val current = target(app)
        val options = listOf(null) + TvAudioOutput.entries
        panel.show(app.label + " · Audio on launch", options.map { output ->
            val name = output?.label ?: "Keep current output"
            (if (output == current) "$name · selected" else name) to {
                if (usable() && !HomeModes.paused(host)) SettingsBackupGuard.tryWrite(generation) {
                    val edit = prefs.edit()
                    if (output == null) edit.remove(app.packageName) else edit.putString(app.packageName, output.name)
                    edit.apply()
                    Toast.makeText(host, if (output == null) "Audio rule cleared"
                        else "Home will check " + output.label + " before opening " + app.label, Toast.LENGTH_SHORT).show()
                }
                Unit
            }
        })
    }

    fun cancel() {
        sequence++
        ui.removeCallbacksAndMessages(null)
        if (switching) BluetoothControlSession.cancel(host)
        switching = false
        dialog?.dismiss()
        dialog = null
    }

    fun launch(app: AppEntry, open: () -> Unit) {
        if (!usable() || dialog != null) return
        val output = target(app) ?: return open()
        val token = ++sequence
        val epoch = SettingsBackupGuard.generation
        val mode = HomeModes.generation(host)
        fun current() = token == sequence && usable() && epoch == SettingsBackupGuard.generation &&
            mode == HomeModes.generation(host) && !HomeModes.paused(host)
        fun close() { dialog?.dismiss(); dialog = null }
        fun complete(verified: Boolean) {
            if (token != sequence) return
            switching = false
            close()
            if (!current()) return
            if (verified) {
                sequence++
                open()
                return
            }
            // Never assume speaker playback is acceptable if a headset is unavailable.
            dialog = AlertDialog.Builder(host).setTitle("Check audio output")
                .setMessage("Couldn’t confirm " + output.label + ". Check the TV’s current output before continuing.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Open anyway") { _, _ -> if (current()) { sequence++; open() } }
                .create().also { fallback ->
                    fallback.setOnDismissListener { if (dialog === fallback) dialog = null }
                    fallback.show()
                    AppReadability.styleDialog(fallback)
                    fallback.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus()
                }
        }
        dialog = AlertDialog.Builder(host).setTitle(app.label).setMessage("Checking " + output.label + "…")
            .setNegativeButton("Cancel") { _, _ -> cancel() }.setOnCancelListener { cancel() }.show()
            .also { AppReadability.styleDialog(it) }
        // A short radio status check may already own the connection when Home first appears.
        val until = SystemClock.uptimeMillis() + 1_500
        fun attempt() {
            if (token != sequence) return
            if (!current()) return cancel()
            if (BluetoothControlSession.busy && SystemClock.uptimeMillis() < until) {
                ui.postDelayed({ attempt() }, 100)
                return
            }
            switching = BluetoothControlSession.forLaunch(host, output, ::complete)
            if (!switching) complete(false)
        }
        attempt()
    }
}
