package cz.hairmony.data

import cz.hairmony.core.Catalog
import cz.hairmony.core.ChemKeys
import cz.hairmony.core.HairLength
import cz.hairmony.core.HistoryBuilder
import cz.hairmony.core.Phones
import cz.hairmony.core.Takeover
import cz.hairmony.core.TakeoverBuilder
import cz.hairmony.core.VisitSource
import java.time.LocalDateTime

/** Klientka nalezená podle čísla hovoru. */
data class CallerClient(
    val name: String,
    val phone: String,
    val takeover: Takeover?,
    /** Nejbližší už objednaný termín. */
    val nextStart: LocalDateTime?,
    /** Karta v kartotéce; null = klientka má jen termíny v aplikaci. */
    val clientId: Long? = null,
    /** Poslední minulá návštěva, i když z ní nejdou převzít úkony. */
    val lastVisit: LocalDateTime? = null,
)

/** Číslo z hovoru a klientky, které ho mají (obvykle jedna, u rodiny i víc, u neznámého čísla žádná). */
data class Caller(val number: String, val clients: List<CallerClient>)

/** Hledá klientku podle čísla v kartotéce, a když tam není, v termínech aplikace. */
class CallerLookup(
    private val clients: ClientDao,
    private val appointments: AppointmentDao,
    private val catalogNow: () -> Catalog,
) {
    suspend fun find(number: String, now: LocalDateTime = LocalDateTime.now()): Caller {
        val (deleted, inFile) = clients.withPhone().filter { Phones.classify(it.phone).normalized == number }.partition { it.deletedAt != null }
        // Termíny smazaného klienta nepatří nikomu jinému s tímto číslem a samotné se nenabízejí.
        val booked = appointments.forPhone(number).filter { a ->
            inFile.any { sameName(it.name, a.clientName) } || deleted.none { sameName(it.name, a.clientName) }
        }
        val found = if (inFile.isNotEmpty()) {
            inFile.map { c ->
                // Víc klientek se stejným číslem: termíny se rozdělí podle jména.
                val own = if (inFile.size == 1) booked else booked.filter { sameName(it.clientName, c.name) }
                client(c.name, number, own.map { fromApp(it) } + clients.visits(c.id).map { fromHistory(it) }, now).copy(clientId = c.id)
            }
        } else {
            booked.groupBy { HistoryBuilder.norm(it.clientName) }.values
                .map { own -> client(own.first().clientName, number, own.map { fromApp(it) }, now) }
        }
        return Caller(number, found)
    }

    private fun client(name: String, phone: String, visits: List<VisitSource>, now: LocalDateTime): CallerClient {
        val t = TakeoverBuilder.latest(visits, now, catalogNow())
        return CallerClient(
            name = name,
            phone = phone,
            // Jméno u návštěvy jen tehdy, když se liší (např. dcera objednaná na číslo matky).
            takeover = t?.copy(clientName = t.clientName.takeUnless { sameName(it, name) }.orEmpty()),
            nextStart = visits.map { it.start }.filter { it >= now }.minOrNull(),
            lastVisit = visits.map { it.start }.filter { it < now }.maxOrNull(),
        )
    }

    private fun sameName(a: String, b: String) = ChemKeys.sameName(a, b)

    private fun fromApp(a: Appointment) = VisitSource(
        start = a.start,
        items = decodeItems(a.items),
        length = a.length,
        lowDemand = a.lowDemand,
        clientName = a.clientName,
    )

    private fun fromHistory(v: HistoryVisit) = VisitSource(
        start = v.start,
        items = v.plannedItems?.let(::decodeItems).orEmpty(),
        code = v.code,
        length = v.hairLength?.let { runCatching { HairLength.fromId(it) }.getOrNull() },
        lowDemand = v.lowDemand,
    )
}
