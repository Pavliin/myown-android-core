package app.myown.core.text

import app.myown.core.ical.RRule
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Description lisible d'une règle de récurrence, en français (« Toutes les 2 semaines le lundi et le
 * jeudi ») ou en anglais (« Every 2 weeks on Monday and Thursday »).
 */
object RRuleText {
    private val DAYS = mapOf(
        DayOfWeek.MONDAY to "lundi", DayOfWeek.TUESDAY to "mardi", DayOfWeek.WEDNESDAY to "mercredi", DayOfWeek.THURSDAY to "jeudi",
        DayOfWeek.FRIDAY to "vendredi", DayOfWeek.SATURDAY to "samedi", DayOfWeek.SUNDAY to "dimanche",
    )
    private val MONTHS = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
    private val WORKDAYS = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)

    private fun ord(n: Int) = when (n) { 1 -> "1er"; -1 -> "dernier"; -2 -> "avant-dernier"; else -> "${n}e" }

    private fun joinFr(items: List<String>) = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " et " + items.last()
    }

    fun describe(r: RRule, french: Boolean = Locale.getDefault().language == "fr"): String =
        if (french) describeFr(r) else describeEn(r)

    private fun describeFr(r: RRule): String {
        val n = r.interval
        val base = when (r.freq) {
            RRule.Freq.DAILY -> if (n == 1) "Tous les jours" else "Tous les $n jours"
            RRule.Freq.WEEKLY -> {
                val days = r.byDay.map { it.day }.toSet()
                when {
                    days == WORKDAYS && n == 1 -> "Tous les jours ouvrés"
                    days.isEmpty() -> if (n == 1) "Toutes les semaines" else "Toutes les $n semaines"
                    n == 1 && days.size == 1 -> "Tous les ${DAYS.getValue(days.first())}s"
                    else -> (if (n == 1) "Toutes les semaines" else "Toutes les $n semaines") + " le " +
                        joinFr(DayOfWeek.entries.filter { it in days }.map { DAYS.getValue(it) })
                }
            }
            RRule.Freq.MONTHLY -> {
                val head = if (n == 1) "Tous les mois" else "Tous les $n mois"
                when {
                    r.byMonthDay.isNotEmpty() -> "$head le " + joinFr(r.byMonthDay.map { if (it == -1) "dernier jour" else if (it == 1) "1er" else it.toString() })
                    r.byDay.isNotEmpty() && r.bySetPos.isNotEmpty() -> "$head le ${ord(r.bySetPos.first())} " + joinFr(r.byDay.map { DAYS.getValue(it.day) })
                    r.byDay.isNotEmpty() -> "$head le " + joinFr(r.byDay.map { (if (it.ordinal != 0) ord(it.ordinal) + " " else "") + DAYS.getValue(it.day) })
                    else -> head
                }
            }
            RRule.Freq.YEARLY -> {
                val head = if (n == 1) "Tous les ans" else "Tous les $n ans"
                if (r.byMonth.isNotEmpty() && r.byMonthDay.isNotEmpty()) "$head le ${r.byMonthDay.first()} ${MONTHS[r.byMonth.first() - 1]}" else head
            }
            else -> "Récurrence avancée"
        }
        val end = when {
            r.count != null -> ", ${r.count} fois"
            r.until != null -> ", jusqu'au " + DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRANCE).format(r.until.localDate())
            else -> ""
        }
        return base + end
    }

    private val EN_MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    private fun dayEn(d: DayOfWeek) = d.name.lowercase().replaceFirstChar { it.uppercase() }
    private fun ordEn(n: Int) = when (n) {
        -1 -> "last"; -2 -> "second to last"
        else -> "$n" + if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
    }
    private fun joinEn(items: List<String>) = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " and " + items.last()
    }
    private fun every(n: Int, unit: String) = if (n == 1) "Every $unit" else "Every $n ${unit}s"

    private fun describeEn(r: RRule): String {
        val n = r.interval
        val base = when (r.freq) {
            RRule.Freq.DAILY -> every(n, "day")
            RRule.Freq.WEEKLY -> {
                val days = r.byDay.map { it.day }.toSet()
                when {
                    days == WORKDAYS && n == 1 -> "Every weekday"
                    days.isEmpty() -> every(n, "week")
                    n == 1 && days.size == 1 -> "Every ${dayEn(days.first())}"
                    else -> every(n, "week") + " on " + joinEn(DayOfWeek.entries.filter { it in days }.map(::dayEn))
                }
            }
            RRule.Freq.MONTHLY -> {
                val head = every(n, "month")
                when {
                    r.byMonthDay.isNotEmpty() -> "$head on the " + joinEn(r.byMonthDay.map { if (it == -1) "last day" else ordEn(it) })
                    r.byDay.isNotEmpty() && r.bySetPos.isNotEmpty() -> "$head on the ${ordEn(r.bySetPos.first())} " + joinEn(r.byDay.map { dayEn(it.day) })
                    r.byDay.isNotEmpty() -> "$head on " + joinEn(r.byDay.map { (if (it.ordinal != 0) "the " + ordEn(it.ordinal) + " " else "") + dayEn(it.day) })
                    else -> head
                }
            }
            RRule.Freq.YEARLY -> {
                val head = every(n, "year")
                if (r.byMonth.isNotEmpty() && r.byMonthDay.isNotEmpty()) "$head on ${EN_MONTHS[r.byMonth.first() - 1]} ${r.byMonthDay.first()}" else head
            }
            else -> "Custom recurrence"
        }
        val end = when {
            r.count != null -> if (r.count == 1) ", once" else ", ${r.count} times"
            r.until != null -> ", until " + DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH).format(r.until.localDate())
            else -> ""
        }
        return base + end
    }
}
