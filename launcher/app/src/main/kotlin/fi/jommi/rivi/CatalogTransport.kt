package fi.jommi.rivi

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference

/**
 * One serial refresh owns one transport. A slow DNS lookup, header, read or disconnect
 * cannot pin the content worker. Only the waiting worker can take a result to the cache.
 */
internal class CatalogTransport(
    private val requestMillis: Long = 6_000,
    private val batchMillis: Long = 20_000,
    private val nanoTime: () -> Long = System::nanoTime,
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val running = AtomicReference<Flight?>()
    @Volatile private var cancelled = false
    private var started: Long? = null

    // Cancelling from Home never waits for a socket, reads Android state or joins a thread.
    fun cancel() {
        cancelled = true
        running.getAndSet(null)?.abort()
    }

    fun exhausted(): Boolean = cancelled || started?.let {
        nanoTime() - it >= TimeUnit.MILLISECONDS.toNanos(batchMillis)
    } == true

    fun get(url: String, limit: Int): String {
        require(limit > 0)
        if (cancelled) throw InterruptedIOException("Catalog refresh cancelled")
        val now = nanoTime()
        val first = started ?: now.also { started = it }
        val left = TimeUnit.MILLISECONDS.toNanos(batchMillis) - (now - first)
        val deadline = now + minOf(left, TimeUnit.MILLISECONDS.toNanos(requestMillis))
        val call = Flight(deadline, url, limit)
        check(running.compareAndSet(null, call)) { "Catalog requests must be serial" }
        try {
            if (cancelled) throw InterruptedIOException("Catalog refresh cancelled")
            call.remaining()
            network.execute(call.task)
            val value = call.task.get(call.remaining(), TimeUnit.NANOSECONDS)
            call.remaining()
            return value
        } catch (_: TimeoutException) {
            throw SocketTimeoutException("Catalog response deadline exceeded")
        } catch (_: CancellationException) {
            throw InterruptedIOException("Catalog refresh cancelled")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("Catalog worker interrupted")
        } catch (_: RejectedExecutionException) {
            throw IOException("Catalog network busy")
        } catch (error: ExecutionException) {
            throw error.cause ?: error
        } finally {
            if (!call.task.isDone) call.abort()
            running.compareAndSet(call, null)
        }
    }

    private inner class Flight(private val deadline: Long, url: String, limit: Int) {
        @Volatile private var connection: HttpURLConnection? = null
        val task = FutureTask { fetch(url, limit) }

        fun abort() {
            if (!task.cancel(false)) return
            network.remove(task)
            val socket = connection ?: return
            // Some HTTP stacks block even on disconnect. An exhausted cleanup pool
            // leaves cleanup to the request's finally block, never to the UI thread.
            try {
                disconnects.execute { runCatching { socket.disconnect() } }
            } catch (_: RejectedExecutionException) { /* Bounded pool is full. */ }
        }

        fun remaining(): Long {
            if (cancelled || task.isCancelled) throw InterruptedIOException("Catalog refresh cancelled")
            val nanos = deadline - nanoTime()
            if (nanos <= 0) throw SocketTimeoutException("Catalog response deadline exceeded")
            return nanos
        }

        private fun timeout() = TimeUnit.NANOSECONDS.toMillis(remaining()).coerceIn(1, 4_000).toInt()

        private fun fetch(initial: String, limit: Int): String {
            var address = URL(initial)
            repeat(4) {
                remaining()
                if (address.protocol != "https" || address.userInfo != null) throw IOException("Unsupported catalog address")
                val con = open(address)
                connection = con
                try {
                    con.connectTimeout = timeout()
                    con.readTimeout = timeout()
                    con.instanceFollowRedirects = false
                    con.setRequestProperty("User-Agent", "prettTV/Catalog")
                    con.setRequestProperty("Accept", "application/json")
                    when (val status = con.responseCode) {
                        301, 302, 303, 307, 308 -> {
                            remaining()
                            address = URL(address, con.getHeaderField("Location") ?: throw IOException("Missing redirect"))
                        }
                        200 -> {
                            remaining()
                            if (con.contentLengthLong > limit) throw IOException("Catalog response too large")
                            return con.inputStream.use { stream ->
                                val output = ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    remaining()
                                    val count = stream.read(buffer)
                                    if (count < 0) break
                                    if (count > limit - output.size()) throw IOException("Catalog response too large")
                                    output.write(buffer, 0, count)
                                }
                                remaining()
                                output.toString("UTF-8")
                            }
                        }
                        else -> throw IOException("Catalog HTTP $status")
                    }
                } finally {
                    try { con.disconnect() } finally { connection = null }
                }
            }
            throw IOException("Too many catalog redirects")
        }
    }

    companion object {
        // Process-wide bounds also cover Home activity recreation and misbehaving HTTP stacks.
        private fun pool(size: Int, name: String) = ThreadPoolExecutor(
            size, size, 30, TimeUnit.SECONDS, ArrayBlockingQueue(2),
            { task -> Thread(task, name).apply { isDaemon = true } }, ThreadPoolExecutor.AbortPolicy()
        ).apply { allowCoreThreadTimeOut(true) }

        private val network = pool(2, "pretttv-catalog-http")
        private val disconnects = pool(1, "pretttv-catalog-close")
    }
}
