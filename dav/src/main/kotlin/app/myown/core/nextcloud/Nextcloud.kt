package app.myown.core.nextcloud

import app.myown.core.text.msg
import app.myown.core.dav.DavClient
import app.myown.core.dav.DavException
import app.myown.core.dav.retryAfterSeconds
import app.myown.core.dav.NcAccount
import app.myown.core.dav.Ns
import app.myown.core.dav.xmlEscape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

private val json = Json { ignoreUnknownKeys = true }
private fun JsonElement?.str(key: String) = (this as? JsonObject)?.get(key)?.jsonPrimitive?.contentOrNull
private fun JsonElement?.int(key: String) = (this as? JsonObject)?.get(key)?.jsonPrimitive?.intOrNull

/**
 * Connexion par **Login Flow v2** : l'appli ne voit jamais le mot de passe. La personne se
 * connecte dans le navigateur (SSO Authentik compris) et Nextcloud remet un mot de passe
 * d'application, révocable dans Paramètres → Sécurité.
 */
class LoginFlow(private val http: OkHttpClient = DavClient.defaultClient, userAgent: String) {
    private val userAgent = app.myown.core.dav.asciiHeader(userAgent)

    data class Start(val loginUrl: String, val pollEndpoint: String, val token: String)

    suspend fun start(serverUrl: String): Start = withContext(Dispatchers.IO) {
        val url = normalizeServer(serverUrl).toHttpUrl().newBuilder().addPathSegments("index.php/login/v2").build()
        val req = Request.Builder().url(url).post(FormBody.Builder().build()).header("User-Agent", userAgent).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw DavException(r.code, msg("Login Flow indisponible", "Login Flow unavailable"), retryAfterSeconds = r.retryAfterSeconds())
            val o = json.parseToJsonElement(r.body!!.string()).jsonObject
            val poll = o["poll"]!!.jsonObject
            Start(o.str("login")!!, poll.str("endpoint")!!, poll.str("token")!!)
        }
    }

    /** Interroge le serveur jusqu'à la fin de la connexion (ou [timeoutMs]). */
    suspend fun poll(start: Start, timeoutMs: Long = 20 * 60_000L): NcAccount {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val res = withContext(Dispatchers.IO) {
                val req = Request.Builder().url(start.pollEndpoint)
                    .post(FormBody.Builder().add("token", start.token).build())
                    .header("User-Agent", userAgent).build()
                http.newCall(req).execute().use { r -> if (r.code == 200) r.body!!.string() else null }
            }
            if (res != null) {
                val o = json.parseToJsonElement(res)
                return NcAccount(o.str("server")!!, o.str("loginName")!!, o.str("appPassword")!!)
            }
            delay(2000)
        }
        throw IOException(msg("Connexion expirée", "Sign-in timed out"))
    }

    companion object {
        fun normalizeServer(input: String): String {
            var s = input.trim().trimEnd('/')
            if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
            return s.removeSuffix("/index.php")
        }
    }
}

data class UserInfo(val id: String, val displayName: String, val email: String?)

data class Sharee(val label: String, val shareType: Int, val shareWith: String) {
    val isGroup get() = shareType == ShareType.GROUP
}

object ShareType { const val USER = 0; const val GROUP = 1; const val LINK = 3 }

object Permission {
    const val READ = 1
    const val UPDATE = 2
    const val SHARE = 16
    const val READ_ONLY = READ
    const val EDIT = READ or UPDATE
}

data class Share(
    val id: String,
    val shareType: Int,
    val shareWith: String?,
    val shareWithDisplayName: String?,
    val ownerId: String,
    val ownerDisplayName: String,
    val permissions: Int,
    val path: String,
    val fileTarget: String,
    val itemType: String,
    val fileId: Long?,
) {
    val canEdit get() = permissions and Permission.UPDATE != 0
}

/** API OCS de Nextcloud : utilisateur courant, partages, recherche de destinataires, réglages Notes. */
class OcsClient(private val dav: DavClient) {

    private fun ocs(path: String): HttpUrl.Builder =
        dav.account.base.newBuilder().addPathSegments(path).addQueryParameter("format", "json")

