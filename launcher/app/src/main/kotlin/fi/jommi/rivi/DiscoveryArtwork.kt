package fi.jommi.rivi

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.ScrollView

/** Rabbit Hole may contain 24 results. Only keep bitmaps for the cards actually on screen. */
internal class DiscoveryArtwork(private val loader: ArtworkLoader) {
    private class Binding(val card: PrettTvCard, val url: String) {
        val request = ArtworkRequest()
        var ticket: ArtworkLoader.Ticket? = null
        fun release() {
            ticket?.cancel()
            ticket = null
            request.cancel()
            card.art = null
        }
    }

    private val bindings = ArrayList<Binding>()
    private var viewport: ScrollView? = null
    private val ui = Handler(Looper.getMainLooper())
    private var scheduled = false
    private val bounds = Rect()
    private val layout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> schedule() }
    private val scan = Runnable {
        scheduled = false
        for (item in bindings) {
            val card = item.card
            if (!card.isAttachedToWindow || !card.getGlobalVisibleRect(bounds)) {
                item.release()
            } else if (card.art == null && item.request.begin(SystemClock.uptimeMillis())) {
                // Cached results can arrive synchronously. Start only after layout and attachment.
                item.ticket = loader.load(item.url, card.width, card.height) { image ->
                    item.request.complete(image != null, SystemClock.uptimeMillis())
                    if (card.isAttachedToWindow && card.getGlobalVisibleRect(bounds)) card.art = image
                }
            }
        }
    }

    private fun schedule() {
        if (!scheduled && viewport != null) {
            scheduled = true
            ui.postDelayed(scan, 60)
        }
    }

    fun bind(card: PrettTvCard, url: String) {
        if (url.isNotBlank()) bindings.add(Binding(card, url))
    }

    fun observe(scroll: ScrollView) {
        if (bindings.isEmpty()) return
        viewport = scroll
        scroll.addOnLayoutChangeListener(layout)
        scroll.setOnScrollChangeListener { _, _, _, _, _ -> schedule() }
        schedule()
    }

    fun clear() {
        viewport?.removeOnLayoutChangeListener(layout)
        viewport?.setOnScrollChangeListener(null)
        viewport = null
        ui.removeCallbacks(scan)
        scheduled = false
        bindings.forEach { it.release() }
        bindings.clear()
    }
}
