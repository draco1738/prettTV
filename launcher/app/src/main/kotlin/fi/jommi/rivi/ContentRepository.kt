package fi.jommi.rivi

import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.io.InterruptedIOException

/** All queries and catalog work stay off the UI thread. Observers exist only while Home is visible. */
class ContentRepository(private val context: Context, private val deliver: (HomeContent) -> Unit) {
    /** External boundaries only: parsing, caches, ranking and worker/UI queues remain real.
     * Default off, instance-local and installable only in the isolated instrumentation target. */
    internal class StabilityInputs(val network:()->Boolean?,val provider:(String,Array<String>?)->Cursor?,
        val request:(String,Int)->String,val artwork:PresentationArtworkResolver)
    private var stabilityInputs:StabilityInputs?=null
    internal fun installStabilityInputs(inputs:StabilityInputs) {
        check(context.packageName=="dev.zane.pretttv.stability") { "Content fixtures require the isolated stability package" }
        check(!active && generation==0 && stabilityInputs==null) { "Install fixtures before the first start" }
        stabilityInputs=inputs
        artworkResolver=inputs.artwork
    }
    private val thread = HandlerThread("pretttv-content").apply { start() }
    private val worker = Handler(thread.looper)
    private val ui = Handler(Looper.getMainLooper())
    private val dir = File(context.cacheDir, "catalog").apply { mkdirs() }
    @Volatile private var generation = 0
    @Volatile private var active = false
    private var settingsGeneration=SettingsBackupGuard.generation
    private val privacy=HomePrivacyGate(context)
    @Volatile private var modeGeneration=privacy.generation
    private val refreshState=ContentRefreshState()
    private var statusTask:Runnable?=null
    // Only the UI thread owns the delivered snapshot; status changes never rebuild its rows.
    private var delivered=HomeContent()
    // The content worker is serial, so failures belong to this one attempt, including caught HTTP failures.
    @Volatile private var readingAttempt:RefreshAttempt?=null
    private class RefreshAttempt(val generation:Int,val current:()->Boolean) {
        val transport=CatalogTransport()
        var failed=false
    }
    private var installed = emptySet<String>()
    private var hidden = emptySet<String>()
    private var discovery = true
    private var balancedArtworkEnabled = false
    // Only start() arms an artwork pass. Existing refresh timers/observers never poll artwork.
    @Volatile private var artworkPassPending = false
    private var artworkResolver=PresentationArtworkResolver(File(context.cacheDir,"presentation/artwork-v1.bin"))
    private var preferred = emptyList<String>()
    private var serviceOverride:Set<String>?=null
    private var observing = false
    private var games=emptyList<SportsEvent>()
    private var lastCatalog=CatalogSnapshot()
    private var lastShared=SharedFeedSnapshot()
    private val offlineStore=OfflineSnapshotStore(File(context.filesDir,"content/home-v1.bin"))
    private val episodeCatalog=EpisodeCatalog(File(context.filesDir,"content/episodes-v1.bin"),::get,::sourceFailed)
    private val personal=PersonalizationStore(context)
    private val reminderPrefs=context.getSharedPreferences("prett-kickoff-reminders",Context.MODE_PRIVATE)
    private var restored=false
    private var sharedAt=0L
    private var catalogAt=0L
    private var catalogReadAt=0L
    @Volatile private var availableTeams=emptyList<SportsTeam>()
    private var episodeSnapshot=EpisodeSnapshot()
    @Volatile private var pendingTeamsCallback:((List<SportsTeam>)->Unit)?=null
    private val sports=SportsCatalog(dir,::get,::sourceFailed)
    private val playback=PlaybackHistory(context)
    @Volatile private var feedSummary="Feeds have not loaded yet"
    @Volatile private var completedRefreshes=0
    @Volatile private var refreshError="none"
    @Volatile private var sharedFeedErrors="none"
    @Volatile private var snapshotStatus="not saved"
    @Volatile var recommendationServices=emptySet<String>(); private set
    @Volatile var availableServices=emptySet<String>(); private set
    fun diagnostics():String="REFRESH completed=$completedRefreshes error=$refreshError sharedFailures=$sharedFeedErrors snapshot=$snapshotStatus\n$feedSummary"
    fun followedShows():List<FollowedShow> = personal.followedShows()
    fun followShow(program:Program) { personal.follow(program); refresh() }
    fun unfollowShow(key:String) { personal.unfollow(key); refresh() }
    fun dismissEpisode(id:String) {
        val modeEpoch=modeGeneration
        worker.post { if(privacy.allowed(modeEpoch)) { episodeCatalog.dismiss(id);refreshOnUi() } }
    }
    fun requestTeams(callback:(List<SportsTeam>)->Unit) {
        if(!privacy.allowed(modeGeneration))return
        if(availableTeams.isNotEmpty())callback(availableTeams)
        else { pendingTeamsCallback=callback; refresh() }
    }
    fun acknowledgeReminder(event:SportsEvent) {
        if(!privacy.allowed(modeGeneration))return
        val keys=reminderPrefs.getStringSet("shown",emptySet()).orEmpty().toMutableSet()
        keys.add(SportsPolicy.reminderKey(event))
        reminderPrefs.edit().putStringSet("shown",keys.sortedByDescending { it.substringAfterLast(':').toLongOrNull() ?: 0 }.take(256).toSet()).apply()
    }
    private fun refreshOnUi() { ui.post { refresh() } }
    private val observer = object : ContentObserver(ui) { override fun onChange(selfChange: Boolean) { refresh() } }
    private val refreshTask = Runnable { load() }

