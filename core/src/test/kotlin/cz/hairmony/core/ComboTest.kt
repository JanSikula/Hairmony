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

    private fun detect(vararg ids: String) = ComboBuilder.detect(ids.map { VisitItem(it) }, c)
    private fun ComboSelection.items() = ComboBuilder.items(choice, c).filter { it.serviceId !in removed } + extras

    @Test
    fun ulozenyTerminRozsvitiTlacitka() {
        // Všechny kombinace tlačítek: po uložení a načtení jsou úkony stejné a nic nezbude s košem navíc.
        val all = Combo.entries
        for (mask in 1 until (1 shl all.size)) {
            val combos = all.filterIndexed { i, _ -> mask shr i and 1 == 1 }.toSet()
            val items = ComboBuilder.items(ComboChoice(combos), c)
            val d = ComboBuilder.detect(items, c)
            assertEquals(items, ComboBuilder.items(d.choice, c), "$combos")
            assertEquals(emptyList(), d.extras, "$combos")
            val main = setOf(Combo.BARVENI, Combo.MELIR, Combo.STRIH, Combo.TRVALA)
            assertEquals(combos intersect main, d.choice.combos intersect main)
        }
        assertEquals(setOf(Combo.STRIH, Combo.KOMPLET), detect("strih", "myti", "foukana", RMS).choice.combos)
    }

    @Test
    fun balickyMajiHlavniUkonyNaTlacitkach() {
        val main = setOf("barveni", "dobarveni_odrostu", "melir_blond", "dobarveni_meliru", "melir_barevny", "strih", "trvala")
        c.packages.forEach { p ->
            val items = p.serviceIds.map { VisitItem(it) }
            val d = ComboBuilder.detect(items, c)
            assertEquals(items.toSet(), d.items().toSet(), p.name)
            assertEquals(emptyList(), d.extras.filter { it.serviceId in main }, p.name)
        }
    }

    @Test
    fun chybejiciAUpraveneUkonyZustanou() {
        // Barvení bez foukané: tlačítko svítí, foukaná se nepřidá.
        val color = detect("dobarveni_odrostu", "myti")
        assertEquals(setOf(Combo.BARVENI), color.choice.combos)
        assertEquals(setOf("foukana"), color.removed)
        // Barvení s melírem blond, který tlačítka sama nenabídnou.
        val mixed = detect("barveni", "melir_blond", "myti", "foukana", RMS)
        assertEquals("melir_blond", mixed.choice.melir)
        assertEquals(emptyList(), mixed.extras)
        // Dva střihy a jiný počet alobalů.
        val items = listOf(VisitItem("strih", 2), VisitItem("melir_barevny", 9), VisitItem("dobarveni_odrostu"), VisitItem("myti", 2), VisitItem("foukana"))
        val d = ComboBuilder.detect(items, c)
        assertEquals(items.toSet(), d.items().toSet())
        assertEquals(9, d.choice.foils)
        assertEquals(setOf(VisitItem("strih", 2), VisitItem("myti", 2)), d.extras.toSet())
    }
}
