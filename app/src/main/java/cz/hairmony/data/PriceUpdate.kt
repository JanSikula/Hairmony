package cz.hairmony.data

import cz.hairmony.core.CatalogEdits
import cz.hairmony.core.Phase
import cz.hairmony.core.PriceCalculator
import cz.hairmony.core.SlotFinder
import cz.hairmony.core.VisitPlan
import cz.hairmony.eet.EetDao
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.LocalDateTime

/** Výsledek přepočtu: kolik termínů se změnilo a které se po prodloužení nevejdou do volného času. */
data class Recalculation(val changed: Int, val conflicts: List<Appointment>)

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
    private val workHours: WorkHoursStore,
    private val holidays: () -> Map<LocalDate, String>,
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

    /** Přepočítá cenu i délku všech budoucích nezaplacených termínů podle platného ceníku. */
    suspend fun recalculate(now: LocalDateTime = LocalDateTime.now()): Recalculation = mutex.withLock {
        val today = now.toLocalDate()
        val before = dao.inRange(today.atStartOfDay().toKey(), Long.MAX_VALUE)
        val longer = mutableSetOf<Long>()
        var changed = 0
        for ((a, plan) in plans(now)) {
            val phases = Phase.encode(plan.phases)
            if (phases == a.phases && plan.totalPrice == a.price) continue
            if (phases == a.phases && appointments.ownsEvent(a)) {
                if (dao.setPrice(a.id, plan.totalPrice, a.items, a.hairLength) == 0) continue
                appointments.refreshEvent(a.copy(price = plan.totalPrice))
            } else {
                appointments.reschedule(a, a.copy(phases = phases, durationMin = plan.totalMinutes, price = plan.totalPrice))
                if (phases != a.phases) longer += a.id
            }
            changed++
        }
        Recalculation(changed, if (longer.isEmpty()) emptyList() else conflicts(today, before, longer))
    }

    /** Termíny z [ids], které se před přepočtem vešly do volného času ([before]) a teď se nevejdou. */
    private suspend fun conflicts(today: LocalDate, before: List<Appointment>, ids: Set<Long>): List<Appointment> {
        val after = dao.inRange(today.atStartOfDay().toKey(), Long.MAX_VALUE)
        val last = after.lastOrNull()?.start?.toLocalDate() ?: return emptyList()
        val blocked = appointments.loadSchedule(today, last.plusDays(1)).second
        val finder = SlotFinder(catalog.current, workHours.exceptions.value, holidays())
        fun ok(list: List<Appointment>, id: Long): Boolean {
            val a = list.firstOrNull { it.id == id } ?: return true
            return finder.isFree(a.toBooking(), list.filter { it.id != id }.map { it.toBooking() }, blocked)
        }
        return after.filter { it.id in ids && !ok(after, it.id) && ok(before, it.id) }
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
