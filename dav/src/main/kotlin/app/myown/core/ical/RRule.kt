package app.myown.core.ical

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields

/**
 * Règle de récurrence RFC 5545, fréquences DAILY → YEARLY (celles qu'on rencontre dans un agenda
 * ou une liste de tâches). Les parties inconnues (BYHOUR, BYWEEKNO…) sont gardées dans [extra]
 * pour être réécrites telles quelles.
 */
data class RRule(
    val freq: Freq,
    val interval: Int = 1,
    val count: Int? = null,
    val until: ICalDate? = null,
    val byDay: List<WeekdayNum> = emptyList(),
    val byMonthDay: List<Int> = emptyList(),
    val byMonth: List<Int> = emptyList(),
    val bySetPos: List<Int> = emptyList(),
    val wkst: DayOfWeek = DayOfWeek.MONDAY,
    val extra: Map<String, String> = emptyMap(),
) {
    enum class Freq { SECONDLY, MINUTELY, HOURLY, DAILY, WEEKLY, MONTHLY, YEARLY }

    data class WeekdayNum(val ordinal: Int, val day: DayOfWeek) {
        override fun toString() = (if (ordinal != 0) ordinal.toString() else "") + DAY_CODES.getValue(day)
    }

    fun format(): String = buildList {
        add("FREQ=${freq.name}")
        if (interval != 1) add("INTERVAL=$interval")
        count?.let { add("COUNT=$it") }
        until?.let { add("UNTIL=${it.format()}") }
        if (byDay.isNotEmpty()) add("BYDAY=" + byDay.joinToString(","))
        if (byMonthDay.isNotEmpty()) add("BYMONTHDAY=" + byMonthDay.joinToString(","))
        if (byMonth.isNotEmpty()) add("BYMONTH=" + byMonth.joinToString(","))
        if (bySetPos.isNotEmpty()) add("BYSETPOS=" + bySetPos.joinToString(","))
        if (wkst != DayOfWeek.MONDAY) add("WKST=" + DAY_CODES.getValue(wkst))
        extra.forEach { (k, v) -> add("$k=$v") }
    }.joinToString(";")

    /** Les fréquences infra-journalières ne sont pas développées (affichées comme une seule occurrence). */
    val supported get() = freq >= Freq.DAILY && extra.keys.none { it in UNSUPPORTED_EXPANSION }

    /**
     * Occurrences à partir de [start] (qui est elle-même la première), jusqu'à [until] / [count],
     * sans dépasser [rangeEnd] (exclu). Calcul en heure locale du fuseau de l'événement.
     */
    fun expand(start: LocalDateTime, rangeEnd: LocalDateTime, untilLocal: LocalDateTime? = null): Sequence<LocalDateTime> = sequence {
        if (!supported) { yield(start); return@sequence }
        var emitted = 0
        var period = 0L
        var guard = 0
        val startDate = start.toLocalDate()
        val time = start.toLocalTime()
        while (guard++ < 50_000) {
            val anchor: LocalDate = when (freq) {
                Freq.DAILY -> startDate.plusDays(period * interval)
                Freq.WEEKLY -> startDate.with(TemporalAdjusters.previousOrSame(wkst)).plusWeeks(period * interval)
                Freq.MONTHLY -> startDate.withDayOfMonth(1).plusMonths(period * interval)
                else -> startDate.withDayOfYear(1).plusYears(period * interval)
            }
            if (anchor.atStartOfDay() >= rangeEnd && anchor > startDate) return@sequence
            if (untilLocal != null && anchor.atStartOfDay() > untilLocal) return@sequence
            var dates = candidates(anchor, startDate).distinct().sorted()
            if (bySetPos.isNotEmpty() && dates.isNotEmpty()) {
                dates = bySetPos.mapNotNull { p ->
                    val i = if (p > 0) p - 1 else dates.size + p
                    dates.getOrNull(i)
                }.distinct().sorted()
            }
            for (d in dates) {
                val dt = d.atTime(time)
                if (dt < start) continue
                if (untilLocal != null && dt > untilLocal) return@sequence
                if (count != null && emitted >= count) return@sequence
                if (dt >= rangeEnd) return@sequence
                emitted++
                yield(dt)
            }
            period++
        }
    }

    private fun candidates(anchor: LocalDate, start: LocalDate): List<LocalDate> = when (freq) {
        Freq.DAILY -> listOf(anchor).filter { d ->
            (byMonth.isEmpty() || d.monthValue in byMonth) &&
                (byMonthDay.isEmpty() || matchesMonthDay(d)) &&
                (byDay.isEmpty() || byDay.any { it.day == d.dayOfWeek })
        }
        Freq.WEEKLY -> {
            val days = if (byDay.isEmpty()) listOf(start.dayOfWeek) else byDay.map { it.day }
            days.map { anchor.with(TemporalAdjusters.nextOrSame(it)) }
                .filter { byMonth.isEmpty() || it.monthValue in byMonth }
        }
        Freq.MONTHLY -> if (byMonth.isNotEmpty() && anchor.monthValue !in byMonth) emptyList()
        else inMonth(YearMonth.from(anchor), start)
        else -> {
            val months = if (byMonth.isNotEmpty()) byMonth else if (byMonthDay.isNotEmpty() || (byDay.isNotEmpty() && byDay.all { it.ordinal == 0 })) (1..12).toList() else emptyList()
            if (months.isNotEmpty()) months.flatMap { inMonth(YearMonth.of(anchor.year, it), start) }
            else if (byDay.isNotEmpty()) inPeriod(anchor, anchor.with(TemporalAdjusters.lastDayOfYear()))
            else listOfNotNull(runCatching { LocalDate.of(anchor.year, start.monthValue, start.dayOfMonth) }.getOrNull())
        }
    }

    private fun inMonth(ym: YearMonth, start: LocalDate): List<LocalDate> {
        val first = ym.atDay(1)
        val last = ym.atEndOfMonth()
        return when {
            byMonthDay.isNotEmpty() -> byMonthDay.mapNotNull { md ->
                val day = if (md > 0) md else ym.lengthOfMonth() + md + 1
                if (day in 1..ym.lengthOfMonth()) ym.atDay(day) else null
            }.filter { d -> byDay.isEmpty() || byDay.any { it.day == d.dayOfWeek } }
            byDay.isNotEmpty() -> inPeriod(first, last)
            else -> if (start.dayOfMonth <= ym.lengthOfMonth()) listOf(ym.atDay(start.dayOfMonth)) else emptyList()
        }
    }

    /** Développe BYDAY (avec ordinaux éventuels : 2MO, -1FR) entre [from] et [to] inclus. */
    private fun inPeriod(from: LocalDate, to: LocalDate): List<LocalDate> = byDay.flatMap { wd ->
        val all = generateSequence(from.with(TemporalAdjusters.nextOrSame(wd.day))) { it.plusWeeks(1) }
            .takeWhile { it <= to }.toList()
        when {
            wd.ordinal == 0 -> all
            wd.ordinal > 0 -> listOfNotNull(all.getOrNull(wd.ordinal - 1))
            else -> listOfNotNull(all.getOrNull(all.size + wd.ordinal))
        }
    }

    private fun matchesMonthDay(d: LocalDate) = byMonthDay.any { md ->
        if (md > 0) d.dayOfMonth == md else d.dayOfMonth == d.lengthOfMonth() + md + 1
    }

    companion object {
        val DAY_CODES = mapOf(
            DayOfWeek.MONDAY to "MO", DayOfWeek.TUESDAY to "TU", DayOfWeek.WEDNESDAY to "WE",
            DayOfWeek.THURSDAY to "TH", DayOfWeek.FRIDAY to "FR", DayOfWeek.SATURDAY to "SA", DayOfWeek.SUNDAY to "SU",
        )
        private val CODE_DAYS = DAY_CODES.entries.associate { it.value to it.key }
        private val UNSUPPORTED_EXPANSION = setOf("BYHOUR", "BYMINUTE", "BYSECOND", "BYWEEKNO", "BYYEARDAY")

        fun parse(s: String): RRule? = runCatching {
            val parts = s.removePrefix("RRULE:").split(';').filter { it.contains('=') }
                .associate { it.substringBefore('=').uppercase() to it.substringAfter('=') }
            val extra = parts.filterKeys { it !in KNOWN }
            RRule(
                freq = Freq.valueOf(parts.getValue("FREQ").uppercase()),
                interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1,
                count = parts["COUNT"]?.toIntOrNull(),
                until = parts["UNTIL"]?.let { ICalDate.parse(it) },
                byDay = parts["BYDAY"]?.split(',')?.mapNotNull(::parseWeekday) ?: emptyList(),
                byMonthDay = parts["BYMONTHDAY"].ints(),
                byMonth = parts["BYMONTH"].ints(),
                bySetPos = parts["BYSETPOS"].ints(),
                wkst = parts["WKST"]?.let { CODE_DAYS[it.uppercase()] } ?: DayOfWeek.MONDAY,
                extra = extra,
            )
        }.getOrNull()

        private val KNOWN = setOf("FREQ", "INTERVAL", "COUNT", "UNTIL", "BYDAY", "BYMONTHDAY", "BYMONTH", "BYSETPOS", "WKST")

        private fun String?.ints() = this?.split(',')?.mapNotNull { it.trim().toIntOrNull() } ?: emptyList()

        private fun parseWeekday(s: String): WeekdayNum? {
            val t = s.trim().uppercase()
            val day = CODE_DAYS[t.takeLast(2)] ?: return null
            return WeekdayNum(t.dropLast(2).toIntOrNull() ?: 0, day)
        }

        @Suppress("unused")
        internal val weekFields: WeekFields = WeekFields.ISO
    }
}