    private suspend fun call(req: Request.Builder): JsonElement = withContext(Dispatchers.IO) {
        dav.http.newCall(req.header("OCS-APIRequest", "true").header("Accept", "application/json").build()).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw DavException(r.code, ocsMessage(body) ?: r.message, body, r.retryAfterSeconds())
            json.parseToJsonElement(body).jsonObject["ocs"]!!.jsonObject["data"] ?: JsonObject(emptyMap())
        }
    }

    private fun ocsMessage(body: String) = runCatching {
        json.parseToJsonElement(body).jsonObject["ocs"]!!.jsonObject["meta"].str("message")
    }.getOrNull()

    suspend fun currentUser(): UserInfo {
        val d = call(Request.Builder().url(ocs("ocs/v2.php/cloud/user").build()).get())
        return UserInfo(d.str("id")!!, d.str("display-name") ?: d.str("displayname") ?: d.str("id")!!, d.str("email"))
    }

    suspend fun searchSharees(query: String): List<Sharee> {
        val url = ocs("ocs/v2.php/apps/files_sharing/api/v1/sharees")
            .addQueryParameter("search", query).addQueryParameter("itemType", "file")
            .addQueryParameter("perPage", "20").addQueryParameter("lookup", "false").build()
        val d = call(Request.Builder().url(url).get()).jsonObject
        fun parse(arr: JsonElement?) = (arr as? JsonArray)?.mapNotNull { e ->
            val v = e.jsonObject["value"] ?: return@mapNotNull null
            Sharee(e.str("label") ?: v.str("shareWith")!!, v.int("shareType") ?: 0, v.str("shareWith")!!)
        }.orEmpty()
        val exact = d["exact"]?.jsonObject
        return (parse(exact?.get("users")) + parse(exact?.get("groups")) + parse(d["users"]) + parse(d["groups"]))
            .distinctBy { it.shareType to it.shareWith }
            .filter { it.shareType == ShareType.USER || it.shareType == ShareType.GROUP }
    }

    /** Partages d'un fichier (chemin relatif à la racine de l'utilisateur, ex. `/Notes/Courses.md`). */
    suspend fun sharesOf(path: String): List<Share> {
        val url = ocs("ocs/v2.php/apps/files_sharing/api/v1/shares").addQueryParameter("path", path).addQueryParameter("reshares", "true").build()
        return parseShares(call(Request.Builder().url(url).get()))
    }

    suspend fun sharedWithMe(): List<Share> {
        val url = ocs("ocs/v2.php/apps/files_sharing/api/v1/shares").addQueryParameter("shared_with_me", "true").build()
        return parseShares(call(Request.Builder().url(url).get()))
    }

    suspend fun sharedByMe(): List<Share> {
        val url = ocs("ocs/v2.php/apps/files_sharing/api/v1/shares").build()
        return parseShares(call(Request.Builder().url(url).get()))
    }

    suspend fun createShare(path: String, shareType: Int, shareWith: String, permissions: Int): Share {
        val body = FormBody.Builder().add("path", path).add("shareType", shareType.toString())
            .add("shareWith", shareWith).add("permissions", permissions.toString()).build()
        val d = call(Request.Builder().url(ocs("ocs/v2.php/apps/files_sharing/api/v1/shares").build()).post(body))
        return parseShare(d)
    }

    suspend fun updateShare(id: String, permissions: Int): Share {
        val body = FormBody.Builder().add("permissions", permissions.toString()).build()
        val d = call(Request.Builder().url(ocs("ocs/v2.php/apps/files_sharing/api/v1/shares/$id").build()).put(body))
        return parseShare(d)
    }

    suspend fun deleteShare(id: String) {
        call(Request.Builder().url(ocs("ocs/v2.php/apps/files_sharing/api/v1/shares/$id").build()).delete())
    }

    /** Dossier des notes configuré dans l'appli Notes (défaut « Notes »). */
    suspend fun notesPath(): String = runCatching {
        withContext(Dispatchers.IO) {
            val url = dav.account.base.newBuilder().addPathSegments("index.php/apps/notes/api/v1/settings").build()
            dav.http.newCall(Request.Builder().url(url).get().header("Accept", "application/json").build()).execute().use { r ->
                if (!r.isSuccessful) null else json.parseToJsonElement(r.body!!.string()).str("notesPath")
            }
        }
    }.getOrNull()?.trim('/')?.takeIf { it.isNotEmpty() } ?: "Notes"

    private fun parseShares(d: JsonElement): List<Share> = (d as? JsonArray)?.map(::parseShare).orEmpty()

    private fun parseShare(e: JsonElement) = Share(
        id = e.str("id")!!,
        shareType = e.int("share_type") ?: 0,
        shareWith = e.str("share_with"),
        shareWithDisplayName = e.str("share_with_displayname"),
        ownerId = e.str("uid_owner") ?: "",
        ownerDisplayName = e.str("displayname_owner") ?: e.str("uid_owner") ?: "",
        permissions = e.int("permissions") ?: 1,
        path = e.str("path") ?: "",
        fileTarget = e.str("file_target") ?: "",
        itemType = e.str("item_type") ?: "file",
        fileId = (e as? JsonObject)?.get("item_source")?.jsonPrimitive?.longOrNull,
    )
}

