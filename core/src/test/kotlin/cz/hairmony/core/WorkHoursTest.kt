package cz.hairmony.core

import cz.hairmony.core.TestData.MONDAY
import cz.hairmony.core.TestData.SATURDAY
import cz.hairmony.core.TestData.TUESDAY
import cz.hairmony.core.TestData.at
import cz.hairmony.core.TestData.work
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkHoursTest {
    private val catalog = TestData.catalog
    private val hour = listOf(work(60))

    private fun range(from: Int, to: Int) = TimeRange(LocalTime.of(from, 0), LocalTime.of(to, 0))
    private fun finder(vararg e: Pair<LocalDate, List<TimeRange>>) = SlotFinder(catalog, mapOf(*e))
    private fun times(slots: List<Slot>) = slots.map { it.start.toLocalTime() }

    @Test
    fun `zmeneny den nabizi casy podle vyjimky, ostatni dny podle tydne`() {
        val f = finder(MONDAY to listOf(range(10, 14)))
        val t = times(f.slotsForDay(MONDAY, hour, emptyList()))
        assertEquals(LocalTime.of(10, 0), t.first())
        assertEquals(LocalTime.of(13, 0), t.last())
        assertTrue(LocalTime.of(11, 30) in t, "Přes obvyklý oběd se ve změněném dni pracuje")
        val nextMonday = MONDAY.plusDays(7)
        assertEquals(
            times(SlotFinder(catalog).slotsForDay(nextMonday, hour, emptyList())),
            times(f.slotsForDay(nextMonday, hour, emptyList())),
        )
    }

    @Test
    fun `zavreny den se v mrizce ani v nejblizsich nenabidne`() {
        val f = finder(MONDAY to emptyList())
        assertTrue(f.slotsForDay(MONDAY, hour, emptyList()).isEmpty())
        assertEquals(TUESDAY, f.grid(MONDAY, 1, hour, emptyList()).single().date)
        assertEquals(TUESDAY, f.nearest(at(MONDAY, 6), 1, hour, emptyList()).single().start.toLocalDate())
    }

    @Test
    fun `sobota s vyjimkou je v mrizce`() {
        val row = finder(SATURDAY to listOf(range(8, 12))).grid(SATURDAY, 1, hour, emptyList()).single()
        assertEquals(SATURDAY, row.date)
        assertEquals(listOf("Dopoledne"), row.cells.map { it.part.name })
        assertEquals(LocalTime.of(8, 0), row.cells.single().first?.start?.toLocalTime())
    }

    @Test
    fun `delsi pondeli ma v mrizce i vecer a zadny zacatek se neztrati`() {
        val f = finder(MONDAY to listOf(range(6, 12), range(13, 20)))
        val row = f.grid(MONDAY, 1, hour, emptyList()).single()
        assertEquals(listOf("Dopoledne", "Odpoledne", "Večer"), row.cells.map { it.part.name })
        assertEquals(f.slotsForDay(MONDAY, hour, emptyList()), row.cells.flatMap { it.slots })
        assertEquals(LocalTime.of(6, 0), row.cells[0].first?.start?.toLocalTime())
        assertEquals(LocalTime.of(17, 0), row.cells[2].first?.start?.toLocalTime())
    }

    @Test
    fun `kontrola useku`() {
        fun t(h: Int) = LocalTime.of(h, 0)
        assertNull(WorkHours.error(emptyList()))
        assertNull(WorkHours.error(listOf(t(13) to t(15), t(8) to t(13))))
        assertNotNull(WorkHours.error(listOf(t(12) to t(12))))
        assertNotNull(WorkHours.error(listOf(t(8) to t(12), t(11) to t(15))))
    }

    @Test
    fun `navazujici useky se spoji`() {
        assertEquals(
            listOf(range(8, 15), range(16, 18)),
            WorkHours.normalize(listOf(range(16, 18), range(12, 15), range(8, 12))),
        )
    }

    @Test
    fun `termin mimo pracovni dobu`() {
        val hours = listOf(range(8, 12), range(13, 15))
        assertTrue(WorkHours.covers(hours, MONDAY, Interval(at(MONDAY, 11), at(MONDAY, 12))))
        assertFalse(WorkHours.covers(hours, MONDAY, Interval(at(MONDAY, 11), at(MONDAY, 14))))
        assertFalse(WorkHours.covers(emptyList(), MONDAY, Interval(at(MONDAY, 9), at(MONDAY, 10))))
    }

    @Test
    fun `zapis a nacteni`() {
        val hours = catalog.schedule.hoursFor(MONDAY.dayOfWeek)
        assertEquals("07:00-12:00,13:00-15:30", WorkHours.encode(hours))
        assertEquals(hours, WorkHours.decode(WorkHours.encode(hours)))
        assertEquals(emptyList(), WorkHours.decode(WorkHours.encode(emptyList())))
    }
}
