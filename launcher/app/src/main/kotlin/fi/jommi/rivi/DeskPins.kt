package fi.jommi.rivi

/**
 * Only stable app identities, opaque digests and the Sports shortcut belong here.
 * A null slot follows the current defaults. Expanded Home hides the strip without
 * erasing its assignments or preventing the editor from resolving them.
 */
internal data class DeskPins(
    val slots: List<String?> = List(3) { null },
    val wide: Int? = null,
    val expanded: Boolean = false,
) {
    fun replace(index: Int, key: String?): DeskPins {
        if (index !in INDICES || (key != null && !valid(key))) return this
        val current = normalized(slots).toMutableList()
        if (key != null) {
            val previous = current.indexOf(key)
            if (previous >= 0 && previous != index) return swap(index, previous)
        }
        current[index] = key
        return copy(slots = current)
    }

    /** Picking a visible automatic choice moves it and the displaced card together. */
    fun replace(index: Int, key: String?, resolved: List<String?>): DeskPins {
        if (index !in INDICES || !validDisplay(resolved)) return this
        val previous = if (key == null) -1 else resolved.indexOf(key)
        return if (previous >= 0 && previous != index) swap(index, previous, resolved)
            else replace(index, key)
    }

    /** When no displayed choices are supplied, exchange the underlying assignments. */
    fun swap(a: Int, b: Int): DeskPins = swap(a, b, normalized(slots))

    /** Freeze just the two moved choices. All other automatic positions stay live. */
    fun swap(a: Int, b: Int, resolved: List<String?>): DeskPins {
        if (a !in INDICES || b !in INDICES || a == b || !validDisplay(resolved)) return this
        val next = normalized(slots).toMutableList()
        val left = resolved[a] ?: next[a]
        val right = resolved[b] ?: next[b]
        next[a] = right
        next[b] = left
        // A stale editor must not evict a newer assignment to an unrelated position.
        if (!validDisplay(next)) return this
        return copy(slots = next, wide = when (wide) { a -> b; b -> a; else -> wide })
    }

    fun resolve(
        available: Set<String>, defaults: List<String>, titleOf: (String) -> String? = { null },
    ): List<String?> {
        // Reserve every available explicit choice first, even those at the far right.
        val result = normalized(slots).map { it?.takeIf(available::contains) }.toMutableList()
        val used = result.filterNotNull().toMutableSet()
        // Two explicit provider pins are intentional. Automatic slots must not repeat either show.
        val titles = used.mapNotNullTo(hashSetOf(), titleOf)
        val candidates = defaults.iterator()
        for (index in INDICES) {
            if (result[index] != null) continue
            while (candidates.hasNext()) {
                val key = candidates.next()
                if (key in available && valid(key) && used.add(key) && titleOf(key)?.let(titles::add) != false) {
                    result[index] = key
                    break
                }
            }
        }
        return result
    }

    /** A bounded versioned record. The key allowlist excludes the field delimiter. */
    fun encode(): String = listOf(
        "v1", if (expanded) "1" else "0", wide?.takeIf { it in INDICES }?.toString().orEmpty(),
        *normalized(slots).map { it.orEmpty() }.toTypedArray(),
    ).joinToString("|")

    companion object {
        private const val MAX_KEY = 512
        private val INDICES = 0..2
        private val digest = Regex("(show|game):[0-9a-fA-F]{8,128}")
        private val app = Regex("""app:[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)*(?:/\.?[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*)*)?""")

        private fun valid(key: String): Boolean = key.length <= MAX_KEY &&
            (key == "shortcut:sports" || digest.matches(key) || app.matches(key))

        private fun normalized(raw: List<String?>): List<String?> {
            val seen = mutableSetOf<String>()
            return INDICES.map { index -> raw.getOrNull(index)?.takeIf { valid(it) && seen.add(it) } }
        }

        private fun validDisplay(keys: List<String?>) = keys.size == 3 && normalized(keys) == keys

        fun decode(raw: String?): DeskPins {
            if (raw.isNullOrEmpty() || raw.length > 3 * MAX_KEY + 9) return DeskPins()
            val fields = raw.split('|', limit = 7)
            if (fields.size != 6 || fields[0] != "v1" || fields[1] !in listOf("0", "1")) return DeskPins()
            val wide = fields[2].takeIf { it.length == 1 }?.toIntOrNull()?.takeIf { it in INDICES }
            return DeskPins(normalized(fields.drop(3)), wide, fields[1] == "1")
        }
    }
}
