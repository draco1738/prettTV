package fi.jommi.rivi

/** The preference stores a channel ID, never a URL or an arbitrary GitHub tag. */
internal enum class UpdateChannel(val id: String, val label: String) {
    STABLE("stable", "Stable"),
    BETA("beta", "Beta"),
    EXPERIMENTAL("experimental", "Experimental");

    val apiUrl: String get() = if (this == STABLE) "$API/latest" else "$API?per_page=$RECENT_LIMIT"
    val isPreview: Boolean get() = this != STABLE

    fun tag(versionName: String, versionCode: Long): String =
        if (isPreview) "v$versionName-$id.$versionCode" else "v$versionName"

    companion object {
        const val API = "https://api.github.com/repos/draco1738/prettTV/releases"
        const val RECENT_LIMIT = 20
        const val DOWNLOAD = "https://github.com/draco1738/prettTV/releases/download"
        const val MANIFEST = "update-manifest.json"
        private const val NUMBER = "(?:0|[1-9][0-9]{0,8})"
        private const val VERSION = "$NUMBER\\.$NUMBER\\.$NUMBER"
        val versionFormat = Regex(VERSION)
        val stableTag = Regex("v($VERSION)")
        val previewTag = Regex("v($VERSION)-(beta|experimental)\\.([1-9][0-9]{0,9})")

        fun fromId(id: String?): UpdateChannel = entries.firstOrNull { it.id == id } ?: STABLE
    }
}
