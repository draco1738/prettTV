package fi.jommi.rivi

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.service.notification.NotificationListenerService

/** The tracker write boundary, kept independent of Android session objects for scoped checks. */
internal object PlaybackObservation {
    const val MIN_PLAY_MS=15_000L

    /** Validate the raw value first. Android's unknown position (-1) is never a clock origin. */
    fun positionAt(raw:Long,updated:Long,now:Long,speed:Float):Long? {
        if(raw<0 || updated<0 || updated>now || !speed.isFinite() || speed<=0f)return null
        if(updated==0L)return raw
        val delta=(now-updated)*speed.toDouble()
        if(delta>=(Long.MAX_VALUE-raw).toDouble())return null
        return raw+delta.toLong()
    }

    fun record(history:PlaybackHistory,p:Program,playingForMs:Long,position:Long,duration:Long?,
        eventAt:()->Long={ System.currentTimeMillis() },settingsGeneration:Long=SettingsBackupGuard.generation,
        modeGeneration:Long=history.modeGeneration):Boolean {
        val observedDuration=duration?.takeIf { it>0 } ?: 0L
        if(!p.watchingSource || p.catalog || p.liveSports || playingForMs<MIN_PLAY_MS || position<MIN_PLAY_MS ||
            (observedDuration>0 && observedDuration<180_000))return false
        val observedPosition=if(observedDuration>0)position.coerceAtMost(observedDuration) else position
        return history.observe(p,observedPosition,observedDuration,eventAt(),settingsGeneration,modeGeneration)
    }
}

/** Only one foreground-priority session supplies evidence. Pauses, controller swaps and
 * episode changes start a new window, even for the same service and title. */
internal class PlaybackWindow<K> {
    private var current:K?=null
    private var began=0L
    private var lastPosition=0L
    private var lastWrite=0L
    fun clear() { current=null }
    fun resetIf(matches:(K)->Boolean) { if(current?.let(matches)==true)clear() }
    fun observe(key:K,now:Long,position:Long):Long? {
        if(position<0) { clear();return null }
        if(key!=current || now<began) {
            current=key;began=now;lastWrite=now;lastPosition=position
            return null
        }
        val elapsed=now-began
        if(elapsed<PlaybackObservation.MIN_PLAY_MS || now-lastWrite<5_000 ||
            kotlin.math.abs(position-lastPosition)<1_000)return null
        lastWrite=now;lastPosition=position
        return elapsed
    }
}

/** Uses media sessions only. No notification text is read, logged, retained or transmitted. */
class PlaybackTracker:NotificationListenerService() {
    companion object {
        private var instance:PlaybackTracker?=null
        fun pauseForStock() { instance?.close() }
        fun resumeAfterStock() { instance?.onListenerConnected() }
        fun onHomeModeChanged() { instance?.worker?.modeChanged() }
    }
    private data class EventKey(val session:MediaSession.Token,val title:String,val mediaId:String,val episode:String)
    private var worker:SessionWorker?=null

    override fun onListenerConnected() {
        close()
        instance=this
        if(!StockRecoveryStore.paused(this))worker=SessionWorker().also { it.start() }
    }
    override fun onListenerDisconnected() { close();if(instance===this)instance=null }
    override fun onDestroy() { close();if(instance===this)instance=null;super.onDestroy() }
    private fun close() { worker?.stop();worker=null }

