package app.myown.core.text

import app.myown.core.ical.RRule
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Saisie rapide, en français ou en anglais : « Appeler Paul demain 14h », « Rapport avant vendredi
 * !! #boulot », « Sortir les poubelles chaque lundi » ; « Call Paul tomorrow 2pm », « Report by
 * friday !! #work », « Take out the bins every monday ». On reconnaît les morceaux usuels et on
 * laisse le reste dans le titre. Pas d'IA, juste des règles prévisibles.
 */
object QuickAdd {

    enum class Kind { DATE, DEADLINE }

    data class Result(
        val title: String,
        val date: LocalDate? = null,
        val time: LocalTime? = null,
        val kind: Kind = Kind.DATE,
        val priority: Int = 0,
        val tags: List<String> = emptyList(),
        val rrule: RRule? = null,
    )

    /** Langue de la saisie : ses mots et ses règles. */
    enum class Lang { FR, EN;
        companion object {
            /** Français si la langue de l'interface l'est, anglais sinon (comme les textes de l'appli). */
            fun of(locale: Locale = Locale.getDefault()) = if (locale.language == "fr") FR else EN
        }
    }

    private val WORKDAYS = DayOfWeek.entries.filter { it <= DayOfWeek.FRIDAY }

    private class Vocab(
        val weekdays: Map<String, DayOfWeek>,
        val months: List<List<String>>,
        val deadline: Regex,
        val recurrence: Regex,
        val workdays: Regex,
        val time: Regex,
        val relative: Regex,
        val relativeDays: Map<String, Long>,
        val evening: String?,
        val weekday: Regex,
        val inN: Regex,
        val datePrefix: String,
        val dayOnly: Regex,
    )

    private val FR = run {
        val days = mapOf(
            "lundi" to DayOfWeek.MONDAY, "mardi" to DayOfWeek.TUESDAY, "mercredi" to DayOfWeek.WEDNESDAY,
            "jeudi" to DayOfWeek.THURSDAY, "vendredi" to DayOfWeek.FRIDAY, "samedi" to DayOfWeek.SATURDAY, "dimanche" to DayOfWeek.SUNDAY,
        )
        Vocab(
            weekdays = days,
            months = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre").map { listOf(it) },
            deadline = Regex("""(^|\s)(avant|d'ici|pour|au plus tard)(\s+le)?\s*$""", RegexOption.IGNORE_CASE),
            workdays = Regex("""\s(chaque\s+jour|tous\s+les\s+jours)\s+(ouvrés?|ouvres?|de\s+(la\s+)?semaine)(?=\s)""", RegexOption.IGNORE_CASE),
            recurrence = Regex("""\s(chaque|tous les|toutes les)\s+(\d+\s+)?(jours?|semaines?|mois|ans?|années?|lundis?|mardis?|mercredis?|jeudis?|vendredis?|samedis?|dimanches?)(?=\s)""", RegexOption.IGNORE_CASE),
            time = Regex("""\s(à\s+)?([01]?\d|2[0-3])(h|:)([0-5]\d)?(?=\s)""", RegexOption.IGNORE_CASE),
            relative = Regex("""\s(aujourd'hui|ce soir|demain|après-demain|apres-demain)(?=\s)""", RegexOption.IGNORE_CASE),
            relativeDays = mapOf("aujourd'hui" to 0L, "ce soir" to 0L, "demain" to 1L, "après-demain" to 2L, "apres-demain" to 2L),
            evening = "ce soir",
            weekday = Regex("""\s(lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)(\s+prochain)?(?=\s)""", RegexOption.IGNORE_CASE),
            inN = Regex("""\sdans\s+(\d+)\s+(jours?|semaines?|mois)(?=\s)""", RegexOption.IGNORE_CASE),
            datePrefix = """(le\s+)?""",
            dayOnly = Regex("""\sle\s+(\d{1,2})(er)?(?=\s)""", RegexOption.IGNORE_CASE),
        )
    }

