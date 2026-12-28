package app.myown.core.android.util

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

/** Alarmes posées par [Reminders.replaceAll] : programmation, remplacement, annulation, rappels passés. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RemindersTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()
    private val hour = 3_600_000L

    private fun alarms(): List<ShadowAlarmManager.ScheduledAlarm> =
        shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms.sortedBy { it.triggerAtMs }

    private fun intentOf(operation: PendingIntent): Intent = shadowOf(operation).savedIntent

    /** Rappels en attente : identifiant → (heure, titre). */
    private fun pending() = alarms().associate { a ->
        val i = intentOf(a.operation!!)
        i.getStringExtra("id") to (a.triggerAtMs to i.getStringExtra("title"))
    }

    private fun reminder(id: String, at: Long, title: String = "Titre $id") =
        Reminders.Reminder(id, at, title, "Texte $id", "lien/$id")

    @Test fun schedulesUpcomingReminders() {
        Reminders.replaceAll(app, listOf(reminder("b", now + 2 * hour), reminder("a", now + hour)))
        assertEquals(mapOf("a" to (now + hour to "Titre a"), "b" to (now + 2 * hour to "Titre b")), pending())
        assertEquals(AlarmManager.RTC_WAKEUP, alarms().first().type)
        val intent = intentOf(alarms().first().operation!!)
        assertEquals("Texte a", intent.getStringExtra("text"))
        assertEquals("lien/a", intent.getStringExtra("link"))
    }

    @Test fun replacesTimeAndTitleWithoutDuplicate() {
        Reminders.replaceAll(app, listOf(reminder("a", now + hour)))
        Reminders.replaceAll(app, listOf(reminder("a", now + 3 * hour, "Nouveau titre")))
        assertEquals(mapOf("a" to (now + 3 * hour to "Nouveau titre")), pending())
    }

    @Test fun cancelsRemindersThatDisappeared() {
        Reminders.replaceAll(app, listOf(reminder("a", now + hour), reminder("b", now + 2 * hour)))
        Reminders.replaceAll(app, listOf(reminder("b", now + 2 * hour)))
        assertEquals(setOf<String?>("b"), pending().keys)
        Reminders.replaceAll(app, emptyList())
        assertNull(alarms().firstOrNull())
    }

    @Test fun ignoresPastRemindersAndCancelsTheOnesMovedToThePast() {
        Reminders.replaceAll(app, listOf(reminder("passé", now - hour), reminder("a", now + hour)))
        assertEquals(setOf<String?>("a"), pending().keys)
        Reminders.replaceAll(app, listOf(reminder("a", now - hour)))
        assertNull(alarms().firstOrNull())
    }
}
