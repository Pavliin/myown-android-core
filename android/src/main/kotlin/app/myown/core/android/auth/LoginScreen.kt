package app.myown.core.android.auth

import app.myown.core.android.util.tr
import app.myown.core.android.R
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import app.myown.core.dav.DavException
import java.io.IOException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Écran de connexion commun. Chemin principal : Login Flow v2 de Nextcloud dans le navigateur (le
 * SSO fonctionne, l'appli ne voit pas le mot de passe). Chemin repliable : identifiant + mot de
 * passe, pour un mot de passe d'application Nextcloud ou, si [otherServers] est donné (« CalDAV »,
 * « CardDAV »), pour tout serveur de ce type : le compte est alors vérifié par découverte DAV.
 */
@Composable
fun LoginScreen(
    appName: String,
    icon: ImageVector,
    store: AccountStore,
    userAgent: String,
    defaultServer: String = "",
    otherServers: String? = null,
) {
    val context = LocalContext.current
    val signIn = store.signIn
    val state by signIn.state.collectAsState()
    val busy = state is SignIn.State.Working
    val pendingUrl = (state as? SignIn.State.Working)?.url
    val error = when (val s = state) {
        is SignIn.State.Failed -> s.message
        is SignIn.State.Working -> s.problem
        SignIn.State.Idle -> null
    }
    var server by rememberSaveable { mutableStateOf(defaultServer) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var login by rememberSaveable { mutableStateOf("") }
    var appPassword by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(Unit) { signIn.resume() }
    LifecycleStartEffect(signIn) {
        signIn.foreground.value = true
        onStopOrDispose { signIn.foreground.value = false }
    }
    LaunchedEffect(state) { if ((state as? SignIn.State.Failed)?.notNextcloud == true) advanced = true }

    fun manual() {
        if (busy || server.isBlank() || login.isBlank() || appPassword.isBlank()) return
        signIn.manual(server, login, appPassword, otherServers)
    }

    fun startFlow() = signIn.start(server, otherServers, bringBack = { bringBack(context) }) { openBrowser(context, it) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
                Text(appName, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (otherServers == null) tr(R.string.core_sign_in_to_your_nextcloud_you_sign_in_in)
                    else tr(R.string.core_sign_in_to_your_nextcloud_or_any_other_x, otherServers),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it.trim() },
                    label = { Text(tr(R.string.core_server_address)) },
                    placeholder = { Text(if (otherServers == null) "nextcloud.exemple.fr" else "cloud.exemple.fr") },
                    leadingIcon = { Icon(Icons.Outlined.Cloud, null) },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                if (!busy) {
                    Button(onClick = ::startFlow, enabled = server.isNotBlank(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Text(tr(R.string.core_sign_in))
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(12.dp))
                        Text(tr(R.string.core_waiting_for_sign_in_in_the_browser))
                    }
                    // Les pages de Nextcloud ne guident pas : deux écrans avant le SSO, en anglais parfois.
                    Text(
                        tr(R.string.core_in_the_browser_log_in_then_your_organisa),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    pendingUrl?.let { url ->
                        Row {
                            TextButton(onClick = { openBrowser(context, url) }) { Text(tr(R.string.core_reopen)) }
                            TextButton(onClick = { clipboard.setText(AnnotatedString(url)) }) { Text(tr(R.string.core_copy_link)) }
                            TextButton(onClick = { signIn.cancel() }) { Text(tr(R.string.core_cancel)) }
                        }
                    }
                }
                error?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(24.dp))
                TextButton(onClick = { advanced = !advanced }) {
                    Text(
                        when {
                            advanced -> tr(R.string.core_hide_manual_sign_in)
                            otherServers == null -> tr(R.string.core_sign_in_with_an_app_password)
                            else -> tr(R.string.core_other_server_or_sign_in_with_a_password)
                        },
                    )
                }
                AnimatedVisibility(advanced) {
                    Column {
                        OutlinedTextField(login, { login = it.trim() }, label = { Text(tr(R.string.core_username)) }, singleLine = true,
                            // Le clavier ne doit pas mettre de majuscule : « Demo » n'est pas « demo » pour Nextcloud.
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                            modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            appPassword, { appPassword = it.trim() },
                            label = { Text(if (otherServers == null) tr(R.string.core_app_password) else tr(R.string.core_password)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { manual() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            if (otherServers == null) tr(R.string.core_create_one_in_nextcloud_personal_setting)
                            else tr(R.string.core_nextcloud_preferably_an_app_password_per),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        OutlinedButton(
                            enabled = !busy && server.isNotBlank() && login.isNotBlank() && appPassword.isNotBlank(),
                            onClick = { manual() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(tr(R.string.core_sign_in_manually)) }
                    }
                }
            }
        }
    }
}

/** Revient à l'écran qui a ouvert le navigateur, ce qui ferme l'onglet posé par-dessus. */
private fun bringBack(context: Context) {
    // Android peut le refuser si l'appli n'est plus dans la tâche affichée : la personne revient alors elle-même.
    runCatching { context.startActivity(Intent(context, context.javaClass).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
}

private fun openBrowser(context: Context, url: String) {
    val uri = Uri.parse(url)
    try {
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri)
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // Pas de navigateur : l'écran propose « Copier le lien ».
        }
    }
}

/** « 45 s », « 2 min » ou « 1 h », arrondi au-dessus : ces abréviations valent en français et en anglais. */
private fun shortDelay(seconds: Long): String = when {
    seconds < 60 -> "$seconds s"
    seconds <= 59 * 60 -> "${(seconds + 59) / 60} min"
    else -> "${(seconds - 1) / 3600 + 1} h"
}

/** Message d'erreur lisible, sans jargon. */
fun describe(e: Throwable): String = when (e) {
    is UnknownHostException -> tr(R.string.core_server_not_found_check_the_address_and_y)
    is SSLException -> tr(R.string.core_secure_connection_failed_certificate_rej)
    is DavException -> when (e.code) {
        401 -> tr(R.string.core_credentials_rejected)
        403 -> tr(R.string.core_access_denied_by_the_server)
        404 -> tr(R.string.core_this_server_does_not_seem_to_be_a_nextcl)
        429, 503 -> {
            val wait = e.retryAfterSeconds?.takeIf { it > 0 }
            if (wait == null) tr(R.string.core_server_busy_try_again_later)
            else tr(R.string.core_server_busy_try_again_in_x, shortDelay(wait))
        }
        else -> tr(R.string.core_the_server_returned_an_error_x, e.code)
    }
    is IOException -> tr(R.string.core_network_problem_x, e.message ?: tr(R.string.core_connection_failed))
    else -> e.message ?: tr(R.string.core_unexpected_error)
}
