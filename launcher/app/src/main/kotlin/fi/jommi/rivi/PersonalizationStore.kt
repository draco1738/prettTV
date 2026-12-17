package fi.jommi.rivi

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Private, versioned state. Instances share one lock and always re-read current preferences. */
class PersonalizationStore internal constructor(private val prefs:android.content.SharedPreferences,
    private val playback:android.content.SharedPreferences,
    private val privacy:HomePrivacyGate=HomePrivacyGate()) {
    constructor(context:Context):this(context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE),
        context.getSharedPreferences("prett-playback",Context.MODE_PRIVATE),HomePrivacyGate(context))
    companion object {
        const val PREFS_NAME = "prett-personalization"
        private const val STATE_KEY = "state"
        private const val VERSION = 1
        private val stateLock = Any()
        private const val MAX_IMPORT_BYTES = 8 * 1024 * 1024
        const val MAX_FOLLOWED_SHOWS = 100

        /** Strict external-input validation; local reads remain tolerant of damaged records. */
        internal fun validateStateImport(raw: String) {
            require(raw.length <= MAX_IMPORT_BYTES && raw.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_BYTES) { "Personalization exceeds 8 MB" }
            val state = JSONObject(raw)
            val version = state.opt("version") ?: VERSION
            require(version is Int && version in 0..VERSION) { "Unsupported personalization version" }
            fun array(obj: JSONObject, key: String): JSONArray? =
                if (!obj.has(key)) null else (obj.opt(key) as? JSONArray ?: error("Invalid $key list"))
            fun objectValue(obj: JSONObject, key: String): JSONObject? =
                if (!obj.has(key)) null else (obj.opt(key) as? JSONObject ?: error("Invalid $key object"))
            fun strings(items: JSONArray?) {
                if (items != null) repeat(items.length()) { require(items.opt(it) is String) { "Expected text value" } }
            }
            fun number(obj: JSONObject, key: String) {
                if (obj.has(key)) require(obj.opt(key) is Int || obj.opt(key) is Long) { "Invalid $key number" }
            }
            fun program(obj: JSONObject) {
                val textFields = listOf("id","title","detail","art","package","app","intent","sourceUrl","summary","sourceName","detailUri","mediaType","genres","imdbId","posterArt")
                textFields.forEach { if (obj.has(it)) require(obj.opt(it) is String) { "Invalid program $it" } }
                require((obj.opt("title") as? String)?.isNotBlank() == true && (obj.opt("package") as? String)?.isNotBlank() == true) { "Incomplete title" }
                listOf("position","duration","released","engagedAt","providerWeight","releaseYear").forEach { number(obj,it) }
                listOf("catalog","watchingSource","liveSports").forEach { if (obj.has(it)) require(obj.opt(it) is Boolean) { "Invalid program $it" } }
            }
            listOf("watchlist" to "savedAt", "followed" to "followedAt").forEach { (key, time) ->
                array(state,key)?.let { items ->
                    if (key=="followed") require(items.length()<=MAX_FOLLOWED_SHOWS) { "Follow up to 100 shows" }
                    repeat(items.length()) {
                        val item=items.optJSONObject(it) ?: error("Invalid saved title")
                        program(item.optJSONObject("program") ?: error("Missing saved title"))
                        number(item,time)
                    }
                }
            }
            array(state,"dismissed")?.let { items -> repeat(items.length()) {
                val item=items.optJSONObject(it) ?: error("Invalid recommendation feedback")
                require(item.opt("key") is String); strings(array(item,"genres"))
                if (item.has("titleKey")) require(item.opt("titleKey") is String) { "Invalid dismissed title" }
            } }
            objectValue(state,"rows")?.let { rows ->
                strings(array(rows,"order")); strings(array(rows,"hidden"))
                objectValue(rows,"sizes")?.let { sizes -> sizes.keys().forEach { require(sizes.opt(it) is String) } }
                objectValue(rows,"limits")?.let { limits -> limits.keys().forEach { number(limits,it) } }
            }
            strings(array(state,"teams"))
            if (state.has("reminders")) require(state.opt("reminders") is Boolean)
            objectValue(state,"consumed")?.let { consumed -> consumed.keys().forEach { number(consumed,it) } }
            if(state.has("personalHome"))require(state.opt("personalHome") is Boolean) { "Invalid Personal Home setting" }
            objectValue(state,"ownership")?.let { items ->
                items.keys().forEach { key ->
                    val item=items.optJSONObject(key) ?: error("Invalid ownership record")
                    require(key.isNotBlank() && (item.opt("name") as? String)?.isNotBlank()==true &&
                        (item.opt("choice") as? String) in setOf("MINE","NOT_MINE")) { "Invalid title ownership" }
                }
            }
        }
    }

    var onUndoChanged:(()->Unit)?=null
    private val history = UndoHistory(onChanged={ onUndoChanged?.invoke() })
    private var historyGeneration=SettingsBackupGuard.generation
    private var historyModeGeneration=privacy.generation
    private var cachedRaw: String? = null
    private var cachedState: State? = null
    var lastError: String? = null
        private set
    private data class State(
        val saved: List<SavedTitle> = emptyList(),
        val followed: List<FollowedShow> = emptyList(),
        val dismissed: List<DismissedRecommendation> = emptyList(),
        val rows: RowPreferences = RowPreferences(),
        val teams: Set<String> = emptySet(),
        val reminders: Boolean = false,
        val consumed: Map<String, Long> = emptyMap(),
        val personalHome:Boolean=false,
        val ownership:Map<String,OwnershipChoice> = emptyMap(),
    )

    fun personalHomeEnabled()=read().personalHome
    fun setPersonalHomeEnabled(enabled:Boolean):Boolean {
        val change=update { it.copy(personalHome=enabled) } ?: return false
        recordUndo("Personal Home",change.generation) { update { it.copy(personalHome=change.first.personalHome) } }
        return true
    }
    /** Explicit choices follow the normalized title across services. Automatic evidence
     * remains scoped to the exact app and title. Neither action changes viewing order. */
    internal fun ownershipSnapshot()=read().ownership
    fun ownership(p:Program)=ownershipSnapshot()[p.titleKey]?.choice ?: TitleOwnership.AUTO
    fun isMine(p:Program):Boolean {
        if(!privacy.allowed())return false
        return mine(p,ownership(p))
    }
    private fun mine(p:Program,choice:TitleOwnership):Boolean {
        return when(choice) {
            TitleOwnership.MINE -> true
            TitleOwnership.NOT_MINE -> false
            TitleOwnership.AUTO -> try { playback.getLong("played:"+p.packageName+"|"+p.titleKey,0)>0 }
                catch(_:ClassCastException) { false }
        }
    }
    fun setOwnership(p:Program,choice:TitleOwnership):Boolean {
        if(p.titleKey.isBlank())return false
        return setChoice(p.titleKey,if(choice==TitleOwnership.AUTO)null else OwnershipChoice(p.title.trim(),choice))
    }
    fun excludedTitles():List<Pair<String,String>> = read().ownership.filterValues { it.choice==TitleOwnership.NOT_MINE }
        .map { (key,item) -> key to item.name }.sortedBy { it.second.lowercase() }
    fun resetOwnership(key:String)=setChoice(key,null)
    private fun setChoice(key:String,value:OwnershipChoice?):Boolean {
        fun State.withChoice(item:OwnershipChoice?)=copy(ownership=if(item==null)ownership-key else ownership+(key to item))
        val change=update { it.withChoice(value) } ?: return false
        val label=when(value?.choice) {
            TitleOwnership.MINE -> "Mark as mine"
            TitleOwnership.NOT_MINE -> "Mark as not mine"
            else -> "Reset title ownership"
        }
        recordUndo(label,change.generation) { update { it.withChoice(change.first.ownership[key]) } }
        return true
    }
    internal fun filterWatching(rows:List<Program>):List<Program> {
        if(!privacy.allowed())return emptyList()
        val state=read()
        if(!state.personalHome && state.ownership.isEmpty())return rows
        return rows.filter { p ->
            val choice=state.ownership[p.titleKey]?.choice ?: TitleOwnership.AUTO
            if(state.personalHome)mine(p,choice) else choice!=TitleOwnership.NOT_MINE
        }
    }
    /** Also safe on already delivered snapshots. Never reconstruct a hidden or absent row. */
    fun filterHome(content:HomeContent):HomeContent {
        if(!privacy.allowed())return HomeContent(viewingHistoryMode=content.viewingHistoryMode)
        val state=read()
        if(!state.personalHome && state.ownership.isEmpty())return if(content.personalHome)content.copy(personalHome=false) else content
        fun allowed(p:Program)=state.ownership[p.titleKey]?.choice!=TitleOwnership.NOT_MINE
        return content.copy(personalHome=state.personalHome,watching=filterWatching(content.watching),suggestions=content.suggestions.filter(::allowed),
            discover=content.discover.filter(::allowed),trending=content.trending.filter(::allowed),
            newReleases=content.newReleases.filter(::allowed),liveSports=content.liveSports.filter(::allowed),
            newEpisodes=content.newEpisodes.filter { allowed(it.program) })
    }
    fun watchlist(): List<Program> = read().let { state ->
        state.saved.sortedByDescending { it.savedAt }.map { it.program }
            .filterNot { state.ownership[it.titleKey]?.choice==TitleOwnership.NOT_MINE }
    }
    fun isSaved(program: Program) = read().saved.any { it.key == ContentIdentity.key(program) }
    fun followedShows(): List<FollowedShow> = read().let { state ->
        state.followed.sortedByDescending { it.followedAt }
            .filterNot { state.ownership[it.program.titleKey]?.choice==TitleOwnership.NOT_MINE }
    }
    fun isFollowed(program: Program) = read().followed.any { it.key == ContentIdentity.key(program) }
    fun rowPreferences() = read().rows
    fun recommendationFeedback() = PersonalizationPolicy.feedback(read().dismissed)
    /** Migration only: supply raw feed rows before recommendation exclusions are applied. */
    fun rememberDismissedTitles(programs: List<Program>,settingsGeneration:Long=SettingsBackupGuard.generation,
        modeGeneration:Long=privacy.generation) {
        if (programs.isEmpty() || read().dismissed.all { it.titleKey.isNotBlank() }) return
        update(settingsGeneration,modeGeneration) { state -> state.copy(dismissed = PersonalizationPolicy.rememberDismissedTitles(state.dismissed, programs)) }
    }
    fun favoriteTeams() = read().teams
    fun kickoffRemindersEnabled() = read().reminders
    private fun refreshUndoGeneration() {
        if(historyGeneration!=SettingsBackupGuard.generation || historyModeGeneration!=privacy.generation || !privacy.allowed())clearUndoHistory()
    }
    fun canUndo():Boolean { refreshUndoGeneration();return history.canUndo() }
    fun undoLabel():String? { refreshUndoGeneration();return history.label() }
    fun undo():String? = SettingsBackupGuard.writeResult<String?>(null) {
        refreshUndoGeneration()
        try { history.undo() } catch (_: IllegalStateException) { null }
    }
    fun clearUndoHistory() { historyGeneration=SettingsBackupGuard.generation;historyModeGeneration=privacy.generation;history.clear() }
    fun recordUndo(label:String,settingsGeneration:Long=SettingsBackupGuard.generation,action:()->Unit) {
        SettingsBackupGuard.tryWrite(settingsGeneration) { refreshUndoGeneration();if(privacy.allowed())history.add(label,action) }
    }

    fun save(program: Program, now: Long = System.currentTimeMillis()): Boolean {
        lastError = null
        if (!valid(program)) { lastError = "This title has no usable app destination."; return false }
        if (programTextLength(program) > MAX_IMPORT_BYTES) {
            lastError = "This title's metadata exceeds the Watchlist storage limit."
            return false
        }
        val key = ContentIdentity.key(program)
        val change=update { state ->
            if (state.saved.any { it.key == key }) state
            else state.copy(saved = state.saved + SavedTitle(key, program, now.coerceAtLeast(0)))
        } ?: return false
        recordUndo("Add to Watchlist",change.generation) { update { it.copy(saved = it.saved.filterNot { item -> item.key == key }) } }
        return true
    }

    fun removeSaved(program: Program): Boolean {
        val key = ContentIdentity.key(program)
        val change = update { it.copy(saved = it.saved.filterNot { item -> item.key == key }) } ?: return false
        val removed = change.first.saved.filter { it.key == key }
        recordUndo("Remove from Watchlist",change.generation) { restoreSaved(removed) }
        return true
    }

    /** Only our confirmed played: records count; provider timestamps are never evidence. */
    fun consumePlaybackHistory(rows: List<Program>,settingsGeneration:Long=SettingsBackupGuard.generation,
        modeGeneration:Long=privacy.generation):Int =
        SettingsBackupGuard.writeResult(0,settingsGeneration) {
        if(!privacy.allowed(modeGeneration))return@writeResult 0
        val saved = read().saved
        val candidates = (rows + saved.map { it.program }).distinctBy { it.packageName + "|" + it.titleKey }
        val evidence = candidates.mapNotNull { program ->
            val stamp = try {
                val key = program.packageName + "|" + program.titleKey
                playback.getLong("event:$key", playback.getLong("played:$key", 0))
            }
                catch (_: ClassCastException) { 0 }
            if (stamp > 0) program to stamp else null
        }
        consume(evidence,modeGeneration)
    }

    fun consumeConfirmedPlayback(program: Program, eventAt: Long): Int = consume(listOf(program to eventAt))

    private fun consume(evidence: List<Pair<Program, Long>>,modeGeneration:Long=privacy.generation): Int {
        val change = update(modeGeneration=modeGeneration) { state ->
            val removed = state.saved.mapNotNull { saved ->
                if(state.ownership[saved.program.titleKey]?.choice==TitleOwnership.NOT_MINE)return@mapNotNull null
                evidence.filter { (program, stamp) ->
                    state.ownership[program.titleKey]?.choice!=TitleOwnership.NOT_MINE &&
                        PersonalizationPolicy.canConsume(saved, program, stamp, state.consumed[saved.key] ?: 0)
                }.maxOfOrNull { it.second }?.let { saved.key to it }
            }.toMap()
            if (removed.isEmpty()) state else state.copy(
                saved = state.saved.filterNot { it.key in removed }, consumed = state.consumed + removed,
            )
        } ?: return 0
        val remaining = change.second.saved.map { it.key }.toSet()
        val removed = change.first.saved.filter { it.key !in remaining }
        recordUndo("Watched title removed from Watchlist",change.generation) { restoreSaved(removed) }
        return removed.size
    }

    private fun restoreSaved(items: List<SavedTitle>) {
        val changed = update { state -> state.copy(saved = (state.saved + items).distinctBy { it.key }) }
        check(changed != null || items.all { item -> read().saved.any { it.key == item.key } }) { "Unable to restore Watchlist" }
        // Retaining consumed timestamps prevents the same event from removing an undone item.
    }

    fun follow(program: Program, now: Long = System.currentTimeMillis()): Boolean {
        lastError = null
        if (!valid(program) || program.mediaType != "series") { lastError = "Only identified shows can be followed."; return false }
        val key = ContentIdentity.key(program)
        val change=update { state ->
            if (state.followed.any { it.key == key }) state
            else if (state.followed.size >= MAX_FOLLOWED_SHOWS) {
                lastError = "You can follow up to 100 shows. Unfollow a show before adding another."
                state
            }
            else state.copy(followed = state.followed + FollowedShow(key, program, now.coerceAtLeast(0)))
        } ?: return false
        recordUndo("Follow show",change.generation) { update { it.copy(followed = it.followed.filterNot { item -> item.key == key }) } }
        return true
    }

    fun unfollow(program: Program) = unfollow(ContentIdentity.key(program))
    fun unfollow(key: String): Boolean {
        val change = update { it.copy(followed = it.followed.filterNot { item -> item.key == key }) } ?: return false
        val removed = change.first.followed.filter { it.key == key }
        recordUndo("Unfollow show",change.generation) { update { it.copy(followed = (it.followed + removed).distinctBy { item -> item.key }) } }
        return true
    }

    fun dismissRecommendation(program: Program) {
        val key = ContentIdentity.key(program)
        val change=update { state ->
            if (state.dismissed.any { it.key == key }) state
            else state.copy(dismissed = state.dismissed + DismissedRecommendation(key, PersonalizationPolicy.genres(program), program.titleKey))
        } ?: return
        recordUndo("Not interested",change.generation) { update { it.copy(dismissed = it.dismissed.filterNot { item -> item.key == key }) } }
    }

    fun resetRecommendationFeedback() {
        val change = update { it.copy(dismissed = emptyList()) } ?: return
        recordUndo("Reset recommendation feedback",change.generation) { update { it.copy(dismissed = change.first.dismissed) } }
    }

    fun setRowPreferences(value: RowPreferences) {
        val change = update { it.copy(rows = value.normalized()) } ?: return
        recordUndo("Change rows",change.generation) { update { it.copy(rows = change.first.rows) } }
    }

    fun setFavoriteTeams(value: Set<String>) {
        val clean = value.filter { it.isNotBlank() && it.length <= 160 }.toSet()
        val change = update { it.copy(teams = clean) } ?: return
        recordUndo("Change favorite teams",change.generation) { update { it.copy(teams = change.first.teams) } }
    }

    fun setKickoffRemindersEnabled(value: Boolean) {
        val change = update { it.copy(reminders = value) } ?: return
        recordUndo("Change kickoff reminders",change.generation) { update { it.copy(reminders = change.first.reminders) } }
    }

    /** Export contains preferences, never recovery keys or streaming authentication. */
    fun exportJson(): String = encode(read()).toString()
    fun importJson(raw: String): Boolean = SettingsBackupGuard.writeResult(false) { synchronized(stateLock) {
        val modeGeneration=privacy.generation
        if(!privacy.allowed(modeGeneration))return@synchronized false
        lastError = null
        if (!withinLimit(raw)) { lastError = "Settings file exceeds the 8 MB limit."; return@synchronized false }
        val parsed = try { validateStateImport(raw); decode(JSONObject(raw)) } catch (_: Exception) { null } ?: return@synchronized false
        val encoded = encode(parsed).toString()
        if (!withinLimit(encoded)) { lastError = "Settings file exceeds the 8 MB limit."; return@synchronized false }
        if(!privacy.publish(modeGeneration) { write(encoded,parsed) })return@synchronized false
        history.clear()
        true
    } }

    private fun valid(program: Program) = program.title.isNotBlank() && program.packageName.isNotBlank()
    private fun programTextLength(p: Program) = listOf(p.id,p.title,p.detail,p.art,p.packageName,p.app,p.intentUri,
        p.sourceUrl,p.summary,p.sourceName,p.detailUri,p.mediaType,p.genres,p.imdbId,p.posterArt).sumOf { it.length.toLong() }
    private fun read() = synchronized(stateLock) { if(privacy.allowed())readLocked() else State() }
    private fun readLocked(): State = try {
        val raw = prefs.getString(STATE_KEY, "{}") ?: "{}"
        if (raw == cachedRaw && cachedState != null) cachedState!!
        else (decode(JSONObject(raw)) ?: State()).also { cachedRaw = raw; cachedState = it }
    } catch (_: Exception) { State() }
    private data class Change(val first:State,val second:State,val generation:Long)
    private fun update(settingsGeneration:Long=SettingsBackupGuard.generation,modeGeneration:Long=privacy.generation,change:(State)->State):Change? =
        SettingsBackupGuard.writeResult<Change?>(null,settingsGeneration) { synchronized(stateLock) {
        if(!privacy.allowed(modeGeneration))return@synchronized null
        // A future version must not be silently overwritten by an older installed build.
        val raw = try { JSONObject(prefs.getString(STATE_KEY, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        lastError = null
        if (raw.optInt("version", VERSION) > VERSION) {
            lastError = "These preferences were saved by a newer prettTV version."
            return@synchronized null
        }
        val previous = readLocked()
        val next = change(previous)
        if (next == previous) return@synchronized null
        val encoded = encode(next).toString()
        if (!withinLimit(encoded)) {
            lastError = "Watchlist storage is full. Remove a saved title before adding another."
            return@synchronized null
        }
        if(!privacy.publish(modeGeneration) { write(encoded,next) })return@synchronized null
        Change(previous,next,settingsGeneration)
    } }
    private fun withinLimit(raw: String) = raw.length <= MAX_IMPORT_BYTES && raw.toByteArray(Charsets.UTF_8).size <= MAX_IMPORT_BYTES
    private fun write(raw: String, state: State) {
        prefs.edit().putString(STATE_KEY, raw).apply()
        cachedRaw = raw
        cachedState = state
    }

    private fun encode(state: State) = JSONObject().put("version", VERSION)
        .put("personalHome",state.personalHome)
        .put("ownership",JSONObject().apply { state.ownership.forEach { (key,item) ->
            put(key,JSONObject().put("name",item.name).put("choice",item.choice.name))
        } })
        .put("watchlist", JSONArray().apply { state.saved.forEach { put(JSONObject().put("program", programJson(it.program)).put("savedAt", it.savedAt)) } })
        .put("followed", JSONArray().apply { state.followed.forEach { put(JSONObject().put("program", programJson(it.program)).put("followedAt", it.followedAt)) } })
        .put("dismissed", JSONArray().apply { state.dismissed.forEach {
            put(JSONObject().put("key", it.key).put("genres", JSONArray(it.genres.toList())).put("titleKey", PersonalizationPolicy.dismissedTitleKey(it)))
        } })
        .put("rows", JSONObject().put("order", JSONArray(state.rows.order)).put("hidden", JSONArray(state.rows.hidden.toList()))
            .put("sizes", JSONObject().apply { state.rows.sizes.forEach { (key, size) -> put(key, size.name) } })
            .put("limits", JSONObject().apply { state.rows.limits.forEach { (key, count) -> put(key, count) } }))
        .put("teams", JSONArray(state.teams.toList())).put("reminders", state.reminders)
        .put("consumed", JSONObject().apply { state.consumed.forEach { (key, stamp) -> put(key, stamp) } })

    private fun decode(json: JSONObject): State? {
        if (json.optInt("version", VERSION) !in 0..VERSION) return null
        val rows = json.optJSONObject("rows") ?: JSONObject()
        val sizes = rows.optJSONObject("sizes") ?: JSONObject()
        val limits = rows.optJSONObject("limits") ?: JSONObject()
        val consumed = json.optJSONObject("consumed") ?: JSONObject()
        val ownership=json.optJSONObject("ownership") ?: JSONObject()
        return State(
            personalHome=json.optBoolean("personalHome",false),
            ownership=ownership.keys().asSequence().mapNotNull { key ->
                val item=ownership.optJSONObject(key) ?: return@mapNotNull null
                val choice=TitleOwnership.entries.firstOrNull { it.name==item.optString("choice") && it!=TitleOwnership.AUTO }
                    ?: return@mapNotNull null
                key to OwnershipChoice(item.optString("name",key),choice)
            }.toMap(),
            saved = objects(json.optJSONArray("watchlist")).mapNotNull { item ->
                parseProgram(item.optJSONObject("program"))?.let { SavedTitle(ContentIdentity.key(it), it, item.optLong("savedAt").coerceAtLeast(0)) }
            }.distinctBy { it.key },
            followed = objects(json.optJSONArray("followed")).mapNotNull { item ->
                parseProgram(item.optJSONObject("program"))?.takeIf { it.mediaType == "series" }?.let {
                    FollowedShow(ContentIdentity.key(it), it, item.optLong("followedAt").coerceAtLeast(0))
                }
            }.distinctBy { it.key },
            dismissed = objects(json.optJSONArray("dismissed")).mapNotNull { item ->
                item.optString("key").takeIf { it.isNotBlank() }?.let {
                    DismissedRecommendation(it, strings(item.optJSONArray("genres")).toSet(), item.opt("titleKey") as? String ?: "")
                }?.let { it.copy(titleKey = PersonalizationPolicy.dismissedTitleKey(it)) }
            }.distinctBy { it.key },
            rows = RowPreferences(strings(rows.optJSONArray("order")), strings(rows.optJSONArray("hidden")).toSet(),
                sizes.keys().asSequence().mapNotNull { key -> RowCardSize.entries.firstOrNull { it.name == sizes.optString(key) }?.let { key to it } }.toMap(),
                limits.keys().asSequence().associateWith { limits.optInt(it) }).normalized(),
            teams = strings(json.optJSONArray("teams")).filter { it.isNotBlank() && it.length <= 160 }.toSet(),
            reminders = json.optBoolean("reminders", false),
            consumed = consumed.keys().asSequence().associateWith { consumed.optLong(it).coerceAtLeast(0) },
        )
    }

    private fun strings(array: JSONArray?) = if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.opt(it) as? String }
    private fun objects(array: JSONArray?) = if (array == null) emptyList() else (0 until array.length()).mapNotNull(array::optJSONObject)
    private fun programJson(p: Program) = JSONObject().put("id", p.id).put("title", p.title).put("detail", p.detail).put("art", p.art)
        .put("package", p.packageName).put("app", p.app).put("intent", p.intentUri).put("position", p.position).put("duration", p.duration)
        .put("catalog", p.catalog).put("sourceUrl", p.sourceUrl).put("summary", p.summary).put("watchingSource", p.watchingSource)
        .put("sourceName", p.sourceName).put("released", p.released).put("detailUri", p.detailUri).put("engagedAt", p.engagedAt)
        .put("mediaType", p.mediaType).put("liveSports", p.liveSports).put("genres", p.genres).put("providerWeight", p.providerWeight)
        .put("releaseYear", p.releaseYear).put("imdbId", p.imdbId).put("posterArt", p.posterArt)
    private fun parseProgram(j: JSONObject?): Program? {
        if (j == null) return null
        fun string(name: String) = if (j.isNull(name)) "" else j.optString(name)
        return Program(string("id"), string("title"), string("detail"), string("art"), string("package"), string("app"),
            intentUri = string("intent"), position = j.optLong("position").coerceAtLeast(0), duration = j.optLong("duration").coerceAtLeast(0),
            catalog = j.optBoolean("catalog"), sourceUrl = string("sourceUrl"), summary = string("summary"), watchingSource = j.optBoolean("watchingSource"),
            sourceName = string("sourceName"), released = j.optLong("released"), detailUri = string("detailUri"), engagedAt = j.optLong("engagedAt"),
            mediaType = string("mediaType").ifBlank { "unknown" }, liveSports = j.optBoolean("liveSports"), genres = string("genres"), providerWeight = j.optLong("providerWeight"),
            releaseYear = j.optInt("releaseYear"), imdbId = string("imdbId"), posterArt = string("posterArt")).takeIf(::valid)
    }
}