    fun start(packages: Set<String>, hiddenPackages: Set<String>, catalogEnabled: Boolean,preferredPackages:List<String> = emptyList(),services:Set<String>?=null,balancedArtwork:Boolean=false) {
        val modeEpoch=privacy.generation
        if(modeGeneration!=modeEpoch || !privacy.allowed(modeEpoch)) {
            stop()
            delivered=HomeContent()
            recommendationServices=emptySet();availableServices=emptySet()
            modeGeneration=modeEpoch
        }
        if(!privacy.allowed(modeEpoch))return
        if(SettingsBackupGuard.busy || SettingsBackupGuard.recoveryRequired)return
        settingsGeneration=SettingsBackupGuard.generation
        installed = packages.toSet(); hidden = hiddenPackages.toSet(); discovery = catalogEnabled; active = true
        balancedArtworkEnabled=balancedArtwork
        artworkPassPending=balancedArtwork && catalogEnabled
        preferred=preferredPackages
        serviceOverride=services?.toSet()
        if (!observing && stabilityInputs==null) {
            for (name in listOf("watch_next_program", "preview_program", "channel")) {
                try { context.contentResolver.registerContentObserver(Uri.parse("content://android.media.tv/$name"), true, observer) } catch (_: Exception) { }
            }
            observing = true
        }
        refresh()
    }

    fun stop() {
        active = false; generation++; pendingTeamsCallback=null; ui.removeCallbacks(refreshTask)
        readingAttempt?.transport?.cancel()
        artworkPassPending=false; artworkResolver.cancel()
        statusTask?.let(ui::removeCallbacks); statusTask=null
        refreshState.cancel()
        if(delivered.refreshing)deliverStatus()
        if (observing) { try { context.contentResolver.unregisterContentObserver(observer) } catch (_: Exception) { }; observing = false }
    }
    fun close() { stop(); thread.quitSafely() }
    fun refresh() { if (active && privacy.allowed(modeGeneration) && !SettingsBackupGuard.busy && !SettingsBackupGuard.recoveryRequired && settingsGeneration==SettingsBackupGuard.generation) {
        generation++; statusTask?.let(ui::removeCallbacks); statusTask=null
        readingAttempt?.transport?.cancel()
        artworkResolver.cancel()
        refreshState.cancel()
        if(delivered.refreshing)deliverStatus()
        ui.removeCallbacks(refreshTask); ui.postDelayed(refreshTask, 220)
    } }

