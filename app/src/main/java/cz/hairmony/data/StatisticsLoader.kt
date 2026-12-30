package cz.hairmony.data

import cz.hairmony.core.CardMatcher
import cz.hairmony.core.CardRef
import cz.hairmony.core.Catalog
import cz.hairmony.core.ChemKeys
import cz.hairmony.core.Phase
import cz.hairmony.core.PhaseKind
import cz.hairmony.core.StatVisit
import cz.hairmony.core.Statistics
import java.time.LocalDateTime

/** Podklady pro statistiky: termíny z aplikace a návštěvy z kartotéky, i u smazaných klientů. */
class StatisticsLoader(private val db: AppDatabase, private val catalogNow: () -> Catalog) {
    suspend fun load(now: LocalDateTime = LocalDateTime.now()): Statistics {
        val catalog = catalogNow()
        val cards = CardMatcher(db.sync().clients().map { CardRef(it.id, it.name, it.phone) })
        val appointments = db.appointments().all().map { a ->
            val card = cards.cardsOf(a.clientName, a.phone).singleOrNull()
            StatVisit(
                client = card?.let { cardKey(it.id) } ?: (ChemKeys.clientKey(a.phone, a.clientName) + "|" + a.clientName.trim().lowercase()),
                start = a.start,
                durationMin = a.durationMin,
                workMin = Phase.decode(a.phases).filter { it.kind == PhaseKind.WORK }.sumOf { it.minutes },
                serviceIds = catalog.normalize(decodeItems(a.items)).map { it.serviceId },
            )
        }
        // Tatáž návštěva může být v aplikaci i v nově načtené kartotéce, platí ta z aplikace.
        val known = appointments.map { it.client to it.start }.toSet()
        val history = db.sync().visits().map { v ->
            val ids = v.serviceIds.split(',').filter { it.isNotBlank() }
            StatVisit(cardKey(v.clientId), v.start, v.durationMin, Statistics.workOfOldVisit(v.durationMin, ids, catalog), ids)
        }.filter { (it.client to it.start) !in known }
        return Statistics(appointments + history, catalog, now)
    }

    private fun cardKey(id: Long) = "karta:$id"
}
