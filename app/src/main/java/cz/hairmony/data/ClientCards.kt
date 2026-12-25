package cz.hairmony.data

import androidx.room.withTransaction
import cz.hairmony.core.ChemKeys
import java.time.LocalDateTime
import java.time.ZoneId

/** Co se stane s objednanými termíny, když se klient smaže. */
data class ClientDeletePlan(
    /** Budoucí termíny klienta, zruší se. */
    val cancelled: List<Appointment>,
    /** Budoucí návštěvy jen v načtené historii, zmizí s kartou. */
    val cancelledVisits: List<HistoryVisit>,
    /** Budoucí termíny na stejné číslo, které zůstanou: patří někomu jinému nebo už jsou zaplacené. */
    val kept: List<Appointment>,
)

/** Zakládání, mazání a vracení karet v kartotéce. */
class ClientCards(private val db: AppDatabase, private val appointments: AppointmentRepository) {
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

    /**
     * Termíny z aplikace na kartu klienta. Má-li stejné číslo víc karet, termín se jménem jiné karty na ni nepatří
     * (třeba po smazání jednoho z manželů).
     */
    suspend fun appointmentsOf(c: Client): List<Appointment> {
        if (c.phone.isBlank()) return emptyList()
        val key = ChemKeys.clientKey(c.phone, c.name)
        val others = db.clients().withPhone().filter { it.id != c.id && ChemKeys.clientKey(it.phone, it.name) == key }
        return db.appointments().forPhone(c.phone).filter { a ->
            ChemKeys.sameName(a.clientName, c.name) || others.none { ChemKeys.sameName(it.name, a.clientName) }
        }
    }

    suspend fun deletePlan(c: Client, now: LocalDateTime = LocalDateTime.now()): ClientDeletePlan {
        val key = ChemKeys.clientKey(c.phone, c.name)
        val nowKey = now.toKey()
        val paid = db.eet().all().mapNotNull { it.appointmentUid }.toSet()
        val (cancelled, kept) = db.appointments().all()
            .filter { it.startKey > nowKey && (ChemKeys.clientKey(it.phone, it.clientName) == key || ChemKeys.samePerson(it.phone, it.clientName, c.phone, c.name)) }
            .partition { ChemKeys.sameName(it.clientName, c.name) && it.uid !in paid }
        return ClientDeletePlan(cancelled, db.clients().visits(c.id).filter { it.startKey > nowKey }.sortedBy { it.startKey }, kept)
    }

    /**
     * Smaže klienta z kartotéky a zruší jeho budoucí termíny i v kalendáři, takže nepřijde ani SMS připomínka.
     * Provedené návštěvy, minulé termíny, chemie a tržby zůstanou, kontakt v Google kontaktech také.
     */
    suspend fun delete(clientId: Long, now: LocalDateTime = LocalDateTime.now()) {
        val cancelled = db.withTransaction {
            val c = db.clients().byId(clientId)?.takeIf { it.deletedAt == null } ?: return@withTransaction emptyList()
            val plan = deletePlan(c, now)
            db.clients().deleteVisitsFrom(clientId, now.toKey() + 1)
            db.clients().setDeletedAt(clientId, now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
            plan.cancelled
        }
        cancelled.forEach { appointments.cancel(it) }
    }

    /** Vrátí smazaného klienta do kartotéky i s historií. Zrušené termíny se neobnoví. */
    suspend fun restore(clientId: Long) = db.clients().setDeletedAt(clientId, null)
}
