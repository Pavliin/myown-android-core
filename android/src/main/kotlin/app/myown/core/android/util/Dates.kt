package app.myown.core.android.util

import app.myown.core.android.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Formats de date dans la langue de l'interface, relatifs quand c'est plus lisible (« Demain »,
 * « dans 3 j »). Les motifs viennent des ressources (ordre jour/mois propre à chaque langue) ;
 * l'heure suit le réglage 12 h / 24 h du téléphone.
 */
object Dates {
    val locale: Locale get() = Tr.locale
    private class Formats(val locale: Locale, val h24: Boolean) {
        val dayMonth: DateTimeFormatter = DateTimeFormatter.ofPattern(tr(R.string.core_fmt_day_month), locale)
        val dayMonthYear: DateTimeFormatter = DateTimeFormatter.ofPattern(tr(R.string.core_fmt_day_month_year), locale)
        val full: DateTimeFormatter = DateTimeFormatter.ofPattern(tr(R.string.core_fmt_full), locale)
        val fullYear: DateTimeFormatter = DateTimeFormatter.ofPattern(tr(R.string.core_fmt_full_year), locale)
        val time: DateTimeFormatter = DateTimeFormatter.ofPattern(if (h24) "HH:mm" else "h:mm a", locale)
    }
    @Volatile private var cache: Formats? = null
    private val f: Formats get() {
        val l = locale; val h = Tr.is24Hour
        return cache?.takeIf { it.locale == l && it.h24 == h } ?: Formats(l, h).also { cache = it }
    }
    private val dayMonth get() = f.dayMonth
    private val dayMonthYear get() = f.dayMonthYear
    private val full get() = f.full
    private val fullYear get() = f.fullYear
    val time: DateTimeFormatter get() = f.time

    fun relativeDay(d: LocalDate, today: LocalDate = LocalDate.now()): String = when (ChronoUnit.DAYS.between(today, d)) {
        0L -> tr(R.string.core_today)
        1L -> tr(R.string.core_tomorrow)
        -1L -> tr(R.string.core_yesterday)
        2L -> tr(R.string.core_in_2_days)
        else -> short(d, today)
    }

    fun short(d: LocalDate, today: LocalDate = LocalDate.now()): String =
        (if (d.year == today.year) dayMonth else dayMonthYear).format(d)

    fun long(d: LocalDate, today: LocalDate = LocalDate.now()): String =
        (if (d.year == today.year) full else fullYear).format(d).replaceFirstChar { it.uppercase() }

    /** « dans 3 j », « aujourd'hui », « en retard de 2 j ». */
    fun countdown(d: LocalDate, today: LocalDate = LocalDate.now()): String {
        val n = ChronoUnit.DAYS.between(today, d)
        return when {
            n == 0L -> tr(R.string.core_today_2)
            n == 1L -> "demain"
            n > 1 -> tr(R.string.core_in_x_d, n)
            n == -1L -> tr(R.string.core_1_d_overdue)
            else -> tr(R.string.core_x_d_overdue, -n)
        }
    }

    fun time(t: LocalTime): String = time.format(t)

    fun monthTitle(d: LocalDate): String =
        d.month.getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.uppercase() } + " " + d.year

    fun weekdayInitial(dow: java.time.DayOfWeek): String = dow.getDisplayName(TextStyle.NARROW_STANDALONE, locale)
    fun weekdayShort(dow: java.time.DayOfWeek): String = dow.getDisplayName(TextStyle.SHORT_STANDALONE, locale).replaceFirstChar { it.uppercase() }.trimEnd('.')
}