    private val EN = run {
        val days = mapOf(
            "monday" to DayOfWeek.MONDAY, "tuesday" to DayOfWeek.TUESDAY, "wednesday" to DayOfWeek.WEDNESDAY,
            "thursday" to DayOfWeek.THURSDAY, "friday" to DayOfWeek.FRIDAY, "saturday" to DayOfWeek.SATURDAY, "sunday" to DayOfWeek.SUNDAY,
        )
        Vocab(
            weekdays = days,
            months = listOf("january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december")
                .map { if (it == "may") listOf(it) else listOf(it, it.take(3)) },
            deadline = Regex("""(^|\s)(before|by|due|due by|until)(\s+the)?\s*$""", RegexOption.IGNORE_CASE),
            workdays = Regex("""\s(every|each)\s+(weekdays?|workdays?|(working|business)\s+days?)(?=\s)""", RegexOption.IGNORE_CASE),
            recurrence = Regex("""\s(every|each)\s+(\d+\s+)?(days?|weeks?|months?|years?|mondays?|tuesdays?|wednesdays?|thursdays?|fridays?|saturdays?|sundays?)(?=\s)""", RegexOption.IGNORE_CASE),
            time = Regex("""\s(at\s+)?(?:(1[0-2]|0?[1-9])(?::([0-5]\d))?\s*(am|pm)|([01]?\d|2[0-3]):([0-5]\d))(?=\s)""", RegexOption.IGNORE_CASE),
            relative = Regex("""\s(today|tonight|tomorrow|day after tomorrow)(?=\s)""", RegexOption.IGNORE_CASE),
            relativeDays = mapOf("today" to 0L, "tonight" to 0L, "tomorrow" to 1L, "day after tomorrow" to 2L),
            evening = "tonight",
            weekday = Regex("""\s(?:on\s+|next\s+)?(monday|tuesday|wednesday|thursday|friday|saturday|sunday)(?=\s)""", RegexOption.IGNORE_CASE),
            inN = Regex("""\sin\s+(\d+)\s+(days?|weeks?|months?)(?=\s)""", RegexOption.IGNORE_CASE),
            datePrefix = """(on\s+)?""",
            dayOnly = Regex("""\s(?:on\s+)?the\s+(\d{1,2})(st|nd|rd|th)?(?=\s)""", RegexOption.IGNORE_CASE),
        )
    }

