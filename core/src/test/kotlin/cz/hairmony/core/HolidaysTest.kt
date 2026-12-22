package cz.hairmony.core

import cz.hairmony.core.TestData.at
import cz.hairmony.core.TestData.work
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HolidaysTest {
    private val christmasEve = LocalDate.of(2026, 12, 24)
    private val holidays = CzechHolidays.of(2026..2027)
    private val hour = listOf(work(60))

    @Test
    fun `velikonoce`() {
        assertEquals(LocalDate.of(2024, 3, 31), CzechHolidays.easterSunday(2024))
        assertEquals(LocalDate.of(2025, 4, 20), CzechHolidays.easterSunday(2025))
        assertEquals(LocalDate.of(2026, 4, 5), CzechHolidays.easterSunday(2026))
        assertEquals(LocalDate.of(2027, 3, 28), CzechHolidays.easterSunday(2027))
        assertEquals(LocalDate.of(2038, 4, 25), CzechHolidays.easterSunday(2038))
    }

    @Test
    fun `trinact svatku v roce`() {
        val y = CzechHolidays.of(2027)
        assertEquals(13, y.size)
        assertEquals("Velký pátek", y[LocalDate.of(2027, 3, 26)])
        assertEquals("Velikonoční pondělí", y[LocalDate.of(2027, 3, 29)])
        assertEquals(26, holidays.size)
    }

    @Test
    fun `o svatku se termin nenabidne`() {
        // Čtvrtek 24. a pátek 25. 12. jsou svátky, další pracovní den je pondělí 28. 12.
        val f = SlotFinder(TestData.catalog, holidays = holidays)
        assertTrue(f.slotsForDay(christmasEve, hour, emptyList()).isEmpty())
        assertEquals(LocalDate.of(2026, 12, 28), f.nearest(at(christmasEve, 6), 1, hour, emptyList()).single().start.toLocalDate())
    }

    @Test
    fun `svatek jde vyjimkou otevrit`() {
        val open = listOf(TimeRange(LocalTime.of(8, 0), LocalTime.of(11, 0)))
        val s = DaySchedule(TestData.catalog.schedule, mapOf(christmasEve to open), holidays)
        assertEquals(open, s.hoursFor(christmasEve))
        assertEquals(emptyList(), s.usualHours(christmasEve))
        assertEquals("Štědrý den", s.holiday(christmasEve))
        val slots = SlotFinder(TestData.catalog, mapOf(christmasEve to open), holidays).slotsForDay(christmasEve, hour, emptyList())
        assertEquals(LocalTime.of(8, 0), slots.first().start.toLocalTime())
    }

    @Test
    fun `kalendar svatku od Googlu`() {
        assertTrue(GoogleHolidays.isCzechCalendar("cs.czech#holiday@group.v.calendar.google.com"))
        assertTrue(GoogleHolidays.isCzechCalendar("cs.czech.official#holiday@group.v.calendar.google.com"))
        assertFalse(GoogleHolidays.isCzechCalendar("sk.slovak#holiday@group.v.calendar.google.com"))
        assertFalse(GoogleHolidays.isCzechCalendar("czech@example.com"))
        assertFalse(GoogleHolidays.isCzechCalendar(null))
        assertTrue(GoogleHolidays.isDayOff("Státní svátek"))
        assertTrue(GoogleHolidays.isDayOff("Public holiday\n"))
        assertFalse(GoogleHolidays.isDayOff("Observance\nTo hide observances, go to Google Calendar Settings"))
        assertFalse(GoogleHolidays.isDayOff(""))
    }
}
