package fi.jommi.rivi

// Built on Rivi v0.15, Copyright (c) 2026 Jommi, MIT. See assets/rivi-license.txt.
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.animation.ValueAnimator
import android.content.*
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.text.TextUtils
import android.util.TypedValue
import android.view.*
import android.widget.*
import java.util.Date

/** Three native compositions sharing Rivi's app discovery, preferences and arrangement model. */
class MainActivity : Activity() {
    private val recovery = SafeHomeController(this)
    private val doubleHome = DoubleHome()
    private val quickSwitcher = QuickSwitcher(this)
    private var switchAfterResume = false
    private val guest get() = HomeModes.guest(this)
    private val spoilers get() = settings.getBoolean("protectEpisodes", true)
    private lateinit var prefs: Prefs
    private lateinit var repo: AppRepository
    private lateinit var contentRepo: ContentRepository
    private lateinit var weatherRepo: WeatherRepository
    private val settingsKeys=SettingsKeyPolicy(Build.MANUFACTURER)
    private val appShortcutKeys=AppShortcutKeyPolicy(Build.MANUFACTURER)
    private var weatherHeader:WeatherHeaderView?=null
    private var bluetoothQuickSwitch:BluetoothQuickSwitch?=null
    private var weatherLoadingDialog:AlertDialog?=null
    private lateinit var artwork: ArtworkLoader
    private val settings by lazy { getSharedPreferences("pretttv", MODE_PRIVATE) }
    private val playback by lazy { PlaybackHistory(this) }
    private val personal by lazy { PersonalizationStore(this) }
    private val rowSections=LinkedHashMap<String,LinearLayout>()
    private val rowValues=HashMap<String,Any>()
    private val boundPrograms=HashMap<String,Program?>()
    private var discoverRotation=DiscoverRotation(candidateLimit=180)
    private var discoverUndoUnavailable=false
    private var renderedRowPreferences:RowPreferences?=null
    private var homeStatus:TextView?=null
    private var appActionPanel:Dialog?=null
    private val settingsDialogs=mutableSetOf<AlertDialog>()
    private val settingsPanel = HomeSettingsController(this, settingsDialogs) { backupDeparted }
    private val liveSearch by lazy {
        HomeSearchCoordinator(this, Handler(loader.looper), ui, ::orderedApps, { content }, { settingsSuspended }, ::launch, ::openProgram)
    }
    private var deferActiveRefresh=false
    private var providerRefreshPending=false
    private var pausedForContent=false
    private var returningFromStop=false
    private var refreshAfterFrame=false
    private val finishWarmStart=Runnable {
        refreshAfterFrame=false
        if(visible && !isFinishing && !isDestroyed) {
            resumeHomeData()
            if(providerRefreshPending && !settingsSuspended)refreshProviderRows()
            loadVisibleArt()
        }
    }
    private val warmFrame=android.view.Choreographer.FrameCallback {
        ui.post(finishWarmStart)
    }
    private val deferredRows=HashSet<String>()
    private var appReturnViewport:Viewport?=null
    private var reminderBanner:TextView?=null
    private var teamLoadingDialog:AlertDialog?=null
    private val dismissedReminders=HashSet<String>()
    private var watchlistOffset=0
    private var nextRowFocus:String?=null
    private var lastContentFocus:View?=null
    private var navigationBar:View?=null
    private var navigationSelection="nav-home"
    private var layout = HomeLayout.DESK
    private var deskStage: AfterHoursStage? = null
    private var deskSelection: String? = null
    private val desk get() = layout == HomeLayout.DESK && !guest
    private val split get() = desk && settings.getBoolean(HomeLayoutSelection.SPLIT,
        settings.getBoolean(HomeLayoutSelection.PANORAMA,true))
    private val panorama get() = desk && !split && settings.getBoolean(HomeLayoutSelection.PANORAMA,true)
    private var content = HomeContent()
    private var apps = emptyList<AppEntry>()
    private var inputs: AppEntry? = null
    private var visible = false
    private var dirty = true
    // Private, default-off seam used only by isolated instrumentation injecting fixed rows.
    private var fixtureRefreshSuspended=false
    private var backupDeparted=false
    private var settingsGeneration=SettingsBackupGuard.generation
    private val resumeSettings=Runnable { resumeHomeData() }
    private val settingsSuspended get()=backupDeparted || SettingsBackupGuard.busy ||
        SettingsBackupGuard.recoveryRequired || settingsGeneration!=SettingsBackupGuard.generation
    @Volatile private var generation = 0
    private var appLoadError=false
    private var appDiscoveryComplete=false
    private var scale = 1f
    private var ready = false
    private var homeRequested=false
    private lateinit var root: ScrollView
    private lateinit var page: LinearLayout
    private lateinit var clock: TextView
    private var firstCard: View? = null
    private var appAnchor: View? = null
    private var libraryAnchor:View?=null
    private var showAnchor: View? = null
    private val focusables = LinkedHashMap<String, View>()
    private val horizontalRows=LinkedHashMap<String,HorizontalScrollView>()
    private val windowedRows=LinkedHashMap<String,WindowedRow>()
    private val windowedPrograms=HashMap<String,List<Program>>()
    private val focusRows=HashMap<View,FocusRow>()
    private val rowMotion=HashMap<HorizontalScrollView,ValueAnimator>()
    private val navigation = HomeRowNavigation(rowMotion) { scrollDirection = it }
    private data class Viewport(val focus:String?=null,val y:Int=0,val rows:Map<String,Int> = emptyMap(),val contentFocus:String?=null)
    private var pendingViewport:Viewport?=null
    private var viewportRevision=0
    private val appCards = HashMap<String, MutableList<PrettTvCard>>()
    private val originalAppArt by lazy { OriginalApp.entries.associateWith { OriginalAppArtwork.render(this,it) } }
    private class CardArt(val card:PrettTvCard,val url:String,val w:Int,val h:Int,val request:ArtworkRequest=ArtworkRequest(),var loaded:Boolean=false,var ticket:ArtworkLoader.Ticket?=null)
    private val cardArt=ArrayList<CardArt>()
    private val ui = Handler(Looper.getMainLooper())
    private var artworkScanScheduled=false
    private val scanArtwork=Runnable { artworkScanScheduled=false; loadVisibleArt() }
    private val retryArtwork = Runnable { loadVisibleArt() }
    private val retryApps = Runnable { if(visible && dirty)reload() }
    private var scrollDirection=1
    @Volatile private var iconEpoch=0
    private var iconsLoading=false
    private val failedIcons=HashSet<String>()
    private var iconsReleased=false
    private var returnArt=emptySet<Bitmap>()
    private val releaseBackgroundArt=Runnable {
        if(!visible) {
            trimArtwork(true,returnArt)
            returnArt=emptySet()
        }
    }
    private val loader = HandlerThread("pretttv-apps").apply { start() }
    private val background = Handler(loader.looper)
    private val health by lazy { HomeHealth(window,Handler(loader.looper)) }
    private val createdAt=SystemClock.uptimeMillis()
    // A view's observer merges into the window on attachment. Register these once per
    // visible window, otherwise every layout rebuild adds more listeners to the same tree.
    private val homeScroll=ViewTreeObserver.OnScrollChangedListener { scheduleArtworkScan() }
    private val homeFocus=ViewTreeObserver.OnGlobalFocusChangeListener { _,next ->
        if(next!=null)health.focusChanged()
        if(next!=null && (next.tag as? String)?.startsWith("favorite-")==true)deskStage?.rememberApp(next)
        if(next?.tag is String && !(next.tag as String).startsWith("nav-"))lastContentFocus=next
        if(next!=null && deferredRows.any { key->rowSections[key]?.let { !descendant(next,it) }==true })
            ui.post { if(visible && !isFinishing && !isDestroyed)refreshProviderRows() }
    }
    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { dirty=true; if(visible)reload() }
    }
    private val tickReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { updateClock() }
    }
    private val ink = PrettTvColors.TEXT
    private val muted = PrettTvColors.MUTED
    private val bgColor = PrettTvColors.BACKGROUND
    private fun px(n:Int) = (n*scale+.5f).toInt()
    private val wide get() = layout==HomeLayout.BALANCED
    private val inner get() = if(desk)1768 else if(wide)BalancedHomeLayout.WIDTH else 1808
    private val balancedFont get() = resources.configuration.fontScale
    private val interfaceSize get() = AppReadability.dimensions(this).size
    private val discovery get() = settings.getBoolean("discovery",true)
    private val viewingHistoryMode get()=ViewingHistoryMode.read(settings)
    private val sportsPackages get() = settings.getStringSet("sportsPackages",setOf("com.rblive.app")).orEmpty().toSet()

    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        window.decorView.visibility=View.VISIBLE
        if (recovery.start()) return
        if (!guest && state==null && intent?.isHomeDelivery() == true) doubleHome.press(SystemClock.elapsedRealtime())
        SettingsBackupGuard.enableAfterWriterIntegration()
        prefs=Prefs(this); repo=AppRepository(this); artwork=ArtworkLoader(this)
        personal.onUndoChanged={ ui.post { if(!isFinishing && !isDestroyed)updateUndoAction() } }
        layout=HomeLayoutSelection.read(settings,settingsGeneration,migrate = !HomeModes.paused(this))
        applyIntent(intent)
        scale=resources.displayMetrics.widthPixels/1920f
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(bgColor))
        window.decorView.systemUiVisibility=View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        contentRepo=newContentRepository()
        weatherRepo=WeatherRepository(this) { updateWeatherHeader() }
        render(reset=true)
        if(!guest && checkSelfPermission("android.permission.READ_TV_LISTINGS")!=android.content.pm.PackageManager.PERMISSION_GRANTED && !settings.getBoolean("tvPermissionAsked",false)) {
            editSettings { it.putBoolean("tvPermissionAsked",true) }
            requestPermissions(arrayOf("android.permission.READ_TV_LISTINGS"),41)
        }
        val filter=IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED); addAction(Intent.ACTION_PACKAGE_CHANGED); addDataScheme("package")
        }
        if(Build.VERSION.SDK_INT>=33)registerReceiver(packageReceiver,filter,Context.RECEIVER_NOT_EXPORTED) else registerReceiver(packageReceiver,filter)
    }
    override fun onStart() {
        super.onStart()
        if (recovery.active) return
        visible=true
        health.start(returningFromStop,if(returningFromStop)SystemClock.uptimeMillis() else createdAt)
        window.decorView.viewTreeObserver.apply {
            addOnGlobalFocusChangeListener(homeFocus)
            addOnScrollChangedListener(homeScroll)
        }
        returnArt=emptySet()
        ui.removeCallbacks(releaseBackgroundArt)
        if (!guest) AppUpdater.checkWhenHomeVisible(this)
        RbtvHandoffService.cancel()
        registerReceiver(tickReceiver,IntentFilter(Intent.ACTION_TIME_TICK).apply { addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) })
        updateClock()
        if(returningFromStop && ready && !settingsSuspended) {
            refreshAfterFrame=true
            android.view.Choreographer.getInstance().postFrameCallback(warmFrame)
        } else {
            resumeHomeData()
            ui.post(retryArtwork)
        }
        // onStop removes timers; preserve recovery for cards still in their failure backoff.
        ui.postDelayed(retryArtwork,30_000)
    }
    override fun onStop() {
        recovery.stop()
        if (recovery.active) { super.onStop(); return }
        quickSwitcher.dismiss()
        doubleHome.reset()
        switchAfterResume=false
        health.stop()
        window.decorView.viewTreeObserver.apply {
            removeOnGlobalFocusChangeListener(homeFocus)
            removeOnScrollChangedListener(homeScroll)
        }
        returningFromStop=true
        android.view.Choreographer.getInstance().removeFrameCallback(warmFrame)
        ui.removeCallbacks(finishWarmStart)
        refreshAfterFrame=false
        settingsKeys.reset()
        appShortcutKeys.reset()
        AppUpdater.cancelHomeCheck()
        visible=false; deskStage?.pause(); contentRepo.stop(); weatherRepo.stop(); artwork.cancel(); unregisterReceiver(tickReceiver)
        iconEpoch++;iconsReleased=iconsReleased || iconsLoading;iconsLoading=false
        ui.postDelayed(releaseBackgroundArt,30_000)
        appActionPanel?.dismiss(); appActionPanel=null
        weatherLoadingDialog?.dismiss(); weatherLoadingDialog=null
        teamLoadingDialog?.dismiss(); teamLoadingDialog=null
        stopRowMotion(); cancelArtworkScan(); ui.removeCallbacks(retryArtwork); ui.removeCallbacks(retryApps); cardArt.forEach { it.request.cancel() }
        ui.removeCallbacks(resumeSettings)
        if(!HomeModes.paused(this) && !settingsSuspended)(currentFocus?.tag as? String)?.let { focus -> editSettings { it.putString("focus",focus) } }
        super.onStop()
    }
    override fun onTrimMemory(level:Int) {
        super.onTrimMemory(level)
        if (recovery.active) return
        // UI_HIDDEN is not critical pressure: preserve the short app-return path for 30 seconds.
        if(level==ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)artwork.trimTo(3*1024*1024)
        else if(level>=ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level==ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            releaseArtwork(!visible)
        else if(level==ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)artwork.trimTo(3*1024*1024)
    }
    @Deprecated("Deprecated in Java")
    override fun onLowMemory() { super.onLowMemory();if (!recovery.active) releaseArtwork(!visible) }
    // Measure the outgoing viewport before Android hides the window. These are references
    // to the existing view tree, with a small ceiling independent of the decoder LRU.
    private fun captureReturnArt():Set<Bitmap> {
        if(!ready || !root.isShown || settingsSuspended)return emptySet()
        val budget=HomeArtBudget<Bitmap>(Runtime.getRuntime().maxMemory())
        val bounds=Rect()
        fun keep(card:PrettTvCard) {
            val bitmap=card.art ?: return
            if(!bitmap.isRecycled && card.getGlobalVisibleRect(bounds))budget.offer(bitmap,bitmap.allocationByteCount)
        }
        (currentFocus as? PrettTvCard)?.let(::keep)
        deskStage?.retain(budget)
        cardArt.forEach { keep(it.card) }
        appCards.values.forEach { cards->cards.forEach(::keep) }
        return budget.contents()
    }
    private fun releaseArtwork(all:Boolean) {
        returnArt=emptySet()
        trimArtwork(all,emptySet())
    }
    private fun trimArtwork(all:Boolean,keep:Set<Bitmap>) {
        iconEpoch++;iconsLoading=false
        if(all)artwork.cancel()
        deskStage?.trim(all,keep)
        artwork.trimTo(0)
        val bounds=Rect()
        cardArt.forEach { item->if(item.card.art !in keep && (all || !item.card.getGlobalVisibleRect(bounds))) {
            item.ticket?.cancel();item.ticket=null;item.request.cancel();item.card.art=null;item.loaded=false
        } }
        apps.forEach { entry->
            val cards=appCards[entry.key].orEmpty()
            if(entry.bitmap !in keep && (all || cards.none { !it.isLibraryCard && it.getGlobalVisibleRect(bounds) })) {
                entry.bitmap=null;cards.filterNot { it.isLibraryCard }.forEach { it.art=null }
            }
            if(entry.libraryBitmap !in keep && (all || cards.none { it.isLibraryCard && it.getGlobalVisibleRect(bounds) })) {
                entry.libraryBitmap=null;cards.filter { it.isLibraryCard }.forEach { it.art=null }
            }
        }
        iconsReleased=true
    }
    override fun onPause() {
        recovery.stop()
        if (recovery.active) { super.onPause(); return }
        pausedForContent=true;stopRowMotion()
        health.resetInput()
        returnArt=captureReturnArt()
        BluetoothControlSession.cancel(this);BluetoothControlSession.unlisten(this)
        super.onPause()
    }
    override fun onResume() {
        super.onResume()
        if (recovery.active) { recovery.resume(); return }
        pausedForContent=false
        if (switchAfterResume && appDiscoveryComplete) showRecentApps()
        returnArt=emptySet()
        returningFromStop=false
        // Audio devices is translucent: returning from it can resume Home without onStart.
        // Reclaim the listener here so its switch cannot retain a stale/busy panel state.
        BluetoothControlSession.listen(this) { bluetoothQuickSwitch?.bind(it) }
        if(!BluetoothControlSession.busy)BluetoothControlSession.start(this)
        if(settingsSuspended)return
        if(providerRefreshPending && !refreshAfterFrame)refreshProviderRows()
        val saved=appReturnViewport ?: return
        appReturnViewport=null
        // A retained card already has the right scroll and focus. A queued restore
        // here could pull focus back after the user's first D-pad press.
        if(pendingViewport==null && currentFocus?.tag==saved.focus && viewport()==saved)return
        val revision=viewportRevision
        val focusBeforeRestore=currentFocus
        ui.post {
            if(visible && !pausedForContent && !isFinishing && !isDestroyed &&
                revision==viewportRevision && currentFocus===focusBeforeRestore) {
                restoreRows(saved.rows)
                focusTarget(saved.focus)?.requestFocusFromTouch()
                root.scrollTo(0,saved.y); revealFocus(currentFocus)
            }
        }
    }
    override fun onDestroy() {
        recovery.close()
        if (!recovery.active) {
            backupDeparted=true
            settingsPanel.dismissAll()
            personal.onUndoChanged=null
            liveSearch.dismiss()
            quickSwitcher.dismiss()
            generation++
            unregisterReceiver(packageReceiver)
            contentRepo.close()
            weatherRepo.close()
            artwork.close()
        }
        ui.removeCallbacksAndMessages(null)
        background.removeCallbacksAndMessages(null)
        loader.quitSafely()
        super.onDestroy()
    }
    override fun onConfigurationChanged(newConfig:Configuration) {
        recovery.stop()
        super.onConfigurationChanged(newConfig)
        if (!recovery.active) render()
    }
    private fun Intent.isHomeDelivery() = action == Intent.ACTION_MAIN && hasCategory(Intent.CATEGORY_HOME)
    override fun onNewIntent(i:Intent?) {
        super.onNewIntent(i)
        if (recovery.active) { recovery.home(); return }
        if (quickSwitcher.showing && i?.isHomeDelivery() == true && !i.hasExtra("layout")) {
            quickSwitcher.dismiss()
            doubleHome.reset()
            return
        }
        if (i?.isHomeDelivery() == true && !guest && !i.hasExtra("layout")) {
            val second = doubleHome.press(SystemClock.elapsedRealtime())
            if (second && !settingsSuspended) {
                liveSearch.dismiss()
                appActionPanel?.dismiss()
                settingsPanel.dismissAll()
                switchAfterResume=true
                if (visible && !pausedForContent && appDiscoveryComplete) showRecentApps()
                return
            }
        } else doubleHome.reset()
        liveSearch.dismiss()
        val configureLayout=applyIntent(i)
        val warmHomeIntent = returningFromStop && ready &&
            i?.action == Intent.ACTION_MAIN && i.hasCategory(Intent.CATEGORY_HOME)
        if (configureLayout) {
            render(reset=true)
            if (visible) startContent()
        } else if (!warmHomeIntent) {
            resetHomePosition()
        }
    }
    override fun onRequestPermissionsResult(requestCode:Int,permissions:Array<out String>,grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(!recovery.active && requestCode==41 && visible)startContent()
    }
    private fun applyIntent(i:Intent?):Boolean {
        if(i?.hasExtra("layout")!=true)return false
        val choice=HomeLayout.fromIntent(i.getStringExtra("layout"))
        // Never replay a Guest request when the owner activity is recreated.
        i.removeExtra("layout")
        if(choice==null || HomeModes.paused(this) || !editSettings { HomeLayoutSelection.select(it,choice) })return false
        layout=choice
        return true
    }

    private fun editSettings(change:(SharedPreferences.Editor)->Unit):Boolean =
        SettingsBackupGuard.tryWrite(settingsGeneration) { settings.edit().also(change).apply() }

    private fun newContentRepository():ContentRepository {
        val modeGeneration=HomeModes.generation(this)
        return ContentRepository(this) { value ->
            if(!settingsSuspended && !HomeModes.paused(this) && modeGeneration==HomeModes.generation(this))SettingsBackupGuard.tryWrite(settingsGeneration) {
                val removed=personal.consumePlaybackHistory(value.watching,settingsGeneration,modeGeneration)
                val filtered=withTitlePreferences(value)
                if(filtered!=content || removed>0) {
                    if (deskSelection != null && desk && AfterHoursModel.moreRecent(content,filtered)) deskSelection=null
                    val statusOnly=removed==0 && filtered.copy(refreshing=content.refreshing,refreshFailed=content.refreshFailed,offline=content.offline)==content
                    content=filtered
                    if(statusOnly)updateHomeStatus() else refreshProviderRows()
                }
                if(removed>0)Toast.makeText(this,"Started watching · removed from Watchlist. Undo is in the top bar.",Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun suspendSettingsSources() {
        backupDeparted=true;generation++;iconEpoch++;iconsLoading=false;dirty=true
        ui.removeCallbacks(retryApps);background.removeCallbacksAndMessages(null)
        contentRepo.stop();weatherRepo.stop()
        liveSearch.dismiss()
        appActionPanel?.dismiss();appActionPanel=null
        settingsPanel.dismissAll()
    }

    private fun openSettingsBackup() {
        suspendSettingsSources()
        if(!safeStart(Intent(this,SettingsBackupActivity::class.java),"Local settings backup"))resumeHomeData()
    }

    /** Never block the UI on a cancelled restore's disk rollback. */
    private fun resumeHomeData() {
        ui.removeCallbacks(resumeSettings)
        if(!visible || isFinishing || isDestroyed)return
        if(SettingsBackupGuard.busy) { ui.postDelayed(resumeSettings,100);return }
        backupDeparted=false
        val changed=settingsGeneration!=SettingsBackupGuard.generation
        if(changed) {
            settingsGeneration=SettingsBackupGuard.generation
            generation++;iconEpoch++;personal.clearUndoHistory()
            appReturnViewport=null;pendingViewport=null;providerRefreshPending=false;deferredRows.clear()
            lastContentFocus=null;nextRowFocus=null;watchlistOffset=0;viewportRevision++
            contentRepo.close();contentRepo=newContentRepository()
            content=HomeContent();dirty=true
        }
        val savedLayout=HomeLayoutSelection.read(settings,settingsGeneration,migrate = !HomeModes.paused(this))
        if(changed || layout!=savedLayout) { layout=savedLayout;render(reset=true) }
        if(SettingsBackupGuard.recoveryRequired) {
            AlertDialog.Builder(this).setTitle("Local settings need recovery")
                .setMessage("A restore could not verify disk rollback. Automatic settings writers are paused. Check Local settings backup for a valid pre-restore copy. If none is available, recovery requires an explicit diagnostic import of a known-good settings export retained before the failure.")
                .setPositiveButton("Check local recovery") { _,_->openSettingsBackup() }
                .setNegativeButton("Close",null).showReadable()
            return
        }
        if (!guest) weatherRepo.start()
        if(dirty || apps.isEmpty())reload() else { if(iconsReleased)loadAppArtwork(visibleOnly=true);startContent() }
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (recovery.active) { recovery.home(); return }; deskStage?.resetSelection(); firstCard?.requestFocusFromTouch(); root.smoothScrollTo(0,0); selectNavigation("nav-home") }
    override fun dispatchKeyEvent(event:KeyEvent):Boolean {
        if (recovery.active) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode != KeyEvent.KEYCODE_HOME) doubleHome.reset()
        val measure=event.action==KeyEvent.ACTION_DOWN &&
            event.keyCode in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
        if(!measure)return handleHomeKey(event)
        health.beginKey(event.eventTime)
        return try { handleHomeKey(event) } finally { health.finishKey() }
    }
    private fun handleHomeKey(event:KeyEvent):Boolean {
        // The global helper consumes its gestures before they reach this foreground fallback.
        // Arrows/OK take the direct navigation path without recovery storage or device lookups.
        if(appShortcutKeys.packageFor(event.keyCode)!=null) {
            val appKey=appShortcutKeys.handle(event.action,event.keyCode,event.repeatCount,event.deviceId,event.downTime,
                event.isCanceled,StockRecoveryStore.paused(this),RemoteAppLauncher.isController(event))
            if(appKey!=AppShortcutKeyPolicy.Decision.PASS) {
                if(appKey==AppShortcutKeyPolicy.Decision.OPEN_APP) {
                    val target=appShortcutKeys.packageFor(event.keyCode)
                    if(target!=null && !RemoteAppLauncher.open(this,target))
                        Toast.makeText(this,"This shortcut's app is unavailable",Toast.LENGTH_SHORT).show()
                }
                return true
            }
        }
        if(settingsKeys.isSettingsKey(event.keyCode)) {
            val settingsKey=settingsKeys.handle(event.action,event.keyCode,event.repeatCount,event.deviceId,event.downTime,
                event.isCanceled,StockRecoveryStore.paused(this))
            if(settingsKey!=SettingsKeyPolicy.Decision.PASS) {
                if(settingsKey==SettingsKeyPolicy.Decision.OPEN_SETTINGS && !TvSettingsLauncher.open(this))
                    Toast.makeText(this,"Could not open TV settings",Toast.LENGTH_SHORT).show()
                return true
            }
        }
        val focused = currentFocus
        if(event.keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_3 && event.hasNoModifiers() &&
            !settingsSuspended && hasWindowFocus() && focused != null && deskStage != null) {
            if(event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0 && !event.isCanceled)
                deskStage?.shortcut(event.keyCode - KeyEvent.KEYCODE_1)
            return true
        }
        if (navigation.handle(event, focused, focusRows[focused])) return true
        return super.dispatchKeyEvent(event)
    }
    private fun stopRowMotion() = navigation.finish()
    private fun selectNavigation(key:String) { navigationSelection=key; updateNavigation() }
    private fun updateUndoAction() {
        val action=focusables["nav-undo"] as? TextView ?: return
        val label=if (guest) null else personal.undoLabel()
        if(label==null && action.hasFocus())focusables["nav-home"]?.requestFocusFromTouch()
        action.visibility=if(label==null)View.GONE else View.VISIBLE
        action.contentDescription=label?.let { "Undo: $it" } ?: "Undo"
        if(label==null && navigationSelection=="nav-undo")navigationSelection="nav-home"
        val navigation=focusables.filterKeys { it.startsWith("nav-") }.values.filter { it.visibility==View.VISIBLE }
        navigation.forEachIndexed { index,view ->
            view.nextFocusLeftId=navigation[(index-1).coerceAtLeast(0)].id
            view.nextFocusRightId=navigation[(index+1).coerceAtMost(navigation.lastIndex)].id
        }
        updateNavigation()
    }
    private fun undoRecentChange() {
        val label=personal.undoLabel() ?: return
        discoverUndoUnavailable=false
        val undone=personal.undo()
        if(undone!=null) refreshPersonalHome()
        updateUndoAction()
        Toast.makeText(this,if(discoverUndoUnavailable)"Previous picks are no longer available. Nothing restored."
            else if(undone==null)"Couldn't undo $label. Try again." else "Undone · $undone",Toast.LENGTH_SHORT).show()
    }
    private fun navigationMark() = android.graphics.drawable.LayerDrawable(arrayOf(
        GradientDrawable().apply { setColor(if(panorama)0xffc6d8f0.toInt() else PrettTvColors.FOCUS); cornerRadius=px(2).toFloat() }
    )).apply {
        setLayerSize(0,px(if(desk)76 else 26),px(if(desk)5 else 3))
        setLayerGravity(0,Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM)
        setLayerInsetBottom(0,px(3))
    }
    private fun updateNavigation() {
        focusables.filterKeys { it.startsWith("nav-") }.forEach { (key,view)->
            (view as? TextView)?.apply {
                val selected=key==navigationSelection
                background=round(if(isFocused || (selected && !desk))PrettTvColors.SELECTED else PrettTvColors.BACKGROUND,if(isFocused)PrettTvColors.FOCUS else 0)
                setTextColor(if(selected || isFocused) ink else muted)
                isSelected=selected
                if(selected && foreground==null) foreground=navigationMark()
                else if(!selected) foreground=null
            }
        }
    }
    override fun onKeyDown(key:Int,event:KeyEvent):Boolean { if(!recovery.active && key==KeyEvent.KEYCODE_MENU) { menu(); return true }; return super.onKeyDown(key,event) }

    private fun text(value:String,size:Int,color:Int=ink,bold:Boolean=false)=TextView(this).apply {
        text=value; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size)*resources.configuration.fontScale)
        typeface=resources.getFont(if(bold) R.font.barlow_semibold else R.font.barlow_regular)
        maxLines=1; ellipsize=TextUtils.TruncateAt.END; gravity=Gravity.CENTER_VERTICAL; includeFontPadding=false
    }
    private fun column()=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; clipChildren=false; clipToPadding=false }
    private fun row()=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; clipChildren=false; clipToPadding=false }
    private fun round(color:Int,stroke:Int=0)=GradientDrawable().apply { setColor(color); cornerRadius=px(CardStyle.radius(wide)).toFloat(); if(stroke!=0)setStroke(px(2),stroke) }
    private fun register(v:View,key:String) { v.tag=key; v.id=View.generateViewId(); focusables[key]=v }
    private fun button(label:String,key:String,action:()->Unit):TextView=text(label,26).apply {
        isFocusable=true; isClickable=true; gravity=Gravity.CENTER; setPadding(px(17),0,px(17),0)
        background=round(PrettTvColors.RAISED); register(this,key)
        setOnFocusChangeListener { _,focus -> background=round(if(focus)PrettTvColors.SELECTED else PrettTvColors.RAISED,if(focus)PrettTvColors.FOCUS else 0); setTextColor(ink) }
        setOnClickListener { action() }
    }
    private fun section(title:String,extra:String=""):View=row().apply {
        addView(text(title,28,ink,true),LinearLayout.LayoutParams(0,px(44),1f))
        if(extra.isNotEmpty())addView(text(extra,19,muted),LinearLayout.LayoutParams(-2,px(44)))
    }
    private fun watchingSection(title:String,key:String):View {
        val heading=if(BalancedHomeLayout.stackedHeading(balancedFont))column() else row()
        val caption=text(title,28,ink,true)
        heading.addView(caption,if(heading.orientation==LinearLayout.HORIZONTAL)LinearLayout.LayoutParams(0,px(52),1f) else LinearLayout.LayoutParams(-1,px(52)))
        val choices=row()
        for((mode,label) in listOf(ViewingHistoryMode.COMBINED to "All activity",ViewingHistoryMode.THIS_TV_ONLY to "This TV")) {
            val selected=mode==viewingHistoryMode
            val action=button(label,"$key-history-${mode.name.lowercase()}") { applyViewingHistoryMode(mode) }.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_PX,22f*scale*balancedFont)
                isSelected=selected
                contentDescription="$label. ${if(selected)"Selected. " else ""}"+if(mode==ViewingHistoryMode.COMBINED)"Includes activity shared by your apps." else "Viewing observed on this TV."
                fun paint(focused:Boolean) { background=round(PrettTvColors.SURFACE,if(focused)ink else if(selected)PrettTvColors.SECONDARY else PrettTvColors.EDGE) }
                paint(false);setOnFocusChangeListener { _,focused->paint(focused) }
                setOnLongClickListener { chooseViewingHistory();true }
            }
            choices.addView(action,LinearLayout.LayoutParams(px((174*balancedFont).toInt()),px((48*balancedFont).toInt())).apply { marginStart=px(12) })
        }
        constrainRow(choices)
        heading.addView(choices,LinearLayout.LayoutParams(-2,-2).apply { gravity=Gravity.END or Gravity.CENTER_VERTICAL })
        return heading
    }
    private fun gap(n:Int) { page.addView(View(this),LinearLayout.LayoutParams(1,px(n))) }
    private fun updateClock() {
        if(::clock.isInitialized)clock.text=android.text.format.DateFormat.getTimeFormat(this).format(Date())
        deskStage?.updateEndTime()
        updateHomeStatus()
    }
    private fun updateWeatherHeader() {
        if(!guest && ::weatherRepo.isInitialized)weatherHeader?.bind(weatherRepo.state,weatherRepo.prefs.enabled,weatherRepo.prefs.units)
    }

    private fun viewport(focus:String?=null)=Viewport(
        focus ?: (currentFocus?.tag as? String) ?: (lastContentFocus?.tag as? String) ?: settings.getString("focus",null),
        if(ready)root.scrollY else 0,horizontalRows.mapValues { it.value.scrollX },lastContentFocus?.tag as? String)

    private fun focusTarget(key:String?):View? {
        fun available(view:View?)=view?.takeIf { it.isFocusable && it.visibility==View.VISIBLE }
        available(focusables[key])?.let { return it }
        if(wide && (key?.startsWith("next-")==true || key=="discovery-empty"))
            return (0 until BalancedHomeLayout.POSTER_COUNT).firstNotNullOfOrNull { available(focusables["next-$it"]) }
                ?: available(focusables["discovery-empty"])
        return key?.let { value -> windowedRows.values.firstNotNullOfOrNull { available(it.ensure(value)) } }
    }
    private fun restoreRows(rows:Map<String,Int>) {
        rows.forEach { (key,x)->
            windowedRows[key]?.updateWindow(x,horizontalRows[key]?.width ?: px(inner))
            horizontalRows[key]?.scrollTo(x,0)
        }
    }

    /** Home resets navigation, not the unchanged hierarchy and already decoded artwork. */
    private fun resetHomePosition() {
        deskStage?.resetSelection()
        appReturnViewport=null
        if(!ready || pendingViewport!=null || !root.isLaidOut || root.isLayoutRequested) { render(reset=true); return }
        stopRowMotion()
        // A pending restore from the app we just left must not undo the explicit Home action.
        pendingViewport=null; viewportRevision++; homeRequested=false
        selectNavigation("nav-home")
        firstCard?.requestFocusFromTouch(); lastContentFocus=firstCard
        horizontalRows.values.forEach { it.scrollTo(0,0) }
        root.scrollTo(0,0)
        loadVisibleArt()
    }

    private fun render(reset:Boolean=false,restore:Viewport?=null) {
        if(isFinishing || isDestroyed)return
        returnArt=emptySet()
        stopRowMotion()
        deferredRows.clear()
        deskStage?.discard();deskStage=null
        if(reset || !desk)deskSelection=null
        if(reset) { homeRequested=true; navigationSelection="nav-home" }
        val oldScale=scale
        val current=if(homeRequested)Viewport() else restore ?: pendingViewport ?: viewport()
        scale=resources.displayMetrics.widthPixels/1920f*interfaceSize.factor
        val ratio=if(oldScale>0f)scale/oldScale else 1f
        val saved=if(ratio==1f)current else current.copy(y=(current.y*ratio).toInt(),rows=current.rows.mapValues { (_,x)->(x*ratio).toInt() })
        pendingViewport=saved
        val revision=++viewportRevision
        artwork.cancel(); cancelArtworkScan(); ui.removeCallbacks(retryArtwork); cardArt.clear(); focusables.clear(); horizontalRows.clear(); windowedRows.clear(); windowedPrograms.clear(); focusRows.clear(); appCards.clear(); rowSections.clear(); rowValues.clear(); boundPrograms.clear(); firstCard=null; appAnchor=null; libraryAnchor=null; showAnchor=null
        root=ScrollView(this).apply { isFillViewport=true; isVerticalScrollBarEnabled=false; overScrollMode=View.OVER_SCROLL_NEVER; clipChildren=false; clipToPadding=false }
        page=column().apply {
            val width=resources.displayMetrics.widthPixels
            val inset=HomeInterfaceSize.inset(width,px(inner))
            setPadding(inset,0,width-px(inner)-inset,px(40))
        }
        val stage=FrameLayout(this).apply { setBackgroundColor(bgColor); clipChildren=false; clipToPadding=false }
        root.addView(page,ViewGroup.LayoutParams(-1,-2)); stage.addView(root,FrameLayout.LayoutParams(-1,-1).apply { topMargin=px(if(desk)113 else 104) })
        buildHeader(stage)
        if (guest) {
            gap(22)
            page.addView(text("Guest mode", 38, ink, true), LinearLayout.LayoutParams(-1, px(60)))
            page.addView(text("Personal rows are hidden. Streaming apps keep their own history.", 24, muted), LinearLayout.LayoutParams(-1, px(48)))
            gap(18)
        } else when(layout) {
            HomeLayout.DESK -> buildAfterHours()
            HomeLayout.BALANCED -> buildBalanced()
            HomeLayout.CINEMA -> buildCinema()
            HomeLayout.QUIET -> buildQuiet()
        }
        if (!guest) gap(if(wide)56 else 66)
        buildAllApps()
        gap(28)
        val foot=button("About prettTV · Credits","credits") { credits() }
        val hint=if (guest) "Settings to end Guest mode" else "Hold OK on Home for recent apps.  •  Hold OK on a card for options."
        page.addView(text(hint,21,muted),LinearLayout.LayoutParams(-1,px(48)))
        page.addView(foot,LinearLayout.LayoutParams(px(330),px(54)))
        firstCard?.nextFocusUpId=focusables["nav-home"]!!.id
        if (!split) firstCard?.nextFocusLeftId=firstCard!!.id
        lastContentFocus=firstCard
        setContentView(stage); ready=true; updateClock()
        updateHomeStatus()
        val renderedRoot=root
        // Restore after measurement, when horizontal scroll bounds are known. A feed refresh
        // that rebuilds again before this frame inherits the same pending viewport.
        window.decorView.viewTreeObserver.addOnPreDrawListener(object:ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw():Boolean {
                window.decorView.viewTreeObserver.removeOnPreDrawListener(this)
                if(root!==renderedRoot || revision!=viewportRevision)return true
                restoreRows(saved.rows)
                if(saved.focus?.startsWith("nav-")==true)lastContentFocus=focusTarget(saved.contentFocus) ?: firstCard
                val target=focusTarget(saved.focus) ?: firstCard ?: focusables.values.firstOrNull()
                if(target?.requestFocus()!=true)firstCard?.requestFocus()
                root.scrollTo(0,saved.y)
                revealFocus(currentFocus)
                pendingViewport=null; homeRequested=false
                loadVisibleArt()
                return true
            }
        })
    }
    private fun buildHeader(stage:FrameLayout) {
        val header=row().apply {
            gravity=Gravity.CENTER_VERTICAL; isBaselineAligned=false
            val width=resources.displayMetrics.widthPixels
            val inset=HomeInterfaceSize.inset(width,px(1808))
            setPadding(inset,px(if(desk)21 else 16),width-px(1808)-inset,px(if(desk)0 else 16)); setBackgroundColor(PrettTvColors.BACKGROUND)
        }
        val navigation=row()
        val entries=listOf(Triple("Home","nav-home",{ resetHomePosition() }),
            Triple("Undo","nav-undo",{ undoRecentChange() }),
            Triple("Shows","nav-shows",{ focusTarget(showAnchor?.tag as? String)?.requestFocusFromTouch(); Unit }),
            Triple("Library","nav-apps",{ libraryAnchor?.requestFocusFromTouch(); Unit }),
            Triple("Inputs","nav-inputs",{ openInputs() }),
            Triple("Search","nav-search",{ search() }),Triple("Settings","nav-settings",{ menu() }),
            Triple("Bluetooth","nav-bluetooth",{ Unit })).filterNot { guest && it.second in setOf("nav-shows", "nav-undo") }
        val buttons=entries.map { (label,key,action)->
            button(label,key) { selectNavigation(key); action() }.apply {
                setPadding(px(22),0,px(22),0)
                if(desk && key!="nav-bluetooth") {
                    setTextSize(TypedValue.COMPLEX_UNIT_PX,px(31)*balancedFont)
                    if(key=="nav-home")typeface=resources.getFont(R.font.barlow_semibold)
                }
                if(key=="nav-home" && !guest) {
                    setOnLongClickListener { showRecentApps(); true }
                    contentDescription="Home. Hold OK for recent apps."
                }
                setOnFocusChangeListener { _,_->updateNavigation() }
                setOnKeyListener { _,code,event ->
                    when(code) {
                        KeyEvent.KEYCODE_DPAD_UP->true
                        KeyEvent.KEYCODE_DPAD_DOWN->{ if(event.action==KeyEvent.ACTION_DOWN)(focusTarget(lastContentFocus?.tag as? String) ?: firstCard)?.requestFocusFromTouch(); true }
                        else->false
                    }
                }
                if(key!="nav-bluetooth")navigation.addView(this,LinearLayout.LayoutParams(-2,px(if(desk)92 else 56)).apply { rightMargin=px(12) })
                if(key=="nav-bluetooth") {
                    setPadding(px(18),0,px(18),0)
                    minWidth=px(72)
                    bluetoothQuickSwitch=BluetoothQuickSwitch(this,{
                        BluetoothControlSession.toggle(this@MainActivity)
                    },{ safeStart(Intent(this@MainActivity,BluetoothControlActivity::class.java),"Audio devices") },scale)
                        .also { it.bind(BluetoothControlSession.state) }
                }
            }
        }
        buttons.forEachIndexed { index,button ->
            button.nextFocusLeftId=buttons[(index-1).coerceAtLeast(0)].id
            button.nextFocusRightId=buttons[(index+1).coerceAtMost(buttons.lastIndex)].id
        }
        val navScroll=HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=false; isFocusable=false; overScrollMode=View.OVER_SCROLL_NEVER
            addView(navigation,ViewGroup.LayoutParams(-2,-1))
        }
        header.addView(navScroll,LinearLayout.LayoutParams(0,px(if(desk)92 else 56),1f))
        homeStatus=text("",19,muted).apply { gravity=Gravity.CENTER_VERTICAL or Gravity.END; maxWidth=px(270) }
        header.addView(homeStatus,LinearLayout.LayoutParams(-2,px(56)).apply { leftMargin=px(14) })
        weatherHeader=WeatherHeaderView(this,scale,panorama || split).apply { if (guest) visibility=View.GONE }
        header.addView(weatherHeader,LinearLayout.LayoutParams(-2,px(56)).apply { leftMargin=px(22) })
        clock=text("",if(desk)31 else 26,ink,desk).apply { gravity=Gravity.CENTER_VERTICAL or Gravity.END }
        header.addView(clock,LinearLayout.LayoutParams(-2,px(56)))
        // Keep the quick switch at the trailing edge, after the passive weather and clock.
        if (panorama || split) header.addView(View(this).apply {
            setBackgroundColor(PrettTvColors.EDGE)
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        },LinearLayout.LayoutParams(px(1).coerceAtLeast(1),px(31)).apply { leftMargin=px(24) })
        header.addView(buttons.last(),LinearLayout.LayoutParams(-2,px(56)).apply { leftMargin=px(if(panorama || split)4 else 22) })
        updateWeatherHeader()
        val bar=FrameLayout(this).apply {
            setBackgroundColor(PrettTvColors.BACKGROUND)
            addView(header,FrameLayout.LayoutParams(-1,-1))
            addView(View(this@MainActivity).apply { setBackgroundColor(PrettTvColors.DIVIDER) },FrameLayout.LayoutParams(-1,px(1),Gravity.BOTTOM))
        }
        navigationBar=bar
        stage.addView(bar,FrameLayout.LayoutParams(-1,px(if(desk)113 else 88)))
        updateNavigation()
        reminderBanner=button("","kickoff-reminder") {
            visibleReminders().firstOrNull()?.let { dismissedReminders.add(SportsPolicy.reminderKey(it)); contentRepo.acknowledgeReminder(it) }
            updateHomeStatus()
        }.apply { visibility=View.GONE; gravity=Gravity.CENTER_VERTICAL; maxLines=2 }
        page.addView(reminderBanner,LinearLayout.LayoutParams(-1,px(70)))
        updateUndoAction()
    }
    private fun buildAfterHours() {
        val stage = AfterHoursStage(this, scale, artwork, ::programArtwork, ::openProgram, ::programMenu,
            ::launch, sports = {
                val sports = rowSections["sports"]
                val target = if (sports == null) null else focusables.values.firstOrNull { descendant(it, sports) && it.isFocusable && it.visibility == View.VISIBLE }
                (target ?: showAnchor ?: appAnchor)?.requestFocusFromTouch()
            }, library = { (libraryAnchor ?: appAnchor)?.requestFocusFromTouch() },
            retry = { if (visible) { ui.removeCallbacks(retryArtwork); ui.postDelayed(retryArtwork, 30_000) } },
            selected = { program, key -> boundPrograms["feature"] = program; deskSelection = key },
            menu = { title, items ->
                val owner = deskStage
                dialog(title,items.map { (name, action) -> name to {
                    if (deskStage === owner) action()
                    else if (deskStage != null) {
                        Toast.makeText(this, "Home refreshed. Choose your shortcut again.", Toast.LENGTH_SHORT).show()
                        deskStage?.edit()
                    }
                    Unit
                } })
            },
            panorama = panorama, endInset = page.paddingRight, split = split,
            isSaved = { personal.isSaved(actionProgram(it)) }, toggle = { program ->
                if (!settingsSuspended && !HomeModes.paused(this)) {
                    SettingsBackupGuard.tryWrite(SettingsBackupGuard.generation, { toggleSavedTitle(actionProgram(program)) })
                }
            },
            save = { pins -> !settingsSuspended && !HomeModes.paused(this) &&
                editSettings { it.putString(HomeLayoutSelection.PINS, pins.encode()) } })
        deskStage = stage
        stage.titles?.let { register(it, "desk-list") }
        stage.controls?.let { controls ->
            controls.rows.forEachIndexed { i, tile -> register(tile, "desk-row-$i") }
            register(controls.watch, "desk-save")
        }
        register(stage.feature, "feature")
        stage.pins.forEachIndexed { i, tile -> register(tile, "desk-pin-$i") }
        firstCard = stage.titles ?: stage.feature
        if (!panorama && !split) gap(40)
        page.addView(stage, LinearLayout.LayoutParams(-1, px(if(split)761 else if(panorama)709 else 669)).apply {
            if (panorama) rightMargin = -page.paddingRight
        })
        gap(if(split)31 else 38)
        page.addView(View(this).apply { setBackgroundColor(PrettTvColors.DIVIDER) }, LinearLayout.LayoutParams(-1, px(1)))
        gap(if(split)21 else 32)
        buildApps(if(split)106 else 117)
        stage.connect(focusables.getValue("nav-inputs"), focusables.filterKeys {
            it.startsWith("favorite-") || it == "empty-app-row"
        }.values.toList())
        gap(56)
        buildContentRows()
        refreshDesk()
    }

    private fun refreshDesk() {
        val stage = deskStage ?: return
        val hidden = prefs.hidden
        stage.bind(content, orderedApps().filterNot { it.key in hidden },
            if ("watchlist" in rowSections) personal.watchlist() else emptyList(), apps.mapTo(hashSetOf()) { it.packageName },
            "sports" in rowSections, DeskPins.decode(settings.getString(HomeLayoutSelection.PINS, null)),
            deskSelection, spoilers)
    }

    private fun buildBalanced() {
        gap(BalancedHomeLayout.TOP_GAP)
        val upper=row()
        val feature=content.feature
        val stageHeight=BalancedHomeLayout.stageHeight(balancedFont)
        val hero=programCard(feature,PrettTvCard.Mode.SPLIT_HERO,"feature",BalancedHomeLayout.HERO_WIDTH,stageHeight)
        upper.addView(hero,LinearLayout.LayoutParams(px(BalancedHomeLayout.HERO_WIDTH),px(stageHeight)).apply { rightMargin=px(BalancedHomeLayout.SPLIT_GAP) })
        firstCard=hero
        val side=column()
        val heading=if(BalancedHomeLayout.stackedHeading(balancedFont))column() else row()
        heading.isBaselineAligned=false
        heading.setPadding(0,px(BalancedHomeLayout.HEADING_TOP_CLEARANCE),0,px(BalancedHomeLayout.HEADING_BOTTOM_CLEARANCE))
        val caption=text("Discover",29,ink,true).apply { gravity=Gravity.CENTER_VERTICAL }
        val different=button("Shuffle","different-picks") { differentPicks() }.apply {
            gravity=Gravity.CENTER
            setPadding(px(BalancedHomeLayout.DISCOVERY_ACTION_PADDING),0,px(BalancedHomeLayout.DISCOVERY_ACTION_PADDING),0)
            setTextSize(TypedValue.COMPLEX_UNIT_PX,22f*scale*balancedFont)
            background=round(PrettTvColors.SURFACE,PrettTvColors.EDGE)
            setOnFocusChangeListener { _,focused -> background=round(PrettTvColors.SURFACE,if(focused)ink else PrettTvColors.EDGE) }
        }
        val actionParams=LinearLayout.LayoutParams(px(BalancedHomeLayout.discoveryActionWidth(balancedFont)),
            px(BalancedHomeLayout.discoveryActionHeight(balancedFont)))
        if(BalancedHomeLayout.stackedHeading(balancedFont)) {
            heading.addView(caption,LinearLayout.LayoutParams(-1,0,1f))
            heading.addView(different,actionParams.apply { gravity=Gravity.END })
        } else {
            heading.addView(caption,LinearLayout.LayoutParams(0,-1,1f))
            heading.addView(different,actionParams.apply { gravity=Gravity.CENTER_VERTICAL })
        }
        side.addView(heading,LinearLayout.LayoutParams(-1,px(BalancedHomeLayout.headingHeight(balancedFont))))
        val shelf=FrameLayout(this).apply { clipChildren=false; clipToPadding=false }
        val posters=column()
        val next=balancedDiscovery()
        val rowHeight=BalancedHomeLayout.guideRowHeight(balancedFont)
        repeat(BalancedHomeLayout.POSTER_COUNT) { i ->
            val card=programCard(next.getOrNull(i),PrettTvCard.Mode.POSTER,"next-$i",BalancedHomeLayout.DISCOVERY_WIDTH,rowHeight)
            posters.addView(card,LinearLayout.LayoutParams(-1,px(rowHeight)))
        }
        shelf.addView(posters,FrameLayout.LayoutParams(-1,-1))
        val empty=button("No recommendations yet\nOpen your apps to explore","discovery-empty") { appAnchor?.requestFocusFromTouch() }.apply {
            maxLines=3; gravity=Gravity.CENTER; setPadding(px(24),px(24),px(24),px(24))
        }
        shelf.addView(empty,FrameLayout.LayoutParams(-1,-1))
        side.addView(shelf,LinearLayout.LayoutParams(-1,px(BalancedHomeLayout.shelfHeight(balancedFont))))
        upper.addView(side,LinearLayout.LayoutParams(px(BalancedHomeLayout.DISCOVERY_WIDTH),px(stageHeight)))
        page.addView(upper); gap(18); buildApps(94); gap(16)
        updateBalancedDiscovery(next)
        buildContentRows()
    }
    private fun updateBalancedDiscovery(next:List<Program>) {
        val hero=focusables["feature"] ?: return
        val different=focusables["different-picks"] ?: return
        val empty=focusables["discovery-empty"] ?: return
        val posters=(0 until BalancedHomeLayout.POSTER_COUNT).mapNotNull { focusables["next-$it"] }
        val focused=currentFocus
        val focusedProgram=if(focused in posters)boundPrograms[focused?.tag as? String]?.id else null
        posters.forEachIndexed { i,card ->
            updateBoundProgram("next-$i",next.getOrNull(i),BalancedHomeLayout.DISCOVERY_WIDTH,BalancedHomeLayout.guideRowHeight(balancedFont))
            card.visibility=if(i<next.size)View.VISIBLE else View.INVISIBLE
        }
        val available=posters.take(next.size)
        empty.visibility=if(available.isEmpty())View.VISIBLE else View.GONE
        (empty as? TextView)?.text=if(discoverRotation.current().hasMore)"This batch has no available picks\nChoose Shuffle above"
            else "No recommendations in this batch\nChoose Shows above or open your apps"
        different.contentDescription=if(discoverRotation.current().hasMore)"Shuffle. Show another available batch."
            else "Shuffle. No more unseen picks available."
        val entry=available.firstOrNull() ?: empty
        hero.nextFocusRightId=entry.id
        available.forEachIndexed { i,card ->
            card.nextFocusLeftId=hero.id
            card.nextFocusRightId=card.id
            card.nextFocusUpId=available.getOrNull(i-1)?.id ?: different.id
            card.nextFocusDownId=available.getOrNull(i+1)?.id ?: appAnchor?.id ?: hero.id
        }
        empty.nextFocusLeftId=hero.id; empty.nextFocusRightId=empty.id
        empty.nextFocusUpId=different.id; empty.nextFocusDownId=appAnchor?.id ?: hero.id
        different.nextFocusLeftId=hero.id;different.nextFocusRightId=different.id
        different.nextFocusUpId=focusables.getValue("nav-home").id;different.nextFocusDownId=entry.id
        focusables.filterKeys { it.startsWith("favorite-") || it=="empty-app-row" }.values.forEachIndexed { i,view ->
            view.nextFocusUpId=if(i<5)hero.id else available.lastOrNull()?.id ?: entry.id
        }
        val retained=focusedProgram?.let { id->next.indexOfFirst { it.id==id }.takeIf { it>=0 }?.let(available::getOrNull) }
        if(retained!=null && retained!==focused)retained.requestFocusFromTouch()
        else if((focused in posters || focused===empty) && focused?.visibility!=View.VISIBLE)entry.requestFocusFromTouch()
    }
    private fun buildCinema() {
        val hero=programCard(content.feature,PrettTvCard.Mode.HERO,"feature",inner,470)
        firstCard=hero; page.addView(hero,LinearLayout.LayoutParams(-1,px(470))); gap(18)
        buildApps(116); gap(15)
        buildContentRows()
    }
    private fun buildQuiet() {
        page.addView(text("A little less noise. More of what you love.",28,muted),LinearLayout.LayoutParams(-1,px(42))); gap(20)
        buildApps(176); gap(20)
        buildContentRows()
    }
    private fun buildContentRows() {
        showAnchor=null
        val config=personal.rowPreferences(); renderedRowPreferences=config
        for(key in config.ordered(rowLabels.keys).filter { it !in config.hidden && (it!="episodes" || content.newEpisodes.isNotEmpty()) }) {
            val container=column(); page.addView(container); rowSections[key]=container
            fillContentRow(key,container,config); rowValues[key]=rowValue(key)
        }
    }
    private val rowLabels get()=linkedMapOf("watching-shows" to "Continue watching · Shows","watching-movies" to "Continue watching · Movies",
        "watchlist" to "Watchlist","episodes" to "New episodes","sports" to "Live sports","discover" to "Suggestions","explore" to "Discover","trending" to "Trending","new" to "New releases")
    private fun programsFor(key:String):List<Program> = when(key) {
        "watching-shows"->content.visibleWatching.filter { it.mediaType=="series" }
        "watching-movies"->content.visibleWatching.filter { it.mediaType=="movie" }
        "watchlist"->personal.watchlist()
        "episodes"->content.newEpisodes.map { it.asProgram() }
        "discover"->content.suggestions
        "explore"->content.discover
        "trending"->content.trending
        "new"->content.newReleases
        else->emptyList()
    }
    private fun rowValue(key:String):Any = if(key=="sports")listOf(content.games,content.liveSports,sportsPackages) else programsFor(key)
    private fun fillContentRow(key:String,container:LinearLayout,config:RowPreferences) {
        val outer=page; page=container
        try {
            if(key=="sports")buildLiveSports() else {
                val continuation=wide && key.startsWith("watching-") && config.size(key)==RowCardSize.STANDARD
                val height=if(continuation)BalancedHomeLayout.continuationHeight(balancedFont) else when(config.size(key)) { RowCardSize.SMALL->190; RowCardSize.STANDARD->218; RowCardSize.LARGE->270 }
                val note=when(key) { "watchlist"->"Saved by you"; "episodes"->"Episode released · availability unconfirmed"; "new"->"Past 120 days"; "watching-shows","watching-movies"->if(viewingHistoryMode==ViewingHistoryMode.THIS_TV_ONLY)"This TV only · Most recent first" else "Most recent first"; else->"" }
                val empty=when {
                    key=="watchlist"->"Save something for later\nHold OK on a title → Add to Watchlist"
                    key.startsWith("watching-") && viewingHistoryMode==ViewingHistoryMode.THIS_TV_ONLY->"No local viewing recorded yet\nEnable Playback tracking, or hold OK on a title to correct recent viewing"
                    key=="watching-shows"->"No shared shows yet\nOpen your apps to start watching"
                    key=="watching-movies"->"No shared movies yet\nOpen your apps to start watching"
                    else->""
                }
                val all=programsFor(key)
                val titles=when {
                    key=="watchlist"->{ watchlistOffset=watchlistOffset.coerceIn(0,((all.size-1).coerceAtLeast(0)/60)*60);all.drop(watchlistOffset).take(60) }
                    key in setOf("discover","explore","trending","new")->all.take(config.limit(key))
                    else->all
                }
                fun turnSavedPage(offset:Int) {
                    watchlistOffset=offset; rowValues.remove("watchlist")
                    nextRowFocus=personal.watchlist().getOrNull(offset)?.let { "watchlist-${ContentIdentity.key(it)}" }
                    refreshHomeRows()
                }
                val previous=if(key=="watchlist" && watchlistOffset>0)"Newer saved titles" to { turnSavedPage(watchlistOffset-60) } else null
                val next=if(key=="watchlist" && watchlistOffset+60<all.size)"Older saved titles" to { turnSavedPage(watchlistOffset+60) } else null
                val sourceNote=if(key=="watchlist" && all.size>60)"${watchlistOffset+1}–${watchlistOffset+titles.size} of ${all.size} saved" else note
                buildShowRow(rowLabels[key].orEmpty(),titles,height,key,if(continuation)3 else config.size(key).visibleCards,sourceNote,empty,previous,next,
                    if(continuation)PrettTvCard.Mode.CONTINUATION else PrettTvCard.Mode.SHOW)
            }
            gap(24)
        } finally { page=outer }
    }
    private fun refreshProviderRows() {
        if(pausedForContent || refreshAfterFrame || appActionPanel?.isShowing==true) { providerRefreshPending=true; return }
        providerRefreshPending=false; deferActiveRefresh=true
        try { refreshHomeRows() } finally { deferActiveRefresh=false }
    }
    /** Keep browsing rows stable, but apply Continue watching chronology immediately. */
    private fun refreshHomeRows() {
        if(guest || !ready || isFinishing || isDestroyed)return
        refreshSearch()
        val config=personal.rowPreferences()
        val keys=config.ordered(rowLabels.keys).filter { it !in config.hidden && (it!="episodes" || content.newEpisodes.isNotEmpty()) }
        if(config!=renderedRowPreferences || keys!=rowSections.keys.toList()) { render(); return }
        val requestedFocus=nextRowFocus
        var saved=if(requestedFocus!=null)viewport(requestedFocus) else pendingViewport ?: viewport()
        nextRowFocus=null
        var rebuilt=false
        val oldFocus=currentFocus
        var replacement:String?=null
        for((key,container) in rowSections) {
            val value=rowValue(key)
            if(rowValues[key]==value)continue
            val oldCards=focusables.values.filter { descendant(it,container) }
            val oldIndex=windowedRows[key]?.indexOf(oldFocus) ?: oldCards.indexOf(oldFocus)
            // Playback return normally preserves focus in this row. Deferring its order
            // would refresh the episode/progress yet leave the newest viewing buried.
            val keepOrder=deferActiveRefresh && oldIndex>=0 && key!="watching-shows" && key!="watching-movies"
            if(key!="sports" && rebindStableRow(key,oldCards,keepOrder)) {
                if(keepOrder && rowValues[key]!=value)deferredRows.add(key)
                else { rowValues[key]=value; deferredRows.remove(key) }
                continue
            }
            deferredRows.remove(key)
            if(!rebuilt) {
                stopRowMotion(); rebuilt=true
                saved=if(requestedFocus!=null)viewport(requestedFocus) else pendingViewport ?: viewport()
            }
            forgetRow(container); container.removeAllViews()
            fillContentRow(key,container,config); rowValues[key]=value
            if(oldIndex>=0)replacement=windowedRows[key]?.let { window->
                window.ensure(oldIndex.coerceAtMost(window.keys.lastIndex))?.tag as? String
            } ?: focusables.values.filter { descendant(it,container) }.let { it.getOrNull(oldIndex.coerceAtMost(it.lastIndex))?.tag as? String }
        }
        if(desk)refreshDesk() else if(layout!=HomeLayout.QUIET) {
            val feature=content.feature
            updateBoundProgram("feature",feature,if(wide)BalancedHomeLayout.HERO_WIDTH else inner,if(wide)BalancedHomeLayout.stageHeight(balancedFont) else 470)
            if(wide)updateBalancedDiscovery(balancedDiscovery())
        }
        updateHomeStatus()
        showAnchor=rowSections.values.asSequence().flatMap { section -> focusables.values.asSequence().filter { descendant(it,section) } }.firstOrNull() ?: firstCard
        if(!rebuilt) { loadVisibleArt(); return }
        pendingViewport=saved
        val revision=++viewportRevision
        if(focusTarget(saved.focus)==null && replacement!=null)pendingViewport=saved.copy(focus=replacement)
        val renderedRoot=root
        window.decorView.viewTreeObserver.addOnPreDrawListener(object:ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw():Boolean {
                window.decorView.viewTreeObserver.removeOnPreDrawListener(this)
                if(root!==renderedRoot || revision!=viewportRevision)return true
                restoreRows(saved.rows)
                (focusTarget(saved.focus) ?: focusTarget(replacement) ?: firstCard)?.requestFocus()
                renderedRoot.scrollTo(0,saved.y); revealFocus(currentFocus)
                pendingViewport=null; homeRequested=false
                loadVisibleArt(); return true
            }
        })
    }
    private fun rebindStableRow(key:String,views:List<View>,keepOrder:Boolean):Boolean {
        if(key=="watchlist")return false // Pagination controls are part of this row's structure.
        val cards=views.filterIsInstance<PrettTvCard>()
        if(cards.isEmpty() || cards.any { it.width<=0 || it.height<=0 })return false
        val config=personal.rowPreferences()
        val next=programsFor(key).let { if(key in setOf("discover","explore","trending","new"))it.take(config.limit(key)) else it }
        val old=windowedPrograms[key] ?: cards.map { boundPrograms[it.tag as? String] ?: return false }
        if(next.map { it.id }.distinct().size!=next.size)return false
        val byId=next.associateBy { it.id }
        // Removed/expired content must never linger just because a row has focus.
        if(old.any { it.id !in byId })return false
        if(!keepOrder && old.map { it.id }!=next.map { it.id })return false
        if(key in windowedPrograms)windowedPrograms[key]=old.map { byId.getValue(it.id) }
        cards.forEach { card->
            val previous=boundPrograms[card.tag as? String] ?: return false
            val updated=byId.getValue(previous.id)
            if(previous!=updated)bindProgram(card,updated,(card.width/scale).toInt(),(card.height/scale).toInt())
        }
        return true
    }
    private fun descendant(view:View,parent:ViewGroup):Boolean {
        var item:android.view.ViewParent?=view.parent
        while(item!=null) { if(item===parent)return true; item=item.parent }
        return false
    }
    /** Retain the old viewport where possible, but never strand focus after a row moves. */
    private fun revealFocus(target:View?) {
        if(target==null || !descendant(target,root))return
        for(scroll in horizontalRows.values)if(descendant(target,scroll)) {
            val bounds=Rect(0,0,target.width,target.height)
            scroll.offsetDescendantRectToMyCoords(target,bounds)
            val left=scroll.scrollX; val right=left+scroll.width
            val dx=when { bounds.left<left->bounds.left-left; bounds.right>right->bounds.right-right; else->0 }
            if(dx!=0)scroll.scrollBy(dx,0)
        }
        val bounds=Rect(0,0,target.width,target.height)
        root.offsetDescendantRectToMyCoords(target,bounds)
        val top=root.scrollY; val bottom=top+root.height
        val dy=when { bounds.top<top->bounds.top-top; bounds.bottom>bottom->bounds.bottom-bottom; else->0 }
        if(dy!=0)root.scrollBy(0,dy)
    }
    private fun forgetRow(container:ViewGroup) {
        val removed=focusables.values.filter { descendant(it,container) }.toSet()
        removed.forEach { view->focusables.remove(view.tag as? String); boundPrograms.remove(view.tag as? String); focusRows.remove(view) }
        horizontalRows.entries.removeAll { descendant(it.value,container) }
        windowedRows.entries.removeAll { if(descendant(it.value,container)) { windowedPrograms.remove(it.key);true } else false }
        cardArt.removeAll { if(it.card in removed) { it.request.cancel();it.ticket?.cancel(); true } else false }
        appCards.values.forEach { cards->cards.removeAll { it in removed } }
        if(lastContentFocus in removed)lastContentFocus=null
    }
    private fun updateHomeStatus() {
        val age=if(content.snapshotAt>0)android.text.format.DateUtils.getRelativeTimeSpanString(content.snapshotAt,System.currentTimeMillis(),60_000).toString() else ""
        homeStatus?.text=when {
            content.refreshing->""
            content.offline->"Offline · ${if(age.isEmpty())"saved content" else "saved $age"}"
            content.refreshFailed->"Update unavailable${if(age.isEmpty())"" else " · saved $age"}"
            else->""
        }
        val reminders=visibleReminders()
        reminderBanner?.apply { text=reminders.firstOrNull()?.let { "Starting soon · ${it.title} · OK to dismiss" }.orEmpty(); visibility=if(reminders.isEmpty())View.GONE else View.VISIBLE }
    }
    private fun visibleReminders():List<SportsEvent> {
        val now=System.currentTimeMillis()
        return content.kickoffReminders.filter { SportsPolicy.reminderKey(it) !in dismissedReminders && it.fresh(now) && it.startsAt>now }
    }
    private fun buildLiveSports() {
        val size=personal.rowPreferences().size("sports")
        val count=size.visibleCards
        val cardHeight=when(size) { RowCardSize.SMALL->190; RowCardSize.STANDARD->218; RowCardSize.LARGE->270 }
        if(content.games.isNotEmpty()) {
            page.addView(section("Live sports","Live & upcoming · ESPN · Opens ${sportsDestination()?.label ?: "sports apps"}"))
            val strip=row(); val width=(inner-count*20-46)/count
            val now=System.currentTimeMillis()
            content.games.forEachIndexed { i,event ->
                val tile=PrettTvCard(this,scale,PrettTvCard.Mode.SPORT).apply {
                    register(this,"game-${event.id}"); title=event.title; summary=event.heading(now); detail=event.detail(now); action=event.network.ifBlank { event.league }
                    val destination=sportsDestination()?.label ?: "sports apps"
                    contentDescription="$title. $summary. $detail. Open $destination; select the channel in the app."
                    setOnClickListener { openSports(event) }
                    setOnLongClickListener { sportsInfo(event); true }
                }
                if(event.logo.isNotBlank())cardArt.add(CardArt(tile,event.logo,px(width),px(cardHeight)))
                strip.addView(tile,LinearLayout.LayoutParams(px(width),px(cardHeight)).apply { if(i<content.games.lastIndex)rightMargin=px(20) })
            }
            constrainRow(strip)
            val scroll=HorizontalScrollView(this).apply {
                isFocusable=false; isHorizontalScrollBarEnabled=false; overScrollMode=View.OVER_SCROLL_NEVER
                clipChildren=true; clipToPadding=true; setPadding(0,px(6),0,px(6)); addView(strip,ViewGroup.LayoutParams(-2,px(cardHeight)))
            }
            page.addView(scroll,LinearLayout.LayoutParams(-1,px(cardHeight+12)))
            horizontalRows["sports-games"]=scroll
            gap(12)
        }
        if(content.liveSports.isNotEmpty()) {
            buildShowRow(if(content.games.isEmpty())"Live sports" else "From your sports apps",content.liveSports,cardHeight,"live-events",count,"Live events shared by apps")
            gap(12)
        } else if(content.games.isEmpty())page.addView(section("Live sports","Open a sports app"))
        val chosen=orderedApps().filter { it.packageName in sportsPackages }
        if(chosen.isEmpty()) {
            page.addView(button("Choose your sports apps","choose-sports") { chooseSportsApps() },LinearLayout.LayoutParams(-1,px(100)))
            return
        }
        val strip=row()
        chosen.forEach { e ->
            val tile=column()
            tile.addView(appCard(e,"sports-${e.key}"),LinearLayout.LayoutParams(px(320),px(112)))
            tile.addView(text("Open ${e.label}",22,muted),LinearLayout.LayoutParams(px(320),px(40)))
            strip.addView(tile,LinearLayout.LayoutParams(px(320),px(152)).apply { rightMargin=px(20) })
        }
        constrainRow(strip)
        val scroll=HorizontalScrollView(this).apply {
            isFocusable=false; isHorizontalScrollBarEnabled=false; overScrollMode=View.OVER_SCROLL_NEVER
            clipChildren=true; clipToPadding=true; setPadding(0,px(5),0,px(5))
            addView(strip,ViewGroup.LayoutParams(-2,px(152)))
        }
        page.addView(scroll,LinearLayout.LayoutParams(-1,px(162)))
        horizontalRows["sports-apps"]=scroll
    }
    private fun sportsDestination():AppEntry? = orderedApps().filter { it.packageName in sportsPackages }
        .let { entries -> entries.firstOrNull { it.packageName=="com.rblive.app" } ?: entries.firstOrNull() }
    private fun openSports(event:SportsEvent) {
        val target=sportsDestination()
        if(target==null) { chooseSportsApps(); return }
        if(target.packageName=="com.rblive.app" && RbtvHandoffService.supported(this,event)) {
            if(RbtvHandoffService.enabled(this)) {
                RbtvHandoffService.begin(event)
                val home=Intent().setClassName("com.rblive.app","com.rblive.tv.ui.home.HomeActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                if(safeStart(home,target.label))return
                RbtvHandoffService.cancel()
            } else {
                AlertDialog.Builder(this).setTitle("Open the matching game")
                    .setMessage("prettTV can find this game's two teams and kickoff time in RBTV, then leave the server choice to you. Enable prettTV game handoff in Accessibility. The helper operates only inside RBTV after you choose a game, for up to 30 seconds.")
                    .setPositiveButton("Enable helper") { _,_ -> safeStart(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),"Accessibility settings") }
                    .setNeutralButton("Open RBTV") { _,_ -> launch(target) }.setNegativeButton("Cancel",null).showReadable()
                return
            }
        }
        launch(target)
        Toast.makeText(this,"${event.title}: look for ${event.network.ifBlank { "the game" }} in ${target.label}. Channel availability varies.",Toast.LENGTH_LONG).show()
    }
    private fun sportsInfo(event:SportsEvent) {
        AlertDialog.Builder(this).setTitle(event.title)
            .setMessage("${event.heading(System.currentTimeMillis())}\n${event.detail(System.currentTimeMillis())}\n\nSchedule: ESPN. Broadcast labels do not guarantee availability. With game handoff enabled, prettTV looks for matching teams and kickoff in RBTV 3.0.320 for NFL, college football, NBA and Premier League. Unmatched events and other versions/leagues open RBTV for manual selection. You choose the server.")
            .setPositiveButton("Open ${sportsDestination()?.label ?: "sports apps"}") { _,_ -> openSports(event) }.setNegativeButton("Close",null).showReadable()
    }
    private fun programCard(p:Program?,mode:PrettTvCard.Mode,key:String,w:Int,h:Int):PrettTvCard {
        val corner=CardStyle.radius(wide).toFloat()
        val card=PrettTvCard(this,scale,mode,corner)
        register(card,key)
        bindProgram(card,p,w,h)
        if(showAnchor==null)showAnchor=card
        return card
    }
    private fun updateBoundProgram(key:String,p:Program?,w:Int,h:Int) {
        val card=focusables[key] as? PrettTvCard ?: return
        if(boundPrograms[key]==p && cardArt.firstOrNull { it.card===card }?.url.orEmpty()==programArtwork(key,p))return
        bindProgram(card,p,w,h)
    }
    private fun programArtwork(key:String?,program:Program?):String {
        return if (SpoilerPolicy.masked(program, spoilers)) "" else HomeArtwork.source(wide || desk,key,program,program?.let { content.presentationArtwork[it.id] })
    }
    private fun bindProgram(card:PrettTvCard,p:Program?,w:Int,h:Int) {
        val old=boundPrograms[card.tag as? String]
        val sameTitle=old!=null && p!=null && ContentIdentity.key(old)==ContentIdentity.key(p) && old.packageName==p.packageName
        fun artworkFor(program:Program?)=programArtwork(card.tag as? String,program)
        val masked=SpoilerPolicy.masked(p,spoilers)
        val artUrl=if (masked) "" else artworkFor(p).ifBlank { if(sameTitle)artworkFor(old) else "" }
        val existingArt=cardArt.firstOrNull { it.card===card }
        if(masked || !sameTitle || (artUrl.isBlank() && existingArt!=null))card.art=null
        if(existingArt==null || existingArt.url!=artUrl || existingArt.w!=px(w) || existingArt.h!=px(h))
            cardArt.removeAll { if(it.card===card) { it.request.cancel();it.ticket?.cancel(); true } else false }
        boundPrograms[card.tag as String]=p
        card.previewHidden = masked
        HomeProgramRenderer.bind(card, p?.let { SpoilerPolicy.display(it, spoilers) }, discovery, viewingHistoryMode)
        card.setOnClickListener { if(p==null)appAnchor?.requestFocus() else openProgram(p) }
        card.setOnLongClickListener { if(p!=null)programMenu(p,card) else menu(); true }
        if(artUrl.isNotBlank() && cardArt.none { it.card===card })cardArt.add(CardArt(card,artUrl,px(w),px(h)))
        card.invalidate()
    }
    private fun buildShowRow(title:String,programs:List<Program>,height:Int,key:String,count:Int,note:String="",emptyText:String="",previous:Pair<String,()->Unit>?=null,next:Pair<String,()->Unit>?=null,mode:PrettTvCard.Mode=PrettTvCard.Mode.SHOW) {
        page.addView(if(wide && key.startsWith("watching-"))watchingSection(title,key)
            else section(title,if(programs.isNotEmpty())listOf("${programs.size} titles",note).filter(String::isNotBlank).joinToString(" · ") else note))
        if(wide)gap(10)
        // Leave a visible slice of the next card to make horizontal scrolling discoverable.
        val cardGap=if(mode==PrettTvCard.Mode.CONTINUATION)CardStyle.CONTINUATION_GAP else CardStyle.CARD_GAP
        val width=if(mode==PrettTvCard.Mode.CONTINUATION)(inner-(count-1)*cardGap)/count else (inner-count*cardGap-46)/count
        if(programs.size>16 && key in setOf("discover","explore","trending","new")) {
            windowedPrograms[key]=programs
            val strip=WindowedRow(this,programs.map { "$key-${it.id}" },px(width),px(height),px(cardGap),{ index->
                val p=windowedPrograms.getValue(key)[index]
                programCard(p,PrettTvCard.Mode.SHOW,"$key-${p.id}",width,height)
            },{ view->
                focusables.remove(view.tag as? String);boundPrograms.remove(view.tag as? String);focusRows.remove(view)
                cardArt.removeAll { if(it.card===view) { it.ticket?.cancel();it.request.cancel();true } else false }
                (view as? PrettTvCard)?.art=null
                // Keep its tag for header/Back restoration even when the card is remounted later.
            },::constrainRow)
            windowedRows[key]=strip
            val scroll=HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled=false;overScrollMode=View.OVER_SCROLL_NEVER;isFocusable=false
                clipChildren=true;clipToPadding=true;setPadding(0,px(6),0,px(6))
                addView(strip,ViewGroup.LayoutParams(-2,px(height)))
                setOnScrollChangeListener { _,x,_,_,_->strip.updateWindow(x,this.width) }
            }
            horizontalRows[key]=scroll
            strip.updateWindow(0,px(inner))
            page.addView(scroll,LinearLayout.LayoutParams(-1,px(height+12)))
            return
        }
        val strip=row()
        previous?.let { (label,action)->strip.addView(button(label,"$key-page-previous",action).apply { maxLines=2 },LinearLayout.LayoutParams(px(width),px(height)).apply { rightMargin=px(20) }) }
        if(programs.isEmpty()) {
            val needsPermission=key.startsWith("watching") && checkSelfPermission("android.permission.READ_TV_LISTINGS")!=android.content.pm.PackageManager.PERMISSION_GRANTED
            val label=if(needsPermission)"Allow TV listings to see your progress\nPress OK to enable" else emptyText.ifBlank { if(discovery)"No titles available yet\nOpen apps or refresh from Settings" else "Discovery is off\nEnable discovery in Settings" }
            val empty=button(label, "$key-empty") {
                if(key.startsWith("watching") && checkSelfPermission("android.permission.READ_TV_LISTINGS")!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf("android.permission.READ_TV_LISTINGS"),41)
                else if(discovery || key.startsWith("watching"))appAnchor?.requestFocus() else menu()
            }.apply {
                maxLines=2; gravity=Gravity.CENTER_VERTICAL; setPadding(px(32),0,px(32),0)
                background=round(PrettTvColors.SURFACE,PrettTvColors.EDGE)
                setOnFocusChangeListener { _,f -> background=round(if(f)PrettTvColors.SELECTED else PrettTvColors.SURFACE,if(f)ink else PrettTvColors.EDGE); setTextColor(ink) }
            }
            if(showAnchor==null)showAnchor=empty
            strip.addView(empty,LinearLayout.LayoutParams(-1,px(height)))
        } else programs.forEachIndexed { i,p ->
            val identity=if(key=="watchlist")ContentIdentity.key(p) else p.id
            strip.addView(programCard(p,mode,"$key-$identity",width,height),LinearLayout.LayoutParams(px(width),px(height)).apply { if(i<programs.lastIndex)rightMargin=px(cardGap) })
        }
        next?.let { (label,action)->strip.addView(button(label,"$key-page-next",action).apply { maxLines=2 },LinearLayout.LayoutParams(px(width),px(height)).apply { leftMargin=px(20) }) }
        if(programs.isEmpty())page.addView(strip) else {
            val scroll=HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled=false; overScrollMode=View.OVER_SCROLL_NEVER
                isFocusable=false; clipChildren=true; clipToPadding=true; setPadding(0,px(6),0,px(6))
                addView(strip,ViewGroup.LayoutParams(-2,px(height)))
            }
            horizontalRows[key]=scroll
            page.addView(scroll,LinearLayout.LayoutParams(-1,px(height+12)))
        }
        constrainRow(strip)
    }
    // Scrolling remains frame-driven; visibility/network work runs at most once per 80 ms.
    // Keep one trailing scan so the final viewport is always populated after movement stops.
    private fun scheduleArtworkScan() {
        if(!visible || artworkScanScheduled)return
        artworkScanScheduled=true; ui.postDelayed(scanArtwork,80)
    }
    private fun cancelArtworkScan() {
        ui.removeCallbacks(scanArtwork); artworkScanScheduled=false
    }
    private fun loadVisibleArt() {
        if(!visible || isDestroyed)return
        deskStage?.loadVisible()
        val rect=Rect()
        val deskApps=deskStage?.visibleApps().orEmpty()
        if(!iconsLoading && apps.any { entry->appCards[entry.key].orEmpty().any {
            it.art==null && "${entry.key}:${it.isLibraryCard}" !in failedIcons && (it.getGlobalVisibleRect(rect) || (!it.isLibraryCard && entry.key in deskApps))
        } })loadAppArtwork(visibleOnly=true)
        val visibility=ArtworkVisibilityScan()
        val shown = ArrayList<CardArt>()
        val neighbours = ArrayList<CardArt>(2)
        val threshold = px(20)
        for (item in cardArt) {
            if (visibility.isVisible(item.card, rect) && rect.width() > threshold && rect.height() > threshold) {
                shown.add(item)
                continue
            }
            val scroll = item.card.parent?.parent as? HorizontalScrollView
            if (neighbours.size < 2 && scroll != null && visibility.rowVisible(scroll)) {
                val left = scroll.scrollX
                val right = left + scroll.width
                val near = if (scrollDirection > 0) item.card.left >= right && item.card.left < right + item.w + threshold
                    else item.card.right <= left && item.card.right > left - item.w - threshold
                if (near) {
                    neighbours.add(item)
                    continue
                }
            }
            item.releaseOffscreen()
        }
        // Free old jobs before admitting new ones. Recheck the prefetch budget after visible requests.
        for (item in shown) requestArtwork(item, prefetch = false)
        for (item in neighbours) {
            if (artwork.canPrefetch()) requestArtwork(item, prefetch = true) else item.releaseOffscreen()
        }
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
            if (bitmap != null && visible && item.card.getGlobalVisibleRect(Rect())) {
                item.card.art = bitmap
                item.loaded = true
            }
            if (bitmap == null && visible) {
                ui.removeCallbacks(retryArtwork)
                ui.postDelayed(retryArtwork, 30_000)
            }
        }
    }
    private fun orderedApps():List<AppEntry> {
        if (guest) return apps.sortedBy { it.label.lowercase(java.util.Locale.ROOT) }
        val items=apps.map { HomeModel.Item(it.key,it.packageName,it.label) }
        if(!settingsSuspended)SettingsBackupGuard.tryWrite(settingsGeneration) {
            if(!prefs.favouritesInitialised && apps.isNotEmpty()) { prefs.favourites=HomeModel.initialFavourites(repo.defaultFavouritePackages,items); prefs.favouritesInitialised=true }
        }
        val arranged=HomeModel.arrange(items,prefs.favourites,emptySet(),prefs.recentOrder(),emptyList())
        val byKey=apps.associateBy { it.key }
        return (arranged.favourites+arranged.rest).mapNotNull { byKey[it] }.distinctBy { it.key }
    }
    private fun appCard(e:AppEntry,key:String,cornerRadius:Float=CardStyle.radius(wide).toFloat(),library:Boolean=false):PrettTvCard=PrettTvCard(this,scale,if(library)PrettTvCard.Mode.LIBRARY else PrettTvCard.Mode.APP,cornerRadius).apply {
        borderlessDock = !library && panorama
        title=e.label; contentDescription=e.label; logoBounds=e.logoBounds; art=if(library)e.libraryBitmap else e.bitmap; register(this,key)
        appCards.getOrPut(e.key){ArrayList()}.add(this)
        setOnClickListener { launch(e) }; if (!guest) setOnLongClickListener { appMenu(e,key); true }
        if(appAnchor==null)appAnchor=this
        if(firstCard==null)firstCard=this
    }
    private fun buildApps(height:Int) {
        val entries=orderedApps().filter { it.key !in prefs.hidden }
        val range=text("",19,muted).apply { tag="your-apps-range";importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        if(!desk)page.addView(if(wide)row().apply {
            addView(text("Your apps",28,ink,true),LinearLayout.LayoutParams(0,px(44),1f))
            addView(range,LinearLayout.LayoutParams(-2,px(44)))
        } else section("Your apps","Hold OK for app actions"))
        if(wide)gap(8)
        val strip=row(); val width=if(desk)207 else CardStyle.APP_WIDTH
        val spacing=if(desk)16 else CardStyle.APP_GAP
        val captionHeight=if(wide)BalancedHomeLayout.appCaptionHeight(balancedFont) else 0
        if(entries.isEmpty()) {
            val choose=button(if(apps.isEmpty()) { if(appLoadError)"Apps unavailable · Retry" else if(appDiscoveryComplete)"No apps found · Retry" else "Loading your apps…" } else "Choose apps for this row","empty-app-row") { if(apps.isEmpty())reload() else reviewApps() }
            appAnchor=choose; if(firstCard==null)firstCard=choose
            choose.nextFocusLeftId=choose.id
            choose.nextFocusUpId=focusables["nav-home"]!!.id
            firstCard?.nextFocusDownId=choose.id
            strip.addView(choose,LinearLayout.LayoutParams(-1,px(height)))
            page.addView(strip); return
        }
        val scroll=HorizontalScrollView(this).apply {
            isFocusable=false; isHorizontalScrollBarEnabled=false; overScrollMode=View.OVER_SCROLL_NEVER
            clipChildren=true; clipToPadding=true; isSmoothScrollingEnabled=android.animation.ValueAnimator.areAnimatorsEnabled(); setPadding(0,px(4),0,px(4))
        }
        horizontalRows["your-apps"]=scroll
        fun updateRange() { range.text=AppRowRange.label(entries.size,scroll.scrollX,scroll.width,px(width),px(spacing)) }
        scroll.setOnScrollChangeListener { _,_,_,_,_->updateRange() }
        scroll.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_->updateRange() }
        entries.forEachIndexed { i,e ->
            val card=appCard(e,"favorite-${e.key}",if(split)18f else if(panorama)16f else if(desk)20f else CardStyle.radius(wide, favorite=true).toFloat())
            val tile:View=if(wide)column().apply {
                tag=card.tag
                addView(card,LinearLayout.LayoutParams(-1,px(height)))
                addView(text(e.label,21,muted).apply {
                    tag="app-caption-${e.key}";gravity=Gravity.CENTER;maxLines=1
                    ellipsize=android.text.TextUtils.TruncateAt.END
                    importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },LinearLayout.LayoutParams(-1,px(captionHeight)))
            } else card
            // Scale the cumulative edges so eight tiles fit exactly even on 720p panels.
            val start = i * (width + spacing)
            val tileWidth = if(desk)px(start + width) - px(start) else px(width)
            val gutter = if(desk)px(start + width + spacing) - px(start + width) else px(spacing)
            strip.addView(tile,LinearLayout.LayoutParams(tileWidth,px(height+captionHeight)).apply { if(i<entries.lastIndex)rightMargin=gutter })
        }
        if(firstCard?.tag=="feature")firstCard?.nextFocusDownId=appAnchor!!.id
        constrainRow(strip)
        scroll.addView(strip,ViewGroup.LayoutParams(-2,px(height+captionHeight)))
        page.addView(scroll,LinearLayout.LayoutParams(-1,px(height+captionHeight+8)))
    }
    private fun buildAllApps() {
        page.addView(section("Library · All apps"))
        val all=orderedApps(); val gutter=CardStyle.LIBRARY_GAP; val width=(inner-5*gutter)/6
        all.chunked(6).forEach { entries ->
            val strip=row()
            entries.forEachIndexed { i,e -> strip.addView(appCard(e,"app-${e.key}",library=true),LinearLayout.LayoutParams(px(width),px(154)).apply { if(i<5)rightMargin=px(gutter) }) }
            page.addView(strip,LinearLayout.LayoutParams(-1,px(154)).apply { bottomMargin=px(20) }); constrainRow(strip)
        }
        all.firstOrNull()?.let { libraryAnchor=focusables["app-${it.key}"] }
        if (guest) {
            if (all.isEmpty()) {
                val retry=button(if (appDiscoveryComplete || appLoadError) "Retry app search" else "Finding apps…", "guest-retry") { reload() }
                firstCard=retry
                libraryAnchor=retry
                page.addView(retry,LinearLayout.LayoutParams(px(350),px(64)))
            }
            return
        }
        page.addView(section("prettTV originals"))
        val originals=row()
        OriginalApp.entries.forEach { app ->
            val card=PrettTvCard(this,scale,PrettTvCard.Mode.LIBRARY,BalancedHomeLayout.CARD_RADIUS.toFloat()).apply {
                title=app.label; art=originalAppArt[app]; contentDescription=app.label
                register(this,"app-original-${app.route}")
                setOnClickListener { safeStart(Intent(this@MainActivity,DiscoveryActivity::class.java)
                    .putExtra("originalApp",app.route),app.label) }
            }
            originals.addView(card,LinearLayout.LayoutParams(px(width),px(154)).apply { rightMargin=px(gutter) })
            if(libraryAnchor==null)libraryAnchor=card
        }
        page.addView(originals,LinearLayout.LayoutParams(-1,px(154)).apply { bottomMargin=px(20) })
        constrainRow(originals)
    }
    private fun constrainRow(row:ViewGroup) {
        val cards=ArrayList<View>()
        fun collect(view:View) {
            if(view.isFocusable)cards.add(view)
            else if(view is ViewGroup)for(i in 0 until view.childCount)collect(view.getChildAt(i))
        }
        collect(row)
        if(cards.isEmpty())return
        val group=FocusRow(row,cards)
        cards.forEachIndexed { index,card ->
            focusRows[card]=group
            card.nextFocusLeftId=cards.getOrNull(index-1)?.id ?: card.id
            if(layout==HomeLayout.QUIET && card.tag.toString().startsWith("favorite-"))card.nextFocusUpId=focusables["nav-home"]!!.id
            card.nextFocusRightId=cards.getOrNull(index+1)?.id ?: card.id
        }
    }
    private fun sameEntry(a:AppEntry?,b:AppEntry?):Boolean {
        if(a==null || b==null)return a===b
        return a.key==b.key && a.packageName==b.packageName && a.label==b.label &&
            a.versionCode==b.versionCode && a.isBanner==b.isBanner &&
            a.intent.flags==b.intent.flags && a.intent.filterEquals(b.intent)
    }
    private fun reload() {
        if(fixtureRefreshSuspended || settingsSuspended)return
        val settingsEpoch=settingsGeneration
        dirty=false; val g=++generation
        iconEpoch++;iconsLoading=false;failedIcons.clear()
        ui.removeCallbacks(retryApps); background.removeCallbacksAndMessages(null)
        val previous=apps.associateBy { it.key }
        background.post {
            val found=AppRefreshWork.attempt({repo.discover()}) { e ->
                android.util.Log.w("PrettTvApps","Discovery failed: ${e.javaClass.simpleName}")
                ui.post { if(g==generation) {
                    dirty=true; appLoadError=true
                    if(apps.isEmpty() && visible)render()
                    if(visible)ui.postDelayed(retryApps,30_000)
                } }
            } ?: return@post
            if(g!=generation)return@post
            val input=AppRefreshWork.attempt({repo.inputsEntry()}) { }
            found.forEach { entry->previous[entry.key]?.takeIf { it.versionCode==entry.versionCode }?.let {
                entry.bitmap=it.bitmap;entry.logoBounds=it.logoBounds;entry.libraryBitmap=it.libraryBitmap
            } }
            ui.post { if(g==generation && settingsEpoch==SettingsBackupGuard.generation && !settingsSuspended) {
                // Unrelated package broadcasts often return exactly the same launcher set.
                // Keep the bound views (and their original AppEntry click targets) in that case.
                val unchanged=appDiscoveryComplete && !appLoadError && apps.size==found.size &&
                    sameEntry(inputs,input) && apps.indices.all { sameEntry(apps[it],found[it]) }
                appLoadError=false; appDiscoveryComplete=true
                if(!unchanged) { apps=found; inputs=input; render(); refreshSearch() }
                if (switchAfterResume && visible && !pausedForContent) showRecentApps()
                if(visible) { loadAppArtwork();startContent() } else iconsReleased=true
            } }
            if(g==generation)AppRefreshWork.attempt({repo.pruneCache(found.map { repo.cacheName(it,320,180,0f) }.toSet())}) { }
        }
    }
    /** Snapshot priority on the UI thread; all file reads and rasterisation stay on the worker. */
    private fun loadAppArtwork(visibleOnly:Boolean=false) {
        iconsReleased=false
        iconsLoading=true
        val epoch=++iconEpoch;val g=generation
        val bounds=Rect()
        val visibleTiles=appCards.filterValues { cards->cards.any { !it.isLibraryCard && it.getGlobalVisibleRect(bounds) } }.keys + deskStage?.visibleApps().orEmpty()
        val visibleMarks=appCards.filterValues { cards->cards.any { it.isLibraryCard && it.getGlobalVisibleRect(bounds) } }.keys
        val hidden=prefs.hidden
        val ordered=if(visibleOnly)apps else orderedApps().sortedBy { entry->
            if(entry.key in visibleTiles || entry.key in visibleMarks)0
            else if(entry.key !in hidden)1 else 2
        }
        val jobs=listOf(false,true).flatMap { library->
            val inView=if(library)visibleMarks else visibleTiles
            ordered.filter { entry->
                (!visibleOnly || entry.key in inView) && appCards[entry.key].orEmpty().any { card->
                    card.isLibraryCard==library && card.art==null
                }
            }.map { it to library }
        }.sortedBy { (entry,library)->
            if(entry.key in if(library)visibleMarks else visibleTiles)0 else if(library)2 else 1
        }
        background.post {
            fun current()=g==generation && epoch==iconEpoch
            // Visible artwork first, then other Home tiles, then offscreen Library marks.
            AppRefreshWork.each(jobs,::current,{ (entry,library)->
                if(library)entry.libraryBitmap ?: repo.loadLibraryMark(entry)
                else entry.bitmap ?: repo.loadTile(entry,320,180,0f)
            },{ (entry,library),image->ui.post { if(current() && visible) {
                if(library)entry.libraryBitmap=image else { entry.bitmap=image;deskStage?.onIcon(entry) }
                if(image==null)failedIcons.add("${entry.key}:$library")
                appCards[entry.key]?.filter { it.isLibraryCard==library && it.art!==image }?.forEach { it.logoBounds=entry.logoBounds;it.art=image }
            } } },{ (entry,library),error->
                ui.post { if(current())failedIcons.add("${entry.key}:$library") }
                android.util.Log.w("PrettTvApps","Icon failed: ${error.javaClass.simpleName}")
            })
            ui.post { if(current()) { iconsLoading=false;scheduleArtworkScan() } }
        }
    }
    private fun recentServices()=prefs.recentOrder().entries.sortedByDescending { it.value }
        .mapNotNull { entry -> apps.firstOrNull { it.key==entry.key }?.packageName }.distinct()
    private fun balancedDiscovery():List<Program> {
        val services=contentRepo.recommendationServices
        val candidates=BalancedArtworkPolicy.rankedDiscovery(content,services,recentServices(),personal.recommendationFeedback())
            .groupBy { RecommendationPolicy.tier(it,services,setOf("tv.pluto.android")) }.values.flatMap { tier ->
                val (landscape,fallback)=tier.partition { content.presentationArtwork[it.id]?.backdrop?.isNotBlank()==true }
                landscape+fallback
            }
        // Recommendation de-duplication already uses normalized titles. Do not let changing
        // provider/catalog IDs or enrichment metadata replay the same title as a fresh pick.
        val byTitle=linkedMapOf<String,Program>()
        candidates.forEach { byTitle.putIfAbsent(it.titleKey,it) }
        val explicit=if(settings.contains("preferredServices"))settings.getStringSet("preferredServices",emptySet()).orEmpty().sorted() else null
        val source="${settingsGeneration}:${viewingHistoryMode.name}:$discovery:$explicit"
        val selected=discoverRotation.update(candidates.map { it.titleKey },source,content.discoverySettled)
        return selected.keys.mapNotNull(byTitle::get)
    }
    private fun differentPicks() {
        if(settingsSuspended)return
        balancedDiscovery()
        val change=discoverRotation.next()
        if(change==null) {
            Toast.makeText(this,"No more unseen picks in the available catalog. Choose Shows above or use Undo.",Toast.LENGTH_LONG).show()
            return
        }
        personal.recordUndo("Different picks",settingsGeneration) {
            balancedDiscovery()
            discoverUndoUnavailable=discoverRotation.undo(change.undoToken)==null
        }
        updateBalancedDiscovery(balancedDiscovery());updateUndoAction();loadVisibleArt()
    }
    private fun startContent() {
        if(HomeModes.paused(this) || fixtureRefreshSuspended || settingsSuspended)return
        val recent=recentServices()
        val services=if(settings.contains("preferredServices"))settings.getStringSet("preferredServices",emptySet()).orEmpty().toSet() else null
        contentRepo.start(apps.map { it.packageName }.toSet(),emptySet(),discovery,recent,services,balancedArtwork=wide || desk)
    }
    private fun rememberLaunch(e: AppEntry) {
        appReturnViewport=viewport()
        if (!HomeModes.paused(this)) SettingsBackupGuard.tryWrite(settingsGeneration) {
            prefs.touchRecent(e.key)
            prefs.lastFocus=e.key
        }
    }
    private fun launch(e:AppEntry) {
        if (safeStart(repo.launchIntent(e), e.label)) rememberLaunch(e)
    }
    private fun showRecentApps() {
        switchAfterResume=false
        if (HomeModes.paused(this) || settingsSuspended || !visible) return
        val byKey = apps.associateBy { it.key }
        val recent = RecentApps.keys(prefs.recentOrder(), byKey.keys, prefs.hidden).mapNotNull(byKey::get)
        if (recent.isEmpty()) {
            Toast.makeText(this, "Open an app from Home to see it here", Toast.LENGTH_SHORT).show()
            return
        }
        quickSwitcher.show(recent, ::launch)
    }
    private fun safeStart(i:Intent,label:String):Boolean = try { startActivity(i); true } catch(_:Exception) { Toast.makeText(this,"Could not open $label",Toast.LENGTH_SHORT).show(); false }
    private fun openInputs() {
        if(appActionPanel?.isShowing==true)return
        val origin=currentFocus
        appActionPanel=InputsPanel.show(this,onInputs={
            inputs?.let { safeStart(it.intent,"Inputs") } ?: repo.settingsIntent()?.let { safeStart(it,"TV settings") }
        },onAudio={
            safeStart(Intent(this,BluetoothControlActivity::class.java),"Audio devices")
        },onDismiss={
            appActionPanel=null
            if(visible && !isFinishing && !isDestroyed) {
                origin?.requestFocusFromTouch()
                ui.post { if(visible && providerRefreshPending && !isFinishing && !isDestroyed)refreshProviderRows() }
            }
        })
    }
    private fun actionProgram(p:Program)=content.newEpisodes.firstOrNull { it.asProgram().id==p.id }?.program ?: p
    private fun resumeFor(selected:Program) =
        SmartResume(this,selected,content,personal.watchlist(),apps,::launch,::rememberLaunch)
    private fun openProgram(selected:Program) {
        if (!HomeModes.paused(this) && !settingsSuspended) resumeFor(selected).open()
    }
    private fun dialog(title:String,items:List<Pair<String,()->Unit>>) = settingsPanel.show(title,items)
    private fun styleSettingsDialog(dialog: AlertDialog) = settingsPanel.track(dialog)
    private fun AlertDialog.Builder.showReadable():AlertDialog=show().also(::styleSettingsDialog)
    private fun chooseInterfaceSize() {
        dialog("Interface size",HomeInterfaceSize.entries.map { choice -> choice.label to { applyInterfaceSize(choice) } })
    }
    private fun applyInterfaceSize(choice:HomeInterfaceSize) {
        if(choice==interfaceSize)return
        if(!editSettings { it.putString("interfaceSize",choice.name) })return
        render()
    }
    private fun appMenu(e:AppEntry,origin:String) {
        if(settingsSuspended)return
        val epoch=SettingsBackupGuard.generation
        if(appActionPanel?.isShowing==true)return
        val anchor=focusables[origin] ?: return
        val place=viewport(origin)
        val before=orderedApps().filter { it.key !in prefs.hidden }.map { it.key }
        val favs=prefs.favourites.toMutableList(); val index=favs.indexOf(e.key)
        val beforeFavourites=prefs.favourites.toList(); val beforeHidden=prefs.hidden.toSet()
        val items=ArrayList<Pair<String,()->Unit>>()
        items+="Open" to { launch(e) }
        fun changed() {
            personal.recordUndo("Arrange ${e.label}") { prefs.favourites=beforeFavourites; prefs.hidden=beforeHidden; render(restore=place) }
            val target=if(origin.startsWith("favorite-")) {
                val after=orderedApps().filter { it.key !in prefs.hidden }.map { it.key }
                HomeModel.focusAfterChange(e.key,before,after)?.let { "favorite-$it" } ?: "empty-app-row"
            } else origin
            // Row visibility and arrangement do not change recommendation sources.
            render(restore=place.copy(focus=target))
        }
        if(index>=0) {
            items+="Remove from favorites" to { favs.remove(e.key); prefs.favourites=favs; changed() }
            if(index>0)items+="Move left" to { prefs.favourites=HomeModel.move(favs,e.key,-1); changed() }
            if(index<favs.size-1)items+="Move right" to { prefs.favourites=HomeModel.move(favs,e.key,1); changed() }
        } else items+="Add to favorites" to { favs.add(e.key); prefs.favourites=favs; changed() }
        if(e.key in prefs.hidden)items+="Show in Your apps row" to { prefs.hidden=prefs.hidden-e.key; changed() }
        else items+="Hide from Your apps row" to { prefs.hidden=prefs.hidden+e.key; changed() }
        items+="App first aid" to {
            focusables[origin]?.requestFocusFromTouch();appReturnViewport=place
            if(!safeStart(Intent(this,AppFirstAidActivity::class.java).putExtra(AppForceStopActivity.EXTRA_PACKAGE,e.packageName),"App first aid"))appReturnViewport=null
        }
        if(AppForceStopSession.canOffer(this,e.packageName))items+="Force stop" to {
            // Touch menu selection clears D-pad focus. Keep the originating tile selected
            // before the separate activity opens so Cancel returns to the same place.
            focusables[origin]?.requestFocusFromTouch()
            appReturnViewport=place
            val target=AppForceStopActivity.putAnchor(Intent(this,AppForceStopActivity::class.java)
                .putExtra(AppForceStopActivity.EXTRA_PACKAGE,e.packageName),anchor)
            if(!safeStart(target,"Force stop"))appReturnViewport=null
        }
        items+="App info" to { safeStart(repo.appInfoIntent(e.packageName),e.label) }
        appActionPanel=AppActionPanel.show(this,anchor,e.label,items.map { (label,action)->label to { SettingsBackupGuard.tryWrite(epoch,action);Unit } }) {
            appActionPanel=null
            if(visible && !isFinishing && !isDestroyed) {
                focusables[origin]?.requestFocusFromTouch()
                restoreRows(place.rows)
                root.scrollTo(0,place.y)
                ui.post { if(visible && providerRefreshPending && !isFinishing && !isDestroyed)refreshProviderRows() }
            }
        }
    }
    private val privacyPanel by lazy {
        HomePrivacyPanel(this, personal, ::dialog, ::styleSettingsDialog, ::refreshPersonalHome, ::switchGuest)
    }
    private fun refreshPersonalHome() {
        if (HomeModes.paused(this) || settingsSuspended) return
        content=withTitlePreferences(content)
        refreshHomeRows()
        contentRepo.refresh()
    }
    private fun switchGuest(enable: Boolean) {
        if (settingsSuspended || guest == enable || !HomeModes.setGuest(this, enable)) return
        PlaybackTracker.onHomeModeChanged()
        // Invalidate every pending provider callback before another frame can display.
        liveSearch.clear()
        quickSwitcher.dismiss()
        personal.clearUndoHistory()
        content=HomeContent()
        suspendSettingsSources()
        window.decorView.visibility=View.INVISIBLE
        recreate()
    }

    private fun menu() {
        if(settingsSuspended) {
            if(SettingsBackupGuard.recoveryRequired)openSettingsBackup()
            else Toast.makeText(this,"Finishing local settings safely. Please wait.",Toast.LENGTH_SHORT).show()
            return
        }
        val items=ArrayList<Pair<String,()->Unit>>()
        if (guest) {
            dialog("Guest mode", listOf(
                "End Guest mode" to { privacyPanel.guest() },
                "Search apps" to { search() },
                "Inputs" to { openInputs() },
                "Audio devices" to { safeStart(Intent(this,BluetoothControlActivity::class.java),"Audio devices"); Unit },
                "Safe Home" to { recovery.enter() }
            ))
            return
        }
        personal.undoLabel()?.let { label->items+="Undo · $label" to { undoRecentChange() } }
        items+="Recent apps" to { showRecentApps() }
        items+="Start Guest mode" to { privacyPanel.guest() }
        items+="Personal Home: ${if(personal.personalHomeEnabled())"On" else "Off"}" to { privacyPanel.personalHome() }
        items+="Spoiler protection: ${if(spoilers)"On" else "Off"}" to {
            if(editSettings { it.putBoolean("protectEpisodes", !spoilers) }) {
                render()
                Toast.makeText(this, if (spoilers) "Unstarted episode previews hidden" else "Episode details visible", Toast.LENGTH_SHORT).show()
            }
        }
        items+="OLED screensaver" to { OledClockSettings.show(this) }
        items+="Smart cleanup" to { safeStart(Intent(this, SmartCleanupActivity::class.java), "Smart cleanup") }
        items+="Safe Home" to { recovery.enter() }
        items+="Customize rows" to { customizeRows() }
        items+="Followed shows" to { followedShows() }
        items+="Favorite teams" to { chooseFavoriteTeams() }
        items+="Kickoff reminders: ${if(personal.kickoffRemindersEnabled())"On" else "Off"}" to {
            personal.setKickoffRemindersEnabled(!personal.kickoffRemindersEnabled()); contentRepo.refresh()
        }
        items+="Recommendation feedback" to { feedbackSettings() }
        items+="Updates" to { safeStart(Intent(this,UpdateActivity::class.java),"Updates") }
        items+="Local settings backup" to { openSettingsBackup() }
        items+="App first aid" to { dialog("Choose an app",orderedApps().map { e -> e.label to {
            safeStart(Intent(this,AppFirstAidActivity::class.java).putExtra(AppForceStopActivity.EXTRA_PACKAGE,e.packageName),"App first aid");Unit
        } }) }
        items+="Audio devices" to { safeStart(Intent(this,BluetoothControlActivity::class.java),"Audio devices") }
        items+="Weather" to { weatherSettings() }
        items+="Choose apps one by one" to { reviewApps() }
        items+="Live sports apps" to { chooseSportsApps() }
        items+="Recommendation services" to { chooseRecommendationServices() }
        val homeLabel = if (!desk) layout.label else if (split) "After Hours · Split" else if (panorama) "After Hours · Panorama" else "After Hours · Original"
        items+="Layout: $homeLabel" to {
            fun selectHome(choice:HomeLayout, panoramic:Boolean?=null, useSplit:Boolean=false) {
                if(editSettings {
                    HomeLayoutSelection.select(it,choice).remove("focus")
                    if(panoramic!=null)it.putBoolean(HomeLayoutSelection.PANORAMA,panoramic)
                        .putBoolean(HomeLayoutSelection.SPLIT,useSplit)
                }) {
                    layout=choice;render(reset=true);if(visible)startContent()
                }
            }
            dialog("Choose your home",buildList {
                add("After Hours · Split" to { selectHome(HomeLayout.DESK,true,true) })
                add("After Hours · Panorama" to { selectHome(HomeLayout.DESK,true) })
                add("After Hours · Original" to { selectHome(HomeLayout.DESK,false) })
                for(choice in HomeLayout.entries)if(choice!=HomeLayout.DESK)add(choice.label to { selectHome(choice) })
            })
        }
        if(desk)items+="Director’s Desk" to { deskStage?.edit() }
        items+="Interface size: ${interfaceSize.label}" to { chooseInterfaceSize() }
        items+="Focus motion: ${if(settings.getBoolean("quietMotion",false))"Quiet" else "Classic"}" to {
            dialog("Focus motion",listOf("Quiet · smaller lift, still artwork" to {
                editSettings { it.putBoolean("quietMotion",true) };render()
            },"Classic · lift and artwork slide" to {
                editSettings { it.putBoolean("quietMotion",false) };render()
            }))
        }
        items+="Show discovery: ${if(discovery)"On" else "Off"}" to {
            editSettings { it.putBoolean("discovery",!discovery) }; content=HomeContent(); render(); startContent()
        }
        repo.settingsIntent()?.let { i -> items+="TV settings" to { safeStart(i,"TV settings") } }
        items+="Inputs" to { openInputs() }
        items+="Choose default Home app" to { safeStart(Intent(android.provider.Settings.ACTION_HOME_SETTINGS),"Home settings") }
        items+="Home compatibility settings" to { safeStart(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),"Accessibility settings") }
        items+="Other home screens" to { otherHomes() }
        if(prefs.hidden.isNotEmpty())items+="Restore apps to Your apps row" to { prefs.hidden=emptySet(); render(); startContent() }
        items+="Hidden titles" to { hiddenTitles() }
        items+="Playback tracking" to { playbackSettings() }
        items+="Viewing history: ${viewingHistoryMode.label}" to { chooseViewingHistory() }
        items+="Game handoff settings" to { safeStart(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),"Accessibility settings") }
        items+="Refresh apps and shows" to { reload() }
        items+="Home diagnostics" to {
            AlertDialog.Builder(this).setTitle("Home diagnostics").setMessage(health.report())
                .setPositiveButton("Close",null).showReadable()
        }
        items+="About and credits" to { credits() }
        if(StockRecoveryStore.paused(this))items+="Resume prettTV helpers" to {
            StockRecoveryStore.resume(this)
            PlaybackTracker.resumeAfterStock()
            runCatching { android.service.notification.NotificationListenerService.requestRebind(ComponentName(this,PlaybackTracker::class.java)) }
            Toast.makeText(this,"prettTV helpers resumed",Toast.LENGTH_SHORT).show()
        }
        items+="Return to stock Google TV" to { safeStart(Intent(this,StockRecoveryActivity::class.java),"Stock recovery") }
        settingsPanel.groups(items, ::menu)
    }
    private fun weatherSettings() {
        val preferences=weatherRepo.prefs
        val location=preferences.location
        dialog("Weather",listOf(
            "Location: ${location?.let { "${it.city}, ${it.region}" } ?: "Choose a US ZIP code"}" to { chooseWeatherZip() },
            "Show on Home: ${if(preferences.enabled)"On" else "Off"}" to {
                if(!preferences.enabled && location==null)chooseWeatherZip()
                else { weatherRepo.setEnabled(!preferences.enabled);weatherSettings() }
            },
            "Temperature: °${preferences.units}" to {
                weatherRepo.setUnits(if(preferences.units=="F")"C" else "F");weatherSettings()
            },
            "Refresh weather" to {
                if(location==null)chooseWeatherZip()
                else if(!preferences.enabled)Toast.makeText(this,"Turn on Show on Home to refresh weather",Toast.LENGTH_SHORT).show()
                else { weatherRepo.refresh(force=true);Toast.makeText(this,"Weather refresh requested",Toast.LENGTH_SHORT).show() }
            },
            "Weather details and sources" to { weatherDetails() }
        ))
    }
    private fun chooseWeatherZip() {
        val entry=EditText(this).apply {
            inputType=android.text.InputType.TYPE_CLASS_NUMBER
            filters=arrayOf(android.text.InputFilter.LengthFilter(5))
            hint="5-digit US ZIP code";setSingleLine(true);setText(weatherRepo.prefs.location?.zip.orEmpty());selectAll()
            setTextSize(TypedValue.COMPLEX_UNIT_SP,AppReadability.dimensions(this@MainActivity).sp(22f))
        }
        val form=column().apply {
            setPadding(px(30),px(16),px(30),px(16))
            addView(text("Choose the area for weather on Home.",22,muted),LinearLayout.LayoutParams(-1,px(44)))
            addView(entry,LinearLayout.LayoutParams(-1,px(64)))
        }
        val prompt=AlertDialog.Builder(this).setTitle("Weather location").setView(form)
            .setPositiveButton("Save",null).setNegativeButton("Cancel",null).create()
        prompt.setOnShowListener { prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val zip=entry.text.toString().trim()
            if(!zip.matches(Regex("[0-9]{5}"))) { entry.error="Enter a 5-digit US ZIP code";return@setOnClickListener }
            prompt.dismiss();lookupWeatherZip(zip)
        } }
        prompt.show();styleSettingsDialog(prompt);entry.requestFocus()
    }
    private fun lookupWeatherZip(zip:String) {
        fun cancel() { weatherRepo.stop();if(visible)weatherRepo.start();weatherLoadingDialog=null }
        weatherLoadingDialog=AlertDialog.Builder(this).setTitle("Finding your weather location")
            .setMessage("Checking this ZIP code…")
            .setNegativeButton("Cancel") { _,_->cancel() }
            .setOnCancelListener { cancel() }.create().also { it.setCanceledOnTouchOutside(false);it.show();styleSettingsDialog(it) }
        weatherRepo.configureZip(zip) { result ->
            weatherLoadingDialog?.dismiss();weatherLoadingDialog=null
            if(!visible || isFinishing || isDestroyed)return@configureZip
            if(result.isSuccess) {
                weatherRepo.setEnabled(true)
                Toast.makeText(this,"Weather location saved",Toast.LENGTH_SHORT).show()
                weatherSettings()
            } else AlertDialog.Builder(this).setTitle("Couldn't set weather location")
                .setMessage("Check the ZIP code and internet connection, then try again. Your previous location has been kept.")
                .setPositiveButton("Try again") { _,_->chooseWeatherZip() }.setNegativeButton("Close",null).showReadable()
        }
    }
    private fun weatherDetails() {
        val state=weatherRepo.state
        val reading=state.reading
        val observed=reading?.let { android.text.format.DateFormat.getDateFormat(this).format(Date(it.observedAt))+" "+android.text.format.DateFormat.getTimeFormat(this).format(Date(it.observedAt)) }
        val detail=buildString {
            append(state.location?.let { "${it.city}, ${it.region}\n\n" } ?: "Choose a US ZIP code to enable weather.\n\n")
            if(reading!=null) {
                append(WeatherPolicy.formatTemperature(reading.temperatureCelsius,weatherRepo.prefs.units))
                if(reading.description.isNotBlank())append(" · ${reading.description}")
                append("\nNearby station: ${reading.stationName}\nObserved: $observed")
                if(state.stale)append("\nCached reading; waiting for a fresh observation.")
            } else append(if(state.loading)"Updating weather…" else "A recent observation is not available right now.")
            append("\n\nWeather: National Weather Service. ZIP lookup: Zippopotam.us, with postal data from GeoNames. Weather checks run while Home is visible. No GPS or account access is used.")
        }
        AlertDialog.Builder(this).setTitle("Weather details").setMessage(detail)
            .setPositiveButton("Close",null)
            .setNeutralButton("Sources") { _,_->dialog("Weather sources",listOf(
                "National Weather Service" to { safeStart(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.weather.gov/documentation/services-web-api")),"Weather source") },
                "Zippopotam.us ZIP lookup" to { safeStart(Intent(Intent.ACTION_VIEW,Uri.parse("https://api.zippopotam.us/")),"ZIP lookup source") },
                "GeoNames postal data" to { safeStart(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.geonames.org/export/zip/readme.txt")),"Postal data source") },
                "Credits and licences" to { readLicense("Credits and notices","third-party-notices.txt") }
            )) }.showReadable()
    }
    private fun customizeRows() {
        val config=personal.rowPreferences()
        val choices=config.copy(hidden=emptySet()).ordered(rowLabels.keys).map { key->
            "${rowLabels[key]} · ${if(key in config.hidden)"Hidden" else config.size(key).label}" to { customizeRow(key) }
        }.toMutableList()
        choices+="Restore default rows" to { personal.setRowPreferences(RowPreferences()); refreshHomeRows() }
        dialog("Customize rows",choices)
    }
    private fun customizeRow(key:String) {
        val config=personal.rowPreferences(); val order=config.copy(hidden=emptySet()).ordered(rowLabels.keys).toMutableList(); val index=order.indexOf(key)
        fun save(value:RowPreferences) { personal.setRowPreferences(value); refreshHomeRows(); customizeRows() }
        val choices=arrayListOf<Pair<String,()->Unit>>(
            (if(key in config.hidden)"Show row" else "Hide row") to { save(config.copy(hidden=if(key in config.hidden)config.hidden-key else config.hidden+key)) },
            "Card size · ${config.size(key).label}" to {
                dialog("Card size",RowCardSize.entries.map { size->size.label to { save(config.copy(sizes=config.sizes+(key to size))) } })
            }
        )
        if(index>0)choices+="Move up" to { java.util.Collections.swap(order,index,index-1); save(config.copy(order=order)) }
        if(index<order.lastIndex)choices+="Move down" to { java.util.Collections.swap(order,index,index+1); save(config.copy(order=order)) }
        if(key in setOf("discover","explore","trending","new"))choices+="Title limit · ${config.limit(key)}" to {
            dialog("Titles in ${rowLabels[key]}",listOf(20,40,60).map { limit->"$limit titles" to { save(config.copy(limits=config.limits+(key to limit))) } })
        }
        dialog(rowLabels[key].orEmpty(),choices)
    }
    private fun followedShows() {
        val shows=personal.followedShows()
        if(shows.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Follow new episodes").setMessage("Hold OK on a show and choose Follow new episodes. prettTV checks verified release metadata while Home is open. An episode release does not guarantee availability in your streaming app.").setPositiveButton("Close",null).showReadable(); return
        }
        val choices=shows.map { followed->followed.program.title to {
            dialog(followed.program.title,listOf("Show details" to { programDetails(followed.program) },"Unfollow" to { personal.unfollow(followed.key); contentRepo.refresh() }))
        } }.toMutableList()
        choices+="Episode check status" to { AlertDialog.Builder(this).setTitle("New episodes").setMessage(content.episodeStatus.ifBlank { "Release metadata has not been checked yet." }).setPositiveButton("Close",null).showReadable() }
        dialog("Followed shows",choices)
    }
    private fun chooseFavoriteTeams() {
        teamLoadingDialog?.dismiss()
        val loading=AlertDialog.Builder(this).setTitle("Favorite teams").setMessage("Loading available teams…").setNegativeButton("Cancel",null).showReadable()
        teamLoadingDialog=loading
        loading.setOnDismissListener { if(teamLoadingDialog===loading)teamLoadingDialog=null }
        contentRepo.requestTeams { teams->
            if(!visible || isFinishing || isDestroyed || !loading.isShowing)return@requestTeams
            loading.dismiss()
            if(teams.isEmpty()) {
                AlertDialog.Builder(this).setTitle("Teams unavailable").setMessage("Check your connection and try again. Existing favorites are kept.").setPositiveButton("Close",null).showReadable(); return@requestTeams
            }
            val groups=teams.groupBy { it.league }.toSortedMap()
            dialog("Choose a league",groups.map { (league,entries)->league to { chooseLeagueTeams(league,entries) } })
        }
    }
    private fun chooseLeagueTeams(league:String,teams:List<SportsTeam>) {
        val ordered=teams.sortedBy { it.name }; val selected=personal.favoriteTeams().toMutableSet()
        AlertDialog.Builder(this).setTitle("$league · Favorite teams")
            .setMultiChoiceItems(ordered.map { it.name }.toTypedArray(),ordered.map { it.id in selected }.toBooleanArray()) { _,index,on->
                if(on)selected.add(ordered[index].id) else selected.remove(ordered[index].id)
            }.setPositiveButton("Save") { _,_->personal.setFavoriteTeams(selected); contentRepo.refresh() }
            .setNegativeButton("Cancel",null).showReadable()
    }
    private fun feedbackSettings() {
        AlertDialog.Builder(this).setTitle("Recommendation feedback")
            .setMessage("Not interested hides that title from recommendations and gently lowers similar genres within your service priorities. Your Watchlist and viewing history stay intact. Use Undo in the top bar for the latest change, or reset all recommendation feedback here.")
            .setPositiveButton("Reset feedback") { _,_->personal.resetRecommendationFeedback();contentRepo.refresh() }
            .setNegativeButton("Close",null).showReadable()
    }
    private fun reviewApps(index:Int=0) {
        val choices=apps.sortedBy { it.label.lowercase(java.util.Locale.ROOT) }
        if(index>=choices.size) { Toast.makeText(this,"App choices saved",Toast.LENGTH_SHORT).show(); return }
        val e=choices[index]
        fun choose(include:Boolean) {
            if(!SettingsBackupGuard.tryWrite(settingsGeneration) { prefs.hidden=if(include)prefs.hidden-e.key else prefs.hidden+e.key })return
            render(); startContent(); reviewApps(index+1)
        }
        AlertDialog.Builder(this).setTitle("${index+1} of ${choices.size} · ${e.label}")
            .setMessage("Show this app in Your apps? Currently ${if(e.key in prefs.hidden)"hidden from the row" else "included"}. It stays available in Library, search and viewing history.")
            .setPositiveButton("Include") { _,_ -> choose(true) }
            .setNegativeButton("Hide") { _,_ -> choose(false) }
            .setNeutralButton("Done for now",null).showReadable()
    }
    private fun chooseRecommendationServices() {
        val choices=apps.filter { it.packageName in contentRepo.availableServices || it.packageName in RecommendationPolicy.knownServices }
            .distinctBy { it.packageName }.sortedBy { it.label.lowercase(java.util.Locale.ROOT) }
        val selected=(if(settings.contains("preferredServices"))settings.getStringSet("preferredServices",emptySet()).orEmpty() else contentRepo.recommendationServices).toMutableSet()
        AlertDialog.Builder(this).setTitle("Preferred recommendation services")
            .setMultiChoiceItems(choices.map { it.label }.toTypedArray(),choices.map { it.packageName in selected }.toBooleanArray()) { _,i,on ->
                if(on)selected.add(choices[i].packageName) else selected.remove(choices[i].packageName)
            }.setPositiveButton("Save") { _,_ -> editSettings { it.putStringSet("preferredServices",selected) }; startContent() }
            .setNeutralButton("Use viewing activity") { _,_ -> editSettings { it.remove("preferredServices") }; startContent() }
            .setNegativeButton("Cancel",null).showReadable()
    }
    private fun chooseSportsApps() {
        val choices=apps.sortedBy { it.label.lowercase(java.util.Locale.ROOT) }
        val selected=sportsPackages.toMutableSet()
        AlertDialog.Builder(this).setTitle("Live sports apps")
            .setMultiChoiceItems(choices.map { it.label }.toTypedArray(),choices.map { it.packageName in selected }.toBooleanArray()) { _,i,on ->
                if(on)selected.add(choices[i].packageName) else selected.remove(choices[i].packageName)
            }.setPositiveButton("Save") { _,_ -> editSettings { it.putStringSet("sportsPackages",selected) }; render() }
            .setNegativeButton("Cancel",null).showReadable()
    }
    private fun otherHomes() {
        val q=Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val targets=packageManager.queryIntentActivities(q,0).filter { it.activityInfo.packageName!=packageName }
        dialog("Other home screens",targets.map { ri -> ri.loadLabel(packageManager).toString() to {
            safeStart(Intent(q).setClassName(ri.activityInfo.packageName,ri.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),"Home")
        } })
    }
    private fun refreshSearch() = liveSearch.refresh()
    private fun search() = liveSearch.show()
    private fun programMenu(selected:Program,anchor:View) {
        if(settingsSuspended || appActionPanel?.isShowing==true)return
        val origin=anchor.tag as? String ?: return
        val place=viewport(origin)
        val epoch=SettingsBackupGuard.generation
        val p=actionProgram(selected)
        val presentation=TitleActionPresentation.from(SpoilerPolicy.display(p,spoilers),personal.isSaved(p))
        val items=listOf<Pair<String,()->Unit>>(
            presentation.openLabel to { openProgram(selected) },
            presentation.watchlistLabel to { toggleSavedTitle(p) },
            "Hide title" to { hideTitle(p,hero=true,watching=true) },
            "More options" to { programInfo(selected) },
        )
        appActionPanel=AppActionPanel.show(this,anchor,p.title,
            items.map { (label,action)->label to { if(!settingsSuspended)SettingsBackupGuard.tryWrite(epoch,action);Unit } },
            AppActionPanel.Options(subtitle=presentation.subtitle,width=480,preferAbove=true,dividerBefore=setOf("Hide title"))) {
            appActionPanel=null
            if(visible && !isFinishing && !isDestroyed) {
                focusables[origin]?.requestFocusFromTouch()
                restoreRows(place.rows);root.scrollTo(0,place.y)
                ui.post { if(visible && providerRefreshPending && !isFinishing && !isDestroyed)refreshProviderRows() }
            }
        }
    }
    private fun toggleSavedTitle(p:Program) {
        val changed=if(personal.isSaved(p))personal.removeSaved(p) else personal.save(p)
        refreshHomeRows()
        Toast.makeText(this,if(changed)"Watchlist updated · Undo is in the top bar" else personal.lastError ?: "Already saved",Toast.LENGTH_SHORT).show()
    }
    private fun programInfo(selected:Program) {
        if(settingsSuspended)return
        val p=actionProgram(selected)
        val items=arrayListOf<Pair<String,()->Unit>>(
            "Play / open" to { openProgram(selected) },
            "Choose streaming service" to { titleDestinations(selected) },
            "Whose title is this?" to { privacyPanel.mark(p) },
            (if(personal.isSaved(p))"Remove from Watchlist" else "Add to Watchlist") to { toggleSavedTitle(p) },
            "I watched this most recently" to { confirmRecent(p) },
            "Hide from large hero" to { hideTitle(p,hero=true,watching=false) },
            "Hide from Continue watching" to { hideTitle(p,hero=false,watching=true) },
            "Hide from both" to { hideTitle(p,hero=true,watching=true) },
            "About this title / source" to { programDetails(selected) }
        )
        if(p.mediaType=="series")items.add(2,(if(personal.isFollowed(p))"Unfollow new episodes" else "Follow new episodes") to {
            val changed=if(personal.isFollowed(p))personal.unfollow(p) else personal.follow(p)
            contentRepo.refresh(); Toast.makeText(this,if(changed)"Following updated. Alerts require a verified show match." else personal.lastError ?: "Already followed",Toast.LENGTH_LONG).show()
        })
        if((content.suggestions+content.discover+content.trending+content.newReleases).any { ContentIdentity.key(it)==ContentIdentity.key(p) }) {
            items.add(1,"Why this recommendation?" to { recommendationDetails(p) })
            items.add(2,"Not interested" to { dismissRecommendation(p) })
        }
        content.newEpisodes.firstOrNull { it.asProgram().id==selected.id }?.let { episode->items+="Dismiss episode alert" to { contentRepo.dismissEpisode(episode.id) } }
        dialog(p.title,items)
    }
    private fun confirmRecent(p:Program) {
        if(settingsSuspended)return
        val epoch=settingsGeneration
        val mode=HomeModes.generation(this)
        val at=System.currentTimeMillis()
        // Package refresh clears the icon queue. Use a distinct handler so a manual correction survives it.
        Handler(loader.looper).post {
            val saved=runCatching { playback.confirm(p,eventAt=at,settingsGeneration=epoch,modeGeneration=mode) }.getOrDefault(false)
            ui.post {
                if(visible && !isFinishing && !isDestroyed && !settingsSuspended && epoch==settingsGeneration && mode==HomeModes.generation(this)) {
                    if(saved) { deskSelection=null;deskStage?.resetSelection();startContent() }
                    Toast.makeText(this,if(saved)"Recent viewing corrected on this TV" else "Could not save recent viewing",Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
    private fun dismissRecommendation(p:Program) {
        personal.dismissRecommendation(p); contentRepo.refresh()
        content=content.copy(suggestions=content.suggestions.filterNot { ContentIdentity.key(it)==ContentIdentity.key(p) },discover=content.discover.filterNot { ContentIdentity.key(it)==ContentIdentity.key(p) },trending=content.trending.filterNot { ContentIdentity.key(it)==ContentIdentity.key(p) },newReleases=content.newReleases.filterNot { ContentIdentity.key(it)==ContentIdentity.key(p) })
        refreshHomeRows(); Toast.makeText(this,"Recommendation dismissed · Undo is in the top bar",Toast.LENGTH_SHORT).show()
    }
    private fun recommendationDetails(p:Program) {
        val explicit=if(settings.contains("preferredServices"))settings.getStringSet("preferredServices",emptySet()).orEmpty().toSet() else null
        val explanation=RecommendationExplanation.describe(p,explicit,contentRepo.recommendationServices)
        AlertDialog.Builder(this).setTitle("Why this recommendation?").setMessage(explanation)
            .setPositiveButton("Not interested") { _,_->dismissRecommendation(p) }
            .setNeutralButton("Choose services") { _,_->chooseRecommendationServices() }
            .setNegativeButton("Back") { _,_->programInfo(p) }.showReadable()
    }
    private fun withTitlePreferences(value:HomeContent)=personal.filterHome(value).copy(
        hiddenHeroTitles=settings.getStringSet("hiddenHeroTitles",emptySet()).orEmpty().toSet(),
        hiddenWatchingTitles=settings.getStringSet("hiddenWatchingTitles",emptySet()).orEmpty().toSet())
    private fun chooseViewingHistory() {
        AlertDialog.Builder(this).setTitle("Viewing history · ${viewingHistoryMode.label}")
            .setMessage("Combined includes progress shared by your apps, which can reflect other TVs or people.\n\nThis TV only uses supported playback observed here and your explicit ‘I watched this most recently’ corrections for the hero and Continue watching. Enable Playback tracking for automatic local records. Apps that omit title metadata may need manual corrections.\n\nChanging this view does not delete either history or change your streaming accounts.")
            .setPositiveButton("This TV only") { _,_->applyViewingHistoryMode(ViewingHistoryMode.THIS_TV_ONLY) }
            .setNeutralButton("Combined") { _,_->applyViewingHistoryMode(ViewingHistoryMode.COMBINED) }
            .setNegativeButton("Cancel",null).showReadable()
    }
    private fun applyViewingHistoryMode(choice:ViewingHistoryMode) {
        if(settingsSuspended || choice==viewingHistoryMode)return
        if(!editSettings { it.putString(ViewingHistoryMode.KEY,choice.name) })return
        // Never keep a shared-account hero visible while the local-only refresh is pending.
        contentRepo.close();contentRepo=newContentRepository()
        content=withTitlePreferences(HomeContent(viewingHistoryMode=choice))
        discoverRotation=DiscoverRotation(candidateLimit=180)
        render();if(visible)startContent()
    }
    private fun playbackSettings() {
        AlertDialog.Builder(this).setTitle("Playback tracking")
            .setMessage("Use active media sessions to recognize supported titles you play. Android requires Notification access for this. prettTV does not read or store notification text. Viewing records stay on this TV. Apps that omit title metadata cannot be identified reliably.\n\nYou can always hold OK on a title and choose ‘I watched this most recently’ to correct stale shared history.")
            .setPositiveButton("Open access settings") { _,_ -> safeStart(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),"Notification access") }
            .setNegativeButton("Close",null).showReadable()
    }
    private fun hideTitle(p:Program,hero:Boolean,watching:Boolean) {
        SettingsBackupGuard.tryWrite(settingsGeneration) {
        val oldHero=content.hiddenHeroTitles.toSet(); val oldWatching=content.hiddenWatchingTitles.toSet()
        val oldLabel=settings.getString("hiddenTitleLabel:${p.titleKey}",null)
        personal.recordUndo("Hide ${p.title}") {
            editSettings { it.putStringSet("hiddenHeroTitles",oldHero).putStringSet("hiddenWatchingTitles",oldWatching).putString("hiddenTitleLabel:${p.titleKey}",oldLabel) }
        }
        val edit=settings.edit().putString("hiddenTitleLabel:${p.titleKey}",p.title)
        if(hero)edit.putStringSet("hiddenHeroTitles",content.hiddenHeroTitles+p.titleKey)
        if(watching)edit.putStringSet("hiddenWatchingTitles",content.hiddenWatchingTitles+p.titleKey)
        edit.apply(); content=withTitlePreferences(content); refreshHomeRows()
        Toast.makeText(this,"Hidden in prettTV · Undo is in the top bar. Streaming accounts are unchanged.",Toast.LENGTH_LONG).show()
        }
    }
    private fun hiddenTitles() {
        val keys=(content.hiddenHeroTitles+content.hiddenWatchingTitles).sorted()
        if(keys.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Hidden titles").setMessage("Hold OK on a title to hide it from the large hero, Continue watching, or both. This only changes prettTV on this TV; shared streaming accounts stay unchanged.").setPositiveButton("Close",null).showReadable()
            return
        }
        dialog("Restore a hidden title",keys.map { key ->
            val places=listOfNotNull(if(key in content.hiddenHeroTitles)"hero" else null,if(key in content.hiddenWatchingTitles)"Continue watching" else null).joinToString(" + ")
            "${settings.getString("hiddenTitleLabel:$key",key)} · $places" to {
                editSettings { it.putStringSet("hiddenHeroTitles",content.hiddenHeroTitles-key).putStringSet("hiddenWatchingTitles",content.hiddenWatchingTitles-key).remove("hiddenTitleLabel:$key") }
                content=withTitlePreferences(content); render()
            }
        })
    }
    private fun programDetails(selected:Program) {
        val p=SpoilerPolicy.display(selected, spoilers)
        val original=actionProgram(selected)
        val progress=if(p.duration>0)"Progress: ${(p.progress*100).toInt()}% · ${(p.duration-p.position).coerceAtLeast(0)/60_000} min remaining\n" else ""
        val detail=listOf(p.detail,progress,p.summary.ifBlank { "No synopsis supplied by this source." },
            if(p.catalog)"${p.sourceName} catalog. Streaming availability is unconfirmed." else "Shared by ${p.app}. Availability depends on that app and your subscription.").joinToString("\n\n")
        val body=text(detail,24).apply { maxLines=Int.MAX_VALUE; ellipsize=null; setPadding(px(30),px(20),px(30),px(20)) }
        val scroll=ScrollView(this).apply { isFocusable=true; addView(body) }
        AlertDialog.Builder(this).setTitle(p.title).setView(scroll)
            .setPositiveButton("Open / actions") { _,_->titleDestinations(selected) }
            .setNeutralButton(if(personal.isSaved(original))"Remove saved" else "Save to Watchlist") { _,_->
                val changed=if(personal.isSaved(original))personal.removeSaved(original) else personal.save(original)
                if(!changed && personal.lastError!=null)Toast.makeText(this,personal.lastError,Toast.LENGTH_LONG).show()
                refreshHomeRows()
            }
            .setNegativeButton("Close",null).showReadable()
    }
    private fun titleDestinations(selected:Program) {
        val p=actionProgram(selected)
        val choices=resumeFor(selected).actions().toMutableList()
        if(selected.sourceUrl.startsWith("https://"))choices+="View source" to { safeStart(Intent(Intent.ACTION_VIEW,Uri.parse(selected.sourceUrl)),"Source") }
        dialog(p.title,choices)
    }
    private fun credits() {
        val version=runCatching { packageManager.getPackageInfo(packageName,0).versionName }.getOrNull().orEmpty()
        dialog("prettTV $version",listOf(
            "Built on Rivi · Jommi · MIT license" to { readLicense("Rivi — Copyright (c) 2026 Jommi","rivi-license.txt") },
            "All credits and third-party notices" to { readLicense("Credits and notices","third-party-notices.txt") },
            "Kotlin / JetBrains · Apache 2.0" to { readLicense("Apache License 2.0","apache-2.0.txt") },
            "TVmaze · show data · CC BY-SA" to { safeStart(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.tvmaze.com/api#licensing")),"TVmaze") },
            "Cinemeta · popular and recent titles" to { safeStart(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/Stremio/stremio-official-addons")),"Cinemeta") },
            "ESPN · sports schedules and broadcasts" to { safeStart(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.espn.com/")),"ESPN") },
            "Project source · github.com/draco1738/prettTV" to { safeStart(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/draco1738/prettTV")),"Project source") },
            "Privacy" to { AlertDialog.Builder(this).setTitle("Your home, your choice").setMessage("prettTV has no analytics, ad identifiers or registration. App arrangement, viewing records and launch recency stay on this TV. Optional helpers use active media-session metadata (Notification access) or navigate RBTV during a game request (Accessibility access). No notification text is read or retained. Helpers can be turned off in Android settings.\n\nWith discovery on, prettTV requests public catalogs and artwork from TVmaze, Stremio Cinemeta, ESPN scoreboards and their image services. Those servers receive your IP address and requested catalog/show/league IDs. Published TV rows can also link to provider artwork. Switch discovery off to stop general catalog requests. Shows you explicitly follow can still request episode data from TVmaze; unfollow them to stop those checks. Watchlist, followed shows, favorite teams and cached Home data stay on this TV. Cached recommendations expire after seven days. Update checks contact the official prettTV GitHub repository; APK downloads require your action and installation requires Android confirmation.\n\nOptional weather sends your chosen US ZIP code to Zippopotam.us and its area coordinates to the National Weather Service; these providers also receive your IP address. Location, units and a bounded weather cache stay on this TV. Weather does not use GPS or access streaming accounts. Turn off Show on Home in Weather settings to stop weather requests. Local settings exports include your weather location.\n\nCurrently watching uses progress that apps publish to Android TV. prettTV cannot inspect their login status or credentials. Continue watching and the hero use local viewing confirmations and observed changes in published playback progress, with shared timestamps as an initial baseline. Timestamp refreshes alone do not prove playback. Provider progress may arrive late or from a shared account; it cannot identify who watched or the exact playback time. Provider observations stay separate from confirmed local playback and do not automatically consume Watchlist. Supported media sessions can update local recency; you can also hold OK on a title to correct it. Recommendations use shared viewing activity to prioritize services, without assuming an app launch proves a login. Choose your signed-in apps in Recommendation services to override this inference. Providers are balanced before row limits; general/free feeds follow your services and Stremio stays last with a purple S badge. prettTV does not remove ads inside other apps.").setPositiveButton("Close",null).showReadable() }
        ))
    }
    private fun readLicense(title:String,file:String) {
        val body=assets.open(file).bufferedReader().use { it.readText() }
        val label=TextView(this).apply { text=body; setTextColor(ink); setTextSize(TypedValue.COMPLEX_UNIT_SP,AppReadability.dimensions(this@MainActivity).sp(18f)); setPadding(px(30),px(20),px(30),px(20)) }
        val scroll=ScrollView(this).apply { isFocusable=true; addView(label) }
        AlertDialog.Builder(this).setTitle(title).setView(scroll).setPositiveButton("Close",null).showReadable()
    }
    override fun dump(prefix:String,fd:java.io.FileDescriptor?,out:java.io.PrintWriter,args:Array<out String>?) {
        if (recovery.active || guest) {
            out.println(if (recovery.active) "prettTV Safe Home" else "prettTV Guest mode")
            return
        }
        if(args?.contains("--home-health")==true) { out.println(health.report()); return }
        val recovery=args?.indexOf("--configure-stock-recovery") ?: -1
        if(recovery>=0) {
            try { StockRecoveryStore(this).configure(args!![recovery+1]); out.println("PRETTTV_RECOVERY_CONFIGURED") }
            catch(_:Exception) { out.println("PRETTTV_RECOVERY_CONFIGURATION_FAILED") }
            return
        }
        if(args?.contains("--stock-recovery-status")==true) {
            val store=StockRecoveryStore(this)
            out.println("PRETTTV_RECOVERY configured=${try { store.plan()!=null } catch(_:Exception) { false }} paused=${StockRecoveryStore.paused(this)} phase=${StockRecoverySession.state.phase}")
            out.println(store.status()); return
        }
        val stores=mapOf("home" to settings,"apps" to getSharedPreferences("rivi",MODE_PRIVATE),"playback" to getSharedPreferences("prett-playback",MODE_PRIVATE),PersonalizationStore.PREFS_NAME to getSharedPreferences(PersonalizationStore.PREFS_NAME,MODE_PRIVATE))
        if(args?.contains("--export-local-settings")==true) {
            val snapshot=SettingsBackupGuard.writeResult<String?>(null) { LocalSettingsTransfer.export(stores) }
            out.println(snapshot?.let { "PRETTTV_SETTINGS=$it" } ?: "PRETTTV_SETTINGS_EXPORT_BUSY")
            return
        }
        val restore=args?.indexOf("--restore-local-settings") ?: -1
        if(restore>=0) {
            try {
                val plan=LocalSettingsTransfer.prepare(args!![restore+1],stores.keys)
                suspendSettingsSources()
                SettingsBackupGuard.diagnosticRestore(rollbackVerified={ it !is LocalSettingsTransfer.RestoreFailure || it.rollbackSucceeded }) {
                    LocalSettingsTransfer.restore(plan,stores)
                }
                out.println("PRETTTV_SETTINGS_RESTORED")
            }
            catch(_:Exception) { out.println("PRETTTV_SETTINGS_RESTORE_FAILED") }
            finally { resumeHomeData() }
            return
        }
        super.dump(prefix,fd,out,args)
        out.println("prettTV layout=${layout.name} apps=${apps.size} watching=${content.watching.size} suggestions=${content.suggestions.size} discover=${content.discover.size} trending=${content.trending.size} new=${content.newReleases.size} games=${content.games.size} discovery=$discovery")
        out.println("prettTV focus=${currentFocus?.tag} visible=$visible artwork=${appCards.values.flatten().count { it.art!=null }}")
        out.println("prettTV contentArtwork=${cardArt.count { it.card.art!=null }}")
        out.println("prettTV appRefreshError=$appLoadError pending=$dirty")
        out.println("prettTV watchlist=${personal.watchlist().size} episodes=${content.newEpisodes.size} followed=${personal.followedShows().size} offline=${content.offline} rows=${rowSections.keys.joinToString(",")}")
        if(args?.contains("--viewport-diagnostics")==true) {
            out.println("INTERFACE size=${interfaceSize.name} factor=${interfaceSize.factor} unit=$scale")
            out.println("VIEWPORT y=${root.scrollY} rows="+horizontalRows.mapValues { it.value.scrollX })
            out.println("VIEWPORT_CONTENT signature=${listOf(rowValues,apps.map { it.key },content.feature).hashCode()}")
        }
        if(args?.contains("--feed-diagnostics")==true)out.println(contentRepo.diagnostics())
        if(args?.contains("--artwork-diagnostics")==true && wide) {
            for(key in listOf("feature","next-0","next-1","next-2")) {
                val program=boundPrograms[key] ?: continue
                val card=focusables[key] as? PrettTvCard ?: continue
                val display=content.presentationArtwork[program.id]
                val expected=programArtwork(key,program)
                val bitmap=card.art
                out.println("BALANCED_ART "+org.json.JSONObject().put("key",key).put("title",program.title)
                    .put("package",program.packageName).put("mediaType",program.mediaType)
                    .put("verifiedSource",display?.sourceUrl.orEmpty())
                    .put("presentationBound",HomeArtwork.enriched(expected,display) && cardArt.any { it.card===card && it.url==expected })
                    .put("width",bitmap?.width ?: 0).put("height",bitmap?.height ?: 0))
            }
        }
        if(args?.contains("--weather-diagnostics")==true) {
            val weather=weatherRepo.state
            out.println("WEATHER configured=${weather.location!=null} enabled=${weatherRepo.prefs.enabled} units=${weatherRepo.prefs.units} reading=${weather.reading!=null} loading=${weather.loading} stale=${weather.stale} unavailable=${weather.error!=null}")
            out.println("WEATHER_RENDER headerVisible=${weatherHeader?.visibility==View.VISIBLE} clockVisible=${clock.visibility==View.VISIBLE}")
        }
        if(args?.contains("--content-diagnostics")==true)for(p in content.watching)
            out.println("WATCH ${p.packageName} | ${p.title} | ${p.id} | engagement=${p.engagedAt} | position=${p.position} | duration=${p.duration}")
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
