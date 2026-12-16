package app.myown.core.android.util

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Formats de date en français, relatifs quand c'est plus lisible (« Demain », « dans 3 j »). */
object Dates {
    val locale: Locale = Locale.FRANCE
    private val dayMonth = DateTimeFormatter.ofPattern("EEE d MMM", locale)
    private val dayMonthYear = DateTimeFormatter.ofPattern("EEE d MMM yyyy", locale)
    private val full = DateTimeFormatter.ofPattern("EEEE d MMMM", locale)
    private val fullYear = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", locale)
    val time: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", locale)

    fun relativeDay(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (ChronoUnit.DAYS.between(today, d)) {
        0L -> "Aujourd'hui"
        1L -> "Demain"
        -1L -> "Hier"
        2L -> "Après-demain"
        else -> short(d, today)
    }

    fun short(d: LocalDate, today: LocalDate = LocalDate.now()): String =
        (if (d.year == today.year) dayMonth else dayMonthYear).format(d).replaceFirstChar { it.uppercase() }

    fun long(d: LocalDate, today: LocalDate = LocalDate.now()): String =
        (if (d.year == today.year) full else fullYear).format(d).replaceFirstChar { it.uppercase() }

    /** « dans 3 j », « aujourd'hui », « en retard de 2 j ». */
    fun countdown(d: LocalDate, today: LocalDate = LocalDate.now()): String {
        val n = ChronoUnit.DAYS.between(today, d)
        return when {
            n == 0L -> "aujourd'hui"
            n == 1L -> "demain"
            n > 1 -> "dans $n j"
            n == -1L -> "en retard d'1 j"
            else -> "en retard de ${-n} j"
        }
    }

    fun time(t: LocalTime): String = time.format(t)

    fun monthTitle(d: LocalDate): String =
        d.month.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.uppercase() } + " " + d.year

    fun weekdayInitial(dow: java.time.DayOfWeek): String = dow.getDisplayName(TextStyle.NARROW_STANDALONE, locale)
    fun weekdayShort(dow: java.time.DayOfWeek): String = dow.getDisplayName(TextStyle.SHORT_STANDALONE, locale).replaceFirstChar { it.uppercase() }.trimEnd('.')
}
