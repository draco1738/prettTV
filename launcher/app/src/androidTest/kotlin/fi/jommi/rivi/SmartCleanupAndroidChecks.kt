package fi.jommi.rivi

import android.app.Dialog
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ListView
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicReference

internal object SmartCleanupAndroidChecks {
    fun run(i: Instrumentation, test: (String, () -> Unit) -> Unit) {
        val context = i.targetContext
        check(context.packageName == "dev.zane.pretttv.stability")
        val pm = context.packageManager
        val screen = ComponentName(context, SmartCleanupActivity::class.java)
        check(!pm.getActivityInfo(screen, 0).exported)
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "cleanup-fixture-").toFile()
        val art = File(root, "art")
        val cache = ArtworkDiskCache(art)
        val keep = File(root, "keep")
        val first = byteArrayOf(1, 2, 3)
        var launched: SmartCleanupActivity? = null
        try {
            keep.writeText("safe")
            cache.write("review", first)
            val activity = i.startActivitySync(Intent().setComponent(screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                as SmartCleanupActivity
            launched = activity
            fun field(name: String) = SmartCleanupActivity::class.java.getDeclaredField(name).apply { isAccessible = true }
            fun ready() = activity.hasWindowFocus() && field("busy").get(activity) == false
            waitFor(i) { ready() }
            test("Cleanup is internal and App info targets only the selected package in system settings") {
                val apps = main(i) {
                    val list = field("list").get(activity) as ListView
                    val refresh = field("refresh").get(activity) as Button
                    check(refresh.hasFocus())
                    check(refresh.nextFocusRightId == list.id && list.nextFocusLeftId == refresh.id)
                    (0 until list.count).map { list.getItemAtPosition(it) as SmartCleanupPolicy.App }
                }
                check(apps == apps.sortedWith(SmartCleanupPolicy.order))
                check(apps.none { it.packageName == context.packageName })
                val scanner = SmartCleanupScan(context)
                val invalid = SmartCleanupPolicy.App(context.packageName, "", 0, 0L, null, null)
                check(scanner.appInfo(invalid) == null && scanner.appInfo(invalid.copy(packageName = "bad/target")) == null)
                apps.firstOrNull()?.let { app ->
                    check(scanner.appInfo(app.copy(uid = -1)) == null)
                    scanner.appInfo(app)?.let { intent ->
                        check(intent.action == Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                        check(intent.data?.scheme == "package" && intent.data?.schemeSpecificPart == app.packageName)
                        val target = pm.getActivityInfo(checkNotNull(intent.component), 0)
                        check(target.exported && target.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0)
                    }
                }
            }
            // The real scan is read-only. Swap in the private fixture before showing any confirmation.
            val snapshot = checkNotNull(ArtworkDiskCache.Cleanup.review(root))
            check(snapshot.count == 1)
            fun showConfirmation(): Dialog {
                val dialog = main(i) {
                    check(ready())
                    field("review").set(activity, snapshot)
                    val button = field("clear").get(activity) as Button
                    button.visibility = View.VISIBLE
                    check(button.performClick())
                    field("confirmation").get(activity) as Dialog
                }
                waitFor(i) { dialog.isShowing && dialog.window?.decorView?.hasWindowFocus() == true }
                return dialog
            }
            test("Cleanup confirmation focuses Cancel and preserves the reviewed image") {
                val dialog = showConfirmation()
                main(i) {
                    val cancel = dialog.currentFocus as Button
                    check(cancel.text == "Cancel" && cancel.performClick())
                }
                waitFor(i) { ready() && field("confirmation").get(activity) == null }
                check(cache.read("review")?.contentEquals(first) == true && keep.readText() == "safe")
            }
            test("Confirmed cleanup removes just the reviewed fixture and leaves new artwork intact") {
                val dialog = showConfirmation()
                cache.write("new", first)
                main(i) {
                    check(field("review").get(activity) === snapshot)
                    val accept = buttons(checkNotNull(dialog.window).decorView).single { it.text == "Clear artwork" }
                    check(accept.performClick())
                }
                waitFor(i) { ready() && field("confirmation").get(activity) == null }
                check(cache.read("review") == null)
                check(cache.read("new")?.contentEquals(first) == true && keep.readText() == "safe")
            }
        } finally {
            main(i) { launched?.finish() }
            i.waitForIdleSync()
            cache.discard("review")
            cache.discard("new")
            keep.delete()
            art.delete()
            root.delete()
        }
    }

    private fun buttons(view: View): List<Button> = when (view) {
        is Button -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { buttons(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun waitFor(i: Instrumentation, ready: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + 15_000
        while (!main(i, ready)) {
            check(SystemClock.elapsedRealtime() < until) { "Cleanup screen did not settle" }
            SystemClock.sleep(50)
        }
    }

    private fun <T> main(i: Instrumentation, block: () -> T): T {
        val result = AtomicReference<Result<T>>()
        i.runOnMainSync { result.set(runCatching(block)) }
        return result.get().getOrThrow()
    }
}
