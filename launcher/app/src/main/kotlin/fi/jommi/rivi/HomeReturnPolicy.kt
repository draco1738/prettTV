package fi.jommi.rivi

/** Keep only existing, visible artwork on a retained Home. Never copy a frame or persist a thumbnail. */
internal object ReturnArtworkPolicy {
    const val PRUNE_MS = 3_000L
    const val EXPIRE_MS = 180_000L

    fun bytes(maxHeap: Long, lowRam: Boolean, constrained: Boolean): Long {
        val cap = when {
            constrained -> 0L
            lowRam -> 3L
            else -> 10L
        }
        return (maxHeap / 16).coerceIn(0L, cap * 1024 * 1024)
    }
}

internal class HomeArtBudget<T : Any>(maxHeap:Long, limit:Long = 6L * 1024 * 1024) {
    private var remaining = (maxHeap / 16).coerceIn(0, limit)
    private val retained = mutableSetOf<T>()
    fun offer(value:T, bytes:Int) {
        if (bytes > 0 && bytes <= remaining && retained.add(value)) remaining -= bytes
    }
    fun contents():Set<T> = retained
}

/** The set of images returned by the resolver can differ from the wide slot's actual source. */
internal object HomeArtwork {
    fun source(wide:Boolean, key:String?, p:Program?, display:PresentationArtwork?):String {
        if (p == null) return ""
        if (!wide) return p.art
        val landscape = display?.backdrop.orEmpty().ifBlank { p.art }
        return when {
            key == "feature" -> landscape
            key?.startsWith("next-") == true -> landscape.ifBlank { display?.poster.orEmpty().ifBlank { p.posterArt } }
            else -> p.art
        }
    }

    fun enriched(source:String, display:PresentationArtwork?) =
        source.isNotBlank() && (source == display?.backdrop || source == display?.poster)
}

internal object SearchPage {
    const val SIZE = 60
    fun limit(selectedIndex:Int) = if (selectedIndex < 0) SIZE else (selectedIndex / SIZE + 1) * SIZE
}
