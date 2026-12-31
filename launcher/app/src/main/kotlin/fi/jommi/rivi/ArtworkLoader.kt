package fi.jommi.rivi

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Two decoders. Only one may speculate, leaving capacity for the next visible card. */
class ArtworkLoader(context: Context) {
    private val app = context.applicationContext
    private val ui = Handler(Looper.getMainLooper())
    private val pool = ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, PriorityBlockingQueue<Runnable>()).apply {
        allowCoreThreadTimeOut(true)
    }
    private val disk = ArtworkDiskCache(File(app.cacheDir, "art"))
    internal val lowRam = app.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
    private val budget = ArtworkBudget(lowRam)
    // Leaving Home is routine. Drop decoded cache entries without starting the pressure cooldown.
    internal fun pruneHidden() = synchronized(lock) { memory.evictAll() }
    private val memory = object : LruCache<String, Bitmap>(budget.maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    @Volatile private var generation = 0
    private val lock = Any()
    private val pending = LinkedHashMap<String, Work>()
    private var speculative: Work? = null
    private var sequence = 0L

    interface Ticket { fun cancel(); fun promote() }
    private class Delivery(val callback: (Bitmap?) -> Unit) { @Volatile var cancelled = false }

    private inner class Work(
        val key: String, val url: String, val width: Int, val height: Int,
        var prefetch: Boolean, val order: Long, val epoch: Int
    ) : Runnable, Comparable<Work> {
        val deliveries = ArrayList<Delivery>()
        @Volatile var cancelled = false
        @Volatile var connection: HttpURLConnection? = null
        var submitted = false
        var finished = false
        override fun compareTo(other: Work) = compareValuesBy(this, other, { it.prefetch }, { it.order })
        override fun run() = decode(this)
    }

    // All queue bookkeeping, including shutdown, runs under lock. A cancelled worker may still
    // be in a provider read, so it holds its speculative slot until it really exits.
    private fun abandon(work: Work) {
        work.cancelled = true
        work.deliveries.clear()
        if (work.submitted && pool.remove(work) && speculative === work) speculative = null
        work.connection?.let { con -> deadlines.execute { con.disconnect() } }
    }

    private fun startNeighbour() {
        if (speculative != null || pool.isShutdown) return
        val next = pending.values.firstOrNull { it.prefetch && !it.submitted } ?: return
        speculative = next
        next.submitted = true
        pool.execute(next)
    }

    private fun makeVisible(work: Work) {
        if (!work.prefetch || work.finished) return
        val enqueue = !work.submitted || pool.remove(work)
        if (speculative === work) speculative = null
        work.prefetch = false
        if (enqueue) {
            work.submitted = true
            pool.execute(work)
        }
        startNeighbour()
    }

    fun cancel() = synchronized(lock) {
        generation++
        pending.values.forEach(::abandon)
        pending.clear()
    }

    fun close() {
        synchronized(lock) {
            cancel()
            pool.shutdownNow()
            memory.evictAll()
        }
        ui.removeCallbacksAndMessages(null)
    }

    fun trimTo(bytes: Int) = synchronized(lock) {
        val now = SystemClock.uptimeMillis()
        budget.trim(bytes, now)
        memory.trimToSize(budget.cacheLimit(now))
    }

    internal fun canPrefetch() = synchronized(lock) {
        budget.canPrefetch(SystemClock.uptimeMillis(), pending.values.count { !it.prefetch && !it.finished })
    }

    internal fun cachedBytes() = memory.size()
    internal fun pendingCount() = synchronized(lock) { pending.size }

    /** Identical requests share a decode. A newly visible subscriber promotes the shared job. */
    fun load(url: String, width: Int, height: Int, prefetch: Boolean = false, deliver: (Bitmap?) -> Unit): Ticket {
        val delivery = Delivery(deliver)
        val key = "$url:${width}x$height"
        val ticket = object : Ticket {
            override fun promote() {
                synchronized(lock) {
                    pending[key]?.takeIf { delivery in it.deliveries }?.let(::makeVisible)
                }
            }
            override fun cancel() {
                synchronized(lock) {
                    delivery.cancelled = true
                    val work = pending[key] ?: return
                    if (work.deliveries.remove(delivery) && work.deliveries.isEmpty()) {
                        pending.remove(key)
                        abandon(work)
                        startNeighbour()
                    }
                }
            }
        }
        if (url.isBlank() || width <= 0 || height <= 0) { deliver(null); return ticket }
        val hit = synchronized(lock) {
            if (pool.isShutdown) return ticket
            memory.get(key) ?: run {
                pending[key]?.let { work ->
                    work.deliveries.add(delivery)
                    if (!prefetch) makeVisible(work)
                    return ticket
                }
                // Cap both the priority queue and neighbours held outside the executor.
                if (pending.size >= 66 || (prefetch && pending.values.count { it.prefetch } >= 8)) null
                else {
                    val work = Work(key, url, width, height, prefetch, sequence++, generation)
                    work.deliveries.add(delivery)
                    pending[key] = work
                    if (prefetch) startNeighbour()
                    else {
                        work.submitted = true
                        pool.execute(work)
                    }
                    return ticket
                }
            }
        }
        deliver(hit)
        return ticket
    }

    private fun decode(work: Work) {
        var result: Bitmap? = null
        try {
            if (work.cancelled) return
            val bytes = read(work) ?: return
            if (work.cancelled) return
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) { disk.discard(work.url); return }
            val sample = synchronized(lock) {
                if (work.cancelled) return
                budget.sample(bounds.outWidth, bounds.outHeight, work.width, work.height, SystemClock.uptimeMillis())
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 }
            val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (image == null) { disk.discard(work.url); return }
            synchronized(lock) {
                if (work.cancelled || pending[work.key] !== work) return
                val limit = budget.cacheLimit(SystemClock.uptimeMillis())
                if (image.allocationByteCount <= limit) {
                    memory.put(work.key, image)
                    memory.trimToSize(limit)
                }
                result = image
            }
        } catch (_: Exception) { /* Keep the readable placeholder for unavailable artwork. */ }
        finally {
            synchronized(lock) {
                work.finished = true
                if (speculative === work) speculative = null
                startNeighbour()
                if (!work.cancelled) ui.post {
                    val listeners = synchronized(lock) {
                        if (pending[work.key] !== work) return@post
                        pending.remove(work.key)
                        work.deliveries.toList()
                    }
                    for (delivery in listeners) {
                        if (work.epoch == generation && !delivery.cancelled) delivery.callback(result)
                    }
                }
            }
        }
    }

    private fun read(work: Work): ByteArray? {
        val url = work.url
        val uri = Uri.parse(url)
        if (uri.scheme == "content" || uri.scheme == "android.resource")
            return app.contentResolver.openInputStream(uri)?.use { it.readBytesCapped(ArtworkDiskCache.IMAGE_LIMIT) }
        if (uri.scheme != "https") return null
        disk.read(url)?.let { return it }
        val bytes = download(work) ?: return null
        if (!work.cancelled) disk.write(url, bytes)
        return bytes
    }

    private fun download(work: Work): ByteArray? {
        var address = URL(work.url)
        val end = SystemClock.elapsedRealtime() + 8_000L
        repeat(4) {
            val remaining = end - SystemClock.elapsedRealtime()
            if (work.cancelled || remaining <= 0 || address.protocol != "https" || address.userInfo != null) return null
            val con = address.openConnection() as HttpURLConnection
            work.connection = con
            val timeout = deadlines.schedule({ con.disconnect() }, remaining, TimeUnit.MILLISECONDS)
            try {
                if (work.cancelled) return null
                con.connectTimeout = minOf(4000L, remaining).toInt()
                con.readTimeout = con.connectTimeout
                con.instanceFollowRedirects = false
                con.setRequestProperty("User-Agent", "prettTV/Artwork")
                when (con.responseCode) {
                    301, 302, 303, 307, 308 -> address = URL(address, con.getHeaderField("Location") ?: return null)
                    200 -> {
                        if (con.contentLengthLong > ArtworkDiskCache.IMAGE_LIMIT || work.cancelled) return null
                        val bytes = con.inputStream.use { it.readBytesCapped(ArtworkDiskCache.IMAGE_LIMIT) }
                        return bytes.takeIf { !work.cancelled && SystemClock.elapsedRealtime() < end }
                    }
                    else -> return null
                }
            } finally {
                timeout.cancel(false)
                work.connection = null
                con.disconnect()
            }
        }
        return null
    }

    private companion object {
        val deadlines = ScheduledThreadPoolExecutor(1) { task ->
            Thread(task, "pretttv-image-timeout").apply { isDaemon = true }
        }.apply { removeOnCancelPolicy = true }
    }
}
