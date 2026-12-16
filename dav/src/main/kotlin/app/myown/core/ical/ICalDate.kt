package app.myown.core.ical

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Valeur DATE / DATE-TIME d'iCalendar, sous ses trois formes :
 * jour entier (`VALUE=DATE`), heure « flottante » (sans fuseau) et heure rattachée à un fuseau
 * (TZID ou UTC). On garde la forme d'origine pour réécrire comme on a lu.
 */
sealed class ICalDate : Comparable<ICalDate> {
    data class Day(val date: LocalDate) : ICalDate()
    data class Floating(val dateTime: LocalDateTime) : ICalDate()
    data class Zoned(val dateTime: ZonedDateTime, val utc: Boolean) : ICalDate()

    val isAllDay get() = this is Day

    fun localDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate = when (this) {
        is Day -> date
        is Floating -> dateTime.toLocalDate()
        is Zoned -> dateTime.withZoneSameInstant(zone).toLocalDate()
    }

    fun localDateTime(zone: ZoneId = ZoneId.systemDefault()): LocalDateTime = when (this) {
        is Day -> date.atStartOfDay()
        is Floating -> dateTime
        is Zoned -> dateTime.withZoneSameInstant(zone).toLocalDateTime()
    }

    fun toInstant(zone: ZoneId = ZoneId.systemDefault()): Instant = when (this) {
        is Day -> date.atStartOfDay(zone).toInstant()
        is Floating -> dateTime.atZone(zone).toInstant()
        is Zoned -> dateTime.toInstant()
    }

    fun epochMillis(zone: ZoneId = ZoneId.systemDefault()) = toInstant(zone).toEpochMilli()

    /** Même forme (jour / flottant / fuseau) mais autre instant local. */
    fun withLocal(ldt: LocalDateTime): ICalDate = when (this) {
        is Day -> Day(ldt.toLocalDate())
        is Floating -> Floating(ldt)
        is Zoned -> Zoned(ldt.atZone(dateTime.zone), utc)
    }

    override fun compareTo(other: ICalDate) = toInstant().compareTo(other.toInstant())

    /** Écrit la propriété [name] dans [comp], avec les bons paramètres VALUE/TZID. */
    fun writeTo(comp: ICalComponent, name: String) {
        when (this) {
            is Day -> comp.set(name, DAY.format(date), listOf("VALUE" to "DATE"))
            is Floating -> comp.set(name, LOCAL.format(dateTime))
            is Zoned -> if (utc || dateTime.zone == ZoneOffset.UTC) {
                comp.set(name, LOCAL.format(dateTime.withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()) + "Z")
            } else {
                comp.set(name, LOCAL.format(dateTime.toLocalDateTime()), listOf("TZID" to dateTime.zone.id))
            }
        }
    }

    fun format(): String = when (this) {
        is Day -> DAY.format(date)
        is Floating -> LOCAL.format(dateTime)
        is Zoned -> if (utc) LOCAL.format(dateTime.withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime()) + "Z"
        else LOCAL.format(dateTime.toLocalDateTime())
    }

    companion object {
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")
        val LOCAL: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

        fun now(): ICalDate = Zoned(ZonedDateTime.now(ZoneOffset.UTC).withNano(0), true)

        fun of(instant: Instant): ICalDate = Zoned(instant.atZone(ZoneOffset.UTC).withNano(0), true)

        fun zoned(ldt: LocalDateTime, zone: ZoneId = ZoneId.systemDefault()) = Zoned(ldt.atZone(zone), false)

        fun parse(prop: ICalProperty): ICalDate? = parse(prop.value, prop.param("TZID"), prop.param("VALUE"))

        fun parse(value: String, tzid: String? = null, valueType: String? = null): ICalDate? = runCatching {
            val v = value.trim()
            if (valueType.equals("DATE", true) || (v.length == 8 && v.all(Char::isDigit))) {
                return Day(LocalDate.parse(v.take(8), DAY))
            }
            val utc = v.endsWith("Z")
            val ldt = LocalDateTime.parse(v.removeSuffix("Z").take(15), LOCAL)
            when {
                utc -> Zoned(ldt.atZone(ZoneOffset.UTC), true)
                tzid != null -> Zoned(ldt.atZone(zoneOf(tzid)), false)
                else -> Floating(ldt)
            }
        }.getOrNull()

        /** TZID → ZoneId. Nextcloud écrit des noms IANA ; on tolère les guillemets et préfixes. */
        fun zoneOf(tzid: String): ZoneId {
            val clean = tzid.trim('"').substringAfterLast("/zoneinfo/")
            return runCatching { ZoneId.of(clean) }.getOrElse {
                WINDOWS_ZONES[clean]?.let { ZoneId.of(it) } ?: ZoneId.systemDefault()
            }
        }

        private val WINDOWS_ZONES = mapOf(
            "Romance Standard Time" to "Europe/Paris",
            "W. Europe Standard Time" to "Europe/Berlin",
            "GMT Standard Time" to "Europe/London",
            "UTC" to "UTC",
        )
    }
}

/** DURATION iCalendar (`P1D`, `PT15M`, `-PT10M`) → java.time.Duration. */
object ICalDuration {
    fun parse(s: String): java.time.Duration? = runCatching {
        var v = s.trim()
        val neg = v.startsWith("-")
        v = v.removePrefix("-").removePrefix("+")
        // java.time ne gère pas les semaines mêlées : on convertit nW en jours.
        val w = Regex("^P(\\d+)W$").find(v)
        val d = if (w != null) java.time.Duration.ofDays(w.groupValues[1].toLong() * 7) else java.time.Duration.parse(v)
        if (neg) d.negated() else d
    }.getOrNull()

    fun format(d: java.time.Duration): String {
        if (d.isZero) return "PT0S"
        val neg = d.isNegative
        val a = d.abs()
        val days = a.toDays()
        val rest = a.minusDays(days)
        val sb = StringBuilder(if (neg) "-P" else "P")
        if (days > 0) sb.append(days).append('D')
        if (!rest.isZero) {
            sb.append('T')
            val h = rest.toHours(); val m = rest.toMinutesPart(); val sec = rest.toSecondsPart()
            if (h > 0) sb.append(h).append('H')
            if (m > 0) sb.append(m).append('M')
            if (sec > 0) sb.append(sec).append('S')
        }
        return sb.toString()
    }
}
