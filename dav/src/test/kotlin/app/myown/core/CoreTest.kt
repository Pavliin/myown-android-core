package app.myown.core

import app.myown.core.dav.DavClient
import app.myown.core.dav.Ns
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalParser
import app.myown.core.ical.RRule
import app.myown.core.ical.Recurrence
import app.myown.core.ical.TaskTiming
import app.myown.core.ical.categories
import app.myown.core.ical.completeOccurrence
import app.myown.core.ical.due
import app.myown.core.ical.dtStart
import app.myown.core.ical.isCompleted
import app.myown.core.ical.master
import app.myown.core.ical.summary
import app.myown.core.ical.taskTiming
import app.myown.core.text.FrontMatter
import app.myown.core.text.LineMerge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ICalTest {
    private val todo = """
        BEGIN:VCALENDAR
        VERSION:2.0
        PRODID:-//Nextcloud Tasks v0.16.0
        BEGIN:VTODO
        UID:abc-123
        CREATED:20261201T100000Z
        SUMMARY:Payer l'assurance\, vite
        DESCRIPTION:Ligne 1\nLigne 2
        DUE;VALUE=DATE:20261220
        CATEGORIES:Maison,Papiers
        X-NEXTCLOUD-PINNED:true
        X-UNKNOWN;FOO="a:b;c":valeur conservée
        END:VTODO
        END:VCALENDAR
    """.trimIndent().replace("\n", "\r\n")

    @Test fun roundTripKeepsUnknownProperties() {
        val cal = ICalParser.parse(todo)
        val out = cal.serialize()
        assertTrue(out.contains("X-NEXTCLOUD-PINNED:true"))
        assertTrue(out.contains("X-UNKNOWN;FOO=\"a:b;c\":valeur conservée"))
        assertEquals(cal.serialize(), ICalParser.parse(out).serialize())
    }

    @Test fun textEscapingAndTyped() {
        val t = ICalParser.parse(todo).master("VTODO")!!
        assertEquals("Payer l'assurance, vite", t.summary)
        assertEquals(listOf("Maison", "Papiers"), t.categories)
        assertEquals(TaskTiming.DEADLINE, t.taskTiming())
        assertEquals(LocalDate.of(2026, 12, 20), t.due!!.localDate())
    }

    @Test fun longLinesAreFoldedAndUnfolded() {
        val t = ICalParser.parse(todo).master("VTODO")!!
        val long = "é".repeat(100)
        t.summary = long
        val ser = t.serialize()
        assertTrue(ser.lines().all { it.toByteArray().size <= 76 })
        assertEquals(long, ICalParser.parse(ser).summary)
    }

    @Test fun tzidDates() {
        val d = ICalDate.parse("20261216T093000", "Europe/Paris")!!
        assertTrue(d is ICalDate.Zoned)
        assertEquals("2026-12-16T08:30:00Z", d.toInstant().toString())
    }
}

class RRuleTest {
    private fun occ(rule: String, start: LocalDateTime, until: LocalDateTime) =
        RRule.parse(rule)!!.expand(start, until).toList()

    @Test fun weeklyByDay() {
        val r = occ("FREQ=WEEKLY;BYDAY=MO,WE", LocalDateTime.of(2026, 12, 14, 9, 0), LocalDateTime.of(2026, 12, 28, 0, 0))
        assertEquals(listOf(14, 16, 21, 23), r.map { it.dayOfMonth })
    }

    @Test fun monthlyLastFriday() {
        val r = occ("FREQ=MONTHLY;BYDAY=-1FR;COUNT=3", LocalDateTime.of(2026, 1, 30, 8, 0), LocalDateTime.of(2030, 1, 1, 0, 0))
        assertEquals(listOf(LocalDate.of(2026, 1, 30), LocalDate.of(2026, 2, 27), LocalDate.of(2026, 3, 27)), r.map { it.toLocalDate() })
    }

    @Test fun monthly31SkipsShortMonths() {
        val r = occ("FREQ=MONTHLY;COUNT=3", LocalDateTime.of(2026, 1, 31, 8, 0), LocalDateTime.of(2030, 1, 1, 0, 0))
        assertEquals(listOf(1, 3, 5), r.map { it.monthValue })
    }

