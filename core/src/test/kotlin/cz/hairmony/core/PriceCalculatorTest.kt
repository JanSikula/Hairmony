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

    /** Ceny a časy balíčků podle tabulky v zadání (cena, práce, působení). */
    @Test
    fun `balicky odpovidaji zadani`() {
        val expected = listOf(
            Triple("foukana_komplet", SHORT, Triple(210, 25, 0)),
            Triple("foukana_komplet", MEDIUM, Triple(320, 37, 0)),
            Triple("foukana_komplet", LONG, Triple(460, 55, 0)),
            Triple("strih_komplet", SHORT, Triple(400, 45, 0)),
            Triple("strih_komplet", MEDIUM, Triple(550, 67, 0)),
            Triple("strih_komplet", LONG, Triple(750, 100, 0)),
            Triple("barveni_komplet", SHORT, Triple(510, 45, 30)),
            Triple("barveni_komplet", MEDIUM, Triple(660, 67, 30)),
            Triple("barveni_komplet", LONG, Triple(960, 100, 30)),
            Triple("barveni_strih_komplet", SHORT, Triple(710, 65, 30)),
            Triple("barveni_strih_komplet", MEDIUM, Triple(910, 97, 30)),
            Triple("barveni_strih_komplet", LONG, Triple(1280, 145, 30)),
            Triple("trvala_strih_komplet", SHORT, Triple(730, 85, 0)),
            Triple("trvala_strih_komplet", MEDIUM, Triple(970, 117, 0)),
            Triple("trvala_strih_komplet", LONG, Triple(1280, 160, 0)),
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
        // barvení 20, působení 30, mytí 5 + maska 0 + foukaná 20 + styling 0
        assertEquals(listOf(work(20), wait(30), work(25)), pkg("barveni_komplet", SHORT).phases)
    }

    @Test
    fun `melir barevny se nasobi poctem alobalu a pusobeni se pocita jednou`() {
        val plan = calc.calculate(listOf(VisitItem("melir_barevny", quantity = 10)), MEDIUM)
        assertEquals(400, plan.totalPrice)
        assertEquals(30, plan.workMinutes)
        assertEquals(40, plan.waitMinutes)

        val twice = calc.calculate(
            listOf(VisitItem("melir_barevny", quantity = 4), VisitItem("melir_barevny", quantity = 2)),
            SHORT,
        )
        assertEquals(180, twice.totalPrice)
        assertEquals(40, twice.waitMinutes)
    }

    @Test
    fun `hodinova sazba podle minut`() {
        assertEquals(720, calc.calculate(listOf(VisitItem("spolecensky_uces", minutes = 90)), LONG).totalPrice)
        assertEquals(338, calc.calculate(listOf(VisitItem("zkouska_ucesu", minutes = 45)), SHORT).totalPrice)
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
        assertEquals(270, plan.totalPrice)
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
}
