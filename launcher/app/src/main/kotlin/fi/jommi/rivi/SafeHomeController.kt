package fi.jommi.rivi

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** A separate, text-only view tree in the existing Home task. No providers, images or helpers. */
internal class SafeHomeController(private val activity: Activity) {
    private val guard by lazy { HomeStartupGuard(activity.applicationContext) }
    private val main = Handler(Looper.getMainLooper())
    private var worker: ExecutorService? = null
    private var closed = false
    private var switching = false
    private var loading = false
    private lateinit var grid: GridView
    private lateinit var retry: Button
    private lateinit var status: TextView
    private var apps = emptyList<SafeHomeApp>()
    private var firstLoad = true
    private val scale by lazy { activity.resources.displayMetrics.widthPixels / 1920f }
    private fun px(n: Int) = (n * scale + 0.5f).toInt().coerceAtLeast(1)
    var active = false
        private set

    fun start(): Boolean {
        if (HomeModes.safe(activity) && StartupCrashPolicy.shouldRetry(
                HomeModes.automaticSince(activity), System.currentTimeMillis()) &&
            !SettingsBackupGuard.busy && !SettingsBackupGuard.recoveryRequired) {
            HomeModes.setSafe(activity, false)
            PlaybackTracker.onHomeModeChanged()
        }
        if (!HomeModes.safe(activity)) {
            if (!guard.begin()) return false
            if (HomeModes.enterAutomatic(activity)) PlaybackTracker.onHomeModeChanged()
        }
        active = true
        show()
        return true
    }

    fun enter() {
        if (active || switching || closed) return
        if (!HomeModes.setSafe(activity, true)) {
            Toast.makeText(activity, "Could not start Safe Home", Toast.LENGTH_SHORT).show()
            return
        }
        PlaybackTracker.onHomeModeChanged()
        switching = true
        stop()
        activity.recreate()
    }

    private fun exit() {
        if (switching || closed) return
        if (!guard.reset() || !HomeModes.setSafe(activity, false)) {
            status.setText(R.string.safe_home_retry_failed)
            return
        }
        PlaybackTracker.onHomeModeChanged()
        switching = true
        activity.recreate()
    }

    fun stop() { if (!active) guard.stop() }

    fun close() {
        closed = true
        stop()
        worker?.shutdownNow()
        main.removeCallbacksAndMessages(null)
    }

    fun home() {
        if (!active || closed) return
        if (apps.isEmpty()) retry.requestFocusFromTouch()
        else {
            grid.requestFocusFromTouch()
            grid.setSelection(0)
        }
    }

    fun resume() {
        if (!active || closed || switching || loading) return
        loading = true
        val app = activity.applicationContext
        val executor = worker ?: Executors.newSingleThreadExecutor { task ->
            Thread(task, "pretttv-safe-apps").apply { isDaemon = true }
        }.also { worker = it }
        executor.execute {
            val result = runCatching { installedApps(app) }
            main.post {
                if (closed || switching || activity.isFinishing || activity.isDestroyed) return@post
                loading = false
                val previous = apps.getOrNull(grid.selectedItemPosition)?.packageName
                val selected = grid.hasFocus()
                result.getOrNull()?.let { apps = it }
                status.text = when {
                    result.isFailure -> "Could not refresh installed apps. Return to Home to retry."
                    apps.isEmpty() -> "No launchable apps found."
                    HomeModes.automaticSince(activity) > 0L ->
                        "Repeated startup failures. Retry now or restart Home after 10 minutes."
                    else -> "Installed apps only. Your layout and history are saved."
                }
                (grid.adapter as BaseAdapter).notifyDataSetChanged()
                if (firstLoad || selected) {
                    home()
                    val index = apps.indexOfFirst { it.packageName == previous }
                    if (index >= 0) grid.setSelection(index)
                }
                firstLoad = false
            }
        }
    }

