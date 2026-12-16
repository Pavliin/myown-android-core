package app.myown.core.android.auth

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.myown.core.dav.DavClient
import app.myown.core.dav.DavException
import app.myown.core.dav.NcAccount
import app.myown.core.nextcloud.LoginFlow
import app.myown.core.nextcloud.OcsClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Écran de connexion commun. Chemin principal : Login Flow v2 dans le navigateur (le SSO
 * fonctionne, l'appli ne voit pas le mot de passe). Chemin de secours repliable : identifiant +
 * mot de passe d'application créé à la main dans Nextcloud.
 */
@Composable
fun LoginScreen(
    appName: String,
    icon: ImageVector,
    store: AccountStore,
    userAgent: String,
    defaultServer: String = "",
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var server by rememberSaveable { mutableStateOf(defaultServer) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingUrl by remember { mutableStateOf<String?>(null) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var login by rememberSaveable { mutableStateOf("") }
    var appPassword by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    val clipboard = LocalClipboardManager.current

    suspend fun finish(acc: NcAccount) {
        val user = OcsClient(DavClient(acc, userAgent)).currentUser()
        store.save(acc, user.displayName, user.id)
    }

    fun manual() {
        if (busy || server.isBlank() || login.isBlank() || appPassword.isBlank()) return
        error = null; busy = true
        scope.launch {
            try {
                finish(NcAccount(LoginFlow.normalizeServer(server), login, appPassword))
            } catch (e: Exception) {
                error = describe(e)
            } finally { busy = false }
        }
    }

    fun startFlow() {
        error = null
        busy = true
        job = scope.launch {
            try {
                val flow = LoginFlow(userAgent = userAgent)
                val start = flow.start(server)
                pendingUrl = start.loginUrl
                openBrowser(context, start.loginUrl)
                finish(flow.poll(start))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = describe(e)
            } finally {
                busy = false
                pendingUrl = null
            }
        }
    }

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
                    "Connectez-vous à votre Nextcloud. La connexion se fait dans le navigateur ; l'appli ne voit jamais votre mot de passe.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                OutlinedTextField(
                    value = server,
                    onValueChange = { server = it.trim() },
                    label = { Text("Adresse du serveur") },
                    placeholder = { Text("nextcloud.exemple.fr") },
                    leadingIcon = { Icon(Icons.Outlined.Cloud, null) },
                    singleLine = true,
                    enabled = !busy,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                if (!busy) {
                    Button(onClick = ::startFlow, enabled = server.isNotBlank(), modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Text("Se connecter")
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(12.dp))
                        Text("En attente de la connexion dans le navigateur…")
                    }
                    // Les pages de Nextcloud ne guident pas : deux écrans avant le SSO, en anglais parfois.
                    Text(
                        "Dans le navigateur : « Se connecter » (Log in), puis le bouton de connexion de votre organisation " +
                            "(par exemple « Se connecter avec authentik ») plutôt que le formulaire, et enfin « Autoriser l'accès » (Grant access).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    pendingUrl?.let { url ->
                        Row {
                            TextButton(onClick = { openBrowser(context, url) }) { Text("Rouvrir") }
                            TextButton(onClick = { clipboard.setText(AnnotatedString(url)) }) { Text("Copier le lien") }
                            TextButton(onClick = { job?.cancel(); busy = false }) { Text("Annuler") }
                        }
                    }
                }
                error?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(24.dp))
                TextButton(onClick = { advanced = !advanced }) {
                    Text(if (advanced) "Masquer la connexion manuelle" else "Connexion avec un mot de passe d'application")
                }
                AnimatedVisibility(advanced) {
                    Column {
                        OutlinedTextField(login, { login = it.trim() }, label = { Text("Identifiant") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            appPassword, { appPassword = it.trim() },
                            label = { Text("Mot de passe d'application") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                            keyboardActions = KeyboardActions(onGo = { manual() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "À créer dans Nextcloud : Paramètres personnels → Sécurité → Créer un mot de passe d'application.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        OutlinedButton(
                            enabled = !busy && server.isNotBlank() && login.isNotBlank() && appPassword.isNotBlank(),
                            onClick = { manual() },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Se connecter manuellement") }
                    }
                }
            }
        }
    }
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

/** Message d'erreur lisible, sans jargon. */
fun describe(e: Throwable): String = when (e) {
    is UnknownHostException -> "Serveur introuvable. Vérifiez l'adresse et la connexion."
    is SSLException -> "Connexion sécurisée impossible (certificat refusé)."
    is DavException -> when (e.code) {
        401 -> "Identifiants refusés."
        403 -> "Accès refusé par le serveur."
        404 -> "Ce serveur ne semble pas être un Nextcloud."
        else -> "Le serveur a répondu une erreur (${e.code})."
    }
    is IOException -> "Problème réseau : ${e.message ?: "connexion impossible"}"
    else -> e.message ?: "Erreur inattendue"
}
