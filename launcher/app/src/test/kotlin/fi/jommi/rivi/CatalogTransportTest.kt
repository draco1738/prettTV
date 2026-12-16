package fi.jommi.rivi

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class CatalogTransportTest {
    private val address = "https://fixture.invalid/catalog"

    private open class Reply(
        url: URL,
        val body: String = "ok",
        val status: Int = 200,
        val redirect: String? = null
    ) : HttpURLConnection(url) {
        val closed = CountDownLatch(1)
        override fun getResponseCode() = status
        override fun getHeaderField(name: String?) = if (name == "Location") redirect else null
        override fun getContentLengthLong() = -1L
        override fun getInputStream(): InputStream = body.byteInputStream()
        override fun connect() {}
        override fun disconnect() { closed.countDown() }
        override fun usingProxy() = false
    }

    @Test fun redirectsHaveOneDeadlineAndRetainHttps() {
        val clock = AtomicLong()
        val opened = mutableListOf<Reply>()
        val transport = CatalogTransport(requestMillis = 2_000, nanoTime = clock::get) { url ->
            object : Reply(url, status = 302, redirect = "/follow") {
                override fun getResponseCode(): Int {
                    clock.addAndGet(1_100_000_000)
                    return status
                }
            }.also { opened.add(it) }
        }
        assertThrows(SocketTimeoutException::class.java) { transport.get(address, 10) }
        assertEquals(2, opened.size)
        assertEquals("/follow", opened.last().url.path)
        assertTrue(opened.all { it.closed.count == 0L && !it.instanceFollowRedirects })
        assertTrue(opened.last().readTimeout in 1..900)
    }

    @Test fun noDowngradesUserInfoOrRedirectLoops() {
        for (target in listOf("http://fixture.invalid/", "https://user@fixture.invalid/", null, "/again")) {
            var opened = 0
            val transport = CatalogTransport { url ->
                opened++
                Reply(url, status = 307, redirect = target)
            }
            assertThrows(IOException::class.java) { transport.get(address, 10) }
            assertEquals(if (target == "/again") 4 else 1, opened)
        }
    }

    @Test fun capsDeclaredAndActualBytes() {
        val tooLarge = object : Reply(URL(address)) {
            override fun getContentLengthLong() = 3L
            override fun getInputStream(): InputStream = error("Oversized body was opened")
        }
        assertThrows(IOException::class.java) { CatalogTransport { tooLarge }.get(address, 2) }
        assertTrue(tooLarge.closed.count == 0L)
        assertThrows(IOException::class.java) { CatalogTransport { Reply(it, "éé") }.get(address, 3) }
        assertEquals("éé", CatalogTransport { Reply(it, "éé") }.get(address, 4))
    }

    @Test fun dripFeedingBytesNeverRenewsTheDeadline() {
        val clock = AtomicLong()
        var count = 0
        val transport = CatalogTransport(requestMillis = 1_000, nanoTime = clock::get) { url ->
            object : Reply(url) {
                override fun getInputStream() = object : InputStream() {
                    override fun read(): Int = error("Read a buffer")
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        clock.addAndGet(400_000_000)
                        count++
                        return 1
                    }
                }
            }
        }
        assertThrows(SocketTimeoutException::class.java) { transport.get(address, 100) }
        assertEquals(3, count)
    }

    @Test fun budgetsAreSharedAcrossSourcesAndDoNotRollOver() {
        val clock = AtomicLong()
        var opened = 0
        val transport = CatalogTransport(batchMillis = 3_000, nanoTime = clock::get) {
            opened++
            Reply(it)
        }
        assertEquals("ok", transport.get(address, 10))
        clock.addAndGet(3_000_000_000)
        assertTrue(transport.exhausted())
        assertThrows(SocketTimeoutException::class.java) { transport.get(address, 10) }
        assertEquals(1, opened)
    }

    @Test fun cancellationUnblocksTheWorkerEvenWhenDisconnectAndHeadersAreStuck() {
        val entered = CountDownLatch(1)
        val disconnecting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val reply = object : Reply(URL(address)) {
            override fun getResponseCode(): Int {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                return 200
            }
            override fun disconnect() {
                disconnecting.countDown()
                release.await(5, TimeUnit.SECONDS)
                super.disconnect()
            }
        }
        val transport = CatalogTransport { reply }
        val result = FutureTask { runCatching { transport.get(address, 10) }.exceptionOrNull() }
        thread(isDaemon = true) { result.run() }
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            val cancel = FutureTask { transport.cancel() }
            thread(isDaemon = true) { cancel.run() }
            cancel.get(1, TimeUnit.SECONDS)
            assertTrue(result.get(1, TimeUnit.SECONDS) is InterruptedIOException)
            assertTrue(disconnecting.await(1, TimeUnit.SECONDS))
            assertEquals("new", CatalogTransport { Reply(it, "new") }.get(address, 10))
            assertThrows(InterruptedIOException::class.java) { transport.get(address, 10) }
        } finally { release.countDown() }
        assertTrue(reply.closed.await(2, TimeUnit.SECONDS))
    }

    @Test fun aBlockedBodyLosesItsRightToReturnEvenWhenTheSocketIgnoresDisconnect() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val reply = object : Reply(URL(address)) {
            override fun getInputStream(): InputStream {
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                return super.getInputStream()
            }
        }
        val transport = CatalogTransport(requestMillis = 400) { reply }
        try {
            assertThrows(SocketTimeoutException::class.java) { transport.get(address, 10) }
            assertEquals(0L, entered.count)
            assertTrue(reply.closed.await(2, TimeUnit.SECONDS))
        } finally { release.countDown() }
    }

    @Test fun rejectedOrSupersededPayloadsLeaveTheLastCatalogIntact() {
        var cached = "last good"
        assertThrows(IllegalArgumentException::class.java) {
            CatalogPayload.show("""{"id":9,"name":"Wrong show"}""", 8)
        }
        for (invalid in listOf("{}", """{"metas":[{"name":"No id"}]}""")) {
            assertThrows(IllegalArgumentException::class.java) {
                val fresh = CatalogPayload.cinemeta(invalid)
                CatalogWriteGate.commit({ true }) { cached = fresh.toString() }
            }
        }
        assertThrows(InterruptedIOException::class.java) {
            CatalogWriteGate.commit({ false }) { cached = "old worker" }
        }
        assertEquals("last good", cached)
        assertEquals(0, CatalogPayload.cinemeta("""{"metas":[]}""").getJSONArray("metas").length())
        CatalogWriteGate.commit({ true }) {
            cached = CatalogPayload.show("""{"id":8,"name":"Updated"}""", 8).getString("name")
        }
        assertEquals("Updated", cached)
    }
}
