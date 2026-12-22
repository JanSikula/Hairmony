package cz.hairmony.core

import cz.hairmony.core.TestData.MONDAY
import cz.hairmony.core.TestData.at
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WeeksTest {
    @Test
    fun `tyden od pondeli do nedele`() {
        val page = Weeks.pageOf(MONDAY.plusDays(6))
        assertEquals(Weeks.pageOf(MONDAY), page)
        assertEquals(page + 1, Weeks.pageOf(MONDAY.plusDays(7)))
        assertEquals(MONDAY, Weeks.mondayOf(page))
        assertEquals((0L..6L).map { MONDAY.plusDays(it) }, Weeks.days(page))
    }

    @Test
    fun `tyden pres konec roku`() {
        assertEquals(LocalDate.of(2026, 12, 28), Weeks.mondayOf(Weeks.pageOf(LocalDate.of(2027, 1, 1))))
    }

    @Test
    fun `udalost pres vic dnu se rozdeli`() {
        val p = DayPieces.split(at(MONDAY, 15), at(MONDAY.plusDays(2), 18))
        assertEquals(listOf(false, true, false), p.map { it.allDay })
        assertEquals(at(MONDAY.plusDays(2), 0), p.last().start)
        assertEquals(1, DayPieces.split(at(MONDAY, 9), at(MONDAY, 10)).size)
        val allDay = DayPieces.split(at(MONDAY, 0), at(MONDAY.plusDays(1), 0))
        assertTrue(allDay.single().allDay)
        assertFalse(DayPieces.split(at(MONDAY, 9), at(MONDAY, 9)).single().allDay)
    }

    @Test
    fun `prekryvajici se udalosti jsou vedle sebe`() {
        fun i(a: Int, b: Int) = Interval(at(MONDAY, a), at(MONDAY, b))
        assertEquals(listOf(0, 1, 0), Lanes.assign(listOf(i(8, 10), i(9, 12), i(10, 11))))
    }
}
