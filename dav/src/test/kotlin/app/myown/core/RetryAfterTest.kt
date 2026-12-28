package app.myown.core

import app.myown.core.dav.DavClient
import app.myown.core.dav.DavException
import app.myown.core.dav.NcAccount
import app.myown.core.dav.retryAfterSeconds
import app.myown.core.nextcloud.LoginFlow
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant

/** Délai Retry-After demandé par un serveur surchargé (429) ou en maintenance (503). */
class RetryAfterTest {
    private val server = MockWebServer()
    private val now = Instant.parse("2026-12-28T10:00:00Z").toEpochMilli()

    @After fun stop() = server.shutdown()

    private fun read(value: String?, nowMillis: Long = now): Long? = Response.Builder()
        .request(Request.Builder().url("https://example.org/").build())
        .protocol(Protocol.HTTP_1_1).code(503).message("")
        .apply { if (value != null) header("Retry-After", value) }
        .build().retryAfterSeconds(nowMillis)

    private fun answer(code: Int, retryAfter: String?) = server.enqueue(
        MockResponse().setResponseCode(code).apply { if (retryAfter != null) setHeader("Retry-After", retryAfter) },
    )

    private fun client() = DavClient(NcAccount(server.url("/").toString(), "alice", "secret"), "test")

    @Test fun delayInSeconds() {
        assertEquals(120L, read("120"))
        assertEquals(0L, read("0"))
    }

    @Test fun delayAsDate() {
        assertEquals(90L, read("Mon, 28 Dec 2026 10:01:30 GMT"))
        assertEquals("arrondi au-dessus", 90L, read("Mon, 28 Dec 2026 10:01:30 GMT", now + 1))
        assertEquals("date passée", 0L, read("Mon, 28 Dec 2026 09:00:00 GMT"))
    }

    @Test fun absentOrUnreadable() {
        assertNull(read(null))
        assertNull(read("soon"))
        assertNull(read("-5"))
    }

    @Test fun davRequestKeepsTheDelay() {
        answer(429, "30")
        val e = assertThrows(DavException::class.java) { runBlocking { client().delete(server.url("/x"), null) } }
        assertEquals(429, e.code)
        assertEquals(30L, e.retryAfterSeconds)
    }

    @Test fun davRequestWithoutDelay() {
        answer(503, null)
        val e = assertThrows(DavException::class.java) { runBlocking { client().delete(server.url("/x"), null) } }
        assertEquals(503, e.code)
        assertNull(e.retryAfterSeconds)
    }

    @Test fun nextcloudSignInKeepsTheDelay() {
        answer(503, "120")
        val e = assertThrows(DavException::class.java) {
            runBlocking { LoginFlow(userAgent = "test").start(server.url("/").toString()) }
        }
        assertEquals(120L, e.retryAfterSeconds)
    }
}
