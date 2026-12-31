package fi.jommi.rivi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** A fixed-size first screen. Queue changes only rebind one still, never the shelves below it. */
@android.annotation.SuppressLint("ViewConstructor") // Created in code with the current Home scale, never inflated from XML.
internal class AfterHoursStage(
    context: Context, private val scale: Float, private val loader: ArtworkLoader,
    private val artwork: (String, Program) -> String,
    private val play: (Program) -> Unit, private val options: (Program, View) -> Unit,
    private val launch: (AppEntry) -> Unit, private val sports: () -> Unit,
    private val library: () -> Unit, private val retry: () -> Unit,
    private val selected: (Program?, String?) -> Unit,
    private val menu: (String, List<Pair<String, () -> Unit>>) -> Unit,
    private val panorama: Boolean, endInset: Int, split: Boolean,
    private val isSaved: (Program) -> Boolean, toggle: (Program) -> Unit,
    private val save: (DeskPins) -> Boolean,
) : FrameLayout(context) {
    private fun px(n: Int) = (scale * n).roundToInt()
    val titles = if (split) null else AfterHoursList(context, scale, panorama)
    val feature = AfterHoursTile(context, scale, panorama, if (split) SplitPainter.Kind.FEATURE else null)
    val pins = List(3) { AfterHoursTile(context, scale, panorama, if (split) SplitPainter.Kind.PIN else null) }
    val controls = if (split) SplitControls(this, scale, feature, pins, play, options, toggle) else null
    private val backdrop = if (panorama) PanoramaBackdrop(context, feature) else null
    private val strip = LinearLayout(context).apply { clipChildren = false; clipToPadding = false }
    private val rowScenes = controls?.rows.orEmpty().map { Scene(it, thumbnail = true) }
    private val scenes = (listOf(feature) + pins).map { Scene(it) } + rowScenes
    private var history = emptyList<Program>()
    private var queueKeys = emptyList<String>()
    private var heading = ""
    private var index = 0
    private var protect = true
    private var disposed = false
    private var config = DeskPins()
    private var targets = emptyMap<String, Destination>()
    private var resolved = config.slots
    private var appRow = emptyList<View>()
    private val current get() = history.getOrNull(index)
    private val sheet = "android.resource://" + context.packageName + "/" + R.drawable.desk_scenes

    private data class Destination(
        val label: String, val show: Program? = null, val app: AppEntry? = null,
        val scene: Int? = null,
    )

    init {
        clipChildren = false
        clipToPadding = false
        val top = if (panorama) px(40) else 0
        val end = if (panorama) endInset else 0
        backdrop?.let { layer ->
            addView(layer, LayoutParams(-1, px(502)).apply { leftMargin = px(195) })
            feature.refreshBackdrop = { layer.invalidate() }
        }
        if (titles != null) {
            addView(titles, LayoutParams(px(551), -1).apply { leftMargin = -px(31); topMargin = top })
            addView(feature, LayoutParams(-1, px(447)).apply {
                leftMargin = px(584); topMargin = top; rightMargin = end
            })
            addView(strip, LayoutParams(-1, px(204)).apply {
                leftMargin = px(584); topMargin = top + px(465); rightMargin = end
            })
            titles.onStep = { delta -> choose(index + delta, manual = true) }
        } else {
            addView(strip, LayoutParams(-1, px(143)).apply { topMargin = px(618) })
        }
        for (target in listOfNotNull(titles, feature)) {
            target.setOnClickListener { current?.let(play) ?: library() }
            target.setOnLongClickListener { view ->
                current?.let { options(it, view) } ?: edit()
                true
            }
        }
        pins.forEachIndexed { i, tile ->
            strip.addView(tile, LinearLayout.LayoutParams(0, -1, 1f).apply { if (i > 0) leftMargin = px(if (split) 23 else 18) })
            tile.setOnClickListener { shortcut(i) }
            tile.setOnLongClickListener { edit(i); true }
            tile.setOnFocusChangeListener { _, focused -> if (focused && (!split || i > 0)) feature.nextFocusDownId = tile.id }
        }
    }

    fun connect(nav: View, apps: List<View>) {
        appRow = apps
        titles?.nextFocusRightId = feature.id
        titles?.nextFocusDownId = apps.first().id
        feature.nextFocusLeftId = titles?.id ?: feature.id
        controls?.connect(nav)
        feature.nextFocusRightId = feature.id
        feature.nextFocusUpId = nav.id
        pins.forEachIndexed { i, tile ->
            tile.nextFocusUpId = feature.id
            tile.nextFocusLeftId = pins.getOrNull(i - 1)?.id ?: titles?.id ?: tile.id
            tile.nextFocusRightId = pins.getOrNull(i + 1)?.id ?: tile.id
            tile.nextFocusDownId = apps[minOf(3 + 2 * i, apps.lastIndex)].id
        }
        arrange()
    }

    fun rememberApp(app: View) {
        if (app !in appRow) return
        val above = (pins + listOfNotNull(titles, feature, controls?.watch) + controls?.rows.orEmpty()).firstOrNull { it.id == app.nextFocusUpId }
        above?.nextFocusDownId = app.id
    }

    private fun arrange() {
        val full = config.expanded
        backdrop?.let { it.layoutParams = it.layoutParams.apply { height = if (full) -1 else px(502) } }
        feature.layoutParams = feature.layoutParams.apply { height = if (full) -1 else px(if (controls != null) 551 else 447) }
        strip.visibility = if (full) GONE else VISIBLE
        pins.forEachIndexed { i, tile ->
            tile.visibility = strip.visibility
            tile.layoutParams = (tile.layoutParams as LinearLayout.LayoutParams).apply {
                weight = if (config.wide == i) 1.42f else 1f
            }
        }
        controls?.let { it.arrange(config, appRow); return }
        if (appRow.isEmpty()) return
        feature.nextFocusDownId = if (full) appRow[minOf(4, appRow.lastIndex)].id else pins.first().id
        appRow.forEachIndexed { i, app ->
            app.nextFocusUpId = when {
                i < 3 -> checkNotNull(titles).id
                full -> feature.id
                else -> pins[minOf(2, (i - 3) / 2)].id
            }
        }
    }

    fun bind(home: HomeContent, apps: List<AppEntry>, saved: List<Program>, installed: Set<String>, hasSports: Boolean,
             prefs: DeskPins, selection: String?, spoilers: Boolean) {
        if (config != prefs) { config = prefs; arrange() }
        protect = spoilers
        history = AfterHoursModel.queue(home)
        queueKeys = history.map(AfterHoursModel::key)
        heading = if (AfterHoursModel.isDiscovery(home)) "Suggestions" else "Continue watching"
        val old = if (controls != null) -1 else selection?.let(queueKeys::indexOf) ?: -1
        choose(old.coerceAtLeast(0), manual = old >= 0)
        controls?.let { split ->
            split.bind(history, heading, current?.let(isSaved) == true)
            rowScenes.forEachIndexed { i, scene ->
                val item = history.getOrNull(i + 1)
                val tile = split.rows[i]
                tile.setProgram(item)
                scene.bind(item?.title.orEmpty(), null, null, item?.let { artwork("next-$i", it) }.orEmpty(), null, null)
                val details = SplitModel.details(item)
                tile.contentDescription = listOfNotNull(item?.title, details.source, details.code,
                    details.remaining).filter(String::isNotBlank).joinToString(", ")
            }
            split.arrange(config, appRow)
        }

        val choices = linkedMapOf<String, Destination>()
        val blocked = home.hiddenHeroTitles + home.hiddenWatchingTitles
        val defaultKeys = mutableListOf<String>()
        val seen = hashSetOf<Pair<String, String>>()
        val extras = if (home.personalHome) emptyList() else home.suggestions + home.discover
        for (p in home.visibleWatching + saved + extras) {
            if (p.title.isBlank() || p.packageName !in installed || p.titleKey in blocked ||
                !seen.add(p.packageName to p.titleKey)) continue
            val key = AfterHoursModel.key(p)
            choices[key] = Destination(p.title, show = p)
            if (defaultKeys.isEmpty() && key !in queueKeys) defaultKeys.add(key)
        }
        if (hasSports) {
            choices[SPORTS] = Destination("Live sports", scene = 1)
            defaultKeys.add(SPORTS)
        }
        val applications = apps.map { app ->
            val key = "app:" + app.key
            val gaming = app.packageName == "com.limelight"
            choices[key] = Destination(if (gaming) "Gaming PC" else app.label, app = app, scene = if (gaming) 0 else null)
            if (gaming) defaultKeys.add(key)
            key
        }
        targets = choices
        defaults = defaultKeys + applications + choices.keys
        resolved = config.resolve(choices.keys, defaults)
        bindPins()
    }

    private fun choose(position: Int, manual: Boolean) {
        index = position.coerceIn(0, history.lastIndex.coerceAtLeast(0))
        titles?.bind(history, index, heading)
        val p = current
        selected(p, if (manual) queueKeys.getOrNull(index) else null)
        val action = p?.let(AfterHoursModel::action) ?: "Library"
        if (controls != null) feature.setProgram(p)
        val caption = when {
            p == null -> "Your apps"
            controls != null -> p.title
            panorama -> AfterHoursModel.panoramaCaption(p, protect)
            else -> AfterHoursModel.caption(p, protect)
        }
        scenes.first().bind(caption, action, null, p?.let { artwork("feature", it) } ?: sheet, null, if (p == null) 2 else null)
        val info = if (controls != null) SplitModel.details(p) else null
        featureDescription = listOfNotNull(p?.title, caption, info?.source, info?.code, info?.remaining, action).filter(String::isNotBlank).distinct().joinToString(", ")
        feature.contentDescription = featureDescription
        updateEndTime()
    }

    private var featureDescription = ""

    fun updateEndTime() {
        if ((!panorama && controls == null) || disposed) return
        val end = current?.let { AfterHoursModel.endTime(it, System.currentTimeMillis()) }
        val text = end?.let { android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(it)) }
        feature.setFinish(text?.let { if (controls != null) "Ends $it" else "ENDS $it" }.orEmpty())
        val description = if (text == null) featureDescription else "$featureDescription, ends $text"
        if (feature.contentDescription != description) feature.contentDescription = description
    }

    fun resetSelection() = choose(0, manual = false)

    private fun destination(i: Int) = resolved[i]?.let { targets[it] }

    private fun bindPins() {
        for (i in pins.indices) {
            val d = destination(i)
            if (panorama || controls != null) pins[i].pinIcon(when {
                d?.show != null -> R.drawable.ic_pin_show
                d?.scene == 1 -> R.drawable.ic_pin_live
                d?.scene == 0 -> R.drawable.ic_pin_game
                else -> R.drawable.ic_pin_app
            })
            val url = if (d?.scene != null) sheet else d?.show?.let { artwork("next-$i", it) }.orEmpty()
            scenes[i + 1].bind(d?.label ?: "Choose shortcut", null, i + 1, url, d?.app, d?.scene)
            pins[i].contentDescription = "Shortcut " + (i + 1) + ", " + (d?.label ?: "Choose shortcut") +
                ". Hold OK to edit."
        }
    }

    fun shortcut(i: Int) {
        if (disposed || i !in pins.indices) return
        if (config.expanded) applyChange(config.copy(expanded = false), i)
        val target = destination(i)
        when {
            target?.show != null -> play(target.show)
            target?.app != null -> launch(target.app)
            resolved[i] == SPORTS -> sports()
            else -> edit(i)
        }
    }

    private fun applyChange(next: DeskPins, focus: Int? = null) {
        if (disposed || !save(next)) return
        val expanding = next.expanded && !config.expanded
        config = next
        resolved = next.resolve(targets.keys, defaults)
        if (expanding) feature.requestFocusFromTouch()
        arrange()
        bindPins()
        if (!next.expanded && focus != null) pins[focus].requestFocusFromTouch()
        post { loadVisible() }
    }

    private var defaults = emptyList<String>()

    fun edit(i: Int? = null) {
        if (disposed) return
        val actions = mutableListOf<Pair<String, () -> Unit>>()
        if (i == null) {
            actions += (if (config.expanded) "Show Director’s Desk" else "Expand After Hours") to {
                applyChange(config.copy(expanded = !config.expanded))
            }
            pins.indices.forEach { n ->
                actions += ("Shortcut " + (n + 1) + " · " + (destination(n)?.label ?: "Choose")) to { edit(n) }
            }
            actions += "Reset shortcuts and widths" to { applyChange(DeskPins()) }
        } else {
            actions += "Replace shortcut" to { chooseShortcut(i) }
            actions += (if (config.wide == i) "Return to equal widths" else "Make this shortcut wider") to {
                applyChange(config.copy(wide = if (config.wide == i) null else i, expanded = false), i)
            }
            if (i > 0) actions += "Move left" to { applyChange(config.swap(i, i - 1, resolved), i - 1) }
            if (i < 2) actions += "Move right" to { applyChange(config.swap(i, i + 1, resolved), i + 1) }
            if (config.slots[i] != null) actions += "Use automatic shortcut" to {
                applyChange(config.replace(i, null), i)
            }
            actions += "Home layout" to { edit() }
        }
        actions += "Done" to { }
        menu("Director’s Desk", actions)
    }

    private fun chooseShortcut(i: Int) {
        val categories = mutableListOf<Pair<String, () -> Unit>>()
        fun pick(key: String) {
            if (key in targets) applyChange(config.replace(i, key, resolved).copy(expanded = false), i)
        }
        fun group(label: String, apps: Boolean) {
            val matches = targets.filterValues { if (apps) it.app != null else it.show != null }
            if (matches.isNotEmpty()) categories += label to {
                menu(label, matches.map { (key, item) ->
                    val service = item.show?.app.orEmpty()
                    (if (service.isEmpty()) item.label else item.label + " · " + service) to { pick(key) }
                })
            }
        }
        group("Your apps", true)
        group("Shows and movies", false)
        if (SPORTS in targets) categories += "Live sports" to { pick(SPORTS) }
        categories += "Back" to { edit(i) }
        menu("Replace shortcut", categories)
    }

    fun visibleApps(): Set<String> = if (config.expanded || !strip.getGlobalVisibleRect(Rect())) emptySet()
        else pins.indices.mapNotNull { destination(it)?.app?.key }.toSet()
    fun onIcon(entry: AppEntry) {
        if (!config.expanded && pins.indices.any { destination(it)?.app === entry }) bindPins()
    }

    fun loadVisible() { if (!disposed) scenes.forEach { it.load() } }
    fun pause() = scenes.forEach { it.cancel() }
    fun retain(budget: HomeArtBudget<Bitmap>) = scenes.forEach { it.offer(budget) }
    fun trim(all: Boolean, keep: Set<Bitmap> = emptySet()) = scenes.forEach {
        if (all || !it.shown()) it.trim(keep)
    }
    fun discard() { disposed = true; trim(true) }

    /** Invalidate callbacks when a fast D-pad move supersedes an in-flight decode. */
    private inner class Scene(private val tile: AfterHoursTile, private val thumbnail: Boolean = false) {
        private var url = ""
        private var picture: Bitmap? = null
        private var ticket: ArtworkLoader.Ticket? = null
        private var request = ArtworkRequest()
        private var version = 0
        fun shown() = tile.isShown && tile.getGlobalVisibleRect(Rect())
        init {
            tile.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (url != sheet && (or > ol && ob > ot) && (r - l != or - ol || b - t != ob - ot)) {
                    clear()
                    load()
                }
            }
        }
        fun offer(budget: HomeArtBudget<Bitmap>) {
            if (!shown()) return
            picture?.takeUnless { it.isRecycled }?.let { budget.offer(it, it.allocationByteCount) }
            tile.offerMark(budget)
        }
        fun trim(keep: Set<Bitmap>) {
            tile.keepMark(keep)
            if (picture !in keep) clear()
        }
        fun bind(title: String, action: String?, number: Int?, source: String, app: AppEntry?, scene: Int?) {
            if (source != url) {
                clear()
                request = ArtworkRequest()
                url = source
            }
            tile.bind(title, action, number, picture, app?.bitmap?.takeIf { scene == null }, scene)
            if (windowVisibility == VISIBLE) load()
        }
        fun cancel() { version++; ticket?.cancel(); ticket = null; request.cancel() }
        fun clear() { cancel(); picture = null; tile.setArtwork(null) }
        fun load() {
            if (disposed || url.isEmpty() || picture != null || !shown() || !request.begin(SystemClock.uptimeMillis())) return
            val revision = ++version
            val width = when { url == sheet -> 800; thumbnail -> px(192); else -> tile.width }
            val height = if (url == sheet) 450 else tile.height
            ticket = loader.load(url, width, height, prefetch = false) { image ->
                if (!disposed && revision == version) {
                    ticket = null
                    request.complete(image != null, SystemClock.uptimeMillis())
                    if (image != null && shown()) { picture = image; tile.setArtwork(image) }
                    if (image == null) retry()
                }
            }
        }
    }

    private companion object { const val SPORTS = "shortcut:sports" }
}
