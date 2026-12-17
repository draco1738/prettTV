package fi.jommi.rivi

import android.animation.ValueAnimator
import android.app.Instrumentation
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.text.StaticLayout
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.ceil

/** Synthetic raster fixtures, not provider artwork or a claim of production screenshot parity. */
internal object BalancedCardAndroidChecks {
    private val modes=listOf(PrettTvCard.Mode.SPLIT_HERO,PrettTvCard.Mode.POSTER,PrettTvCard.Mode.CONTINUATION)
    private fun field(name:String)=PrettTvCard::class.java.getDeclaredField(name).apply { isAccessible=true }
    private fun bounds(card:PrettTvCard,name:String)=RectF(field(name).get(card) as RectF)
    private fun titleLayout(card:PrettTvCard)=field("balancedTitleLayout").get(card) as StaticLayout
    private fun near(a:Float,b:Float)=abs(a-b)<.01f
    private fun scaled(context:Context,font:Float)=context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale=font })
    private fun raster(card:PrettTvCard)=Bitmap.createBitmap(card.width,card.height,Bitmap.Config.ARGB_8888).also { card.draw(Canvas(it)) }
    private fun dimensions(mode:PrettTvCard.Mode,font:Float)=when(mode) {
        PrettTvCard.Mode.SPLIT_HERO -> 1112 to 510
        PrettTvCard.Mode.POSTER -> 752 to BalancedHomeLayout.guideRowHeight(font)
        PrettTvCard.Mode.CONTINUATION -> 586 to (128+ceil(100.0*(font-1f)).toInt())
        else -> error("Not a Balanced fixture: $mode")
    }
    private fun fixture(context:Context,mode:PrettTvCard.Mode,font:Float=1f)=PrettTvCard(scaled(context,font),1f,mode,BalancedHomeLayout.CARD_RADIUS.toFloat()).apply {
        val (w,h)=dimensions(mode,font)
        isFocusableInTouchMode=true; quietMotion=false
        title="A Very Long Journey Home Across the Mountains and Beyond the Distant Horizon"
        detail="S2 E4"; secondaryDetail="31 min left"; action="Resume"; sourceLabel="Fixture provider"; progress=.25f
        contentDescription="$title. $detail. $secondaryDetail. $action. $sourceLabel"
        layout(0,0,w,h)
    }

    fun run(instrumentation:Instrumentation,test:(String,()->Unit)->Unit,activity:CardFocusTestActivity) {
        val context=instrumentation.targetContext
        check(context.packageName=="dev.zane.pretttv.stability") { "Render checks must never run in the owner's Home" }
        test("Guide hero keeps readable text below the picture and the action to the right") {
            main(instrumentation) {
                for(font in listOf(1f,1.3f)) {
                    val card=fixture(context,PrettTvCard.Mode.SPLIT_HERO,font)
                    val image=raster(card)
                    try {
                        val art=bounds(card,"balancedArtBounds")
                        val title=bounds(card,"balancedTitleBounds")
                        val metadata=bounds(card,"balancedMetadataBounds")
                        val action=bounds(card,"actionBounds")
                        check(title.top>=art.bottom && title.bottom<=metadata.top)
                        check(metadata.right<action.left && action.right<card.width)
                        check(titleLayout(card).lineCount in 1..2)
                    } finally { image.recycle() }
                }
            }
        }
        test("Focused Discover art widens within the same row and keeps its aspect ratio") {
            main(instrumentation) {
                val image=Bitmap.createBitmap(240,160,Bitmap.Config.ARGB_8888)
                try {
                    for(font in listOf(1f,1.3f)) {
                        val card=fixture(context,PrettTvCard.Mode.POSTER,font).apply { art=image }
                        raster(card).recycle()
                        val before=bounds(card,"balancedArtBounds")
                        val title=bounds(card,"balancedTitleBounds")
                        check(abs(title.centerY()-card.height/2f)<1f) { "Discover title is off centre" }
                        check(card.requestFocus())
                        raster(card).recycle()
                        val after=bounds(card,"balancedArtBounds")
                        val dest=bounds(card,"imageDestination")
                        check(after.left<before.left && after.bottom==before.bottom && after.top==before.top)
                        check(bounds(card,"balancedTitleBounds").right<=after.left)
                        check(abs(dest.width()/dest.height()-1.5f)<.001f)
                    }
                } finally { image.recycle() }
            }
        }
        test("Balanced continuation keeps text on black beside its 190px image and real progress") {
            main(instrumentation) {
                val imageArt=Bitmap.createBitmap(160,90,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
                try {
                    for(font in listOf(1f,1.3f))for(progress in listOf(0f,.25f)) {
                        val card=fixture(context,PrettTvCard.Mode.CONTINUATION,font).apply { art=imageArt; this.progress=progress }
                        val image=raster(card)
                        try {
                            val art=bounds(card,"balancedArtBounds"); val title=bounds(card,"balancedTitleBounds")
                            val metadata=bounds(card,"balancedMetadataBounds"); val track=bounds(card,"balancedProgressBounds")
                            check(near(art.width(),190f) && near(art.height(),card.height.toFloat()))
                            check(near(title.left,214f) && title.right<=card.width-22f && title.top>3f)
                            check(title.bottom<metadata.top && metadata.bottom<card.height-3f)
                            check(image.getPixel(100,card.height/2)==Color.BLUE && image.getPixel(202,card.height/2)==Color.BLACK)
                            if(progress>0f) {
                                check(metadata.bottom<track.top && track.bottom<card.height-3f)
                                check(near(track.height(),4f) && track.right<=card.width-22f)
                                check(image.getPixel((track.left+2).toInt(),track.centerY().toInt())==PrettTvColors.TEXT)
                            } else check(track.isEmpty)
                            card.detail=""; card.secondaryDetail=""
                            val fallback=raster(card)
                            try { check(!bounds(card,"balancedMetadataBounds").isEmpty) { "Missing detail discarded the real source label" } } finally { fallback.recycle() }
                        } finally { card.art=null; image.recycle() }
                    }
                } finally { imageArt.recycle() }
            }
        }
        test("Guide focus is immediate without artwork and preserves OK and long OK semantics") {
            main(instrumentation) {
                for(mode in modes)for(quiet in listOf(false,true)) {
                    val card=fixture(context,mode).apply { quietMotion=quiet }
                    val before=raster(card)
                    var clicks=0; var longClicks=0
                    card.setOnClickListener { clicks++ }; card.setOnLongClickListener { longClicks++; true }
                    check(card.requestFocus())
                    val after=raster(card)
                    try {
                        check(!before.sameAs(after)) { "$mode did not reveal a focus outline" }
                        check(near(card.scaleX,1f) && near(card.scaleY,1f) && field("focusMotion").get(card)==null)
                        check(after.getPixel(3,card.height/2)==Color.WHITE)
                        field("focusAmount").setFloat(card,0f)
                        val amountZero=raster(card)
                        try { check(after.sameAs(amountZero)) { "$mode still responded to artwork drift or spotlight opacity" } } finally { amountZero.recycle() }
                        fun key(action:Int,flags:Int=0)=KeyEvent(SystemClock.uptimeMillis(),SystemClock.uptimeMillis(),action,KeyEvent.KEYCODE_DPAD_CENTER,0,0,-1,0,flags)
                        card.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER,key(KeyEvent.ACTION_DOWN))
                        card.onKeyUp(KeyEvent.KEYCODE_DPAD_CENTER,key(KeyEvent.ACTION_UP,KeyEvent.FLAG_TRACKING))
                        check(clicks==1 && longClicks==0)
                        card.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER,key(KeyEvent.ACTION_DOWN))
                        card.onKeyLongPress(KeyEvent.KEYCODE_DPAD_CENTER,key(KeyEvent.ACTION_DOWN))
                        card.onKeyUp(KeyEvent.KEYCODE_DPAD_CENTER,key(KeyEvent.ACTION_UP,KeyEvent.FLAG_TRACKING))
                        check(clicks==1 && longClicks==1) { "$mode long OK also launched on release" }
                    } finally { before.recycle(); after.recycle() }
                }
            }
        }
        test("Guide depth is confined to landscape artwork and keeps the frame and copy fixed") {
            main(instrumentation) {
                val wide=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
                val portrait=Bitmap.createBitmap(120,240,Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
                try {
                    for(mode in modes)for(quiet in listOf(false,true))for(image in listOf(wide,portrait)) {
                        val card=fixture(context,mode).apply { art=image; quietMotion=quiet }
                        check(card.requestFocus())
                        field("focusAmount").setFloat(card,0f)
                        raster(card).recycle()
                        val initial=bounds(card,"imageDestination")
                        val frame=bounds(card,"balancedArtBounds")
                        val title=bounds(card,"balancedTitleBounds")
                        field("focusAmount").setFloat(card,1f)
                        val result=raster(card)
                        try {
                            val final=bounds(card,"imageDestination")
                            val moves=!quiet && ValueAnimator.areAnimatorsEnabled() && (image===wide || mode==PrettTvCard.Mode.POSTER)
                            val expected=if(moves)1.028f else 1f
                            check(near(final.width()/initial.width(),expected) && near(final.height()/initial.height(),expected))
                            check(frame==bounds(card,"balancedArtBounds") && title==bounds(card,"balancedTitleBounds"))
                            check(result.getPixel(3,card.height/2)==Color.WHITE)
                            check(result.getPixel(5,card.height/2)==Color.BLACK) { "Missing black keyline on $mode" }
                        } finally { result.recycle(); card.art=null }
                    }
                } finally { wide.recycle(); portrait.recycle() }
            }
        }
        test("Guide cues reflect the actual OK action and clear on rebind") {
            main(instrumentation) {
                for(font in listOf(1f,1.3f))for(mode in listOf(PrettTvCard.Mode.CONTINUATION,PrettTvCard.Mode.POSTER)) {
                    val card=fixture(context,mode,font).apply { sourceLabel="HBO Max" }
                    raster(card).recycle()
                    check(bounds(card,"actionBounds").isEmpty)
                    check(card.requestFocus())
                    for(action in listOf("Resume","Open HBO Max","")) {
                        card.action=action
                        raster(card).recycle()
                        val cue=bounds(card,"actionBounds")
                        check(cue.isEmpty==action.isEmpty()) { "$mode stale or missing cue for $action" }
                        if(!cue.isEmpty) {
                            check(!RectF.intersects(cue,bounds(card,"balancedTitleBounds")))
                            if(mode==PrettTvCard.Mode.CONTINUATION)check(bounds(card,"balancedArtBounds").contains(cue))
                            else check(cue.right<=bounds(card,"balancedArtBounds").left)
                        }
                    }
                }
            }
        }
        test("Every Balanced mode preserves the Stremio source badge at both text scales") {
            main(instrumentation) {
                for(mode in modes)for(font in listOf(1f,1.3f)) {
                    val card=fixture(context,mode,font).apply { stremio=true }
                    val image=raster(card)
                    try {
                        val y=ceil(14f+14f*font).toInt()
                        check(image.getPixel(18,y)==0xFF8657D7.toInt()) { "$mode lost its source badge at $font" }
                        card.stremio=false
                        val rebound=raster(card)
                        try { check(rebound.getPixel(18,y)!=0xFF8657D7.toInt()) { "Source badge survived rebinding" } }
                        finally { rebound.recycle() }
                    } finally { image.recycle() }
                }
            }
        }
        test("Attached Balanced cards settle immediately and clear feedback on hide and detach") {
            val group=main(instrumentation) {
                LinearLayout(activity).apply {
                    orientation=LinearLayout.VERTICAL
                    activity.setContentView(this)
                }
            }
            for(mode in modes) {
                val card=main(instrumentation) {
                    fixture(activity,mode).also { group.addView(it,LinearLayout.LayoutParams(it.width,it.height)) }
                }
                try {
                    waitFor(instrumentation) { activity.hasWindowFocus() && card.isShown && card.isAttachedToWindow }
                    main(instrumentation) {
                        check(card.requestFocus())
                        check(field("focusMotion").get(card)==null && near(card.scaleX,1f) && near(card.scaleY,1f))
                        card.showBoundaryFeedback(); check(field("boundaryVisible").getBoolean(card))
                        group.visibility=View.INVISIBLE
                        check(!field("boundaryVisible").getBoolean(card) && field("focusMotion").get(card)==null)
                        group.visibility=View.VISIBLE
                        check(card.requestFocus()); card.showBoundaryFeedback()
                        group.removeView(card)
                        check(!field("boundaryVisible").getBoolean(card) && !field("confirmHeld").getBoolean(card))
                        check(field("focusMotion").get(card)==null && near(card.scaleX,1f))
                    }
                } finally { main(instrumentation) { group.removeView(card) } }
            }
        }
    }
    private fun <T> main(instrumentation:Instrumentation,block:()->T):T {
        val result=AtomicReference<Result<T>>()
        instrumentation.runOnMainSync { result.set(runCatching(block)) }
        return result.get().getOrThrow()
    }
    private fun waitFor(instrumentation:Instrumentation,condition:()->Boolean) {
        val deadline=SystemClock.uptimeMillis()+10_000
        do {
            if(main(instrumentation,condition))return
            SystemClock.sleep(40)
        } while(SystemClock.uptimeMillis()<deadline)
        error("Balanced card fixture did not attach")
    }
}
