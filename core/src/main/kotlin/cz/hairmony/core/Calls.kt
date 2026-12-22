package cz.hairmony.core

import java.time.LocalDateTime

/** Stav telefonu, jak ho hlásí Android. */
enum class CallPhase { RINGING, ACTIVE, IDLE }

/**
 * Probíhající nebo poslední hovor. [numbers] jsou sjednocená čísla, nejnovější první
 * (víc jich je jen tehdy, když během hovoru zavolá někdo další).
 */
data class CallSession(
    val numbers: List<String>,
    val ongoing: Boolean,
    /** Čas poslední změny (ms): u skončeného hovoru jeho konec. */
    val changedAt: Long,
)

/** Skládá hovor z hlášení Androidu. Čistá logika, aby šla testovat. */
object CallTracker {
    /** Jak dlouho po zavěšení se klientka ještě nabízí. */
    const val RECENT_MS = 10 * 60_000L

    /** Hovor bez hlášení o konci (např. po restartu telefonu) se po této době nebere jako probíhající. */
    const val STALE_MS = 3 * 60 * 60_000L

    /**
     * Další hlášení. [number] je null nebo prázdné, když ho Android neposlal: každé hlášení chodí dvakrát,
     * jednou s číslem a jednou bez něj, v libovolném pořadí. Skryté číslo je prázdné.
     */
    fun onState(previous: CallSession?, phase: CallPhase, number: String?, nowMs: Long): CallSession? {
        val current = previous?.takeIf { it.ongoing && nowMs - it.changedAt < STALE_MS }
        if (phase == CallPhase.IDLE) {
            return if (previous?.ongoing == true) ended(previous, nowMs) else previous
        }
        val normalized = Phones.classify(number).normalized
        val known = current?.numbers.orEmpty()
        val numbers = if (normalized.isEmpty() || normalized in known) known else listOf(normalized) + known
        return CallSession(numbers, ongoing = true, changedAt = if (current != null && numbers == known) current.changedAt else nowMs)
    }

    /** Oprava podle skutečného stavu telefonu, kdyby hlášení o konci hovoru nepřišlo. */
    fun settle(session: CallSession?, phoneIsIdle: Boolean): CallSession? =
        // Skutečný konec není známý, proto se počítá od poslední změny.
        if (session != null && session.ongoing && phoneIsIdle) session.copy(ongoing = false) else session

    /** Hovor, který má smysl ukázat: probíhající, nebo skončený před chvílí. */
    fun visible(session: CallSession?, nowMs: Long): CallSession? = session?.takeIf {
        val age = nowMs - it.changedAt
        it.numbers.isNotEmpty() && age >= 0 && age < (if (it.ongoing) STALE_MS else RECENT_MS)
    }

    private fun ended(s: CallSession, nowMs: Long) = s.copy(ongoing = false, changedAt = nowMs)
}

/** Návštěva klientky (z aplikace nebo z kartotéky) jako podklad pro převzetí úkonů. */
data class VisitSource(
    val start: LocalDateTime,
    /** Přesné úkony; prázdné = odvodí se ze zkratky [code]. */
    val items: List<VisitItem>,
    val code: String = "",
    /** null = délka vlasů není u návštěvy zapsaná. */
    val length: HairLength? = null,
    val lowDemand: Boolean = false,
    val clientName: String = "",
)

/** Úkony k převzetí do nového termínu. */
data class Takeover(
    val start: LocalDateTime,
    val items: List<VisitItem>,
    /** null = u klientky není délka vlasů nikde zapsaná, zůstane ta zvolená na obrazovce. */
    val length: HairLength?,
    val lowDemand: Boolean,
    val clientName: String,
)

object TakeoverBuilder {
    /**
     * Úkony z poslední minulé návštěvy. Když klientka ještě nebyla, vezme se její nejbližší objednaný termín.
     * Návštěvy bez rozpoznatelných úkonů (jen poznámka) se přeskočí.
     */
    fun latest(visits: List<VisitSource>, now: LocalDateTime, catalog: Catalog): Takeover? {
        val (past, future) = visits.partition { it.start < now }
        val candidates = past.sortedByDescending { it.start } + future.sortedBy { it.start }
        for (v in candidates) {
            val items = itemsOf(v, catalog)
            if (items.isEmpty()) continue
            // Starší návštěvy z kalendáře délku vlasů nemají: vezme se naposledy zapsaná u téže klientky.
            val length = v.length ?: visits.filter { it.length != null }.maxByOrNull { it.start }?.length
            return Takeover(v.start, items, length, v.lowDemand, v.clientName)
        }
        return null
    }

    private fun itemsOf(v: VisitSource, catalog: Catalog): List<VisitItem> {
        val raw = v.items.ifEmpty { CodeMigration.services(v.code, catalog)?.items.orEmpty() }
        return ItemsOrder.sort(raw.filter { catalog.findService(it.serviceId) != null }, catalog)
    }
}

enum class CallDirection { INCOMING, OUTGOING, MISSED }

/** Jeden hovor. [number] je sjednocené číslo. */
data class RecentCall(
    val number: String,
    val at: LocalDateTime,
    val direction: CallDirection?,
    /** Jméno z kontaktů telefonu, když ho telefon u hovoru má. */
    val contactName: String = "",
    val ongoing: Boolean = false,
)

object RecentCalls {
    /** Kolik různých čísel jde prolistovat. */
    const val MAX = 50

    /**
     * Hovory k listování, nejnovější první, každé číslo jen jednou (jeho poslední hovor).
     * [session] je hovor hlášený Androidem: probíhající, nebo právě skončený, který v seznamu hovorů ještě není.
     * Skrytá a neplatná čísla se vynechají.
     */
    fun list(session: CallSession?, sessionAt: LocalDateTime, log: Sequence<RecentCall>, max: Int = MAX): List<RecentCall> {
        val out = LinkedHashMap<String, RecentCall>()
        val fromLog = log
            .map { it.copy(number = Phones.classify(it.number).normalized) }
            .filter { c -> c.number.count { it.isDigit() } >= MIN_DIGITS }
            .distinctBy { it.number }
            .take(max)
            .toList()
        session?.numbers?.forEach { n ->
            val logged = fromLog.firstOrNull { it.number == n }
            if (session.ongoing) {
                out[n] = RecentCall(n, sessionAt, null, logged?.contactName.orEmpty(), ongoing = true)
            } else if (logged == null) {
                out[n] = RecentCall(n, sessionAt, null)
            }
        }
        fromLog.forEach { out.putIfAbsent(it.number, it) }
        return out.values.take(max)
    }

    /** Kratší čísla jsou operátor nebo tísňová linka. */
    private const val MIN_DIGITS = 9
}
