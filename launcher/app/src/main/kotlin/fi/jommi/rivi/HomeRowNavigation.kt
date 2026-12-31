package fi.jommi.rivi

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView

internal data class FocusRow(val container: ViewGroup, val cards: List<View>)

/** The same tap, hold, boundary and settling behavior for virtualized and static rows. */
internal class HomeRowNavigation(
    private val rowMotion: MutableMap<HorizontalScrollView, ValueAnimator>,
    private val direction: (View, Int) -> Unit
) {
    fun handle(event: KeyEvent, currentFocus: View?, row: FocusRow?): Boolean {
        if(event.action==KeyEvent.ACTION_DOWN &&
            (event.keyCode==KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT)) {
            if(row!=null) {
                val scroll=row.container.parent as? HorizontalScrollView
                val window=row.container as? WindowedRow
                direction(row.container, if(event.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT)1 else -1)
                when(val move=RowNavigation.move(window?.indexOf(currentFocus) ?: row.cards.indexOf(currentFocus),window?.keys?.size ?: row.cards.size,
                    event.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT,scroll?.scrollX ?: 0,event.repeatCount)) {
                    is RowNavigation.Move.Focus -> {
                        val from=scroll?.scrollX ?: 0
                        if(scroll!=null)rowMotion.remove(scroll)?.cancel()
                        val target=window?.ensure(move.index) ?: row.cards[move.index]
                        if(target.requestFocus(if(event.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT)View.FOCUS_RIGHT else View.FOCUS_LEFT) && scroll!=null) {
                            val destination=scroll.scrollX
                            scroll.scrollTo(from,0); moveRow(scroll,destination)
                        }
                        return true
                    }
                    RowNavigation.Move.RevealStart -> { if(scroll!=null)moveRow(scroll,0); return true }
                    RowNavigation.Move.Stay -> {
                        if(event.keyCode==KeyEvent.KEYCODE_DPAD_RIGHT && event.repeatCount==0)
                            (currentFocus as? PrettTvCard)?.showBoundaryFeedback()
                        return true
                    }
                    RowNavigation.Move.Sidebar -> { if(event.repeatCount==0)(currentFocus as? PrettTvCard)?.showBoundaryFeedback(); return true }
                }
            }
        }
        return false
    }
    private fun moveRow(scroll:HorizontalScrollView,destination:Int) {
        rowMotion.remove(scroll)?.cancel()
        if(destination==scroll.scrollX)return
        if(!ValueAnimator.areAnimatorsEnabled()) { scroll.scrollTo(destination,0); return }
        val motion=ValueAnimator.ofInt(scroll.scrollX,destination).apply {
            duration=180; interpolator=android.view.animation.DecelerateInterpolator()
            addUpdateListener { scroll.scrollTo(it.animatedValue as Int,0) }
            addListener(object:AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation:Animator) { if(rowMotion[scroll]===animation)rowMotion.remove(scroll) }
            })
        }
        rowMotion[scroll]=motion; motion.start()
    }
    fun finish() {
        // Finish at the focused card before saving/restoring a viewport or leaving Home.
        val running=rowMotion.values.toList(); rowMotion.clear(); running.forEach { it.end() }
    }
}
