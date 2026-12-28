package app.myown.core.ical

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

/**
 * Fuseau d'une date tel que l'objet l'écrit : son nom ([tzid]) et, si ce nom n'est pas connu, sa
 * définition VTIMEZONE. Gardé avec la date pour réécrire le même TZID.
 */
class SourceZone(val tzid: String, val definition: VTimeZone? = null) {
    /** Fuseau à appliquer à l'heure locale [ldt]. */
    fun zoneAt(ldt: LocalDateTime): ZoneId =
        ICalDate.knownZone(tzid) ?: definition?.zoneAt(ldt) ?: ZoneId.systemDefault()

    override fun equals(other: Any?) = other is SourceZone && other.tzid == tzid
    override fun hashCode() = tzid.hashCode()
    override fun toString() = tzid
}

/**
 * Définition VTIMEZONE (RFC 5545 §3.6.5). On cherche d'abord un fuseau connu qui a les mêmes
 * décalages, pour que les séries suivent les changements d'heure ; à défaut, on calcule le
 * décalage de chaque date.
 */
class VTimeZone(comp: ICalComponent) {

    /** Période (heure d'été ou d'hiver) : début en heure locale d'avant le changement. */
    private class Observance(val start: LocalDateTime, val from: ZoneOffset, val to: ZoneOffset, val rule: RRule?, val rdates: List<LocalDateTime>) {
        private val untilLocal = rule?.until?.let { u ->
            when (u) {
                is ICalDate.Day -> u.date.atTime(23, 59, 59)
                is ICalDate.Floating -> u.dateTime
                is ICalDate.Zoned -> u.dateTime.withZoneSameInstant(from).toLocalDateTime()
            }
        }

        fun onsets(end: LocalDateTime): Sequence<LocalDateTime> =
            (rule?.expand(start, end, untilLocal) ?: sequenceOf(start)) + rdates.asSequence()
    }

    private class Change(val at: LocalDateTime, val from: ZoneOffset, val to: ZoneOffset)

    private val observances = comp.components.filter { it.name == "STANDARD" || it.name == "DAYLIGHT" }.mapNotNull { o ->
        val start = (o.dtStart ?: return@mapNotNull null).localDateTime(ZoneOffset.UTC)
        val to = offset(o.value("TZOFFSETTO")) ?: return@mapNotNull null
        val from = offset(o.value("TZOFFSETFROM")) ?: to
        val rdates = o.props("RDATE").flatMap { p -> p.value.split(',').mapNotNull { ICalDate.parse(it)?.localDateTime(from) } }
        Observance(start, from, to, o.rrule, rdates)
    }

    val isValid get() = observances.isNotEmpty()

    /** Changements d'heure jusqu'à la fin de [year], du plus ancien au plus récent. */
    private fun changes(year: Int): List<Change> {
        val end = LocalDate.of(year + 1, 1, 1).atStartOfDay()
        return observances.flatMap { o -> o.onsets(end).filter { it < end }.map { Change(it, o.from, o.to) } }.sortedBy { it.at }
    }

    private val cache = HashMap<Int, List<Change>>()
    private fun changesOf(year: Int) = synchronized(cache) { cache.getOrPut(year) { changes(year) } }

    fun offsetAt(ldt: LocalDateTime): ZoneOffset = offsetIn(changesOf(ldt.year), ldt)

    private fun offsetIn(changes: List<Change>, ldt: LocalDateTime): ZoneOffset =
        changes.lastOrNull { it.at <= ldt }?.to ?: changes.firstOrNull()?.from ?: observances.first().to

    /** Fuseau connu aux mêmes décalages que cette définition, comparés jour par jour sur trois ans. */
    private val equivalent: ZoneId? by lazy {
        val year = LocalDate.now().year
        val changes = changes(year + 1)
        val days = generateSequence(LocalDate.of(year - 1, 1, 1).atTime(12, 0)) { it.plusDays(1) }.takeWhile { it.year <= year + 1 }
            .map { it to offsetIn(changes, it) }.toList()
        val location = comp.value("X-LIC-LOCATION")?.let(ICalDate::knownZone)
        val candidates = sequenceOf(location, ZoneId.systemDefault()).filterNotNull() +
            WINDOWS_ZONES.values.asSequence().distinct().mapNotNull { runCatching { ZoneId.of(it) }.getOrNull() } +
            TimeZone.getAvailableIDs().asSequence().filter { '/' in it }.mapNotNull { runCatching { ZoneId.of(it) }.getOrNull() }
        candidates.firstOrNull { z -> days.all { (at, offset) -> z.rules.getOffset(at) == offset } }
    }

    fun zoneAt(ldt: LocalDateTime): ZoneId = equivalent ?: offsetAt(ldt)

    private companion object {
        /** `+0100`, `-0330`, `+013015`. */
        fun offset(s: String?): ZoneOffset? = s?.trim()?.let { v ->
            Regex("""([+-])(\d{2})(\d{2})(\d{2})?""").matchEntire(v)?.let { m ->
                val sign = if (m.groupValues[1] == "-") -1 else 1
                fun part(i: Int) = sign * (m.groupValues[i].toIntOrNull() ?: 0)
                runCatching { ZoneOffset.ofHoursMinutesSeconds(part(2), part(3), part(4)) }.getOrNull()
            }
        }
    }
}
