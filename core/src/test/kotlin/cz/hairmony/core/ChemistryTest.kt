package cz.hairmony.core

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChemistryTest {
    private fun at(d: Int, h: Int = 9) = LocalDateTime.of(2027, 1, d, h, 0)

    @Test
    fun druhChemiePodleUkonu() {
        assertEquals(listOf(ChemType.BARVA, ChemType.MELIR), ChemType.forServices(listOf("melir_blond", "myti", "barveni", "strih")))
        assertEquals(listOf(ChemType.TRVALA), ChemType.forServices(listOf("trvala", "strih")))
        assertEquals(emptyList(), ChemType.forServices(listOf("strih", "foukana")))
    }

    @Test
    fun naposledyPouzitaChemieASoucty() {
        val history = listOf(
            ChemVisit("+420777000111", at(1).minusMonths(3), listOf(ChemRow("6/0", 40.0, ChemType.BARVA, oxidantPct = 6.0, oxidantG = 60.0))),
            // Novější barvení Aleny: platí toto.
            ChemVisit(
                "+420777000111", at(1).minusMonths(1),
                listOf(
                    ChemRow("6/00", 20.0, ChemType.BARVA, oxidantPct = 6.0, oxidantG = 30.0),
                    ChemRow("6/71", 20.0, ChemType.BARVA, oxidantPct = 6.0, oxidantG = 30.0),
                    ChemRow("blond", 30.0, ChemType.MELIR, oxidantPct = 9.0, oxidantG = 60.0),
                ),
            ),
            ChemVisit("+420777000222", at(1).minusMonths(2), listOf(ChemRow("6/00", 30.0, ChemType.BARVA, oxidantPct = 6.0, oxidantG = 45.0))),
            // Chemie zapsaná až po plánovaném termínu se nepoužije.
            ChemVisit("+420777000222", at(20), listOf(ChemRow("9/0", 50.0, ChemType.BARVA))),
        )
        val planned = listOf(
            PlannedVisit("+420777000111", "Alena", at(4), listOf("barveni", "strih"), "Barvení, střih"),
            PlannedVisit("+420777000222", "Jana", at(5), listOf("barveni"), "Barvení"),
            PlannedVisit("+420777000333", "Eva", at(6), listOf("trvala"), "Trvalá"),
            PlannedVisit("+420777000444", "Petra", at(6), listOf("strih"), "Střih"),
        )
        val plan = ChemistryPlanner.plan(planned, history)
        assertEquals(3, plan.lines.size) // střih chemii nepotřebuje
        val alena = plan.lines.first()
        assertEquals(ChemType.BARVA, alena.type)
        assertEquals(LocalDate.of(2026, 12, 1), alena.lastUsed)
        assertEquals(listOf("6/00", "6/71"), alena.rows.map { it.code }) // melír se k barvení nepočítá
        val t600 = plan.totals.single { it.code == "6/00" }
        assertEquals(50.0, t600.amountG)
        assertEquals(2, t600.clients)
        assertEquals(listOf("6/00", "6/71"), plan.totals.map { it.code })
        assertEquals(listOf(OxidantTotal(6.0, 105.0)), plan.oxidants)
        assertEquals(listOf("Eva"), plan.missing.map { it.visit.clientName })
    }

    @Test
    fun recepturaSeSpolecnymMnozstvim() {
        val d = RecipeParser.parse("Barva 6/00+6/71 40g + 60g 6%\nkonce 7/71 4g + 8g 1,5%")
        assertTrue(d.complete)
        assertEquals(listOf("6/00", "6/71", "7/71"), d.rows.map { it.code })
        assertEquals(listOf(20.0, 20.0, 4.0), d.rows.map { it.amountG })
        assertEquals(listOf(6.0, 6.0, 1.5), d.rows.map { it.oxidantPct })
        assertEquals(listOf(30.0, 30.0, 8.0), d.rows.map { it.oxidantG })
        assertTrue(d.rows.all { it.type == ChemType.BARVA })
    }

    @Test
    fun recepturaSMnozstvimUKazdehoOdstinu() {
        val d = RecipeParser.parse("6/0 20g + 6/71 20g + 6% 60g")
        assertEquals(listOf(20.0, 20.0), d.rows.map { it.amountG })
        assertEquals(listOf(30.0, 30.0), d.rows.map { it.oxidantG })
        assertEquals(6.0, d.rows[0].oxidantPct)
    }

    @Test
    fun desetinnyOdstinAMelir() {
        val d = RecipeParser.parse("7,5/00 30g + 6%45g\nmelír carbon 15g s 6% 30g")
        assertEquals("7.5/00", d.rows[0].code)
        assertEquals(ChemType.MELIR, d.rows[1].type)
        assertEquals(15.0, d.rows[1].amountG)
        assertEquals(30.0, d.rows[1].oxidantG)
        assertFalse(d.complete) // u melíru chybí kód
    }

    @Test
    fun bezMnozstviJeNeuplne() {
        val d = RecipeParser.parse("7/34+7/0")
        assertEquals(2, d.rows.size)
        assertFalse(d.complete)
        assertTrue(RecipeParser.parse("dobarvení pár pramenů").rows.isEmpty())
    }

    @Test
    fun dveSmesiNaJednomRadku() {
        val d = RecipeParser.parse("K hlavě AE 9/0+9/32 30g + 45g 3% konce 10/0+ 10/32 5g s 1, 5% 10g")
        assertEquals(listOf(15.0, 15.0, 2.5, 2.5), d.rows.map { it.amountG })
        assertEquals(listOf(3.0, 3.0, 1.5, 1.5), d.rows.map { it.oxidantPct }) // „1, 5%“ i s mezerou
        assertEquals(listOf(22.5, 22.5, 5.0, 5.0), d.rows.map { it.oxidantG })
    }

    @Test
    fun starsiZapisSTeckou() {
        val d = RecipeParser.parse("Ae 10.00 +10.7 40g + 6% 60g\n15.10. dobarvení s 1.5%")
        assertEquals(listOf("10/00", "10/7"), d.rows.map { it.code })
        assertEquals(listOf(20.0, 20.0), d.rows.map { it.amountG })
    }

    @Test
    fun `stejna osoba podle jmena i telefonu`() {
        assertTrue(ChemKeys.samePerson("+420 600 000 001", "Nováková Jana", "600000001", "novakova jana"))
        assertTrue(ChemKeys.samePerson("", "Nováková Jana", "", " Nováková Jana"))
        // Rodina se stejným číslem a jmenovkyně bez telefonu jsou někdo jiný.
        assertFalse(ChemKeys.samePerson("600000001", "Novák Jan", "600000001", "Nováková Jana"))
        assertFalse(ChemKeys.samePerson("600000001", "Nováková Jana", "", "Nováková Jana"))
        assertFalse(ChemKeys.samePerson("600000001", "Nováková Jana", "600000002", "Nováková Jana"))
    }
}