    private fun deliverStatus(content:HomeContent=delivered) {
        if(!privacy.allowed(modeGeneration))return
        if(SettingsBackupGuard.busy || SettingsBackupGuard.recoveryRequired || settingsGeneration!=SettingsBackupGuard.generation)return
        if(content.viewingHistoryMode!=ViewingHistoryMode.read(context))return
        delivered=refreshState.snapshot().applyTo(personal.filterHome(content))
        deliver(delivered)
    }

    private fun sourceFailed() { readingAttempt?.takeIf { active && it.generation==generation }?.failed=true }

    private fun load() {
        val modeEpoch=modeGeneration
        if(!privacy.allowed(modeEpoch))return
        if(SettingsBackupGuard.busy || SettingsBackupGuard.recoveryRequired)return
        val settingsEpoch=settingsGeneration
        val historyMode=ViewingHistoryMode.read(context)
        val g = ++generation; val available = installed; val excluded = hidden; val useCatalog = discovery
        val priority=preferred; val selectedServices=serviceOverride
        val useArtwork=balancedArtworkEnabled && useCatalog
        // Match the actual visible hero, not a locally hidden viewing title. These values stay local.
        val heroHidden=if(useArtwork)context.getSharedPreferences("pretttv",Context.MODE_PRIVATE)
            .getStringSet("hiddenHeroTitles",emptySet()).orEmpty().toSet() else emptySet()
        worker.post {
            fun current() = active && g == generation && privacy.allowed(modeEpoch) && settingsEpoch==SettingsBackupGuard.generation &&
                !SettingsBackupGuard.busy && !SettingsBackupGuard.recoveryRequired && ViewingHistoryMode.read(context)==historyMode
            if(!current())return@post
            val attempt=RefreshAttempt(g,::current)
            readingAttempt=attempt
            var online:Boolean?=null
            try {
            val now=System.currentTimeMillis()
            online=networkAvailable()
            refreshState.begin(g,SystemClock.elapsedRealtime(),online)
            ui.post {
                if(current()) {
                    statusTask?.let(ui::removeCallbacks)
                    statusTask=Runnable {
                        if(current() && refreshState.reveal(g,SystemClock.elapsedRealtime()))deliverStatus()
                    }.also { ui.postDelayed(it,ContentRefreshState.DELAY_MILLIS) }
                }
            }
            if(!restored) {
                val cached=offlineStore.load()?.eligible(now)
                if(cached!=null) { lastShared=cached.shared; lastCatalog=cached.catalog; games=cached.games; sharedAt=cached.sharedAt; catalogAt=cached.catalogAt }
                restored=true
            }
            // Offline recommendations have a finite lifetime; viewing state is not a recommendation.
            val retained=OfflineSnapshot(lastShared,lastCatalog,games,sharedAt,catalogAt).eligible(now)
            lastShared=retained.shared; lastCatalog=retained.catalog
            val follows=personal.followedShows()
            val favoriteTeams=personal.favoriteTeams()
            val feedback=personal.recommendationFeedback()
            episodeSnapshot=episodeCatalog.snapshot(follows,now)
            val freshChannels=sharedChannels()
            val freshPublished=query("preview_program",available,freshChannels ?: lastShared.channels)
            val freshWatching=query("watch_next_program",available)
            if(!current())return@post
            if(freshChannels==null || freshPublished==null || freshWatching==null)attempt.failed=true
            val usablePublished=when {
                online!=false -> freshPublished
                freshPublished?.isEmpty()==true -> null
                now-sharedAt !in 0..OfflineSnapshot.MAX_AGE -> freshPublished?.filter { it.watchingSource }
                else -> freshPublished
            }
            val usableWatching=if(online==false && freshWatching?.isEmpty()==true)null else freshWatching
            lastShared=lastShared.updated(usablePublished,usableWatching,freshChannels).eligible(available)
            if(freshPublished!=null && online!=false)sharedAt=now
            sharedFeedErrors=listOfNotNull(if(freshChannels==null)"channels" else null,if(freshPublished==null)"previews" else null,
                if(freshWatching==null)"watching" else null).joinToString(",").ifBlank { "none" }
            val published=lastShared.published
            val watching = (lastShared.watching + published.filter { it.watchingSource }).sortedByDescending { it.engagedAt }
            val previews = published.filterNot { it.watchingSource }
            // Select evidence before service inference, recommendation exclusion or hero selection.
            // Retained local titles need an installed, nonhidden destination, just like provider rows.
            val cachedFeeds=buildSet {
                if(usablePublished==null)add("preview_program")
                if(usableWatching==null)add("watch_next_program")
            }
            val selectedWatching=selectViewingHistory(playback,watching,historyMode,available,excluded,settingsEpoch,cachedFeeds,modeEpoch)
            if(!current())return@post
            val inferenceWatching=if(historyMode==ViewingHistoryMode.COMBINED && modeEpoch==0L)personal.filterWatching(watching) else selectedWatching
            val services=(selectedServices ?: RecommendationPolicy.inferredServices(inferenceWatching)).intersect(available)
            recommendationServices=services
            availableServices=(watching+previews).map { it.packageName }.toSet()+RecommendationPolicy.knownServices.intersect(available)
            val sources=previews.groupBy { it.packageName }.entries.joinToString("\n") { (pkg,rows) ->
                "FEED $pkg count=${rows.size} channels="+rows.groupingBy { it.sourceName.ifBlank { "Unlabeled" } }.eachCount().entries.joinToString { "${it.key}:${it.value}" }+
                    " genres="+rows.map { it.genres }.filter { it.isNotBlank() }.distinct().take(8).joinToString(";")
            }
            var snapshot=lastCatalog.eligible(useCatalog,available,excluded)
            var discoverySettled=false
            var artworkSelection=HomeContent()
            fun publish() {
                if (!current()) return
                val catalogRows=if(previews.size<4)snapshot.seeds else emptyList()
                val catalogBrowse=snapshot.browse()
                val releases=snapshot.recent(System.currentTimeMillis())
                // Older feedback records may contain only a canonical ID. Remember the exact
                // source title before filtering it away so discovery experiences can hide copies.
                personal.rememberDismissedTitles(selectedWatching+previews+catalogRows+catalogBrowse+releases,settingsEpoch,modeEpoch)
                val cleanWatching=selectedWatching
                val cleanReleases=ContentPolicy.clean(releases,excluded).filterNot { feedback.isDismissed(it) }
                val rows=RecommendationPolicy.build(previews,catalogRows+catalogBrowse,catalogBrowse,cleanWatching,cleanReleases,services,priority,excluded,feedback=feedback)
                val liveGames=if(useCatalog)SportsPolicy.upcoming(games,System.currentTimeMillis(),favoriteTeams) else emptyList()
                val base = personal.filterHome(HomeContent(watching=selectedWatching,suggestions=rows.suggestions,viewingHistoryMode=historyMode,discoverySettled=discoverySettled,
                    trending=rows.trending,newReleases=cleanReleases,discover=rows.discover,
                    liveSports=ContentPolicy.clean(published.filter { it.liveSports },excluded),
                    games=liveGames,snapshotAt=maxOf(sharedAt,catalogAt),offline=online==false,
                    newEpisodes=episodeSnapshot.eligible(available,excluded).alerts,episodeStatus=episodeSnapshot.status,availableTeams=availableTeams,
                    kickoffReminders=if(personal.kickoffRemindersEnabled())SportsPolicy.reminders(liveGames,System.currentTimeMillis(),favoriteTeams,
                        reminderPrefs.getStringSet("shown",emptySet()).orEmpty()) else emptyList()))
                artworkSelection=base.copy(hiddenHeroTitles=heroHidden)
                val targets=if(useArtwork)BalancedArtworkPolicy.discoveryCandidates(artworkSelection,services,priority,feedback)+listOfNotNull(artworkSelection.feature) else emptyList()
                val result=if(useArtwork)base.copy(presentationArtwork=artworkResolver.cached(targets,System.currentTimeMillis())) else base
                feedSummary="SERVICES ${if(selectedServices==null)"viewing-activity" else "manual"}: "+services.joinToString()+"\n"+sources+"\n"+
                    listOf("Suggestions" to rows.suggestions,"Discover" to rows.discover,"Trending" to rows.trending).joinToString("\n") { (name,items) ->
                        "ROW $name count=${items.size} providers="+items.groupingBy { it.packageName }.eachCount()+
                            " first="+items.take(8).joinToString { "${it.packageName}:${it.mediaType}" }
                    }
                ui.post { if (current()) deliverStatus(result) }
            }
            publish()
            catalogReadAt=catalogAt
            // General discovery is separate from personal history. One cache refresh per day.
            if (useCatalog && online!=false && previews.size < 4) for (seed in SEEDS) {
                if (!active || g != generation) break
                if (seed.pkg !in available || seed.pkg in excluded) continue
                try { catalog(seed)?.let { card ->
                    if(current()) {
                        snapshot=snapshot.copy(seeds=(snapshot.seeds.filterNot { it.id==card.id }+card))
                        lastCatalog=snapshot
                        catalogAt=maxOf(catalogAt,catalogReadAt)
                        publish()
                    }
                } } catch (_: Exception) { if(current())attempt.failed=true }
            }
            if(useCatalog && online!=false && STREMIO in available && STREMIO !in excluded && active && g==generation) {
                val year=java.time.LocalDate.now().year
                for(type in listOf("series","movie")) {
                    if(!active || g!=generation)break
                    val popular=cinemeta(type,"top","")
                    if(!current())break
                    val recent=cinemeta(type,"year","genre=$year")
                    if(!current())break
                    snapshot=snapshot.updated(type,popular,recent)
                }
                // Preserve the provider's Popular ordering, alternating series and films.
                // Reuse all fetched entries for app-title popularity matching and discovery.
                if(current()) { lastCatalog=snapshot; catalogAt=maxOf(catalogAt,catalogReadAt); publish() }
            }
            if(current()) { discoverySettled=true; publish() }
            if(useCatalog && online!=false && active && g==generation) {
                val freshGames=sports.load(favoriteTeams) { current() }
                if(current()) { games=freshGames; publish() }
            }
            if(current()) {
                // A depleted network budget must not turn unattempted episode checks into day-long failures.
                val episodes=episodeCatalog.load(follows,System.currentTimeMillis(),online!=false && !attempt.transport.exhausted()) {
                    current() && !attempt.transport.exhausted()
                }
                if(current()) { episodeSnapshot=episodes; publish() }
            }
            if(current() && pendingTeamsCallback!=null) {
                val teams=sports.teams { current() }
                if(current()) {
                    availableTeams=teams
                    val callback=pendingTeamsCallback; pendingTeamsCallback=null
                    // A later content refresh does not invalidate a directory already requested by this visible picker.
                    ui.post { if(active && privacy.allowed(modeEpoch) && settingsEpoch==SettingsBackupGuard.generation && !SettingsBackupGuard.busy && !SettingsBackupGuard.recoveryRequired)callback?.invoke(teams) }
                }
            }
            if(current()) {
                val saved=CatalogWriteGate.commit(::current) {
                    // Never serialize private-session provider samples into the offline cache.
                    val cacheFeeds=if(modeEpoch==0L)lastShared else lastShared.copy(
                        watching=selectedWatching.filter { it.id.startsWith("watch_next_program:") },
                        published=previews+selectedWatching.filter { it.id.startsWith("preview_program:") })
                    offlineStore.save(OfflineSnapshot(cacheFeeds,lastCatalog,games,sharedAt,catalogAt))
                }
                snapshotStatus=if(saved)"saved" else "write unavailable"
                completedRefreshes++; refreshError=if(attempt.failed)"Some sources unavailable" else "none"
            }
            // Finish normal feeds first: cold-cache catalog titles must join the one-shot pool,
            // and optional artwork must never delay sports, episodes or team-directory delivery.
            if(useArtwork && artworkPassPending && online==true && current()) {
                val candidates=BalancedArtworkPolicy.discoveryCandidates(artworkSelection,services,priority,feedback)
                if(candidates.isNotEmpty() || artworkSelection.feature!=null) {
                    artworkResolver.enrich(candidates,artworkSelection.feature,System.currentTimeMillis(),true,::current) { if(current())publish() }
                    if(current())artworkPassPending=false
                }
            }
            } catch(e:Exception) {
                attempt.failed=true
                if(current())refreshError=e.javaClass.simpleName
                if(current())android.util.Log.w("PrettTvCatalog","Refresh failed: ${e.javaClass.simpleName}")
            } finally {
                // Recheck after a failure so a lost network is not mislabeled as a provider failure.
                val finalNetwork=if(attempt.failed && current())networkAvailable() else online
                // Finish on the worker before posting UI work: a delayed main thread must not
                // briefly show Updating for a request that already completed under the threshold.
                val finished=refreshState.finish(g,attempt.failed,finalNetwork)
                readingAttempt=null
                ui.post { if(current()) {
                    statusTask?.let(ui::removeCallbacks); statusTask=null
                    if(finished)deliverStatus(delivered.copy(discoverySettled=true))
                    ui.removeCallbacks(refreshTask); ui.postDelayed(refreshTask,120_000)
                } }
            }
        }
    }

