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

    @Synchronized
    private fun change(context: Context, key: String, enabled: Boolean): Boolean {
        val prefs = store(context)
        if (prefs.getBoolean(key, false) == enabled) return true
        // Change the boundary atomically. A worker from before a complete guest session
        // must still fail its generation check after the owner's Home has returned.
        prefs.edit().putBoolean(key, enabled).putLong("generation", generation(context) + 1).apply()
        return true
    }
}
