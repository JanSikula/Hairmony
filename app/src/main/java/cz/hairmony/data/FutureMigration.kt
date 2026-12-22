package cz.hairmony.data

import cz.hairmony.core.Catalog
import cz.hairmony.core.CodeMigration
import cz.hairmony.core.HairLength
import cz.hairmony.core.ItemsLabel
import cz.hairmony.core.ItemsOrder
import cz.hairmony.core.Phase
import cz.hairmony.core.PhoneType
import cz.hairmony.core.Phones
import cz.hairmony.core.PriceCalculator
import java.time.LocalDateTime

data class MigrationResult(
    val created: Int,
    val skipped: Int,
    val failed: List<String>,
    val withoutCalendar: Int,
    val calendarError: String?,
)

/**
 * Převezme naplánované termíny z importované historie (budoucí návštěvy ze starého kalendáře)
 * do aplikace. Každý se uloží jako běžný termín: zůstane začátek a úkony, konec a cena se spočítají
 * z ceníku podle náročnosti (bez ní polodlouhé vlasy), SMS připomínka jako u nového termínu. Aplikace termín zapíše
 * do navázaného kalendáře. Převzatá návštěva se z historie odstraní, takže se nepřevezme dvakrát.
 */
class FutureMigration(
    private val clients: ClientDao,
    private val appointmentDao: AppointmentDao,
    private val appointments: AppointmentRepository,
    private val catalogNow: () -> Catalog,
) {
    suspend fun pending(now: LocalDateTime = LocalDateTime.now()): List<HistoryVisit> = clients.futureVisits(now.toKey())

    suspend fun migrate(now: LocalDateTime = LocalDateTime.now()): MigrationResult {
        val catalog = catalogNow()
        val calculator = PriceCalculator(catalog)
        var created = 0
        var skipped = 0
        var withoutCalendar = 0
        val failed = mutableListOf<String>()
        for (v in pending(now)) {
            val client = clients.byId(v.clientId)
            val name = client?.name ?: v.title
            // Stejný začátek a jméno už v aplikaci je: nepřevádět znovu.
            val existing = appointmentDao.inRange(v.startKey, v.startKey + 1)
            if (existing.any { it.clientName == name }) {
                clients.deleteVisit(v.id)
                skipped++
                continue
            }
            // Úkony a náročnost ze souboru kartotéky, jinak odvozené ze zkratky (polodlouhé vlasy).
            val length = v.hairLength?.let { runCatching { HairLength.fromId(it) }.getOrNull() } ?: HairLength.MEDIUM
            val items = (
                v.plannedItems?.let(::decodeItems)?.takeIf { it.isNotEmpty() }
                    ?: CodeMigration.services(v.code, catalog)?.items
                )?.let { ItemsOrder.sort(it, catalog) }
            val plan = items?.let { runCatching { calculator.calculate(it, length, v.lowDemand) } }
            if (items == null || plan == null || plan.isFailure) {
                failed += "${v.start.toLocalDate()} ${v.title}" + (plan?.exceptionOrNull()?.message?.let { " ($it)" } ?: "")
                continue
            }
            val p = plan.getOrThrow()
            val phone = client?.phone.orEmpty()
            val label = ItemsLabel.of(items, catalog)
            val saved = appointments.create(
                Appointment(
                    clientName = name,
                    phone = phone,
                    startKey = v.startKey,
                    phases = Phase.encode(p.phases),
                    durationMin = p.totalMinutes,
                    hairLength = length.id,
                    lowDemand = v.lowDemand,
                    items = encodeItems(items),
                    servicesLabel = label,
                    price = p.totalPrice,
                    note = "Převzato ze starého kalendáře: ${v.title}",
                    reminderStatus = if (Phones.classify(phone).type == PhoneType.MOBILE) ReminderStatus.PENDING else ReminderStatus.NO_MOBILE,
                ),
            )
            if (saved.calendarEventId == null) withoutCalendar++
            clients.deleteVisit(v.id)
            created++
        }
        return MigrationResult(created, skipped, failed, withoutCalendar, if (withoutCalendar > 0) appointments.lastCalendarError else null)
    }
}
