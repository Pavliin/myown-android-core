package app.myown.core.android.ui

import app.myown.core.android.util.tr
import app.myown.core.android.R
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.myown.core.android.auth.AccountStore

@Composable
fun ColorDot(color: Color, size: Dp = 12.dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).background(color, CircleShape))
}

@Composable
fun EmptyState(icon: ImageVector, title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        subtitle?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
    )
}

/**
 * Écran de réglages commun : apparence, compte, puis réglages propres à l'appli ([extra]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    store: AccountStore,
    prefs: UiPrefs,
    appVersion: String,
    onBack: () -> Unit,
    onLogout: () -> Unit,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    val account by store.current.collectAsState()
    val theme by prefs.theme.collectAsState()
    val dynamic by prefs.dynamicColor.collectAsState()
    var confirmLogout by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(tr(R.string.core_settings)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr(R.string.core_back)) } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionHeader(tr(R.string.core_appearance))
            ThemeMode.entries.forEach { m ->
                Row(
                    Modifier.fillMaxWidth().selectable(theme == m, role = Role.RadioButton) { prefs.setTheme(m) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = theme == m, onClick = null)
                    Spacer(Modifier.size(16.dp))
                    Text(m.label, style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ListItem(
                    headlineContent = { Text(tr(R.string.core_phone_colours)) },
                    supportingContent = { Text(tr(R.string.core_uses_the_colours_of_your_wallpaper_mater)) },
                    trailingContent = { Switch(checked = dynamic, onCheckedChange = prefs::setDynamic) },
                    modifier = Modifier.clickable { prefs.setDynamic(!dynamic) },
                )
            }
            extra()
            HorizontalDivider(Modifier.padding(top = 12.dp))
            SectionHeader(tr(R.string.core_account))
            account?.let { a ->
                ListItem(
                    headlineContent = { Text(a.displayName) },
                    supportingContent = { Text("${a.account.loginName} · ${a.account.serverUrl.removePrefix("https://")}") },
                )
            }
            ListItem(
                headlineContent = { Text(tr(R.string.core_sign_out), color = MaterialTheme.colorScheme.error) },
                leadingContent = { Icon(Icons.AutoMirrored.Outlined.Logout, null, tint = MaterialTheme.colorScheme.error) },
                modifier = Modifier.clickable { confirmLogout = true },
            )
            Text(
                tr(R.string.core_version_x_free_software_agpl_3_0, appVersion),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text(tr(R.string.core_sign_out_2)) },
            text = { Text(tr(R.string.core_data_cached_on_this_phone_will_be_erased)) },
            confirmButton = { TextButton(onClick = { confirmLogout = false; onLogout() }) { Text(tr(R.string.core_sign_out)) } },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text(tr(R.string.core_cancel)) } },
        )
    }
}

/** Palette proposée à la création d'un agenda / d'une liste (couleurs du web Nextcloud). */
val CalendarPalette = listOf(
    "#0082C9", "#1E78C1", "#0F8B8D", "#44A04B", "#E8A33D", "#E9322D", "#C71585", "#8E44AD", "#795548", "#607D8B",
)
