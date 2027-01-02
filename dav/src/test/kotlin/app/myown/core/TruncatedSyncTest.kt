package app.myown.core

import app.myown.core.dav.CalDavClient
import app.myown.core.dav.CardDavClient
import app.myown.core.dav.DavClient
import app.myown.core.dav.NcAccount
import app.myown.core.dav.SyncResult
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Serveur qui répond à `sync-collection` en plusieurs morceaux (RFC 6578 §3.6). */
class TruncatedSyncTest {
    private val server = MockWebServer()
    private val asked = mutableListOf<String>()

    @After fun stop() = server.shutdown()

    private val ok = "<d:propstat><d:prop><d:getetag>\"e\"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat>"
    private val gone = "<d:status>HTTP/1.1 404 Not Found</d:status>"
    private val more = "<d:response><d:href>/c/</d:href><d:status>HTTP/1.1 507 Insufficient Storage</d:status></d:response>"
    private fun item(href: String, what: String = ok) = "<d:response><d:href>$href</d:href>$what</d:response>"
    private fun multistatus(content: String) = MockResponse().setResponseCode(207)
        .setBody("""<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">$content</d:multistatus>""")

    /** [pages] : réponse à chaque jeton ; un multiget renvoie tous les objets demandés. */
    private fun serve(pages: Map<String, MockResponse>) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body.readUtf8()
                if ("sync-collection" !in body) {
                    return multistatus(Regex("<d:href>(.*?)</d:href>").findAll(body).joinToString("") { item(it.groupValues[1]) })
                }
                val token = body.substringAfter("<d:sync-token>").substringBefore("</d:sync-token>")
                asked += token
                return pages.getValue(token)
            }
        }
        server.start()
    }

    private fun client() = DavClient(NcAccount(server.url("/").toString(), "alice", "secret"), "test")
    private fun caldav(token: String?): SyncResult = runBlocking { CalDavClient(client()).sync("/c/", token) }
    private fun carddav(token: String?): SyncResult = runBlocking { CardDavClient(client()).sync("/c/", token) }

    private fun threePages(ext: String) = mapOf(
        "" to multistatus(item("/c/a.$ext") + item("/c/b.$ext") + more + "<d:sync-token>t1</d:sync-token>"),
        "t1" to multistatus(item("/c/c.$ext") + item("/c/x.$ext", gone) + more + "<d:sync-token>t2</d:sync-token>"),
        // b, reçu dans le premier morceau, a été supprimé depuis.
        "t2" to multistatus(item("/c/d.$ext") + item("/c/b.$ext", gone) + "<d:sync-token>t3</d:sync-token>"),
    )

    private fun checkThreePages(r: SyncResult, ext: String) {
        assertEquals(listOf("/c/a.$ext", "/c/c.$ext", "/c/d.$ext"), r.changed.map { it.href })
        assertEquals(listOf("/c/x.$ext", "/c/b.$ext"), r.deletedHrefs)
        assertEquals("t3", r.newToken)
        assertTrue(r.fullResync)
        assertEquals(listOf("", "t1", "t2"), asked)
    }

    @Test fun calDavReadsEveryPage() { serve(threePages("ics")); checkThreePages(caldav(null), "ics") }

    @Test fun cardDavReadsEveryPage() { serve(threePages("vcf")); checkThreePages(carddav(null), "vcf") }

    @Test fun sameTokenDoesNotLoop() {
        val stuck = multistatus(item("/c/a.ics") + more + "<d:sync-token>t1</d:sync-token>")
        serve(mapOf("t1" to stuck))
        val r = caldav("t1")
        assertEquals(1, r.changed.size)
        assertEquals("t1", r.newToken)
        assertEquals(listOf("t1"), asked)
    }

    @Test fun rejectedTokenRestartsFromScratch() {
        serve(threePages("ics") + ("old" to MockResponse().setResponseCode(403)))
        val r = caldav("old")
        assertEquals(3, r.changed.size)
        assertTrue(r.fullResync)
        assertEquals(listOf("old", "", "t1", "t2"), asked)
    }
}
