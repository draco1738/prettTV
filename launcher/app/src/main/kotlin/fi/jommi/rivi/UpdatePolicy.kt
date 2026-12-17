package fi.jommi.rivi

import java.net.URI

/** Pure policy shared by discovery, download and the final pre-install check. */
internal object UpdatePolicy {
    const val PACKAGE = "dev.zane.pretttv"
    const val RELEASE_SIGNER = "46fecddaaff65d9500c6cfddee90e07c6ca3fe7941c8a405829258b5e7ff9ded"
    const val DAY_MS = 86_400_000L
    const val MAX_APK_BYTES = 100L * 1024 * 1024
    private val digest = Regex("[a-fA-F0-9]{64}")

    fun checkDue(lastAttempt: Long, now: Long): Boolean =
        lastAttempt <= 0 || now - lastAttempt >= DAY_MS || lastAttempt > now + 300_000L

    fun manifestError(release: UpdateRelease, installedPackage: String, installedVersion: Long,
                      installedSigners: Set<String>, channel: UpdateChannel): String? =
        metadataError(release, installedPackage, installedSigners, channel)
            ?: if (release.versionCode <= installedVersion) "This TV already has this version or a newer version." else null

    fun metadataError(release: UpdateRelease, installedPackage: String, installedSigners: Set<String>, channel: UpdateChannel): String? = when {
        installedPackage != PACKAGE || release.packageName != installedPackage -> "This release is for a different app."
        release.versionCode !in 1L..Int.MAX_VALUE.toLong() || !UpdateChannel.versionFormat.matches(release.versionName) -> "The release version is invalid."
        release.apkAsset != "prettTV-${release.versionName}.apk" -> "The release APK name is invalid."
        !digest.matches(release.apkSha256) || !digest.matches(release.signingCertificateSha256) -> "The release verification metadata is invalid."
        !RELEASE_SIGNER.equals(release.signingCertificateSha256, true) -> "The release was not signed by prettTV."
        installedSigners.size != 1 || !installedSigners.single().equals(release.signingCertificateSha256, true) -> "This release uses a different signing certificate from the installed app."
        release.apkUrl != "${UpdateChannel.DOWNLOAD}/${channel.tag(release.versionName, release.versionCode)}/${release.apkAsset}" ->
            "The release APK does not belong to this update channel."
        else -> null
    }

    fun archiveError(release: UpdateRelease, packageName: String?, versionCode: Long, signers: Set<String>, debuggable: Boolean, debugCertificate: Boolean, actualDigest: String, archiveVersionName: String?): String? = when {
        !release.apkSha256.equals(actualDigest, true) -> "The APK checksum does not match the release."
        packageName != release.packageName || versionCode != release.versionCode || archiveVersionName != release.versionName -> "The APK identity does not match the release."
        debuggable || debugCertificate -> "Debug builds cannot be installed through the release updater."
        signers.size != 1 || !signers.single().equals(release.signingCertificateSha256, true) -> "The APK signing certificate does not match the installed app."
        else -> null
    }

    fun allowedDownloadHost(url: String, redirected: Boolean = false): Boolean = try {
        val uri = URI(url)
        val cdn = uri.host in setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com")
        uri.scheme == "https" && uri.port == -1 && uri.userInfo == null && uri.fragment == null &&
            (cdn || (!redirected && uri.host in setOf("api.github.com", "github.com")))
    } catch (_: Exception) { false }
}

internal data class UpdateRelease(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val apkAsset: String,
    val apkSha256: String,
    val signingCertificateSha256: String,
    val apkUrl: String,
    val notes: String
)
