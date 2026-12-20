package cz.hairmony.data

import cz.hairmony.core.Booking
import cz.hairmony.core.Interval
import cz.hairmony.core.formatMinutes
import cz.hairmony.core.formatPrice
import java.time.LocalDate

/** Termíny: databáze v telefonu + zápis do kalendáře. */
class AppointmentRepository(
    private val dao: AppointmentDao,
    private val calendar: CalendarRepository,
    private val settings: AppSettings,
) {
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
        val updated = a.copy(calendarEventId = eventId)
        dao.update(updated)
        lastCalendarError = null
        updated
    }.onFailure { lastCalendarError = it.message }

    /**
     * Zkontroluje, že každý budoucí termín má událost ve vybraném kalendáři. Chybějící zapíše,
     * událost v jiném (dříve vybraném) kalendáři přesune. Vrací počet opravených a chybu, pokud nějaká byla.
     */
    suspend fun syncCalendar(from: LocalDate = LocalDate.now()): Pair<Int, String?> {
        val target = settings.calendarId
        if (target < 0 || !calendar.hasPermission()) return 0 to null
        var fixed = 0
        var error: String? = null
        for (a in dao.inRange(from.atStartOfDay().toKey(), Long.MAX_VALUE)) {
            val current = a.calendarEventId?.let { calendar.calendarOfEvent(it) }
            if (current == target) continue
            if (current != null) a.calendarEventId?.let { runCatching { calendar.deleteEvent(it) } }
            writeToCalendar(a).fold({ fixed++ }, { error = it.message })
        }
        return fixed to error
    }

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
        old.calendarEventId?.let { runCatching { calendar.deleteEvent(it) } }
        val timeChanged = old.startKey != updated.startKey
        var a = updated.copy(id = old.id, calendarEventId = null, createdAt = old.createdAt)
        if (timeChanged && a.reminderStatus in setOf(ReminderStatus.SENT, ReminderStatus.FAILED)) {
            a = a.copy(reminderStatus = ReminderStatus.PENDING, reminderSentAt = null, reminderError = null)
        }
        dao.update(a)
        return writeToCalendar(a).getOrDefault(a)
    }

    /** Zruší termín a smaže ho z kalendáře. */
    suspend fun cancel(a: Appointment) {
        a.calendarEventId?.let { runCatching { calendar.deleteEvent(it) } }
        dao.delete(a)
    }

    suspend fun update(a: Appointment) = dao.update(a)

    private fun eventTitle(a: Appointment) = "${a.clientName} – ${a.servicesLabel}"

    private fun eventDescription(a: Appointment) = buildString {
        appendLine("${a.servicesLabel} (${a.length.label.lowercase()} vlasy)")
        appendLine("${formatPrice(a.price)}, ${formatMinutes(a.durationMin)}")
        if (a.phone.isNotBlank()) appendLine("Tel.: ${a.phone}")
        if (a.note.isNotBlank()) appendLine(a.note)
        append("${CalendarRepository.EVENT_MARKER}${a.id}]")
    }
}
