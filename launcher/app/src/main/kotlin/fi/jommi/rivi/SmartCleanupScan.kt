package fi.jommi.rivi

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.StatFs
import android.provider.Settings
import fi.jommi.rivi.SmartCleanupPolicy.App

/** On-demand only. Nothing here requests usage access or persists a second usage history. */
internal class SmartCleanupScan(private val context: Context) {
    data class Report(
        val space: SmartCleanupPolicy.Space?,
        val artwork: ArtworkDiskCache.Cleanup?,
        val apps: List<App>?,
    )

    private val pm = context.packageManager

    fun read() = Report(
        runCatching { StatFs(context.filesDir.path).run { SmartCleanupPolicy.space(availableBytes, totalBytes) } }.getOrNull(),
        runCatching { ArtworkDiskCache.Cleanup.review(context.cacheDir) }.getOrNull(),
        runCatching { apps() }.getOrNull(),
    )

    @Suppress("DEPRECATION")
    private fun usageAllowed(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val op = AppOpsManager.OPSTR_GET_USAGE_STATS
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(op, Process.myUid(), context.packageName)
        } else ops.checkOpNoThrow(op, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED || (mode == AppOpsManager.MODE_DEFAULT &&
            context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED)
    }

    private fun apps(): List<App> {
        val now = System.currentTimeMillis()
        val recent = runCatching { Prefs(context).recentOrder() }.getOrDefault(emptyMap())
        val access = runCatching { usageAllowed() }.getOrDefault(false)
        val usage = if (access) runCatching {
            context.getSystemService(UsageStatsManager::class.java)
                ?.queryAndAggregateUsageStats(now - 365 * SmartCleanupPolicy.DAY, now)
        }.getOrNull() else null
        val storage = if (access) runCatching { context.getSystemService(StorageStatsManager::class.java) }.getOrNull() else null
        val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DISABLED_COMPONENTS).mapNotNull { it.activityInfo?.packageName }.toSet()
        return AppRepository(context).discover().mapNotNull { entry ->
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val pkg = entry.packageName
            val details = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: return@mapNotNull null
            val info = details.applicationInfo ?: return@mapNotNull null
            if (!info.enabled || !AppForceStopPolicy.allowed(pkg, context.packageName, info.uid % 100_000,
                    info.flags and ApplicationInfo.FLAG_PERSISTENT != 0, pkg in homes)) return@mapNotNull null
            val cache = runCatching {
                storage?.queryStatsForPackage(info.storageUuid, pkg, Process.myUserHandle())?.cacheBytes?.takeIf { it >= 0 }
            }.getOrNull()
            val label = entry.label.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
                .trim().take(80).ifBlank { pkg }
            App(pkg, label, info.uid, details.firstInstallTime, SmartCleanupPolicy.usage(now, details.firstInstallTime,
                usage?.get(pkg)?.lastTimeUsed, recent[entry.key]), cache)
        }.sortedWith(SmartCleanupPolicy.order)
    }

    /** Resolve only a system settings activity and re-check identity after returning from other apps. */
    fun appInfo(app: App): Intent? {
        if (!AppForceStopPolicy.validPackage(app.packageName) || app.packageName == context.packageName) return null
        val details = pm.getPackageInfo(app.packageName, 0)
        if (details.applicationInfo?.uid != app.uid || details.firstInstallTime != app.installed) return null
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.packageName, null))
        val settings = pm.queryIntentActivities(intent, PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)
            .mapNotNull { it.activityInfo }
            .firstOrNull { it.exported && it.enabled && (it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 }
            ?: return null
        return intent.setComponent(ComponentName(settings.packageName, settings.name))
    }
}