    /**
     * [monthFirst] : en anglais, « 12/5 » se lit mois/jour (usage américain) quand c'est vrai,
     * jour/mois sinon ; une date impossible dans un sens est lue dans l'autre.
     */
    fun parse(
        input: String,
        today: LocalDate = LocalDate.now(),
        lang: Lang = Lang.FR,
        monthFirst: Boolean = lang == Lang.EN && Locale.getDefault().country == "US",
    ): Result {
        val v = if (lang == Lang.EN) EN else FR
        var text = " " + input.trim() + " "
        var date: LocalDate? = null
        var time: LocalTime? = null
        var kind = Kind.DATE
        var rrule: RRule? = null
        val tags = mutableListOf<String>()

        fun cut(r: MatchResult) {
            val before = text.substring(0, r.range.first)
            val dl = v.deadline.find(before)
            if (dl != null) { kind = Kind.DEADLINE; text = before.substring(0, dl.range.first) + " " + text.substring(r.range.last + 1) }
            else text = before + " " + text.substring(r.range.last + 1)
        }

        // #tags
        Regex("""\s#([\p{L}\p{N}_-]+)""").findAll(text).toList().forEach { tags += it.groupValues[1] }
        text = text.replace(Regex("""\s#([\p{L}\p{N}_-]+)"""), " ")

        // Priorité : ! basse, !! moyenne, !!! haute (valeurs iCalendar 9 / 5 / 1).
        var priority = 0
        Regex("""\s(!{1,3})(?=\s)""").find(text)?.let {
            priority = when (it.groupValues[1].length) { 1 -> 9; 2 -> 5; else -> 1 }
            text = text.removeRange(it.range)
        }

        // « tous les jours ouvrés », « every weekday » : du lundi au vendredi.
        v.workdays.find(text)?.let { m ->
            rrule = RRule(RRule.Freq.WEEKLY, byDay = WORKDAYS.map { RRule.WeekdayNum(0, it) })
            date = generateSequence(today) { it.plusDays(1) }.first { it.dayOfWeek in WORKDAYS }
            text = text.removeRange(m.range)
        }

        // Récurrence : « chaque lundi », « tous les 2 jours » ; « every monday », « every 2 weeks ».
        if (rrule == null) v.recurrence.find(text)?.let { m ->
            val n = m.groupValues[2].trim().toIntOrNull() ?: 1
            val w = m.groupValues[3].lowercase()
            val day = v.weekdays.entries.firstOrNull { w.startsWith(it.key) }?.value
            rrule = when {
                day != null -> {
                    if (date == null) date = today.with(TemporalAdjusters.nextOrSame(day))
                    RRule(RRule.Freq.WEEKLY, n, byDay = listOf(RRule.WeekdayNum(0, day)))
                }
                w.startsWith("jour") || w.startsWith("day") -> RRule(RRule.Freq.DAILY, n)
                w.startsWith("semaine") || w.startsWith("week") -> RRule(RRule.Freq.WEEKLY, n)
                w == "mois" || w.startsWith("month") -> RRule(RRule.Freq.MONTHLY, n)
                else -> RRule(RRule.Freq.YEARLY, n)
            }
            text = text.removeRange(m.range)
            if (date == null) date = today
        }

        // Heure : 14h, 14h30, 14:30, à 9h ; 2pm, 2:30 pm, 14:30, at 9am.
        v.time.find(text)?.let { m ->
            time = if (lang == Lang.FR) LocalTime.of(m.groupValues[2].toInt(), m.groupValues[4].ifEmpty { "0" }.toInt())
            else if (m.groupValues[5].isNotEmpty()) LocalTime.of(m.groupValues[5].toInt(), m.groupValues[6].toInt())
            else {
                val h = m.groupValues[2].toInt() % 12 + if (m.groupValues[4].equals("pm", true)) 12 else 0
                LocalTime.of(h, m.groupValues[3].ifEmpty { "0" }.toInt())
            }
            text = text.removeRange(m.range)
        }

        // Dates relatives.
        val rel = v.relative.find(text)
        if (rel != null) {
            val word = rel.groupValues[1].lowercase()
            date = today.plusDays(v.relativeDays.getValue(word))
            if (word == v.evening && time == null) time = LocalTime.of(19, 0)
            cut(rel)
        }
        // Jour de la semaine : « lundi », « vendredi prochain » ; « monday », « next friday ».
        v.weekday.find(text)?.let { m ->
            date = today.with(TemporalAdjusters.next(v.weekdays.getValue(m.groupValues[1].lowercase())))
            cut(m)
        }
        // « dans 3 jours », « in 2 weeks ».
        v.inN.find(text)?.let { m ->
            val n = m.groupValues[1].toLong()
            val unit = m.groupValues[2].lowercase()
            date = when {
                unit.startsWith("jour") || unit.startsWith("day") -> today.plusDays(n)
                unit.startsWith("semaine") || unit.startsWith("week") -> today.plusWeeks(n)
                else -> today.plusMonths(n)
            }
            cut(m)
        }
        // Dates explicites : 24/12, 24/12/2026, « le 24 », « 24 décembre » ; « December 24 », « 24 Dec », « on the 24th ».
        Regex("""\s${v.datePrefix}(\d{1,2})/(\d{1,2})(/(\d{2,4}))?(?=\s)""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val a = m.groupValues[2].toInt(); val b = m.groupValues[3].toInt()
            val y = m.groupValues[5].takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 100) 2000 + it else it }
            fun at(day: Int, month: Int) = runCatching { LocalDate.of(y ?: today.year, month, day) }.getOrNull()
            (if (monthFirst) at(b, a) ?: at(a, b) else at(a, b) ?: at(b, a))?.let { d ->
                date = if (y == null && d.isBefore(today)) d.plusYears(1) else d
                cut(m)
            }
        }
        val monthNames = v.months.flatten().joinToString("|")
        fun monthOf(name: String) = v.months.indexOfFirst { name.lowercase() in it } + 1
        fun upcoming(month: Int, day: Int) = runCatching { LocalDate.of(today.year, month, day) }.getOrNull()?.let { if (it.isBefore(today)) it.plusYears(1) else it }
        Regex("""\s${v.datePrefix}(\d{1,2})(er|st|nd|rd|th)?\s+($monthNames)\.?(?=\s)""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            upcoming(monthOf(m.groupValues[4]), m.groupValues[2].toInt())?.let { date = it; cut(m) }
        }
        if (lang == Lang.EN) Regex("""\s(on\s+)?($monthNames)\.?\s+(\d{1,2})(st|nd|rd|th)?(?=\s)""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            upcoming(monthOf(m.groupValues[2]), m.groupValues[3].toInt())?.let { date = it; cut(m) }
        }
        v.dayOnly.find(text)?.let { m ->
            val day = m.groupValues[1].toInt()
            var d = runCatching { today.withDayOfMonth(day) }.getOrNull()
            if (d != null && d.isBefore(today)) d = runCatching { today.plusMonths(1).withDayOfMonth(day) }.getOrNull()
            if (d != null) { date = d; cut(m) }
        }

        if (time != null && date == null) date = today

        val title = text.replace(Regex("\\s+"), " ").trim().replaceFirstChar { it.uppercase() }
        return Result(title.ifEmpty { input.trim() }, date, time, kind, priority, tags, rrule)
    }
}
