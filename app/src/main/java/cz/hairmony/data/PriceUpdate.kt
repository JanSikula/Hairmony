package cz.hairmony.data

import cz.hairmony.core.CatalogEdits
import cz.hairmony.core.Phase
import cz.hairmony.core.PriceCalculator
import cz.hairmony.core.VisitPlan
import cz.hairmony.eet.EetDao
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Drží naplánované termíny ve shodě s ceníkem. Budoucí nezaplacené termíny se přepočítají po změně ceníku v Nastavení
 * ([recalculate]) a jednou po aktualizaci s novými cenami ([runOnce]). Začátek ani úkony se nikdy nemění.
 */
class PriceUpdate(
    private val dao: AppointmentDao,
    private val sales: EetDao,
    private val appointments: AppointmentRepository,
    private val settings: AppSettings,
    private val catalog: CatalogStore,
) {
    private val mutex = Mutex()

    /**
     * Zdražení od [VALID_FROM]: ceny upravené v Nastavení se nahradí novými z aplikace (časy a názvy zůstanou)
     * a termíny od toho dne se přecení. Značka o vrácení cen je mezi úpravami ceníku, takže se synchronizuje
     * a druhý telefon později zadané ceny nepřepíše. Vrací počet přeceněných termínů.
     */
    suspend fun runOnce(now: LocalDateTime = LocalDateTime.now()): Int = mutex.withLock {
        val valid = VALID_FROM.toString()
        val resetPrices = catalog.toMap()[CatalogEdits.PRICES_FROM] != valid
        if (resetPrices) {
            catalog.update(CatalogEdits.basePrices(catalog.base, catalog.toMap()) + (CatalogEdits.PRICES_FROM to valid))
        }
        if (!resetPrices && settings.repricedFrom == valid) return@withLock 0
        var changed = 0
        for ((a, plan) in plans(maxOf(VALID_FROM.atStartOfDay(), now))) {
            val price = plan.totalPrice
            if (price != a.price) changed += dao.setPrice(a.id, price, a.items, a.hairLength)
            // I beze změny: novou cenu mohl dřív přinést druhý telefon, ale popis události patří tomuto.
            appointments.refreshEvent(a.copy(price = price))
        }
        settings.repricedFrom = valid
        changed
    }

    /**
     * Přepočítá cenu i délku všech budoucích nezaplacených termínů podle platného ceníku. Termín se prodlouží i tehdy, když
     * pak zasáhne do jiného nebo mimo pracovní dobu, a aplikace na to schválně neupozorňuje. Vrací počet změněných.
     */
    suspend fun recalculate(now: LocalDateTime = LocalDateTime.now()): Int = mutex.withLock {
        var changed = 0
        for ((a, plan) in plans(now)) {
            val phases = Phase.encode(plan.phases)
            if (phases == a.phases && plan.totalPrice == a.price) continue
            if (phases == a.phases && appointments.ownsEvent(a)) {
                if (dao.setPrice(a.id, plan.totalPrice, a.items, a.hairLength) == 0) continue
                appointments.refreshEvent(a.copy(price = plan.totalPrice))
            } else {
                appointments.reschedule(a, a.copy(phases = phases, durationMin = plan.totalMinutes, price = plan.totalPrice))
            }
            changed++
        }
        changed
    }

    /** Nezaplacené termíny od [from] s výpočtem podle platného ceníku. */
    private suspend fun plans(from: LocalDateTime): List<Pair<Appointment, VisitPlan>> {
        val calculator = PriceCalculator(catalog.current)
        val paid = sales.all().filter { it.appointmentUid != null }.groupBy { it.appointmentUid }
            .filterValues { rows -> rows.sumOf { it.amount } > 0 }.keys
        return dao.inRange(from.toKey(), Long.MAX_VALUE).filter { it.uid !in paid }.mapNotNull { a ->
            // Úkon, který už v ceníku není nebo se pro délku nedělá: termín zůstane, jak byl.
            runCatching { calculator.calculate(decodeItems(a.items), a.length, a.lowDemand) }.getOrNull()
                ?.takeIf { it.phases.isNotEmpty() }?.let { a to it }
        }
    }

    companion object {
        val VALID_FROM: LocalDate = LocalDate.of(2027, 1, 1)
    }
}
