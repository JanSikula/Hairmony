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

class HairmonyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        ReminderWorker.ensureScheduled(this, container.reminders.reminderTime)
    }
}

/** Všechny sdílené části aplikace na jednom místě. */
class AppContainer(context: Context) {
    val catalog: Catalog = CatalogParser.parse(
        context.assets.open("sluzby.json").bufferedReader().use { it.readText() },
    )
    val db: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "hairmony.db")
        .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
        .build()
    val settings = AppSettings(context)
    val workHours = WorkHoursStore(context)
    val calendar = CalendarRepository(context)
    val holidays = HolidayStore(calendar)
    val sms = SmsSender(context)
    val appointments = AppointmentRepository(db.appointments(), calendar, settings)
    val reminders = ReminderService(db.appointments(), settings, sms, catalog)
    val backup = Backup(db.appointments(), db.chemistry(), settings, workHours)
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
