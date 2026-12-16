package app.myown.core.dav

import okhttp3.HttpUrl

/** Une collection CalDAV (agenda ou liste de tâches) telle que la décrit le serveur. */
data class CalendarInfo(
    val url: String,
    val displayName: String,
    val color: String?,
    val supportsEvents: Boolean,
    val supportsTodos: Boolean,
    val ctag: String?,
    val syncToken: String?,
    val writable: Boolean,
    val order: Int?,
    val ownerDisplayName: String?,
    val isShared: Boolean,
    /** Abonnement à un lien (« Nouvel abonnement depuis un lien ») : en lecture seule, rafraîchi par Nextcloud. */
    val isSubscription: Boolean = false,
)

class CalendarObject(val href: String, val etag: String?, val data: String?)

/** Résultat d'une synchro par différence (RFC 6578). */
class SyncResult(val changed: List<CalendarObject>, val deletedHrefs: List<String>, val newToken: String?, val fullResync: Boolean)

/**
 * Client CalDAV pour Nextcloud. Découverte : `current-user-principal` → `calendar-home-set` →
 * collections de l'accueil. Synchro : `sync-collection` puis `calendar-multiget` des changements.
 */
class CalDavClient(val dav: DavClient) {

    private var homeCache: HttpUrl? = null

    suspend fun calendarHome(): HttpUrl {
        homeCache?.let { return it }
        val root = dav.resolve("/remote.php/dav/")
        val p = dav.propfind(root, 0, PROPFIND_PRINCIPAL).responses.firstOrNull()
        val principalHref = p?.prop(Ns.DAV, "current-user-principal")?.childElements(Ns.DAV, "href")?.firstOrNull()?.textContent?.trim()
            ?: "/remote.php/dav/principals/users/${dav.account.loginName}/"
        val h = dav.propfind(dav.resolve(principalHref), 0, PROPFIND_HOME).responses.firstOrNull()
        val homeHref = h?.prop(Ns.CALDAV, "calendar-home-set")?.childElements(Ns.DAV, "href")?.firstOrNull()?.textContent?.trim()
            ?: "/remote.php/dav/calendars/${dav.account.loginName}/"
        return dav.resolve(homeHref).also { homeCache = it }
    }

    suspend fun listCalendars(): List<CalendarInfo> {
        val home = calendarHome()
        val ms = dav.propfind(home, 1, PROPFIND_CALENDARS)
        // Sans l'en-tête, les abonnements gardent leur vrai type : c'est ainsi qu'on les reconnaît.
        val subscriptions = dav.propfind(home, 1, PROPFIND_TYPE, mapOf(WEBCAL_CACHING to "Off")).responses
            .filter { it.prop(Ns.DAV, "resourcetype")?.childElements(Ns.CS, "subscribed")?.isNotEmpty() == true }
            .map { dav.resolve(it.href).toString() }.toSet()
        return ms.responses.mapNotNull { r ->
            val rt = r.prop(Ns.DAV, "resourcetype") ?: return@mapNotNull null
            if (rt.childElements(Ns.CALDAV, "calendar").isEmpty()) return@mapNotNull null
            val comps = r.prop(Ns.CALDAV, "supported-calendar-component-set")
                ?.childElements(Ns.CALDAV, "comp")?.map { it.getAttribute("name").uppercase() }
            val privileges = r.prop(Ns.DAV, "current-user-privilege-set")
                ?.childElements(Ns.DAV, "privilege")?.flatMap { it.childElements() }?.map { it.localName }.orEmpty()
            val writable = privileges.isEmpty() || privileges.any { it == "write" || it == "write-content" || it == "all" }
            val owner = r.text(Ns.NC, "owner-displayname")
            val shared = r.has(Ns.OC, "owner-principal") && r.text(Ns.OC, "owner-principal")?.endsWith("/${dav.account.loginName}") == false
            val url = dav.resolve(r.href).toString()
            CalendarInfo(
                url = url,
                displayName = r.text(Ns.DAV, "displayname") ?: r.href.trimEnd('/').substringAfterLast('/'),
                color = r.text(Ns.APPLE, "calendar-color")?.let(::normalizeColor),
                supportsEvents = comps == null || "VEVENT" in comps,
                // Nextcloud annonce VTODO sur tout abonnement, même un flux d'événements.
                supportsTodos = (comps == null || "VTODO" in comps) && url !in subscriptions,
                ctag = r.text(Ns.CS, "getctag"),
                syncToken = r.text(Ns.DAV, "sync-token"),
                writable = writable,
                order = r.text(Ns.APPLE, "calendar-order")?.toIntOrNull(),
                ownerDisplayName = owner,
                isShared = shared,
                isSubscription = url in subscriptions,
            )
        }.filter { !it.url.endsWith("/inbox/") && !it.url.endsWith("/outbox/") && !it.url.contains("/trashbin") }
    }

