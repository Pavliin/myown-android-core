package app.myown.core.dav

import okhttp3.HttpUrl

/** Un carnet d'adresses CardDAV tel que le décrit le serveur. */
data class AddressBookInfo(
    val url: String,
    val displayName: String,
    val syncToken: String?,
    val writable: Boolean,
    val ownerDisplayName: String?,
    val isShared: Boolean,
    /**
     * Carnet généré par Nextcloud, pas par l'utilisateur : « Accounts » (tous les comptes de
     * l'instance) ou « Recently contacted » (appli Contacts Interaction). Non synchronisé par défaut.
     */
    val isSystem: Boolean,
) {
    /** Nom à afficher, en français pour les carnets générés. */
    val label: String get() = when {
        url.contains("z-server-generated--system") -> "Comptes de l'instance"
        url.contains("contactsinteraction--recent") -> "Contactés récemment"
        else -> displayName
    }
}

/**
 * Client CardDAV pour Nextcloud, même logique que [CalDavClient] : découverte
 * (`addressbook-home-set`), synchro par différence (`sync-collection`), puis
 * `addressbook-multiget` des cartes changées. Les objets et résultats sont les mêmes types.
 */
class CardDavClient(val dav: DavClient) {

    private var homeCache: HttpUrl? = null

    suspend fun addressBookHome(): HttpUrl {
        homeCache?.let { return it }
        val root = dav.resolve("/remote.php/dav/")
        val p = dav.propfind(root, 0, PROPFIND_PRINCIPAL).responses.firstOrNull()
        val principalHref = p?.prop(Ns.DAV, "current-user-principal")?.childElements(Ns.DAV, "href")?.firstOrNull()?.textContent?.trim()
            ?: "/remote.php/dav/principals/users/${dav.account.loginName}/"
        val h = dav.propfind(dav.resolve(principalHref), 0, PROPFIND_HOME).responses.firstOrNull()
        val homeHref = h?.prop(Ns.CARDDAV, "addressbook-home-set")?.childElements(Ns.DAV, "href")?.firstOrNull()?.textContent?.trim()
            ?: "/remote.php/dav/addressbooks/users/${dav.account.loginName}/"
        return dav.resolve(homeHref).also { homeCache = it }
    }

    /**
     * Carnets de l'accueil. Nextcloud y range aussi, selon sa version, le carnet « Comptes » de
     * l'instance (`z-server-generated--system`), marqué [AddressBookInfo.isSystem].
     */
    suspend fun listAddressBooks(): List<AddressBookInfo> = parseBooks(dav.propfind(addressBookHome(), 1, PROPFIND_BOOKS))

    private fun parseBooks(ms: Multistatus): List<AddressBookInfo> = ms.responses.mapNotNull { r ->
        val rt = r.prop(Ns.DAV, "resourcetype") ?: return@mapNotNull null
        if (rt.childElements(Ns.CARDDAV, "addressbook").isEmpty()) return@mapNotNull null
        val privileges = r.prop(Ns.DAV, "current-user-privilege-set")
            ?.childElements(Ns.DAV, "privilege")?.flatMap { it.childElements() }?.map { it.localName }.orEmpty()
        val system = r.href.contains("z-server-generated--") || r.href.contains("z-app-generated--")
        val writable = !system && (privileges.isEmpty() || privileges.any { it == "write" || it == "write-content" || it == "all" })
        val owner = r.text(Ns.NC, "owner-displayname")
        val shared = r.has(Ns.OC, "owner-principal") && r.text(Ns.OC, "owner-principal")?.endsWith("/${dav.account.loginName}") == false
        AddressBookInfo(
            url = dav.resolve(r.href).toString(),
            displayName = r.text(Ns.DAV, "displayname") ?: r.href.trimEnd('/').substringAfterLast('/'),
            syncToken = r.text(Ns.DAV, "sync-token"),
            writable = writable,
            ownerDisplayName = owner,
            isShared = shared,
            isSystem = system,
        )
    }

    /** Crée un carnet dans l'accueil (Nextcloud ne crée « Contacts » qu'à la première visite du web). */
    suspend fun createAddressBook(slug: String, displayName: String): String {
        val url = addressBookHome().newBuilder().addPathSegment(slug).addPathSegment("").build()
        val body = """<?xml version="1.0" encoding="utf-8"?>
<d:mkcol xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:carddav">
 <d:set><d:prop>
  <d:resourcetype><d:collection/><c:addressbook/></d:resourcetype>
  <d:displayname>${displayName.xmlEscape()}</d:displayname>
 </d:prop></d:set>
</d:mkcol>"""
        dav.mkcol(url, "MKCOL", body)
        return url.toString()
    }

    /** Synchro différentielle ; [token] null ou refusé par le serveur = tout le carnet. */
    suspend fun sync(bookUrl: String, token: String?): SyncResult {
        val url = dav.resolve(bookUrl)
        val ms = try {
            dav.report(url, 1, CalDavClient.syncCollection(token))
        } catch (e: DavException) {
            if (token != null && (e.code == 403 || e.code == 409 || e.code == 400 || e.code == 507)) {
                return sync(bookUrl, null).let { SyncResult(it.changed, it.deletedHrefs, it.newToken, true) }
            }
            throw e
        }
        val deleted = ms.responses.filter { it.status == 404 }.map { it.href }
        val changed = ms.responses.filter { it.status != 404 && it.href.endsWith(".vcf") }
        return SyncResult(multiget(bookUrl, changed.map { it.href }), deleted, ms.syncToken, token == null)
    }

    suspend fun multiget(bookUrl: String, hrefs: List<String>): List<CalendarObject> {
        if (hrefs.isEmpty()) return emptyList()
        val url = dav.resolve(bookUrl)
        return hrefs.chunked(50).flatMap { chunk ->
            val body = buildString {
                append("""<?xml version="1.0" encoding="utf-8"?><c:addressbook-multiget xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:carddav"><d:prop><d:getetag/><c:address-data/></d:prop>""")
                chunk.forEach { append("<d:href>").append(it.xmlEscape()).append("</d:href>") }
                append("</c:addressbook-multiget>")
            }
            dav.report(url, 1, body).responses.filter { it.status != 404 }.map {
                CalendarObject(it.href, it.text(Ns.DAV, "getetag"), it.prop(Ns.CARDDAV, "address-data")?.textContent)
            }
        }
    }

    /** Lit une carte : (texte, ETag), ou null si elle n'existe plus. */
    suspend fun get(href: String): Pair<String, String?>? = try {
        dav.get(dav.resolve(href))
    } catch (e: DavException) {
        if (e.code == 404 || e.code == 410) null else throw e
    }

    /** Crée ([etag] null) ou met à jour une carte. Renvoie le nouvel ETag. */
    suspend fun put(href: String, vcard: String, etag: String?): String? =
        dav.put(dav.resolve(href), vcard, "text/vcard; charset=utf-8", etag)

    suspend fun delete(href: String, etag: String?) = dav.delete(dav.resolve(href), etag)

    companion object {
        private const val PROPFIND_PRINCIPAL = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:current-user-principal/></d:prop></d:propfind>"""
        private const val PROPFIND_HOME = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:carddav"><d:prop><c:addressbook-home-set/></d:prop></d:propfind>"""
        private const val PROPFIND_BOOKS = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns" xmlns:nc="http://nextcloud.org/ns">
 <d:prop>
  <d:resourcetype/><d:displayname/><d:sync-token/>
  <d:current-user-privilege-set/><oc:owner-principal/><nc:owner-displayname/>
 </d:prop>
</d:propfind>"""
    }
}
