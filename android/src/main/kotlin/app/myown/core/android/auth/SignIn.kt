package app.myown.core.android.auth

import app.myown.core.android.R
import app.myown.core.android.util.tr
import app.myown.core.dav.DavClient
import app.myown.core.dav.DavDiscovery
import app.myown.core.dav.DavException
import app.myown.core.dav.NcAccount
import app.myown.core.nextcloud.LoginFlow
import app.myown.core.nextcloud.OcsClient
import app.myown.core.nextcloud.UserInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Connexion en cours, indépendante de l'écran. Pendant que la personne est dans le navigateur,
 * Android peut couper le réseau de l'appli, la mettre en pause, recréer l'écran ou l'arrêter : la
 * demande est gardée par [memory], un échec réseau n'arrête rien, et le retour à l'appli
 * ([foreground]) interroge aussitôt le serveur.
 */
class SignIn(
    private val userAgent: String,
    private val memory: Memory,
    private val scope: CoroutineScope,
    private val retryMs: Long = 2000,
    private val now: () -> Long = System::currentTimeMillis,
    private val onSignedIn: (NcAccount, displayName: String, userId: String) -> Unit,
) {
    /** Demande faite à Nextcloud, puis [account] dès que le serveur l'a donné. */
    data class Pending(val start: LoginFlow.Start, val startedAt: Long, val account: NcAccount? = null)

    interface Memory {
        fun load(): Pending?
        fun save(pending: Pending?)
    }

    sealed class State {
        data object Idle : State()
        /** [url] : page à ouvrir dans le navigateur. [problem] : dernier échec réseau, l'essai continue. */
        data class Working(val url: String? = null, val problem: String? = null) : State()
        /** [notNextcloud] : le serveur n'a pas de connexion par navigateur. */
        data class Failed(val message: String, val notNextcloud: Boolean = false) : State()
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    val foreground = MutableStateFlow(false)
    private var job: Job? = null

    // Au retour du navigateur, les connexions gardées ouvertes sont souvent mortes sans que rien ne le dise.
    private val http = DavClient.defaultClient.newBuilder()
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS)).callTimeout(10, TimeUnit.SECONDS).build()
    private val flow = LoginFlow(http, userAgent)

    /**
     * Commence une connexion par le navigateur. [otherServers] : voir [LoginScreen]. [bringBack] ramène à
     * l'appli si la réponse arrive alors que le navigateur est encore devant.
     */
    fun start(server: String, otherServers: String?, bringBack: () -> Unit = {}, openBrowser: (String) -> Unit) = run {
        val start = try {
            flow.start(server)
        } catch (e: DavException) {
            // Pas de Login Flow : ce n'est pas un Nextcloud, on propose l'identifiant et le mot de passe.
            if (otherServers == null || e.code !in setOf(401, 403, 404, 405)) throw e
            _state.value = State.Failed(tr(R.string.core_this_server_is_not_a_nextcloud_sign_in_w), notNextcloud = true)
            return@run
        }
        val pending = Pending(start, now())
        memory.save(pending)
        _state.value = State.Working(start.loginUrl)
        openBrowser(start.loginUrl)
        complete(pending, bringBack)
    }

    /** Reprend une connexion laissée en route, si l'appli a été arrêtée entre-temps. */
    fun resume() {
        if (job?.isActive == true) return
        val pending = memory.load() ?: return
        run { complete(pending) }
    }

    fun manual(server: String, login: String, password: String, otherServers: String?) = run {
        val acc = NcAccount(LoginFlow.normalizeServer(server), login, password)
        val (name, id) = check(acc, otherServers)
        onSignedIn(acc, name, id)
        _state.value = State.Idle
    }

    fun cancel() {
        job?.cancel()
        memory.save(null)
        _state.value = State.Idle
    }

    private fun run(block: suspend () -> Unit) {
        if (job?.isActive == true) return
        _state.value = State.Working()
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                memory.save(null)
                _state.value = State.Failed(describe(e))
            }
        }
    }

    private suspend fun complete(pending: Pending, bringBack: () -> Unit = {}) {
        val url = pending.start.loginUrl
        _state.value = State.Working(url)
        val acc = pending.account ?: untilAnswered(url) {
            if (now() - pending.startedAt > MAX_MS) throw Expired()
            flow.poll(pending.start)?.also { memory.save(pending.copy(account = it)) }
        }
        val user = untilAnswered(url) { OcsClient(DavClient(acc, userAgent, http)).currentUser() }
        onSignedIn(acc, user.displayName, user.id)
        memory.save(null)
        _state.value = State.Idle
        if (!foreground.value) bringBack()
    }

    /** Répète [ask] tant que la réponse manque ou que le réseau échoue. */
    private suspend fun <T : Any> untilAnswered(url: String, ask: suspend () -> T?): T {
        while (true) {
            try {
                val r = ask()
                if (r != null) return r
                _state.value = State.Working(url)
            } catch (e: IOException) {
                if (e is DavException && e.code != 429 && e.code < 500) throw e
                _state.value = State.Working(url, describe(e))
            }
            // Au plus tard dans [retryMs], ou tout de suite si la personne revient dans l'appli.
            withTimeoutOrNull(retryMs) { foreground.drop(1).first { it } }
        }
    }

    /** Vérifie un compte saisi à la main ; renvoie son nom affiché et son identifiant. */
    private suspend fun check(acc: NcAccount, otherServers: String?): Pair<String, String> {
        val dav = DavClient(acc, userAgent)
        val nc: UserInfo? = try {
            OcsClient(dav).currentUser()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (otherServers == null) throw e
            null
        }
        if (nc != null) return nc.displayName to nc.id
        // Pas un Nextcloud : le compte est valable si le serveur indique son principal DAV.
        val order = if (otherServers == "CardDAV") listOf(DavDiscovery.Service.CARDDAV, DavDiscovery.Service.CALDAV)
        else listOf(DavDiscovery.Service.CALDAV, DavDiscovery.Service.CARDDAV)
        var last: Exception? = null
        for (svc in order) {
            try {
                return (DavDiscovery.principal(dav, svc).displayName ?: acc.loginName) to acc.loginName
            } catch (e: CancellationException) {
                throw e
            } catch (e: DavException) {
                if (e.code == 401) throw e
                last = e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException(tr(R.string.core_no_x_service_found_at_this_address, otherServers))
    }

    private class Expired : Exception(tr(R.string.core_sign_in_timed_out))

    private companion object {
        /** Durée de vie d'une demande côté Nextcloud. */
        const val MAX_MS = 20 * 60_000L
    }
}
