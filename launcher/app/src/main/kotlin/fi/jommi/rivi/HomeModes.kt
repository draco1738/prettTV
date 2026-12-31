package fi.jommi.rivi

import android.content.Context

/** Device-local session state, deliberately outside exports and cloud restore. */
internal object HomeModes {
    private fun store(context: Context) = context.getSharedPreferences("prett-home-modes", Context.MODE_PRIVATE)
    fun guest(context: Context) = store(context).getBoolean("guest", false)
    fun safe(context: Context) = store(context).getBoolean("safe", false)
    fun paused(context: Context) = guest(context) || safe(context)
    fun generation(context: Context) = store(context).getLong("generation", 0L)

    fun setGuest(context: Context, enabled: Boolean) = change(context, "guest", enabled)
    fun setSafe(context: Context, enabled: Boolean) = change(context, "safe", enabled)
    fun automaticSince(context: Context) = store(context).getLong("safeSince", 0L)
    fun enterAutomatic(context: Context) = change(context, "safe", true, System.currentTimeMillis())

    @Synchronized
    private fun change(context: Context, key: String, enabled: Boolean, since: Long = 0L): Boolean {
        val prefs = store(context)
        if (prefs.getBoolean(key, false) == enabled) return true
        // Change the boundary atomically. A worker from before a complete guest session
        // must still fail its generation check after the owner's Home has returned.
        val edit = prefs.edit().putBoolean(key, enabled).putLong("generation", generation(context) + 1)
        if (key == "safe") {
            if (enabled && since > 0L) edit.putLong("safeSince", since) else edit.remove("safeSince")
        }
        edit.apply()
        return true
    }
}
