package fi.jommi.rivi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object PlaybackPolicy {
    private val separators=Regex("[^\\p{L}\\p{N}]+")
    private val episode=Regex("""^(?:s\s*\d{1,4}\s*e\s*\d{1,4}|season \d{1,4} episode \d{1,4}|\d{1,4}x\d{1,4})\b""")
    fun normalized(s:String)=s.lowercase(Locale.ROOT).replace(separators," ").trim()
    fun episodeToken(title:String,label:String):String? {
        val t=normalized(title);val l=normalized(label)
        if(t.length<4 || !l.startsWith("$t "))return null
        return episode.find(l.substring(t.length+1))?.value
    }
    fun matches(title:String,label:String):Boolean {
        val t=normalized(title); val l=normalized(label)
        return t.length>=4 && (l==t || episodeToken(title,label)!=null)
    }
    fun baseline(original:Long,firstSeen:Long,stored:Long?):Long=stored ?: original.coerceIn(0,firstSeen)
}

/** Local confirmations and separately observed provider progress; timestamps alone never count. */
class PlaybackHistory internal constructor(private val prefs:android.content.SharedPreferences,
    private val privacy:HomePrivacyGate=HomePrivacyGate(),private val personal:PersonalizationStore?=null) {
    constructor(context:Context):this(context.getSharedPreferences("prett-playback",Context.MODE_PRIVATE),
        HomePrivacyGate(context),PersonalizationStore(context))
    internal val modeGeneration get()=privacy.generation
    companion object { private val historyLock=Any(); private const val MAX_KNOWN=2000 }
    private fun key(p:Program)=p.packageName+"|"+p.titleKey
    /** Read the same title key and timestamps used by merge. Never cross a privacy boundary. */
    internal fun reasonFor(p: Program, localOnly: Boolean, mode: Long): HistoryReason? {
        if (!privacy.allowed(mode)) return null
        val k = key(p)
        fun stamp(name: String) = try { prefs.getLong("$name:$k", 0L) } catch (_: ClassCastException) { 0L }
        val reason = HistoryReason.forItem(p, stamp("played"), if (localOnly) 0 else stamp("providerObserved"),
            if (localOnly) 0 else stamp("baseline"), localOnly, System.currentTimeMillis())
        return reason.takeIf { privacy.allowed(mode) }
    }

    private fun json(p:Program)=JSONObject().put("id",p.id).put("title",p.title).put("detail",p.detail).put("art",p.art)
        .put("pkg",p.packageName).put("app",p.app).put("uri",p.intentUri).put("pos",p.position).put("dur",p.duration).put("type",p.mediaType)
        .put("imdbId",p.imdbId).put("releaseYear",p.releaseYear).put("posterArt",p.posterArt)
    private fun program(j:JSONObject)=Program(j.optString("id"),j.optString("title"),j.optString("detail"),j.optString("art"),j.optString("pkg"),j.optString("app"),
        j.optString("uri"),j.optLong("pos"),j.optLong("dur"),mediaType=j.optString("type"),watchingSource=true,
        imdbId=j.optString("imdbId"),releaseYear=j.optInt("releaseYear"),posterArt=(j.opt("posterArt") as? String).orEmpty())
    private fun known(raw:String?=prefs.getString("known","[]")):Map<String,JSONObject> = try {
        val values=JSONArray(raw)
        (0 until minOf(values.length(),MAX_KNOWN)).mapNotNull { values.optJSONObject(it) }.associateBy { key(program(it)) }
    } catch(_:Exception) { emptyMap() }
    private fun withProgress(p:Program,position:Long,duration:Long,recency:Long):Program {
        val extra=if(duration>position && position>0)" · ${(duration-position)/60_000} min left" else ""
        return p.copy(engagedAt=recency,position=position,duration=duration,
            detail=p.detail.replace(Regex(" · [0-9]+ min left$"),"")+extra)
    }
    private fun compatibleTitle(local:Program,provider:Program)=key(local)==key(provider) &&
        (local.imdbId.isBlank() || provider.imdbId.isBlank() || local.imdbId==provider.imdbId) &&
        (local.releaseYear==0 || provider.releaseYear==0 || local.releaseYear==provider.releaseYear)
    /** Repair old title-only snapshots without importing provider episode/progress evidence. */
    private fun withKnownMediaType(local:Program,provider:Program):Program =
        if(local.mediaType !in setOf("series","movie") && provider.mediaType in setOf("series","movie") && compatibleTitle(local,provider))
            local.copy(mediaType=provider.mediaType) else local
    /** Legacy local positions do not establish the provider's current episode or deep link. */
    private fun localSnapshot(record:JSONObject):Program? {
        val p=program(record);val k=key(p)
        if(prefs.getLong("played:$k",0)<=0 || p.title.isBlank() || p.packageName.isBlank())return null
        val saved=record.optJSONObject("localSnapshot")?.let(::program)?.takeIf { key(it)==k }
        val base=saved ?: p.copy(detail=p.app,intentUri="")
        return withProgress(withKnownMediaType(base,p),prefs.getLong("position:$k",0).coerceAtLeast(0),
            prefs.getLong("duration:$k",0).coerceAtLeast(0),prefs.getLong("played:$k",0))
    }
    private fun encodeKnown(records:Map<String,JSONObject>,first:String?=null):String {
        // Compute each rank once, without decoding a program on every sort comparison.
        val ordered=records.map { (key,record) -> record to
            if(key==first)Long.MAX_VALUE else prefs.getLong("played:$key",0) }.sortedByDescending { it.second }
        return JSONArray().also { array -> ordered.take(MAX_KNOWN).forEach { array.put(it.first) } }.toString()
    }
    fun merge(rows:List<Program>,settingsGeneration:Long=SettingsBackupGuard.generation,
        mode:ViewingHistoryMode=ViewingHistoryMode.COMBINED,cachedFeeds:Set<String> = emptySet(),
        modeGeneration:Long=privacy.generation):List<Program> =
        SettingsBackupGuard.writeResult(emptyList(),settingsGeneration) { synchronized(historyLock) {
        if(!privacy.allowed(modeGeneration))return@synchronized emptyList()
        val now=System.currentTimeMillis(); val cutoff=prefs.getLong("baselineCutoff",now)
        val initialImport=!prefs.contains("baselineCutoff")
        val previous=known()
        val choices=personal?.ownershipSnapshot().orEmpty()
        val eligible=privacy.afterPrivateViewing(rows,modeGeneration,cachedFeeds,
            prior={ p -> previous[key(p)]?.takeUnless { it.optBoolean("providerAbsent") }?.let(::program) },
            claimed={ p -> choices[p.titleKey]?.choice==TitleOwnership.MINE })
            .filterNot { choices[it.titleKey]?.choice==TitleOwnership.NOT_MINE }
        fun progressBaseline(record:JSONObject)=program(record.optJSONObject("providerProgressBaseline") ?: record)
        fun cached(p:Program)=p.id.substringBefore(':') in cachedFeeds
        val changed=eligible.filter { p -> !cached(p) && previous[key(p)]?.takeUnless { it.optBoolean("providerAbsent") }
            ?.let { ProviderPlaybackPolicy.changed(program(it),p,progressBaseline(it)) }==true }
        // Keep a repeatable order for simultaneous changes. Metadata-only refreshes must
        // not reshuffle them just because their provider republished rows in a new order.
        val observations=HashMap<String,Long>()
        var last=if(changed.isEmpty())0L else recencyCeiling()
        for(p in ContentPolicy.chronological(changed).asReversed()) {
            val k=key(p)
            // A reported time that advanced with playback and postdates initial import
            // can place a delayed provider update *before* a later local confirmation.
            // Missing, unchanged and invalid clocks fall back to observed change order.
            val previousTime=maxOf(cutoff,prefs.getLong("baseline:$k",0),prefs.getLong("providerObserved:$k",0))
            val at=p.engagedAt.takeIf { it>previousTime && it<=now } ?: ProviderPlaybackPolicy.nextObservedAt(now,last)
            observations[k]=at
            last=maxOf(last,at)
        }
        val edit=prefs.edit().putLong("baselineCutoff",cutoff)
        observations.values.maxOrNull()?.let { edit.putLong("providerLastObserved",maxOf(it,prefs.getLong("providerLastObserved",0))) }
        val records=linkedMapOf<String,JSONObject>()
        val result=eligible.map { incoming ->
            val k=key(incoming); val prior=previous[k]
            // An older offline snapshot cannot move a title, undo its progress or reset
            // its anchor so the next live refresh appears to be another playback event.
            val fromCache=cached(incoming)
            val p=if(fromCache && prior!=null && !prior.optBoolean("providerAbsent"))program(prior) else incoming
            // Keep the latest raw sample and a stable progress anchor, so repeated subsecond
            // publications can accumulate a meaningful change instead of resetting forever.
            val oldAnchor=prior?.takeUnless { it.optBoolean("providerAbsent") }?.let(::progressBaseline)
            val anchor=oldAnchor?.takeIf { k !in observations && ProviderPlaybackPolicy.sameSource(it,p) &&
                (ProviderPlaybackPolicy.validProgress(it) || !ProviderPlaybackPolicy.validProgress(p)) } ?: p
            val record=json(p).put("providerProgressBaseline",json(anchor))
            if(fromCache && prior?.optBoolean("providerAbsent")==true)record.put("providerAbsent",true)
            localSnapshot(prior ?: record)?.let { local -> record.put("localSnapshot",json(withKnownMediaType(local,p))) }
            records[k]=record
            val old=if(prefs.contains("baseline:$k"))prefs.getLong("baseline:$k",0) else null
            val baseline=old ?: ProviderPlaybackPolicy.lateBaseline(p,cutoff,now,initialImport || fromCache) ?:
                PlaybackPolicy.baseline(if(p.engagedAt>now)0 else p.engagedAt,cutoff,null)
            edit.putLong("baseline:$k",baseline)
            val observed=prefs.getLong("played:$k",0)
            val providerObserved=observations[k] ?: prefs.getLong("providerObserved:$k",0)
            if(k in observations)edit.putLong("providerObserved:$k",providerObserved)
            val recency=maxOf(baseline,observed,providerObserved)
            if(observed>0 && observed>=providerObserved) {
                withProgress(p,prefs.getLong("position:$k",p.position),prefs.getLong("duration:$k",p.duration),recency)
            } else p.copy(engagedAt=recency)
        }
        previous.filterKeys { it !in records }.forEach { (k,record) ->
            localSnapshot(record)?.let { local -> records[k]=record.put("localSnapshot",json(local)).put("providerAbsent",true) }
        }
        edit.putString("known",encodeKnown(records))
        if(!privacy.publish(modeGeneration) { edit.apply() })return@synchronized emptyList()
        val selected=if(mode==ViewingHistoryMode.COMBINED)result else records.values.mapNotNull { record ->
            localSnapshot(record)?.let { local ->
                val provider=program(record)
                // Artwork may enrich a matching title; episode text and deep links stay local.
                if(compatibleTitle(local,provider))local.copy(art=provider.art.ifBlank { local.art },posterArt=provider.posterArt.ifBlank { local.posterArt }) else local
            }
        }
        ContentPolicy.chronological(personal?.filterWatching(selected) ?: selected)
    } }
    /** A title association is not episode equivalence, even when session text names an episode. */
    private fun titleOnly(p:Program)=Program(id="local:${key(p)}",title=p.title,detail=p.app,
        art=p.art,packageName=p.packageName,app=p.app,watchingSource=true,posterArt=p.posterArt,mediaType=p.mediaType)

    /** Deliberate user correction: the selected row's metadata and progress are accepted explicitly. */
    fun confirm(p:Program,position:Long=p.position,duration:Long=p.duration,eventAt:Long=System.currentTimeMillis(),
        settingsGeneration:Long=SettingsBackupGuard.generation,modeGeneration:Long=privacy.generation) =
        recordLocal(p,position,duration,eventAt,settingsGeneration,modeGeneration)

    /** Automatic title-only playback. Progress must come from the session, never the matched row. */
    fun observe(p:Program,position:Long,duration:Long=0,eventAt:Long=System.currentTimeMillis(),
        settingsGeneration:Long=SettingsBackupGuard.generation,modeGeneration:Long=privacy.generation) =
        recordLocal(titleOnly(p),position,duration,eventAt,settingsGeneration,modeGeneration)

    private data class Sample(val key:String,val event:Long,val generation:Long,val mode:Long,val known:String)
    private var lastSample:Sample?=null // Protected by historyLock. Invalidated by a new snapshot or restore.
    private fun recordLocal(p:Program,position:Long,duration:Long,eventAt:Long,settingsGeneration:Long,modeGeneration:Long) =
        SettingsBackupGuard.writeResult(false,settingsGeneration) { synchronized(historyLock) {
        if(!privacy.allowed(modeGeneration) || personal?.ownership(p)==TitleOwnership.NOT_MINE)return@synchronized false
        val k=key(p)
        val sample=lastSample
        val continuing=p.id=="local:$k" && sample!=null && sample.key==k && sample.event==eventAt &&
            sample.generation==settingsGeneration && sample.mode==modeGeneration && prefs.getString("known",null)==sample.known &&
            prefs.getLong("event:$k",0)==eventAt
        if(continuing && prefs.getLong("position:$k",0)==position && prefs.getLong("duration:$k",0)==duration)
            return@synchronized true
        val playedAt=ProviderPlaybackPolicy.nextObservedAt(System.currentTimeMillis(),recencyCeiling())
        val edit=prefs.edit().putLong("played:$k",playedAt).putLong("position:$k",position.coerceAtLeast(0))
            .putLong("duration:$k",duration.coerceAtLeast(0)).putLong("event:$k",eventAt.coerceAtLeast(0))
        // localSnapshot() always overlays the current scalar progress. Avoid sorting,
        // encoding and parsing the entire store again for every tick of the same event.
        if(continuing)return@synchronized privacy.publish(modeGeneration) { edit.apply() }
        val records=known().toMutableMap()
        records[k]=(records[k] ?: json(p).put("providerAbsent",true))
            .put("localSnapshot",json(withProgress(p,position.coerceAtLeast(0),duration.coerceAtLeast(0),playedAt)))
        val encoded=encodeKnown(records,k)
        edit.putString("known",encoded)
        if(!privacy.publish(modeGeneration) { edit.apply() })return@synchronized false
        lastSample=if(p.id=="local:$k")Sample(k,eventAt,settingsGeneration,modeGeneration,encoded) else null
        true
    } }
    private fun recencyCeiling()=prefs.all.entries.asSequence().filter {
        it.key=="providerLastObserved" || it.key.startsWith("providerObserved:") || it.key.startsWith("played:") || it.key.startsWith("baseline:")
    }.mapNotNull { it.value as? Long }.maxOrNull()?.coerceAtLeast(0) ?: 0

    /** Worker-only search source. Never read a shared provider row as a local session,
     * never merge or persist a sample, and discard results across either boundary. */
    internal fun searchHistory(modeGeneration:Long,settingsGeneration:Long):List<Program> {
        fun current()=privacy.allowed(modeGeneration) && settingsGeneration==SettingsBackupGuard.generation &&
            !SettingsBackupGuard.busy && !SettingsBackupGuard.recoveryRequired
        if(!current())return emptyList()
        val local=synchronized(historyLock) {
            if(!current())return emptyList()
            known().values.mapNotNull(::localSnapshot)
        }
        val ordered=ContentPolicy.chronological(personal?.filterWatching(local) ?: local)
        return if(current())ordered else emptyList()
    }

    private data class MatchIndex(val raw:String?,val generation:Long,val pkg:String,val titles:Map<String,List<Program>>)
    @Volatile private var index:MatchIndex?=null
    fun match(pkg:String,labels:List<String>):Program? {
        if(labels.isEmpty() || !privacy.allowed() || SettingsBackupGuard.busy || SettingsBackupGuard.recoveryRequired)return null
        val generation=SettingsBackupGuard.generation
        val raw=prefs.getString("known","[]")
        val candidates=index?.takeIf { it.generation==generation && it.pkg==pkg && it.raw==raw } ?:
            MatchIndex(raw,generation,pkg,known(raw).values.asSequence().filter { it.optString("pkg")==pkg }
                .map(::program).groupBy { PlaybackPolicy.normalized(it.title) }).also { index=it }
        val matching=linkedSetOf<Program>()
        for(label in labels) {
            val text=PlaybackPolicy.normalized(label.take(512))
            var end=text.length
            // Count overlapping prefixes as ambiguous even when the longest candidate
            // has an episode suffix. A single match still needs a recognized suffix.
            while(end>=4) {
                candidates.titles[text.substring(0,end)]?.let { matching.addAll(it) }
                if(matching.size>1)return null
                end=text.lastIndexOf(' ',end-1)
            }
        }
        if(matching.size==1 && personal?.ownership(matching.first())!=TitleOwnership.NOT_MINE &&
            labels.any { PlaybackPolicy.matches(matching.first().title,it) })return titleOnly(matching.first())
        // Opening a title is not proof of playback. Missing/ambiguous metadata stays unknown.
        return null
    }
}
