package app.myown.core.ical

import app.myown.core.text.msg
/**
 * Modèle iCalendar (RFC 5545) volontairement minimal et **fidèle** : chaque propriété est gardée
 * telle quelle (nom, paramètres, valeur brute), y compris celles qu'on ne connaît pas. On ne
 * modifie que ce qu'on touche, et on resérialise le reste à l'identique : un VTODO écrit par le
 * web Tasks ou un autre client ne perd rien en passant par nos applis.
 */
class ICalProperty(
    var name: String,
    val params: MutableList<Pair<String, String>> = mutableListOf(),
    var value: String,
) {
    /** Définition VTIMEZONE du TZID de cette propriété, posée à la lecture si le nom est inconnu. */
    internal var timeZone: VTimeZone? = null

    fun param(key: String): String? = params.firstOrNull { it.first.equals(key, true) }?.second

    fun setParam(key: String, v: String?) {
        params.removeAll { it.first.equals(key, true) }
        if (v != null) params += key.uppercase() to v
    }

    fun copy(): ICalProperty = ICalProperty(name, params.toMutableList(), value).also { it.timeZone = timeZone }

    override fun toString() = "$name${params.joinToString("") { ";${it.first}=${it.second}" }}:$value"
}

class ICalComponent(
    val name: String,
    val properties: MutableList<ICalProperty> = mutableListOf(),
    val components: MutableList<ICalComponent> = mutableListOf(),
) {
    fun prop(name: String): ICalProperty? = properties.firstOrNull { it.name.equals(name, true) }
    fun props(name: String): List<ICalProperty> = properties.filter { it.name.equals(name, true) }
    fun value(name: String): String? = prop(name)?.value

    /** Valeur TEXT désé­chappée (`\n`, `\,`, `\;`, `\\`). */
    fun text(name: String): String? = prop(name)?.value?.let(ICalText::unescape)

    fun setText(name: String, text: String?) = set(name, text?.let(ICalText::escape))

    /** Remplace (ou supprime si null) la première propriété du nom donné, en gardant sa position. */
    fun set(name: String, value: String?, params: List<Pair<String, String>> = emptyList()) {
        val idx = properties.indexOfFirst { it.name.equals(name, true) }
        properties.removeAll { it.name.equals(name, true) }
        if (value == null) return
        val p = ICalProperty(name.uppercase(), params.toMutableList(), value)
        if (idx >= 0) properties.add(idx.coerceAtMost(properties.size), p) else properties += p
    }

    fun remove(name: String) = properties.removeAll { it.name.equals(name, true) }

    fun child(name: String): ICalComponent? = components.firstOrNull { it.name.equals(name, true) }
    fun children(name: String): List<ICalComponent> = components.filter { it.name.equals(name, true) }

    fun deepCopy(): ICalComponent = ICalComponent(
        name,
        properties.map { it.copy() }.toMutableList(),
        components.map { it.deepCopy() }.toMutableList(),
    )

    fun serialize(): String = StringBuilder().also { write(it) }.toString()

    private fun write(sb: StringBuilder) {
        sb.append(fold("BEGIN:$name"))
        for (p in properties) sb.append(fold(p.toString()))
        for (c in components) c.write(sb)
        sb.append(fold("END:$name"))
    }

    companion object {
        /** Repli des lignes à 75 octets (RFC 5545 §3.1), sans couper un caractère UTF-8. */
        internal fun fold(line: String): String {
            val bytes = line.toByteArray(Charsets.UTF_8)
            if (bytes.size <= 75) return "$line\r\n"
            val sb = StringBuilder()
            var count = 0
            var limit = 75
            for (ch in line.codePoints().toArray()) {
                val s = String(Character.toChars(ch))
                val n = s.toByteArray(Charsets.UTF_8).size
                if (count + n > limit) {
                    sb.append("\r\n ")
                    count = 0
                    limit = 74
                }
                sb.append(s)
                count += n
            }
            return sb.append("\r\n").toString()
        }
    }
}

