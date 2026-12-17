package fi.jommi.rivi

import java.text.Normalizer
import java.util.Locale

/** A search snapshot contains only rows Home has already admitted for this viewing mode. */
internal class UnifiedHomeSearch(
    apps: List<AppEntry>,
    history: List<Program>,
    watchlist: List<Program>,
    catalog: List<Program>,
    launch: (AppEntry) -> Unit,
    open: (Program) -> Unit,
) {
    private val index = LocalSearchIndex(
        apps.map { app -> HomeSearchResult(app.key, app.label, "Apps", isApp = true) { launch(app) } },
        history, watchlist, catalog, open,
    )
    fun find(query: String): List<HomeSearchResult> = index.find(query)
}

/**
 * Normalize the bounded Home snapshot once. No provider, network, preference or package lookups
 * happen while typing. Search only public labels, never a synopsis, episode name, URI or intent.
 */
internal class LocalSearchIndex(
    apps: List<HomeSearchResult>,
    history: List<Program>,
    watchlist: List<Program>,
    catalog: List<Program>,
    open: (Program) -> Unit,
) {
    private data class Entry(
        val result: HomeSearchResult,
        val name: String,
        val extra: String = "",
    ) {
        val joined = name.replace(" ", "")

        fun score(query: String, compact: String, words: List<String>): Int = when {
            name == query || joined == compact -> 0
            name.startsWith(query) || joined.startsWith(compact) -> 1
            name.contains(" $query") -> 2
            name.contains(query) || joined.contains(compact) -> 3
            words.all { name.contains(it) } -> 4
            extra.isNotEmpty() && words.all { name.contains(it) || extra.contains(it) } -> 5
            else -> -1
        }
    }

    private val entries = buildList {
        apps.forEach { if (it.label.isNotBlank()) add(Entry(it, normalize(it.label))) }
        fun programs(rows: List<Program>, group: String) {
            rows.forEach { program ->
                val title = program.title.trim()
                if (title.isBlank()) return@forEach
                val year = program.releaseYear.takeIf { it in 1880..2200 }?.toString().orEmpty()
                val label = listOf(title, year, program.app.trim()).filter(String::isNotEmpty).joinToString(" · ")
                val extra = normalize("${program.app} $year ${program.genres}")
                val result = HomeSearchResult(ContentIdentity.key(program), label, group) { open(program) }
                add(Entry(result, normalize(title), extra))
            }
        }
        programs(history, "Viewing history")
        programs(watchlist, "Watchlist")
        programs(catalog, "Catalog")
    }

    fun find(raw: String): List<HomeSearchResult> {
        val query = normalize(raw.take(200))
        if (query.isEmpty()) return emptyList()
        val compact = query.replace(" ", "")
        val words = query.split(' ').distinct()
        // Stable buckets retain app order and playback chronology within each match quality.
        val buckets = Array(6) { ArrayList<HomeSearchResult>() }
        for (entry in entries) {
            val score = entry.score(query, compact, words)
            if (score >= 0) buckets[score].add(entry.result)
        }
        // An exact identity from history wins ties with its saved/catalog copies. Do not merge
        // different editions or sources based on a title alone. A provider query can disambiguate.
        val seen = HashSet<String>()
        val sections = linkedMapOf<String, MutableList<HomeSearchResult>>()
        for (bucket in buckets) for (result in bucket) {
            if (seen.add(result.key)) sections.getOrPut(result.group) { ArrayList() }.add(result)
        }
        return sections.values.flatten()
    }

    private companion object {
        val marks = Regex("\\p{M}+")
        val separators = Regex("[^\\p{L}\\p{N}]+")
        fun normalize(value: String): String {
            val decomposed = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFKD)
            return decomposed.replace(marks, "").replace(separators, " ").trim()
        }
    }
}
