package app.myown.core

import app.myown.core.dav.CalDavClient
import app.myown.core.dav.CardDavClient
import app.myown.core.vcard.Contact
import app.myown.core.vcard.Name
import app.myown.core.vcard.Typed
import app.myown.core.vcard.VCard
import app.myown.core.dav.DavClient
import app.myown.core.dav.DavException
import app.myown.core.dav.NcAccount
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalFactory
import app.myown.core.ical.ICalParser
import app.myown.core.ical.master
import app.myown.core.ical.summary
import app.myown.core.nextcloud.FilesClient
import app.myown.core.nextcloud.OcsClient
import app.myown.core.nextcloud.Permission
import app.myown.core.nextcloud.ShareType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.LocalDate

/** Sans serveur, le test est ignoré, ou échoue si INTEGRATION_REQUIRED est posé (CI). */
internal fun requireServer(name: String, present: Boolean) {
    if (System.getenv("INTEGRATION_REQUIRED") != null) assertTrue("$name absent : serveur de test attendu", present)
    assumeTrue("$name absent : test d'intégration ignoré", present)
}

/**
 * Tests contre un vrai Nextcloud. Ignorés sans les variables d'environnement :
 * NC_URL, NC_USER, NC_APP (mot de passe d'application) et NC_USER2 (destinataire des partages).
 * La CI les fournit et pose INTEGRATION_REQUIRED=1 : un test sans serveur y échoue au lieu d'être ignoré.
 */
class IntegrationTest {
    private val url = System.getenv("NC_URL")
    private val user = System.getenv("NC_USER")
    private val app = System.getenv("NC_APP")
    private val user2 = System.getenv("NC_USER2")

    private fun dav(): DavClient {
        requireServer("NC_URL", url != null && user != null && app != null && user2 != null)
        return DavClient(NcAccount(url, user, app), "MyOwn tests")
    }

    @Test fun calDavRoundTrip() = runBlocking {
        val cal = CalDavClient(dav())
        val listUrl = cal.createCalendar("myown-test-${System.currentTimeMillis()}", "Test MyOwn", "#0082C9", listOf("VTODO"))
        val lists = cal.listCalendars()
        val info = lists.first { it.url == listUrl }
        assertTrue(info.supportsTodos)
        assertTrue(!info.supportsEvents)
        assertTrue(info.writable)

        val first = cal.sync(listUrl, null)
        assertEquals(0, first.changed.size)

        val todo = ICalFactory.newComponent("VTODO")
        todo.summary = "Tâche d'intégration"
        ICalDate.Day(LocalDate.now().plusDays(3)).writeTo(todo, "DUE")
        val href = listUrl + todo.value("UID") + ".ics"
        val etag = cal.put(href, ICalFactory.newCalendar(todo).serialize(), null)

        val delta = cal.sync(listUrl, first.newToken)
        assertEquals(1, delta.changed.size)
        // Synchro par ETags (abonnements) : tout au départ, rien ensuite, la suppression à la fin.
        val byEtags = cal.syncByEtags(listUrl, emptyMap())
        assertEquals(1, byEtags.changed.size)
        val known = mapOf(cal.dav.resolve(byEtags.changed[0].href).toString() to byEtags.changed[0].etag)
        assertEquals(0, cal.syncByEtags(listUrl, known).changed.size)
        assertEquals(1, cal.syncByEtags(listUrl, known + ("${listUrl}absent.ics" to "\"x\"")).deletedHrefs.size)
        val got = ICalParser.parse(delta.changed[0].data!!).master("VTODO")!!
        assertEquals("Tâche d'intégration", got.summary)

        // Écriture avec un ETag périmé : le serveur doit refuser (412).
        try {
            cal.put(href, ICalFactory.newCalendar(todo).serialize(), "\"perime\"")
            fail("412 attendu")
        } catch (e: DavException) { assertEquals(412, e.code) }

        cal.delete(href, etag ?: delta.changed[0].etag)
        val after = cal.sync(listUrl, delta.newToken)
        assertEquals(1, after.deletedHrefs.size)
        cal.dav.delete(cal.dav.resolve(listUrl), null)
    }

