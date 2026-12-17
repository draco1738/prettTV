package fi.jommi.rivi

import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/** One option per installed app. A name-only match is never an automatic destination. */
internal data class ResumeChoice(
    val program: Program,
    val data: String?,
    val verifiedTitle: Boolean,
    val episode: Pair<Int, Int>?,
)

internal object ResumePolicy {
    private val blockedSchemes = setOf(
        "android-app", "android.resource", "blob", "content", "data", "file", "ftp", "intent",
        "javascript", "mailto", "market", "sms", "tel", "vbscript",
    )
    private val scheme = Regex("[A-Za-z][A-Za-z0-9+.-]{0,63}")
    private val stremioDetail = Regex("stremio:///detail/(movie|series)/(tt[0-9]{5,12})")
    private val packageId = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")

    /**
     * Extract just a data URI. Do not deserialize untrusted Android extras or grant flags.
     * A package or component in an Android intent URI may narrow, never change, its owner.
     */
    fun data(program: Program): String? {
        if (program.catalog) {
            if (program.packageName != "com.stremio.one") return null
            val parts = stremioDetail.matchEntire(program.detailUri)?.groupValues ?: return null
            if (program.mediaType != parts[1] || ContentIdentity.key(program) != "imdb:" + parts[1] + ":" + parts[2]) return null
            return program.detailUri
        }
        val raw = program.intentUri
        if (raw.isBlank() || raw.length > 8192 || raw.any { it.isISOControl() || it == '\\' }) return null
        var uri = raw
        if ("#Intent;" in raw) {
            uri = raw.substringBefore("#Intent;")
            val tail = raw.substringAfter("#Intent;")
            if (!tail.endsWith(";end") || '#' in tail) return null
            var dataScheme: String? = null
            for (field in tail.removeSuffix(";end").split(';')) {
                val key = field.substringBefore('=')
                val value = field.substringAfter('=', "")
                when (key) {
                    "scheme" -> {
                        if (dataScheme != null || !scheme.matches(value) || !uri.startsWith("intent:")) return null
                        dataScheme = value
                    }
                    "package" -> if (value != program.packageName) return null
                    "component" -> if ('/' !in value || value.substringBefore('/') != program.packageName) return null
                    "action" -> if (value != "android.intent.action.VIEW") return null
                    "SEL" -> return null
                    // Other fields are intentionally discarded, including categories, flags and extras.
                }
            }
            if (uri.startsWith("intent:")) uri = (dataScheme ?: return null) + ":" + uri.removePrefix("intent:")
        }
        val parsed = runCatching { URI(uri) }.getOrNull() ?: return null
        val protocol = parsed.scheme?.lowercase(Locale.ROOT) ?: return null
        if (!scheme.matches(protocol) || protocol in blockedSchemes || parsed.isOpaque || parsed.userInfo != null) return null
        if (protocol in setOf("http", "https") && parsed.host.isNullOrBlank()) return null
        if (parsed.rawAuthority.isNullOrBlank() && parsed.rawPath.isNullOrBlank()) return null
        return uri
    }

    private enum class Match { DIFFERENT, POSSIBLE, EXACT }

