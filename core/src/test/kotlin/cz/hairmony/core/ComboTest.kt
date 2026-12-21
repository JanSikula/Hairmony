package cz.hairmony.core

import cz.hairmony.core.HairLength.SHORT
import kotlin.test.Test
import kotlin.test.assertEquals

class ComboTest {
    private val c = TestData.catalog
    private fun ids(vararg combos: Combo, choice: ComboChoice = ComboChoice()) =
        ComboBuilder.items(choice.copy(combos = combos.toSet()), c).map { it.serviceId }

    @Test
    fun trvalaStrihKomplet() {
        // Příklad ze zadání: trvalá + střih + komplet, každý úkon jen jednou.
        assertEquals(listOf("trvala", "myti", "strih", "foukana", RMS), ids(Combo.TRVALA, Combo.STRIH, Combo.KOMPLET))
    }

    @Test
    fun jednotlivaTlacitka() {
        assertEquals(listOf("dobarveni_odrostu", "myti", "foukana"), ids(Combo.BARVENI))
        assertEquals(listOf("melir_blond", "myti", "foukana", RMS), ids(Combo.MELIR))
        assertEquals(listOf("strih"), ids(Combo.STRIH))
        assertEquals(listOf("foukana", RMS), ids(Combo.FOUKANA))
        assertEquals(listOf("trvala", "myti", RMS), ids(Combo.TRVALA))
        assertEquals(listOf("myti", "foukana", RMS), ids(Combo.KOMPLET))
    }

    @Test
    fun melirSBarvenimJeBarevny() {
        val items = ComboBuilder.items(ComboChoice(setOf(Combo.BARVENI, Combo.MELIR)), c)
        assertEquals(listOf("dobarveni_odrostu", "melir_barevny", "myti", "foukana", RMS), items.map { it.serviceId })
        assertEquals(6, items.single { it.serviceId == "melir_barevny" }.quantity)
    }

    @Test
    fun varianty() {
        val ch = ComboChoice(colorVariant = ComboChoice.COLOR_FULL, melirVariant = ComboChoice.MELIR_TOUCHUP)
        assertEquals(listOf("barveni", "myti", "foukana"), ids(Combo.BARVENI, choice = ch))
        assertEquals(listOf("dobarveni_meliru", "myti", "foukana", RMS), ids(Combo.MELIR, choice = ch))
    }

    @Test
    fun nizkaNarocnostZkratiJenCas() {
        val items = ids(Combo.STRIH, Combo.KOMPLET).map { VisitItem(it) }
        val normal = PriceCalculator(c).calculate(items, SHORT)
        val low = PriceCalculator(c).calculate(items, SHORT, lowDemand = true)
        // Krátké: mytí 5, střih 20 → 15, foukaná 20 → 15, RMS 0.
        assertEquals(45, normal.totalMinutes)
        assertEquals(35, low.totalMinutes)
        assertEquals(normal.totalPrice, low.totalPrice)
    }

    @Test
    fun drivejsiUkonySeSlouci() {
        val old = listOf("myti", "maska", "foukana", "styling", "regenerace").map { VisitItem(it) }
        assertEquals(listOf("myti", RMS, "foukana"), c.normalize(old).map { it.serviceId })
        assertEquals("Regenerace / maska / styling", c.service("maska").name)
    }
}
