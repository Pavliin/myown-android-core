package app.myown.core.android.util

import app.myown.core.android.R
import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** À implémenter par l'Application : reprogrammer les rappels (après redémarrage ou mise à jour). */
interface ReminderHost {
    fun rescheduleReminders()
    /** Icône monochrome des notifications. */
    val notificationIcon: Int
    /** Activité ouverte au toucher d'une notification. */
    fun launchIntent(context: Context, deepLink: String?): Intent
    /** Boutons ajoutés à la notification d'un rappel (ex. « Terminée » dans Tâches). */
    fun reminderActions(context: Context, id: String, deepLink: String?): List<NotificationCompat.Action> = emptyList()
}

/**
 * Rappels locaux par AlarmManager : chaque rappel (VALARM) devient une alarme qui affiche une
 * notification. Pas besoin du réseau au moment du rappel, ni des services Google.
 */
object Reminders {
    const val CHANNEL = "rappels"
    private const val PREFS = "myown_reminders"

    data class Reminder(val id: String, val atMillis: Long, val title: String, val text: String, val deepLink: String?)

    fun ensureChannel(context: Context, name: String = tr(R.string.core_reminders)) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_HIGH)
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    /** Remplace l'ensemble des rappels programmés par [list] (seuls ceux à venir sont gardés). */
    fun replaceAll(context: Context, list: List<Reminder>) {
        val am = context.getSystemService(AlarmManager::class.java)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = prefs.getStringSet("ids", emptySet()).orEmpty()
        val now = System.currentTimeMillis()
        val keep = list.filter { it.atMillis > now }.sortedBy { it.atMillis }.take(200)
        (old - keep.map { it.id }.toSet()).forEach { am.cancel(pending(context, it, null)) }
        for (r in keep) {
            val pi = pending(context, r.id, r)
            if (canExact(am)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.atMillis, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.atMillis, pi)
        }
        prefs.edit().putStringSet("ids", keep.map { it.id }.toSet()).apply()
    }

    private fun canExact(am: AlarmManager) = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()

    private fun pending(context: Context, id: String, r: Reminder?): PendingIntent {
        val i = Intent(context, ReminderReceiver::class.java).setAction("app.myown.REMINDER").setData(android.net.Uri.parse("myown-reminder://$id"))
        if (r != null) i.putExtra("title", r.title).putExtra("text", r.text).putExtra("link", r.deepLink).putExtra("id", r.id)
        return PendingIntent.getBroadcast(context, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Identifiant de la notification d'un rappel, pour la retirer après une action. */
    fun notificationId(id: String) = id.hashCode()

    fun show(context: Context, id: String, title: String, text: String, deepLink: String?, channel: String = CHANNEL, onlyAlertOnce: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val host = context.applicationContext as? ReminderHost ?: return
        val tap = PendingIntent.getActivity(
            context, id.hashCode(), host.launchIntent(context, deepLink).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(host.notificationIcon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setOnlyAlertOnce(onlyAlertOnce)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .apply { host.reminderActions(context, id, deepLink).forEach { addAction(it) } }
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(notificationId(id), n)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ->
                (context.applicationContext as? ReminderHost)?.rescheduleReminders()
            "app.myown.REMINDER" -> Reminders.show(
                context,
                intent.getStringExtra("id") ?: "r",
                intent.getStringExtra("title") ?: tr(R.string.core_reminder),
                intent.getStringExtra("text") ?: "",
                intent.getStringExtra("link"),
            )
        }
    }
}