    @Test fun yearlyAndInterval() {
        val r = occ("FREQ=YEARLY;INTERVAL=2;COUNT=3", LocalDateTime.of(2026, 3, 1, 0, 0), LocalDateTime.of(2040, 1, 1, 0, 0))
        assertEquals(listOf(2026, 2028, 2030), r.map { it.year })
    }

    @Test fun untilAndExdate() {
        val cal = ICalParser.parse(
            "BEGIN:VEVENT\r\nUID:1\r\nDTSTART;TZID=Europe/Paris:20261201T100000\r\nRRULE:FREQ=DAILY;UNTIL=20261205T090000Z\r\nEXDATE;TZID=Europe/Paris:20261203T100000\r\nEND:VEVENT\r\n",
        )
        val r = Recurrence.of(cal)!!.between(LocalDateTime.of(2026, 11, 1, 0, 0), LocalDateTime.of(2027, 1, 1, 0, 0))
        assertEquals(listOf(1, 2, 4, 5), r.map { it.localDate(ZoneId.of("Europe/Paris")).dayOfMonth })
    }

    @Test fun formatRoundTrip() {
        val s = "FREQ=MONTHLY;INTERVAL=2;BYDAY=2TU;BYHOUR=9"
        assertEquals(s, RRule.parse(s)!!.format())
    }
}

class TaskCompletionTest {
    private fun task(extra: String) = ICalParser.parse(
        "BEGIN:VCALENDAR\r\nBEGIN:VTODO\r\nUID:t1\r\nSUMMARY:Sortir les poubelles\r\n$extra\r\nEND:VTODO\r\nEND:VCALENDAR\r\n",
    ).master("VTODO")!!

    @Test fun recurringDateTaskAdvances() {
        val t = task("DTSTART;VALUE=DATE:20261214\r\nDUE;VALUE=DATE:20261214\r\nRRULE:FREQ=WEEKLY")
        val done = t.completeOccurrence(now = LocalDateTime.of(2026, 12, 14, 20, 0))
        assertNotNull(done)
        assertTrue(done!!.isCompleted)
        assertFalse(t.isCompleted)
        assertEquals(LocalDate.of(2026, 12, 21), t.dtStart!!.localDate())
        assertEquals(LocalDate.of(2026, 12, 21), t.due!!.localDate())
        assertEquals(TaskTiming.DATE, t.taskTiming())
    }

    @Test fun recurringDeadlineAdvancesDue() {
        val t = task("DUE;VALUE=DATE:20261231\r\nRRULE:FREQ=MONTHLY;COUNT=2")
        t.completeOccurrence()
        assertEquals(LocalDate.of(2027, 1, 31), t.due!!.localDate())
        assertEquals("FREQ=MONTHLY;COUNT=1", t.value("RRULE"))
        val last = t.completeOccurrence()
        assertNull(last)
        assertTrue(t.isCompleted)
    }

    @Test fun repeatFromCompletion() {
        val t = task("DUE;VALUE=DATE:20261201\r\nRRULE:FREQ=DAILY;INTERVAL=3\r\nX-MYOWN-REPEAT-FROM:COMPLETION")
        t.completeOccurrence(now = LocalDateTime.of(2026, 12, 10, 12, 0))
        assertEquals(LocalDate.of(2026, 12, 13), t.due!!.localDate())
    }

    @Test fun simpleTaskCompletes() {
        val t = task("DUE;VALUE=DATE:20261231")
        assertNull(t.completeOccurrence())
        assertTrue(t.isCompleted)
    }
}

class MergeTest {
    @Test fun shoppingListConcurrentEdits() {
        val base = "- [ ] lait\n- [ ] œufs\n- [ ] beurre"
        val remote = "- [x] lait\n- [ ] œufs\n- [ ] beurre" // elle coche au magasin
        val local = "- [ ] lait\n- [ ] œufs\n- [ ] beurre\n- [ ] pain" // j'ajoute
        val r = LineMerge.merge(base, local, remote)
        assertFalse(r.hadConflict)
        assertEquals("- [x] lait\n- [ ] œufs\n- [ ] beurre\n- [ ] pain", r.text)
    }

    @Test fun bothAppendKeepsBoth() {
        val r = LineMerge.merge("a", "a\nb", "a\nc")
        assertFalse(r.hadConflict)
        assertEquals("a\nc\nb", r.text)
    }

