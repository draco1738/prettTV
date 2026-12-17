package fi.jommi.rivi

import android.app.Activity
import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/** A single row, backed by existing app bitmaps. No new queries, process or key listener. */
internal class QuickSwitcher(private val host: Activity) {
    private var dialog: Dialog? = null
    val showing get() = dialog?.isShowing == true
    fun dismiss() { dialog?.dismiss(); dialog = null }

    fun show(apps: List<AppEntry>, launch: (AppEntry) -> Unit) {
        if (host.isFinishing || host.isDestroyed || dialog?.isShowing == true || apps.isEmpty()) return
        val scale = AppReadability.referenceScale(host)
        fun px(n: Int) = (n * scale + .5f).toInt()
        fun label(value: String, size: Int) = TextView(host).apply {
            text = value
            setTextColor(PrettTvColors.TEXT)
            AppActionStyle.textSize(this, size, scale)
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val sheet = Dialog(host)
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val strip = LinearLayout(host).apply {
            gravity = Gravity.CENTER
            setPadding(px(12), px(8), px(12), px(8))
            clipChildren = false
        }
        val tiles = apps.map { app ->
            val tile = PrettTvCard(host, scale, PrettTvCard.Mode.APP, CardStyle.radius(true).toFloat()).apply {
                id = View.generateViewId()
                title = app.label
                contentDescription = app.label
                logoBounds = app.logoBounds
                art = app.bitmap
                setOnClickListener {
                    sheet.dismiss()
                    if (!HomeModes.paused(host)) launch(app)
                }
            }
            strip.addView(LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                addView(tile, LinearLayout.LayoutParams(-1, px(110)))
                addView(label(app.label, 22).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, LinearLayout.LayoutParams(-1, px(52)))
            }, LinearLayout.LayoutParams(px(CardStyle.APP_WIDTH), -2).apply {
                setMargins(px(10), 0, px(10), 0)
            })
            tile
        }
        tiles.forEachIndexed { index, tile ->
            tile.nextFocusLeftId = tiles[(index-1).coerceAtLeast(0)].id
            tile.nextFocusRightId = tiles[(index+1).coerceAtMost(tiles.lastIndex)].id
        }
        sheet.setContentView(LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(PrettTvColors.BACKGROUND)
            setPadding(px(16), px(16), px(16), px(18))
            addView(label("Recent apps", 31), LinearLayout.LayoutParams(-1, px(62)))
            addView(HorizontalScrollView(host).apply {
                isFocusable = false
                isHorizontalScrollBarEnabled = false
                addView(strip)
            }, LinearLayout.LayoutParams(-2, -2))
        })
        sheet.setOnDismissListener { if (dialog === sheet) dialog = null }
        dialog = sheet
        sheet.show()
        sheet.window?.apply {
            setBackgroundDrawable(ColorDrawable(PrettTvColors.BACKGROUND))
            setDimAmount(.72f)
            setLayout(minOf(px(80 + apps.size * (CardStyle.APP_WIDTH + 20)),
                (host.resources.displayMetrics.widthPixels * .94f).toInt()), -2)
        }
        tiles.first().requestFocus()
    }
}