/**
 * Ensemble de récurrence d'un composant (DTSTART + RRULE + RDATE − EXDATE).
 * Toutes les comparaisons se font en heure locale du fuseau de DTSTART.
 */
class Recurrence(val start: ICalDate, val rule: RRule?, val rdates: List<ICalDate> = emptyList(), val exdates: List<ICalDate> = emptyList()) {

    private val zone = (start as? ICalDate.Zoned)?.dateTime?.zone ?: java.time.ZoneId.systemDefault()

    private fun local(d: ICalDate): LocalDateTime = when (d) {
        is ICalDate.Day -> d.date.atStartOfDay()
        is ICalDate.Floating -> d.dateTime
        is ICalDate.Zoned -> d.dateTime.withZoneSameInstant(zone).toLocalDateTime()
    }

    private val excluded: Set<Any> by lazy {
        exdates.map { if (start.isAllDay) local(it).toLocalDate() else local(it) }.toSet()
    }

    private fun untilLocal(): LocalDateTime? = rule?.until?.let {
        if (it is ICalDate.Day) it.date.atTime(23, 59, 59) else local(it)
    }

    /** Occurrences (début de chacune) entre [from] inclus et [to] exclu, en heure locale de l'événement. */
    fun between(from: LocalDateTime, to: LocalDateTime, max: Int = 2000): List<ICalDate> {
        val s = local(start)
        val seq = rule?.expand(s, to, untilLocal()) ?: sequenceOf(s)
        val all = (seq + rdates.map(::local)).filter { it < to }
        return all
            .filter { !isExcluded(it) }
            .filter { it >= from }
            .distinct()
            .sorted()
            .take(max)
            .map { start.withLocal(it) }
            .toList()
    }

