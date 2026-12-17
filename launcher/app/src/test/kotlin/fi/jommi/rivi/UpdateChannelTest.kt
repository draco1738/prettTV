package fi.jommi.rivi

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UpdateChannelTest {
    private val stable = UpdateChannel.STABLE
    private val beta = UpdateChannel.BETA
    private val experimental = UpdateChannel.EXPERIMENTAL
    private val version = "0.8.0"
    private val apk = "prettTV-0.8.0.apk"
    private val base = "https://github.com/draco1738/prettTV/releases/download"
    private val signer = UpdatePolicy.RELEASE_SIGNER

    private fun item(tag: String, preview: Boolean = true): JSONObject {
        fun asset(name: String) = JSONObject().put("name", name).put("browser_download_url", "$base/$tag/$name")
        return JSONObject().put("tag_name", tag).put("draft", false).put("prerelease", preview)
            .put("assets", JSONArray().put(asset("update-manifest.json")).put(asset(apk)))
    }

    private fun metadata() = JSONObject().put("packageName", UpdatePolicy.PACKAGE)
        .put("schemaVersion", 1).put("versionName", version).put("versionCode", 39)
        .put("apkAsset", apk).put("apkSha256", "f".repeat(64)).put("signingCertificateSha256", signer)

    private fun select(channel: UpdateChannel, vararg items: JSONObject): UpdateListing? {
        val text = if (channel.isPreview) JSONArray(items.toList()).toString() else items.single().toString()
        return UpdateListing.select(channel, text)
    }

    private fun error(release: UpdateRelease, channel: UpdateChannel, installed: Long = 38) =
        UpdatePolicy.manifestError(release, UpdatePolicy.PACKAGE, installed, setOf(signer), channel)

    @Test fun stableByDefaultWithOnlyExplicitPreviewIds() {
        for (pref in listOf(null, "", "stable", "Beta", "experimental ", "https://github.com"))
            assertEquals(stable, UpdateChannel.fromId(pref))
        assertEquals(beta, UpdateChannel.fromId("beta"))
        assertEquals(experimental, UpdateChannel.fromId("experimental"))
        val api = "https://api.github.com/repos/draco1738/prettTV/releases"
        assertEquals("$api/latest", stable.apiUrl)
        assertEquals("$api?per_page=20", beta.apiUrl)
        assertEquals(beta.apiUrl, experimental.apiUrl)
    }

    @Test fun stableRejectsPreviewsDraftsMalformedFlagsAndTags() {
        val tag = "v$version"
        for (bad in listOf(item(tag), item(tag, false).put("draft", true),
            item(tag, false).put("draft", "false"), item(tag, false).apply { remove("prerelease") },
            item("v0.8.0-beta.39", false), item("0.8.0", false), item("v00.8.0", false))) {
            assertThrows(Exception::class.java) { select(stable, bad) }
        }
        assertEquals("$base/$tag/update-manifest.json", select(stable, item(tag, false))?.manifestUrl)
    }

    @Test fun previewSelectsHighestBuildOnOnlyItsOwnTrack() {
        val items = arrayOf(item("v0.8.0-beta.39"), item("v0.8.0-experimental.40"),
            item("v0.8.0-beta.41").put("draft", true), item("v0.8.0", false), item("v0.8.0-beta.9"))
        assertEquals("v0.8.0-beta.39", select(beta, *items)?.tag)
        assertEquals("v0.8.0-experimental.40", select(experimental, *items)?.tag)
        assertNull(select(experimental, items[0], items[2], items[3]))
        assertNull(select(beta, item("v0.8.0-beta.039"), item("v0.8.0-beta.39/other"), item("v0.8.0-rc.39")))
    }

    @Test fun previewNeverFallsThroughFromInvalidNewestResult() {
        val lower = item("v0.8.0-beta.38")
        val top = item("v0.8.0-beta.39")
        assertThrows(IllegalArgumentException::class.java) { select(beta, lower, top, item("v0.9.0-beta.39")) }
        assertThrows(IllegalArgumentException::class.java) { select(beta, lower, top.put("prerelease", false)) }
        assertThrows(IllegalArgumentException::class.java) { select(beta, lower, item("v0.8.0-beta.9999999999")) }
        assertThrows(IllegalArgumentException::class.java) { select(beta, lower, item("v0.8.0-beta.39").put("assets", JSONArray())) }
        assertThrows(IllegalArgumentException::class.java) { select(beta, *Array(21) { lower }) }
    }

    @Test fun bothUrlsAreBoundToTheSameTagAndExactFilename() {
        for (index in 0..1) {
            for (bad in listOf("v0.8.0", "v0.8.0-experimental.39", "v0.8.0-beta.38", "%760.8.0-beta.39", "nested/v0.8.0-beta.39")) {
                val entry = item("v0.8.0-beta.39")
                val asset = entry.getJSONArray("assets").getJSONObject(index)
                asset.put("browser_download_url", "$base/$bad/${asset.getString("name")}")
                assertThrows(IllegalArgumentException::class.java) { select(beta, entry) }
            }
            val duplicate = item("v0.8.0-beta.39")
            duplicate.getJSONArray("assets").apply { put(get(index)) }
            assertThrows(IllegalArgumentException::class.java) { select(beta, duplicate) }
        }
    }

    @Test fun manifestTypesVersionAndFilenameMustAgreeWithPreviewTag() {
        val listing = select(beta, item("v0.8.0-beta.39"))!!
        for ((key, value) in listOf("schemaVersion" to "1", "versionCode" to "39", "versionCode" to 39.5,
            "versionCode" to 40, "versionName" to "0.8.1", "apkAsset" to "prettTV-0.9.0.apk", "apkSha256" to true)) {
            assertThrows(IllegalArgumentException::class.java) { listing.readManifest(metadata().put(key, value).toString()) }
        }
    }

    @Test fun cachedAndDownloadedReleasesNeverCrossChannelsOrRollBack() {
        for ((track, tag) in listOf(stable to "v0.8.0", beta to "v0.8.0-beta.39", experimental to "v0.8.0-experimental.39")) {
            val release = select(track, item(tag, track.isPreview))!!.readManifest(metadata().toString())
            assertNull(error(release, track))
            for (other in UpdateChannel.entries - track) assertNotNull(error(release, other))
            assertNotNull(error(release, track, 39))
            assertNotNull(error(release, track, 40))
            assertNotNull(error(release.copy(apkSha256 = "invalid"), track))
            assertNotNull(error(release.copy(signingCertificateSha256 = "e".repeat(64)), track))
            assertNotNull(error(release.copy(apkUrl = release.apkUrl + "?other"), track))
        }
    }
}
