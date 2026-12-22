package cz.hairmony.core

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KartotekaFileTest {
    private val sample = """
        {
          "format": "hairmony-kartoteka",
          "verze": 1,
          "klientky": [
            {"id": 1, "jmeno": "Alena Nováková", "telefon": "+420777000111", "poznamka": "7/4/2025 barva 6/0",
             "zaznamy": [{"datum": "2025-04-07", "dalsi_data": ["2025-05-07"], "text": "barva 6/0"}]},
            {"id": 2, "jmeno": "Jana Svobodová", "telefon": "", "poznamka": "", "zaznamy": []}
          ],
          "navstevy": [
            {"klientka": 1, "zacatek": "2025-04-07T08:00", "delka_min": 120, "zkratka": "BS",
             "ukony": ["barveni", "strih"], "popis": "Barvení, střih", "zaznam_v_kalendari": "BS Nováková A",
             "receptura": "barva 6/0"},
            {"klientka": 2, "zacatek": "2027-01-04T09:30", "delka_min": 60, "zkratka": "S",
             "ukony": ["strih"], "popis": "Střih", "zaznam_v_kalendari": "S Svobodová", "receptura": null,
             "narocnost": "krátké", "nizka_narocnost": true, "polozky": [{"id": "myti", "pocet": 1}, {"id": "strih", "pocet": 2}, {"id": "spolecensky_uces", "pocet": 1, "min": 60}]},
            {"klientka": 1, "zacatek": "2025-06-02T08:00", "delka_min": 90, "zkratka": "B",
             "ukony": ["barveni"], "popis": "Barvení", "zaznam_v_kalendari": "B Nováková A", "receptura": null,
             "chemie": [
               {"barva": "6/00", "mnozstvi": 20, "chemie": "barva", "oxidant_pct": 6, "oxidant_g": 30},
               {"barva": "6/71", "mnozstvi": "20", "cas_min": 35, "chemie": "barva", "oxidant_pct": "6", "oxidant_g": null, "poznamka": "na 2x"}
             ]}
          ]
        }
    """.trimIndent()

    @Test
    fun poznaSoubor() {
        assertTrue(KartotekaFile.matches("\uFEFF" + sample))
        assertFalse(KartotekaFile.matches("BEGIN:VCALENDAR"))
        assertFalse(KartotekaFile.matches("First Name,Middle Name"))
    }

    @Test
    fun nactePoznamkyANavstevy() {
        val h = KartotekaFile.parse(sample)
        assertEquals(listOf("Alena Nováková", "Jana Svobodová"), h.clients.map { it.name })
        val alena = h.clients[0]
        assertEquals(listOf(LocalDate.of(2025, 4, 7), LocalDate.of(2025, 5, 7)), alena.entries.single().dates)
        assertEquals(3, h.visits.size)
        val v = h.visits[0]
        assertEquals(alena.key, v.clientKey)
        assertEquals(LocalDateTime.of(2025, 4, 7, 8, 0), v.start)
        assertEquals(listOf("barveni", "strih"), v.serviceIds)
        assertEquals("barva 6/0", v.recipe)
        assertNull(h.visits[1].recipe)
        assertEquals(h.clients[1].key, h.visits[1].clientKey)
        assertEquals(1, h.report.recipesMatchedToVisit)
        assertNull(v.plannedItems)
        assertNull(v.hairLength)
        val jana = h.visits[1]
        assertEquals(HairLength.SHORT, jana.hairLength)
        assertTrue(jana.lowDemand)
        assertFalse(v.lowDemand)
        assertEquals(listOf(VisitItem("myti"), VisitItem("strih", 2), VisitItem("spolecensky_uces", 1, 60)), jana.plannedItems)
    }

    @Test
    fun odmitneNeznamouKlientku() {
        val bad = sample.replace("\"klientka\": 2", "\"klientka\": 9")
        assertFailsWith<IllegalArgumentException> { KartotekaFile.parse(bad) }
    }

    @Test
    fun odmitneJinyFormat() {
        assertFailsWith<IllegalArgumentException> { KartotekaFile.parse("""{"format": "jiny", "verze": 1}""") }
    }

    @Test
    fun nacteChemii() {
        val h = KartotekaFile.parse(sample)
        val v = h.chemistry.single()
        assertEquals("+420777000111", v.clientKey)
        assertEquals(LocalDateTime.of(2025, 6, 2, 8, 0), v.start)
        assertEquals(listOf("6/00", "6/71"), v.rows.map { it.code })
        assertEquals(listOf(20.0, 20.0), v.rows.map { it.amountG })
        assertEquals(35, v.rows[1].minutes)
        assertEquals(6.0, v.rows[1].oxidantPct)
        assertNull(v.rows[1].oxidantG)
        assertEquals("na 2x", v.rows[1].note)
        assertEquals("", v.rows[0].note)
    }

    @Test
    fun chemieBezMnozstviNeprojde() {
        val bad = sample.replace("\"mnozstvi\": 20,", "")
        val e = assertFailsWith<IllegalArgumentException> { KartotekaFile.parse(bad) }
        assertTrue(e.message!!.contains("množství"))
    }

    @Test
    fun neznamaNarocnostNeprojde() {
        assertFailsWith<IllegalArgumentException> { KartotekaFile.parse(sample.replace("\"krátké\"", "\"střední\"")) }
    }
}
