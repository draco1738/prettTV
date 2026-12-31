package fi.jommi.rivi

import java.security.MessageDigest
import java.util.Locale

/** A projection of the current, privacy-filtered Home snapshot. Never cache titles across modes. */
internal object AfterHoursModel {
    private const val LIMIT = 5
    private val spaces = Regex("""\s+""")
    private val episode = Regex("""\bS\d{1,4}\s*E\d{1,5}\b""", RegexOption.IGNORE_CASE)
    private val timeLeft = Regex("""(?:\d+ min|Less than a minute) left""", RegexOption.IGNORE_CASE)
    private fun normalized(text: String) = text.trim().replace(spaces, " ").lowercase(Locale.ROOT)

    private class Selection(private val home: HomeContent) {
        private val blocked = (home.hiddenHeroTitles + home.hiddenWatchingTitles).mapTo(hashSetOf(), ::normalized)
        private val allowSuggestions = !home.personalHome && home.viewingHistoryMode == ViewingHistoryMode.COMBINED

        private fun visible(p: Program) = p.title.isNotBlank() && p.packageName.isNotBlank() &&
            !p.liveSports && !p.id.startsWith("episode-alert:") && normalized(p.title) !in blocked

        private fun recent(p: Program) = !p.catalog && visible(p) &&
            (p.watchingSource || p.engagedAt > 0 || p.resume)

        fun isDiscovery() = allowSuggestions && home.watching.none(::recent) && home.suggestions.any(::visible)

        fun queue(): List<Program> {
            val watching = home.watching.filter(::recent)
            val rows = when {
                watching.isNotEmpty() -> ContentPolicy.chronological(watching).asSequence()
                !allowSuggestions -> return emptyList()
                else -> home.suggestions.asSequence().filter(::visible)
            }
            // Keep the newest original destination, even when multiple apps publish one show.
            return rows.distinctBy { normalized(it.title) }.take(LIMIT).toList()
        }
    }

    fun queue(content: HomeContent): List<Program> = Selection(content).queue()
    fun isDiscovery(content: HomeContent): Boolean = Selection(content).isDiscovery()

    /** Episode IDs, links, playback positions and provider display names change between refreshes. */
    fun key(p: Program): String {
        val identity = p.packageName + "\u0000" + p.titleKey
        val hash = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        val hex = "0123456789abcdef"
        return buildString(69) {
            append("show:")
            for (byte in hash) {
                append(hex[(byte.toInt() and 255) ushr 4])
                append(hex[byte.toInt() and 15])
            }
        }
    }

    /** Ignore a metadata/artwork refresh while browsing. New viewing evidence wins. */
    fun moreRecent(before: HomeContent, after: HomeContent): Boolean {
        val next = queue(after).firstOrNull() ?: return false
        return !next.catalog && next.engagedAt > (queue(before).firstOrNull()?.engagedAt ?: 0L)
    }

    fun action(p: Program): String = when {
        ProgramPresentation.from(p).canResume -> "Resume"
        p.app.isBlank() -> "Open app"
        else -> "Open " + p.app.trim()
    }

    fun episodeLabel(p: Program): String {
        if (p.mediaType == "movie") return ""
        val code = ProgramPresentation.from(p).compactMetadata.split(" · ")
            .firstOrNull { episode.matches(it) } ?: return ""
        return code.uppercase(Locale.ROOT).replace(spaces, "").replace("E", " E")
    }

    fun endTime(p: Program, now: Long): Long? {
        if (!p.resume || p.liveSports || now < 0L) return null
        val remaining = p.duration - p.position
        if (remaining !in 1L..86_400_000L || remaining > Long.MAX_VALUE - now) return null
        return now + remaining
    }

    fun panoramaCaption(p: Program, spoilers: Boolean): String {
        val value = caption(p, spoilers)
        // The queue already carries the service, episode or year. Reserve the
        // picture for a distinct episode name or other supplied fact.
        return value.split(" · ").filterNot {
            episode.matches(it) || normalized(it) == normalized(p.app) ||
                (p.releaseYear > 0 && it == p.releaseYear.toString())
        }.joinToString(" · ")
    }

    fun caption(p: Program, spoilers: Boolean): String {
        val safe = SpoilerPolicy.display(p, spoilers)
        val presentation = ProgramPresentation.from(safe)
        val title = safe.titleKey
        val provider = presentation.source.trim().replace(spaces, " ").takeUnless { normalized(it) == title }.orEmpty()
        // Playback time already appears next to the title. Never promote a synopsis into a caption.
        val excluded = setOf("", title, normalized(provider), normalized(p.summary), "spoilers hidden")
        val fields = presentation.compactMetadata.split(" · ").map { it.trim().replace(spaces, " ") }
            .filter { normalized(it) !in excluded && !timeLeft.matches(it) }
        val code = fields.firstNotNullOfOrNull { episode.matchEntire(it)?.value }
            ?.takeUnless { safe.mediaType == "movie" }
        val fact = fields.firstOrNull { !episode.containsMatchIn(it) && it.length <= 80 }
        val year = safe.releaseYear.takeIf { it in 1900..2200 }?.toString()
        val genre = safe.genres.split(',', '|', ';', '/').firstOrNull()?.trim()
            ?.takeIf { it.length <= 40 && normalized(it) !in excluded }
        return listOfNotNull(code ?: year?.takeUnless { it == title }, fact ?: genre?.takeIf { code == null })
            .distinctBy(::normalized).joinToString(" · ").ifBlank { provider }
    }
}