    @Test fun insertNextToModifiedLine() {
        val r = LineMerge.merge("a\nb\nc", "a\nX\nb\nc", "a\nB\nc")
        assertFalse(r.hadConflict)
        assertEquals("a\nX\nB\nc", r.text)
    }

    @Test fun sameLineConflictKeepsEverything() {
        val r = LineMerge.merge("a\nb\nc", "a\nb1\nc", "a\nb2\nc")
        assertTrue(r.hadConflict)
        assertEquals("a\nb2\nb1\nc", r.text)
    }

    @Test fun changedLinesHighlight() {
        assertEquals(setOf(0, 3), LineMerge.changedLines("- [ ] lait\nb\nc", "- [x] lait\nb\nc\nd"))
    }
}

class FrontMatterTest {
    @Test fun readsInlineAndBlockTags() {
        assertEquals(listOf("maison", "courses"), FrontMatter.tags("---\ntags: [maison, courses]\n---\nTexte"))
        assertEquals(listOf("a", "b"), FrontMatter.tags("---\ntitle: X\ntags:\n  - a\n  - b\n---\nTexte"))
        assertEquals(emptyList<String>(), FrontMatter.tags("Pas d'en-tête\n---\n"))
    }

    @Test fun writesTagsKeepingOtherKeys() {
        val c = "---\ntitle: X\ntags:\n  - a\n---\nTexte"
        assertEquals("---\ntitle: X\ntags: [a, b]\n---\nTexte", FrontMatter.withTags(c, listOf("a", "b")))
        assertEquals("Texte", FrontMatter.withTags("---\ntags: [a]\n---\nTexte", emptyList()))
        assertEquals("---\ntags: [x]\n---\nTexte", FrontMatter.withTags("Texte", listOf("x")))
    }
}

class MultistatusTest {
    @Test fun parsesSyncCollection() {
        val xml = """<?xml version="1.0"?>
<d:multistatus xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">
 <d:response><d:href>/remote.php/dav/calendars/u/tasks/a.ics</d:href>
  <d:propstat><d:prop><d:getetag>"e1"</d:getetag></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
 <d:response><d:href>/remote.php/dav/calendars/u/tasks/b.ics</d:href><d:status>HTTP/1.1 404 Not Found</d:status></d:response>
 <d:sync-token>http://sabre.io/ns/sync/42</d:sync-token>
</d:multistatus>"""
        val ms = DavClient.multistatus(xml)
        assertEquals(2, ms.responses.size)
        assertEquals("\"e1\"", ms.responses[0].text(Ns.DAV, "getetag"))
        assertEquals(404, ms.responses[1].status)
        assertEquals("http://sabre.io/ns/sync/42", ms.syncToken)
    }
}

class QuickAddTest {
    private val today = LocalDate.of(2026, 12, 16) // mercredi

    @Test fun dateAndTime() {
        val r = app.myown.core.text.QuickAdd.parse("appeler Paul demain 14h30", today)
        assertEquals("Appeler Paul", r.title)
        assertEquals(LocalDate.of(2026, 12, 17), r.date)
        assertEquals(java.time.LocalTime.of(14, 30), r.time)
        assertEquals(app.myown.core.text.QuickAdd.Kind.DATE, r.kind)
    }

    @Test fun deadlineWithPriorityAndTag() {
        val r = app.myown.core.text.QuickAdd.parse("Rapport avant vendredi !! #boulot", today)
        assertEquals("Rapport", r.title)
        assertEquals(LocalDate.of(2026, 12, 18), r.date)
        assertEquals(app.myown.core.text.QuickAdd.Kind.DEADLINE, r.kind)
        assertEquals(5, r.priority)
        assertEquals(listOf("boulot"), r.tags)
    }

    @Test fun recurrence() {
        val r = app.myown.core.text.QuickAdd.parse("Sortir les poubelles chaque lundi", today)
        assertEquals("Sortir les poubelles", r.title)
        assertEquals(LocalDate.of(2026, 12, 21), r.date)
        assertEquals("FREQ=WEEKLY;BYDAY=MO", r.rrule!!.format())
    }

