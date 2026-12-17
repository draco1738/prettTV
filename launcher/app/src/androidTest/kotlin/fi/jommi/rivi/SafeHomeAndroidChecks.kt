package fi.jommi.rivi

import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.GridView
import android.widget.TextView
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/** Inject timestamps into the sandbox only. No actual crash, launcher-role change or app launch. */
internal object SafeHomeAndroidChecks {
    fun run(instrumentation: Instrumentation, test: (String, () -> Unit) -> Unit) {
        val context = instrumentation.targetContext
        check(context.packageName == "dev.zane.pretttv.stability")
        val application = context.applicationContext as Application
        val originalSafe = HomeModes.safe(context)
        val originalGuest = HomeModes.guest(context)
        val file = File(context.noBackupFilesDir, "home-startup-v1")
        val saved = if (file.isFile) file.readBytes() else null
        val latest = AtomicReference<MainActivity>()
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity is MainActivity) latest.set(activity)
            }
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        }
        fun main(body: () -> Unit) {
            val thrown = AtomicReference<Throwable>()
            instrumentation.runOnMainSync { try { body() } catch (failure: Throwable) { thrown.set(failure) } }
            thrown.get()?.let { throw it }
        }
        fun await(message: String, ready: () -> Boolean) {
            val until = SystemClock.elapsedRealtime() + 8_000
            do {
                var done = false
                main { done = ready() }
                if (done) return
                SystemClock.sleep(40)
            } while (SystemClock.elapsedRealtime() < until)
            error(message)
        }
        fun current() = checkNotNull(latest.get())
        fun gridOrNull(): GridView? = current().window.decorView.findViewWithTag("safe-home-apps")
        fun grid() = checkNotNull(gridOrNull())
        fun exit() = current().window.decorView.findViewWithTag<View>("safe-home-exit")
        fun press(key: Int) {
            current().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            current().dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        fun loaded(): Boolean {
            val status = current().window.decorView.findViewWithTag<TextView>("safe-home-status")
            return status != null && !status.text.startsWith("Finding") && current().hasWindowFocus()
        }
        application.registerActivityLifecycleCallbacks(callbacks)
        try {
            check(HomeModes.setGuest(context, true))
            check(HomeModes.setSafe(context, false))
            val now = System.currentTimeMillis()
            DataOutputStream(file.outputStream()).use { stream ->
                stream.writeLong(0L)
                stream.writeInt(3)
                repeat(3) { stream.writeLong(now - it - 1L) }
            }
            val initial = instrumentation.startActivitySync(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as MainActivity
            test("Confirmed startup crash loop skips full Home and shows only installed launch targets") {
                await("Safe Home did not load") { latest.get() === initial && loaded() }
                main {
                    check(HomeModes.safe(context) && HomeModes.paused(context))
                    check(exit().isShown)
                    check(!initial.window.decorView.findViewWithTag<TextView>("safe-home-status").text.startsWith("Could not"))
                    val list = grid()
                    val apps = (0 until list.count).map { list.getItemAtPosition(it) as SafeHomeApp }
                    check(apps.distinctBy { it.packageName }.size == apps.size)
                    check(apps.none { it.packageName == context.packageName || it.packageName == "dev.zane.pretttv" })
                    check(apps.all { it.activityName.isNotBlank() })
                    for (field in listOf("repo", "contentRepo", "artwork", "weatherRepo")) {
                        check(MainActivity::class.java.getDeclaredField(field).apply { isAccessible = true }.get(initial) == null)
                    }
                }
            }
            test("Safe Home keeps Back inside its app grid and exposes an explicit exit") {
                main {
                    check(exit().requestFocusFromTouch())
                    @Suppress("DEPRECATION")
                    initial.onBackPressed()
                }
                instrumentation.waitForIdleSync()
                main {
                    check(!initial.isFinishing && HomeModes.safe(context))
                    val list = grid()
                    if (list.count > 0) {
                        check(list.hasFocus() && list.selectedItemPosition == 0)
                        press(KeyEvent.KEYCODE_DPAD_UP)
                        check(exit().hasFocus())
                    } else check(exit().hasFocus())
                }
            }
            test("Exit clears the prior crash window without ending guest mode") {
                main { check(exit().performClick()) }
                await("Exit did not recreate normal Home") {
                    current() !== initial && current().hasWindowFocus() && gridOrNull() == null
                }
                check(!HomeModes.safe(context) && HomeModes.guest(context))
            }
            test("Guest Home omits personal navigation, cards and recent app shortcuts") {
                main {
                    val tree = current().window.decorView
                    check(tree.findViewWithTag<View>("nav-home")?.isShown == true)
                    check(tree.findViewWithTag<View>("nav-search") != null)
                    check(tree.findViewWithTag<View>("nav-apps") != null)
                    for (tag in listOf("feature", "nav-undo", "nav-shows", "different-picks")) {
                        check(tree.findViewWithTag<View>(tag) == null) { "Unexpected personal control $tag" }
                    }
                    check(!tree.findViewWithTag<View>("nav-home").isLongClickable)
                    check(HomeModes.paused(context))
                }
            }
            test("Manual Safe Home survives recreation without returning to the failed layout") {
                val normal = current()
                main {
                    val recovery = MainActivity::class.java.getDeclaredField("recovery")
                        .apply { isAccessible = true }.get(normal) as SafeHomeController
                    recovery.enter()
                }
                await("Manual Safe Home did not load") { current() !== normal && loaded() }
                val manual = current()
                main { manual.recreate() }
                await("Safe Home lost on recreation") { current() !== manual && loaded() }
                check(HomeModes.safe(context) && HomeModes.guest(context))
            }
        } finally {
            main { latest.get()?.finish() }
            instrumentation.waitForIdleSync()
            application.unregisterActivityLifecycleCallbacks(callbacks)
            HomeModes.setGuest(context, originalGuest)
            HomeModes.setSafe(context, originalSafe)
            if (saved != null) file.writeBytes(saved) else check(HomeStartupGuard(context).reset())
        }
    }
}
