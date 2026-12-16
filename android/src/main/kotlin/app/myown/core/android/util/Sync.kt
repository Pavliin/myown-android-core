package app.myown.core.android.util

import android.content.Context
import android.content.Intent
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** Synchro immédiate, commune aux applis. */
object SyncNow {
    const val WORK_NAME = "sync-now"

    /**
     * Demande une synchro tout de suite.
     *
     * REPLACE, et non APPEND : après une synchro en échec, WorkManager la relance avec un délai qui
     * double à chaque fois (30 s, 1 min, 2 min… jusqu'à 5 h). Une demande ajoutée derrière attendait
     * la fin de ce délai : l'appli ne se synchronisait plus en revenant au premier plan ni après une
     * modification. Une synchro interrompue n'est pas un problème : les modifications locales restent
     * marquées « à envoyer » et partent à la synchro suivante.
     */
    fun request(context: Context, worker: Class<out ListenableWorker>, backoffSeconds: Long = 30) {
        val req = OneTimeWorkRequest.Builder(worker)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, backoffSeconds, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, req)
    }
}

/**
 * Agenda et Tâches lisent les mêmes listes CalDAV : quand l'une envoie des tâches à Nextcloud, elle
 * prévient l'autre, qui se resynchronise aussitôt au lieu d'attendre son prochain passage au premier
 * plan. Diffusion adressée à un paquet précis et protégée par une permission « signature » :
 * seules les applis signées avec la même clé peuvent l'envoyer.
 */
object SyncNudge {
    const val ACTION = "app.myown.action.CALDAV_CHANGED"
    const val PERMISSION = "app.myown.permission.SYNC_NUDGE"
    const val AGENDA = "app.myown.agenda"
    const val TACHES = "app.myown.taches"

    fun send(context: Context, targetPackage: String) {
        context.sendBroadcast(Intent(ACTION).setPackage(targetPackage), PERMISSION)
    }
}