    @Test fun workdays() {
        for ((lang, texts) in mapOf(
            app.myown.core.text.QuickAdd.Lang.FR to listOf("Arroser tous les jours ouvrés", "arroser chaque jour ouvré", "Arroser tous les jours de la semaine"),
            app.myown.core.text.QuickAdd.Lang.EN to listOf("Arroser every weekday", "Arroser each weekday", "arroser every working day"),
        )) for (text in texts) {
            val r = app.myown.core.text.QuickAdd.parse(text, today, lang)
            assertEquals(text, "Arroser", r.title)
            assertEquals(text, "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", r.rrule!!.format())
            assertEquals(text, today, r.date)
        }
        // Saisie un samedi : la première fois est le lundi.
        val saturday = LocalDate.of(2026, 12, 19)
        val r = app.myown.core.text.QuickAdd.parse("Réunion tous les jours ouvrés 9h30", saturday)
        assertEquals("Réunion", r.title)
        assertEquals(LocalDate.of(2026, 12, 21), r.date)
        assertEquals(java.time.LocalTime.of(9, 30), r.time)
        // « tous les jours » reste quotidien.
        assertEquals("FREQ=DAILY", app.myown.core.text.QuickAdd.parse("Arroser tous les jours", today).rrule!!.format())
        assertEquals("FREQ=DAILY", en("Water every day").rrule!!.format())
    }

    @Test fun explicitDates() {
        assertEquals(LocalDate.of(2026, 12, 24), app.myown.core.text.QuickAdd.parse("Cadeaux le 24 décembre", today).date)
        assertEquals(LocalDate.of(2027, 1, 5), app.myown.core.text.QuickAdd.parse("Impôts d'ici 5/1", today).date)
        assertEquals("Lait", app.myown.core.text.QuickAdd.parse("lait", today).title)
    }

    private fun en(s: String, monthFirst: Boolean = false) =
        app.myown.core.text.QuickAdd.parse(s, today, app.myown.core.text.QuickAdd.Lang.EN, monthFirst)

    @Test fun english() {
        en("call Paul tomorrow 2:30pm").let {
            assertEquals("Call Paul", it.title)
            assertEquals(LocalDate.of(2026, 12, 17), it.date)
            assertEquals(java.time.LocalTime.of(14, 30), it.time)
        }
        en("Report by friday !! #work").let {
            assertEquals("Report", it.title)
            assertEquals(LocalDate.of(2026, 12, 18), it.date)
            assertEquals(app.myown.core.text.QuickAdd.Kind.DEADLINE, it.kind)
            assertEquals(5, it.priority)
            assertEquals(listOf("work"), it.tags)
        }
        en("Take out the bins every monday").let {
            assertEquals("Take out the bins", it.title)
            assertEquals(LocalDate.of(2026, 12, 21), it.date)
            assertEquals("FREQ=WEEKLY;BYDAY=MO", it.rrule!!.format())
        }
        assertEquals(java.time.LocalTime.of(9, 0), en("Dentist monday at 9am").time)
        assertEquals(java.time.LocalTime.of(0, 15), en("Wake 12:15am").time)
        assertEquals(LocalDate.of(2026, 12, 24), en("Presents on December 24").date)
        assertEquals(LocalDate.of(2026, 12, 24), en("Presents 24 Dec").date)
        assertEquals(LocalDate.of(2027, 1, 5), en("Taxes by 5/1").date)
        assertEquals(LocalDate.of(2027, 5, 1), en("Taxes by 5/1", monthFirst = true).date)
        assertEquals(LocalDate.of(2026, 12, 30), en("Party in 2 weeks").date)
        assertEquals(LocalDate.of(2026, 12, 24), en("Gift due the 24th").date)
        assertEquals(app.myown.core.text.QuickAdd.Kind.DEADLINE, en("Gift due the 24th").kind)
        assertEquals("Milk", en("milk").title)
        assertEquals("Fix the boiler", en("fix the boiler").title)
    }
}

class ICalMergeTest {
    @Test fun propertyLevelMerge() {
        val base = "BEGIN:VCALENDAR\r\nBEGIN:VTODO\r\nUID:1\r\nSUMMARY:A\r\nSTATUS:NEEDS-ACTION\r\nEND:VTODO\r\nEND:VCALENDAR\r\n"
        val local = base.replace("SUMMARY:A", "SUMMARY:B")
        val remote = base.replace("STATUS:NEEDS-ACTION", "STATUS:COMPLETED")
        val m = ICalParser.parse(app.myown.core.ical.ICalMerge.merge(base, local, remote)).master("VTODO")!!
        assertEquals("B", m.summary)
        assertEquals("COMPLETED", m.value("STATUS"))
    }
}
