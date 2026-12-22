package cz.hairmony.ui

import cz.hairmony.core.TimeRange
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val timeFmt = DateTimeFormatter.ofPattern("H:mm")

val DayOfWeek.shortCz: String
    get() = when (this) {
        DayOfWeek.MONDAY -> "Po"
        DayOfWeek.TUESDAY -> "Út"
        DayOfWeek.WEDNESDAY -> "St"
        DayOfWeek.THURSDAY -> "Čt"
        DayOfWeek.FRIDAY -> "Pá"
        DayOfWeek.SATURDAY -> "So"
        DayOfWeek.SUNDAY -> "Ne"
    }

val DayOfWeek.longCz: String
    get() = when (this) {
        DayOfWeek.MONDAY -> "Pondělí"
        DayOfWeek.TUESDAY -> "Úterý"
        DayOfWeek.WEDNESDAY -> "Středa"
        DayOfWeek.THURSDAY -> "Čtvrtek"
        DayOfWeek.FRIDAY -> "Pátek"
        DayOfWeek.SATURDAY -> "Sobota"
        DayOfWeek.SUNDAY -> "Neděle"
    }

/** „7. 12.“ */
fun LocalDate.shortDate(): String = "$dayOfMonth. $monthValue."

/** „Po 7. 12.“ */
fun LocalDate.dayLabel(): String = "${dayOfWeek.shortCz} ${shortDate()}"

/** Týden od pondělí: „21. – 27. 12. 2026“, přes přelom měsíce nebo roku s oběma. */
fun weekLabel(monday: LocalDate): String = periodLabel(monday, monday.plusDays(6))

/** Období včetně posledního dne: „28. 12. 2026 – 27. 1. 2027“ */
fun periodLabel(first: LocalDate, last: LocalDate): String {
    val from = when {
        first.year != last.year -> "${first.shortDate()} ${first.year}"
        first.month != last.month -> first.shortDate()
        else -> "${first.dayOfMonth}."
    }
    return "$from – ${last.shortDate()} ${last.year}"
}

/** „Dnes“, „Zítra“ nebo „Pondělí 7. 12.“ */
fun LocalDate.headerLabel(today: LocalDate = LocalDate.now()): String = when (this) {
    today -> "Dnes, ${shortDate()}"
    today.plusDays(1) -> "Zítra, ${dayOfWeek.longCz.lowercase()} ${shortDate()}"
    else -> "${dayOfWeek.longCz} ${shortDate()}"
}

fun LocalDateTime.time(): String = format(timeFmt)

fun LocalTime.time(): String = format(timeFmt)

/** „7:00–12:00, 13:00–15:30“ nebo „zavřeno“ */
fun List<TimeRange>.hoursLabel(): String =
    if (isEmpty()) "zavřeno" else joinToString(", ") { "${it.from.time()}–${it.to.time()}" }

private val monthFormat = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("cs"))

/** „prosinec 2026“ */
fun YearMonth.monthLabel(): String = atDay(1).format(monthFormat)
