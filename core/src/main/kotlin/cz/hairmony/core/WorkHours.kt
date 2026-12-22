package cz.hairmony.core

import java.time.LocalDate
import java.time.LocalTime

/**
 * Pracovní doba podle data: běžný týden z ceníku, svátky (zavřeno) a výjimky pro konkrétní dny.
 * Výjimka nahrazuje celý den, prázdný seznam znamená zavřeno. Výjimkou jde otevřít i svátek.
 */
data class DaySchedule(
    val week: WeekSchedule,
    val exceptions: Map<LocalDate, List<TimeRange>> = emptyMap(),
    /** Svátky podle data a jejich názvy. */
    val holidays: Map<LocalDate, String> = emptyMap(),
) {
    fun isChanged(date: LocalDate): Boolean = date in exceptions
    fun holiday(date: LocalDate): String? = holidays[date]

    /** Doba bez výjimky: o svátku zavřeno, jinak podle dne v týdnu. */
    fun usualHours(date: LocalDate): List<TimeRange> = if (date in holidays) emptyList() else week.hoursFor(date.dayOfWeek)
    fun hoursFor(date: LocalDate): List<TimeRange> = exceptions[date] ?: usualHours(date)
    fun isWorkingDay(date: LocalDate): Boolean = hoursFor(date).isNotEmpty()

    /** Části dne. U změněného dne obecné (dopoledne / odpoledne / večer), jen ty, ve kterých se pracuje. */
    fun partsFor(date: LocalDate): List<DayPart> {
        val changed = exceptions[date] ?: return week.partsFor(date.dayOfWeek)
        return generalParts(changed)
    }

    companion object {
        /** Obecné části dne, do kterých zasahuje pracovní doba [hours]. */
        fun generalParts(hours: List<TimeRange>): List<DayPart> =
            GENERAL_PARTS.filter { part -> hours.any { it.from < part.range.to && part.range.from < it.to } }

        private val GENERAL_PARTS = listOf(
            DayPart("Dopoledne", TimeRange(LocalTime.MIN, LocalTime.NOON)),
            DayPart("Odpoledne", TimeRange(LocalTime.NOON, LocalTime.of(17, 0))),
            DayPart("Večer", TimeRange(LocalTime.of(17, 0), LocalTime.MAX)),
        )
    }
}

/** Kontrola, úprava a zápis pracovní doby jednoho dne. */
object WorkHours {
    /** Chyba v zadaných úsecích (od, do), nebo null, když jsou v pořádku. */
    fun error(ranges: List<Pair<LocalTime, LocalTime>>): String? {
        ranges.firstOrNull { (from, to) -> from >= to }?.let { (from, to) ->
            return "Začátek $from musí být dřív než konec $to"
        }
        ranges.sortedBy { it.first }.zipWithNext().firstOrNull { (a, b) -> b.first < a.second }?.let { (a, b) ->
            return "Úseky ${a.first}–${a.second} a ${b.first}–${b.second} se překrývají"
        }
        return null
    }

    /** Seřadí úseky a spojí ty, které na sebe přímo navazují (jinak by přes spoj nešel zapsat termín). */
    fun normalize(ranges: List<TimeRange>): List<TimeRange> {
        val out = mutableListOf<TimeRange>()
        for (r in ranges.sortedBy { it.from }) {
            val last = out.lastOrNull()
            if (last != null && r.from <= last.to) {
                out[out.lastIndex] = TimeRange(last.from, maxOf(last.to, r.to))
            } else {
                out += r
            }
        }
        return out
    }

    /** Leží celý termín v jednom úseku pracovní doby? */
    fun covers(ranges: List<TimeRange>, date: LocalDate, span: Interval): Boolean =
        ranges.any { span.start >= date.atTime(it.from) && span.end <= date.atTime(it.to) }

    /** Zápis pro uložení, např. `07:00-12:00,13:00-15:30`; zavřeno = prázdný text. */
    fun encode(ranges: List<TimeRange>): String = ranges.joinToString(",") { "${it.from}-${it.to}" }

    fun decode(text: String): List<TimeRange> = text.split(',').filter { it.isNotBlank() }.map {
        val (from, to) = it.split('-')
        TimeRange(LocalTime.parse(from.trim()), LocalTime.parse(to.trim()))
    }
}
