package app.myown.core.ical

/**
 * Fusion à trois d'un objet iCalendar, propriété par propriété.
 *
 * Utilisée quand une modification locale (faite hors ligne) rencontre une version serveur plus
 * récente (HTTP 412) : pour chaque propriété, si notre version a changé par rapport à la base on
 * garde la nôtre, sinon on prend celle du serveur. Exemple : j'ai renommé la tâche dans le métro,
 * quelqu'un l'a cochée sur le web → les deux changements sont gardés.
 */
object ICalMerge {

    fun merge(base: String, local: String, remote: String): String = runCatching {
        val b = ICalParser.parse(base)
        val l = ICalParser.parse(local)
        val r = ICalParser.parse(remote)
        val out = r.deepCopy()
        // Composants appariés par type + RECURRENCE-ID (le maître et ses exceptions).
        for (lc in l.components) {
            val key = key(lc)
            val bc = b.components.firstOrNull { key(it) == key }
            val oc = out.components.firstOrNull { key(it) == key }
            when {
                oc == null && bc == null -> out.components += lc.deepCopy() // ajouté chez nous
                oc == null -> {} // supprimé sur le serveur, pas touché chez nous… ou touché : on garde le serveur
                bc == null -> mergeComponent(ICalComponent(lc.name), lc, oc)
                else -> mergeComponent(bc, lc, oc)
            }
        }
        out.serialize()
    }.getOrDefault(local)

    private fun key(c: ICalComponent) = c.name + "|" + (c.value("RECURRENCE-ID") ?: "")

    private val VOLATILE = setOf("DTSTAMP", "LAST-MODIFIED", "SEQUENCE")

    private fun mergeComponent(base: ICalComponent, local: ICalComponent, out: ICalComponent) {
        val names = (local.properties.map { it.name } + base.properties.map { it.name }).toSet() - VOLATILE
        for (name in names) {
            val bv = base.props(name).map { it.toString() }
            val lv = local.props(name).map { it.toString() }
            if (bv != lv) {
                // Changé chez nous : notre version gagne pour cette propriété.
                val idx = out.properties.indexOfFirst { it.name == name }
                out.properties.removeAll { it.name == name }
                val add = local.props(name).map { it.copy() }
                if (idx >= 0) out.properties.addAll(idx.coerceAtMost(out.properties.size), add) else out.properties.addAll(add)
            }
        }
        // Sous-composants (VALARM) : si nous les avons changés, les nôtres remplacent ceux du serveur.
        val bAl = base.components.map { it.serialize() }
        val lAl = local.components.map { it.serialize() }
        if (bAl != lAl) {
            out.components.clear()
            out.components.addAll(local.components.map { it.deepCopy() })
        }
        out.touch()
    }
}
