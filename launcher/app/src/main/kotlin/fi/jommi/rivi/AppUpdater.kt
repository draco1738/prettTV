package fi.jommi.rivi

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.storage.StorageManager
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicLong

/** Optional official-release updater. Discovery never downloads or launches installation UI. */
internal object AppUpdater {
    enum class Phase { IDLE, CHECKING, AVAILABLE, CURRENT, DOWNLOADING, READY, INSTALLING, FAILED, RECOVERY_REQUIRED }
    data class State(val phase: Phase = Phase.IDLE, val message: String = "Check for an official prettTV update.", val release: UpdateRelease? = null, val progress: Int = -1)
    @Volatile var state = State(); private set
    @Volatile var channel = UpdateChannel.STABLE; private set
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "prettTV-updates").apply { isDaemon = true } }
    private val generation = AtomicLong()
    private val listeners = LinkedHashMap<Any, (State) -> Unit>()
    private var work: Future<*>? = null
    @Volatile private var connection: HttpURLConnection? = null
    private var loaded = false
    private var homeCheck = false
    @Volatile private var deadline = Long.MAX_VALUE
    private val installLock = Any()
    @Volatile private var installCommitted = false
    private const val PREFS = "official_release_updates"

    fun listen(owner: Any, listener: (State) -> Unit) { listeners[owner] = listener; listener(state) }
    fun unlisten(owner: Any) { listeners.remove(owner) }

    fun checkWhenHomeVisible(context: Context) { if (context.packageName == UpdatePolicy.PACKAGE) { initialize(context); check(context, false) } }
    fun cancelHomeCheck() { if (homeCheck && state.phase == Phase.CHECKING) cancel() }

    fun initialize(context: Context) {
        if (loaded) return
        loaded = true
        val app = context.applicationContext
        executor.execute {
            // Downloads from a killed process are never resumed or trusted.
            runCatching { File(app.cacheDir, "official-updates").listFiles()?.filter { it.extension == "part" }?.forEach { it.delete() } }
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        channel = UpdateChannel.fromId(runCatching { prefs.getString("channel", null) }.getOrNull())
        val installed = installed(context)
        val restored = runCatching { parseStored(JSONObject(prefs.getString("release", "") ?: "")) }.getOrNull()
        if (restored != null && UpdatePolicy.manifestError(restored, context.packageName, version(installed), fingerprints(installed), channel) == null) {
            state = State(Phase.AVAILABLE, "${channel.label} ${restored.versionName} · build ${restored.versionCode} is available.", restored)
        }
        // Installer callbacks can outlive the Activity or process. Keep their outcome readable.
        val result = prefs.getString("install_result", null)
        if (result != null) {
            state = state.copy(message = result)
            prefs.edit().remove("install_result").apply()
        }
        restoreInstallation(context)
    }

    fun canChangeChannel() = state.phase !in setOf(Phase.CHECKING, Phase.DOWNLOADING, Phase.INSTALLING, Phase.RECOVERY_REQUIRED)

    /** Called on the main thread only after an explicit selection in Updates. */
    fun selectChannel(context: Context, selected: UpdateChannel) {
        initialize(context)
        if (channel == selected || !canChangeChannel()) return
        generation.incrementAndGet()
        val app = context.applicationContext
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("channel", selected.id).remove("release").remove("last_attempt").apply()
        channel = selected
        executor.execute {
            runCatching { File(app.cacheDir, "official-updates").listFiles()
                ?.filter { it.extension == "part" || it.extension == "apk" }?.forEach { it.delete() } }
        }
        publish(State(message = "${selected.label} selected. Check now to look for a newer build."))
    }

    private fun restoreInstallation(context:Context) {
        val prefs=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
        val id=prefs.getInt("session",-1)
        if(id<0)return
        when(UpdateSessionRecovery.recover(context,id)) {
            UpdateSessionRecovery.Outcome.WAITING_FOR_ANDROID -> {
                installCommitted=true
                publish(state.copy(phase=Phase.INSTALLING,message="An update is waiting in Android’s installer. Confirm or cancel it there."))
            }
            UpdateSessionRecovery.Outcome.RETRY_REQUIRED -> {
                // Retain the session ID and block another install until its outcome is known.
                publish(state.copy(phase=Phase.RECOVERY_REQUIRED,message="Couldn’t verify the previous installation session. Choose Check now to retry."))
            }
            UpdateSessionRecovery.Outcome.ABSENT,UpdateSessionRecovery.Outcome.RECOVERED -> {
                if(!prefs.edit().remove("session").commit()) {
                    publish(state.copy(phase=Phase.RECOVERY_REQUIRED,message="Couldn’t save installation recovery. Choose Check now to retry."))
                    return
                }
                installCommitted=false
                publish(state.copy(phase=if(state.release==null)Phase.IDLE else Phase.AVAILABLE,
                    message="The interrupted installation session is cleared. Check for updates to try again."))
            }
        }
    }

    fun check(context: Context, manual: Boolean = true) {
        initialize(context)
        if(state.phase==Phase.RECOVERY_REQUIRED)restoreInstallation(context)
        if(state.phase==Phase.RECOVERY_REQUIRED)return
        if (state.phase in setOf(Phase.CHECKING, Phase.DOWNLOADING, Phase.INSTALLING)) return
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!manual && !UpdatePolicy.checkDue(prefs.getLong("last_attempt", 0), System.currentTimeMillis())) return
        prefs.edit().putLong("last_attempt", System.currentTimeMillis()).apply()
        val token = generation.incrementAndGet()
        homeCheck = !manual
        deadline = SystemClock.elapsedRealtime() + 120_000L
        val selected = channel
        publish(State(Phase.CHECKING, "Checking ${selected.label} releases…", state.release))
        work = executor.submit {
            try {
                val limit = if (selected.isPreview) 2 * 1024 * 1024 else 512 * 1024
                val entry = UpdateListing.select(selected, readText(selected.apiUrl, limit, token))
                if (entry == null) {
                    checked(app, token, State(Phase.CURRENT, "No ${selected.label} build in the latest ${UpdateChannel.RECENT_LIMIT} releases."))
                    return@submit
                }
                val release = entry.readManifest(readText(entry.manifestUrl, 32 * 1024, token))
                val info = installed(app)
                UpdatePolicy.metadataError(release, app.packageName, fingerprints(info), selected)?.let { throw IOException(it) }
                if (release.versionCode <= version(info)) {
                    checked(app, token, State(Phase.CURRENT, "No newer ${selected.label} build. Installed ${info.versionName} · build ${version(info)}."))
                } else {
                    checked(app, token, State(Phase.AVAILABLE, "${selected.label} ${release.versionName} · build ${release.versionCode} is available.", release))
                }
            } catch (_: CancellationException) { /* Explicit cancellation already updates the UI. */ }
            catch (error: Exception) { checked(app, token, State(Phase.FAILED, readable(error, "Couldn’t check for updates."))) }
        }
    }

    // Persist only after the same cancellation/generation check as the visible result.
    private fun checked(app: Context, token: Long, result: State) {
        main.post {
            if (generation.get() != token) return@post
            val editor = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            if (result.release != null) editor.putString("release", stored(result.release).toString()) else editor.remove("release")
            editor.apply()
            publish(result)
        }
    }

    fun download(context: Context) {
        val release = state.release ?: return
        if (state.phase in setOf(Phase.CHECKING, Phase.DOWNLOADING, Phase.INSTALLING, Phase.RECOVERY_REQUIRED)) return
        val app = context.applicationContext
        val token = generation.incrementAndGet()
        deadline = SystemClock.elapsedRealtime() + 600_000L
        publish(State(Phase.DOWNLOADING, "Downloading ${release.versionName}…", release, 0))
        work = executor.submit {
            val partial = File(File(app.cacheDir, "official-updates"), "download-$token.part")
            try {
                updateDirectory(app)
                val installed = installed(app)
                UpdatePolicy.manifestError(release, app.packageName, version(installed), fingerprints(installed), channel)?.let { throw IOException(it) }
                val net = open(release.apkUrl, token)
                try {
                    val length = net.contentLengthLong
                    require(length <= UpdatePolicy.MAX_APK_BYTES) { "The update exceeds the download limit." }
                    val directory = partial.parentFile ?: throw IOException("Update storage is unavailable.")
                    val storage = app.getSystemService(StorageManager::class.java) ?: throw IOException("Update storage is unavailable.")
                    val volume = storage.getUuidForPath(directory)
                    val needed = (if (length > 0) length else UpdatePolicy.MAX_APK_BYTES) + 16L * 1024 * 1024
                    require(storage.getAllocatableBytes(volume) >= needed) { "There isn’t enough free space to download this update." }
                    storage.allocateBytes(volume, needed)
                    net.inputStream.use { input ->
                        partial.outputStream().use { output ->
                            UpdateTransfer.copy(input, output, length, UpdatePolicy.MAX_APK_BYTES, { ensureCurrent(token) }) { progress ->
                                deliver(token, State(Phase.DOWNLOADING, "Downloading ${release.versionName}…", release, progress))
                            }
                            output.fd.sync()
                        }
                    }
                } finally { net.disconnect(); if (connection === net) connection = null }
                verifyArchive(app, release, partial, token)
                ensureCurrent(token)
                val ready = downloadedFile(app, release)
                if (ready.exists() && !ready.delete()) throw IOException("Couldn’t replace the previous downloaded update.")
                if (!partial.renameTo(ready)) throw IOException("Couldn’t save the verified update.")
                updateDirectory(app).listFiles()?.filter { it != ready && (it.extension == "apk" || it.extension == "part") }?.forEach { it.delete() }
                deliver(token, State(Phase.READY, "Download verified. Choose Install to open Android’s confirmation.", release))
            } catch (_: CancellationException) { /* No install is attempted. */ }
            catch (error: Exception) { deliver(token, State(Phase.FAILED, readable(error, "Download failed."), release)) }
            finally { partial.delete() }
        }
    }

    /** Called only after an explicit Install action and permission check by UpdateActivity. */
    fun install(context: Context) {
        if (state.phase != Phase.READY) return
        val release = state.release ?: return
        val app = context.applicationContext
        if (!app.packageManager.canRequestPackageInstalls()) {
            publish(state.copy(message = "Allow prettTV to install updates, then select Install again.")); return
        }
        val token = generation.incrementAndGet()
        deadline = SystemClock.elapsedRealtime() + 120_000L
        installCommitted = false
        publish(State(Phase.INSTALLING, "Verifying the download before Android’s installation confirmation…", release))
        work = executor.submit {
            val installer = app.packageManager.packageInstaller
            var sessionId: Int? = null
            var committed = false
            try {
                val file = downloadedFile(app, release)
                verifyArchive(app, release, file, token)
                val parameters = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(app.packageName)
                    setSize(file.length())
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                }
                sessionId = installer.createSession(parameters)
                installer.openSession(sessionId).use { session ->
                    file.inputStream().use { input ->
                        session.openWrite("base.apk", 0, file.length()).use { output ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) { ensureCurrent(token); val count = input.read(buffer); if (count < 0) break; output.write(buffer, 0, count) }
                            session.fsync(output)
                        }
                    }
                    ensureCurrent(token)
                    if (!app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("session", sessionId).commit()) throw IOException("Couldn’t save the installation session.")
                    val callback = Intent(app, UpdateInstallReceiver::class.java).setAction("${app.packageName}.UPDATE_RESULT")
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val pending = PendingIntent.getBroadcast(app, sessionId, callback, flags)
                    synchronized(installLock) {
                        ensureCurrent(token)
                        session.commit(pending.intentSender)
                        committed = true
                        installCommitted = true
                    }
                }
            } catch (_: CancellationException) { /* An uncommitted session is abandoned below. */ }
            catch (error: Exception) { deliver(token, State(Phase.READY, readable(error, "Couldn’t start installation. Your current app is unchanged."), release)) }
            finally {
                if (!committed && sessionId != null) {
                    runCatching { installer.abandonSession(sessionId) }
                    val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    if (prefs.getInt("session", -1) == sessionId) prefs.edit().remove("session").apply()
                }
            }
        }
    }

    fun cancel() {
        synchronized(installLock) {
            if (state.phase == Phase.INSTALLING && installCommitted) return // Android owns cancellation after commit.
            if (state.phase !in setOf(Phase.CHECKING, Phase.DOWNLOADING, Phase.INSTALLING)) return
            val next = if (state.phase == Phase.INSTALLING) Phase.READY else if (state.release == null) Phase.IDLE else Phase.AVAILABLE
            generation.incrementAndGet(); work?.cancel(true); connection?.disconnect(); connection = null
            publish(State(next, "Canceled. Your installed app is unchanged.", state.release))
        }
    }

    fun installationResult(context: Context, sessionId: Int, status: Int): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (sessionId < 0 || prefs.getInt("session", -1) != sessionId) return false
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            installCommitted = true
            publish(state.copy(phase = Phase.INSTALLING, message = "Confirm or cancel the update in Android’s installer."))
        } else {
            installCommitted = false
            val success = status == PackageInstaller.STATUS_SUCCESS
            val message = when (status) {
                PackageInstaller.STATUS_SUCCESS -> "prettTV was updated successfully."
                PackageInstaller.STATUS_FAILURE_ABORTED -> "Installation canceled. Your installed app and settings are unchanged."
                PackageInstaller.STATUS_FAILURE_STORAGE -> "Android needs more free space. Your installed app is unchanged."
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Android rejected this incompatible update. Your installed app is unchanged."
                else -> "Android couldn’t install the update (status $status). Your installed app is unchanged."
            }
            prefs.edit().remove("session").putString("install_result", message).apply()
            publish(State(if (success) Phase.CURRENT else if (state.release != null) Phase.READY else Phase.FAILED, message, if (success) null else state.release))
        }
        return true
    }

    private fun verifyArchive(context: Context, release: UpdateRelease, file: File, token: Long) {
        require(file.isFile && file.length() in 1..UpdatePolicy.MAX_APK_BYTES) { "The downloaded APK is missing or invalid. Download it again." }
        val info = installed(context)
        UpdatePolicy.manifestError(release, context.packageName, version(info), fingerprints(info), channel)?.let { throw IOException(it) }
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val buffer = ByteArray(32 * 1024); while (true) { ensureCurrent(token); val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) } }
        val archive = context.packageManager.getPackageArchiveInfo(file.absolutePath, signatureFlags()) ?: throw IOException("Android could not read the downloaded APK.")
        val debug = signatures(archive).any { bytes ->
            val certificate = CertificateFactory.getInstance("X.509").generateCertificate(bytes.inputStream()) as X509Certificate
            certificate.subjectX500Principal.name.split(',').any { it.trim().equals("CN=Android Debug", true) }
        }
        UpdatePolicy.archiveError(release, archive.packageName, version(archive), fingerprints(archive),
            (archive.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_DEBUGGABLE != 0, debug, hex(digest.digest()), archive.versionName)?.let { throw IOException(it) }
    }

    private fun open(url: String, token: Long): HttpURLConnection {
        var address = url
        repeat(6) { hop ->
            ensureCurrent(token)
            require(UpdatePolicy.allowedDownloadHost(address, redirected = hop > 0)) { "The download redirected to an unsupported host." }
            val request = URL(address).openConnection() as HttpURLConnection
            connection = request
            request.connectTimeout = 8_000; request.readTimeout = 12_000; request.instanceFollowRedirects = false
            request.setRequestProperty("User-Agent", "prettTV-updater")
            request.setRequestProperty("Accept", "application/vnd.github+json, application/json, application/octet-stream")
            val status = try { request.responseCode } catch (error: Exception) { request.disconnect(); throw error }
            if (status in listOf(301, 302, 303, 307, 308)) {
                val location = request.getHeaderField("Location")
                request.disconnect()
                if (location == null) throw IOException("The download redirect is missing its destination.")
                address = URL(URL(address), location).toString()
            } else {
                if (status !in 200..299) { request.disconnect(); throw IOException(if (status == 403 || status == 429) "GitHub’s request limit was reached. Try again later." else "GitHub returned HTTP $status. Try again later.") }
                return request
            }
        }
        throw IOException("The download redirected too many times.")
    }

    private fun readText(url: String, limit: Int, token: Long): String {
        val net = open(url, token)
        try {
            require(net.contentLengthLong <= limit) { "The release response is too large." }
            val output = java.io.ByteArrayOutputStream()
            net.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) { ensureCurrent(token); val count = input.read(buffer); if (count < 0) break; require(output.size() + count <= limit) { "The release response is too large." }; output.write(buffer, 0, count) }
            }
            return output.toString(Charsets.UTF_8.name())
        } finally { net.disconnect(); if (connection === net) connection = null }
    }

    private fun ensureCurrent(token: Long) {
        if (generation.get() != token || Thread.currentThread().isInterrupted) throw CancellationException()
        if (SystemClock.elapsedRealtime() > deadline) throw IOException("The update operation took too long. Try again later.")
    }
    private fun deliver(token: Long, value: State) { main.post { if (generation.get() == token) publish(value) } }
    private fun publish(value: State) { state = value; listeners.values.toList().forEach { listener -> runCatching { listener(value) } } }
    private fun readable(error: Exception, fallback: String): String = when (error) {
        is java.net.UnknownHostException, is java.net.SocketTimeoutException -> "The connection is unavailable or timed out. Try again when the TV is online."
        is IOException, is IllegalArgumentException -> error.message?.take(260) ?: fallback
        else -> fallback
    }
    private fun updateDirectory(context: Context): File = File(context.cacheDir, "official-updates").apply { if (!exists() && !mkdirs()) throw IOException("Update storage is unavailable.") }
    private fun downloadedFile(context: Context, release: UpdateRelease): File = File(updateDirectory(context), "${release.apkSha256.lowercase()}.apk")
    @Suppress("DEPRECATION") private fun installed(context: Context): PackageInfo = context.packageManager.getPackageInfo(context.packageName, signatureFlags())
    @Suppress("DEPRECATION") private fun signatureFlags(): Int = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    @Suppress("DEPRECATION") private fun signatures(info: PackageInfo): List<ByteArray> =
        (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)?.map { it.toByteArray() }.orEmpty()
    private fun fingerprints(info: PackageInfo): Set<String> = signatures(info).map { hex(MessageDigest.getInstance("SHA-256").digest(it)) }.toSet()
    @Suppress("DEPRECATION") private fun version(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
    private fun stored(release: UpdateRelease): JSONObject = JSONObject().put("packageName", release.packageName).put("versionCode", release.versionCode).put("versionName", release.versionName)
        .put("apkAsset", release.apkAsset).put("apkSha256", release.apkSha256).put("signingCertificateSha256", release.signingCertificateSha256).put("apkUrl", release.apkUrl).put("notes", release.notes)
    private fun parseStored(value: JSONObject) = UpdateRelease(value.getString("packageName"), value.getLong("versionCode"), value.getString("versionName"), value.getString("apkAsset"),
        value.getString("apkSha256"), value.getString("signingCertificateSha256"), value.getString("apkUrl"), value.optString("notes"))
}
