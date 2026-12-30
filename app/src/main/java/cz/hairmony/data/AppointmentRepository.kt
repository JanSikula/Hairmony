package cz.hairmony.data

import cz.hairmony.core.Booking
import cz.hairmony.core.Interval
import cz.hairmony.core.formatMinutes
import cz.hairmony.core.formatPrice
import cz.hairmony.sync.DeviceStore
import cz.hairmony.sync.SyncDao
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/** Termíny: databáze v telefonu + zápis do kalendáře. */
class AppointmentRepository(
    private val dao: AppointmentDao,
    private val calendar: CalendarRepository,
    private val settings: AppSettings,
    private val syncDao: SyncDao,
    private val device: DeviceStore,
) {
    private val calendarMutex = Mutex()

    fun upcoming(from: LocalDate) = dao.upcoming(from.atStartOfDay().toKey())

    suspend fun lastForPhone(phone: String): Appointment? = if (phone.isBlank()) null else dao.lastForPhone(phone)

    /** Obsazenost pro hledání termínů: termíny z aplikace (s fázemi) a blokovaný čas z kalendáře. */
    suspend fun loadSchedule(from: LocalDate, to: LocalDate, excludeId: Long? = null): Pair<List<Booking>, List<Interval>> {
        val bookings = dao.inRange(from.minusDays(1).atStartOfDay().toKey(), to.atStartOfDay().toKey())
            .filter { it.id != excludeId }
            .map { it.toBooking() }
        val blocked = runCatching { calendar.blockedIntervals(settings.calendarId, from, to) }.getOrDefault(emptyList())
        return bookings to blocked
    }

    /** Poslední chyba zápisu do kalendáře (pro zobrazení), nebo null. */
    @Volatile
    var lastCalendarError: String? = null
        private set

    /** Uloží termín a zapíše ho do kalendáře. */
    suspend fun create(a: Appointment): Appointment {
        val id = dao.insert(a)
        val saved = a.copy(id = id)
        return writeToCalendar(saved).getOrDefault(saved)
    }

    private suspend fun writeToCalendar(a: Appointment): Result<Appointment> = runCatching {
        val eventId = calendar.insertEvent(settings.calendarId, eventTitle(a), eventDescription(a), a.start, a.end)
        dao.setEvent(a.id, eventId, device.id)
        val updated = a.copy(calendarEventId = eventId, calendarDevice = device.id)
        lastCalendarError = null
        updated
    }.onFailure { lastCalendarError = it.message }

    /**
     * Zkontroluje, že každý budoucí termín má událost ve vybraném kalendáři. Chybějící zapíše,
     * událost v jiném (dříve vybraném) kalendáři přesune. Vrací počet opravených a chybu, pokud nějaká byla.
     *
     * Při synchronizaci zapisuje jen telefon, který termín uložil. Ostatní si jeho událost najdou podle
     * značky, až ji Google Kalendář přinese. [force] dopíše i cizí chybějící (ruční kontrola v Nastavení).
     */
    suspend fun syncCalendar(from: LocalDate = LocalDate.now(), force: Boolean = false): Pair<Int, String?> = calendarMutex.withLock {
        val target = settings.calendarId
        if (!calendar.hasPermission()) return 0 to null
        syncDao.pendingEventDeletes().forEach { id ->
            if (runCatching { calendar.deleteEvent(id) }.isSuccess) syncDao.eventDeleted(id)
        }
        if (target < 0) return 0 to null
        val events = calendar.appEvents(target, from)
        var fixed = 0
        var error: String? = null
        for (a in dao.inRange(from.atStartOfDay().toKey(), Long.MAX_VALUE)) {
            val current = a.calendarEventId?.let { calendar.calendarOfEvent(it) }
            val mine = device.ownsEvent(a.calendarDevice)
            if (current == target) {
                // Události ze starší verze aplikace nemají značku, podle které je poznají ostatní telefony.
                val description = events[a.calendarEventId]
                if (mine && description != null && !description.contains(marker(a))) {
                    runCatching { calendar.updateDescription(a.calendarEventId!!, eventDescription(a)) }
                }
                continue
            }
            val found = events.entries.firstOrNull { it.value.contains(marker(a)) }?.key
            if (found == null && !mine && !force) continue
            if (current != null && mine) runCatching { calendar.deleteEvent(a.calendarEventId!!) }
            if (found != null) {
                dao.setEvent(a.id, found, a.calendarDevice)
            } else {
                writeToCalendar(a).fold({ fixed++ }, { error = it.message })
            }
        }
        fixed to error
    }

    /** Zapsal událost termínu tento telefon? */
    fun ownsEvent(a: Appointment): Boolean = device.ownsEvent(a.calendarDevice)

    /** Přepíše popis události podle termínu (např. nová cena), pokud ji zapsal tento telefon. */
    fun refreshEvent(a: Appointment) {
        val event = a.calendarEventId ?: return
        if (ownsEvent(a)) runCatching { calendar.updateDescription(event, eventDescription(a)) }
    }

    /** Číslo události v tomto telefonu, i když ji zapsal jiný a zatím nebyla dohledaná. */
    private fun eventOf(a: Appointment): Long? = a.calendarEventId ?: runCatching {
        calendar.appEvents(settings.calendarId, a.start.toLocalDate()).entries.firstOrNull { it.value.contains(marker(a)) }?.key
    }.getOrNull()

    /** Smaže všechny termíny z aplikace i jejich události v kalendáři. Vrací počet smazaných termínů. */
    suspend fun deleteAll(): Int {
        val all = dao.all()
        all.forEach { a -> a.calendarEventId?.let { runCatching { calendar.deleteEvent(it) } } }
        // Pojistka: i události aplikace, ke kterým už termín v databázi není.
        runCatching { calendar.deleteAppEvents(settings.calendarId) }
        dao.deleteAll()
        return all.size
    }

    /**
     * Uloží úpravu termínu (jiné úkony nebo čas). Událost v kalendáři se nahradí novou.
     * Při změně začátku se připomínka pošle znovu.
     */
    suspend fun reschedule(old: Appointment, updated: Appointment): Appointment {
        eventOf(old)?.let { runCatching { calendar.deleteEvent(it) } }
        val timeChanged = old.startKey != updated.startKey
        var a = updated.copy(id = old.id, calendarEventId = null, calendarDevice = null, createdAt = old.createdAt, uid = old.uid)
        if (timeChanged && a.reminderStatus in setOf(ReminderStatus.SENT, ReminderStatus.FAILED)) {
            a = a.copy(reminderStatus = ReminderStatus.PENDING, reminderSentAt = null, reminderError = null)
        }
        dao.update(a)
        return writeToCalendar(a).getOrDefault(a)
    }

    /** Zruší termín a smaže ho z kalendáře. */
    suspend fun cancel(a: Appointment) {
        eventOf(a)?.let { runCatching { calendar.deleteEvent(it) } }
        dao.delete(a)
    }

    suspend fun update(a: Appointment) = dao.update(a)

    private fun eventTitle(a: Appointment) = "${a.clientName} – ${a.servicesLabel}"

    private fun eventDescription(a: Appointment) = buildString {
        appendLine("${a.servicesLabel} (${a.length.label.lowercase()} vlasy)")
        appendLine("${formatPrice(a.price)}, ${formatMinutes(a.durationMin)}")
        if (a.phone.isNotBlank()) appendLine("Tel.: ${a.phone}")
        if (a.note.isNotBlank()) appendLine(a.note)
        append(marker(a))
    }

    private fun marker(a: Appointment) = "${CalendarRepository.EVENT_MARKER}${a.uid}]"
}
