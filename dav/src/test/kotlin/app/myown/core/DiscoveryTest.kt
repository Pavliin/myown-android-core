package app.myown.core

import app.myown.core.dav.DavClient
import app.myown.core.dav.DavDiscovery
import app.myown.core.dav.DavDiscovery.Service
import app.myown.core.dav.DavException
import app.myown.core.dav.NcAccount
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Découverte CalDAV/CardDAV sur des serveurs aux dispositions différentes (Radicale, Baïkal, Nextcloud). */
class DiscoveryTest {
    private val server = MockWebServer()

    @After fun stop() = server.shutdown()

    private fun ms(href: String, prop: String) = MockResponse().setResponseCode(207)
        .setHeader("Content-Type", "application/xml; charset=utf-8")
        .setBody(
            """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:card="urn:ietf:params:xml:ns:carddav">
            <d:response><d:href>$href</d:href><d:propstat><d:prop>$prop</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response></d:multistatus>""",
        )

    private fun serve(routes: (RecordedRequest) -> MockResponse?) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = routes(request) ?: MockResponse().setResponseCode(404)
        }
        server.start()
    }

    private fun client(path: String) = DavClient(NcAccount(server.url(path).toString(), "alice", "secret"), "test")

    private fun RecordedRequest.wants(p: String) = body.clone().readUtf8().contains(p)

    @Test fun radicaleAtRootThroughWellKnown() {
        serve { r ->
            when {
                r.path == "/.well-known/caldav" -> MockResponse().setResponseCode(301).setHeader("Location", "/")
                r.path == "/" -> ms("/", "<d:current-user-principal><d:href>/alice/</d:href></d:current-user-principal>")
                r.path == "/alice/" && r.wants("displayname") -> ms("/alice/", "<d:displayname>Alice</d:displayname>")
                r.path == "/alice/" -> ms("/alice/", "<c:calendar-home-set><d:href>/alice/</d:href></c:calendar-home-set>")
                else -> null
            }
        }
        runBlocking {
            val dav = client("/")
            assertEquals("Alice", DavDiscovery.principal(dav, Service.CALDAV).displayName)
            assertEquals(server.url("/alice/"), DavDiscovery.home(dav, Service.CALDAV))
        }
    }

    @Test fun baikalUnderAPath() {
        serve { r ->
            when {
                r.path == "/dav.php/" -> ms("/dav.php/", "<d:current-user-principal><d:href>/dav.php/principals/alice/</d:href></d:current-user-principal>")
                r.path == "/dav.php/principals/alice/" && r.wants("addressbook-home-set") ->
                    ms("/dav.php/principals/alice/", "<card:addressbook-home-set><d:href>/dav.php/addressbooks/alice/</d:href></card:addressbook-home-set>")
                r.path == "/dav.php/principals/alice/" -> ms("/dav.php/principals/alice/", "")
                else -> null
            }
        }
        runBlocking { assertEquals(server.url("/dav.php/addressbooks/alice/"), DavDiscovery.home(client("/dav.php"), Service.CARDDAV)) }
    }

    @Test fun wellKnownRedirectToAnotherHostFallsBack() {
        // La redirection perd les identifiants (autre hôte) : 401, puis /remote.php/dav/ répond.
        val other = MockWebServer().apply { dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = MockResponse().setResponseCode(401)
        } }
        other.start()
        serve { r ->
            when {
                r.path == "/.well-known/caldav" -> MockResponse().setResponseCode(301).setHeader("Location", other.url("/remote.php/dav/").toString())
                r.path == "/remote.php/dav/" -> ms("/remote.php/dav/", "<d:current-user-principal><d:href>/remote.php/dav/principals/users/alice/</d:href></d:current-user-principal>")
                r.path!!.startsWith("/remote.php/dav/principals/") -> ms(r.path!!, "")
                else -> null
            }
        }
        runBlocking { assertEquals(server.url("/remote.php/dav/principals/users/alice/"), DavDiscovery.principal(client("/"), Service.CALDAV).url) }
        other.shutdown()
    }

    @Test fun nextcloudWithoutWellKnown() {
        serve { r ->
            when {
                r.path == "/remote.php/dav/" -> ms("/remote.php/dav/", "<d:current-user-principal><d:href>/remote.php/dav/principals/users/alice/</d:href></d:current-user-principal>")
                r.path == "/remote.php/dav/principals/users/alice/" && r.wants("calendar-home-set") ->
                    ms("/remote.php/dav/principals/users/alice/", "<c:calendar-home-set><d:href>/remote.php/dav/calendars/alice/</d:href></c:calendar-home-set>")
                r.path == "/remote.php/dav/principals/users/alice/" -> ms("/remote.php/dav/principals/users/alice/", "")
                r.path == "/" -> MockResponse().setResponseCode(200).setBody("<html></html>")
                else -> null
            }
        }
        runBlocking { assertEquals(server.url("/remote.php/dav/calendars/alice/"), DavDiscovery.home(client("/"), Service.CALDAV)) }
    }

    @Test fun wrongPasswordIsReported() {
        serve { MockResponse().setResponseCode(401) }
        val e = assertThrows(DavException::class.java) { runBlocking { DavDiscovery.principal(client("/"), Service.CALDAV) } }
        assertEquals(401, e.code)
    }
}
