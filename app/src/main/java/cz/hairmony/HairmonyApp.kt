package cz.hairmony

import android.app.Application
import android.content.Context
import androidx.room.Room
import cz.hairmony.calls.CallLogReader
import cz.hairmony.calls.CallMonitor
import cz.hairmony.data.AppDatabase
import cz.hairmony.data.AppSettings
import cz.hairmony.data.AppointmentRepository
import cz.hairmony.data.Backup
import cz.hairmony.data.CalendarRepository
import cz.hairmony.data.CallerLookup
import cz.hairmony.data.CatalogStore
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
import cz.hairmony.data.MIGRATION_8_9
import cz.hairmony.data.PriceUpdate
import cz.hairmony.data.StatisticsLoader
import cz.hairmony.data.WorkHoursStore
import cz.hairmony.eet.AndroidEetKeys
import cz.hairmony.eet.EetClient
import cz.hairmony.eet.EetKeys
import cz.hairmony.eet.EetService
import cz.hairmony.eet.EetStore
import cz.hairmony.eet.EetWorker
import cz.hairmony.eet.MIGRATION_7_8
import cz.hairmony.eet.VisitPayment
import cz.hairmony.print.ReceiptPrinter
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

/** Otevřená jen kvůli testům obrazovek, které si před startem připraví WorkManager. */
open class HairmonyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ReminderWorker.ensureScheduled(this, container.reminders.reminderTime)
        EetWorker.ensureScheduled(this)
        startSync()
        // Až po startSync, aby se nové ceny rovnou synchronizovaly. Když se nepovede, zkusí se při dalším spuštění.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { runCatching { container.priceUpdate.runOnce() } }
    }

    /** Každá změna dat se do pár vteřin uloží na Google Disk (když je synchronizace zapnutá). */
    private fun startSync() {
        val soon = { SyncWorker.soon(this) }
        container.sync.watchDatabase(soon)
        container.settings.onChange { container.sync.changed(soon) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch { container.workHours.exceptions.drop(1).collect { container.sync.changed(soon) } }
        scope.launch { container.catalog.flow.drop(1).collect { container.sync.changed(soon) } }
        scope.launch { container.eetStore.flow.drop(1).collect { container.sync.changed(soon) } }
        scope.launch { container.device.enabledFlow.collect { SyncWorker.schedule(this@HairmonyApp, it) } }
    }
}

/** Všechny sdílené části aplikace na jednom místě. */
class AppContainer(context: Context) {
    val device = DeviceStore(context)
    val catalog = CatalogStore(context)
    val db: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "hairmony.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, migration6to7(device.id), MIGRATION_7_8, MIGRATION_8_9)
        .build()
    val settings = AppSettings(context)
    val workHours = WorkHoursStore(context)
    val eetStore = EetStore(context)
    val eetKeys: EetKeys = AndroidEetKeys()
    val eet = EetService(db, eetStore, eetKeys, device, EetClient(), retryLater = { EetWorker.whenOnline(context) })
    val printer = ReceiptPrinter(context)
    val calendar = CalendarRepository(context)
    val holidays = HolidayStore(calendar)
    val sms = SmsSender(context)
    val appointments = AppointmentRepository(db.appointments(), calendar, settings, db.sync(), device)
    val priceUpdate = PriceUpdate(db.appointments(), db.eet(), appointments, settings, catalog, workHours) { holidays.days.value }
    val payment = VisitPayment(appointments, eet)
    val sync = SyncManager(
        db,
        SyncData(db, settings, workHours, catalog, device, eetStore),
        device,
        DriveStore(GoogleAuth(context, device)),
        syncCalendar = { appointments.syncCalendar() },
    )
    val reminders = ReminderService(db.appointments(), settings, sms, catalog.base.rules.reminderTime, device) { sync.sync() }
    val backup = Backup(db.appointments(), db.chemistry(), settings, workHours, sync, device)
    val history = HistoryImporter(db.clients(), db.chemistry())
    val clientCards = ClientCards(db, appointments)
    val statistics = StatisticsLoader(db) { catalog.current }
    val contacts = ContactsWriter(context)
    val calls = CallMonitor(context)
    val callLog = CallLogReader(context, calls)
    val callers = CallerLookup(db.clients(), db.appointments(), { catalog.current })
    val migration = FutureMigration(db.clients(), db.appointments(), appointments, { catalog.current })

    /**
     * Najde v telefonu kalendáře vybrané podle zálohy (nový telefon), když tu ještě žádný vybraný není, a u dřív
     * vybraných doplní jejich označení do zálohy. Volat mimo hlavní vlákno. Vrací true, když něco vybral.
     */
    fun adoptCalendars(): Boolean {
        val all = runCatching { calendar.readableCalendars() }.getOrDefault(emptyList())
        val writable = runCatching { calendar.writableCalendars() }.getOrDefault(emptyList())
        var adopted = false
        if (settings.calendarId < 0) {
            writable.firstOrNull { it.ref == settings.calendarRef }?.let {
                settings.calendarId = it.id
                adopted = true
            }
        } else if (settings.calendarRef.isEmpty()) {
            all.firstOrNull { it.id == settings.calendarId }?.let { settings.calendarRef = it.ref }
        }
        if (!settings.extraCalendarChosen) {
            all.firstOrNull { it.ref == settings.extraCalendarRef && it.id != settings.calendarId }?.let {
                settings.extraCalendarId = it.id
                adopted = true
            }
        } else if (settings.extraCalendarId >= 0 && settings.extraCalendarRef.isEmpty()) {
            all.firstOrNull { it.id == settings.extraCalendarId }?.let { settings.extraCalendarRef = it.ref }
        }
        return adopted
    }

    /** Uloží nového klienta do Google kontaktů (účet vybraného kalendáře). Vrací chybu nebo null. */
    fun saveContact(name: String, phone: String): String? {
        val account = runCatching {
            calendar.writableCalendars().firstOrNull { it.id == settings.calendarId }?.account
        }.getOrNull()
        return contacts.insert(name.trim(), phone.trim(), account)
    }
}
