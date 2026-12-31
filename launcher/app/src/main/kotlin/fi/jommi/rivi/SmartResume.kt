package fi.jommi.rivi

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast

/** Short-lived snapshot created when a title is selected, never during card binding. */
internal class SmartResume(
    private val activity: Activity,
    selected: Program,
    content: HomeContent,
    watchlist: List<Program>,
    apps: List<AppEntry>,
    private val launchApp: (AppEntry) -> Unit,
    private val onDirectLaunch: (AppEntry) -> Unit = {},
    private val route: (AppEntry, () -> Unit) -> Unit = { _, open -> open() },
) {
    private val epoch = SettingsBackupGuard.generation
    private val mode = HomeModes.generation(activity)
    private val paused = HomeModes.paused(activity)
    private val installed = apps.filterNot { it.packageName == activity.packageName }.associateBy { it.packageName }
    private val alert = if (paused) null else content.newEpisodes.firstOrNull { "episode-alert:" + it.id == selected.id }
    private val target = alert?.program ?: selected
    private val options = ResumePolicy.choices(
        target, if (paused) HomeContent() else content, if (paused) emptyList() else watchlist,
        installed.keys, alert?.let { it.season to it.number },
    )
    private val preferences by lazy { activity.getSharedPreferences("prett-title-services", Context.MODE_PRIVATE) }
    private val key by lazy { ResumePolicy.preferenceKey(target) }
    private val preferred = if (paused || target.liveSports) null else preferences.getString(key, null)

    fun open() {
        if (!active()) return
        val best = ResumePolicy.default(target, options, preferred)
        if (best != null) open(best)
        else unavailable()
    }

    /** Selecting a service once does not silently change future playback. */
    fun actions(): List<Pair<String, () -> Unit>> = buildList {
        if (!active()) return@buildList
        for (option in options) {
            val name = installed.getValue(option.program.packageName).label
            val label = when {
                !option.verifiedTitle -> "Open $name · possible title match"
                option.data == null -> "Open $name · find title in app"
                option.episode != null -> "Open S" + option.episode.first + " E" + option.episode.second + " in " + name
                else -> "Open $name"
            }
            add(label to { open(option) })
        }
        if (options.isEmpty()) add("No streaming app available" to { unavailable() })
        if (paused || target.liveSports) return@buildList
        val eligible = options.filter { it.verifiedTitle }
        if (eligible.size > 1) for (option in eligible) {
            val pkg = option.program.packageName
            val name = installed.getValue(pkg).label
            if (pkg != preferred) add("Prefer $name for this title" to { save(pkg) })
        }
        if (preferred != null) {
            val label = installed[preferred]?.label?.let { " · $it preferred" }.orEmpty()
            add("Use automatic choice$label" to { save(null) })
        }
    }

    private fun active() = !activity.isFinishing && !activity.isDestroyed &&
        !SettingsBackupGuard.busy && !SettingsBackupGuard.recoveryRequired &&
        SettingsBackupGuard.generation == epoch && HomeModes.generation(activity) == mode &&
        !HomeModes.safe(activity)

    private fun open(option: ResumeChoice) {
        if (!active()) return
        val app = installed[option.program.packageName] ?: return unavailable()
        route(app) {
            if (active()) {
                val data = option.data
                if (data != null && dispatch(app, data)) onDirectLaunch(app)
                else {
                    message("Find " + target.title + " in " + app.label)
                    launchApp(app)
                }
            }
        }
    }

    private fun dispatch(app: AppEntry, data: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(data)).setPackage(app.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            val found = activity.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
            if (found == null || found.packageName != app.packageName || !found.enabled || !found.exported) return false
            activity.startActivity(intent)
            true
        } catch (_: RuntimeException) {
            // Uninstalled, blocked or changed between lookup and launch. Use the ordinary app tile.
            false
        }
    }

    private fun save(pkg: String?) {
        if (paused || !active()) return
        val saved = SettingsBackupGuard.writeResult(false, epoch) {
            synchronized(HomeModes) {
                if (!active() || HomeModes.paused(activity)) return@synchronized false
                val order = preferences.getString("order", "").orEmpty().lines().filter { it.isNotEmpty() && it != key }
                val next = if (pkg != null) listOf(key) + order else order
                val edit = preferences.edit()
                if (pkg == null) edit.remove(key) else edit.putString(key, pkg)
                next.drop(128).forEach { edit.remove(it) }
                edit.putString("order", next.take(128).joinToString("\n")).apply()
                true
            }
        }
        if (saved) message(if (pkg == null) "Automatic choice restored" else "Preferred service saved for this title")
    }

    private fun unavailable() = message("No matching streaming app available. Your saved title is kept.")
    private fun message(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
}
