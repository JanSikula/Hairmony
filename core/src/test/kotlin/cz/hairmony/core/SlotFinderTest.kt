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
        // Střih komplet, dlouhé vlasy = 90 min.
        val t = times(finder.slotsForDay(MONDAY, strihDlouhe, emptyList()))
        assertTrue(LocalTime.of(10, 30) in t, "10:30–12:00 se vejde před oběd")
        assertFalse(LocalTime.of(10, 45) in t, "10:45 by zasahovalo do oběda")
        assertFalse(LocalTime.of(12, 0) in t, "v obědě se nezačíná")
        assertTrue(LocalTime.of(13, 0) in t)
        assertTrue(LocalTime.of(14, 0) in t, "14:00–15:30 se vejde")
        assertFalse(LocalTime.of(14, 15) in t, "14:15 + 90 min přesáhne 15:30")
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
        val existing = listOf(Booking(at(MONDAY, 9), strihDlouhe)) // 9:00–10:30
        val t = times(finder.slotsForDay(MONDAY, zastrih, existing))
        assertTrue(LocalTime.of(8, 45) in t)
        assertFalse(LocalTime.of(8, 55) in t)
        assertFalse(LocalTime.of(9, 0) in t)
        assertFalse(LocalTime.of(10, 15) in t)
        assertTrue(LocalTime.of(10, 30) in t)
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
        // B (barvení krátké) v 7:20: práce 7:20–7:40, působení 7:40–8:10, práce 8:10–8:35 → s A (7:50–8:15)
        // se překrývá 5 min z 45 min práce B; bez povoleného překryvu nejde, s 20 % ano.
        val existing = listOf(Booking(at(MONDAY, 7), barveniKratke))
        val strict = SlotFinder(catalog.schedule, catalog.rules.maxConcurrentClients, catalog.rules.slotStepMin, 0)
        assertFalse(LocalTime.of(7, 20) in times(strict.slotsForDay(MONDAY, barveniKratke, existing)))
        val t = times(finder.slotsForDay(MONDAY, barveniKratke, existing))
        assertTrue(LocalTime.of(7, 20) in t)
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
        // 14:00–15:30 se ještě vejde, další je úterý odpoledne a úterý večer.
        assertEquals(listOf(at(MONDAY, 14), at(TUESDAY, 13), at(TUESDAY, 17)), slots.map { it.start })
    }

    // Příklad z praxe: barvení se střihem komplet (krátké) 9:00–10:35, působení 9:20–9:50.
    private val podklad = Booking(
        at(MONDAY, 9),
        calc.calculate(calc.itemsForPackage("barveni_strih_komplet"), HairLength.SHORT).phases,
    )
    private val doMezery = calc.calculate(
        ItemsOrder.sort(
            listOf(VisitItem("dobarveni_odrostu"), VisitItem("melir_barevny", 6)) +
                calc.itemsForPackage("strih_komplet"),
            catalog,
        ),
        HairLength.SHORT,
    ).phases

    @Test
    fun `podkladovy termin ma pusobeni 9 20 az 9 50`() {
        assertEquals(listOf(work(20), wait(30), work(45)), podklad.phases)
        assertEquals(listOf(work(38), wait(30), work(45)), doMezery)
    }

    @Test
    fun `do pusobeni jde termin s malym prekryvem prace`() {
        val start = at(MONDAY, 9, 20)
        assertTrue(finder.fits(Booking(start, doMezery), listOf(podklad), emptyList()), "9:20–11:13 má překryv 8 + 7 = 15 z 83 min práce (18 %)")
        val slots = finder.slotsForDay(MONDAY, doMezery, listOf(podklad))
        assertTrue(slots.any { it.start == start && it.usesWaitGap })
    }

    @Test
    fun `prekryvajici termin nejde zacit pred pusobenim`() {
        val t = times(finder.slotsForDay(MONDAY, doMezery, listOf(podklad)))
        assertFalse(LocalTime.of(9, 15) in t)
        assertFalse(LocalTime.of(9, 0) in t)
        assertFalse(LocalTime.of(8, 45) in t)
    }

    @Test
    fun `bez povoleneho prekryvu se do mezery nevejde`() {
        val strict = SlotFinder(catalog.schedule, catalog.rules.maxConcurrentClients, catalog.rules.slotStepMin, 0)
        assertFalse(strict.fits(Booking(at(MONDAY, 9, 20), doMezery), listOf(podklad), emptyList()))
    }

    @Test
    fun `velky prekryv se nepovoli`() {
        // Střih komplet dlouhé (90 min práce) od 9:20 by se s prací podkladu překrýval 45 min = 50 %.
        assertFalse(finder.fits(Booking(at(MONDAY, 9, 20), strihDlouhe), listOf(podklad), emptyList()))
    }

    @Test
    fun `procento prekryvu je v ceniku`() {
        assertEquals(20, catalog.rules.waitOverlapPct)
    }

    @Test
    fun `hodina od plati v kazdem dni`() {
        val rows = finder.grid(MONDAY, 3, zastrih, emptyList()).map { it.startingFrom(LocalTime.of(14, 0)) }
        // Pondělí a středa odpoledne, úterý odpoledne a večer. Dopoledne z mřížky zmizí, neukáže se jako plné.
        assertEquals(listOf(listOf("Odpoledne"), listOf("Odpoledne", "Večer"), listOf("Odpoledne")), rows.map { r -> r.cells.map { it.part.name } })
        assertEquals(listOf(14, 14, 14), rows.map { it.cells.first().first!!.start.hour })
        assertTrue(rows.all { r -> r.cells.all { c -> c.slots.all { it.start.hour >= 14 } } })
    }

    @Test
    fun `hodina od uprostred casti dne vcetne presneho zacatku`() {
        val row = finder.grid(MONDAY, 1, strihDlouhe, emptyList()).single()
        assertEquals(LocalTime.of(10, 0), row.startingFrom(LocalTime.of(10, 0)).cells[0].first!!.start.toLocalTime())
        // Od 11:00 se 90 minut před obědem nevejde, políčko zůstane bez termínu.
        assertEquals(null, row.startingFrom(LocalTime.of(11, 0)).cells[0].first)
        assertEquals(row, row.startingFrom(null))
    }

    @Test
    fun `den, ktery skonci pred hodinou od, nema zadne policko`() {
        val row = finder.grid(MONDAY, 1, zastrih, emptyList()).single()
        assertTrue(row.startingFrom(LocalTime.of(18, 0)).cells.isEmpty())
    }

    @Test
    fun `nabidka hodin podle pracovni doby`() {
        val hours = startHourChoices(DayOfWeek.entries.flatMap { catalog.schedule.hoursFor(it) })
        assertEquals((8..20).map { LocalTime.of(it, 0) }, hours)
        assertTrue(startHourChoices(emptyList()).isEmpty())
    }

    @Test
    fun `zapsany termin se kontroluje proti pracovni dobe i ostatnim`() {
        val finder = SlotFinder(TestData.catalog)
        fun booking(h: Int, m: Int, min: Int) = Booking(TestData.at(TestData.MONDAY, h, m), listOf(TestData.work(min)))
        val other = booking(9, 30, 30)
        assertTrue(finder.isFree(booking(9, 0, 30), listOf(other), emptyList()))
        assertFalse(finder.isFree(booking(9, 0, 40), listOf(other), emptyList()))
        // Do oběda (12:00) se vejde jen přesně.
        assertTrue(finder.isFree(booking(11, 30, 30), listOf(other), emptyList()))
        assertFalse(finder.isFree(booking(11, 30, 35), listOf(other), emptyList()))
    }
}
