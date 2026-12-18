package app.myown.core.vcard

import app.myown.core.text.msg
import app.myown.core.ical.ICalComponent
import app.myown.core.ical.ICalParser
import app.myown.core.ical.ICalProperty
import app.myown.core.ical.ICalText
import java.util.Base64
import java.util.UUID

/**
 * Contact tel que le téléphone le connaît : seulement les champs que le carnet d'adresses Android
 * sait afficher et modifier. Tout le reste de la vCard (champs inconnus, groupes Apple, clés,
 * catégories…) n'est jamais lu ici et reste intact grâce à [VCard.write].
 */
data class Contact(
    val uid: String = UUID.randomUUID().toString(),
    val formattedName: String? = null,
    val name: Name = Name(),
    val nickname: String? = null,
    val organization: String? = null,
    val department: String? = null,
    val title: String? = null,
    val phones: List<Typed> = emptyList(),
    val emails: List<Typed> = emptyList(),
    val addresses: List<Address> = emptyList(),
    val websites: List<String> = emptyList(),
    val note: String? = null,
    /** `AAAA-MM-JJ`, ou `--MM-JJ` quand l'année est inconnue (format du carnet Android). */
    val birthday: String? = null,
    /** Photo intégrée à la vCard (JPEG ou PNG), null si aucune ou si c'est un lien. */
    val photo: ByteArray? = null,
) {
    /** Nom à afficher : FN, sinon le nom reconstruit, sinon l'organisation. */
    val displayName: String
        get() = formattedName?.takeIf { it.isNotBlank() }
            ?: name.display().takeIf { it.isNotBlank() }
            ?: organization?.takeIf { it.isNotBlank() }
            ?: emails.firstOrNull()?.value ?: phones.firstOrNull()?.value ?: ""

    // ByteArray : égalité par contenu, sinon deux lectures du même contact seraient « différentes ».
    override fun equals(other: Any?): Boolean =
        other is Contact && fields() == other.fields() &&
            (photo?.contentEquals(other.photo) ?: (other.photo == null))

    override fun hashCode(): Int = fields().hashCode() * 31 + (photo?.contentHashCode() ?: 0)

    private fun fields() = listOf(uid, formattedName, name, nickname, organization, department, title, phones, emails, addresses, websites, note, birthday)
}

data class Name(
    val prefix: String? = null,
    val given: String? = null,
    val middle: String? = null,
    val family: String? = null,
    val suffix: String? = null,
) {
    fun display(): String = listOfNotNull(prefix, given, middle, family, suffix).filter { it.isNotBlank() }.joinToString(" ")
    val isEmpty get() = listOfNotNull(prefix, given, middle, family, suffix).all { it.isBlank() }
}

/**
 * Valeur typée (téléphone, courriel). [type] est un des types canoniques ci-dessous, ou
 * `custom:<libellé>` pour un libellé libre (X-ABLABEL d'Apple/Nextcloud, ou saisi sur le téléphone).
 */
data class Typed(val value: String, val type: String = OTHER) {
    companion object {
        const val CELL = "cell"; const val HOME = "home"; const val WORK = "work"; const val OTHER = "other"
        const val FAX_WORK = "fax_work"; const val FAX_HOME = "fax_home"; const val PAGER = "pager"; const val MAIN = "main"
        fun custom(label: String) = "custom:$label"
    }
}

data class Address(
    val type: String = Typed.HOME,
    val poBox: String? = null,
    val extended: String? = null,
    val street: String? = null,
    val city: String? = null,
    val region: String? = null,
    val postcode: String? = null,
    val country: String? = null,
) {
    val isEmpty get() = listOfNotNull(poBox, extended, street, city, region, postcode, country).all { it.isBlank() }
}

/**
 * Lecture et écriture fidèle des vCard 3.0 et 4.0 (RFC 2426 / 6350), au-dessus du même analyseur
 * de lignes que l'iCalendar.
 *
 * Écriture : on repart toujours de la vCard d'origine. Les propriétés que le téléphone gère sont
 * remplacées ; une valeur inchangée réutilise **la ligne d'origine telle quelle** (paramètres,
 * groupe, libellé), si bien qu'un contact modifié sur le téléphone ne perd rien de ce que le web
 * Contacts, un iPhone ou Mailu y avaient mis.
 */
