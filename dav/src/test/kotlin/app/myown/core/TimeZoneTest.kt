package app.myown.core

import app.myown.core.ical.ICalComponent
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalParser
import app.myown.core.ical.Recurrence
import app.myown.core.ical.dtStart
import app.myown.core.ical.master
import app.myown.core.ical.setDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

/** Dates dont le TZID n'est pas un nom IANA : noms Windows et définitions VTIMEZONE. */
class TimeZoneTest {
    private val phone = TimeZone.getDefault()

    // Un téléphone loin de tous les fuseaux testés : un repli sur son fuseau se verrait.
    @Before fun setUp() = TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"))
    @After fun tearDown() = TimeZone.setDefault(phone)

    private fun event(tzid: String, start: String, vtimezone: String = "", extra: String = ""): ICalComponent = ICalParser.parse(
        "BEGIN:VCALENDAR\r\n$vtimezone" +
            "BEGIN:VEVENT\r\nUID:1\r\nDTSTART;TZID=$tzid:$start\r\n${extra}END:VEVENT\r\nEND:VCALENDAR\r\n",
    )

    private fun ICalComponent.start() = master("VEVENT")!!.dtStart!!
    private fun utc(tzid: String, start: String, vtimezone: String = "") = event(tzid, start, vtimezone).start().toInstant().toString()

    @Test fun windowsNamesInWinterAndSummer() {
        // Amérique
        assertEquals("2026-01-15T14:00:00Z", utc("Eastern Standard Time", "20260115T090000"))
        assertEquals("2026-07-15T13:00:00Z", utc("Eastern Standard Time", "20260715T090000"))
        assertEquals("2026-01-15T17:00:00Z", utc("Pacific Standard Time", "20260115T090000"))
        assertEquals("2026-07-15T16:00:00Z", utc("Pacific Standard Time", "20260715T090000"))
        // Asie : pas d'heure d'été
        assertEquals("2026-01-15T00:00:00Z", utc("Tokyo Standard Time", "20260115T090000"))
        assertEquals("2026-07-15T00:00:00Z", utc("Tokyo Standard Time", "20260715T090000"))
        assertEquals("2026-07-15T03:30:00Z", utc("India Standard Time", "20260715T090000"))
        // Europe
        assertEquals("2026-01-15T08:00:00Z", utc("Romance Standard Time", "20260115T090000"))
        assertEquals("2026-07-15T07:00:00Z", utc("Romance Standard Time", "20260715T090000"))
        assertEquals("2026-07-15T08:00:00Z", utc("GMT Standard Time", "20260715T090000"))
    }

    @Test fun ianaNameBehindAPrefix() {
        assertEquals(ZoneId.of("Europe/Paris"), ICalDate.knownZone("/mozilla.org/20050126_1/Europe/Paris"))
        assertEquals(ZoneId.of("America/Argentina/Buenos_Aires"), ICalDate.knownZone("/freeassociation.sourceforge.net/America/Argentina/Buenos_Aires"))
        assertEquals(null, ICalDate.knownZone("Fuseau du bureau"))
    }

    private val office = "BEGIN:VTIMEZONE\r\nTZID:Fuseau du bureau\r\n" +
        "BEGIN:STANDARD\r\nDTSTART:16010101T020000\r\nTZOFFSETFROM:-0400\r\nTZOFFSETTO:-0500\r\nRRULE:FREQ=YEARLY;BYDAY=1SU;BYMONTH=11\r\nEND:STANDARD\r\n" +
        "BEGIN:DAYLIGHT\r\nDTSTART:16010101T020000\r\nTZOFFSETFROM:-0500\r\nTZOFFSETTO:-0400\r\nRRULE:FREQ=YEARLY;BYDAY=2SU;BYMONTH=3\r\nEND:DAYLIGHT\r\n" +
        "END:VTIMEZONE\r\n"

    @Test fun unknownNameUsesItsDefinition() {
        assertEquals("2026-01-15T14:00:00Z", utc("Fuseau du bureau", "20260115T090000", office))
        assertEquals("2026-07-15T13:00:00Z", utc("Fuseau du bureau", "20260715T090000", office))
        // Nom entre guillemets d'un côté seulement.
        assertEquals("2026-07-15T13:00:00Z", utc("\"Fuseau du bureau\"", "20260715T090000", office))
    }

    /** +05:17 l'été, +04:17 l'hiver : aucun fuseau connu ne convient, on calcule chaque date. */
    private val odd = "BEGIN:VTIMEZONE\r\nTZID:Ailleurs\r\n" +
        "BEGIN:STANDARD\r\nDTSTART:20001001T000000\r\nTZOFFSETFROM:+0517\r\nTZOFFSETTO:+0417\r\nRRULE:FREQ=YEARLY;BYMONTH=10;BYMONTHDAY=1\r\nEND:STANDARD\r\n" +
        "BEGIN:DAYLIGHT\r\nDTSTART:20000401T000000\r\nTZOFFSETFROM:+0417\r\nTZOFFSETTO:+0517\r\nRRULE:FREQ=YEARLY;BYMONTH=4;BYMONTHDAY=1\r\nEND:DAYLIGHT\r\n" +
        "END:VTIMEZONE\r\n"

    @Test fun definitionWithoutEquivalentZone() {
        assertEquals("2026-01-15T04:43:00Z", utc("Ailleurs", "20260115T090000", odd))
        assertEquals("2026-07-15T03:43:00Z", utc("Ailleurs", "20260715T090000", odd))
        // Une série garde son heure locale au changement d'heure.
        val c = event("Ailleurs", "20260331T090000", odd, "RRULE:FREQ=DAILY;COUNT=2\r\n").master("VEVENT")!!
        val occurrences = Recurrence.of(c)!!.between(LocalDateTime.of(2026, 3, 1, 0, 0), LocalDateTime.of(2026, 5, 1, 0, 0))
        assertEquals(listOf("2026-03-31T04:43:00Z", "2026-04-01T03:43:00Z"), occurrences.map { it.toInstant().toString() })
    }

    @Test fun originalNameIsKept() {
        for ((name, zone) in listOf("Eastern Standard Time" to "", "Fuseau du bureau" to office, "Ailleurs" to odd)) {
            val cal = event(name, "20260115T090000", zone)
            val e = cal.master("VEVENT")!!
            val moved = e.dtStart!!.withLocal(LocalDateTime.of(2026, 7, 15, 10, 30))
            e.setDate("DTSTART", moved)
            val text = cal.serialize()
            assertTrue(text, text.contains("DTSTART;TZID=$name:20260715T103000"))
            // Relue dans l'objet modifié comme après un aller-retour, la date reste la même.
            assertEquals(moved.toInstant(), e.dtStart!!.toInstant())
            assertEquals(moved.toInstant(), ICalParser.parse(text).start().toInstant())
        }
    }

    @Test fun unknownNameWithoutDefinitionFallsBackToThePhone() {
        assertEquals("2026-01-14T20:00:00Z", utc("Nulle part", "20260115T090000"))
    }
}
