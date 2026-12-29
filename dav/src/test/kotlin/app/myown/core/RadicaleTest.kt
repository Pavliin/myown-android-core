package app.myown.core

import app.myown.core.dav.CalDavClient
import app.myown.core.dav.CardDavClient
import app.myown.core.dav.DavClient
import app.myown.core.dav.DavException
import app.myown.core.dav.NcAccount
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalFactory
import app.myown.core.ical.ICalParser
import app.myown.core.ical.master
import app.myown.core.ical.summary
import app.myown.core.vcard.Contact
import app.myown.core.vcard.Name
import app.myown.core.vcard.Typed
import app.myown.core.vcard.VCard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Tests contre un serveur Radicale (CalDAV et CardDAV sans rien de Nextcloud), ignorés sans
 * RADICALE_URL, RADICALE_USER et RADICALE_PASSWORD. `scripts/ci/radicale.sh` en démarre un.
 */
class RadicaleTest {
    private val url = System.getenv("RADICALE_URL")
    private val user = System.getenv("RADICALE_USER")
    private val password = System.getenv("RADICALE_PASSWORD")

    private fun dav(): DavClient {
        requireServer("RADICALE_URL", url != null && user != null && password != null)
        return DavClient(NcAccount(url, user, password), "MyOwn tests")
    }

    /** Création, modification, refus d'un ETag périmé et suppression, vus par la synchro. */
    private fun calDavRoundTrip(type: String) = runBlocking {
        val cal = CalDavClient(dav())
        val list = cal.createCalendar("test-${type.lowercase()}-${System.nanoTime()}", "Test $type", "#0082C9", listOf(type))
        val info = cal.listCalendars().single { it.url == list }
        assertEquals("Test $type", info.displayName)
        assertEquals(type == "VTODO", info.supportsTodos)
        assertEquals(type == "VEVENT", info.supportsEvents)
        assertTrue(info.writable)
        val empty = cal.sync(list, null)
        assertEquals(0, empty.changed.size)

        val c = ICalFactory.newComponent(type)
        c.summary = "Élément d'essai"
        ICalDate.Day(LocalDate.of(2026, 12, 31)).writeTo(c, "DTSTART")
        val href = list + c.value("UID") + ".ics"
        cal.put(href, ICalFactory.newCalendar(c).serialize(), null)
        val created = cal.sync(list, empty.newToken)
        assertEquals("Élément d'essai", ICalParser.parse(created.changed.single().data!!).master(type)!!.summary)

        c.summary = "Élément modifié"
        cal.put(href, ICalFactory.newCalendar(c).serialize(), created.changed.single().etag)
        val updated = cal.sync(list, created.newToken)
        assertEquals("Élément modifié", ICalParser.parse(updated.changed.single().data!!).master(type)!!.summary)
        val stale = assertThrows(DavException::class.java) {
            runBlocking { cal.put(href, ICalFactory.newCalendar(c).serialize(), created.changed.single().etag) }
        }
        assertEquals(412, stale.code)

        cal.delete(href, updated.changed.single().etag)
        val deleted = cal.sync(list, updated.newToken)
        assertEquals(0, deleted.changed.size)
        assertEquals(cal.dav.resolve(href), cal.dav.resolve(deleted.deletedHrefs.single()))
        cal.dav.delete(cal.dav.resolve(list), null)
    }

    @Test fun events() = calDavRoundTrip("VEVENT")

    @Test fun tasks() = calDavRoundTrip("VTODO")

    @Test fun contacts() = runBlocking {
        val card = CardDavClient(dav())
        val book = card.createAddressBook("test-${System.nanoTime()}", "Carnet d'essai")
        assertTrue(card.listAddressBooks().single { it.url == book }.writable)
        val empty = card.sync(book, null)
        assertEquals(0, empty.changed.size)

        val c = Contact(name = Name(given = "Zoé", family = "Essai"), phones = listOf(Typed("+33600000000", Typed.CELL)))
        val href = book + c.uid + ".vcf"
        card.put(href, VCard.write(c, null), null)
        val created = card.sync(book, empty.newToken)
        val first = created.changed.single()
        assertEquals(c.copy(formattedName = "Zoé Essai"), VCard.read(first.data!!))

        card.put(href, VCard.write(c.copy(note = "modifié"), first.data), first.etag)
        val updated = card.sync(book, created.newToken)
        assertEquals("modifié", VCard.read(updated.changed.single().data!!).note)

        card.delete(href, updated.changed.single().etag)
        assertNull(card.get(href))
        assertEquals(1, card.sync(book, updated.newToken).deletedHrefs.size)
        card.dav.delete(card.dav.resolve(book), null)
    }
}