    private fun installedApps(context: Context): List<SafeHomeApp> {
        val pm = context.packageManager
        fun query(category: String) = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)
        val launchers = query(Intent.CATEGORY_HOME).mapNotNull { it.activityInfo?.packageName }.toSet()
        val candidates = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER).flatMap { category ->
            query(category).mapNotNull { item ->
                val info = item.activityInfo ?: return@mapNotNull null
                val application = info.applicationInfo ?: return@mapNotNull null
                if (!info.exported || !info.enabled || !application.enabled ||
                    application.flags and ApplicationInfo.FLAG_SUSPENDED != 0 ||
                    application.flags and ApplicationInfo.FLAG_INSTALLED == 0) return@mapNotNull null
                val permission = info.permission
                if (!permission.isNullOrEmpty() && context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED)
                    return@mapNotNull null
                val name = runCatching { item.loadLabel(pm).toString().trim().take(120) }.getOrNull()
                SafeHomeApp(info.packageName, info.name, name?.takeIf { it.isNotEmpty() } ?: info.packageName,
                    category == Intent.CATEGORY_LEANBACK_LAUNCHER)
            }
        }
        return SafeHomeApps.select(candidates, launchers, context.packageName)
    }

    private fun launch(app: SafeHomeApp) {
        if (closed || switching) return
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(if (app.leanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(app.packageName, app.activityName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            activity.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(activity, "This app is unavailable", Toast.LENGTH_SHORT).show()
            resume()
        }
    }

    private fun show() {
        activity.window.setBackgroundDrawable(ColorDrawable(PrettTvColors.BACKGROUND))
        val page = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(PrettTvColors.BACKGROUND)
            setPadding(px(76), px(54), px(76), px(48))
        }
        val header = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(activity).apply {
            setText(R.string.safe_home_title)
            setTextColor(PrettTvColors.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(52).toFloat())
        }, LinearLayout.LayoutParams(0, -2, 1f))
        retry = Button(activity).apply {
            id = View.generateViewId()
            tag = "safe-home-exit"
            setText(R.string.safe_home_exit)
            isAllCaps = false
            setTextColor(PrettTvColors.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(28).toFloat())
            setBackgroundResource(R.drawable.oled_control)
            setPadding(px(30), px(20), px(30), px(20))
            setOnClickListener { exit() }
        }
        header.addView(retry, LinearLayout.LayoutParams(-2, -2))
        page.addView(header, LinearLayout.LayoutParams(-1, -2))
        status = TextView(activity).apply {
            tag = "safe-home-status"
            setText(R.string.safe_home_loading)
            setTextColor(PrettTvColors.MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, px(26).toFloat())
            setPadding(0, px(12), 0, px(40))
        }
        page.addView(status, LinearLayout.LayoutParams(-1, -2))
        grid = GridView(activity).apply {
            id = View.generateViewId()
            tag = "safe-home-apps"
            numColumns = 4
            horizontalSpacing = px(18)
            verticalSpacing = px(18)
            nextFocusUpId = retry.id
            selector = ColorDrawable(PrettTvColors.BACKGROUND)
            adapter = AppList()
            setOnItemClickListener { _, _, position, _ -> apps.getOrNull(position)?.let(::launch) }
            setOnKeyListener { _, key, event ->
                key == KeyEvent.KEYCODE_DPAD_UP && event.action == KeyEvent.ACTION_DOWN &&
                    selectedItemPosition in 0 until numColumns && retry.requestFocus()
            }
        }
        retry.nextFocusDownId = grid.id
        page.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        activity.setContentView(page)
    }

    private inner class AppList : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val label = convertView as? TextView ?: TextView(activity).apply {
                layoutParams = AbsListView.LayoutParams(-1, px(130))
                gravity = Gravity.CENTER
                setPadding(px(20), px(12), px(20), px(12))
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(PrettTvColors.TEXT)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, px(30).toFloat())
                background = StateListDrawable().apply {
                    fun outline(focused: Boolean) = GradientDrawable().apply {
                        setColor(PrettTvColors.BACKGROUND)
                        cornerRadius = px(16).toFloat()
                        setStroke(px(if (focused) 4 else 2), if (focused) PrettTvColors.FOCUS else PrettTvColors.EDGE)
                    }
                    addState(intArrayOf(android.R.attr.state_selected), outline(true))
                    addState(intArrayOf(android.R.attr.state_pressed), outline(true))
                    addState(intArrayOf(), outline(false))
                }
            }
            label.text = apps[position].label
            return label
        }
    }
}
