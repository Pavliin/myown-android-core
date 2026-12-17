package app.myown.core.dav

import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException

/**
 * Découverte standard d'un service CalDAV ou CardDAV (RFC 6764 et RFC 5397) : on cherche
 * `current-user-principal` à l'adresse saisie, puis à `/.well-known/caldav` (ou `carddav`), puis à
 * `/remote.php/dav/` (Nextcloud), puis à la racine. Le principal donne ensuite la collection
 * d'accueil (`calendar-home-set` / `addressbook-home-set`). Marche avec Nextcloud, Radicale,
 * Baïkal, SOGo et tout serveur qui suit ces RFC.
 */
object DavDiscovery {

    enum class Service(val wellKnown: String, val homeNs: String, val homeProp: String) {
        CALDAV("caldav", Ns.CALDAV, "calendar-home-set"),
        CARDDAV("carddav", Ns.CARDDAV, "addressbook-home-set"),
    }

    data class Principal(val url: HttpUrl, val displayName: String?)

    /** Adresses essayées, dans l'ordre, pour trouver le principal. */
    fun candidates(account: NcAccount, service: Service): List<HttpUrl> {
        val given = (account.serverUrl.trimEnd('/') + "/").toHttpUrl()
        return listOfNotNull(
            given.takeIf { it.encodedPath != "/" },
            given.resolve("/.well-known/${service.wellKnown}"),
            given.resolve("/remote.php/dav/"),
            given.resolve("/"),
        ).distinct()
    }

    suspend fun principal(dav: DavClient, service: Service): Principal {
        var last: Exception? = null
        for (c in candidates(dav.account, service)) {
            try {
                val r = dav.propfind(c, 0, PROPFIND_PRINCIPAL).responses.firstOrNull() ?: continue
                val href = r.prop(Ns.DAV, "current-user-principal")?.childElements(Ns.DAV, "href")
                    ?.firstOrNull()?.textContent?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                val url = c.resolve(href) ?: continue
                val name = runCatching { dav.propfind(url, 0, PROPFIND_NAME).responses.firstOrNull()?.text(Ns.DAV, "displayname") }.getOrNull()
                return Principal(url, name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: DavException) {
                // Un 401 peut venir d'une redirection vers un autre hôte (OkHttp n'y renvoie pas les
                // identifiants) : on essaie les autres adresses, et on ne le signale qu'à la fin.
                if (last !is DavException || last.code != 401) last = e
            } catch (e: Exception) {
                if (last == null) last = e
            }
        }
        throw last ?: IOException("Aucun service ${service.wellKnown.uppercase()} trouvé à cette adresse")
    }

    suspend fun home(dav: DavClient, service: Service): HttpUrl {
        val p = principal(dav, service)
        val h = dav.propfind(p.url, 0, propfindHome(service)).responses.firstOrNull()
        val href = h?.prop(service.homeNs, service.homeProp)?.childElements(Ns.DAV, "href")?.firstOrNull()?.textContent?.trim()
            ?: throw IOException("Le serveur n'indique pas où sont les ${if (service == Service.CALDAV) "agendas" else "carnets d'adresses"}")
        return p.url.resolve(href) ?: throw IOException("URL invalide : $href")
    }

    private const val PROPFIND_PRINCIPAL =
        """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:current-user-principal/></d:prop></d:propfind>"""
    private const val PROPFIND_NAME =
        """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:displayname/></d:prop></d:propfind>"""

    private fun propfindHome(s: Service) =
        """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:" xmlns:x="${s.homeNs}"><d:prop><x:${s.homeProp}/></d:prop></d:propfind>"""
}
