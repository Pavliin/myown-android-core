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

/**
 * Tests contre un vrai Nextcloud. Ignorés sans les variables d'environnement :
 * NC_URL, NC_USER, NC_APP (mot de passe d'application) et NC_USER2 (destinataire des partages).
 */
class IntegrationTest {
    private val url = System.getenv("NC_URL")
    private val user = System.getenv("NC_USER")
    private val app = System.getenv("NC_APP")
    private val user2 = System.getenv("NC_USER2")

    private fun dav(): DavClient {
        assumeTrue("NC_URL absent : test d'intégration ignoré", url != null && user != null && app != null)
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
        if (user2 != null) {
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
}
