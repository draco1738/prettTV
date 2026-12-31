package fi.jommi.rivi

import java.util.Locale

private val titleSpaces = Regex("""\s+""")
internal fun normalizedTitle(value: String) = value.trim().replace(titleSpaces, " ").lowercase(Locale.ROOT)

/** A published program or a general catalog suggestion; never invented viewing history. */
data class Program(
    val id: String, val title: String, val detail: String, val art: String,
    val packageName: String, val app: String, val intentUri: String = "",
    val position: Long = 0, val duration: Long = 0,
    val catalog: Boolean = false, val sourceUrl: String = "",
    val summary: String = "",
    val watchingSource: Boolean = false, val sourceName: String = "",
    val released: Long = 0, val detailUri: String = "",
    val engagedAt: Long = 0, val mediaType: String = "unknown",val liveSports:Boolean=false,
    val genres:String="",val providerWeight:Long=0,
    val releaseYear:Int=0,val imdbId:String="",
    val posterArt:String="",
) {
    val titleKey: String = normalizedTitle(title)
    val progress: Float get() = if (duration > 0) (position.toDouble() / duration).coerceIn(0.0, 1.0).toFloat() else 0f
    val resume: Boolean get() = !catalog && position > 0 && duration > position
}

data class HomeContent(val watching: List<Program> = emptyList(), val suggestions: List<Program> = emptyList(),
    val trending: List<Program> = emptyList(), val newReleases: List<Program> = emptyList(),
    val hiddenHeroTitles:Set<String> = emptySet(),val hiddenWatchingTitles:Set<String> = emptySet(),val liveSports:List<Program> = emptyList(),
    val games:List<SportsEvent> = emptyList(),val discover:List<Program> = emptyList(),
    val snapshotAt:Long=0,val offline:Boolean=false,val newEpisodes:List<EpisodeAlert> = emptyList(),
    val episodeStatus:String="",val availableTeams:List<SportsTeam> = emptyList(),
    val kickoffReminders:List<SportsEvent> = emptyList(),
    val refreshing:Boolean=false,val refreshFailed:Boolean=false,
    // C-only display hints, never written into Program, playback, launch destinations or saved titles.
    val presentationArtwork:Map<String,PresentationArtwork> = emptyMap(),
    val viewingHistoryMode:ViewingHistoryMode = ViewingHistoryMode.COMBINED,
    // Initial discovery may fill/re-rank until ordinary catalog loading finishes, not artwork.
    val discoverySettled:Boolean = true,
    // Personal Home must never fill an empty personal hero with a shared suggestion.
    val personalHome:Boolean = false) {
    val visibleWatching: List<Program> get() = watching.filter { it.titleKey !in hiddenWatchingTitles }
    val feature: Program? get() = watching.filter { it.titleKey !in hiddenHeroTitles }.maxByOrNull { it.engagedAt }
        ?: if(viewingHistoryMode==ViewingHistoryMode.COMBINED && !personalHome)suggestions.firstOrNull { it.titleKey !in hiddenHeroTitles } else null
}

object ContentPolicy {
    fun discover(candidates:List<Program>,elsewhere:List<Program>,hidden:Set<String> = emptySet(),preferred:List<String> = emptyList()):List<Program> {
        val used=elsewhere.map { it.titleKey }.toSet()
        return prioritize(candidates,preferred).filter { it.title.isNotBlank() && it.packageName !in hidden && it.titleKey !in used }
            .distinctBy { it.titleKey }.take(60)
    }
    fun chronological(rows:List<Program>):List<Program> = rows.sortedByDescending { it.engagedAt.coerceAtLeast(0) }
    fun prioritize(rows:List<Program>,preferred:List<String> = emptyList()):List<Program> = rows.sortedWith(
        compareBy<Program> { it.packageName=="com.stremio.one" }
            .thenByDescending { it.resume }
            .thenBy { preferred.indexOf(it.packageName).let { n -> if(n<0)Int.MAX_VALUE else n } }
            .thenByDescending { it.engagedAt })
    fun recentReleases(rows:List<Program>,now:Long):List<Program> = rows.filter {
        it.released>0 && it.released<=now && now-it.released<=120L*86_400_000
    }.distinctBy { it.id }.sortedByDescending { it.released }.take(60)
    fun clean(rows: List<Program>, hiddenPackages: Set<String> = emptySet()): List<Program> =
        rows.filter { it.title.isNotBlank() && it.packageName !in hiddenPackages }
            .distinctBy { it.packageName + ":" + it.title.trim().lowercase(Locale.ROOT) }.take(60)

    fun combine(watching: List<Program>, previews: List<Program>, catalog: List<Program>, hidden: Set<String>): HomeContent {
        val w = clean(watching, hidden)
        val used = w.map { it.packageName + ":" + it.title.trim().lowercase(Locale.ROOT) }.toSet()
        val suggestions = clean(previews + catalog, hidden).filter { it.packageName + ":" + it.title.trim().lowercase(Locale.ROOT) !in used }
        return HomeContent(w, suggestions)
    }
}

enum class HomeLayout(val label: String) {
    CINEMA("A · Cinema"), QUIET("B · Quiet"), BALANCED("C · Balanced"), DESK("After Hours");

    companion object {
        /** Existing shortcuts use both single-letter and enum names. Unknown launch
         * extras must not silently switch someone away from a saved layout. */
        fun fromIntent(value:String?):HomeLayout?=when(value?.trim()?.uppercase(Locale.ROOT)) {
            "A","CINEMA" -> CINEMA
            "B","QUIET" -> QUIET
            "C","BALANCED" -> BALANCED
            "D","DESK","AFTER HOURS" -> DESK
            else -> null
        }
        fun parse(value:String?):HomeLayout=fromIntent(value) ?: DESK
    }
}
