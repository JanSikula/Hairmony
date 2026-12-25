package cz.hairmony.core

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit.HOURS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EetSalesTest {
    private val t = Instant.parse("2027-01-15T10:00:00Z")

    private fun sale(uid: String = "a", amount: Long = 66000, at: Instant = t, order: Int = 1) = EetSale(
        uid = uid,
        environment = EetEnvironment.TEST,
        data = EetData("CZ00000019", "11", "1", EetRules.number(EetEnvironment.TEST, 2027, order), at, amount),
        label = "Střih komplet",
        appointmentUid = "termin",
    )

    private fun EetSale.sent(pok: String = "pok", at: Instant = t) = copy(pok = pok, acceptedAt = at, attempts = attempts + 1)

    @Test
    fun `upozorneni pred limitem 48 hodin`() {
        fun level(hours: Long, s: EetSale = sale()) = EetDeadline.level(s, t.plus(hours, HOURS))
        assertEquals(EetDeadline.Level.NONE, level(23))
        assertEquals(EetDeadline.Level.SOON, level(24))
        assertEquals(EetDeadline.Level.URGENT, level(42))
        assertEquals(EetDeadline.Level.URGENT, level(47))
        assertEquals(EetDeadline.Level.OVERDUE, level(48))
        assertEquals(EetDeadline.Level.NONE, level(100, sale().sent()))
        // Odmítnutou tržbu je potřeba řešit hned.
        assertEquals(EetDeadline.Level.SOON, level(0, sale().copy(errorCode = 4)))

        assertNull(EetDeadline.warning(listOf(sale(), sale().sent()), t.plus(1, HOURS)))
        val (worst, text) = EetDeadline.warning(listOf(sale(), sale("b", at = t.plus(20, HOURS))), t.plus(43, HOURS))!!
        assertEquals(EetDeadline.Level.URGENT, worst)
        assertTrue("tržby: 1." in text && "5 h" in text, text)
    }

    @Test
    fun `kdy se posila znovu`() {
        val now = t.plus(1, HOURS)
        assertTrue(EetDeadline.isDue(sale(), now))
        assertTrue(EetDeadline.isDue(sale().copy(attempts = 1, lastAttemptAt = now), now))
        assertFalse(EetDeadline.isDue(sale().sent(), now))
        val refused = sale().copy(attempts = 1, lastAttemptAt = now, errorCode = 4)
        assertFalse(EetDeadline.isDue(refused, now.plus(5, HOURS)))
        assertTrue(EetDeadline.isDue(refused, now.plus(6, HOURS)))
    }

    @Test
    fun `storno a zbyvajici castka`() {
        val s = sale()
        val part = sale("b", -16000, order = 2).copy(stornoOf = "a")
        assertEquals(50000, EetSales.remaining(s, listOf(s, part)))
        val rest = sale("c", -50000, order = 3).copy(stornoOf = "a")
        assertEquals(0, EetSales.paidFor("termin", EetEnvironment.TEST, listOf(s, part, rest)))
        assertEquals(0, EetSales.paidFor("termin", EetEnvironment.LIVE, listOf(s)))
    }

    @Test
    fun `spojeni nikdy nevrati odeslanou mezi neodeslane a nezalezi na poradi`() {
        val waiting = sale().copy(attempts = 3, lastAttemptAt = t, error = "bez internetu")
        val variants = listOf(
            sale(), waiting, waiting.copy(errorCode = 4), sale().sent("x", t), sale().sent("y", t), sale().sent("z", t.plusSeconds(5)),
        )
        variants.forEach { a ->
            variants.forEach { b ->
                val m = EetSales.merge(a, b)
                assertEquals(m, EetSales.merge(b, a))
                assertEquals(a.sent || b.sent, m.sent)
                assertEquals(m, EetSales.merge(m, a))
            }
        }
        assertEquals("x", EetSales.merge(sale().sent("z", t.plusSeconds(5)), sale().sent("x", t)).pok)
    }

    @Test
    fun `prehled za den a mesic`() {
        // 23:30 UTC posledního ledna je už 1. února v Praze.
        val list = listOf(
            sale(), sale("b", -6000, order = 2).copy(stornoOf = "a").sent(),
            sale("c", 10000, Instant.parse("2027-01-31T23:30:00Z"), 3),
        )
        val days = EetOverview.byDay(list, YearMonth.of(2027, 1))
        assertEquals(listOf(LocalDate.of(2027, 1, 15)), days.map { it.first })
        val total = days.single().second
        assertEquals(EetTotal(sales = 1, stornos = 1, income = 66000, returned = -6000, unsent = 1), total)
        assertEquals(60000, total.total)
        assertEquals(LocalDate.of(2027, 2, 1), EetOverview.byDay(list, YearMonth.of(2027, 2)).single().first)
    }

    @Test
    fun `export pro ucetni`() {
        val a = sale().copy(label = "=HYPERLINK(\"x\");střih").sent()
        val lines = EetOverview.csv(listOf(sale("b", -8160, order = 2).copy(stornoOf = "a"), a)).removePrefix("\uFEFF").trim().split("\r\n")
        assertEquals(4, lines.size)
        assertTrue(lines[1].startsWith("T2027-00001;15. 1. 2027;11:00;660,00;tržba;;\"'=HYPERLINK(\"\"x\"\");střih\";zaevidováno;pok;"), lines[1])
        assertTrue(lines[2].startsWith("T2027-00002;15. 1. 2027;11:00;-81,60;storno;T2027-00001;Střih komplet;NEODESLÁNO;"), lines[2])
        assertTrue(lines.drop(1).take(2).all { it.endsWith(";TEST") })
        assertEquals("Celkem;;;578,40", lines[3])
    }

    @Test
    fun `castky`() {
        assertEquals("1 250,50 Kč", Money.format(125050))
        assertEquals("−660 Kč", Money.format(-66000))
        assertEquals(8160, Money.parse(" 81,6 "))
        assertEquals(125000, Money.parse("1 250"))
        listOf("", "0", "-5", "1,234", "abc", "123456789").forEach { assertNull(Money.parse(it), it) }
    }

    @Test
    fun `uctenka`() {
        val header = ReceiptHeader("Zkušební Jana\nSalon <U & Z>\n", "Dlouhá 1\nPraha", "00000019")
        val test = Receipt.html(sale().sent(), header, null)
        assertTrue("NEPLATNÝ DOKLAD" in test)
        assertTrue("<h1>Zkušební Jana<br>Salon &lt;U &amp; Z&gt;</h1>" in test && "Dlouhá 1<br>Praha" in test && "660 Kč" in test && "Střih komplet" in test)
        val live = Receipt.html(sale().copy(environment = EetEnvironment.LIVE), header, null)
        assertFalse("NEPLATNÝ" in live)
    }

    @Test
    fun `ICO ma osm cislic a rodne cislo se odmitne`() {
        assertEquals(null, EetRules.icoError("00000019"))
        listOf("0000000019", "123", "CZ00000019").forEach { assertTrue(EetRules.icoError(it) != null) }
    }

    @Test
    fun `ostry provoz je vypnuty`() = assertFalse(EetEnvironment.LIVE_ALLOWED)
}
