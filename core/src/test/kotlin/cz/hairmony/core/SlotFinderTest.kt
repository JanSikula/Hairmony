package cz.hairmony.core

import cz.hairmony.core.TestData.MONDAY
import cz.hairmony.core.TestData.SATURDAY
import cz.hairmony.core.TestData.TUESDAY
import cz.hairmony.core.TestData.at
import cz.hairmony.core.TestData.wait
import cz.hairmony.core.TestData.work
import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SlotFinderTest {
    private val catalog = TestData.catalog
    private val finder = SlotFinder(catalog)
    private val calc = PriceCalculator(catalog)

    private val barveniKratke = calc.calculate(calc.itemsForPackage("barveni_komplet"), HairLength.SHORT).phases
    private val strihDlouhe = calc.calculate(calc.itemsForPackage("strih_komplet"), HairLength.LONG).phases
    private val zastrih = listOf(work(10))

    private fun times(slots: List<Slot>) = slots.map { it.start.toLocalTime() }

    @Test
    fun `prazdny den nabidne zacatky po 15 minutach od 7 00`() {
        val slots = finder.slotsForDay(MONDAY, zastrih, emptyList())
        assertEquals(LocalTime.of(7, 0), slots.first().start.toLocalTime())
        assertEquals(LocalTime.of(7, 15), slots[1].start.toLocalTime())
        assertEquals("Dopoledne", slots.first().part.name)
        assertFalse(slots.first().usesWaitGap)
    }

    @Test
    fun `termin nepresahne obed ani konec dne`() {
        // Střih komplet, dlouhé vlasy = 100 min.
        val t = times(finder.slotsForDay(MONDAY, strihDlouhe, emptyList()))
        assertTrue(LocalTime.of(10, 15) in t, "10:15–11:55 se vejde před oběd")
        assertFalse(LocalTime.of(10, 30) in t, "10:30 by zasahovalo do oběda")
        assertFalse(LocalTime.of(12, 0) in t, "v obědě se nezačíná")
        assertTrue(LocalTime.of(13, 0) in t)
        assertFalse(LocalTime.of(14, 0) in t, "14:00 + 100 min přesáhne 15:30")
        assertTrue(LocalTime.of(13, 45) in t, "13:45–15:25 se vejde")
    }

    @Test
    fun `vikend je zavreno`() {
        assertTrue(finder.slotsForDay(SATURDAY, zastrih, emptyList()).isEmpty())
    }

    @Test
    fun `utery ma odpoledne a vecer podle casu zacatku`() {
        val slots = finder.slotsForDay(TUESDAY, zastrih, emptyList())
        assertEquals(LocalTime.of(13, 0), slots.first().start.toLocalTime())
        assertEquals("Odpoledne", slots.first { it.start.toLocalTime() == LocalTime.of(16, 45) }.part.name)
        assertEquals("Večer", slots.first { it.start.toLocalTime() == LocalTime.of(17, 0) }.part.name)
        assertEquals(LocalTime.of(20, 45), slots.last().start.toLocalTime())
    }

    @Test
    fun `prace se neprekryva s jinou klientkou`() {
        val existing = listOf(Booking(at(MONDAY, 9), strihDlouhe)) // 9:00–10:40
        val t = times(finder.slotsForDay(MONDAY, zastrih, existing))
        assertTrue(LocalTime.of(8, 45) in t)
        assertFalse(LocalTime.of(8, 55) in t)
        assertFalse(LocalTime.of(9, 0) in t)
        assertFalse(LocalTime.of(10, 30) in t)
        assertTrue(LocalTime.of(10, 45) in t)
    }

    @Test
    fun `behem pusobeni barvy se vejde jina klientka`() {
        // Barvení komplet krátké v 7:00: práce 7:00–7:20, působení 7:20–7:50, práce 7:50–8:15.
        val existing = listOf(Booking(at(MONDAY, 7), barveniKratke))
        val slots = finder.slotsForDay(MONDAY, zastrih, existing)
        val gap = slots.first()
        assertEquals(LocalTime.of(7, 20), gap.start.toLocalTime(), "nabídne přesně začátek působení")
        assertTrue(gap.usesWaitGap)
        assertTrue(LocalTime.of(7, 30) in times(slots))
        assertFalse(LocalTime.of(7, 45) in times(slots), "7:45–7:55 by zasahovalo do práce v 7:50")
        assertTrue(LocalTime.of(8, 15) in times(slots))
        assertFalse(slots.first { it.start.toLocalTime() == LocalTime.of(8, 15) }.usesWaitGap)
    }

    @Test
    fun `foukana komplet 25 min se vejde do 30 min pusobeni`() {
        val existing = listOf(Booking(at(MONDAY, 7), barveniKratke))
        val foukana = calc.calculate(calc.itemsForPackage("foukana_komplet"), HairLength.SHORT).phases
        assertTrue(LocalTime.of(7, 20) in times(finder.slotsForDay(MONDAY, foukana, existing)))
    }

    @Test
    fun `nova barva se muze prekryt pusobenim kdyz se prace stridaji`() {
        // A: práce 7:00–7:20, působení 7:20–7:50, práce 7:50–8:15.
        // B (barvení krátké) v 7:20: práce 7:20–7:40, působení 7:40–8:10, práce 8:10–8:35 → koliduje s A (7:50–8:15).
        val existing = listOf(Booking(at(MONDAY, 7), barveniKratke))
        val t = times(finder.slotsForDay(MONDAY, barveniKratke, existing))
        assertFalse(LocalTime.of(7, 20) in t)
        // B v 7:30 by pracovalo 7:30–7:50 a pak 8:20–8:45, A pracuje 7:50–8:15 během působení B → vejde se.
        assertTrue(LocalTime.of(7, 30) in t)
    }

    @Test
    fun `nejvys dve klientky soucasne`() {
        val a = Booking(at(MONDAY, 7), listOf(work(20), wait(40), work(20)))      // 7:00–8:20, čeká 7:20–8:00
        val b = Booking(at(MONDAY, 7, 20), listOf(work(20), wait(40)))            // 7:20–8:20, čeká 7:40–8:20
        // V 7:45 obě klientky čekají a kadeřnice je volná, ale třetí klientka se už nevejde.
        val candidate = Booking(at(MONDAY, 7, 45), zastrih)
        assertFalse(finder.fits(candidate, listOf(a, b), emptyList()))
        assertTrue(SlotFinder(catalog.schedule, maxConcurrent = 3).fits(candidate, listOf(a, b), emptyList()))
    }

    @Test
    fun `blokovany cas z kalendare`() {
        val blocked = listOf(Interval(at(MONDAY, 9), at(MONDAY, 10)))
        val t = times(finder.slotsForDay(MONDAY, zastrih, emptyList(), blocked))
        assertTrue(LocalTime.of(8, 45) in t)
        assertFalse(LocalTime.of(9, 0) in t)
        assertFalse(LocalTime.of(9, 45) in t)
        assertTrue(LocalTime.of(10, 0) in t)
    }

    @Test
    fun `celodenni udalost zablokuje cely den`() {
        val blocked = listOf(Interval(MONDAY.atStartOfDay(), MONDAY.plusDays(1).atStartOfDay()))
        assertTrue(finder.slotsForDay(MONDAY, zastrih, emptyList(), blocked).isEmpty())
    }

    @Test
    fun `nenabizi cas v minulosti`() {
        val slots = finder.slotsForDay(MONDAY, zastrih, emptyList(), notBefore = at(MONDAY, 10, 5))
        assertEquals(LocalTime.of(10, 15), slots.first().start.toLocalTime())
    }

    @Test
    fun `mrizka preskoci vikend a ma spravne sloupce`() {
        val rows = finder.grid(MONDAY, 14, zastrih, emptyList())
        assertEquals(14, rows.size)
        assertTrue(rows.none { it.date.dayOfWeek == DayOfWeek.SATURDAY || it.date.dayOfWeek == DayOfWeek.SUNDAY })
        assertEquals(listOf("Dopoledne", "Odpoledne"), rows[0].cells.map { it.part.name })
        assertEquals(listOf("Odpoledne", "Večer"), rows[1].cells.map { it.part.name })
        assertEquals(LocalTime.of(17, 0), rows[1].cells[1].first!!.start.toLocalTime())
    }

    @Test
    fun `plne policko nema zadny termin`() {
        val blocked = listOf(Interval(at(MONDAY, 7), at(MONDAY, 12)))
        val row = finder.grid(MONDAY, 1, zastrih, emptyList(), blocked).single()
        assertEquals(null, row.cells[0].first)
        assertEquals(LocalTime.of(13, 0), row.cells[1].first!!.start.toLocalTime())
    }

    @Test
    fun `tri nejblizsi terminy v ruznych castech dne`() {
        val slots = finder.nearest(at(MONDAY, 6), 3, zastrih, emptyList())
        assertEquals(listOf(at(MONDAY, 7), at(MONDAY, 13), at(TUESDAY, 13)), slots.map { it.start })
    }

    @Test
    fun `nejblizsi terminy od zadaneho data a casu`() {
        val slots = finder.nearest(at(MONDAY, 14), 3, strihDlouhe, emptyList())
        // Po 14:00 se 100 min už nevejde, další je úterý odpoledne, úterý večer, středa dopoledne.
        assertEquals(listOf(at(TUESDAY, 13), at(TUESDAY, 17), at(TUESDAY.plusDays(1), 7)), slots.map { it.start })
    }
}
