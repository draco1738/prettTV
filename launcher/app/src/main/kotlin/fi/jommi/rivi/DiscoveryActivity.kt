package fi.jommi.rivi

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors
import kotlin.random.Random

/** Keep session Undo discoverable without stealing focus or scheduling disappearance. */
internal fun updateDiscoveryUndoAction(action: TextView, back: View, label: String?) {
    if (label == null && action.hasFocus()) back.requestFocusFromTouch()
    action.visibility = if (label == null) View.GONE else View.VISIBLE
    action.contentDescription = label?.let { "Undo: $it" } ?: "Undo"
    action.nextFocusLeftId = action.id
    action.nextFocusRightId = back.id
    action.nextFocusUpId = action.id
    back.nextFocusLeftId = if (label == null) back.id else action.id
    back.nextFocusRightId = back.id
    back.nextFocusUpId = back.id
}

/** Two on-demand, first-party Library apps. No launcher, account or background service changes. */
class DiscoveryActivity : Activity() {
    private val settings by lazy { getSharedPreferences("pretttv", MODE_PRIVATE) }
    private val personal by lazy { PersonalizationStore(this) }
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var repository: ContentRepository
    private lateinit var artwork: ArtworkLoader
    private lateinit var artViewport: DiscoveryArtwork
    private lateinit var appRepository: AppRepository
    private lateinit var scroll: ScrollView
    private lateinit var page: LinearLayout
    private var app = OriginalApp.BLIND_PICK
    private var installed = emptyList<AppEntry>()
    private var home = HomeContent()
    private var candidates = emptyList<Program>()
    private var dismissedTitleKeys = emptySet<String>()
    private var filters = BlindPickFilters()
    private var picks = emptyList<BlindPickCard>()
    private val revealed = mutableSetOf<String>()
    private var roundSeed = Random.nextLong()
    private var rabbitSeed: Program? = null
    private val trail = ArrayList<Program>()
    private var relation = "all"
    private var choosing = false
    private var query = ""
    private var chooserPage = 0
    private var loaded = false
    private var lookupBusy = false
    private var lookupAttempted = false
    private var rabbitBatches = 0
    private var cacheHydrated = false
    private var cacheBusy = false
    private var metadata = emptyMap<String, TitleMetadata>()
    private var pendingFocus: String? = null
    private var dialog: AlertDialog? = null
    private var undoAction: TextView? = null
    private val controls = LinkedHashMap<String, View>()
    private var scale = 1f
    private var renderGeneration = 0
    @Volatile private var active = false
    @Volatile private var generation = 0
    private var appInventoryGeneration = 0
    private val packageReceiver = object:BroadcastReceiver() {
        override fun onReceive(context:Context,intent:Intent) { if(active)refreshInstalledApps() }
    }
    @Volatile private var lookup: DiscoveryMetadataRepository? = null
    private val ink = PrettTvColors.TEXT
    private val muted = PrettTvColors.MUTED
    private val ground = PrettTvColors.BACKGROUND
    private fun px(value: Int) = (value * scale + .5f).toInt()
    private fun key(p: Program) = ContentIdentity.key(p)
    private fun blockedTitles() = settings.getStringSet("hiddenHeroTitles", emptySet()).orEmpty() +
        settings.getStringSet("hiddenWatchingTitles", emptySet()).orEmpty() + dismissedTitleKeys
    private fun blindBlockedTitles() = blockedTitles() + home.watching.map { it.titleKey }
    private fun preferred() = if (settings.contains("preferredServices"))
        settings.getStringSet("preferredServices", emptySet()).orEmpty().toSet()
        else RecommendationPolicy.inferredServices(home.watching)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = OriginalApp.parse(intent.getStringExtra("originalApp"))
        personal.onUndoChanged = { ui.post { if (!isFinishing && !isDestroyed) updateUndoAction() } }
        scale = AppReadability.referenceScale(this)
        appRepository = AppRepository(this)
        artwork = ArtworkLoader(this)
        artViewport = DiscoveryArtwork(artwork)
        repository = ContentRepository(this, ::receive)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(ground))
        render(false)
        window.decorView.post {
            if (!isDestroyed && Build.VERSION.SDK_INT >= 30) {
                window.decorView.windowInsetsController?.apply {
                    hide(WindowInsets.Type.systemBars())
                    systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        active = true
        // onStop cancels in-flight artwork. Rebind even when the refreshed catalog is unchanged.
        if (loaded) render()
        generation++
        val packageFilter=IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED);addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED);addDataScheme("package")
        }
        if(Build.VERSION.SDK_INT>=33)registerReceiver(packageReceiver,packageFilter,Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(packageReceiver,packageFilter)
        refreshInstalledApps()
    }

    private fun refreshInstalledApps() {
        val token = generation
        val inventoryToken=++appInventoryGeneration
        worker.execute {
            // A failed inventory is not proof that every app was removed.
            val apps = try { appRepository.discover() } catch (_: Exception) { null }
            ui.post {
                if (!active || token != generation || inventoryToken!=appInventoryGeneration) return@post
                if(apps!=null) {
                    installed = apps
                    if(loaded)receive(home)
                }
                val services = if (settings.contains("preferredServices"))
                    settings.getStringSet("preferredServices", emptySet()).orEmpty().toSet() else null
                repository.start(installed.map { it.packageName }.toSet(), emptySet(),
                    settings.getBoolean("discovery", true), services = services)
            }
        }
    }

    override fun onStop() {
        active = false
        unregisterReceiver(packageReceiver)
        generation++
        lookup?.close()
        lookup = null
        if (lookupBusy) lookupAttempted = false
        lookupBusy = false
        cacheBusy = false
        repository.stop()
        artViewport.clear()
        artwork.cancel()
        dialog?.dismiss()
        dialog = null
        super.onStop()
    }

    override fun onDestroy() {
        personal.onUndoChanged = null
        undoAction = null
        repository.close()
        artwork.close()
        worker.shutdownNow()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            artwork.trimTo(0)
        else if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) artwork.trimTo(3 * 1024 * 1024)
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() { super.onLowMemory(); artwork.trimTo(0) }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        scale = AppReadability.referenceScale(this)
        render()
    }

    private fun receive(value: HomeContent) {
        if (!active) return
        home = value
        val feedback = personal.recommendationFeedback()
        val rows = value.visibleWatching + personal.watchlist() + value.suggestions +
            value.discover + value.trending + value.newReleases
        dismissedTitleKeys = feedback.dismissedTitleKeys +
            rows.filter { feedback.isDismissed(it) }.map { it.titleKey }
        val blocked = blockedTitles()
        val packages = installed.map { it.packageName }.toSet()
        candidates = rows
            .filter { it.title.isNotBlank() && !it.liveSports && it.packageName in packages &&
                it.titleKey !in blocked && !feedback.isDismissed(it) }
            .take(400)
        val first = !loaded
        loaded = true
        var choicesChanged = false
        if (app == OriginalApp.BLIND_PICK) {
            if (picks.size < 3 || picks.any { card -> card.program.packageName !in packages || card.program.titleKey in blindBlockedTitles() ||
                    candidates.none { key(it) == key(card.program) } }) {
                val before = picks
                drawPicks()
                choicesChanged = before != picks
            }
        } else {
            val navigation=RabbitHolePolicy.refreshNavigation(rabbitSeed,trail,candidates,packages,
                intent.getStringExtra("seed"),value.visibleWatching.map(::key).toSet())
            if(navigation.seed!=rabbitSeed) {
                rabbitSeed=navigation.seed
                lookupAttempted=false
                rabbitBatches=0
                relation="all"
            }
            trail.clear();trail.addAll(navigation.trail)
        }
        if (first || choicesChanged || picks.isEmpty() || app == OriginalApp.RABBIT_HOLE) render()
        if (!cacheHydrated && !cacheBusy && candidates.isNotEmpty()) hydrateMetadata()
        else if (!lookupAttempted) enrich()
    }

    private fun drawPicks() {
        picks = BlindPickPolicy.pick(candidates, filters, preferredServices = preferred(),
            blockedKeys = personal.recommendationFeedback().dismissed,
            blockedTitleKeys = blindBlockedTitles(), seed = roundSeed, metadata = metadata)
        revealed.retainAll(picks.map { key(it.program) }.toSet())
    }

    private fun changeFilters(next: BlindPickFilters) {
        filters = next
        revealed.clear()
        lookupAttempted = false
        drawPicks()
        render()
        enrich()
    }

    private fun render(preserve: Boolean = true) {
        val focus = pendingFocus ?: if (preserve) currentFocus?.tag as? String else null
        pendingFocus = null
        val oldScroll = if (preserve && ::scroll.isInitialized) scroll.scrollY else 0
        val visualToken = ++renderGeneration
        artViewport.clear()
        artwork.cancel()
        controls.clear()
        page = column().apply { setPadding(px(56), px(30), px(56), px(32)); setBackgroundColor(ground) }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(page)
        }
        setContentView(scroll)
        val header = row()
        header.addView(label(app.label, 48, bold = true), LinearLayout.LayoutParams(0, px(66), 1f))
        undoAction = button("Undo", "discovery-undo") { undoLatest() }.apply { visibility = View.GONE }
        header.addView(undoAction, LinearLayout.LayoutParams(px(150), px(66)).apply { rightMargin = px(12) })
        header.addView(button("Back", "back") { back() }, LinearLayout.LayoutParams(px(150), px(66)))
        updateUndoAction()
        page.addView(header)
        page.addView(label(if (app == OriginalApp.BLIND_PICK)
            "Choose the feeling. Reveal something worth watching."
            else "Follow a connection. Find your next story.", 26, muted), lp(44))
        if (app == OriginalApp.BLIND_PICK) renderBlind() else renderRabbit()
        artViewport.observe(scroll)
        page.addView(label(if (home.offline) "Saved catalog · offline" else
            "Your app listings and public catalog data · availability can vary", 21, muted), lp(42))
        scroll.post {
            if (visualToken != renderGeneration || isDestroyed) return@post
            (controls[focus]?.takeIf { it.visibility == View.VISIBLE }
                ?: controls.values.firstOrNull { it.visibility == View.VISIBLE && it.tag != "back" && it.tag != "discovery-undo" }
                ?: controls["back"])?.requestFocus()
            scroll.scrollTo(0, oldScroll)
        }
    }

    private fun renderBlind() {
        chips(DiscoveryMediaType.entries.map { type ->
            Triple(when (type) { DiscoveryMediaType.BOTH -> "Movies + TV"; DiscoveryMediaType.MOVIE -> "Movies"; DiscoveryMediaType.SHOW -> "TV shows" },
                "type-$type", { changeFilters(filters.copy(mediaType = type)) })
        }, "type-${filters.mediaType}")
        chips(BlindPickMood.entries.map { mood ->
            Triple(mood.label, "mood-$mood", { changeFilters(filters.copy(mood = mood)) })
        }, "mood-${filters.mood}")
        chips(listOf(null, 30, 60, 120).map { minutes ->
            Triple(minutes?.let { "Up to $it min" } ?: "Any length", "time-$minutes",
                { changeFilters(filters.copy(maxMinutes = minutes)) })
        }, "time-${filters.maxMinutes}")
        page.addView(label("Uses runtimes reported by providers. Unknown runtimes only appear under Any length.", 22, muted), lp(40))
        if (!loaded) {
            empty("Loading your choices…", "Your app listings will appear here shortly.")
            return
        }
        if (picks.isEmpty()) empty(if (lookupBusy) "Checking available runtimes…" else "No matches for these filters",
            "Try another mood or Any length. Only titles with matching metadata qualify.")
        else {
            val strip = row()
            picks.forEachIndexed { index, pick ->
                val program = pick.program
                val id = key(program)
                val shown = id in revealed
                val tile = column().apply {
                    setPadding(px(26), px(24), px(26), px(20))
                    background = rounded(PrettTvColors.SURFACE, PrettTvColors.EDGE)
                }
                if (shown) {
                    val art = PrettTvCard(this, scale, PrettTvCard.Mode.SHOW).apply {
                        title = program.title; detail = program.detail
                        contentDescription = "${program.title}. ${program.app}. Open details"
                        register(this, "pick-$index")
                        setOnClickListener { details(program) }
                    }
                    tile.addView(art, lp(230))
                    artViewport.bind(art, program.art)
                    tile.addView(label(program.app, 25, muted), lp(40))
                    tile.addView(button("Open ${program.app}", "open-$index") { open(program) }, lp(60))
                } else {
                    tile.addView(label("Mystery ${index + 1}", 34, bold = true), lp(64))
                    tile.addView(label(pick.clue, 26, muted, lines = 6).apply {
                        contentDescription = pick.accessibilityLabel
                    }, LinearLayout.LayoutParams(-1, 0, 1f))
                    tile.addView(button("Reveal this pick", "pick-$index") {
                        revealed.add(id); pendingFocus = "pick-$index"; render()
                    }.apply { contentDescription = "Reveal mystery ${index + 1}. ${pick.accessibilityLabel}" }, lp(66))
                }
                strip.addView(tile, LinearLayout.LayoutParams(0, px(380), 1f).apply { if (index < picks.lastIndex) rightMargin = px(20) })
            }
            page.addView(strip, lp(380))
        }
        val actions = row()
        actions.addView(button("Three new picks", "shuffle") {
            roundSeed = Random.nextLong(); revealed.clear(); lookupAttempted = false; drawPicks(); render(); enrich()
        }, LinearLayout.LayoutParams(px(300), px(66)))
        page.addView(actions, lp(66).apply { topMargin = px(16) })
        if (picks.size in 1..2) page.addView(label("Only ${picks.size} matching choices are available with these filters.", 23, muted), lp(42))
    }

    private fun renderRabbit() {
        if (!loaded) { empty("Loading your titles…", "Start with something you already enjoy."); return }
        if (choosing || rabbitSeed == null) { renderChooser(); return }
        val seed = rabbitSeed ?: return
        val seedPanel = row()
        val seedArt = PrettTvCard(this, scale, PrettTvCard.Mode.SHOW).apply {
            title = seed.title; detail = seed.app
            contentDescription = "${seed.title}. ${seed.app}. Open details"
            register(this, "seed")
            setOnClickListener { details(seed) }
        }
        seedPanel.addView(seedArt, LinearLayout.LayoutParams(px(530), px(250)).apply { rightMargin = px(30) })
        artViewport.bind(seedArt, seed.art)
        val info = column()
        info.addView(label(seed.title, 38, bold = true, lines = 2), lp(94))
        info.addView(label(seed.genres.ifBlank { seed.detail }, 25, muted, lines = 2), lp(70))
        val actions = row()
        actions.addView(button("Change title", "choose") { choosing = true; chooserPage = 0; render(false) }, LinearLayout.LayoutParams(px(250), px(66)).apply { rightMargin = px(16) })
        actions.addView(button("Open ${seed.app}", "open-seed") { open(seed) }, LinearLayout.LayoutParams(px(330), px(66)))
        info.addView(actions)
        seedPanel.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(seedPanel, lp(270))
        chips(listOf("all" to "All connections", "cast" to "Shared cast", "director" to "Same director", "genre" to "Similar genres").map { (id, title) ->
            Triple(title, "relation-$id", { relation = id; render() })
        }, "relation-$relation")
        page.addView(label(if (lookupBusy) "Checking available cast and director credits…"
            else "Connections use published credits and genres. Select a title to keep exploring.", 23, muted), lp(50))
        val kind = when (relation) {
            "cast" -> DiscoveryConnectionKind.CAST
            "director" -> DiscoveryConnectionKind.DIRECTOR
            "genre" -> DiscoveryConnectionKind.GENRE
            else -> null
        }
        val related = RabbitHolePolicy.related(seed, candidates, preferredServices = preferred(),
            blockedKeys = personal.recommendationFeedback().dismissed,
            blockedTitleKeys = blockedTitles(), metadata = metadata, connectionKind = kind)
        if (related.isEmpty()) empty("No ${if (relation == "all") "verified" else relation} connections here yet",
            "Choose another title or connection type. Missing credits are never guessed.")
        related.take(24).chunked(3).forEach { group ->
            val strip = row()
            group.forEachIndexed { index, item ->
                val tile = column()
                val card = PrettTvCard(this, scale, PrettTvCard.Mode.SHOW).apply {
                    title = item.program.title; detail = item.program.app
                    contentDescription = "${item.program.title}. ${item.reason}. Explore connections. Hold OK for watching options."
                    register(this, "related-${key(item.program)}")
                    setOnClickListener { selectSeed(item.program) }
                    setOnLongClickListener { details(item.program); true }
                }
                tile.addView(card, lp(230))
                tile.addView(label(item.reason, 24, muted, lines = 2), lp(70))
                artViewport.bind(card, item.program.art)
                strip.addView(tile, LinearLayout.LayoutParams(0, px(310), 1f).apply { if (index < group.lastIndex) rightMargin = px(20) })
            }
            if (group.size < 3) repeat(3 - group.size) { strip.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            page.addView(strip)
        }
        if (!lookupBusy) page.addView(button("Refresh connections", "retry") { lookupAttempted = false; enrich() }, LinearLayout.LayoutParams(px(340), px(66)))
        page.addView(label("Credits: Cinemeta / TVmaze (CC BY-SA). Shared genres describe a connection, not a creative influence.", 21, muted, lines = 2), lp(65))
        page.addView(button("Catalog sources", "sources") { sources() }, LinearLayout.LayoutParams(px(250), px(60)))
    }

    private fun renderChooser() {
        page.addView(button(if (query.isBlank()) "Search your available titles" else "Search: $query", "search") { search() },
            LinearLayout.LayoutParams(px(640), px(66)).apply { bottomMargin = px(20) })
        val results = candidates.filter { it.title.contains(query, ignoreCase = true) }.distinctBy { it.titleKey }
        if (results.isEmpty()) { empty("No titles found", "Try a different search or open your streaming apps to refresh their listings."); return }
        chooserPage = chooserPage.coerceIn(0, (results.size - 1) / 18)
        results.drop(chooserPage * 18).take(18).chunked(3).forEach { group ->
            val strip = row()
            group.forEach { p ->
                strip.addView(button("${p.title}\n${p.app}", "choose-${key(p)}", lines = 2) {
                    choosing = false; selectSeed(p)
                }, LinearLayout.LayoutParams(0, px(110), 1f).apply { rightMargin = px(16); bottomMargin = px(16) })
            }
            page.addView(strip)
        }
        val nav = row()
        if (chooserPage > 0) nav.addView(button("Previous titles", "previous") { chooserPage--; render(false) }, LinearLayout.LayoutParams(px(280), px(66)))
        if ((chooserPage + 1) * 18 < results.size) nav.addView(button("More titles", "more") { chooserPage++; render(false) }, LinearLayout.LayoutParams(px(280), px(66)))
        page.addView(nav)
    }

    private fun selectSeed(program: Program) {
        rabbitSeed?.takeIf { key(it) != key(program) }?.let { trail.add(it); if (trail.size > 12) trail.removeAt(0) }
        rabbitSeed = program
        lookupAttempted = false
        rabbitBatches = 0
        relation = "all"
        render(false)
        enrich()
    }

    private fun hydrateMetadata() {
        if (!active || cacheBusy || candidates.isEmpty()) return
        cacheBusy = true
        val token = generation
        val rows = candidates.toList()
        worker.execute {
            val service = DiscoveryMetadataRepository(File(cacheDir, "discovery-meta"))
            val result = try {
                rows.take(200).mapNotNull { p ->
                    if (!active || token != generation) null else service.cached(p)?.let { key(p) to it }
                }.toMap()
            } catch (_: Exception) { emptyMap() } finally { service.close() }
            ui.post {
                if (!active || token != generation) return@post
                cacheBusy = false; cacheHydrated = true
                metadata = (metadata + result).entries.toList().takeLast(200).associate { it.toPair() }
                if (app == OriginalApp.BLIND_PICK) drawPicks()
                render(); enrich()
            }
        }
    }

    private fun enrich() {
        val seed = if (app == OriginalApp.RABBIT_HOLE) rabbitSeed else picks.firstOrNull()?.program
            ?: BlindPickPolicy.metadataSeed(candidates, filters,
                preferredServices = preferred(), blockedKeys = personal.recommendationFeedback().dismissed,
                blockedTitleKeys = blindBlockedTitles(), seed = roundSeed, metadata = metadata)
        if (seed == null) return
        if (!active || lookupBusy || lookupAttempted || !settings.getBoolean("discovery", true)) return
        lookupBusy = true
        lookupAttempted = true
        if(app==OriginalApp.RABBIT_HOLE)rabbitBatches++
        val token = generation
        val seedKey = key(seed)
        val rows = (picks.map { it.program } + candidates).distinctBy { key(it) }
        val oldFilters = filters
        val oldRound = roundSeed
        render()
        worker.execute {
            if (!active || token != generation) return@execute
            val service = DiscoveryMetadataRepository(File(cacheDir, "discovery-meta"))
            lookup = service
            val result = try { service.load(seed, rows) { active && token == generation } } catch (_: Exception) { emptyMap() }
            finally { service.close() }
            ui.post {
                if (lookup === service) lookup = null
                if (!active || token != generation) return@post
                lookupBusy = false
                val addedFacts=result.any { (id,facts) -> metadata[id]!=facts }
                metadata = (metadata + result).entries.toList().takeLast(200).associate { it.toPair() }
                if (app == OriginalApp.BLIND_PICK) {
                    if (filters.mood != BlindPickMood.ANY || filters.maxMinutes != null || picks.size < 3) drawPicks()
                    else picks = picks.mapIndexed { index, pick ->
                        val clue = BlindPickPolicy.clue(pick.program, metadata[key(pick.program)])
                        pick.copy(clue = clue, accessibilityLabel = "Mystery pick ${index + 1}. $clue")
                    }
                    render()
                    if (oldFilters != filters || oldRound != roundSeed) { lookupAttempted = false; enrich() }
                } else if (key(rabbitSeed ?: seed) == seedKey) {
                    render()
                    // One extra visible batch can use the now-cached seed's budget for peers.
                    // No automatic retry when offline/unchanged, after two batches, or once useful.
                    if(rabbitBatches<2 && addedFacts && RabbitHolePolicy.related(seed,candidates,
                            blockedKeys=personal.recommendationFeedback().dismissed,
                            blockedTitleKeys=blockedTitles(),metadata=metadata).isEmpty()) {
                        lookupAttempted=false
                        enrich()
                    }
                }
                else { lookupAttempted = false; enrich() }
            }
        }
    }

    private fun updateUndoAction() {
        val action = undoAction ?: return
        val back = controls["back"] ?: return
        updateDiscoveryUndoAction(action, back, personal.undoLabel())
    }

    private fun undoLatest() {
        val previousFeedback = personal.recommendationFeedback()
        val label = personal.undo()
        if (previousFeedback != personal.recommendationFeedback()) {
            receive(home)
            if (app == OriginalApp.BLIND_PICK) { drawPicks(); render() }
        }
        updateUndoAction()
        Toast.makeText(this, label?.let { "Undid: $it" } ?: personal.lastError ?: "Nothing to undo", Toast.LENGTH_SHORT).show()
        // Watchlist-only undo does not redraw/reorder browsing; feedback undo reopens eligibility.
    }

    private fun sources() {
        val links = linkedMapOf(
            "TVmaze · show and credit data · CC BY-SA" to "https://www.tvmaze.com/api#licensing",
            "Cinemeta · movie and series metadata" to "https://github.com/Stremio/stremio-addon-sdk"
        )
        rabbitSeed?.let { metadata[key(it)] }?.takeIf { it.sourceUrl.startsWith("https://www.tvmaze.com/") }
            ?.let { links["Starting title · ${it.sourceName}"] = it.sourceUrl }
        dialog = AlertDialog.Builder(this).setTitle("Catalog sources")
            .setItems(links.keys.toTypedArray()) { _, index ->
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(links.values.elementAt(index)))) }
                catch (_: Exception) { Toast.makeText(this, "No browser is available", Toast.LENGTH_SHORT).show() }
            }.setNegativeButton("Back", null).create().also { it.show(); AppReadability.styleDialog(it) }
    }

    private fun details(p: Program) {
        val actions = mutableListOf<Pair<String, () -> Unit>>(
            "Open ${p.app}" to { open(p) },
            (if (personal.isSaved(p)) "Already in Watchlist" else "Add to Watchlist") to {
                val saved = personal.isSaved(p) || personal.save(p)
                Toast.makeText(this, if (saved) "Saved in Watchlist" else personal.lastError ?: "Could not save title", Toast.LENGTH_LONG).show()
            },
            "Explore in Rabbit Hole" to {
                if (app == OriginalApp.RABBIT_HOLE) selectSeed(p) else startActivity(Intent(this, DiscoveryActivity::class.java)
                    .putExtra("originalApp", OriginalApp.RABBIT_HOLE.route).putExtra("seed", key(p)))
            }
        )
        if ((home.suggestions + home.discover + home.trending + home.newReleases).any { key(it) == key(p) }) {
            actions.add(1, "Why this recommendation?" to { recommendationDetails(p) })
            actions.add(2, "Not interested" to { dismissRecommendation(p) })
        }
        dialog?.dismiss()
        dialog = AlertDialog.Builder(this).setTitle(p.title).setItems(actions.map { it.first }.toTypedArray()) { _, index ->
            actions[index].second()
        }.setNegativeButton("Back", null).create().also { it.show(); AppReadability.styleDialog(it) }
    }

    private fun recommendationDetails(p: Program) {
        val explicit = if (settings.contains("preferredServices"))
            settings.getStringSet("preferredServices", emptySet()).orEmpty().toSet() else null
        val explanation = RecommendationExplanation.describe(p, explicit, RecommendationPolicy.inferredServices(home.watching))
        dialog?.dismiss()
        dialog = AlertDialog.Builder(this).setTitle("Why this recommendation?").setMessage(explanation)
            .setNegativeButton("Back", null).create().also { it.show(); AppReadability.styleDialog(it) }
    }

    private fun dismissRecommendation(p: Program) {
        personal.dismissRecommendation(p)
        if (!personal.recommendationFeedback().isDismissed(p)) {
            Toast.makeText(this, personal.lastError ?: "Could not change recommendation feedback", Toast.LENGTH_SHORT).show()
            return
        }
        receive(home)
        updateUndoAction()
        Toast.makeText(this, "Recommendation dismissed · Undo is beside Back", Toast.LENGTH_SHORT).show()
    }

    private fun search() {
        val input = EditText(this).apply { setSingleLine(); setText(query); hint = "Movie or TV show" }
        AppReadability.nativeContent(this, input)
        dialog = AlertDialog.Builder(this).setTitle("Choose a starting title").setView(input)
            .setPositiveButton("Search") { _, _ -> query = input.text.toString().trim().take(120); chooserPage = 0; render(false) }
            .setNegativeButton("Cancel", null).create().also { it.show(); AppReadability.styleDialog(it) }
    }

    private fun open(p: Program) {
        fun launch(intent: Intent): Boolean = try { startActivity(intent); true } catch (_: Exception) { false }
        if (p.catalog && p.packageName == "com.stremio.one" && p.detailUri.matches(Regex("stremio:///detail/(movie|series)/tt[0-9]{5,12}"))) {
            if (launch(Intent(Intent.ACTION_VIEW, Uri.parse(p.detailUri)).setPackage(p.packageName))) return
        }
        if (!p.catalog && p.intentUri.isNotBlank()) {
            val target = try { Intent.parseUri(p.intentUri, Intent.URI_INTENT_SCHEME).apply {
                component = null; selector = null; setPackage(p.packageName); flags = Intent.FLAG_ACTIVITY_NEW_TASK; clipData = null
            } } catch (_: Exception) { null }
            if (target != null && launch(target)) return
        }
        val destination = installed.firstOrNull { it.packageName == p.packageName }
        if (destination != null && launch(appRepository.launchIntent(destination)))
            Toast.makeText(this, "Find ${p.title} in ${p.app}", Toast.LENGTH_LONG).show()
        else Toast.makeText(this, "${p.app} is unavailable", Toast.LENGTH_LONG).show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = back()
    private fun back() {
        if (choosing && rabbitSeed != null) { choosing = false; render(false) }
        else if (app == OriginalApp.RABBIT_HOLE && trail.isNotEmpty()) {
            rabbitSeed = trail.removeAt(trail.lastIndex); lookupAttempted = false; rabbitBatches = 0; render(false); enrich()
        } else finish()
    }

    private fun register(view: View, id: String) { view.id = View.generateViewId(); view.tag = id; controls[id] = view }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun lp(height: Int) = LinearLayout.LayoutParams(-1, px(height))
    private fun rounded(color: Int, edge: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = px(BalancedHomeLayout.CARD_RADIUS).toFloat(); if (edge != 0) setStroke(px(2), edge)
    }
    private fun label(value: String, size: Int, color: Int = ink, bold: Boolean = false, lines: Int = 1) = TextView(this).apply {
        text = value; setTextColor(color); setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size) * resources.configuration.fontScale)
        typeface = resources.getFont(if (bold && size>=36) R.font.oswald else if (bold) R.font.barlow_semibold else R.font.barlow_regular)
        maxLines = lines; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_VERTICAL; includeFontPadding = false
    }
    private fun button(title: String, id: String, selected: Boolean = false, lines: Int = 1, action: () -> Unit): TextView =
        label(title, 26, lines = lines).apply {
            gravity = Gravity.CENTER; isFocusable = true; isClickable = true
            setPadding(px(20), 0, px(20), 0); register(this, id)
            fun paint(focused: Boolean) {
                setTextColor(ink)
                background = rounded(if (focused) PrettTvColors.SELECTED else PrettTvColors.RAISED,
                    if (focused) PrettTvColors.FOCUS else if (selected) PrettTvColors.STRONG_EDGE else PrettTvColors.DIVIDER)
            }
            paint(false); setOnFocusChangeListener { _, focused -> paint(focused) }; setOnClickListener { action() }
        }
    private fun chips(items: List<Triple<String, String, () -> Unit>>, selected: String) {
        val strip = row()
        items.forEachIndexed { index, item ->
            strip.addView(button(item.first, item.second, item.second == selected, action = item.third),
                LinearLayout.LayoutParams(0, px(56), 1f).apply { if (index < items.lastIndex) rightMargin = px(12) })
        }
        page.addView(strip, lp(66))
    }
    private fun empty(title: String, detail: String) {
        page.addView(column().apply {
            setPadding(px(30), px(20), px(30), px(20)); background = rounded(PrettTvColors.SURFACE, PrettTvColors.EDGE)
            addView(label(title, 32, bold = true), lp(70))
            addView(label(detail, 26, muted, lines = 3), lp(120))
        }, lp(240))
    }

    /** Android's activity-dump entry point requires DUMP; no exported diagnostic endpoint. */
    override fun dump(prefix:String,fd:java.io.FileDescriptor?,out:java.io.PrintWriter,args:Array<out String>?) {
        if(args?.contains("--discovery-diagnostics")!=true) { super.dump(prefix,fd,out,args);return }
        out.println("DISCOVERY app=${app.route} active=$active loaded=$loaded installed=${installed.size} candidates=${candidates.size} discovery=${settings.getBoolean("discovery",true)}")
        out.println("DISCOVERY lookupBusy=$lookupBusy lookupAttempted=$lookupAttempted cacheHydrated=$cacheHydrated cacheBusy=$cacheBusy metadata=${metadata.size} picks=${picks.size} trail=${trail.size}")
        out.println("DISCOVERY_FACTS genres=${metadata.values.count { it.genres.isNotEmpty() }} cast=${metadata.values.count { it.cast.isNotEmpty() }} directors=${metadata.values.count { it.directors.isNotEmpty() }} years=${metadata.values.count { it.year in 1900..2200 }} rabbitBatches=$rabbitBatches")
        out.println("DISCOVERY eligibleMetadata=${candidates.count { DiscoveryMetadataPolicy.cacheKey(it)!=null }} knownTypes=${candidates.count { DiscoveryMetadataPolicy.type(it)!=null }} knownYears=${candidates.count { it.releaseYear in 1900..2200 }} genres=${candidates.count { it.genres.isNotBlank() }} runtimes=${candidates.count { it.duration>0 }}")
        val seed=if(app==OriginalApp.RABBIT_HOLE)rabbitSeed else picks.firstOrNull()?.program
        out.println("DISCOVERY_SEED present=${seed!=null} eligibleMetadata=${seed?.let { DiscoveryMetadataPolicy.cacheKey(it)!=null } ?: false} knownType=${seed?.let { DiscoveryMetadataPolicy.type(it)!=null } ?: false} knownYear=${(seed?.releaseYear ?: 0) in 1900..2200} imdb=${seed?.let { DiscoveryMetadataPolicy.imdb(it)!=null } ?: false} metadata=${seed?.let { metadata.containsKey(key(it)) } ?: false}")
        val facts=seed?.let { metadata[key(it)] }
        val connections=seed?.let { RabbitHolePolicy.related(it,candidates,
            blockedKeys=personal.recommendationFeedback().dismissed,blockedTitleKeys=blockedTitles(),metadata=metadata).size } ?: 0
        out.println("DISCOVERY_SEED_FACTS genres=${facts?.genres?.size ?: 0} cast=${facts?.cast?.size ?: 0} directors=${facts?.directors?.size ?: 0} year=${(facts?.year ?: 0) in 1900..2200} related=$connections")
    }
}