    @Test fun filesAndShares() = runBlocking {
        val d = dav()
        val files = FilesClient(d)
        val ocs = OcsClient(d)
        val notes = ocs.notesPath()
        val path = "$notes/Test MyOwn ${System.currentTimeMillis()}.md"
        files.mkdirs(notes)
        val etag = files.write(path, "---\ntags: [test]\n---\n- [ ] lait", null)
        val (content, _) = files.read(path)
        assertTrue(content.contains("lait"))
        assertTrue(files.list(notes).any { it.path == path })
        files.write(path, content + "\n- [ ] pain", etag)
        user2.let { user2 ->
            val sharees = ocs.searchSharees(user2)
            assertTrue(sharees.any { it.shareWith == user2 })
            val share = ocs.createShare("/$path", ShareType.USER, user2, Permission.EDIT)
            assertTrue(share.canEdit)
            val ro = ocs.updateShare(share.id, Permission.READ_ONLY)
            assertTrue(!ro.canEdit)
            assertEquals(1, ocs.sharesOf("/$path").size)
            ocs.deleteShare(share.id)
        }
        files.delete(path, null)
    }

    @Test fun cardDavRoundTrip() = runBlocking {
        val card = CardDavClient(dav())
        val book = card.listAddressBooks().firstOrNull { it.writable && !it.isSystem }
            ?: card.createAddressBook("contacts", "Contacts").let { url -> card.listAddressBooks().first { it.url == url } }
        assertTrue(card.listAddressBooks().filter { it.isSystem }.none { it.writable })
        val first = card.sync(book.url, null)

        val c = Contact(name = Name(given = "Test", family = "MyOwn"), phones = listOf(Typed("+33600000000", Typed.CELL)))
        val href = book.url.trimEnd('/') + "/" + c.uid + ".vcf"
        val etag = card.put(href, VCard.write(c, null), null)

        val delta = card.sync(book.url, first.newToken)
        val got = delta.changed.single { it.href.endsWith(c.uid + ".vcf") }
        assertEquals(c.copy(formattedName = "Test MyOwn"), VCard.read(got.data!!))

        // Mise à jour avec l'ETag courant, puis refus d'un ETag périmé.
        val etag2 = card.put(href, VCard.write(c.copy(note = "modifié"), got.data), etag ?: got.etag)
        try { card.put(href, VCard.write(c, got.data), "\"perime\""); fail("412 attendu") } catch (e: DavException) { assertEquals(412, e.code) }

        card.delete(href, etag2)
        assertEquals(null, card.get(href))
        val after = card.sync(book.url, delta.newToken)
        assertTrue(after.deletedHrefs.any { it.endsWith(c.uid + ".vcf") })
    }
    /** Un abonnement (« Nouvel abonnement depuis un lien ») doit apparaître en agenda en lecture seule. */
    @Test fun subscriptionListedReadOnly() = runBlocking {
        val cal = CalDavClient(dav())
        val url = cal.calendarHome().resolve("myown-sub-${System.currentTimeMillis()}/")!!
        cal.dav.mkcol(url, "MKCOL", """<?xml version="1.0"?>
<d:mkcol xmlns:d="DAV:" xmlns:cs="http://calendarserver.org/ns/"><d:set><d:prop>
  <d:resourcetype><d:collection/><cs:subscribed/></d:resourcetype>
  <d:displayname>Abonnement de test</d:displayname>
  <cs:source><d:href>http://localhost/inexistant.ics</d:href></cs:source>
</d:prop></d:set></d:mkcol>""")
        try {
            val info = cal.listCalendars().first { it.url == url.toString() }
            assertEquals("Abonnement de test", info.displayName)
            assertTrue(info.isSubscription)
            assertTrue(info.supportsEvents)
            assertTrue(!info.supportsTodos)
            assertTrue(!info.writable)
            assertTrue(cal.listCalendars().filter { it.writable }.none { it.isSubscription })
            assertEquals(0, cal.sync(info.url, null).changed.size)
        } finally {
            cal.dav.delete(url, null)
        }
    }
}
