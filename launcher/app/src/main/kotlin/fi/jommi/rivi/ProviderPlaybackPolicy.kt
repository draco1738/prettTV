package fi.jommi.rivi

import kotlin.math.abs

/** Changed provider viewing state is separate from a confirmed local playback event. */
internal object ProviderPlaybackPolicy {
    private val episodePattern=Regex("^S([0-9]{1,4}) E([0-9]{1,4})$")
    private val continueChannel=Regex("""\b(?:continue watching|continue playing|resume(?: watching| playback)?|keep watching)\b""",RegexOption.IGNORE_CASE)

    /** "Worth watching", previews and Watch Next's unplayed NEW/NEXT entries are
     * recommendations. A channel name alone must not turn them into viewing history. */
    fun viewingRow(table:String,watchNextType:Long,channel:String,position:Long,duration:Long):Boolean {
        val crediblePosition=position>=15_000 && (duration<=0 || (duration>=180_000 && position<=duration))
        return when(table) {
            "watch_next_program" -> watchNextType==0L || (watchNextType in 1L..2L && crediblePosition)
            "preview_program" -> crediblePosition || continueChannel.containsMatchIn(channel)
            else -> false
        }
    }
    fun episode(program:Program):Pair<Int,Int>? {
        val prefix="${program.app} · "
        if(!program.detail.startsWith(prefix))return null
        val token=program.detail.removePrefix(prefix).substringBefore(" · ")
        val match=episodePattern.matchEntire(token) ?: return null
        return match.groupValues[1].toInt() to match.groupValues[2].toInt()
    }
    fun validProgress(p:Program)=p.watchingSource && !p.catalog && !p.liveSports &&
        p.position>=15_000 && p.duration>=180_000 && p.position<=p.duration

    /** A service can publish the same show in two tables with different progress. Never
     * compare one feed's position with the other, even if their package and title match. */
    private fun feed(p:Program)=when {
        p.id.startsWith("watch_next_program:") -> "watch_next_program"
        p.id.startsWith("preview_program:") -> "preview_program"
        else -> ""
    }
    fun sameSource(a:Program,b:Program)=a.packageName==b.packageName && a.titleKey==b.titleKey && feed(a)==feed(b) &&
        (a.imdbId.isBlank() || b.imdbId.isBlank() || a.imdbId==b.imdbId) &&
        (a.releaseYear==0 || b.releaseYear==0 || a.releaseYear==b.releaseYear)

    /** Prefer usable evidence to a timestamp-only duplicate, then Android's Watch Next
     * over mirrored preview channels. Keep the newest publication within each tier. */
    fun candidates(rows:List<Program>,available:Set<String>,excluded:Set<String>):List<Program> {
        val selected=linkedMapOf<String,Program>()
        fun rank(p:Program)=(if(validProgress(p))2 else 0)+(if(p.id.startsWith("watch_next_program:"))1 else 0)
        for(p in rows) {
            if(!p.watchingSource || p.catalog || p.liveSports || p.title.isBlank() ||
                p.packageName !in available || p.packageName in excluded)continue
            val key=p.packageName+"|"+p.titleKey
            val old=selected[key]
            if(old==null || rank(p)>rank(old) || (rank(p)==rank(old) && p.engagedAt>old.engagedAt))selected[key]=p
        }
        return ContentPolicy.chronological(selected.values.toList()).take(2_000)
    }
    fun changed(previous:Program?,current:Program,progressBaseline:Program?=previous):Boolean {
        if(previous==null || progressBaseline==null || !validProgress(current) ||
            !sameSource(previous,current) || !sameSource(progressBaseline,current))return false
        // A corrected duration or an out-of-range placeholder becoming valid is not playback.
        if(!validProgress(progressBaseline) && progressBaseline.position!=0L)return false
        val beforeEpisode=episode(progressBaseline); val afterEpisode=episode(current)
        if(beforeEpisode!=null && afterEpisode!=null && beforeEpisode!=afterEpisode)return true
        return abs(current.position.toDouble()-progressBaseline.position.toDouble())>=1_000
    }
    fun lateBaseline(p:Program,cutoff:Long,now:Long,initialImport:Boolean):Long? =
        if(!initialImport && validProgress(p) && p.engagedAt>cutoff && p.engagedAt<=now)p.engagedAt else null
    fun nextObservedAt(now:Long,lastObserved:Long):Long=maxOf(now.coerceAtLeast(0),
        if(lastObserved==Long.MAX_VALUE)Long.MAX_VALUE else lastObserved.coerceAtLeast(0)+1)
}
