package cz.hairmony.data

import cz.hairmony.core.Catalog
import cz.hairmony.core.PriceCalculator
import cz.hairmony.eet.EetDao
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Jednorázové přecenění objednaných termínů po zdražení. Budoucí nezaplacené termíny ode dne [VALID_FROM] dostanou cenu
 * podle platného ceníku, čas, délka ani úkony se nemění. Proběhne v každém telefonu jednou, při prvním spuštění
 * nové verze. Později upravený ceník už objednané termíny nemění.
 */
class PriceUpdate(
    private val dao: AppointmentDao,
    private val sales: EetDao,
    private val appointments: AppointmentRepository,
    private val settings: AppSettings,
    private val catalogNow: () -> Catalog,
) {
    /** Vrací počet termínů, kterým se cena změnila. */
    suspend fun runOnce(now: LocalDateTime = LocalDateTime.now()): Int {
        if (settings.repricedFrom == VALID_FROM.toString()) return 0
        val calculator = PriceCalculator(catalogNow())
        val paid = sales.all().filter { it.appointmentUid != null }.groupBy { it.appointmentUid }
            .filterValues { rows -> rows.sumOf { it.amount } > 0 }.keys
        var changed = 0
        for (a in dao.inRange(maxOf(VALID_FROM.atStartOfDay(), now).toKey(), Long.MAX_VALUE)) {
            if (a.uid in paid) continue
            // Úkon, který už v ceníku není nebo se pro délku nedělá: termín si nechá svou cenu.
            val price = runCatching { calculator.calculate(decodeItems(a.items), a.length, a.lowDemand).totalPrice }.getOrNull() ?: continue
            if (price != a.price) changed += dao.setPrice(a.id, price, a.items, a.hairLength)
            // I beze změny: novou cenu mohl dřív přinést druhý telefon, ale popis události patří tomuto.
            appointments.refreshEvent(a.copy(price = price))
        }
        settings.repricedFrom = VALID_FROM.toString()
        return changed
    }

    companion object {
        val VALID_FROM: LocalDate = LocalDate.of(2027, 1, 1)
    }
}
