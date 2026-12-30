package cz.hairmony.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Časový interval, konec je výlučný. */
data class Interval(val start: LocalDateTime, val end: LocalDateTime) {
    init {
        require(start <= end) { "Interval končí dřív, než začne" }
    }

    fun overlaps(other: Interval): Boolean = start < other.end && other.start < end
}

/** Existující termín v diáři: začátek a fáze. */
data class Booking(val start: LocalDateTime, val phases: List<Phase>) {
    val end: LocalDateTime = start.plusMinutes(phases.sumOf { it.minutes }.toLong())
    val span: Interval get() = Interval(start, end)

    fun intervals(kind: PhaseKind): List<Interval> {
        val out = mutableListOf<Interval>()
        var t = start
        for (p in phases) {
            val next = t.plusMinutes(p.minutes.toLong())
            if (p.kind == kind) out += Interval(t, next)
            t = next
        }
        return out
    }

    val workIntervals: List<Interval> get() = intervals(PhaseKind.WORK)
    val waitIntervals: List<Interval> get() = intervals(PhaseKind.WAIT)
}

/** Nabízený volný začátek. */
data class Slot(
    val start: LocalDateTime,
    val end: LocalDateTime,
    val part: DayPart,
    /** Termín se vejde do působení jiné klientky. */
    val usesWaitGap: Boolean,
)

/** Políčko mřížky: část dne a všechny možné začátky v ní. */
data class GridCell(val part: DayPart, val slots: List<Slot>) {
    val first: Slot? get() = slots.firstOrNull()
}

/** Řádek mřížky = jeden pracovní den. */
data class GridRow(val date: LocalDate, val cells: List<GridCell>) {
    /**
     * Jen začátky od hodiny [time] (včetně), platí pro každý den zvlášť. Část dne, která do té doby skončí,
     * v řádku nezůstane, aby nevypadala jako plně obsazená.
     */
    fun startingFrom(time: LocalTime?): GridRow =
        if (time == null) this
        else copy(
            cells = cells.filter { it.part.range.to > time }
                .map { c -> c.copy(slots = c.slots.filter { it.start.toLocalTime() >= time }) },
        )
}

/** Celé hodiny, od kterých má smysl hledat: po začátku nejdřívější a před koncem nejpozdější doby v [hours]. */
fun startHourChoices(hours: List<TimeRange>): List<LocalTime> {
    val first = hours.minOfOrNull { it.from } ?: return emptyList()
    val last = hours.maxOf { it.to }
    return (0..23).map { LocalTime.of(it, 0) }.filter { it > first && it < last }
}

/**
 * Hledá volné začátky termínu.
 *
 * Pravidla:
 * - celý termín (práce i působení) musí ležet v jednom úseku pracovní doby (nepřesahuje oběd ani konec dne),
 * - práce na dvou klientkách se nesmí překrývat (jedno křeslo, jedna kadeřnice),
 * - v salonu smí být současně nejvýš [Rules.maxConcurrentClients] klientek,
 * - termín se nesmí překrývat s blokovaným časem (soukromé události v kalendáři),
 * - začátky se nabízejí po [Rules.slotStepMin] minutách od začátku úseku a navíc přesně
 *   v okamžiku, kdy jiné klientce začíná působení (aby šla mezera plně využít),
 * - výjimka z překryvu práce: když jeden ze dvou termínů začíná v působení druhého (ne dřív),
 *   smí se jejich práce překrývat celkem nejvýš o [overlapPct] % práce pozdějšího termínu.
 */
