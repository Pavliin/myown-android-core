package app.myown.core.text

import app.myown.core.ical.RRule
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * Saisie rapide en français : « Appeler Paul demain 14h », « Rapport avant vendredi !! #boulot »,
 * « Sortir les poubelles chaque lundi ». On reconnaît les morceaux usuels et on laisse le reste
 * dans le titre. Pas d'IA, juste des règles prévisibles.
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

    private val WEEKDAYS = mapOf(
        "lundi" to DayOfWeek.MONDAY, "mardi" to DayOfWeek.TUESDAY, "mercredi" to DayOfWeek.WEDNESDAY,
        "jeudi" to DayOfWeek.THURSDAY, "vendredi" to DayOfWeek.FRIDAY, "samedi" to DayOfWeek.SATURDAY, "dimanche" to DayOfWeek.SUNDAY,
    )
    private val MONTHS = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")

    private val DEADLINE_WORDS = Regex("""(^|\s)(avant|d'ici|pour|au plus tard)(\s+le)?\s*$""", RegexOption.IGNORE_CASE)

    fun parse(input: String, today: LocalDate = LocalDate.now()): Result {
        var text = " " + input.trim() + " "
        var date: LocalDate? = null
        var time: LocalTime? = null
        var kind = Kind.DATE
        var rrule: RRule? = null
        val tags = mutableListOf<String>()

        fun cut(r: MatchResult) {
            val before = text.substring(0, r.range.first)
            val dl = DEADLINE_WORDS.find(before)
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

        // Récurrence : « chaque jour/semaine/mois/année », « tous les jours », « chaque lundi », « tous les 2 jours ».
        Regex("""\s(chaque|tous les|toutes les)\s+(\d+\s+)?(jours?|semaines?|mois|ans?|années?|lundis?|mardis?|mercredis?|jeudis?|vendredis?|samedis?|dimanches?)(?=\s)""", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val n = m.groupValues[2].trim().toIntOrNull() ?: 1
                val w = m.groupValues[3].lowercase().removeSuffix("s")
                rrule = when {
                    w.startsWith("jour") -> RRule(RRule.Freq.DAILY, n)
                    w.startsWith("semaine") -> RRule(RRule.Freq.WEEKLY, n)
                    w == "moi" || w == "mois" -> RRule(RRule.Freq.MONTHLY, n)
                    w.startsWith("an") || w.startsWith("année") -> RRule(RRule.Freq.YEARLY, n)
                    else -> WEEKDAYS[w]?.let { d ->
                        if (date == null) date = today.with(TemporalAdjusters.nextOrSame(d))
                        RRule(RRule.Freq.WEEKLY, n, byDay = listOf(RRule.WeekdayNum(0, d)))
                    }
                }
                text = text.removeRange(m.range)
                if (date == null) date = today
            }

        // Heure : 14h, 14h30, 14:30, à 9h.
        Regex("""\s(à\s+)?([01]?\d|2[0-3])(h|:)([0-5]\d)?(?=\s)""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            time = LocalTime.of(m.groupValues[2].toInt(), m.groupValues[4].ifEmpty { "0" }.toInt())
            text = text.removeRange(m.range)
        }

        // Dates relatives.
        val rel = Regex("""\s(aujourd'hui|ce soir|demain|après-demain|apres-demain)(?=\s)""", RegexOption.IGNORE_CASE).find(text)
        if (rel != null) {
            date = when (rel.groupValues[1].lowercase()) {
                "aujourd'hui", "ce soir" -> today
                "demain" -> today.plusDays(1)
                else -> today.plusDays(2)
            }
            if (rel.groupValues[1].equals("ce soir", true) && time == null) time = LocalTime.of(19, 0)
            cut(rel)
        }
        // Jour de la semaine : « lundi », « vendredi prochain ».
        Regex("""\s(lundi|mardi|mercredi|jeudi|vendredi|samedi|dimanche)(\s+prochain)?(?=\s)""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val d = WEEKDAYS.getValue(m.groupValues[1].lowercase())
            date = today.with(TemporalAdjusters.next(d))
            cut(m)
        }
        // « dans 3 jours », « dans 2 semaines ».
        Regex("""\sdans\s+(\d+)\s+(jours?|semaines?|mois)(?=\s)""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val n = m.groupValues[1].toLong()
            date = when {
                m.groupValues[2].startsWith("jour") -> today.plusDays(n)
                m.groupValues[2].startsWith("semaine") -> today.plusWeeks(n)
                else -> today.plusMonths(n)
            }
            cut(m)
        }
        // Dates explicites : 24/12, 24/12/2026, « le 24 », « 24 décembre ».
        Regex("""\s(le\s+)?(\d{1,2})/(\d{1,2})(/(\d{2,4}))?(?=\s)""").find(text)?.let { m ->
            val y = m.groupValues[5].takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 100) 2000 + it else it }
            runCatching { LocalDate.of(y ?: today.year, m.groupValues[3].toInt(), m.groupValues[2].toInt()) }.getOrNull()?.let { d ->
                date = if (y == null && d.isBefore(today)) d.plusYears(1) else d
                cut(m)
            }
        }
        Regex("""\s(le\s+)?(\d{1,2})(er)?\s+(${MONTHS.joinToString("|")})(?=\s)""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val month = MONTHS.indexOf(m.groupValues[4].lowercase()) + 1
            runCatching { LocalDate.of(today.year, month, m.groupValues[2].toInt()) }.getOrNull()?.let { d ->
                date = if (d.isBefore(today)) d.plusYears(1) else d
                cut(m)
            }
        }
        Regex("""\sle\s+(\d{1,2})(er)?(?=\s)""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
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
