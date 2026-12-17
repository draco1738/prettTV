package fi.jommi.rivi

import android.app.Instrumentation
import android.content.Intent
import android.view.KeyEvent
import android.widget.Button
import android.widget.EditText
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Exercise an isolated dialog with synthetic labels. Never launch a real streaming app. */
internal object LiveSearchChecks {
    fun run(i: Instrumentation, test: (String, () -> Unit) -> Unit) {
        val context = i.targetContext
        check(context.packageName == "dev.zane.pretttv.stability")
        val activity = i.startActivitySync(
            Intent(context, CardFocusTestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        try {
            test("Typing searches only the latest text and keeps editing focus") {
                val searched = CountDownLatch(1)
                val queries = mutableListOf<String>()
                lateinit var panel: HomeSearchPanel
                onMain(i) {
                    panel = HomeSearchPanel(activity, HomeSearchState()) { query ->
                        queries.add(query)
                        searched.countDown()
                        listOf(HomeSearchResult("found", query, "Catalog") {})
                    }
                    panel.show()
                }
                try {
                    i.waitForIdleSync()
                    onMain(i) {
                        val input = checkNotNull(panel.window).decorView.findViewWithTag<EditText>("home-search-query")
                        input.requestFocus()
                        input.setText("be")
                        input.setText("bear")
                        input.setSelection(2)
                    }
                    check(searched.await(3, TimeUnit.SECONDS))
                    onMain(i) {
                        val root = checkNotNull(panel.window).decorView
                        val input = root.findViewWithTag<EditText>("home-search-query")
                        check(input.hasFocus() && input.selectionStart == 2)
                        check(root.findViewWithTag<Button>("search-found").text == "bear")
                        check(queries == listOf("bear"))
                    }
                } finally { onMain(i) { panel.dismiss() } }
            }
            test("Down flushes typing and a refreshed result launches its current destination") {
                val state = HomeSearchState()
                var opened = ""
                lateinit var panel: HomeSearchPanel
                onMain(i) {
                    panel = HomeSearchPanel(activity, state) { query ->
                        listOf(HomeSearchResult("chosen", query, "Viewing history") { opened = "old" })
                    }
                    panel.show()
                }
                try {
                    i.waitForIdleSync()
                    onMain(i) {
                        val root = checkNotNull(panel.window).decorView
                        val input = root.findViewWithTag<EditText>("home-search-query")
                        input.setText("Bear")
                        input.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
                        check(panel.currentFocus?.tag == "search-chosen" && state.query == "Bear")
                        panel.refresh {
                            listOf(HomeSearchResult("other", "Other", "Apps") { opened = "other" },
                                HomeSearchResult("chosen", "Bear", "Viewing history") { opened = "current" })
                        }
                        check(panel.currentFocus?.tag == "search-chosen")
                        panel.currentFocus?.performClick()
                        check(opened == "current")
                        panel.refresh { emptyList() }
                        check(input.hasFocus() && state.selectedKey == null)
                    }
                } finally { onMain(i) { panel.dismiss() } }
            }
            test("Guest search discards private queries and refuses non-app results") {
                val owner = HomeSearchState("Private", "old")
                onMain(i) {
                    val panel = HomeSearchPanel(activity, owner, appsOnly = true) {
                        listOf(HomeSearchResult("app", "App", "Apps", isApp = true) {},
                            HomeSearchResult("private", "Private", "Watchlist") {})
                    }
                    try {
                        panel.show()
                        val root = checkNotNull(panel.window).decorView
                        val input = root.findViewWithTag<EditText>("home-search-query")
                        check(input.text.isEmpty())
                        input.setText("App")
                        input.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)
                        check(root.findViewWithTag<Button>("search-app") != null)
                        check(root.findViewWithTag<Button>("search-private") == null)
                    } finally { panel.dismiss() }
                    check(owner.query == "Private" && owner.selectedKey == "old")
                }
            }
        } finally {
            onMain(i) { activity.finish() }
            i.waitForIdleSync()
        }
    }

    private fun onMain(i: Instrumentation, action: () -> Unit) {
        val failure = AtomicReference<Throwable?>()
        i.runOnMainSync { try { action() } catch (error: Throwable) { failure.set(error) } }
        failure.get()?.let { throw it }
    }
}
