package cz.hairmony.core

import java.io.ByteArrayInputStream
import java.time.LocalDateTime
import java.time.YearMonth
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StatisticsTest {
    private val catalog = TestData.catalog
    private val now = LocalDateTime.of(2027, 2, 10, 12, 0)

    private fun visit(
        client: String, date: String, time: String, min: Int, vararg ids: String, work: Int? = min,
    ) = StatVisit(client, LocalDateTime.parse("${date}T$time"), min, work, ids.toList())

    private fun stats(vararg v: StatVisit) = Statistics(v.toList(), catalog, now)

    @Test
    fun `klient v pusobeni jineho se do hodin pocita jednou`() {
        val s = stats(
            visit("a", "2027-01-05", "08:00", 120, "barveni", work = 90),
            visit("b", "2027-01-05", "08:30", 30, "strih"),
            visit("c", "2027-01-05", "09:45", 30, "strih"),
            visit("a", "2027-01-20", "08:00", 60, "strih"),
        )
        val t = s.month(YearMonth.of(2027, 1))
        assertEquals(120 + 15 + 60, t.minutes)
        assertEquals(90 + 30 + 30 + 60, t.workMinutes)
        assertEquals(4, t.visits)
        assertEquals(3, t.clients)
    }

    @Test
    fun `objednane terminy jsou zvlast a rok secte jen sve mesice`() {
        val s = stats(
            visit("a", "2026-12-31", "10:00", 30, "strih"),
            visit("a", "2027-01-01", "10:00", 40, "strih"),
            visit("a", "2027-02-10", "12:00", 50, "strih"),
            visit("a", "2027-02-10", "12:01", 60, "strih"),
            visit("a", "2027-03-01", "10:00", 70, "strih"),
        )
        assertEquals(30, s.year(2026).minutes)
        assertEquals(90, s.year(2027).minutes)
        assertEquals(50, s.month(YearMonth.of(2027, 2)).minutes)
        assertEquals(60, s.plannedMonth(YearMonth.of(2027, 2)).minutes)
        assertEquals(2, s.plannedYear(2027).visits)
        assertEquals(YearMonth.of(2026, 12), s.firstMonth)
        assertEquals(listOf(12), s.months(2026).map { it.monthValue })
        assertEquals(listOf(1, 2), s.months(2027).map { it.monthValue })
        assertEquals(listOf(2026, 2027), s.years)
    }

    @Test
    fun `ukony se scitaji do druhu a drivejsi ID se prevedou`() {
        val s = stats(
            visit("a", "2027-01-05", "08:00", 60, "dobarveni_odrostu", "maska", "strih"),
            visit("b", "2027-01-06", "08:00", 60, "barveni", "strih", "strih"),
            visit("c", "2027-01-07", "08:00", 60, "vlastni_neznamy"),
        )
        val g = s.groups(s.year(2027))
        assertEquals(
            listOf(ServiceGroup.CUT to 3, ServiceGroup.COLOR to 2, ServiceGroup.WASH to 1, ServiceGroup.OTHER to 1),
            g.map { it.group to it.count },
        )
        assertEquals(setOf("barveni", "dobarveni_odrostu"), g[1].services.map { it.id }.toSet())
        assertEquals(RMS, g[2].services.single().id)
    }

    @Test
    fun `kazdy ukon z ceniku ma svuj druh`() {
        assertEquals(emptyList(), catalog.services.filter { ServiceGroup.of(it.id) == ServiceGroup.OTHER }.map { it.id })
    }

    @Test
    fun `prace ze stareho kalendare je znama jen bez pusobeni`() {
        assertEquals(null, Statistics.workOfOldVisit(120, listOf("barveni", "strih"), catalog))
        assertEquals(30, Statistics.workOfOldVisit(30, listOf("strih"), catalog))
        val s = stats(
            visit("a", "2026-12-05", "08:00", 30, "strih"),
            visit("a", "2027-01-05", "08:00", 30, "strih"),
            visit("b", "2027-01-06", "08:00", 120, "barveni", work = null),
        )
        assertEquals(30, s.year(2026).workMinutes)
        assertEquals(null, s.year(2027).workMinutes)
    }

    @Test
    fun `bez dat je jen soucasny mesic`() {
        val s = stats()
        assertTrue(s.isEmpty)
        assertEquals(YearMonth.of(2027, 2), s.firstMonth)
        assertEquals(0, s.year(2027).minutes)
        assertTrue(s.groups(s.year(2027)).isEmpty())
    }

    @Test
    fun `sesit ma mesice, ukony a roky`() {
        val s = stats(
            visit("a", "2026-11-05", "08:00", 120, "barveni", work = null),
            visit("a", "2027-01-05", "08:00", 90, "strih"),
            visit("a", "2027-02-05", "08:00", 30, "strih", "foukana"),
        )
        val (months, services, years) = StatisticsExport.sheets(s, 2027)
        fun Sheet.row(first: String) = rows.first { (it.firstOrNull() as? Cell.Text)?.value == first }
        assertEquals(listOf("Měsíce 2027", "Úkony 2027", "Roky"), listOf(months.name, services.name, years.name))
        assertEquals(Cell.Decimal(1.5), months.row("leden")[1])
        assertEquals(Cell.Decimal(2.0, bold = true), months.row("Celkem")[1])
        // Dvě návštěvy téhož klienta.
        assertEquals(listOf(Cell.Whole(2, true), Cell.Whole(1, true)), months.row("Celkem").subList(3, 5))
        assertEquals(listOf(Cell.Whole(1), Cell.Whole(1), Cell.Whole(2, true)), services.row("Střih").drop(2))
        assertEquals(Cell.Decimal(2.0), years.row("2026")[1])
        assertEquals(Cell.Text(""), years.row("2026")[2])
        fun Sheet.explainsGap() = rows.any { r -> r.any { it is Cell.Text && "starého kalendáře" in it.value } }
        assertFalse(months.explainsGap())
        assertTrue(years.explainsGap())
    }

    @Test
    fun `sesit je platny zip s XML a znaky se osetri`() {
        val bytes = Xlsx.write(listOf(Sheet("A & B", listOf(10), listOf(listOf(Cell.Text("<Úkon> \"x\" & y"), Cell.Decimal(1.5))))))
        val files = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.forEach { files[it.name] = zip.readBytes() }
        }
        val xml = files.mapValues { (_, b) -> DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(ByteArrayInputStream(b)) }
        assertEquals("<Úkon> \"x\" & y", xml.getValue("xl/worksheets/sheet1.xml").getElementsByTagName("t").item(0).textContent)
        assertEquals("1.5", xml.getValue("xl/worksheets/sheet1.xml").getElementsByTagName("v").item(0).textContent)
        assertTrue("[Content_Types].xml" in files && "xl/styles.xml" in files)
    }

    @Test
    fun `oznaceni sloupcu`() {
        assertEquals(listOf("A", "Z", "AA", "AZ", "BA"), listOf(0, 25, 26, 51, 52).map(Xlsx::column))
    }
}
