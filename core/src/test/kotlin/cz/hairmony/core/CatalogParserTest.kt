package cz.hairmony.core

import java.time.DayOfWeek
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogParserTest {
    private val c = TestData.catalog

    @Test
    fun `nacte vsechny ukony a balicky`() {
        assertEquals(19, c.services.size)
        assertEquals(5, c.packages.size)
    }

    @Test
    fun `nedostupny ukon pro delku vlasu je null`() {
        val difuzer = c.service("difuzer")
        assertNull(difuzer.priceByLength[HairLength.SHORT])
        assertFalse(difuzer.isAvailableFor(HairLength.SHORT))
        assertTrue(difuzer.isAvailableFor(HairLength.LONG))
    }

    @Test
    fun `jedna cena pro vsechny delky`() {
        val zastrih = c.service("zastrih")
        HairLength.entries.forEach {
            assertEquals(80, zastrih.priceByLength[it])
            assertEquals(10, zastrih.workMinByLength[it])
        }
    }

    @Test
    fun `hodinova sazba`() {
        val uces = c.service("spolecensky_uces")
        assertEquals(PriceType.HOURLY, uces.priceType)
        assertEquals(480, uces.hourlyRate)
    }

    @Test
    fun `pracovni doba a casti dne`() {
        val s = c.schedule
        assertEquals(2, s.hoursFor(DayOfWeek.MONDAY).size)
        assertEquals(LocalTime.of(12, 0), s.hoursFor(DayOfWeek.MONDAY)[0].to)
        assertEquals(listOf("Odpoledne", "Večer"), s.partsFor(DayOfWeek.THURSDAY).map { it.name })
        assertFalse(s.isWorkingDay(DayOfWeek.SATURDAY))
        assertFalse(s.isWorkingDay(DayOfWeek.SUNDAY))
    }

    @Test
    fun `pravidla`() {
        assertEquals(2, c.rules.maxConcurrentClients)
        assertEquals(15, c.rules.slotStepMin)
        assertEquals(LocalTime.of(16, 0), c.rules.reminderTime)
        assertTrue(c.rules.onlyMobileNumbers)
    }
}