    /**
     * Synchro différentielle. Avec [token] null : tout le contenu. Si le serveur refuse le jeton
     * (expiré), on refait une synchro complète et [SyncResult.fullResync] le signale.
     */
    suspend fun sync(calendarUrl: String, token: String?): SyncResult {
        val url = dav.resolve(calendarUrl)
        val ms = try {
            dav.report(url, 1, syncCollection(token))
        } catch (e: DavException) {
            if (token != null && (e.code == 403 || e.code == 409 || e.code == 400 || e.code == 507)) {
                return sync(calendarUrl, null).let { SyncResult(it.changed, it.deletedHrefs, it.newToken, true) }
            }
            throw e
        }
        val deleted = ms.responses.filter { it.status == 404 }.map { it.href }
        val changed = ms.responses.filter { it.status != 404 && it.href.endsWith(".ics") }
        val objects = multiget(calendarUrl, changed.map { it.href })
        return SyncResult(objects, deleted, ms.syncToken, token == null)
    }

    /**
     * Synchro par comparaison des ETags, pour les abonnements : Nextcloud y répond à
     * `sync-collection` par une liste vide. [known] : ETag connu de chaque objet, par URL absolue.
     * Le résultat ne porte pas de jeton.
     */
    suspend fun syncByEtags(calendarUrl: String, known: Map<String, String?>): SyncResult {
        val url = dav.resolve(calendarUrl)
        val remote = dav.propfind(url, 1, PROPFIND_ETAGS).responses
            .filter { it.status != 404 && it.href.endsWith(".ics") }
            .associate { dav.resolve(it.href).toString() to (it.text(Ns.DAV, "getetag") to it.href) }
        val changed = remote.filter { (abs, v) -> abs !in known || known[abs] != v.first }.map { it.value.second }
        val deleted = known.keys.filter { it !in remote }
        return SyncResult(multiget(calendarUrl, changed), deleted, null, false)
    }

    suspend fun multiget(calendarUrl: String, hrefs: List<String>): List<CalendarObject> {
        if (hrefs.isEmpty()) return emptyList()
        val url = dav.resolve(calendarUrl)
        return hrefs.chunked(100).flatMap { chunk ->
            val body = buildString {
                append("""<?xml version="1.0" encoding="utf-8"?><c:calendar-multiget xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav"><d:prop><d:getetag/><c:calendar-data/></d:prop>""")
                chunk.forEach { append("<d:href>").append(it.xmlEscape()).append("</d:href>") }
                append("</c:calendar-multiget>")
            }
            dav.report(url, 1, body).responses.map {
                CalendarObject(it.href, it.text(Ns.DAV, "getetag"), it.prop(Ns.CALDAV, "calendar-data")?.textContent)
            }
        }
    }

    /** Crée ou met à jour un objet. [etag] null = création. Renvoie le nouvel ETag. */
    suspend fun put(href: String, ics: String, etag: String?): String? =
        dav.put(dav.resolve(href), ics, "text/calendar; charset=utf-8", etag)

    suspend fun delete(href: String, etag: String?) = dav.delete(dav.resolve(href), etag)

    /** Crée un agenda ou une liste de tâches dans l'accueil CalDAV. */
    suspend fun createCalendar(slug: String, displayName: String, color: String, components: List<String>): String {
        val url = calendarHome().newBuilder().addPathSegment(slug).addPathSegment("").build()
        val comps = components.joinToString("") { """<c:comp name="$it"/>""" }
        val body = """<?xml version="1.0" encoding="utf-8"?>
<d:mkcol xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:a="http://apple.com/ns/ical/">
 <d:set><d:prop>
  <d:resourcetype><d:collection/><c:calendar/></d:resourcetype>
  <d:displayname>${displayName.xmlEscape()}</d:displayname>
  <a:calendar-color>${color.xmlEscape()}</a:calendar-color>
  <c:supported-calendar-component-set>$comps</c:supported-calendar-component-set>
 </d:prop></d:set>
</d:mkcol>"""
        dav.mkcol(url, "MKCOL", body)
        return url.toString()
    }

    companion object {
        /** Nextcloud renvoie `#RRGGBB` ou `#RRGGBBAA` : on ramène à `#RRGGBB`. */
        fun normalizeColor(c: String): String? {
            val v = c.trim()
            if (!v.startsWith("#")) return null
            return when (v.length) { 7 -> v; 9 -> v.take(7); 4 -> "#" + v.drop(1).map { "$it$it" }.joinToString(""); else -> null }
        }

        private const val PROPFIND_PRINCIPAL = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:current-user-principal/></d:prop></d:propfind>"""
        private const val PROPFIND_HOME = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav"><d:prop><c:calendar-home-set/></d:prop></d:propfind>"""
        private const val PROPFIND_ETAGS = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:"><d:prop><d:getetag/></d:prop></d:propfind>"""

        private const val PROPFIND_TYPE = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""

        private const val PROPFIND_CALENDARS = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav" xmlns:cs="http://calendarserver.org/ns/" xmlns:a="http://apple.com/ns/ical/" xmlns:oc="http://owncloud.org/ns" xmlns:nc="http://nextcloud.org/ns">
 <d:prop>
  <d:resourcetype/><d:displayname/><a:calendar-color/><a:calendar-order/>
  <c:supported-calendar-component-set/><cs:getctag/><d:sync-token/>
  <d:current-user-privilege-set/><oc:owner-principal/><nc:owner-displayname/>
 </d:prop>
</d:propfind>"""

        fun syncCollection(token: String?) = """<?xml version="1.0" encoding="utf-8"?>
<d:sync-collection xmlns:d="DAV:"><d:sync-token>${token?.xmlEscape() ?: ""}</d:sync-token><d:sync-level>1</d:sync-level><d:prop><d:getetag/></d:prop></d:sync-collection>"""
    }
}
