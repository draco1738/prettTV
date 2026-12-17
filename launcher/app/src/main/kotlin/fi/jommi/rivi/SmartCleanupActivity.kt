package fi.jommi.rivi

import android.app.Activity
import android.app.Dialog
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.text.TextUtils
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import fi.jommi.rivi.SmartCleanupPolicy.App
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** User-initiated review. Only the private, reviewed image cache has a delete action. */
class SmartCleanupActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private var pending: Future<*>? = null
    private var generation = 0
    private var confirmation: Dialog? = null
    private var review: ArtworkDiskCache.Cleanup? = null
    private var busy = false
    private val scale by lazy { AppReadability.referenceScale(this) }
    private val scanner by lazy { SmartCleanupScan(applicationContext) }
    private lateinit var space: TextView
    private lateinit var artwork: TextView
    private lateinit var details: TextView
    private lateinit var refresh: Button
    private lateinit var clear: Button
    private lateinit var list: ListView
    private val rows = AppRows()

    private fun px(n: Int) = (n * scale + .5f).toInt().coerceAtLeast(1)
    private fun size(bytes: Long) = Formatter.formatShortFileSize(this, bytes)
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun text(value: String, size: Int, muted: Boolean = false) = TextView(this).apply {
        text = value
        setTextColor(if (muted) AppActionStyle.MUTED else AppActionStyle.IVORY)
        typeface = resources.getFont(R.font.barlow_semibold)
        AppActionStyle.textSize(this, size, scale)
    }
    private fun action(label: String, click: () -> Unit) = Button(this).apply {
        id = View.generateViewId()
        text = label
        AppActionStyle.button(this, scale)
        setOnClickListener { click() }
    }
    private fun LinearLayout.add(view: View, gap: Int = 12) =
        addView(view, LayoutParams(-1, -2).apply { bottomMargin = px(gap) })

    @Suppress("DEPRECATION")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        space = text("Checking storage…", 32)
        artwork = text("", 24, true)
        details = text("Checking visible apps…", 23, true)
        refresh = action("Check again") { if (!busy) scan() }
        clear = action("Review artwork") { if (!busy) review?.let(::confirm) }.apply { visibility = View.GONE }
        val back = action("Back") { finish() }
        list = ListView(this).apply {
            id = View.generateViewId()
            adapter = rows
            divider = null
            selector = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), AppActionStyle.surface(scale).apply {
                    setStroke(px(2), PrettTvColors.FOCUS)
                })
            }
            nextFocusLeftId = refresh.id
            setOnItemClickListener { _, _, index, _ ->
                if (!busy && hasWindowFocus()) rows.entries.getOrNull(index)?.let(::openAppInfo)
            }
        }
        val summary = column().apply {
            add(space, 18)
            add(text("Low space means less than 1 GB or 10% free.", 22, true), 32)
            add(text("prettTV artwork", 28))
            add(artwork, 22)
            add(refresh)
            add(clear)
            add(back)
        }
        listOf(refresh, clear, back).forEach { it.nextFocusRightId = list.id }
        val apps = column().apply {
            add(text("Review apps", 32))
            add(details, 18)
            addView(list, LayoutParams(-1, 0, 1f))
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ScrollView(context).apply { addView(summary) }, LayoutParams(0, -1, 2f).apply { rightMargin = px(72) })
            addView(apps, LayoutParams(0, -1, 3f))
        }
        setContentView(column().apply {
            setBackgroundColor(PrettTvColors.BACKGROUND)
            setPadding(px(80), px(56), px(80), px(56))
            add(text("Smart cleanup", 44), 34)
            addView(body, LayoutParams(-1, 0, 1f))
        })
        refresh.isFocusableInTouchMode = true
        refresh.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        scan()
    }

    override fun onPause() {
        generation++
        confirmation?.dismiss()
        pending?.cancel(true)
        super.onPause()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun scan(confirmed: ArtworkDiskCache.Cleanup? = null) {
        busy = true
        val token = ++generation
        val selected = (list.selectedItem as? App)?.packageName
        val restoreList = list.hasFocus()
        if (clear.hasFocus()) refresh.requestFocus()
        clear.visibility = View.GONE
        review = null
        refresh.text = if (confirmed == null) "Checking…" else "Clearing artwork…"
        pending = worker.submit {
            val removed = confirmed?.clearConfirmed()
            if (Thread.currentThread().isInterrupted) return@submit
            val report = runCatching { scanner.read() }.getOrNull()
            runOnUiThread {
                if (generation != token || isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                refresh.setText(R.string.cleanup_check_again)
                space.text = report?.space?.let {
                    val status = if (it.low) "Low storage" else "Device storage"
                    "$status\n${size(it.available)} free of ${size(it.total)}"
                } ?: "Storage unavailable"
                val images = report?.artwork
                review = images
                val message = when {
                    images == null -> "Artwork size unavailable"
                    images.count == 0 -> "No cached thumbnails"
                    else -> "${size(images.bytes)} · Images download again when needed."
                }
                artwork.text = if (confirmed == null) message
                    else "Removed $removed of ${confirmed.count} reviewed files.\n$message"
                if (images != null && images.count > 0) clear.visibility = View.VISIBLE
                val entries = report?.apps.orEmpty()
                details.text = when {
                    report?.apps == null -> "App list unavailable. Try again."
                    entries.isEmpty() -> "No eligible apps found."
                    else -> {
                        val caches = if (entries.none { it.cache != null }) "Cache sizes unavailable"
                            else "${entries.count { it.large }} with 100 MB+ cache"
                        val usage = if (entries.none { it.usage != null }) "Usage unavailable"
                            else "${entries.count { it.stale }} last seen 30+ days ago"
                        val source = if (entries.any { it.usage?.launcherOnly == true }) "“Here” counts only prettTV launches. " else ""
                        "$caches · $usage\n${source}Press OK for App info."
                    }
                }
                rows.entries = entries
                rows.notifyDataSetChanged()
                list.isFocusable = entries.isNotEmpty()
                if (restoreList && entries.isEmpty()) refresh.requestFocus()
                if (selected != null) entries.indexOfFirst { it.packageName == selected }
                    .takeIf { it >= 0 }?.let { list.setSelection(it) }
            }
        }
    }

    private fun confirm(snapshot: ArtworkDiskCache.Cleanup) {
        if (!hasWindowFocus() || confirmation != null || snapshot.count == 0 || snapshot !== review) return
        val dialog = Dialog(this)
        confirmation = dialog
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val cancel = action("Cancel") { dialog.dismiss() }
        val accept = action("Clear artwork") {
            if (dialog.isShowing && dialog.window?.decorView?.hasWindowFocus() == true &&
                snapshot === review && !busy && !isFinishing && !isDestroyed) {
                dialog.dismiss()
                scan(snapshot)
            }
        }
        dialog.setContentView(ScrollView(this).apply {
            addView(column().apply {
                background = AppActionStyle.surface(scale)
                setPadding(px(32), px(30), px(32), px(30))
                add(text("Clear ${size(snapshot.bytes)} of artwork?", 32), 18)
                add(text("Only the reviewed prettTV thumbnails will be removed. They download again as needed. Apps, logins and settings stay intact.", 24, true), 26)
                add(cancel)
                add(accept)
            })
        })
        dialog.setOnDismissListener { if (confirmation === dialog) confirmation = null }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(minOf(px(800), resources.displayMetrics.widthPixels * 9 / 10), -2)
        cancel.isFocusableInTouchMode = true
        cancel.requestFocus()
    }

    private fun openAppInfo(app: App) {
        try {
            val settings = scanner.appInfo(app) ?: throw IllegalStateException()
            startActivity(settings)
        } catch (_: Exception) {
            Toast.makeText(this, "App info unavailable. Check again or use TV settings.", Toast.LENGTH_LONG).show()
        }
    }

    private inner class AppRows : BaseAdapter() {
        var entries = emptyList<App>()
        override fun getCount() = entries.size
        override fun getItem(position: Int) = entries[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? LinearLayout ?: column().apply {
                setPadding(px(18), px(14), px(18), px(14))
                add(text("", 27).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, 5)
                addView(text("", 22, true))
            }
            val app = getItem(position)
            val activity = app.usage?.let {
                val source = if (it.launcherOnly) "Here" else "Last used"
                val ago = when (it.days) { 0L -> "within 24h"; 1L -> "1 day ago"; else -> "${it.days} days ago" }
                "$source · $ago"
            } ?: "Usage unknown"
            val cache = app.cache?.let { "${size(it)} cache" } ?: "Cache unknown"
            (row.getChildAt(0) as TextView).text = app.label
            (row.getChildAt(1) as TextView).text = getString(R.string.cleanup_usage_cache, activity, cache)
            return row
        }
    }
}
