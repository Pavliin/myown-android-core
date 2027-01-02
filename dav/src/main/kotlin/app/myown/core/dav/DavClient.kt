package app.myown.core.dav

import app.myown.core.text.msg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Erreur HTTP d'une requête DAV. 412 = l'objet a changé sur le serveur (ETag), 401 = accès révoqué.
 * [retryAfterSeconds] : délai demandé par le serveur (Retry-After), surtout avec 429 et 503.
 */
class DavException(
    val code: Int,
    message: String,
    val body: String? = null,
    val retryAfterSeconds: Long? = null,
) : IOException("HTTP $code : $message")

/** Délai Retry-After en secondes, donné en secondes ou en date HTTP. Null s'il est absent ou illisible. */
internal fun Response.retryAfterSeconds(nowMillis: Long = System.currentTimeMillis()): Long? {
    val value = header("Retry-After")?.trim() ?: return null
    value.toLongOrNull()?.let { return it.takeIf { s -> s >= 0 } }
    val date = headers.getDate("Retry-After") ?: return null
    // Arrondi à la seconde supérieure, pour ne pas revenir trop tôt ; date passée = plus d'attente.
    return ((date.time - nowMillis + 999) / 1000).coerceAtLeast(0)
}

/** Identifiants Nextcloud : identifiant de connexion + mot de passe d'application. */
data class NcAccount(val serverUrl: String, val loginName: String, val appPassword: String) {
    val base: HttpUrl get() = serverUrl.trimEnd('/').toHttpUrl()
}

object Ns {
    const val DAV = "DAV:"
    const val CALDAV = "urn:ietf:params:xml:ns:caldav"
    const val CARDDAV = "urn:ietf:params:xml:ns:carddav"
    const val CS = "http://calendarserver.org/ns/"
    const val APPLE = "http://apple.com/ns/ical/"
    const val OC = "http://owncloud.org/ns"
    const val NC = "http://nextcloud.org/ns"
}

/** Une réponse d'un multistatus : href + propriétés trouvées (statut 200) + statut global éventuel. */
class DavResponse(val href: String, val status: Int?, val props: Map<String, Element>) {
    fun prop(ns: String, local: String): Element? = props["$ns|$local"]
    fun text(ns: String, local: String): String? = prop(ns, local)?.textContent?.trim()?.takeIf { it.isNotEmpty() }
    fun has(ns: String, local: String) = props.containsKey("$ns|$local")
}

class Multistatus(val responses: List<DavResponse>, val syncToken: String?)

/** En-tête Nextcloud qui fait apparaître les abonnements comme des agendas (voir [DavClient]). */
const val WEBCAL_CACHING = "X-NC-CalDAV-Webcal-Caching"

/**
 * Petit client WebDAV au-dessus d'OkHttp. Toutes les écritures prennent un ETag (`If-Match`) ou
 * exigent l'absence (`If-None-Match: *`) : on n'écrase jamais une modification faite ailleurs.
 */
class DavClient(val account: NcAccount, userAgent: String, client: OkHttpClient? = null) {
    private val ua = asciiHeader(userAgent)

    val http: OkHttpClient = (client ?: defaultClient).newBuilder()
        .addInterceptor { chain ->
            val req = chain.request()
            chain.proceed(
                req.newBuilder()
                    .header("Authorization", okhttp3.Credentials.basic(account.loginName, account.appPassword, Charsets.UTF_8))
                    .header("User-Agent", ua)
                    // Nextcloud ne montre ses abonnements (« Nouvel abonnement depuis un lien ») comme
                    // des agendas, en lecture seule et synchronisables, qu'aux clients qui le demandent.
                    // Sans effet hors CalDAV. Une requête peut l'écarter en envoyant « Off ».
                    .header(WEBCAL_CACHING, req.header(WEBCAL_CACHING) ?: "On")
                    .build(),
            )
        }
        .build()

    fun resolve(href: String): HttpUrl = account.base.resolve(href) ?: throw IOException(msg("URL invalide : $href", "Invalid URL: $href"))

    suspend fun propfind(url: HttpUrl, depth: Int, body: String, headers: Map<String, String> = emptyMap()): Multistatus =
        multistatus(request(url, "PROPFIND", body, depth, headers))

    suspend fun report(url: HttpUrl, depth: Int, body: String): Multistatus =
        multistatus(request(url, "REPORT", body, depth))

    /** Hrefs changés et supprimés depuis un jeton, avant téléchargement des objets. */
    internal class CollectionChanges(val changed: List<String>, val deleted: List<String>, val newToken: String?, val full: Boolean)

    /**
     * `sync-collection` (RFC 6578) jusqu'au bout : un serveur peut tronquer sa réponse et le signaler
     * par un statut 507 sur la collection ; on redemande alors la suite avec le nouveau jeton.
     * [token] null ou refusé par le serveur (expiré) = tout le contenu, signalé par `full`.
     */
    internal suspend fun syncCollection(url: HttpUrl, token: String?): CollectionChanges {
        // Le dernier état connu d'un objet l'emporte : changé dans un morceau, supprimé dans le suivant.
        val deletedByHref = LinkedHashMap<String, Boolean>()
        val seen = mutableSetOf(token)
        var current = token
        while (true) {
            val ms = try {
                report(url, 1, syncCollectionBody(current))
            } catch (e: DavException) {
                if (token != null && e.code in setOf(400, 403, 409, 507)) return syncCollection(url, null)
                throw e
            }
            var truncated = false
            for (r in ms.responses) {
                if (r.status == 507 && isSame(url, r.href)) truncated = true
                else { deletedByHref.remove(r.href); deletedByHref[r.href] = r.status == 404 }
            }
            current = ms.syncToken
            // Sans nouveau jeton, la suite serait la même réponse : on s'arrête là.
            if (!truncated || current == null || !seen.add(current)) break
        }
        val (deleted, changed) = deletedByHref.entries.partition { it.value }
        return CollectionChanges(changed.map { it.key }, deleted.map { it.key }, current, token == null)
    }

