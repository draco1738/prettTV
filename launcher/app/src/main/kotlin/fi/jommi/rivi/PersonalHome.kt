package fi.jommi.rivi

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest

/** AUTO learns only from a confirmed session or the viewer's explicit playback correction. */
enum class TitleOwnership { AUTO, MINE, NOT_MINE }

internal data class OwnershipChoice(val name:String,val choice:TitleOwnership)

/** Capture generation before queuing work. Hold the mode lock only for the last check
 * and the in-memory SharedPreferences publication, never for parsing, sorting or disk I/O. */
internal class HomePrivacyGate(
    private val monitor:Any=Any(),
    private val epoch:()->Long={ 0L },
    private val paused:()->Boolean={ false },
    private val providerState:SharedPreferences?=null
) {
    constructor(context:Context):this(HomeModes,{ HomeModes.generation(context) },{ HomeModes.paused(context) },
        context.getSharedPreferences("prett-provider-privacy",Context.MODE_PRIVATE))
    val generation:Long get()=epoch()
    fun allowed(expected:Long=generation)=expected==generation && !paused()
    fun publish(expected:Long,action:()->Unit):Boolean=synchronized(monitor) {
        if(!allowed(expected))false else { action();true }
    }

    /** The first fresh read per table after a private interval is a new baseline, not
     * evidence of who watched. Remember opaque sample hashes only. Keep the owner's old
     * row in place until fresh progress changes or the owner explicitly claims a title. */
    fun afterPrivateViewing(rows:List<Program>,expected:Long,cached:Set<String>,
        prior:(Program)->Program?,claimed:(Program)->Boolean):List<Program> {
        val store=providerState ?: return rows
        if(expected==0L)return rows
        if(!allowed(expected))return emptyList()
        val tables=listOf("watch_next_program","preview_program")
        val fresh=tables.filter { it !in cached && store.getLong(it,0L)!=expected }
        val held=store.getStringSet("held",emptySet()).orEmpty().toMutableSet()
        if(fresh.isEmpty() && held.isEmpty())return rows
        val digest=MessageDigest.getInstance("SHA-256")
        fun stamp(p:Program):String {
            val input=listOf(p.id.substringBefore(':'),p.packageName,p.titleKey,ProviderPlaybackPolicy.episode(p),p.position/1_000L)
                .joinToString("\u0000").toByteArray(Charsets.UTF_8)
            return java.math.BigInteger(1,digest.digest(input)).toString(16)
        }
        val output=rows.mapNotNull { p ->
            val table=p.id.substringBefore(':')
            if(table !in tables)return@mapNotNull p
            val old=prior(p)
            if(table in cached && store.getLong(table,0L)!=expected)return@mapNotNull old
            // A standing "Mine" choice does not mean the owner watched during Guest mode.
            if(old==null && table !in fresh && claimed(p))return@mapNotNull p
            val token=stamp(p)
            if(table in fresh && (old==null || stamp(old)!=token))held.add(token)
            if(token in held)old else p
        }
        if(fresh.isNotEmpty()) {
            val edit=store.edit().putStringSet("held",held.takeLastBounded())
            fresh.forEach { edit.putLong(it,expected) }
            if(!publish(expected) { edit.apply() })return emptyList()
        }
        return output
    }

    private fun Set<String>.takeLastBounded()=if(size<=4_000)this else toList().takeLast(4_000).toSet()
}
