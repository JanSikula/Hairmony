package cz.hairmony.core

import cz.hairmony.core.HairLength.LONG
import cz.hairmony.core.HairLength.MEDIUM
import cz.hairmony.core.HairLength.SHORT
import cz.hairmony.core.TestData.wait
import cz.hairmony.core.TestData.work
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PriceCalculatorTest {
    private val calc = PriceCalculator(TestData.catalog)

    private fun pkg(id: String, len: HairLength) = calc.calculate(calc.itemsForPackage(id), len)

    /** Ceny a časy balíčků podle ceníku platného od 1. 1. 2027 (cena, práce, působení). */
    @Test
    fun `balicky odpovidaji zadani`() {
        val expected = listOf(
            // Ceník v6: regenerace / maska / styling je jeden úkon, v balíčku jednou.
            Triple("foukana_komplet", SHORT, Triple(230, 25, 0)),
            Triple("foukana_komplet", MEDIUM, Triple(340, 30, 0)),
            Triple("foukana_komplet", LONG, Triple(490, 50, 0)),
            Triple("strih_komplet", SHORT, Triple(460, 45, 0)),
            Triple("strih_komplet", MEDIUM, Triple(630, 60, 0)),
            Triple("strih_komplet", LONG, Triple(860, 90, 0)),
            Triple("barveni_komplet", SHORT, Triple(580, 45, 30)),
            Triple("barveni_komplet", MEDIUM, Triple(740, 60, 30)),
            Triple("barveni_komplet", LONG, Triple(1070, 90, 30)),
            Triple("barveni_strih_komplet", SHORT, Triple(810, 65, 30)),
            Triple("barveni_strih_komplet", MEDIUM, Triple(1030, 90, 30)),
            Triple("barveni_strih_komplet", LONG, Triple(1440, 130, 30)),
            Triple("trvala_strih_komplet", SHORT, Triple(860, 85, 0)),
            Triple("trvala_strih_komplet", MEDIUM, Triple(1130, 110, 0)),
            Triple("trvala_strih_komplet", LONG, Triple(1480, 150, 0)),
        )
        for ((id, len, exp) in expected) {
            val plan = pkg(id, len)
            assertEquals(exp.first, plan.totalPrice, "cena $id $len")
            assertEquals(exp.second, plan.workMinutes, "práce $id $len")
            assertEquals(exp.third, plan.waitMinutes, "působení $id $len")
        }
    }

    @Test
    fun `barveni komplet ma pusobeni mezi praci`() {
        // barvení 20, působení 30, mytí 5 + foukaná 20 + regenerace / maska / styling 0
        assertEquals(listOf(work(20), wait(30), work(25)), pkg("barveni_komplet", SHORT).phases)
    }

    @Test
    fun `melir barevny se nasobi poctem alobalu a pusobeni se pocita jednou`() {
        val plan = calc.calculate(listOf(VisitItem("melir_barevny", quantity = 10)), MEDIUM)
        assertEquals(250, plan.totalPrice)
        assertEquals(30, plan.workMinutes)
        assertEquals(30, plan.waitMinutes)

        val twice = calc.calculate(
            listOf(VisitItem("melir_barevny", quantity = 4), VisitItem("melir_barevny", quantity = 2)),
            SHORT,
        )
        assertEquals(90, twice.totalPrice)
        assertEquals(30, twice.waitMinutes)
    }

    @Test
    fun `hodinova sazba podle minut`() {
        assertEquals(900, calc.calculate(listOf(VisitItem("spolecensky_uces", minutes = 90)), LONG).totalPrice)
        assertEquals(413, calc.calculate(listOf(VisitItem("zkouska_ucesu", minutes = 45)), SHORT).totalPrice)
        assertFailsWith<PricingException> {
            calc.calculate(listOf(VisitItem("spolecensky_uces")), LONG)
        }
    }

    @Test
    fun `ukon ktery se pro delku nedela vyhodi chybu`() {
        assertFailsWith<PricingException> { calc.calculate(listOf(VisitItem("balayage")), SHORT) }
        assertFailsWith<PricingException> { calc.calculate(listOf(VisitItem("prsty")), LONG) }
    }

    @Test
    fun `prazdny vyber vyhodi chybu`() {
        assertFailsWith<PricingException> { calc.calculate(emptyList(), SHORT) }
    }

    @Test
    fun `sousedni faze se slucuji a nulove vynechavaji`() {
        val plan = calc.calculate(
            listOf(VisitItem("myti"), VisitItem("maska"), VisitItem("strih"), VisitItem("styling")),
            SHORT,
        )
        assertEquals(listOf(work(25)), plan.phases)
        // maska a styling (dřívější úkony) se sloučí do jednoho: 60 + 10 + 230
        assertEquals(300, plan.totalPrice)
    }

    @Test
    fun `kodovani fazi`() {
        val phases = listOf(work(20), wait(30), work(25))
        assertEquals("W20,P30,W25", Phase.encode(phases))
        assertEquals(phases, Phase.decode("W20,P30,W25"))
    }

    @Test
    fun `formatovani`() {
        assertEquals("1 h 37 min", formatMinutes(97))
        assertEquals("45 min", formatMinutes(45))
        assertEquals("2 h", formatMinutes(120))
        assertEquals("1 280 Kč", formatPrice(1280))
        assertEquals("80 Kč", formatPrice(80))
    }

    @Test
    fun `barveni a melir za sebou maji zkracenou praci a jedno pusobeni`() {
        // Příklad 1 (krátké): barvení 20 + 30 působení, melír blond 30 + 40 → (20 + 30) × 0,7 = 35, působení 40.
        val plan = calc.calculate(listOf(VisitItem("barveni"), VisitItem("melir_blond")), SHORT)
        assertEquals(listOf(work(35), wait(30)), plan.phases)
    }

    @Test
    fun `barevny melir ve sledu bez koeficientu`() {
        // Příklad 2 (krátké): + melír barevný 5 alobalů × 3 min → 35 + 15 = 50, působení jednou 40.
        val plan = calc.calculate(
            listOf(VisitItem("barveni"), VisitItem("melir_barevny", quantity = 5), VisitItem("melir_blond")),
            SHORT,
        )
        assertEquals(listOf(work(50), wait(30)), plan.phases)
    }

    @Test
    fun `barveni s barevnym melirem bez koeficientu jen jedno pusobeni`() {
        val plan = calc.calculate(listOf(VisitItem("barveni"), VisitItem("melir_barevny", quantity = 2)), SHORT)
        assertEquals(listOf(work(26), wait(30)), plan.phases)
    }

    @Test
    fun `poradi ukonu jako v balicku`() {
        val c = TestData.catalog
        val excel = listOf("myti", "strih", "foukana", "barveni", "maska", "styling").map { VisitItem(it) }
        assertEquals(c.packageById("barveni_strih_komplet")!!.serviceIds, ItemsOrder.sort(excel, c).map { it.serviceId })
        val other = listOf(VisitItem("strih"), VisitItem("myti"), VisitItem("melir_barevny", 3), VisitItem("barveni"))
        assertEquals(listOf("barveni", "melir_barevny", "myti", "strih"), ItemsOrder.sort(other, c).map { it.serviceId })
    }

    @Test
    fun `nove balicky`() {
        val c = TestData.catalog
        assertEquals(listOf("strih"), c.packageById("strih_pansky")!!.serviceIds)
        assertEquals(listOf("barveni", "melir_blond", "myti", "strih", "foukana", RMS), c.packageById("barveni_melir_strih_komplet")!!.serviceIds)
        assertEquals(listOf("melir_blond", "myti", "strih", "foukana", RMS), c.packageById("melir_strih_komplet")!!.serviceIds)
    }
}
