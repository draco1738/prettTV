package fi.jommi.rivi

import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.widget.HorizontalScrollView

internal class CardArt(val card:PrettTvCard,val url:String,val w:Int,val h:Int,val request:ArtworkRequest=ArtworkRequest(),var loaded:Boolean=false,var ticket:ArtworkLoader.Ticket?=null)

/** Home owns the views. This scheduler owns priority, cancellation and visible delivery. */
internal class ShelfArtworkScheduler(
    private val cardArt: List<CardArt>,
    private val artwork: ArtworkLoader,
    private val forecast: ShelfPrediction,
    private val active: () -> Boolean,
    private val retry: () -> Unit,
) {
    fun scan(threshold: Int, constrained: Boolean) {
        val rect = Rect()
        val now = SystemClock.uptimeMillis()
        val visibility = ArtworkVisibilityScan()
        val shown = ArrayList<CardArt>()
        var first: CardArt? = null
        var second: CardArt? = null
        var nearest = Int.MAX_VALUE
        var next = Int.MAX_VALUE
        for (item in cardArt) {
            val view = item.card
            if (visibility.isVisible(view, rect) && rect.width() > threshold && rect.height() > threshold) {
                shown.add(item)
                continue
            }
            val row = view.parent as? View
            val scroll = row?.parent as? HorizontalScrollView
            val depth = if (row != null && row.hasFocus()) forecast.lead(row, now, constrained) else 0
            if (depth > 0 && scroll != null && visibility.rowVisible(scroll)) {
                val distance = forecast.distance(view.left, view.right, scroll.scrollX, scroll.scrollX + scroll.width)
                if (distance in 0 until (item.w + threshold) * depth && distance < next) {
                    if (distance < nearest) {
                        second?.releaseOffscreen()
                        second = first
                        next = nearest
                        nearest = distance
                        first = item
                    } else {
                        second?.releaseOffscreen()
                        second = item
                        next = distance
                    }
                    continue
                }
            }
            item.releaseOffscreen()
        }
        for (item in shown) requestArtwork(item, prefetch = false)
        first?.let { prefetch(it) }
        second?.let { prefetch(it) }
    }

    private fun prefetch(item: CardArt) {
        if (artwork.canPrefetch()) requestArtwork(item, prefetch = true) else item.releaseOffscreen()
    }

    private fun CardArt.releaseOffscreen() {
        ticket?.cancel()
        ticket = null
        request.cancel()
        if (card.art != null) card.art = null
        loaded = false
    }

    private fun requestArtwork(item: CardArt, prefetch: Boolean) {
        if (!prefetch) item.ticket?.promote()
        if ((item.loaded && item.card.art != null) || !item.request.begin(SystemClock.uptimeMillis())) return
        item.ticket = artwork.load(item.url, item.w, item.h, prefetch) { bitmap ->
            // A replaced row/hero can still have a decoding request in flight.
            if (item !in cardArt) return@load
            item.request.complete(bitmap != null, SystemClock.uptimeMillis())
            if (bitmap != null && active() && item.card.getGlobalVisibleRect(Rect())) {
                item.card.art = bitmap
                item.loaded = true
            }
            if (bitmap == null && active()) {
                retry()
            }
        }
    }
}

/** One scroll scan: an entirely clipped row cannot contain visible artwork. */
internal class ArtworkVisibilityScan {
    private val rows=java.util.IdentityHashMap<HorizontalScrollView,Boolean>()
    private val rowBounds=Rect()

    fun rowVisible(row:HorizontalScrollView):Boolean =
        rows[row] ?: row.getGlobalVisibleRect(rowBounds).also { rows[row]=it }

    fun isVisible(card:View,bounds:Rect):Boolean {
        var parent=card.parent
        while(parent is View) {
            if(parent is HorizontalScrollView && parent.clipChildren && parent.clipToPadding) {
                if(!rowVisible(parent)) { bounds.setEmpty(); return false }
                break
            }
            parent=parent.parent
        }
        return card.getGlobalVisibleRect(bounds)
    }
}
