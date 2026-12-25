package cz.hairmony.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Karta v kartotéce pro přiřazení termínů. */
data class CardRef(val id: Long, val name: String, val phone: String)

/** Ke které kartě patří termín zapsaný v aplikaci (termín má jen jméno a telefon). */
class CardMatcher(cards: Collection<CardRef>) {
    private val byKey = cards.groupBy { ChemKeys.clientKey(it.phone, it.name) }
    private val byName = cards.groupBy { norm(it.name) }

    /**
     * Podle telefonu, bez něj podle jména. Má-li číslo víc karet, rozhodne jméno; termín na jméno, které žádná z nich
     * nemá, patří všem. Termín bez telefonu najde i kartu, která telefon dostala až potom, když je se jménem jediná.
     */
    fun cardsOf(name: String, phone: String): List<CardRef> {
        val found = byKey[ChemKeys.clientKey(phone, name)].orEmpty()
        if (found.isEmpty()) return if (phone.isBlank()) byName[norm(name)].orEmpty().takeIf { it.size == 1 }.orEmpty() else emptyList()
        if (found.size == 1) return found
        val n = norm(name)
        return found.filter { norm(it.name) == n }.ifEmpty { found }
    }

    private fun norm(s: String) = HistoryBuilder.norm(s.trim())
}

/** Souhrn návštěv klienta na kartě. */
object VisitStats {
    /** „Chodí zhruba každých 6 týdnů“ z posledních 8 návštěv, null = málo návštěv. */
    fun interval(visits: Collection<LocalDate>): String? {
        val days = visits.distinct().sortedDescending().take(8)
        if (days.size < 3) return null
        val gaps = days.zipWithNext { a, b -> ChronoUnit.DAYS.between(b, a) }.sorted()
        val median = gaps[gaps.size / 2]
        return if (median < 14) "Chodí zhruba každých $median dní." else "Chodí zhruba každých ${(median + 3) / 7} týdnů."
    }
}
