package cz.hairmony.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodeMigrationTest {
    private val catalog = TestData.catalog
    private val calc = PriceCalculator(catalog)
    private fun ids(code: String) = CodeMigration.services(code, catalog)!!.items.map { it.serviceId }

    @Test
    fun balicky() {
        assertEquals("strih_komplet", CodeMigration.services("S", catalog)!!.packageId)
        assertEquals("barveni_strih_komplet", CodeMigration.services("BS", catalog)!!.packageId)
        assertEquals("barveni_komplet", CodeMigration.services("B", catalog)!!.packageId)
        assertEquals("trvala_strih_komplet", CodeMigration.services("TS", catalog)!!.packageId)
        assertEquals("foukana_komplet", CodeMigration.services("F", catalog)!!.packageId)
    }

    @Test
    fun skladaniBezBalicku() {
        // BMS a MS mají vlastní balíček (strih před maskou).
        assertEquals(listOf("barveni", "melir_blond", "myti", "strih", "maska", "foukana", "styling"), ids("BMS"))
        assertEquals(listOf("melir_blond", "myti", "strih", "maska", "foukana", "styling"), ids("MS"))
        assertEquals(listOf("trvala", "myti", "maska", "strih", "vodova", "styling"), ids("TSV"))
        assertEquals(listOf("barveni", "myti", "maska", "foukana", "styling"), ids("P"))
    }

    @Test
    fun viceLidi() {
        assertEquals(listOf("myti", "strih", "foukana", "styling", "myti", "strih", "foukana"), ids("SS"))
        assertEquals(2, ids("BSS").count { it == "strih" })
    }

    @Test
    fun ucesHodinovy() {
        val items = CodeMigration.services("U", catalog)!!.items
        assertEquals(VisitItem("spolecensky_uces", minutes = 60), items.single())
    }

    @Test
    fun vsechnyZkratkyJdeSpocitat() {
        listOf("S", "BS", "BMS", "MS", "SS", "F", "B", "M", "TSV", "V", "SSS", "U", "TSF", "MBS", "SV", "P", "SF", "BM", "PS", "TS", "FŽ")
            .forEach { code ->
                val plan = calc.calculate(CodeMigration.services(code, catalog)!!.items, HairLength.MEDIUM)
                assertTrue(plan.totalMinutes > 0, code)
            }
    }

    @Test
    fun neznamaZkratka() {
        assertNull(CodeMigration.services("UZV", catalog))
    }

    @Test
    fun popisUkonu() {
        val c = TestData.catalog
        assertEquals("Střih komplet", ItemsLabel.of(listOf("myti", "strih", "foukana", "styling").map { VisitItem(it) }, c))
        val other = ItemsLabel.of(listOf(VisitItem("strih", 2), VisitItem("myti")), c)
        assertEquals("${c.service("strih").name} ×2, ${c.service("myti").name}", other)
    }
}
