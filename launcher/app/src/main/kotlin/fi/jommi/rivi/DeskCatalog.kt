package fi.jommi.rivi

/** One index per Home stage. Reuse stable IDs, never a previous episode or launch destination. */
internal class DeskCatalog(private val encode: (Program) -> String = AfterHoursModel::key) {
    data class Listing(
        val queue: List<Program>,
        val keys: List<String>,
        val discovery: Boolean,
        val shows: Map<String, Program>,
        val automatic: List<String>,
    )

    private var previous = emptyMap<String, String>()

    fun clear() { previous = emptyMap() }

    fun refresh(home: HomeContent, saved: List<Program>, installed: Set<String>): Listing {
        val selection = AfterHoursModel.Selection(home)
        val queue = selection.queue()
        val keys = HashMap<String, String>()
        fun id(p: Program): String {
            val identity = p.packageName + '\u0000' + p.titleKey
            return keys.getOrPut(identity) { previous[identity] ?: encode(p) }
        }
        val queueKeys = queue.map(::id)
        val shows = linkedMapOf<String, Program>()
        val reservedTitles = queue.mapTo(hashSetOf()) { it.titleKey }
        val automatic = mutableListOf<String>()
        fun include(items: List<Program>) {
            for (p in items) {
                if (p.packageName !in installed || !selection.visible(p)) continue
                val key = id(p)
                val existing = shows.putIfAbsent(key, p)
                if (existing != null) {
                    if (p.watchingSource && p.engagedAt > existing.engagedAt) shows[key] = p
                    continue
                }
                // A second service carrying the same title is still a duplicate on Home.
                // Keep it in the picker so deliberate provider-specific pins keep working.
                if (reservedTitles.add(p.titleKey)) automatic.add(key)
            }
        }
        include(home.watching)
        include(saved)
        if (!home.personalHome) {
            include(home.suggestions)
            include(home.discover)
        }
        previous = keys // Drop hidden or removed identities on this refresh.
        return Listing(queue, queueKeys, selection.isDiscovery(), shows, automatic)
    }
}
