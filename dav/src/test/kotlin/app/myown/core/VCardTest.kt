package app.myown.core

import app.myown.core.vcard.Address
import app.myown.core.vcard.Name
import app.myown.core.vcard.Typed
import app.myown.core.vcard.VCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VCardTest {
    // Forme écrite par le web Contacts de Nextcloud (et par un iPhone pour les groupes item1.*).
    private val nc = """
        BEGIN:VCARD
        VERSION:3.0
        PRODID:-//Sabre//Sabre VObject 4.5.6//EN
        UID:3f2b-uid
        FN:Claire Martin
        N:Martin;Claire;;Dr;
        NICKNAME:Clacla
        ORG:Hôpital Nord;Pédiatrie
        TITLE:Médecin
        TEL;TYPE=CELL:+33 6 12 34 56 78
        TEL;TYPE="HOME,VOICE":01 23 45 67 89
        item1.TEL:+33 1 98 76 54 32
        item1.X-ABLABEL:Cabinet
        EMAIL;TYPE=INTERNET,HOME:claire@example.org
        ADR;TYPE=HOME:;;12 rue des Lilas\, bât. B;Lyon;;69003;France
        BDAY:--0412
        NOTE:Allergique aux noix\nRappeler en janvier
        URL:https://claire.example.org
        CATEGORIES:Famille,Médecins
        X-SOCIALPROFILE;TYPE=mastodon:https://mamot.fr/@claire
        PHOTO;ENCODING=b;TYPE=JPEG:/9j/4AAQSkZJRg==
        END:VCARD
    """.trimIndent().replace("\n", "\r\n")

    @Test fun readsNextcloudCard() {
        val c = VCard.read(nc)
        assertEquals("3f2b-uid", c.uid)
        assertEquals("Claire Martin", c.formattedName)
        assertEquals(Name("Dr", "Claire", null, "Martin", null), c.name)
        assertEquals("Hôpital Nord", c.organization)
        assertEquals("Pédiatrie", c.department)
        assertEquals(
            listOf(Typed("+33 6 12 34 56 78", Typed.CELL), Typed("01 23 45 67 89", Typed.HOME), Typed("+33 1 98 76 54 32", Typed.custom("Cabinet"))),
            c.phones,
        )
        assertEquals(listOf(Typed("claire@example.org", Typed.HOME)), c.emails)
        assertEquals(Address(Typed.HOME, street = "12 rue des Lilas, bât. B", city = "Lyon", postcode = "69003", country = "France"), c.addresses.single())
        assertEquals("--04-12", c.birthday)
        assertEquals("Allergique aux noix\nRappeler en janvier", c.note)
        assertEquals(listOf("https://claire.example.org"), c.websites)
        assertTrue(c.photo!!.isNotEmpty())
    }

    @Test fun unchangedContactKeepsEveryLine() {
        val out = VCard.write(VCard.read(nc), nc)
        val keep = nc.lines().filter { it.isNotBlank() }
        // Noms de propriétés insensibles à la casse (le parseur les écrit en majuscules).
        for (line in keep) assertTrue("ligne perdue : $line", out.contains(line.trim().replaceFirst("item1.", "ITEM1.")))
        assertTrue(out.contains("PHOTO;ENCODING=b;TYPE=JPEG:/9j/4AAQSkZJRg=="))
        assertEquals(VCard.read(nc), VCard.read(out))
    }

    @Test fun editKeepsUnknownAndChangesOnlyWhatChanged() {
        val c = VCard.read(nc)
        val edited = c.copy(
            phones = c.phones.drop(1) + Typed("07 00 00 00 00", Typed.CELL),
            emails = c.emails + Typed("c.martin@hopital.fr", Typed.WORK),
            birthday = "1985-04-12",
        )
        val out = VCard.write(edited, nc)
        // Inconnus intacts.
        assertTrue(out.contains("CATEGORIES:Famille,Médecins"))
        assertTrue(out.contains("X-SOCIALPROFILE;TYPE=mastodon:https://mamot.fr/@claire"))
        // Lignes inchangées réutilisées telles quelles, libellé compris.
        assertTrue(out.contains("TEL;TYPE=\"HOME,VOICE\":01 23 45 67 89"))
        assertTrue(out.contains("ITEM1.TEL:+33 1 98 76 54 32"))
        assertTrue(out.contains("ITEM1.X-ABLABEL:Cabinet"))
        // Supprimé / ajouté.
        assertFalse(out.contains("+33 6 12 34 56 78"))
        assertTrue(out.contains("TEL;TYPE=CELL:07 00 00 00 00"))
        assertTrue(out.contains("EMAIL;TYPE=INTERNET,WORK:c.martin@hopital.fr"))
        assertTrue(out.contains("BDAY:1985-04-12"))
        assertEquals(edited, VCard.read(out))
    }

    @Test fun customLabelOnNewPhoneGetsItsOwnGroup() {
        val c = VCard.read(nc)
        val out = VCard.write(c.copy(phones = c.phones + Typed("05 55 55 55 55", Typed.custom("Chalet"))), nc)
        assertTrue(out.contains("ITEM2.TEL;TYPE=VOICE") || out.contains("ITEM2.TEL:05 55 55 55 55"))
        assertTrue(out.contains("ITEM2.X-ABLABEL:Chalet"))
        assertEquals(Typed("05 55 55 55 55", Typed.custom("Chalet")), VCard.read(out).phones.last())
    }

    @Test fun newContactIsValidVCard3() {
        val out = VCard.write(app.myown.core.vcard.Contact(uid = "new-1", name = Name(given = "Paul", family = "Durand"), phones = listOf(Typed("0600", Typed.CELL))), null)
        assertTrue(out.startsWith("BEGIN:VCARD\r\nVERSION:3.0\r\n"))
        assertTrue(out.contains("UID:new-1"))
        assertTrue(out.contains("FN:Paul Durand"))
        assertTrue(out.contains("N:Durand;Paul;;;"))
        assertTrue(out.trimEnd().endsWith("END:VCARD"))
    }

    @Test fun removingPhotoAndFields() {
        val c = VCard.read(nc)
        val out = VCard.write(c.copy(photo = null, note = null, nickname = null), nc)
        assertFalse(out.contains("PHOTO"))
        assertFalse(out.contains("NOTE"))
        assertFalse(out.contains("NICKNAME"))
        assertNull(VCard.read(out).photo)
    }

    @Test fun vcard4Forms() {
        val v4 = "BEGIN:VCARD\r\nVERSION:4.0\r\nUID:urn:uuid:abc\r\nFN:Zoé\r\nTEL;VALUE=uri;TYPE=cell:tel:+33600000000\r\nBDAY:19900102\r\nPHOTO:data:image/png;base64,iVBORw0KGgo=\r\nEND:VCARD\r\n"
        val c = VCard.read(v4)
        assertEquals("abc", c.uid)
        assertEquals(Typed("+33600000000", Typed.CELL), c.phones.single())
        assertEquals("1990-01-02", c.birthday)
        assertTrue(c.photo!![1] == 'P'.code.toByte())
        val out = VCard.write(c.copy(phones = c.phones + Typed("+33100000000", Typed.WORK)), v4)
        assertTrue(out.contains("TEL;VALUE=uri;TYPE=cell:tel:+33600000000"))
        assertTrue(out.contains("TEL;TYPE=WORK,VOICE;VALUE=uri:tel:+33100000000"))
    }

    @Test fun birthdayForms() {
        assertEquals("1985-04-12", VCard.birthday("19850412"))
        assertEquals("1985-04-12", VCard.birthday("1985-04-12T00:00:00Z"))
        assertEquals("--04-12", VCard.birthday("--0412"))
        assertEquals("--04-12", VCard.birthday("1604-04-12"))
        assertNull(VCard.birthday("bientôt"))
    }

    @Test fun foldedLongLinesRoundTrip() {
        val long = "NOTE:" + "x".repeat(200)
        val card = nc.replace("NOTE:Allergique aux noix\\nRappeler en janvier", long)
        val out = VCard.write(VCard.read(card).copy(note = "y".repeat(200)), card)
        assertEquals("y".repeat(200), VCard.read(out).note)
    }

    @Test fun threeWayMergeKeepsBothSides() {
        val base = VCard.read(nc)
        // Sur le téléphone : poste changé, un numéro ajouté, le portable retiré.
        val local = base.copy(title = "Cheffe de service", phones = base.phones.drop(1) + Typed("07 11 22 33 44", Typed.WORK))
        // Sur le serveur, entre-temps : note changée, un autre numéro ajouté.
        val server = base.copy(note = "Plus d'allergie", phones = base.phones + Typed("05 00 00 00 00", Typed.HOME))
        val m = VCard.merge(base, local, server)
        assertEquals("Cheffe de service", m.title)
        assertEquals("Plus d'allergie", m.note)
        assertEquals(
            listOf("01 23 45 67 89", "+33 1 98 76 54 32", "05 00 00 00 00", "07 11 22 33 44"),
            m.phones.map { it.value },
        )
        // Photo inchangée sur le téléphone : celle du serveur reste.
        assertTrue(m.photo!!.contentEquals(server.photo))
    }
}
