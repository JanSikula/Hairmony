package cz.hairmony.ui

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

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

/** „Dnes“, „Zítra“ nebo „Pondělí 7. 12.“ */
fun LocalDate.headerLabel(today: LocalDate = LocalDate.now()): String = when (this) {
    today -> "Dnes, ${shortDate()}"
    today.plusDays(1) -> "Zítra, ${dayOfWeek.longCz.lowercase()} ${shortDate()}"
    else -> "${dayOfWeek.longCz} ${shortDate()}"
}

fun LocalDateTime.time(): String = format(timeFmt)
