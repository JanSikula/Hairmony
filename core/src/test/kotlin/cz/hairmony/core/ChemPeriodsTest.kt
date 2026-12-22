package cz.hairmony.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class ChemPeriodsTest {
    private val monday = LocalDate.of(2026, 12, 28)

    @Test
    fun `tyden zacina pondelim`() {
        val p = ChemPaging(ChemPeriod.WEEK, monday.plusDays(3))
        assertEquals(monday, p.from(p.initialPage))
        assertEquals(monday.plusDays(7), p.until(p.initialPage))
    }

    @Test
    fun `mesice zacinaji zobrazenym tydnem a navazuji`() {
        val week = ChemPaging(ChemPeriod.WEEK, monday)
        val p = week.switchTo(ChemPeriod.MONTH_2, week.initialPage)
        assertEquals(monday, p.from(p.initialPage))
        assertEquals(LocalDate.of(2027, 2, 28), p.until(p.initialPage))
        assertEquals(p.until(p.initialPage), p.from(p.initialPage + 1))
        assertEquals(LocalDate.of(2026, 10, 28), p.from(p.initialPage - 1))
        val three = p.switchTo(ChemPeriod.MONTH_3, p.initialPage)
        assertEquals(LocalDate.of(2027, 3, 28), three.until(three.initialPage))
        // Zpět na týden: ten, ve kterém období začíná.
        val back = three.switchTo(ChemPeriod.WEEK, three.initialPage)
        assertEquals(monday, back.from(back.initialPage))
    }
}