    /** Toutes les occurrences qui *chevauchent* [from, to) pour une durée donnée. */
    fun overlapping(from: LocalDateTime, to: LocalDateTime, duration: java.time.Duration, max: Int = 2000): List<ICalDate> =
        between(from.minus(duration).minusSeconds(1), to, max).filter { local(it).plus(duration) > from || local(it) >= from }

    /** Première occurrence strictement après [after] (heure locale), ou null s'il n'y en a plus. */
    fun nextAfter(after: LocalDateTime): ICalDate? {
        val s = local(start)
        val seq = rule?.expand(s, after.plusYears(50), untilLocal()) ?: sequenceOf(s)
        return seq.firstOrNull { it > after && !isExcluded(it) }?.let { start.withLocal(it) }
    }

    private fun isExcluded(dt: LocalDateTime) = if (start.isAllDay) dt.toLocalDate() in excluded else dt in excluded

    companion object {
        fun of(comp: ICalComponent, startProp: String = "DTSTART"): Recurrence? {
            val start = comp.prop(startProp)?.let(ICalDate::parse) ?: return null
            val rule = comp.value("RRULE")?.let(RRule::parse)
            fun dates(name: String) = comp.props(name).flatMap { p ->
                p.value.split(',').mapNotNull { ICalDate.parse(it, p.param("TZID"), p.param("VALUE")) }
            }
            return Recurrence(start, rule, dates("RDATE"), dates("EXDATE"))
        }
    }
}
