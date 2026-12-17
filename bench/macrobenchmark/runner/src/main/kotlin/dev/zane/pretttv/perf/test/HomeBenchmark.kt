package dev.zane.pretttv.perf.test

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.widget.TextView
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TARGET = "dev.zane.pretttv.perf"
private const val RUNNER = "$TARGET.test"
private const val MAIN = "fi.jommi.rivi.MainActivity"
private const val ITERATIONS = 10

/** Opaque task in a separate package. No player, network request or real Home launch. */
class CoverActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setContentView(TextView(this).apply { text = "prettTV benchmark" })
    }
}

@RunWith(AndroidJUnit4::class)
class HomeBenchmark {
    @get:Rule val benchmark = MacrobenchmarkRule()

    @Test fun warmReturn() {
        var retainedPid = ""
        benchmark.measureRepeated(
            packageName = TARGET,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.Full(),
            iterations = ITERATIONS,
            // A warm *return* retains the stopped activity. AndroidX calls this HOT.
            startupMode = StartupMode.HOT,
            setupBlock = {
                prepareHome()
                retainedPid = pid()
                device.executeShellCommand("am start -W -n $RUNNER/.CoverActivity")
                awaitState("stopped Home behind the lab cover") {
                    foreground() == RUNNER &&
                        Regex("""prettTV focus=\S+ visible=false""").containsMatchIn(diagnostics())
                }
            }
        ) {
            // Explicit only; production checks CATEGORY_HOME to preserve its viewport on return.
            startActivityAndWait(homeIntent(Intent.CATEGORY_HOME))
            check(pid() == retainedPid) { "Home process was evicted during return" }
            awaitHome()
        }
    }

    @Test fun dpadNavigation() {
        var first = ""
        benchmark.measureRepeated(
            packageName = TARGET,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Full(),
            iterations = ITERATIONS,
            setupBlock = {
                prepareHome()
                press(KeyEvent.KEYCODE_DPAD_DOWN)
                awaitState("first application tile") {
                    first = favorite()
                    first.isNotEmpty()
                }
            }
        ) {
            // Traverse beyond the visible page. Never invoke an app or change a setting.
            repeat(9) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
            awaitState("horizontal scroll beyond the first page") {
                favorite().let { it.isNotEmpty() && it != first } &&
                    Regex("""your-apps=[1-9]\d*""").containsMatchIn(diagnostics())
            }
            repeat(9) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
            awaitState("return to first application tile") { favorite() == first }
        }
    }

    private fun homeIntent(category: String) = Intent(Intent.ACTION_MAIN)
        .setComponent(ComponentName(TARGET, MAIN)).addCategory(category)

    private fun MacrobenchmarkScope.prepareHome() {
        if (foreground() != TARGET) startActivityAndWait(homeIntent(Intent.CATEGORY_LEANBACK_LAUNCHER))
        else device.executeShellCommand("am start -W -a android.intent.action.MAIN -n $TARGET/$MAIN")
        awaitHome()
        SystemClock.sleep(350)
    }

    private fun MacrobenchmarkScope.awaitHome() {
        awaitState("visible BALANCED Home with at least ten launchable apps") {
            val dump = diagnostics()
            foreground() == TARGET && dump.contains("prettTV focus=feature visible=true") &&
                dump.contains("discovery=false") &&
                (Regex("""prettTV layout=BALANCED apps=(\d+)""").find(dump)
                    ?.groupValues?.get(1)?.toIntOrNull() ?: 0) >= 10
        }
    }

    private fun MacrobenchmarkScope.diagnostics() =
        device.executeShellCommand("dumpsys activity $TARGET --viewport-diagnostics")

    private fun MacrobenchmarkScope.favorite() =
        Regex("""prettTV focus=(favorite-\S+) visible=true""").find(diagnostics())
            ?.groupValues?.get(1).orEmpty()

    private fun MacrobenchmarkScope.pid() = device.executeShellCommand("pidof $TARGET").trim()
        .also { check(it.toIntOrNull() != null) { "Missing or ambiguous Home process" } }

    private val automation get() = InstrumentationRegistry.getInstrumentation().uiAutomation
    private fun foreground() = automation.rootInActiveWindow?.packageName?.toString()

    private fun press(code: Int) {
        check(foreground() == TARGET) { "Lost lab focus before D-pad event" }
        val start = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val key = KeyEvent(start, SystemClock.uptimeMillis(), action, code, 0, 0,
                -1, 0, 0, InputDevice.SOURCE_DPAD)
            check(automation.injectInputEvent(key, true)) { "D-pad event rejected" }
        }
        SystemClock.sleep(120)
    }

    private fun awaitState(description: String, matches: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 8_000
        while (!matches()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for $description" }
            SystemClock.sleep(100)
        }
    }
}
