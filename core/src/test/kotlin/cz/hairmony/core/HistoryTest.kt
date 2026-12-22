package cz.hairmony.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Všechna jména a čísla v testech jsou smyšlená.
class HistoryTest {
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0) = LocalDateTime.of(y, m, d, h, min)

    @Test
    fun zkratkyNaUkony() {
        assertEquals(listOf("barveni", "melir_blond", "strih"), VisitCodes.parse("BMS")!!.map { it.serviceId })
        assertEquals("Barvení, melír, střih", VisitCodes.label("BMS"))
        assertEquals("Střih ×2", VisitCodes.label("SS"))
        assertEquals("Přeliv, střih", VisitCodes.label("PS"))
        assertNull(VisitCodes.parse("UZV"))
        assertNull(VisitCodes.parse("DOD"))
        assertNull(VisitCodes.parse("MBP"))
    }

    @Test
    fun nazevSJednouKlientkou() {
        val s = TitleParser.parse("BMS Nováková Jana")!!
        assertEquals(listOf(TitleSegment(null, "BMS", "Nováková Jana")), s)
    }

    @Test
    fun osobniUdalostNeniNavsteva() {
        assertNull(TitleParser.parse("Pečení cukroví"))
        assertNull(TitleParser.parse("UZV břicho"))
        assertNull(TitleParser.parse("SP oslava"))
        assertNull(TitleParser.parse("MP schůzka, peníze"))
    }

    @Test
    fun nazevSeDvemaKlientkamiACasem() {
        val s = TitleParser.parse("BMS Nováková Jana, 16:30 S Dvořáková")!!
        assertEquals(2, s.size)
        assertEquals("Nováková Jana", s[0].name)
        assertEquals(TitleSegment(LocalTime.of(16, 30), "S", "Dvořáková"), s[1])
    }

    @Test
    fun zkratkaMalymPismemANalepena() {
        val a = TitleParser.parse("MS Nováková, 8:30 f Svobodová A.")!!
        assertEquals("F", a[1].code)
        assertEquals("Svobodová A", a[1].name)
        val b = TitleParser.parse("V Černá15:30BS Bílá Eva")!!
        assertEquals("BS", b[1].code)
        assertEquals("Bílá Eva", b[1].name)
    }

    @Test
    fun druhaKlientkaBezCasu() {
        val s = TitleParser.parse("MB Terezka Malá BS Velká Šárka")!!
        assertEquals(listOf("MB", "BS"), s.map { it.code })
        assertEquals("Velká Šárka", s[1].name)
    }

    @Test
    fun telefonANotesVNazvu() {
        val s = TitleParser.parse("TSF Nová Eliška 728 000 111")!!.single()
        assertEquals("Nová Eliška", s.name)
        assertEquals("+420728000111", s.phone)
        assertEquals("Valentová M", TitleParser.parse("V Valentová M -150kč")!!.single().name)
    }

    @Test
    fun ics() {
        val ics = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            DTSTART:20250115T080000Z
            DTEND:20250115T100000Z
            SUMMARY:BS Nováková Jana\, 11:00 S Pokorná
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;TZID=Europe/Prague:20250716T080000
            DTEND;TZID=Europe/Prague:20250716T090000
            SUMMARY:F Dlouhý název
              pokračuje
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val ev = IcsParser.parse(ics)
        assertEquals(2, ev.size)
        assertEquals(at(2025, 1, 15, 9), ev[0].start) // zimní čas UTC+1
        assertEquals("BS Nováková Jana, 11:00 S Pokorná", ev[0].title)
        assertEquals(at(2025, 7, 16, 8), ev[1].start)
        assertEquals("F Dlouhý název pokračuje", ev[1].title)
    }

    @Test
    fun csvSViceradkovouPoznamkou() {
        val csv = "First Name,Middle Name,Last Name,Notes,Phone 1 - Value\n" +
            "Jana,,Nováková,\"31.7.2019\nbarvení\n4.6 50g + 75g 6%\",+420 777 000 111\n" +
            "Eva,,\"Malá, st.\",,602000222\n"
        val c = ContactsCsvParser.parse(csv)
        assertEquals(2, c.size)
        assertEquals("Jana Nováková", c[0].displayName)
        assertTrue(c[0].notes.contains("4.6 50g"))
        assertEquals(listOf("602000222"), c[1].phones)
    }

    @Test
    fun poznamkaNaZaznamy() {
        val notes = "neteř\n6/666\n\n7/4/2025\nbarva 10/31 75g + 150g 3%\n9/11/2022\n10/31 75g\nstřih\n" +
            "25.2.2019\n08.01.2019\ndobarvení\n13. 4. 2018 Ec 7.40 50g"
        val e = NotesParser.parse(notes)
        assertEquals(NoteEntry(emptyList(), "neteř\n6/666"), e[0])
        assertEquals(LocalDate.of(2025, 4, 7), e[1].date)
        assertEquals("barva 10/31 75g + 150g 3%", e[1].text)
        assertEquals("10/31 75g\nstřih", e[2].text)
        assertEquals(listOf(LocalDate.of(2019, 2, 25), LocalDate.of(2019, 1, 8)), e[3].dates)
        assertEquals("dobarvení", e[3].text)
        assertEquals(LocalDate.of(2018, 4, 13), e[4].date)
        assertEquals("Ec 7.40 50g", e[4].text)
    }

    @Test
    fun barvaNeniDatum() {
        // „6/666“ ani „7.26“ nejsou data.
        assertTrue(NotesParser.parse("6/666 s 6%\n7.26 10g").all { it.dates.isEmpty() })
    }

    @Test
    fun sestaveniHistorie() {
        val contacts = listOf(
            ContactRecord(listOf("Alena", "", "Nováková"), listOf("+420 777 000 111"), "7/4/2025\nbarva 10/31 75g + 150g 3%"),
            ContactRecord(listOf("Marie", "", "Nováková"), listOf("777000222"), "2/6/2025\n6/00 45g + 6%"),
            ContactRecord(listOf("Muzeum", "", "Město"), listOf("465000000"), "Út–Pá 9–11:30"),
            ContactRecord(listOf("Jana", "", "Svobodová"), listOf("608000333"), ""),
            ContactRecord(listOf("Jana", "", "Svobodová"), emptyList(), ""),
        )
        val events = listOf(
            CalendarEvent(at(2025, 4, 7, 8), at(2025, 4, 7, 10), "P Alča Nováková"),
            CalendarEvent(at(2025, 6, 2, 13), at(2025, 6, 2, 16), "BS Nováková, 15:00 S Svobodová Jana"),
            CalendarEvent(at(2025, 6, 3, 9), at(2025, 6, 3, 10), "SS Dvořákovi"),
            CalendarEvent(at(2025, 6, 4, 9), at(2025, 6, 4, 10), "Zubař"),
            CalendarEvent(at(2025, 6, 20, 9), at(2025, 6, 20, 10), "S Nováková"),
            CalendarEvent(at(2025, 6, 6, 9), at(2025, 6, 6, 10), "BS Svobodová", "x\n${HistoryBuilder.APP_EVENT_MARKER}12]"),
        )
        val h = HistoryBuilder.build(events, contacts)
        val byName = h.clients.associateBy { it.name }
        assertEquals(setOf("Alena Nováková", "Marie Nováková", "Jana Svobodová", "Dvořákovi", "Nováková"), byName.keys)

        val alena = h.visits.filter { it.clientKey == byName.getValue("Alena Nováková").key }
        assertEquals(1, alena.size)
        assertEquals("Přeliv", alena[0].label)
        assertEquals("barva 10/31 75g + 150g 3%", alena[0].recipe)

        // Jen příjmení, ale receptura ze stejného dne je u Marie.
        val marie = h.visits.filter { it.clientKey == byName.getValue("Marie Nováková").key }
        assertEquals(1, marie.size)
        assertEquals(120, marie[0].durationMin)
        assertNotNull(marie[0].recipe)

        val jana = h.visits.single { it.clientKey == byName.getValue("Jana Svobodová").key }
        assertEquals(at(2025, 6, 2, 15), jana.start)
        assertEquals(60, jana.durationMin)
        assertEquals("+420608000333", byName.getValue("Jana Svobodová").phone)

        // „S Nováková“ bez receptury: nejasné, zůstane pod jménem z kalendáře.
        assertEquals(1, h.report.ambiguousNames["Nováková"])
        assertEquals(listOf("SS"), h.visits.filter { it.clientKey == byName.getValue("Dvořákovi").key }.map { it.code })
        assertEquals(5, h.visits.size) // zubař a událost z aplikace se nepočítají
    }

    @Test
    fun starsiZaznamyJenJednoznacne() {
        val contacts = listOf(
            ContactRecord(listOf("Alena", "", "Nováková"), listOf("777000111"), "7/4/2020\nbarva"),
            ContactRecord(listOf("Marie", "", "Nováková"), listOf("777000222"), ""),
            ContactRecord(listOf("Bohdana", "", "Příkladová"), listOf("777000333"), ""),
            ContactRecord(listOf("Štěpánka", "", "Příkladová"), listOf("777000444"), ""),
        )
        val events = listOf(
            // 2020: jen příjmení, rozhodla by receptura → u starého záznamu se nepáruje.
            CalendarEvent(at(2020, 4, 7, 8), at(2020, 4, 7, 9), "B Nováková"),
            // 2020: iniciála je jednoznačná → páruje se.
            CalendarEvent(at(2020, 5, 7, 8), at(2020, 5, 7, 9), "S Příkladová B"),
        )
        val h = HistoryBuilder.build(events, contacts)
        val byKey = h.clients.associateBy { it.key }
        assertEquals("Nováková", byKey.getValue(h.visits[0].clientKey).name)
        assertEquals("Bohdana Příkladová", byKey.getValue(h.visits[1].clientKey).name)
    }

    @Test
    fun presnaShodaCelehoNazvuKontaktu() {
        val contacts = listOf(
            ContactRecord(listOf("Dvořáková (babička od Evy)", "", ""), emptyList(), ""),
            ContactRecord(listOf("Dvořáková", "", "11/11"), listOf("777000555"), ""),
            ContactRecord(listOf("Lucie", "", "Dvořáková"), listOf("777000666"), ""),
        )
        val events = listOf(CalendarEvent(at(2027, 1, 8, 8), at(2027, 1, 8, 9), "S Dvořáková (babička od Evy)"))
        val h = HistoryBuilder.build(events, contacts)
        val client = h.clients.single { it.key == h.visits.single().clientKey }
        assertEquals("Dvořáková (babička od Evy)", client.name)
    }
}