class SlotFinder(
    week: WeekSchedule,
    private val maxConcurrent: Int = 2,
    private val stepMin: Int = 15,
    private val overlapPct: Int = 0,
    /** Dny s jinou pracovní dobou než v běžném týdnu (prázdný seznam = zavřeno). */
    exceptions: Map<LocalDate, List<TimeRange>> = emptyMap(),
    /** Svátky, kdy se nepracuje, pokud pro den není výjimka. */
    holidays: Map<LocalDate, String> = emptyMap(),
) {
    private val schedule = DaySchedule(week, exceptions, holidays)

    constructor(
        catalog: Catalog,
        exceptions: Map<LocalDate, List<TimeRange>> = emptyMap(),
        holidays: Map<LocalDate, String> = emptyMap(),
    ) : this(
        catalog.schedule,
        catalog.rules.maxConcurrentClients,
        catalog.rules.slotStepMin,
        catalog.rules.waitOverlapPct,
        exceptions,
        holidays,
    )

    /** Všechny možné začátky v daném dni, seřazené podle času. */
    fun slotsForDay(
        date: LocalDate,
        phases: List<Phase>,
        bookings: List<Booking>,
        blocked: List<Interval> = emptyList(),
        notBefore: LocalDateTime? = null,
    ): List<Slot> {
        require(phases.isNotEmpty()) { "Termín nemá žádné fáze" }
        val duration = phases.sumOf { it.minutes }.toLong()
        val dayStart = date.atStartOfDay()
        val dayEnd = date.plusDays(1).atStartOfDay()
        val dayRange = Interval(dayStart, dayEnd)
        val dayBookings = bookings.filter { it.span.overlaps(dayRange) }
        val dayBlocked = blocked.filter { it.overlaps(dayRange) }
        val parts = schedule.partsFor(date)

        val result = mutableListOf<Slot>()
        for (range in schedule.hoursFor(date)) {
            val rangeStart = date.atTime(range.from)
            val rangeEnd = date.atTime(range.to)
            val candidates = sortedSetOf<LocalDateTime>()
            var t = rangeStart
            while (!t.plusMinutes(duration).isAfter(rangeEnd)) {
                candidates += t
                t = t.plusMinutes(stepMin.toLong())
            }
            dayBookings.flatMap { it.waitIntervals }.map { it.start }
                .filter { it >= rangeStart && !it.plusMinutes(duration).isAfter(rangeEnd) }
                .forEach { candidates += it }

            for (start in candidates) {
                if (notBefore != null && start < notBefore) continue
                val candidate = Booking(start, phases)
                if (!fits(candidate, dayBookings, dayBlocked)) continue
                val part = partFor(parts, start.toLocalTime()) ?: DayPart("", range)
                val usesGap = dayBookings.any { it.span.overlaps(candidate.span) }
                result += Slot(start, candidate.end, part, usesGap)
            }
        }
        return result.sortedBy { it.start }
    }

    /** Vejde se už zapsaný termín do pracovní doby a mezi ostatní? */
    fun isFree(booking: Booking, others: List<Booking>, blocked: List<Interval>): Boolean {
        val date = booking.start.toLocalDate()
        val inHours = schedule.hoursFor(date).any { booking.start >= date.atTime(it.from) && booking.end <= date.atTime(it.to) }
        return inHours && fits(booking, others, blocked)
    }

    /** Ověří, zda se termín vejde mezi ostatní. */
    fun fits(candidate: Booking, bookings: List<Booking>, blocked: List<Interval>): Boolean {
        val span = candidate.span
        if (blocked.any { it.overlaps(span) }) return false
        for (other in bookings) {
            if (!other.span.overlaps(span)) continue
            val overlap = workOverlapMin(candidate, other)
            if (overlap == 0L) continue
            if (!overlapAllowed(candidate, other, overlap)) return false
        }
        return maxPresent(span, bookings) + 1 <= maxConcurrent
    }

    /** Kolik minut se překrývá práce dvou termínů. */
    private fun workOverlapMin(a: Booking, b: Booking): Long =
        a.workIntervals.sumOf { x ->
            b.workIntervals.sumOf { y ->
                val s = maxOf(x.start, y.start)
                val e = minOf(x.end, y.end)
                if (s < e) java.time.Duration.between(s, e).toMinutes() else 0L
            }
        }

    /**
     * Překryv práce je povolený, jen když pozdější termín začíná v působení dřívějšího
     * (nejdřív v okamžiku, kdy působení začne) a překryv nepřesáhne [overlapPct] % jeho práce.
     */
    private fun overlapAllowed(a: Booking, b: Booking, overlapMin: Long): Boolean {
        if (overlapPct <= 0) return false
        val (first, later) = if (a.start <= b.start) a to b else b to a
        if (first.start == later.start) return false
        val startsInWait = first.waitIntervals.any { later.start >= it.start && later.start < it.end }
        if (!startsInWait) return false
        val laterWork = later.workIntervals.sumOf { java.time.Duration.between(it.start, it.end).toMinutes() }
        return overlapMin * 100 <= laterWork * overlapPct
    }

    /** Kolik klientek je nejvýš současně v salonu během [window]. */
    private fun maxPresent(window: Interval, bookings: List<Booking>): Int {
        val events = mutableListOf<Pair<LocalDateTime, Int>>()
        for (b in bookings) {
            val s = b.span
            if (!s.overlaps(window)) continue
            events += maxOf(s.start, window.start) to +1
            events += minOf(s.end, window.end) to -1
        }
        // Konce dřív než začátky ve stejném okamžiku (interval je zprava otevřený).
        events.sortWith(compareBy<Pair<LocalDateTime, Int>> { it.first }.thenBy { it.second })
        var cur = 0
        var max = 0
        for ((_, d) in events) {
            cur += d
            if (cur > max) max = cur
        }
        return max
    }

    /**
     * Mřížka: [workingDays] pracovních dní od [from], pro každou část dne všechny možné začátky.
     * Den bez pracovní doby (víkend, zavřeno) se přeskočí.
     */
    fun grid(
        from: LocalDate,
        workingDays: Int,
        phases: List<Phase>,
        bookings: List<Booking>,
        blocked: List<Interval> = emptyList(),
        notBefore: LocalDateTime? = null,
    ): List<GridRow> {
        val rows = mutableListOf<GridRow>()
        var date = from
        var guard = 0
        while (rows.size < workingDays && guard < workingDays * 7 + 14) {
            guard++
            if (schedule.isWorkingDay(date)) {
                val slots = slotsForDay(date, phases, bookings, blocked, notBefore)
                val cells = schedule.partsFor(date).map { part ->
                    GridCell(part, slots.filter { it.part == part })
                }
                rows += GridRow(date, cells)
            }
            date = date.plusDays(1)
        }
        return rows
    }

    /**
     * Nejbližší volné termíny od [from]: první volný začátek v každé části dne, nejvýš [count].
     * Tak se nabídnou různé možnosti (např. „pondělí dopoledne, pondělí odpoledne, úterý večer“).
     */
    fun nearest(
        from: LocalDateTime,
        count: Int,
        phases: List<Phase>,
        bookings: List<Booking>,
        blocked: List<Interval> = emptyList(),
        maxDaysAhead: Int = 90,
    ): List<Slot> {
        val out = mutableListOf<Slot>()
        var date = from.toLocalDate()
        val last = date.plusDays(maxDaysAhead.toLong())
        while (out.size < count && !date.isAfter(last)) {
            if (schedule.isWorkingDay(date)) {
                val slots = slotsForDay(date, phases, bookings, blocked, from)
                for (part in schedule.partsFor(date)) {
                    slots.firstOrNull { it.part == part }?.let { out += it }
                    if (out.size == count) break
                }
            }
            date = date.plusDays(1)
        }
        return out
    }

    private fun partFor(parts: List<DayPart>, time: LocalTime): DayPart? = parts.firstOrNull { time in it.range }
}
