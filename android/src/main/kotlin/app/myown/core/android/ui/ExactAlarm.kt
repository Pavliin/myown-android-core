package app.myown.core.android.ui

import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * Pour les applis qui n'ont que `SCHEDULE_EXACT_ALARM` (autorisation donnée par la personne dans
 * « Alarmes et rappels ») : tant qu'elle manque, propose de l'accorder. Sans elle, les rappels
 * passent par une alarme inexacte et peuvent arriver avec quelques minutes de retard.
 */
@Composable
fun ExactAlarmSetting() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val context = LocalContext.current
    val am = remember { context.getSystemService(AlarmManager::class.java) }
    var allowed by remember { mutableStateOf(am.canScheduleExactAlarms()) }
    LifecycleResumeEffect(Unit) {
        allowed = am.canScheduleExactAlarms()
        onPauseOrDispose {}
    }
    if (allowed) return
    ListItem(
        leadingContent = { Icon(Icons.Outlined.Alarm, null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text("Rappels à l'heure exacte") },
        supportingContent = {
            Text("Autorisez « Alarmes et rappels » pour que les rappels sonnent à la minute près. Sans cette autorisation, ils peuvent arriver avec quelques minutes de retard.")
        },
        modifier = Modifier.clickable {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        },
    )
}
