package fi.jommi.rivi

import android.app.Activity
import android.os.Build
import android.view.KeyEvent
import android.widget.Toast

/** Only the foreground fallbacks. Volume, voice, Home and ordinary focus always pass through. */
internal class HomeRemoteDispatcher(private val host: Activity, private val open: (String) -> Boolean) {
    private val settingsKeys = SettingsKeyPolicy(Build.MANUFACTURER)
    private val appShortcutKeys = AppShortcutKeyPolicy(Build.MANUFACTURER)

    fun reset() {
        settingsKeys.reset()
        appShortcutKeys.reset()
    }

    fun handle(event: KeyEvent): Boolean {
        // The global helper consumes its gestures before they reach this foreground fallback.
        // Arrows/OK take the direct navigation path without recovery storage or device lookups.
        if(appShortcutKeys.packageFor(event.keyCode)!=null) {
            val appKey=appShortcutKeys.handle(event.action,event.keyCode,event.repeatCount,event.deviceId,event.downTime,
                event.isCanceled,StockRecoveryStore.paused(host),RemoteAppLauncher.isController(event))
            if(appKey!=AppShortcutKeyPolicy.Decision.PASS) {
                if(appKey==AppShortcutKeyPolicy.Decision.OPEN_APP) {
                    val target=appShortcutKeys.packageFor(event.keyCode)
                    if(target!=null && !open(target))
                        Toast.makeText(host,"This shortcut's app is unavailable",Toast.LENGTH_SHORT).show()
                }
                return true
            }
        }
        if(settingsKeys.isSettingsKey(event.keyCode)) {
            val settingsKey=settingsKeys.handle(event.action,event.keyCode,event.repeatCount,event.deviceId,event.downTime,
                event.isCanceled,StockRecoveryStore.paused(host))
            if(settingsKey!=SettingsKeyPolicy.Decision.PASS) {
                if(settingsKey==SettingsKeyPolicy.Decision.OPEN_SETTINGS && !TvSettingsLauncher.open(host))
                    Toast.makeText(host,"Could not open TV settings",Toast.LENGTH_SHORT).show()
                return true
            }
        }
        return false
    }
}
