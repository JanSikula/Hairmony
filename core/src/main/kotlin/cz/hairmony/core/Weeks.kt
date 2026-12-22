package cz.hairmony.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** Stránkování přehledu po týdnech. Číslo stránky je pevně dané datem, takže se s časem neposouvá. */
object Weeks {
    private val FIRST: LocalDate = LocalDate.of(2020, 1, 6)

    /** Zhruba do roku 2050. */
    const val COUNT = 1600

    fun monday(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun pageOf(date: LocalDate): Int = ChronoUnit.WEEKS.between(FIRST, monday(date)).toInt().coerceIn(0, COUNT - 1)

    fun mondayOf(page: Int): LocalDate = FIRST.plusWeeks(page.toLong())

    fun days(page: Int): List<LocalDate> = (0L..6L).map { mondayOf(page).plusDays(it) }
}

/** Část události připadající na jeden den. [allDay] = zabírá celý den. */
data class DayPiece(val date: LocalDate, val start: LocalDateTime, val end: LocalDateTime, val allDay: Boolean)

object DayPieces {
    /** Rozdělí událost po dnech. U celodenní je [end] půlnoc po posledním dni. */
    fun split(start: LocalDateTime, end: LocalDateTime): List<DayPiece> {
        if (end <= start) return listOf(DayPiece(start.toLocalDate(), start, start, false))
        val out = mutableListOf<DayPiece>()
        var day = start.toLocalDate()
        while (day.atStartOfDay() < end) {
            val dayStart = day.atStartOfDay()
            val dayEnd = day.plusDays(1).atStartOfDay()
            val s = maxOf(start, dayStart)
            val e = minOf(end, dayEnd)
            out += DayPiece(day, s, e, s == dayStart && e == dayEnd)
            day = day.plusDays(1)
        }
        return out
    }
}

/** Rozdělení překrývajících se událostí do sloupců vedle sebe. */
object Lanes {
    /** Pro každý interval (seřazené podle začátku) číslo sloupce od nuly. */
    fun assign(intervals: List<Interval>): List<Int> {
        val ends = mutableListOf<LocalDateTime>()
        return intervals.map { i ->
            val free = ends.indexOfFirst { it <= i.start }
            if (free >= 0) {
                ends[free] = i.end
                free
            } else {
                ends += i.end
                ends.lastIndex
            }
        }
    }
}
