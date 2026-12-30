package cz.hairmony.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ClientVisitsTest {
    private val cards = CardMatcher(
        listOf(
            CardRef(1, "Novák Jan", "+420600000001"),
            CardRef(2, "Nováková Jana", "600000001"),
            CardRef(3, "Malá Eva", ""),
            CardRef(4, "Vzorová Iva", "+420600000004"),
            CardRef(5, "Stejná Anna", "+420600000005"),
            CardRef(6, "Stejná Anna", "+420600000006"),
        ),
    )

    private fun ids(name: String, phone: String) = cards.cardsOf(name, phone).map { it.id }

    @Test
    fun `termin patri ke karte podle telefonu a jmena`() {
        assertEquals(listOf(3L), ids("Malá Eva", ""))
        assertEquals(listOf(1L), ids("Novák Jan", "+420600000001"))
        assertEquals(listOf(2L), ids("novakova jana", "+420600000001"))
        // Dcera objednaná na číslo rodičů.
        assertEquals(listOf(1L, 2L), ids("Nováková Ema", "+420600000001"))
        assertEquals(listOf(4L), ids("Vzorová Ema", "+420600000004"))
        // Karta dostala telefon až po zapsání termínu.
        assertEquals(listOf(4L), ids("Vzorová Iva", ""))
        assertEquals(emptyList(), ids("Stejná Anna", ""))
        assertEquals(emptyList(), ids("Malá Eva", "+420600000009"))
    }

    @Test
    fun `jak casto chodi se pocita z poslednich navstev`() {
        val d = LocalDate.of(2026, 12, 1)
        assertNull(VisitStats.interval(listOf(d, d, d.minusDays(56))))
        assertEquals("Chodí zhruba každých 8 týdnů.", VisitStats.interval(listOf(d.minusDays(112), d, d.minusDays(56))))
        assertEquals("Chodí zhruba každých 7 dní.", VisitStats.interval(listOf(d, d.minusDays(7), d.minusDays(14))))
        // Nové návštěvy po 4 týdnech převáží starší po 8.
        val old = (1..8).map { d.minusDays(56L * it) }
        assertEquals("Chodí zhruba každých 4 týdnů.", VisitStats.interval(old + (0..5).map { d.plusDays(28L * it) }))
    }
}
