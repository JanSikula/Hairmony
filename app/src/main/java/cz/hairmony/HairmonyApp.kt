package cz.hairmony

import android.app.Application
import android.content.Context
import androidx.room.Room
import cz.hairmony.calls.CallLogReader
import cz.hairmony.calls.CallMonitor
import cz.hairmony.core.Catalog
import cz.hairmony.core.CatalogParser
import cz.hairmony.data.AppDatabase
import cz.hairmony.data.AppSettings
import cz.hairmony.data.AppointmentRepository
import cz.hairmony.data.Backup
import cz.hairmony.data.CalendarRepository
import cz.hairmony.data.CallerLookup
import cz.hairmony.data.ClientCards
import cz.hairmony.data.ContactsWriter
import cz.hairmony.data.FutureMigration
import cz.hairmony.data.HistoryImporter
import cz.hairmony.data.HolidayStore
import cz.hairmony.data.MIGRATION_1_2
import cz.hairmony.data.MIGRATION_2_3
import cz.hairmony.data.MIGRATION_3_4
import cz.hairmony.data.MIGRATION_4_5
import cz.hairmony.data.MIGRATION_5_6
import cz.hairmony.data.WorkHoursStore
import cz.hairmony.sms.ReminderService
import cz.hairmony.sms.ReminderWorker
import cz.hairmony.sms.SmsSender
import cz.hairmony.sync.DeviceStore
import cz.hairmony.sync.DriveStore
import cz.hairmony.sync.GoogleAuth
import cz.hairmony.sync.SyncData
import cz.hairmony.sync.SyncManager
import cz.hairmony.sync.SyncWorker
import cz.hairmony.sync.migration6to7
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class HairmonyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ReminderWorker.ensureScheduled(this, container.reminders.reminderTime)
        startSync()
    }

    /** Každá změna dat se do pár vteřin uloží na Google Disk (když je synchronizace zapnutá). */
    private fun startSync() {
        val soon = { SyncWorker.soon(this) }
        container.sync.watchDatabase(soon)
        container.settings.onChange { container.sync.changed(soon) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch { container.workHours.exceptions.drop(1).collect { container.sync.changed(soon) } }
        scope.launch { container.device.enabledFlow.collect { SyncWorker.schedule(this@HairmonyApp, it) } }
    }
}

/** Všechny sdílené části aplikace na jednom místě. */
class AppContainer(context: Context) {
    val device = DeviceStore(context)
    val catalog: Catalog = CatalogParser.parse(
        context.assets.open("sluzby.json").bufferedReader().use { it.readText() },
    )
    val db: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "hairmony.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, migration6to7(device.id))
        .build()
    val settings = AppSettings(context)
    val workHours = WorkHoursStore(context)
    val calendar = CalendarRepository(context)
    val holidays = HolidayStore(calendar)
    val sms = SmsSender(context)
    val appointments = AppointmentRepository(db.appointments(), calendar, settings, db.sync(), device)
    val sync = SyncManager(
        db,
        SyncData(db, settings, workHours, device),
        device,
        DriveStore(GoogleAuth(context, device)),
        syncCalendar = { appointments.syncCalendar() },
    )
    val reminders = ReminderService(db.appointments(), settings, sms, catalog, device) { sync.sync() }
    val backup = Backup(db.appointments(), db.chemistry(), settings, workHours, sync, device)
    val history = HistoryImporter(db.clients(), db.chemistry())
    val clientCards = ClientCards(db)
    val contacts = ContactsWriter(context)
    val calls = CallMonitor(context)
    val callLog = CallLogReader(context, calls)
    val callers = CallerLookup(db.clients(), db.appointments(), catalog)
    val migration = FutureMigration(db.clients(), db.appointments(), appointments, catalog)

    /** Uloží nového klienta do Google kontaktů (účet vybraného kalendáře). Vrací chybu nebo null. */
    fun saveContact(name: String, phone: String): String? {
        val account = runCatching {
            calendar.writableCalendars().firstOrNull { it.id == settings.calendarId }?.account
        }.getOrNull()
        return contacts.insert(name.trim(), phone.trim(), account)
    }
}
