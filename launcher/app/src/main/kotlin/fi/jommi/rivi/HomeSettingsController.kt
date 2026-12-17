package fi.jommi.rivi

import android.app.Activity
import android.app.AlertDialog

/** One D-pad dialog stack, with the same stale-action checks for settings and nested menus. */
internal class HomeSettingsController(
    private val host: Activity,
    private val dialogs: MutableSet<AlertDialog>,
    private val departed: () -> Boolean,
) {
    fun track(dialog: AlertDialog) {
        dialogs.removeAll { !it.isShowing }
        dialogs.add(dialog)
        AppReadability.styleDialog(dialog)
    }

    fun dismissAll() {
        dialogs.toList().forEach { it.dismiss() }
        dialogs.clear()
    }

    fun groups(items: List<Pair<String, () -> Unit>>, back: () -> Unit) {
        val top = items.filter { it.first.startsWith("Undo ·") }.toMutableList()
        SettingsGroups.names.forEach { group ->
            val entries = items.filter { SettingsGroups.group(it.first) == group }
            if (entries.isNotEmpty()) top += group to { show(group, entries, back) }
        }
        items.singleOrNull { it.first == "Return to stock Google TV" }?.let { top.add(it) }
        show("Settings", top)
    }

    fun show(title: String, items: List<Pair<String, () -> Unit>>, back: (() -> Unit)? = null) {
        val generation = SettingsBackupGuard.generation
        val mode = HomeModes.generation(host)
        var action: (() -> Unit)? = null
        val builder = AlertDialog.Builder(host).setTitle(title)
            .setItems(items.map { it.first }.toTypedArray()) { _, index -> action = items[index].second }
        if (back != null) builder.setNegativeButton("Back") { _, _ -> action = back }
        else builder.setNegativeButton("Close", null)
        val panel = builder.create()
        if (back != null) panel.setOnCancelListener { action = back }
        panel.setOnDismissListener {
            if (!host.isFinishing && !host.isDestroyed && !departed() && !SettingsBackupGuard.busy &&
                generation == SettingsBackupGuard.generation && mode == HomeModes.generation(host)) action?.invoke()
        }
        panel.show()
        track(panel)
    }
}