    /** All controller callbacks, metadata reads, matching and history writes share one queue.
     * A disconnected listener cannot reuse its queue or timers after a restore/reconnect. */
    private inner class SessionWorker {
        private val thread=HandlerThread("prettTV-playback").apply { start() }
        private val handler=Handler(thread.looper)
        private val callbacks=linkedMapOf<MediaController,MediaController.Callback>()
        private val window=PlaybackWindow<EventKey>()
        private val confirmedEvents=ConfirmedPlaybackEvents<EventKey>()
        private val history by lazy { PlaybackHistory(this@PlaybackTracker) }
        private val manager=getSystemService(MediaSessionManager::class.java)
        private val changed=MediaSessionManager.OnActiveSessionsChangedListener { attach(it.orEmpty()) }
        private var settingsGeneration=SettingsBackupGuard.generation
        private var homeGeneration=HomeModes.generation(this@PlaybackTracker)
        private val privateSessions=HashSet<MediaSession.Token>()
        @Volatile private var stopped=false
        private val sample=Runnable { scan() }
        fun modeChanged() { handler.post { requestScan() } }

        fun start() {
            handler.post {
                if(stopped)return@post
                val component=ComponentName(this@PlaybackTracker,PlaybackTracker::class.java)
                try {
                    manager.addOnActiveSessionsChangedListener(changed,component,handler)
                    attach(manager.getActiveSessions(component))
                } catch(_:SecurityException) { stop() }
            }
        }
        @Synchronized fun stop() {
            if(stopped)return
            stopped=true
            handler.removeCallbacksAndMessages(null)
            handler.post {
                try { manager.removeOnActiveSessionsChangedListener(changed) } catch(_:SecurityException) { }
                detach()
                thread.quitSafely()
            }
        }
        private fun detach() {
            callbacks.forEach { (c,cb)->c.unregisterCallback(cb) }
            callbacks.clear()
        }
        private fun requestScan() {
            if(stopped)return
            handler.removeCallbacks(sample)
            handler.post(sample)
        }
        private fun attach(controllers:List<MediaController>) {
            if(stopped)return
            detach()
            // Android supplies active sessions in priority order. Preserve that order.
            controllers.forEach { c ->
                val cb=object:MediaController.Callback() {
                    override fun onPlaybackStateChanged(state:PlaybackState?) {
                        if(state?.state!=PlaybackState.STATE_PLAYING)privateSessions.remove(c.sessionToken)
                        if(state?.state!=PlaybackState.STATE_PLAYING || state.position<0)
                            window.resetIf { it.session==c.sessionToken }
                        requestScan()
                    }
                    override fun onMetadataChanged(metadata:MediaMetadata?) { requestScan() }
                    override fun onSessionDestroyed() {
                        if(callbacks[c]!==this)return
                        callbacks.remove(c)
                        privateSessions.remove(c.sessionToken)
                        window.resetIf { it.session==c.sessionToken }
                        confirmedEvents.removeMatching { it.session==c.sessionToken }
                        requestScan()
                    }
                }
                c.registerCallback(cb,handler)
                callbacks[c]=cb
            }
            requestScan()
        }
        private fun scan() {
            if(stopped)return
            if(StockRecoveryStore.paused(this@PlaybackTracker)) { stop();return }
            val modeEpoch=HomeModes.generation(this@PlaybackTracker)
            val paused=HomeModes.paused(this@PlaybackTracker)
            val present=callbacks.keys.mapTo(HashSet()) { it.sessionToken }
            privateSessions.retainAll(present)
            if(paused || modeEpoch!=homeGeneration) {
                homeGeneration=modeEpoch;window.clear();confirmedEvents.clear()
                // Only opaque session tokens survive this boundary, in memory. Never
                // read guest labels, and don't treat ongoing guest playback as owner activity.
                callbacks.keys.filter { it.playbackState?.state==PlaybackState.STATE_PLAYING }
                    .forEach { privateSessions.add(it.sessionToken) }
                if(paused)return
            }
            val epoch=SettingsBackupGuard.generation
            if(SettingsBackupGuard.busy || SettingsBackupGuard.recoveryRequired || settingsGeneration!=epoch) {
                settingsGeneration=epoch;window.clear();confirmedEvents.clear()
                handler.postDelayed(sample,5_000)
                return
            }
            var playing:MediaSession.Token?=null
            var activeKey:EventKey?=null
            for(c in callbacks.keys) {
                val state=c.playbackState ?: continue
                if(state.state!=PlaybackState.STATE_PLAYING)continue
                playing=c.sessionToken
                if(c.sessionToken in privateSessions)break
                // Do not substitute a lower-priority background session when the active
                // one is missing reliable metadata or position.
                val m=c.metadata ?: break
                val labels=listOf(MediaMetadata.METADATA_KEY_DISPLAY_TITLE,MediaMetadata.METADATA_KEY_TITLE,
                    MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,MediaMetadata.METADATA_KEY_ALBUM)
                    .mapNotNull { m.getString(it)?.takeIf(String::isNotBlank) }
                val p=history.match(c.packageName,labels) ?: break
                val episode=labels.firstNotNullOfOrNull { PlaybackPolicy.episodeToken(p.title,it) }.orEmpty()
                val key=EventKey(c.sessionToken,p.packageName+"|"+p.titleKey,m.getString(MediaMetadata.METADATA_KEY_MEDIA_ID).orEmpty(),episode)
                val now=SystemClock.elapsedRealtime()
                val position=PlaybackObservation.positionAt(state.position,state.lastPositionUpdateTime,now,state.playbackSpeed) ?: break
                val duration=m.getLong(MediaMetadata.METADATA_KEY_DURATION)
                if(duration in 1L until 180_000L)break
                activeKey=key
                val bounded=if(duration>0)position.coerceAtMost(duration) else position
                val elapsed=window.observe(key,now,bounded) ?: break
                if(!stopped && !StockRecoveryStore.paused(this@PlaybackTracker)) {
                    PlaybackObservation.record(history,p,elapsed,bounded,duration,
                        { confirmedEvents.confirm(key,System.currentTimeMillis()) },epoch,modeEpoch)
                }
                break
            }
            window.resetIf { it!=activeKey }
            confirmedEvents.removeMatching { it.session !in present ||
                (activeKey!=null && it.session==playing && it!=activeKey) }
            if(!stopped && playing!=null)handler.postDelayed(sample,5_000)
        }
    }
}
