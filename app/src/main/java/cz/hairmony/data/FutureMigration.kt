package cz.hairmony.data

import cz.hairmony.core.Catalog
import cz.hairmony.core.CodeMigration
import cz.hairmony.core.HairLength
import cz.hairmony.core.Phase
import cz.hairmony.core.PhoneType
import cz.hairmony.core.Phones
import cz.hairmony.core.PriceCalculator
import cz.hairmony.core.VisitCodes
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
 * z ceníku (polodlouhé vlasy), SMS připomínka jako u nového termínu. Aplikace termín zapíše
 * do navázaného kalendáře. Převzatá návštěva se z historie odstraní, takže se nepřevezme dvakrát.
 */
class FutureMigration(
    private val clients: ClientDao,
    private val appointmentDao: AppointmentDao,
    private val appointments: AppointmentRepository,
    private val catalog: Catalog,
) {
    private val calculator = PriceCalculator(catalog)

    suspend fun pending(now: LocalDateTime = LocalDateTime.now()): List<HistoryVisit> = clients.futureVisits(now.toKey())

    suspend fun migrate(now: LocalDateTime = LocalDateTime.now()): MigrationResult {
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
            val services = CodeMigration.services(v.code, catalog)
            val plan = services?.let { runCatching { calculator.calculate(it.items, HairLength.MEDIUM) }.getOrNull() }
            if (services == null || plan == null) {
                failed += "${v.start.toLocalDate()} ${v.title}"
                continue
            }
            val phone = client?.phone.orEmpty()
            val label = services.packageId?.let { catalog.packageById(it)?.name } ?: VisitCodes.label(v.code)
            val saved = appointments.create(
                Appointment(
                    clientName = name,
                    phone = phone,
                    startKey = v.startKey,
                    phases = Phase.encode(plan.phases),
                    durationMin = plan.totalMinutes,
                    hairLength = HairLength.MEDIUM.id,
                    items = encodeItems(services.items),
                    servicesLabel = label,
                    price = plan.totalPrice,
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