    private fun match(wanted: Program, wantedKey: String, wantedTitle: String, other: Program): Match {
        if (other === wanted) return Match.EXACT
        if (wanted.liveSports || other.liveSports || wanted.title.isBlank() || other.title.isBlank()) return Match.DIFFERENT
        val knownType = wanted.mediaType in setOf("movie", "series") && other.mediaType in setOf("movie", "series")
        if (knownType && wanted.mediaType != other.mediaType) return Match.DIFFERENT
        val knownYear = wanted.releaseYear in 1900..2200 && other.releaseYear in 1900..2200
        if (knownYear && wanted.releaseYear != other.releaseYear) return Match.DIFFERENT
        // Most rows have a different title and no common external identifier. Avoid computing
        // the slower provider identity for every row on the remote's select event.
        val a = wantedKey
        val commonId = (a.startsWith("imdb:") && (other.imdbId.isNotBlank() || other.id.startsWith("cinemeta:"))) ||
            (a.startsWith("tvmaze:") && other.id.startsWith("tvmaze:"))
        if (!commonId && wantedTitle != other.titleKey) return Match.DIFFERENT
        val b = ContentIdentity.key(other)
        if (a.startsWith("imdb:") && b.startsWith("imdb:")) return if (a == b) Match.EXACT else Match.DIFFERENT
        if (a.startsWith("tvmaze:") && b.startsWith("tvmaze:")) return if (a == b) Match.EXACT else Match.DIFFERENT
        if (commonId && wantedTitle != other.titleKey) return Match.DIFFERENT
        return when {
            wanted.packageName == other.packageName || (knownYear && knownType) -> Match.EXACT
            knownType -> Match.POSSIBLE
            else -> Match.DIFFERENT
        }
    }

    /** Explicit choices are stored on this TV only. Never store a title, episode, link or position. */
    fun preferenceKey(p: Program): String {
        val key = ContentIdentity.key(p)
        val identity = when {
            !key.startsWith("provider:") -> key
            p.releaseYear in 1900..2200 -> "edition:" + p.mediaType + ":" + p.releaseYear + ":" + p.titleKey
            else -> key
        }
        return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }

    fun choices(
        selected: Program,
        content: HomeContent,
        watchlist: List<Program>,
        installed: Set<String>,
        alertEpisode: Pair<Int, Int>? = null,
    ): List<ResumeChoice> {
        val requested = alertEpisode ?: ProviderPlaybackPolicy.episode(selected)
        val wantedKey = ContentIdentity.key(selected)
        val wantedTitle = selected.titleKey
        val watching = content.visibleWatching
        val all = sequenceOf(
            listOf(selected), watching, content.suggestions, content.discover,
            content.trending, content.newReleases, watchlist,
        ).flatten()
        val ranked = all.mapNotNull { p ->
            if (p.packageName !in installed || !packageId.matches(p.packageName)) return@mapNotNull null
            val match = match(selected, wantedKey, wantedTitle, p)
            if (match == Match.DIFFERENT) return@mapNotNull null
            val episode = ProviderPlaybackPolicy.episode(p)
            // A followed show's saved provider URL may still point to an earlier episode.
            // Never assume a generic provider link is the requested episode either.
            val compatible = when {
                requested != null -> episode == requested
                episode == null -> true
                else -> p.watchingSource && p in watching && !selected.id.startsWith("local:")
            }
            ResumeChoice(p, if (compatible) data(p) else null, match == Match.EXACT, episode.takeIf { compatible })
        }.sortedWith(
            compareByDescending<ResumeChoice> { it.verifiedTitle }
                .thenByDescending { it.data != null }
                .thenByDescending { it.program.resume }
                .thenByDescending { it.program.engagedAt }
                .thenByDescending { it.program === selected },
        ).distinctBy { it.program.packageName }
        return ranked.sortedByDescending { it.program.packageName == selected.packageName }.toList()
    }

    fun default(selected: Program, options: List<ResumeChoice>, preferred: String?): ResumeChoice? {
        val trusted = options.filter { it.verifiedTitle }
        val original = trusted.firstOrNull { it.program.packageName == selected.packageName }
        val preference = trusted.firstOrNull { it.program.packageName == preferred }
        // An exact episode or a provider's in-progress item beats a generic title link.
        fun resume(choice: ResumeChoice) = choice.data != null && (choice.episode != null || choice.program.resume)
        return preference?.takeIf(::resume) ?: original?.takeIf(::resume) ?: trusted.firstOrNull(::resume)
            ?: preference?.takeIf { it.data != null } ?: original?.takeIf { it.data != null }
            ?: trusted.firstOrNull { it.data != null } ?: preference ?: original ?: trusted.firstOrNull()
    }
}