object VCard {

    private val MANAGED = setOf("FN", "N", "NICKNAME", "ORG", "TITLE", "TEL", "EMAIL", "ADR", "URL", "NOTE", "BDAY", "PHOTO")

    fun parse(text: String): ICalComponent {
        val root = ICalParser.parse(text)
        return if (root.name == "VCARD") root else root.child("VCARD") ?: throw ICalParser.ParseException(msg("Pas de VCARD", "No VCARD"))
    }

    fun read(text: String): Contact = read(parse(text))

    fun read(card: ICalComponent): Contact {
        val v4 = card.value("VERSION")?.trim() == "4.0"
        val n = card.prop("N")?.let { structured(it.value) }.orEmpty()
        val org = card.prop("ORG")?.let { structured(it.value) }.orEmpty()
        return Contact(
            uid = card.value("UID")?.trim()?.removePrefix("urn:uuid:")?.takeIf { it.isNotEmpty() } ?: UUID.randomUUID().toString(),
            formattedName = card.text("FN")?.trim()?.ifEmpty { null },
            name = Name(n.getOrNull(3), n.getOrNull(1), n.getOrNull(2), n.getOrNull(0), n.getOrNull(4)).let { nm ->
                Name(nm.prefix.blankToNull(), nm.given.blankToNull(), nm.middle.blankToNull(), nm.family.blankToNull(), nm.suffix.blankToNull())
            },
            nickname = card.prop("NICKNAME")?.let { ICalText.splitList(it.value).joinToString(", ") }?.ifEmpty { null },
            organization = org.getOrNull(0).blankToNull(),
            department = org.drop(1).filter { it.isNotBlank() }.joinToString(", ").ifEmpty { null },
            title = card.text("TITLE")?.trim()?.ifEmpty { null },
            phones = byName(card, "TEL").mapNotNull { phone(card, it) },
            emails = byName(card, "EMAIL").mapNotNull { email(card, it) },
            addresses = byName(card, "ADR").mapNotNull { address(card, it) },
            websites = byName(card, "URL").map { ICalText.unescape(it.value).trim() }.filter { it.isNotEmpty() },
            note = card.text("NOTE")?.ifEmpty { null },
            birthday = card.prop("BDAY")?.let { birthday(it.value) },
            photo = card.prop("PHOTO")?.let { photo(it, v4) },
        )
    }

