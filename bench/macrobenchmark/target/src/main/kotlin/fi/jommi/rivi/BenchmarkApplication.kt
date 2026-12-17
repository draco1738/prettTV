package fi.jommi.rivi

import android.app.Application

class BenchmarkApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        check(packageName == "dev.zane.pretttv.perf")
        // This package has no Internet or listings permissions. Avoid the first-run dialog.
        getSharedPreferences("pretttv", MODE_PRIVATE).edit()
            .putBoolean("tvPermissionAsked", true)
            .putBoolean("discovery", false)
            .putBoolean("weatherEnabled", false)
            .putString("layout", "BALANCED")
            .apply()
    }
}
