package cz.hairmony.data

import androidx.room.withTransaction
import cz.hairmony.core.ChemKeys

/** Zakládání karet v kartotéce. */
class ClientCards(private val db: AppDatabase) {
    /**
     * Najde kartu podle telefonu, jinak podle jména, a když není, založí ji. Kartě stejného jména,
     * která telefon ještě nemá, se doplní: bez něj by ji nenašel hovor ani termíny.
     */
    suspend fun ensure(name: String, phone: String): Long = db.withTransaction {
        val clients = db.clients()
        val id = clients.ensureClient(name, phone)
        val card = clients.byId(id)
        if (card != null && phone.isNotBlank() && card.phone.isBlank()) {
            clients.setPhone(id, phone)
            // Chemie návštěv se hledá podle telefonu (bez něj podle jména), musí se přesunout s kartou.
            val from = ChemKeys.clientKey("", card.name)
            val to = ChemKeys.clientKey(phone, card.name)
            clients.visits(id).forEach { db.chemistry().moveVisit(from, to, it.startKey) }
        }
        id
    }
}