    private fun networkAvailable():Boolean? {
        stabilityInputs?.let { return it.network() }
        return try {
            val connectivity=context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            connectivity.getNetworkCapabilities(connectivity.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true
        } catch(_:Exception) { null }
    }

    private fun providerCursor(table:String,projection:Array<String>?=null):Cursor? {
        stabilityInputs?.let { return it.provider(table,projection) }
        return context.contentResolver.query(Uri.parse("content://android.media.tv/$table"),projection,null,null,null)
    }

    private fun sharedChannels():Map<Long,String>? {
        val channels=HashMap<Long,String>()
        try {
            val cursor=providerCursor("channel",arrayOf("_id","display_name")) ?: return null
            cursor.use { c ->
                while(c.moveToNext() && channels.size<5000) {
                    channels[c.getLong(0)]=c.getString(1).orEmpty()
                }
            }
        } catch(_:Exception) { return null }
        return channels
    }

    private fun query(table: String, available: Set<String>,channels:Map<Long,String> = emptyMap()): List<Program>? {
        try {
            val cursor=providerCursor(table) ?: return null
            return cursor.use { c ->
                ProgramFeedParser.provider(c,table,available,channels) { pkg ->
                    try { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg,0)).toString() } catch (_: Exception) { pkg }
                }
            }
        } catch (_: Exception) { return null }
    }

    private fun catalog(seed: Seed): Program? {
        val file=File(dir,"${seed.id}.json")
        var json = cachedCatalog(file,500_000) { CatalogPayload.show(it,seed.id) }
        if (json == null || json.optInt("pretttvArtVersion") != 2 || System.currentTimeMillis()-file.lastModified()>86_400_000L) {
            try {
                val fresh=CatalogPayload.show(get("https://api.tvmaze.com/shows/${seed.id}", 250_000),seed.id)
                // Official episode stills supply photographic 16:9 scenes rather than title posters.
                // These are artwork references for each show, never claims about a user's episode.
                val episode=JSONObject(get("https://api.tvmaze.com/episodes/${seed.episode}",250_000))
                fresh.put("pretttvLandscape",episode.optJSONObject("image")?.optString("original").orEmpty())
                fresh.put("pretttvArtVersion",2)
                saveCatalog(file,fresh,500_000)
                json=fresh
            } catch (_: Exception) { sourceFailed() }
        }
        val j=json ?: return null
        catalogReadAt=maxOf(catalogReadAt,file.lastModified())
        return ProgramFeedParser.tvmaze(j,seed.id,seed.pkg,seed.app)
    }

    private fun cinemeta(type:String,catalog:String,extra:String):List<Program>? {
        val file=File(dir,"cinemeta-$type-$catalog-$extra.json")
        var data=cachedCatalog(file,1_500_000,CatalogPayload::cinemeta)
        if(data==null || System.currentTimeMillis()-file.lastModified()>21_600_000L) {
            try {
                val suffix=if(extra.isBlank())"" else "/$extra"
                val fresh=CatalogPayload.cinemeta(get("https://v3-cinemeta.strem.io/catalog/$type/$catalog$suffix.json",1_500_000))
                saveCatalog(file,fresh,1_500_000); data=fresh
            } catch(_:Exception) { sourceFailed() }
        }
        val rows=data?.optJSONArray("metas") ?: run { sourceFailed(); return null }
        catalogReadAt=maxOf(catalogReadAt,file.lastModified())
        return ProgramFeedParser.cinemeta(rows,type,catalog)
    }

    private fun cachedCatalog(file:File,limit:Int,parse:(String)->JSONObject):JSONObject? = try {
        if(file.isFile && file.length() in 1..limit.toLong() && System.currentTimeMillis()-file.lastModified() in 0..OfflineSnapshot.MAX_AGE) {
            parse(file.inputStream().use { it.readBytesCapped(limit) }.toString(Charsets.UTF_8))
        } else null
    } catch(_:Exception) { null }

    private fun saveCatalog(file:File,data:JSONObject,limit:Long) {
        val attempt=readingAttempt ?: throw InterruptedIOException("Refresh ended")
        val bytes=data.toString().toByteArray(Charsets.UTF_8)
        CatalogWriteGate.commit(attempt.current) { AtomicPrivateFile.write(file,bytes,limit) }
    }

    private fun get(url:String,limit:Int):String {
        val attempt=readingAttempt ?: throw InterruptedIOException("Refresh ended")
        if(!attempt.current())throw InterruptedIOException("Refresh cancelled")
        try {
            val value=stabilityInputs?.request?.invoke(url,limit) ?: attempt.transport.get(url,limit)
            if(!attempt.current())throw InterruptedIOException("Refresh cancelled")
            return value
        } catch(e:Exception) {
            sourceFailed()
            throw e
        }
    }

    private data class Seed(val id:Int,val pkg:String,val app:String,val episode:Int)
    companion object {
        /** Host-testable boundary: no provider progress can reach local-only consumers. */
        internal fun selectViewingHistory(history:PlaybackHistory,rows:List<Program>,mode:ViewingHistoryMode,
            available:Set<String>,excluded:Set<String>,settingsEpoch:Long,cachedFeeds:Set<String> = emptySet(),
            modeGeneration:Long=history.modeGeneration):List<Program> {
            // A stale provider clock may place a newly played episode beyond the display cap.
            // Apply that cap only after ranking local and provider evidence together.
            val candidates=ProviderPlaybackPolicy.candidates(rows,available,excluded)
            val merged=history.merge(candidates,settingsEpoch,mode,cachedFeeds,modeGeneration)
            return ContentPolicy.clean(merged.filter { it.packageName in available },excluded)
        }
        private const val STREMIO="com.stremio.one"
        private val SEEDS=listOf(
            Seed(44933,"com.apple.atve.androidtv.appletv","Apple TV",2238231),
            Seed(52341,"com.disney.disneyplus","Disney+",2333948),
            Seed(46562,"com.wbd.stream","Max",2423934),
            Seed(53647,"com.netflix.ninja","Netflix",2382723),
            Seed(54198,"com.hulu.livingroomplus","Hulu",2328025),
            Seed(45039,"com.apple.atve.androidtv.appletv","Apple TV",2270552))
    }
}

internal fun java.io.InputStream.readBytesCapped(limit:Int):ByteArray {
    val out=java.io.ByteArrayOutputStream(); val buffer=ByteArray(8192)
    while (true) { val count=read(buffer); if(count<0)break; if(out.size()+count>limit)throw java.io.IOException("Response too large"); out.write(buffer,0,count) }
    return out.toByteArray()
}