    private fun isSame(url: HttpUrl, href: String) =
        url.resolve(href)?.encodedPath?.trimEnd('/') == url.encodedPath.trimEnd('/')

    suspend fun get(url: HttpUrl): Pair<String, String?> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).get().build()).execute().use { r ->
            check(r)
            r.body!!.string() to r.header("ETag")
        }
    }

    /**
     * PUT conditionnel. [ifMatch] = ETag connu (mise à jour), null = création (`If-None-Match: *`).
     * Renvoie le nouvel ETag si le serveur le donne (Nextcloud le donne).
     */
    suspend fun put(url: HttpUrl, body: String, contentType: String, ifMatch: String?): String? = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url).put(body.toRequestBody(contentType.toMediaType()))
        if (ifMatch != null) b.header("If-Match", ifMatch) else b.header("If-None-Match", "*")
        http.newCall(b.build()).execute().use { r -> check(r); r.header("ETag") }
    }

    suspend fun delete(url: HttpUrl, ifMatch: String?) = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url).delete()
        if (ifMatch != null) b.header("If-Match", ifMatch)
        http.newCall(b.build()).execute().use { r -> if (r.code != 404) check(r) }
    }

    suspend fun move(from: HttpUrl, to: HttpUrl, overwrite: Boolean = false) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(from).method("MOVE", null)
            .header("Destination", to.toString()).header("Overwrite", if (overwrite) "T" else "F").build()
        http.newCall(req).execute().use { check(it) }
    }

    suspend fun mkcol(url: HttpUrl, method: String = "MKCOL", body: String? = null) = withContext(Dispatchers.IO) {
        val rb: RequestBody? = body?.toRequestBody(XML)
        http.newCall(Request.Builder().url(url).method(method, rb).build()).execute().use { r ->
            if (r.code != 405) check(r) // 405 = existe déjà
        }
    }

    suspend fun request(url: HttpUrl, method: String, body: String, depth: Int, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url)
            .method(method, body.toRequestBody(XML))
            .header("Depth", if (depth < 0) "infinity" else depth.toString())
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        http.newCall(req).execute().use { r ->
            check(r)
            r.body!!.string()
        }
    }

    private fun check(r: Response) {
        if (!r.isSuccessful) {
            val body = runCatching { r.body?.string() }.getOrNull()
            throw DavException(r.code, r.message.ifEmpty { "erreur" }, body, r.retryAfterSeconds())
        }
    }

    companion object {
        val XML = "application/xml; charset=utf-8".toMediaType()
        val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

        private fun syncCollectionBody(token: String?) = """<?xml version="1.0" encoding="utf-8"?>
<d:sync-collection xmlns:d="DAV:"><d:sync-token>${token?.xmlEscape() ?: ""}</d:sync-token><d:sync-level>1</d:sync-level><d:prop><d:getetag/></d:prop></d:sync-collection>"""

        fun multistatus(xml: String): Multistatus {
            val doc = dbf.get().newDocumentBuilder().parse(xml.byteInputStream())
            val root = doc.documentElement
            val responses = root.childElements(Ns.DAV, "response").map { resp ->
                val href = resp.childElements(Ns.DAV, "href").firstOrNull()?.textContent?.trim().orEmpty()
                val status = resp.childElements(Ns.DAV, "status").firstOrNull()?.textContent?.let(::statusCode)
                val props = mutableMapOf<String, Element>()
                for (ps in resp.childElements(Ns.DAV, "propstat")) {
                    val code = ps.childElements(Ns.DAV, "status").firstOrNull()?.textContent?.let(::statusCode) ?: 200
                    if (code !in 200..299) continue
                    ps.childElements(Ns.DAV, "prop").firstOrNull()?.let { p ->
                        for (e in p.childElements()) props["${e.namespaceURI}|${e.localName}"] = e
                    }
                }
                DavResponse(href, status, props)
            }
            val token = root.childElements(Ns.DAV, "sync-token").firstOrNull()?.textContent?.trim()
            return Multistatus(responses, token)
        }

        private fun statusCode(s: String) = s.trim().split(' ').getOrNull(1)?.toIntOrNull()

        private val dbf = ThreadLocal.withInitial {
            DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            }
        }
    }
}

fun Element.childElements(ns: String? = null, local: String? = null): List<Element> {
    val out = mutableListOf<Element>()
    val nodes = childNodes
    for (i in 0 until nodes.length) {
        val n = nodes.item(i)
        if (n.nodeType == Node.ELEMENT_NODE) {
            val e = n as Element
            if ((ns == null || e.namespaceURI == ns) && (local == null || e.localName == local)) out += e
        }
    }
    return out
}

fun String.xmlEscape(): String = replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

/** Les en-têtes HTTP doivent rester en ASCII (OkHttp refuse « Tâches ») : on retire les accents. */
fun asciiHeader(s: String): String =
    java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").replace(Regex("[^\\x20-\\x7E]"), "?")