/** Un fichier vu par WebDAV. [path] est relatif à la racine de l'utilisateur, sans `/` final. */
data class RemoteFile(
    val path: String,
    val isDirectory: Boolean,
    val etag: String?,
    val lastModified: Long,
    val size: Long,
    val fileId: Long?,
    val permissions: String,
    val favorite: Boolean,
) {
    val name get() = path.substringAfterLast('/')
    val canWrite get() = permissions.contains('W') || permissions.contains('N') || permissions.isEmpty()
    val isShared get() = permissions.contains('S')
}

/** Accès aux fichiers de l'utilisateur via `/remote.php/dav/files/<user>/`. */
class FilesClient(val dav: DavClient) {

    private val root: HttpUrl get() = dav.account.base.newBuilder()
        .addPathSegments("remote.php/dav/files").addPathSegment(dav.account.loginName).build()

    fun url(path: String): HttpUrl {
        val b = root.newBuilder()
        path.trim('/').split('/').filter { it.isNotEmpty() }.forEach { b.addPathSegment(it) }
        return b.build()
    }

    private fun relative(href: String): String {
        val decoded = java.net.URLDecoder.decode(href.replace("+", "%2B"), "UTF-8")
        val marker = "/remote.php/dav/files/${dav.account.loginName}"
        return decoded.substringAfter(marker).trim('/')
    }

    suspend fun list(path: String, depth: Int = 1): List<RemoteFile> {
        val ms = try {
            dav.propfind(url(path).newBuilder().addPathSegment("").build(), depth, PROPS)
        } catch (e: DavException) {
            if (e.code == 404) return emptyList() else throw e
        }
        return ms.responses.map(::toFile)
    }

    suspend fun stat(path: String): RemoteFile? = try {
        dav.propfind(url(path), 0, PROPS).responses.firstOrNull()?.let(::toFile)
    } catch (e: DavException) {
        if (e.code == 404) null else throw e
    }

    suspend fun read(path: String): Pair<String, String?> = dav.get(url(path))

    suspend fun write(path: String, content: String, etag: String?): String? =
        dav.put(url(path), content, "text/markdown; charset=utf-8", etag)

    suspend fun delete(path: String, etag: String?) = dav.delete(url(path), etag)

    suspend fun move(from: String, to: String) = dav.move(url(from), url(to))

    suspend fun mkdirs(path: String) {
        var cur = ""
        for (seg in path.trim('/').split('/').filter { it.isNotEmpty() }) {
            cur = if (cur.isEmpty()) seg else "$cur/$seg"
            dav.mkcol(url(cur))
        }
    }

    suspend fun setFavorite(path: String, favorite: Boolean) {
        val body = """<?xml version="1.0"?><d:propertyupdate xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns"><d:set><d:prop><oc:favorite>${if (favorite) 1 else 0}</oc:favorite></d:prop></d:set></d:propertyupdate>"""
        dav.request(url(path), "PROPPATCH", body, 0)
    }

    private fun toFile(r: app.myown.core.dav.DavResponse): RemoteFile {
        val isDir = r.prop(Ns.DAV, "resourcetype")?.getElementsByTagNameNS(Ns.DAV, "collection")?.length?.let { it > 0 } ?: false
        return RemoteFile(
            path = relative(r.href),
            isDirectory = isDir,
            etag = r.text(Ns.DAV, "getetag"),
            lastModified = r.text(Ns.DAV, "getlastmodified")?.let(::parseHttpDate) ?: 0L,
            size = r.text(Ns.DAV, "getcontentlength")?.toLongOrNull() ?: 0L,
            fileId = r.text(Ns.OC, "fileid")?.toLongOrNull(),
            permissions = r.text(Ns.OC, "permissions") ?: "",
            favorite = r.text(Ns.OC, "favorite") == "1",
        )
    }

    companion object {
        private const val PROPS = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns"><d:prop><d:resourcetype/><d:getetag/><d:getlastmodified/><d:getcontentlength/><oc:fileid/><oc:permissions/><oc:favorite/></d:prop></d:propfind>"""

        fun parseHttpDate(s: String): Long = runCatching {
            java.time.ZonedDateTime.parse(s, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrDefault(0L)

        @Suppress("unused")
        private fun escapeForXml(s: String) = s.xmlEscape()
    }
}