    /**
     * Écrit [c] dans la vCard [original] (null = nouveau contact, vCard 3.0). Renvoie le texte complet.
     */
    fun write(c: Contact, original: String?): String {
        val card = original?.let(::parse) ?: ICalComponent("VCARD").apply {
            properties += ICalProperty("VERSION", value = "3.0")
            properties += ICalProperty("PRODID", value = "-//MyOwn//Contacts Android//FR")
            properties += ICalProperty("UID", value = c.uid)
        }
        val v4 = card.value("VERSION")?.trim() == "4.0"
        val before = read(card)

        // Les propriétés gérées partent ; leurs compagnes de groupe aussi (item1.X-ABLABEL…).
        val oldProps = card.properties.filter { baseName(it) in MANAGED }
        val groupProps = card.properties.groupBy { group(it) }
        val removedGroups = oldProps.mapNotNull { group(it) }.toSet()
        card.properties.removeAll { baseName(it) in MANAGED || (group(it) != null && group(it) in removedGroups) }

        var nextItem = (card.properties.mapNotNull { group(it)?.removePrefix("ITEM")?.toIntOrNull() } +
            oldProps.mapNotNull { group(it)?.removePrefix("ITEM")?.toIntOrNull() }).maxOrNull()?.plus(1) ?: 1
        val out = mutableListOf<ICalProperty>()

        /** Réutilise les lignes d'origine d'une valeur inchangée, sinon fabrique les nouvelles. */
        fun <T> emit(name: String, items: List<T>, parse: (ICalProperty) -> T?, render: (T) -> List<ICalProperty>) {
            val pool = oldProps.filter { baseName(it) == name }.map { it to parse(it) }.toMutableList()
            for (item in items) {
                val hit = pool.indexOfFirst { it.second == item }
                if (hit >= 0) {
                    val prop = pool.removeAt(hit).first
                    out += prop
                    group(prop)?.let { g -> out += groupProps[g].orEmpty().filter { it !== prop && baseName(it) !in MANAGED } }
                } else out += render(item)
            }
        }

        fun labelled(name: String, params: List<Pair<String, String>>, value: String, label: String?): List<ICalProperty> {
            if (label == null) return listOf(ICalProperty(name, params.toMutableList(), value))
            val g = "ITEM${nextItem++}"
            return listOf(
                ICalProperty("$g.$name", params.toMutableList(), value),
                ICalProperty("$g.X-ABLABEL", value = ICalText.escape(label)),
            )
        }

        // Nom : FN obligatoire en vCard, N obligatoire en 3.0.
        val fn = c.formattedName?.takeIf { it.isNotBlank() } ?: c.displayName
        emit("FN", listOf(fn), { ICalText.unescape(it.value).trim() }) { listOf(ICalProperty("FN", value = ICalText.escape(it))) }
        emit("N", listOf(c.name), { p -> structured(p.value).let { Name(it.getOrNull(3).blankToNull(), it.getOrNull(1).blankToNull(), it.getOrNull(2).blankToNull(), it.getOrNull(0).blankToNull(), it.getOrNull(4).blankToNull()) } }) { nm ->
            if (nm.isEmpty && v4) emptyList()
            else listOf(ICalProperty("N", value = listOf(nm.family, nm.given, nm.middle, nm.prefix, nm.suffix).joinToString(";") { ICalText.escape(it.orEmpty()) }))
        }
        emit("NICKNAME", listOfNotNull(c.nickname), { p -> ICalText.splitList(p.value).joinToString(", ") }) { listOf(ICalProperty("NICKNAME", value = ICalText.escape(it))) }
        val orgItem = if (c.organization == null && c.department == null) null else c.organization.orEmpty() to c.department
        emit("ORG", listOfNotNull(orgItem), { p -> structured(p.value).let { it.getOrNull(0).orEmpty() to it.drop(1).filter { s -> s.isNotBlank() }.joinToString(", ").ifEmpty { null } } }) { (o, d) ->
            listOf(ICalProperty("ORG", value = (listOf(o) + listOfNotNull(d)).joinToString(";") { ICalText.escape(it) }))
        }
        emit("TITLE", listOfNotNull(c.title), { ICalText.unescape(it.value).trim() }) { listOf(ICalProperty("TITLE", value = ICalText.escape(it))) }
        emit("TEL", c.phones, { phone(card, it, groupProps) }) { t ->
            val (types, label) = phoneTypes(t.type)
            val value = if (v4) "tel:${t.value}" else t.value
            labelled("TEL", listOfNotNull(types?.let { "TYPE" to it }, if (v4) "VALUE" to "uri" else null), value, label)
        }
        emit("EMAIL", c.emails, { email(card, it, groupProps) }) { t ->
            val (types, label) = simpleTypes(t.type, internet = !v4)
            labelled("EMAIL", listOfNotNull(types?.let { "TYPE" to it }), t.value, label)
        }
        emit("ADR", c.addresses, { address(card, it, groupProps) }) { a ->
            val (types, label) = simpleTypes(a.type, internet = false)
            val value = listOf(a.poBox, a.extended, a.street, a.city, a.region, a.postcode, a.country).joinToString(";") { ICalText.escape(it.orEmpty()) }
            labelled("ADR", listOfNotNull(types?.let { "TYPE" to it }), value, label)
        }
        emit("URL", c.websites, { ICalText.unescape(it.value).trim() }) { listOf(ICalProperty("URL", value = it)) }
        emit("NOTE", listOfNotNull(c.note), { ICalText.unescape(it.value) }) { listOf(ICalProperty("NOTE", value = ICalText.escape(it))) }
        emit("BDAY", listOfNotNull(c.birthday), { birthday(it.value) }) { b ->
            listOf(
                if (b.startsWith("--") && !v4) ICalProperty("BDAY", mutableListOf("X-APPLE-OMIT-YEAR" to "1604"), "1604-${b.drop(2)}")
                else ICalProperty("BDAY", value = b),
            )
        }
        // Photo : la ligne d'origine est gardée si l'image n'a pas changé (même lien non intégré).
        val photoUnchanged = c.photo == null && before.photo == null || (c.photo != null && before.photo != null && c.photo.contentEquals(before.photo))
        if (photoUnchanged) out += oldProps.filter { baseName(it) == "PHOTO" }
        else if (c.photo != null) {
            val png = c.photo.size > 4 && c.photo[1] == 'P'.code.toByte() && c.photo[2] == 'N'.code.toByte()
            val b64 = Base64.getEncoder().encodeToString(c.photo)
            out += if (v4) ICalProperty("PHOTO", value = "data:image/${if (png) "png" else "jpeg"};base64,$b64")
            else ICalProperty("PHOTO", mutableListOf("ENCODING" to "b", "TYPE" to if (png) "PNG" else "JPEG"), b64)
        }

        // Juste après VERSION/PRODID/UID, dans l'ordre habituel.
        val anchor = card.properties.indexOfLast { baseName(it) in setOf("VERSION", "PRODID", "UID") }.let { if (it < 0) 0 else it + 1 }
        card.properties.addAll(anchor, out)
        if (card.prop("UID") == null) card.properties.add(1.coerceAtMost(card.properties.size), ICalProperty("UID", value = c.uid))
        card.set("REV", java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS).toString().replace("-", "").replace(":", ""))
        return card.serialize()
    }

    /**
     * Fusion à trois, champ par champ : [base] = contact à la dernière synchro, [local] = sur le
     * téléphone, [server] = version actuelle du serveur. Un champ modifié sur le téléphone l'emporte ;
     * sinon la version du serveur reste. Pour les listes (téléphones, courriels, adresses, sites), on
     * applique au serveur les ajouts et retraits faits sur le téléphone : un numéro ajouté de chaque
     * côté donne les deux.
     */
    fun merge(base: Contact, local: Contact, server: Contact): Contact {
        fun <T> pick(b: T, l: T, s: T): T = if (l != b) l else s
        fun <T> list(b: List<T>, l: List<T>, s: List<T>): List<T> {
            val removed = b.filter { it !in l }
            val added = l.filter { it !in b }
            return s.filter { it !in removed } + added.filter { it !in s }
        }
        val photoChanged = !(local.photo?.contentEquals(base.photo) ?: (base.photo == null))
        return server.copy(
            formattedName = pick(base.formattedName, local.formattedName, server.formattedName),
            name = pick(base.name, local.name, server.name),
            nickname = pick(base.nickname, local.nickname, server.nickname),
            organization = pick(base.organization, local.organization, server.organization),
            department = pick(base.department, local.department, server.department),
            title = pick(base.title, local.title, server.title),
            phones = list(base.phones, local.phones, server.phones),
            emails = list(base.emails, local.emails, server.emails),
            addresses = list(base.addresses, local.addresses, server.addresses),
            websites = list(base.websites, local.websites, server.websites),
            note = pick(base.note, local.note, server.note),
            birthday = pick(base.birthday, local.birthday, server.birthday),
            photo = if (photoChanged) local.photo else server.photo,
        )
    }

    // --- lecture des valeurs ---

    private fun byName(card: ICalComponent, name: String) = card.properties.filter { baseName(it) == name }

    /** `item1.TEL` → `TEL`. */
    fun baseName(p: ICalProperty) = p.name.substringAfter('.')
    private fun group(p: ICalProperty) = p.name.takeIf { '.' in it }?.substringBefore('.')

    private fun label(card: ICalComponent, p: ICalProperty, groups: Map<String?, List<ICalProperty>>? = null): String? {
        val g = group(p) ?: return null
        val props = groups?.get(g) ?: card.properties.filter { group(it) == g }
        return props.firstOrNull { baseName(it) == "X-ABLABEL" }?.let { ICalText.unescape(it.value) }
            ?.removePrefix("_\$!<")?.removeSuffix(">!\$_")?.trim()?.ifEmpty { null }
    }

    private fun types(p: ICalProperty): Set<String> =
        p.params.filter { it.first == "TYPE" }.flatMap { it.second.trim('"').split(',') }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

    private fun phone(card: ICalComponent, p: ICalProperty, groups: Map<String?, List<ICalProperty>>? = null): Typed? {
        val v = ICalText.unescape(p.value).trim().removePrefix("tel:").trim()
        if (v.isEmpty()) return null
        label(card, p, groups)?.let { return Typed(v, Typed.custom(it)) }
        val t = types(p)
        val type = when {
            "fax" in t && "home" in t -> Typed.FAX_HOME
            "fax" in t -> Typed.FAX_WORK
            "cell" in t || "mobile" in t || "iphone" in t -> Typed.CELL
            "pager" in t -> Typed.PAGER
            "main" in t -> Typed.MAIN
            "work" in t -> Typed.WORK
            "home" in t -> Typed.HOME
            else -> Typed.OTHER
        }
        return Typed(v, type)
    }

    private fun email(card: ICalComponent, p: ICalProperty, groups: Map<String?, List<ICalProperty>>? = null): Typed? {
        val v = ICalText.unescape(p.value).trim().removePrefix("mailto:")
        if (v.isEmpty()) return null
        label(card, p, groups)?.let { return Typed(v, Typed.custom(it)) }
        val t = types(p)
        return Typed(v, when { "work" in t -> Typed.WORK; "home" in t -> Typed.HOME; else -> Typed.OTHER })
    }

    private fun address(card: ICalComponent, p: ICalProperty, groups: Map<String?, List<ICalProperty>>? = null): Address? {
        val s = structured(p.value).map { it.blankToNull() }
        val t = types(p)
        val type = label(card, p, groups)?.let(Typed::custom) ?: when { "work" in t -> Typed.WORK; "home" in t -> Typed.HOME; else -> Typed.OTHER }
        return Address(type, s.getOrNull(0), s.getOrNull(1), s.getOrNull(2), s.getOrNull(3), s.getOrNull(4), s.getOrNull(5), s.getOrNull(6))
            .takeIf { !it.isEmpty }
    }

    /** Types vCard d'un téléphone, et libellé libre éventuel (écrit en X-ABLABEL). */
    private fun phoneTypes(type: String): Pair<String?, String?> = when (type) {
        Typed.CELL -> "CELL" to null
        Typed.HOME -> "HOME,VOICE" to null
        Typed.WORK -> "WORK,VOICE" to null
        Typed.FAX_WORK -> "FAX,WORK" to null
        Typed.FAX_HOME -> "FAX,HOME" to null
        Typed.PAGER -> "PAGER" to null
        Typed.MAIN -> "MAIN" to null
        Typed.OTHER -> "VOICE" to null
        else -> null to type.removePrefix("custom:")
    }

    private fun simpleTypes(type: String, internet: Boolean): Pair<String?, String?> = when (type) {
        Typed.HOME -> (if (internet) "INTERNET,HOME" else "HOME") to null
        Typed.WORK -> (if (internet) "INTERNET,WORK" else "WORK") to null
        Typed.OTHER -> (if (internet) "INTERNET" else null) to null
        else -> (if (internet) "INTERNET" else null) to type.removePrefix("custom:")
    }

    /** `--0412`, `1985-04-12T00:00:00Z`, `19850412`… → `1985-04-12` ou `--04-12`. */
    internal fun birthday(raw: String): String? {
        val v = raw.trim().substringBefore('T')
        val m = Regex("""^(\d{4}|--)-?(\d{2})-?(\d{2})$""").find(v) ?: return null
        val (y, mo, d) = m.destructured
        return if (y == "--" || y == "1604") "--$mo-$d" else "$y-$mo-$d"
    }

    private fun photo(p: ICalProperty, v4: Boolean): ByteArray? = runCatching {
        val v = p.value.trim()
        when {
            v.startsWith("data:") -> Base64.getMimeDecoder().decode(v.substringAfter("base64,", ""))
            p.param("ENCODING")?.equals("b", true) == true || p.param("ENCODING")?.equals("BASE64", true) == true ->
                Base64.getMimeDecoder().decode(v)
            else -> null // lien http(s) : on ne le télécharge pas, la ligne reste dans la vCard
        }
    }.getOrNull()?.takeIf { it.isNotEmpty() }

    /** Découpe une valeur structurée (N, ADR, ORG) sur les `;` non échappés. */
    internal fun structured(value: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) { cur.append(ch).append(value[i + 1]); i += 2; continue }
            if (ch == ';') { out += ICalText.unescape(cur.toString()).trim(); cur.clear() } else cur.append(ch)
            i++
        }
        out += ICalText.unescape(cur.toString()).trim()
        return out
    }

    private fun String?.blankToNull() = this?.trim()?.takeIf { it.isNotEmpty() }
}
