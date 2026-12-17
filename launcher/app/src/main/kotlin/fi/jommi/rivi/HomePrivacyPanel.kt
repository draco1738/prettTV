package fi.jommi.rivi

import android.app.Activity
import android.app.AlertDialog
import android.widget.Toast

/** Device-local viewing controls. The owning activity replaces its view tree at a privacy boundary. */
internal class HomePrivacyPanel(
    private val activity: Activity,
    private val personal: PersonalizationStore,
    private val choose: (String, List<Pair<String, () -> Unit>>) -> Unit,
    private val display: (AlertDialog) -> Unit,
    private val onChange: () -> Unit,
    private val onGuest: (Boolean) -> Unit,
) {
    fun guest() {
        val leave = HomeModes.guest(activity)
        val prompt = AlertDialog.Builder(activity)
            .setTitle(if (leave) "Return to your Home?" else "Start Guest mode?")
            .setMessage(if (leave) "Your personal rows will be visible again. prettTV will resume tracking supported playback."
                else "Guests see the app library. prettTV hides your shows, searches and recent apps and pauses local history until you leave Guest mode. Streaming apps can still save activity to their accounts.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton(if (leave) "End Guest mode" else "Start Guest mode") { _, _ -> onGuest(!leave) }
            .show()
        display(prompt)
    }

    fun personalHome() {
        val enabled = personal.personalHomeEnabled()
        val prompt = AlertDialog.Builder(activity)
            .setTitle("Personal Home")
            .setMessage("Use playback seen on this TV and titles you mark as yours to filter Continue watching. Hold OK on a title and choose More options to mark it. Shared accounts do not identify who watched. This TV only still requires local playback.")
            .setPositiveButton(if (enabled) "Turn off" else "Turn on") { _, _ ->
                changed(personal.setPersonalHomeEnabled(!enabled))
            }
            .setNeutralButton("Review exclusions") { _, _ -> exclusions() }
            .setNegativeButton("Cancel", null).show()
        display(prompt)
    }

    fun mark(p: Program) {
        val current = personal.ownership(p)
        choose(p.title, listOf(TitleOwnership.MINE to "Mine", TitleOwnership.NOT_MINE to "Not mine",
            TitleOwnership.AUTO to "Use local playback").map { (value, label) ->
            (if (current == value) "$label · current" else label) to {
                if (value != current) changed(personal.setOwnership(p, value))
            }
        })
    }

    private fun exclusions() {
        val items = personal.excludedTitles()
        if (items.isEmpty()) {
            Toast.makeText(activity, "No titles marked Not mine", Toast.LENGTH_SHORT).show()
            return
        }
        choose("Restore a title to automatic matching", items.map { (key, name) ->
            name to { changed(personal.resetOwnership(key)) }
        })
    }

    private fun changed(ok: Boolean) {
        if (ok) onChange()
        else Toast.makeText(activity, personal.lastError ?: "Could not save that change", Toast.LENGTH_SHORT).show()
    }
}
