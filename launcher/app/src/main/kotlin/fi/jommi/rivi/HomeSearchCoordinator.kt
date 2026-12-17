package fi.jommi.rivi

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler

/** Everything searchable must still have a destination and pass the current visibility policy. */
internal data class SearchSources(
    val history: List<Program>,
    val watchlist: List<Program>,
    val catalog: List<Program>,
) {
    companion object {
        fun from(
            home: HomeContent,
            local: List<Program>,
            saved: List<Program>,
            installed: Set<String>,
            hidden: Set<String>,
            mode: ViewingHistoryMode,
            protectEpisodes: Boolean,
        ): SearchSources {
            val blocked = hidden + home.hiddenWatchingTitles + home.hiddenHeroTitles
            fun eligible(rows: List<Program>) = rows.asSequence()
                .filter { it.packageName in installed && it.titleKey !in blocked }
                // Text search needs no preview, even for a partially watched episode.
                .map { SpoilerPolicy.display(it, protectEpisodes, includeInProgress = true) }
                .toList()

            // A previously delivered combined snapshot cannot satisfy a local-only search.
            val combined = mode == ViewingHistoryMode.COMBINED && home.viewingHistoryMode == mode
            val history = if (combined) ContentPolicy.chronological(home.watching + local) else local
            val catalog = home.suggestions + home.discover + home.trending + home.newReleases +
                home.newEpisodes.map { it.asProgram() } + home.liveSports
            return SearchSources(eligible(history), eligible(saved), eligible(catalog))
        }
    }
}

/**
 * Apps work immediately. Build a snapshot of local playback, Watchlist and the loaded catalog on
 * Home's existing worker. An obsolete job may finish reading but cannot publish or launch a title.
 */
internal class HomeSearchCoordinator(
    private val activity: Activity,
    private val worker: Handler,
    private val ui: Handler,
    private val apps: () -> List<AppEntry>,
    private val content: () -> HomeContent,
    private val suspended: () -> Boolean,
    private val launch: (AppEntry) -> Unit,
    private val open: (Program) -> Unit,
) {
    private val state = HomeSearchState()
    private val settings by lazy { activity.getSharedPreferences(ViewingHistoryMode.PREFS_NAME, Context.MODE_PRIVATE) }
    private val preferences by lazy { activity.getSharedPreferences(PersonalizationStore.PREFS_NAME, Context.MODE_PRIVATE) }
    private val playback by lazy { PlaybackHistory(activity.applicationContext) }
    private val personal by lazy { PersonalizationStore(activity.applicationContext) }
    private var panel: HomeSearchPanel? = null
    private var pending: Runnable? = null
    private var revision = 0L
    private var observed = false
    private var session = 0L
    private var settingsEpoch = 0L
    private var guest = false
    private val onChange = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (prefs === preferences || key == null || key in visibilityKeys) {
            // Invalidate rendered personal controls as well as any pending background result.
            load(reset = true)
        }
    }

    fun show() {
        if (panel?.isShowing == true || unavailable()) return
        dismiss()
        session = HomeModes.generation(activity)
        settingsEpoch = SettingsBackupGuard.generation
        guest = HomeModes.guest(activity)
        val index = appsIndex(apps())
        val dialog = HomeSearchPanel(activity, state, appsOnly = guest, loading = !guest, find = index::find)
        panel = dialog
        dialog.setOnDismissListener { if (panel === dialog) detach() }
        dialog.show()
        if (!guest) {
            preferences.registerOnSharedPreferenceChangeListener(onChange)
            settings.registerOnSharedPreferenceChangeListener(onChange)
            observed = true
            load(reset = false)
        }
    }

    fun refresh() = load(reset = false)

    private fun unavailable() = activity.isFinishing || activity.isDestroyed || suspended() ||
        SettingsBackupGuard.busy || SettingsBackupGuard.recoveryRequired || HomeModes.safe(activity)

    private fun valid() = !unavailable() && settingsEpoch == SettingsBackupGuard.generation &&
        session == HomeModes.generation(activity) && guest == HomeModes.guest(activity)

    private fun appsIndex(entries: List<AppEntry>) =
        UnifiedHomeSearch(entries, emptyList(), emptyList(), emptyList(), ::launchCurrent) {}

    private fun launchCurrent(entry: AppEntry) {
        if (panel?.isShowing == true && valid()) apps().firstOrNull { it.key == entry.key }?.let(launch)
    }

    private fun load(reset: Boolean) {
        val dialog = panel?.takeIf { it.isShowing } ?: return
        if (!valid()) return clear()
        cancelPending()
        val entries = apps()
        if (guest) {
            dialog.refresh(appsIndex(entries)::find)
            return
        }
        if (reset) dialog.update(appsIndex(entries)::find, loading = true)
        val request = revision
        val modeEpoch = session
        val restoreEpoch = settingsEpoch
        val home = content()
        val mode = ViewingHistoryMode.read(settings)
        val protect = settings.getBoolean("protectEpisodes", true)
        val hidden = settings.getStringSet("hiddenWatchingTitles", null).orEmpty() +
            settings.getStringSet("hiddenHeroTitles", null).orEmpty()
        val packages = entries.mapTo(HashSet()) { it.packageName }
        val task = Runnable {
            val index = try {
                val records = playback.searchHistory(modeEpoch, restoreEpoch)
                val sources = SearchSources.from(personal.filterHome(home), records, personal.watchlist(),
                    packages, hidden, mode, protect)
                UnifiedHomeSearch(entries, sources.history, sources.watchlist, sources.catalog, ::launchCurrent) { program ->
                    if (panel === dialog && dialog.isShowing && valid() && !guest &&
                        apps().any { it.packageName == program.packageName }) open(program)
                }
            } catch (_: Exception) {
                null // App search remains usable when local records are unreadable.
            }
            ui.post {
                if (panel !== dialog || request != revision || !dialog.isShowing) return@post
                pending = null
                if (!valid()) clear()
                else if (index == null) dialog.update(appsIndex(entries)::find, failed = true)
                else dialog.refresh(index::find)
            }
        }
        pending = task
        if (!worker.post(task)) {
            pending = null
            dialog.update(appsIndex(entries)::find, failed = true)
        }
    }

    private fun cancelPending() {
        revision++
        pending?.let(worker::removeCallbacks)
        pending = null
    }

    private fun detach() {
        cancelPending()
        panel = null
        if (observed) {
            preferences.unregisterOnSharedPreferenceChangeListener(onChange)
            settings.unregisterOnSharedPreferenceChangeListener(onChange)
            observed = false
        }
    }

    fun dismiss() {
        val dialog = panel
        detach()
        dialog?.dismiss()
    }

    fun clear() {
        dismiss()
        state.query = ""
        state.selectedKey = null
    }

    private companion object {
        val visibilityKeys = setOf(ViewingHistoryMode.KEY, "protectEpisodes", "hiddenWatchingTitles", "hiddenHeroTitles")
    }
}