object ICalText {
    fun escape(s: String): String = buildString {
        for (c in s) when (c) {
            '\\' -> append("\\\\")
            ';' -> append("\\;")
            ',' -> append("\\,")
            '\n' -> append("\\n")
            '\r' -> {}
            else -> append(c)
        }
    }

    fun unescape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n', 'N' -> append('\n')
                    else -> append(n)
                }
                i += 2
            } else {
                append(c); i++
            }
        }
    }

    /** Découpe une liste TEXT séparée par des virgules non échappées (CATEGORIES). */
    fun splitList(s: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) { cur.append(c).append(s[i + 1]); i += 2; continue }
            if (c == ',') { out += unescape(cur.toString()); cur.clear() } else cur.append(c)
            i++
        }
        if (cur.isNotEmpty()) out += unescape(cur.toString())
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }
}

object ICalParser {
    class ParseException(msg: String) : Exception(msg)

    /** Renvoie le composant racine (normalement VCALENDAR). */
    fun parse(text: String): ICalComponent {
        val lines = unfold(text)
        val stack = ArrayDeque<ICalComponent>()
        var root: ICalComponent? = null
        for (line in lines) {
            if (line.isBlank()) continue
            val prop = parseLine(line) ?: continue
            when {
                prop.name.equals("BEGIN", true) -> {
                    val c = ICalComponent(prop.value.uppercase())
                    stack.lastOrNull()?.components?.add(c)
                    if (stack.isEmpty() && root == null) root = c
                    stack.addLast(c)
                }
                prop.name.equals("END", true) -> {
                    if (stack.isNotEmpty()) stack.removeLast()
                }
                else -> stack.lastOrNull()?.properties?.add(prop)
            }
        }
        return root?.also(::attachTimeZones) ?: throw ParseException(msg("Aucun composant iCalendar", "No iCalendar component"))
    }

    /** Relie aux VTIMEZONE du fichier les dates dont le TZID n'est pas un nom de fuseau connu. */
    private fun attachTimeZones(root: ICalComponent) {
        val zones = root.children("VTIMEZONE").mapNotNull { c -> c.value("TZID")?.let { it to c } }
            .filter { (id, _) -> ICalDate.knownZone(id) == null }
            .associate { (id, c) -> id.trim('"') to VTimeZone(c) }.filterValues { it.isValid }
        if (zones.isEmpty()) return
        fun visit(c: ICalComponent) {
            for (p in c.properties) p.param("TZID")?.let { p.timeZone = zones[it.trim('"')] }
            c.components.forEach(::visit)
        }
        visit(root)
    }

    internal fun unfold(text: String): List<String> {
        val out = mutableListOf<String>()
        for (raw in text.split("\r\n", "\n")) {
            if ((raw.startsWith(" ") || raw.startsWith("\t")) && out.isNotEmpty()) {
                out[out.size - 1] = out.last() + raw.substring(1)
            } else out += raw
        }
        return out
    }

    internal fun parseLine(line: String): ICalProperty? {
        // Nom, puis paramètres ;K=V (valeurs éventuellement entre guillemets), puis ':' valeur.
        var i = 0
        val n = line.length
        while (i < n && line[i] != ';' && line[i] != ':') i++
        if (i >= n) return null
        val name = line.substring(0, i).uppercase()
        val params = mutableListOf<Pair<String, String>>()
        while (i < n && line[i] == ';') {
            i++
            val ks = i
            while (i < n && line[i] != '=' && line[i] != ':' && line[i] != ';') i++
            val key = line.substring(ks, i).uppercase()
            var value = ""
            if (i < n && line[i] == '=') {
                i++
                val vs = i
                var inQuotes = false
                while (i < n) {
                    val c = line[i]
                    if (c == '"') inQuotes = !inQuotes
                    else if (!inQuotes && (c == ';' || c == ':')) break
                    i++
                }
                value = line.substring(vs, i)
            }
            params += key to value
        }
        if (i >= n || line[i] != ':') return null
        return ICalProperty(name, params, line.substring(i + 1))
    }
}
