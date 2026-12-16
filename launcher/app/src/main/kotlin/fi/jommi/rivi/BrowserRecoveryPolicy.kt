package fi.jommi.rivi

/** Only these two shortcuts delegate their browsing to TV Bro. Never infer a browser from a label or URL. */
internal object BrowserRecoveryPolicy {
    const val PACKAGE = "com.phlox.tvwebbrowser"
    const val ACTIVITY = "$PACKAGE.activity.main.MainActivity"
    const val MANUAL = "In TV Bro, press Back once to leave direct navigation, then tap a direction to show the cursor."

    fun isBrowserEntry(packageName: String): Boolean = when (packageName) {
        PACKAGE, "dev.zane.pretttv.sevenmovies", "dev.zane.pretttv.globetv" -> true
        else -> false
    }

    fun allowsWindowReset(
        target: String,
        resolvedPackage: String,
        resolvedActivity: String,
        taskAffinity: String?,
        enabledAndExported: Boolean,
        foreground: Boolean,
        busy: Boolean,
    ) = target == PACKAGE && resolvedPackage == PACKAGE && resolvedActivity == ACTIVITY &&
        taskAffinity == PACKAGE && enabledAndExported && foreground && !busy
}
