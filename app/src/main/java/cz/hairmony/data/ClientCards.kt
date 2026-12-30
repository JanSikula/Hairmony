package cz.hairmony.data

import androidx.room.withTransaction
import cz.hairmony.core.CardMatcher
import cz.hairmony.core.CardRef
import cz.hairmony.core.ChemKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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

    /** Termíny z aplikace na kartu klienta, nejnovější první ([CardMatcher]). */
    suspend fun appointmentsOf(c: Client): List<Appointment> {
        val cards = CardMatcher(db.sync().clients().map { CardRef(it.id, it.name, it.phone) })
        return db.appointments().all().filter { a -> cards.cardsOf(a.clientName, a.phone).any { it.id == c.id } }.sortedByDescending { it.startKey }
    }

    /** Klienti v kartotéce s počtem a poslední návštěvou z načtené historie i z termínů aplikace. */
    fun summaries(nowKey: Long): Flow<List<ClientSummary>> = withAppointments(nowKey).map { it.first }.flowOn(Dispatchers.Default)

    /** Totéž pro smazané klienty. */
    fun deletedSummaries(nowKey: Long): Flow<List<ClientSummary>> = withAppointments(nowKey).map { it.second }.flowOn(Dispatchers.Default)

    private fun withAppointments(nowKey: Long) = combine(
        db.clients().summaries(nowKey), db.clients().deletedSummaries(nowKey), db.appointments().before(nowKey),
    ) { live, deleted, booked ->
        val cards = CardMatcher((live + deleted).map { CardRef(it.id, it.name, it.phone) })
        val own = HashMap<Long, MutableList<Appointment>>()
        booked.forEach { a -> cards.cardsOf(a.clientName, a.phone).forEach { own.getOrPut(it.id, ::mutableListOf) += a } }
        fun List<ClientSummary>.merged() = map { c ->
            val list = own[c.id] ?: return@map c
            val last = list.maxBy { it.startKey }
            val newer = last.startKey >= (c.lastKey ?: Long.MIN_VALUE)
            c.copy(
                visits = c.visits + list.size,
                lastKey = if (newer) last.startKey else c.lastKey,
                lastLabel = if (newer) last.servicesLabel else c.lastLabel,
            )
        }.sortedWith(compareBy(nullsLast(reverseOrder<Long>())) { it.lastKey })
        live.merged() to deleted.merged()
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
