package cz.hairmony.sync

import android.content.Context
import androidx.room.Room
import cz.hairmony.data.AppDatabase
import cz.hairmony.data.AppSettings
import cz.hairmony.data.Appointment
import cz.hairmony.data.AppointmentRepository
import cz.hairmony.data.CalendarRepository
import cz.hairmony.data.CatalogStore
import cz.hairmony.data.ClientCards
import cz.hairmony.data.PriceUpdate
import cz.hairmony.data.WorkHoursStore
import cz.hairmony.eet.EetStore
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime

/** Google Disk v paměti. */
class FakeCloud : CloudStore {
    val files = LinkedHashMap<String, Pair<String, String>>()
    var offline = false
    var writes = 0
    private var next = 0
    private val stamps = HashMap<String, Int>()

    private fun check() {
        if (offline) throw IOException("offline")
    }

    override suspend fun list(): List<CloudFile> {
        check()
        return files.map { (id, f) -> CloudFile(id, f.first, stamps[id].toString()) }
    }

    override suspend fun read(id: String): String {
        check()
        return files.getValue(id).second
    }

    override suspend fun write(name: String, text: String, id: String?) {
        check()
        writes++
        val key = id ?: "f${next++}"
        files[key] = name to text
        stamps.merge(key, 1, Int::plus)
    }

    override suspend fun delete(id: String) {
        files.remove(id)
    }

    override suspend fun account() = "salon@example.com"
}

data class FakeEvent(val key: Int, val title: String, val description: String, val start: LocalDateTime)

/** Google Kalendář: společný obsah, který se do telefonu dostane až s [FakeCalendar.googleSync]. */
class FakeGoogleCalendar {
    val events = LinkedHashMap<Int, FakeEvent>()
    val removed = HashSet<Int>()
    var next = 1
}

/** Kalendář jednoho telefonu. Čísla událostí jsou v každém telefonu jiná. */
class FakeCalendar(context: Context, private val google: FakeGoogleCalendar, private val offset: Long) : CalendarRepository(context) {
    private val local = LinkedHashMap<Long, FakeEvent>()
    private val deleted = HashSet<Int>()

    fun googleSync() {
        deleted.forEach { google.events.remove(it) }
        google.removed += deleted
        deleted.clear()
        local.values.forEach { e -> if (e.key !in google.events && e.key !in google.removed) google.events[e.key] = e }
        val known = local.values.associateBy { it.key }
        local.entries.removeAll { it.value.key !in google.events }
        local.entries.forEach { it.setValue(google.events.getValue(it.value.key)) }
        google.events.values.filter { it.key !in known }.forEach { local[offset + google.next++] = it }
    }

    override fun hasPermission() = true
    override fun insertEvent(calendarId: Long, title: String, description: String, start: LocalDateTime, end: LocalDateTime): Long {
        val key = -(google.next++)
        local[offset + google.next] = FakeEvent(key, title, description, start)
        return offset + google.next++
    }

    override fun calendarOfEvent(eventId: Long): Long? = if (eventId in local) 1 else null
    override fun deleteEvent(eventId: Long) {
        local.remove(eventId)?.let { deleted += it.key }
    }

    override fun appEvents(calendarId: Long, from: LocalDate) =
        local.filterValues { it.start >= from.atStartOfDay() }.mapValues { it.value.description }

    override fun updateDescription(eventId: Long, description: String) {
        val e = local.getValue(eventId).copy(description = description)
        local[eventId] = e
        google.events[e.key] = e
    }

    override fun deleteAppEvents(calendarId: Long): Int = local.keys.toList().onEach(::deleteEvent).size
}

/** Celý telefon s aplikací, databází v paměti a kalendářem. */
class FakePhone(context: Context, name: String, val cloud: FakeCloud, google: FakeGoogleCalendar, offset: Long, clock: () -> Long) {
    val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    val device = DeviceStore(context, "sync-$name")
    val settings = AppSettings(context, "settings-$name").apply { calendarId = 1 }
    val hours = WorkHoursStore(context, "hours-$name")
    val catalog = CatalogStore(context, "cenik-$name")
    val eetStore = EetStore(context, "eet-$name")
    val calendar = FakeCalendar(context, google, offset)
    val appointments = AppointmentRepository(db.appointments(), calendar, settings, db.sync(), device)
    val cards = ClientCards(db, appointments)
    val data = SyncData(db, settings, hours, catalog, device, eetStore)
    val sync = SyncManager(db, data, device, cloud, { appointments.syncCalendar() }, clock).also { it.watchDatabase { } }

    /** Totéž co změna dat ohlášená databází, v testu hned. */
    suspend fun sync(): Boolean {
        sync.changed { }
        return sync.sync()
    }

    val priceUpdate = PriceUpdate(db.appointments(), db.eet(), appointments, settings, catalog, hours) { emptyMap() }

    suspend fun all(): List<Appointment> = db.appointments().all()
}
