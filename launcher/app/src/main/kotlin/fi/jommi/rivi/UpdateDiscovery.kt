package fi.jommi.rivi

import org.json.JSONArray
import org.json.JSONObject

/** Bind both assets to one public GitHub release before requesting either of them. */
internal data class UpdateListing(
    val channel: UpdateChannel,
    val tag: String,
    val manifestUrl: String,
    val apkUrl: String,
    val notes: String
) {
    fun readManifest(text: String): UpdateRelease {
        val data = JSONObject(text)
        require(data.get("schemaVersion") == 1) { "Unsupported update manifest." }
        val version = data.text("versionName")
        val code = when (val number = data.get("versionCode")) {
            is Int -> number.toLong()
            is Long -> number
            else -> throw IllegalArgumentException("Invalid release build number.")
        }
        require(code in 1..Int.MAX_VALUE.toLong() && tag == channel.tag(version, code)) {
            "Release tag and manifest disagree."
        }
        val filename = data.text("apkAsset")
        require(filename == "prettTV-$version.apk") { "Unexpected launcher filename." }
        return UpdateRelease(data.text("packageName"), code, version, filename, data.text("apkSha256"),
            data.text("signingCertificateSha256"), apkUrl, notes)
    }

    companion object {
        fun select(channel: UpdateChannel, text: String): UpdateListing? {
            val item = if (channel.isPreview) preview(channel, JSONArray(text)) ?: return null else JSONObject(text)
            val tag = item.text("tag_name")
            val format = if (channel.isPreview) UpdateChannel.previewTag else UpdateChannel.stableTag
            val version = format.matchEntire(tag)?.groupValues?.get(1)
            require(version != null && item.get("draft") == false && item.get("prerelease") == channel.isPreview) {
                "The release does not match the selected channel."
            }
            val assets = item.getJSONArray("assets")
            val urls = mutableMapOf<String, String>()
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.text("name")
                require(urls.put(name, asset.text("browser_download_url")) == null) { "Duplicate release asset." }
            }
            fun url(filename: String): String {
                val expected = "${UpdateChannel.DOWNLOAD}/$tag/$filename"
                require(urls[filename] == expected) { "Missing or invalid release asset: $filename" }
                return expected
            }
            return UpdateListing(channel, tag, url(UpdateChannel.MANIFEST), url("prettTV-$version.apk"),
                (item.opt("body") as? String).orEmpty().take(24_000))
        }

        // GitHub's list order is not the Android upgrade order. Inspect one bounded
        // page and validate the winning release; never fall through to a different feed.
        private fun preview(channel: UpdateChannel, items: JSONArray): JSONObject? {
            require(items.length() <= UpdateChannel.RECENT_LIMIT) { "Unexpected release count." }
            val candidates = mutableMapOf<Int, JSONObject>()
            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                val match = UpdateChannel.previewTag.matchEntire(item.text("tag_name")) ?: continue
                if (match.groupValues[2] != channel.id || item.opt("draft") == true) continue
                val code = match.groupValues[3].toIntOrNull()
                require(code != null && candidates.put(code, item) == null) { "Invalid or ambiguous preview build number." }
            }
            return candidates.maxByOrNull { it.key }?.value
        }

        private fun JSONObject.text(key: String) =
            get(key) as? String ?: throw IllegalArgumentException("Invalid release field: $key")
    }
}
