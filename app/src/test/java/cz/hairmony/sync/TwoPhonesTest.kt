package cz.hairmony.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cz.hairmony.core.CatalogEdits
import cz.hairmony.core.ChemRow
import cz.hairmony.core.ChemType
import cz.hairmony.core.HairLength
import cz.hairmony.core.ImportedClient
import cz.hairmony.core.ImportedHistory
import cz.hairmony.core.ImportReport
import cz.hairmony.core.TimeRange
import cz.hairmony.data.Appointment
import cz.hairmony.data.ClientNote
import cz.hairmony.data.HistoryVisit
import cz.hairmony.data.ReminderStatus
import cz.hairmony.data.toKey
import cz.hairmony.sms.ReminderService
import cz.hairmony.sms.SmsSender
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random

/** Dva telefony se stejným Google účtem a kalendářem. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TwoPhonesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val cloud = FakeCloud()
    private val google = FakeGoogleCalendar()
    private var now = 1_000_000L
    private val a = phone("a", 1_000)
    private val b = phone("b", 50_000)
    private val day = LocalDate.now().plusDays(3)

    private fun phone(name: String, offset: Long) = FakePhone(context, name, cloud, google, offset) { now++ }

    private fun appointment(name: String, hour: Int = 9, day: LocalDate = this.day) = Appointment(
        clientName = name, phone = "+420600000001", startKey = day.atTime(hour, 0).toKey(), phases = "W30", durationMin = 30,
        hairLength = "kratke", items = "strih:1:", servicesLabel = "Střih", price = 300,
    )

    /** Synchronizace aplikace i Google Kalendáře, dokud se nic nemění. */
    private suspend fun settle() = repeat(3) {
        listOf(a, b).forEach {
            it.calendar.googleSync()
            if (it.device.enabled) assertTrue(it.sync.status.value.error, it.sync())
            it.appointments.syncCalendar()
            assertNull(it.sync.status.value.error)
        }
    }

    private suspend fun connect() {
        a.sync.enable(replaceLocal = false)
        b.sync.enable(replaceLocal = false)
        settle()
    }

    private suspend fun assertSame() {
        assertEquals(a.data.export(), b.data.export())
        // V kalendáři je každý termín právě jednou.
        assertEquals(a.all().map { "${it.clientName} – Střih" to it.start }.toSet(), google.events.values.map { it.title to it.start }.toSet())
        assertEquals(a.all().size, google.events.size)
    }

    @Test
    fun `termin z jednoho telefonu je v druhem a v kalendari jednou`() = runBlocking {
        connect()
        a.appointments.create(appointment("Nováková"))
        settle()
        assertEquals("Nováková", b.all().single().clientName)
        assertSame()

        b.appointments.reschedule(b.all().single(), appointment("Nováková", 11))
        settle()
        assertEquals(LocalTime.of(11, 0), a.all().single().start.toLocalTime())
        assertSame()

        a.appointments.cancel(a.all().single())
        settle()
        assertTrue(b.all().isEmpty())
        assertSame()
    }

    @Test
    fun `druhy telefon udalost nezapise ani kdyz ji google jeste neprinesl`() = runBlocking {
        connect()
        a.appointments.create(appointment("Nováková"))
        a.sync(); b.sync()
        b.appointments.syncCalendar()
        settle()
        assertSame()
    }

    @Test
    fun `uprava a zruseni v druhem telefonu driv nez dorazi kalendar`() = runBlocking {
        connect()
        a.appointments.create(appointment("Nováková"))
        a.appointments.create(appointment("Malá", 13))
        a.sync(); b.sync()
        b.appointments.reschedule(b.all().first { it.clientName == "Nováková" }, appointment("Nováková", 15))
        b.appointments.cancel(b.all().first { it.clientName == "Malá" })
        settle()
        assertEquals(1, a.all().size)
        assertSame()
    }

    @Test
    fun `soubezna uprava stejneho terminu nenecha dve udalosti`() = runBlocking {
        connect()
        a.appointments.create(appointment("Nováková"))
        settle()
        cloud.offline = true
        a.appointments.reschedule(a.all().single(), appointment("Nováková", 10))
        b.appointments.reschedule(b.all().single(), appointment("Nováková", 14))
        assertFalse(a.sync())
        assertFalse(b.sync())
        cloud.offline = false
        settle()
        assertEquals(1, a.all().size)
        assertSame()
    }

    @Test
    fun `termin zapsany bez pristupu ke kalendari doplni hlavni telefon`() = runBlocking {
        connect()
        b.settings.calendarId = -1
        b.appointments.create(appointment("Nováková"))
        settle()
        assertEquals(1, google.events.size)
    }

    @Test
    fun `pripomina jen jeden telefon a odeslana sms zustane odeslana`() = runBlocking {
        connect()
        assertTrue(a.device.sendsReminders)
        assertFalse(b.device.sendsReminders)

        a.appointments.create(appointment("Nováková"))
        settle()
        a.db.appointments().setReminder(a.all().single().id, ReminderStatus.SENT, 5L, null)
        a.sync()
        // Úprava poznámky v druhém telefonu, který o odeslání ještě neví.
        b.appointments.reschedule(b.all().single(), b.all().single().copy(note = "přijde s dcerou"))
        settle()
        listOf(a, b).forEach {
            assertEquals(ReminderStatus.SENT, it.all().single().reminderStatus)
            assertEquals("přijde s dcerou", it.all().single().note)
        }
        assertSame()

        b.sync.takeSms()
        settle()
        assertFalse(a.device.sendsReminders)
        assertTrue(b.device.sendsReminders)
    }

    @Test
    fun `kartoteka chemie pracovni doba a nastaveni`() = runBlocking {
        connect()
        val id = a.db.clients().ensureClient("Nováková", "+420600000001")
        a.db.clients().ensureClient("Bez telefonu", "")
        a.db.clients().insertVisits(
            listOf(
                HistoryVisit(
                    clientId = id, startKey = 5, durationMin = 60, code = "BS", serviceIds = "barveni,strih",
                    servicesLabel = "Barvení", title = "BS Nováková", recipe = "6/00 40g", lowDemand = true,
                ),
            ),
        )
        a.db.clients().insertNotes(listOf(ClientNote(clientId = id, epochDay = 100, otherDates = "", text = "alergie")))
        a.db.chemistry().replaceVisit("+420600000001", 5, listOf(ChemRow("6/00", 40.0, ChemType.BARVA, 30, 6.0, 60.0, "")))
        a.hours.set(day, listOf(TimeRange(LocalTime.of(8, 0), LocalTime.of(10, 0))))
        a.settings.salonPhone = "777 000 111"
        settle()
        assertEquals(a.data.export(), b.data.export())
        assertEquals(2, b.db.clients().count())
        assertEquals("777 000 111", b.settings.salonPhone)
        assertEquals(a.hours.exceptions.value, b.hours.exceptions.value)

        // Úprava karty v druhém telefonu nesmí změnit její číslo v prvním (má ji třeba otevřenou).
        b.db.clients().setPhone(b.db.clients().byName("Bez telefonu")!!.id, "+420600000002")
        b.db.clients().insertNotes(listOf(ClientNote(clientId = b.db.clients().byName("Nováková")!!.id, epochDay = 101, otherDates = "", text = "x")))
        b.hours.clear(day)
        settle()
        assertEquals(id, a.db.clients().byName("Nováková")!!.id)
        assertEquals(2, a.db.clients().notes(id).size)
        assertEquals("+420600000002", a.db.clients().byName("Bez telefonu")!!.phone)
        assertTrue(a.hours.exceptions.value.isEmpty())
        assertEquals(a.data.export(), b.data.export())

        a.db.clients().clearAll()
        settle()
        assertEquals(0, b.db.clients().count())
    }

    @Test
    fun `stejna kartoteka nactena znovu nic nenahrava`() = runBlocking {
        val history = history("Nováková", "Malá")
        a.db.clients().replaceAll(history)
        connect()
        val writes = cloud.writes
        a.db.clients().replaceAll(history)
        settle()
        assertEquals(writes, cloud.writes)
        assertEquals(2, b.db.clients().count())
    }

    @Test
    fun `spojeni dvou telefonu se stejnymi daty nic nezdvoji a nic neztrati`() = runBlocking {
        val uids = LegacyUids()
        val uids2 = LegacyUids()
        fun old(name: String, hour: Int, u: LegacyUids) =
            appointment(name, hour).let { it.copy(uid = u.next(it.startKey, it.phone, it.clientName)) }
        a.appointments.create(old("Nováková", 9, uids))
        b.appointments.create(old("Nováková", 9, uids2))
        b.appointments.create(old("Jen v B", 12, uids2))
        connect()
        assertEquals(2, a.all().size)
        assertSame()
    }

    @Test
    fun `pripojeni s nahrazenim smaze data telefonu i jeho udalosti`() = runBlocking {
        a.appointments.create(appointment("Nováková"))
        b.appointments.create(appointment("Zkušební", 12))
        a.sync.enable(replaceLocal = false)
        assertEquals(1, b.sync.otherPhones().single().appointments)
        b.sync.enable(replaceLocal = true)
        settle()
        assertEquals("Nováková", b.all().single().clientName)
        assertSame()
        assertTrue("původní data zůstala v kopii", cloud.files.values.any { "pred-pripojenim" in it.first })
    }

    @Test
    fun `obnova vrati smazane terminy v obou telefonech i v kalendari`() = runBlocking {
        connect()
        a.appointments.create(appointment("Nováková"))
        a.appointments.create(appointment("Malá", 13))
        a.db.clients().replaceAll(history("Nováková"))
        settle()
        val file = a.sync.exportFile()
        a.appointments.deleteAll()
        a.db.clients().clearAll()
        settle()
        assertTrue(b.all().isEmpty())

        assertEquals(2, a.sync.importFile(file))
        settle()
        assertEquals(2, b.all().size)
        assertEquals(1, b.db.clients().count())
        assertSame()
    }

    @Test
    fun `denni kopie jde obnovit`() = runBlocking {
        a.appointments.create(appointment("Nováková"))
        a.sync.enable(replaceLocal = false)
        a.appointments.deleteAll()
        a.sync()
        a.sync.restore(a.sync.restorePoints().last())
        assertEquals("Nováková", a.all().single().clientName)
        assertEquals(1, cloud.files.values.count { it.first.contains("pred-obnovou") || it.first.startsWith("zaloha-") })
    }

    @Test
    fun `poskozeny soubor jen ohlasi chybu`() = runBlocking {
        connect()
        cloud.write("telefon-x", "{rozbité")
        a.sync()
        assertTrue(a.sync.status.value.error != null)
        assertFalse(a.sync.status.value.busy)
    }

    @Test
    fun `bez zmeny se nic nenahrava`() = runBlocking {
        a.appointments.create(appointment("Nováková"))
        connect()
        val writes = cloud.writes
        settle()
        assertEquals(writes, cloud.writes)
    }

    @Test
    fun `databaze prenesena do noveho telefonu zapomene cizi cisla udalosti`() = runBlocking {
        a.appointments.create(appointment("Nováková"))
        a.db.sync().setMeta(SyncMeta("device", "stary-telefon"))
        a.data.ensureOwnDatabase()
        assertNull(a.all().single().calendarEventId)
        a.calendar.googleSync()
        a.appointments.syncCalendar()
        a.calendar.googleSync()
        assertEquals(1, google.events.size)
    }

    private fun setPrice(p: FakePhone, id: String, price: Int) {
        val s = p.catalog.current.service(id)
        p.catalog.set(CatalogEdits.serviceKey(id), CatalogEdits.encode(s.copy(priceByLength = s.priceByLength + (HairLength.SHORT to price))))
    }

    private fun price(p: FakePhone, id: String) = p.catalog.current.service(id).priceByLength[HairLength.SHORT]

    @Test
    fun `cenik a bezny tyden se prenesou a jdou vratit`() = runBlocking {
        val original = a.catalog.base
        connect()
        setPrice(a, "strih", 290)
        b.catalog.set(CatalogEdits.hoursKey(DayOfWeek.MONDAY), "09:00-12:00")
        setPrice(b, "myti", 70)
        settle()
        assertEquals(290, price(b, "strih"))
        assertEquals(70, price(a, "myti"))
        assertEquals(listOf(TimeRange(LocalTime.of(9, 0), LocalTime.of(12, 0))), a.catalog.current.schedule.hoursFor(DayOfWeek.MONDAY))
        assertSame()

        // Původní hodnoty v jednom telefonu platí i v druhém.
        b.catalog.set(CatalogEdits.serviceKey("strih"), null)
        a.catalog.set(CatalogEdits.serviceKey("myti"), null)
        a.catalog.set(CatalogEdits.hoursKey(DayOfWeek.MONDAY), null)
        settle()
        assertEquals(original, a.catalog.current)
        assertEquals(original, b.catalog.current)
    }

    @Test
    fun `ucet pro qr platby se prenese a telefon bez nej ho nesmaze`() = runBlocking {
        a.settings.paymentAccount = "1265098001/5500"
        assertTrue("paymentAccount" !in b.settings.toMap())
        connect()
        assertEquals("1265098001/5500", a.settings.paymentAccount)
        assertEquals("1265098001/5500", b.settings.paymentAccount)

        // Vymazání se přenese taky.
        b.settings.paymentAccount = ""
        settle()
        assertEquals("", a.settings.paymentAccount)
    }

    @Test
    fun `novy telefon prevezme cenik a obnova vrati starsi`() = runBlocking {
        a.appointments.create(appointment("Nováková"))
        setPrice(a, "strih", 290)
        a.settings.calendarRef = "salon@example.com|Kadeřnictví"
        a.sync.enable(replaceLocal = false)
        val file = a.sync.exportFile()
        setPrice(b, "myti", 1)
        b.sync.enable(replaceLocal = true)
        assertEquals(290, price(b, "strih"))
        assertEquals(b.catalog.base.service("myti"), b.catalog.current.service("myti"))
        assertEquals("salon@example.com|Kadeřnictví", b.settings.calendarRef)

        setPrice(a, "strih", 350)
        settle()
        assertEquals(350, price(b, "strih"))
        a.sync.importFile(file)
        settle()
        assertEquals(290, price(a, "strih"))
        assertEquals(290, price(b, "strih"))
    }

    private val sms = mutableListOf<String>()
    private val sender = object : SmsSender(context) {
        override fun send(number: String, text: String) {
            sms += number
        }
    }

    /** Připomínky zítřejších termínů v 17:00. */
    private fun reminders(p: FakePhone): ReminderService {
        return ReminderService(p.db.appointments(), p.settings, sender, p.catalog.base.rules.reminderTime, p.device) { p.sync() }
    }

    @Test
    fun `sms odejde jen jednou a ne ke zrusenemu terminu`() = runBlocking {
        connect()
        a.appointments.create(appointment("Nováková"))
        a.appointments.create(appointment("Zrušená", 13))
        settle()
        b.appointments.cancel(b.all().first { it.clientName == "Zrušená" })
        b.sync()
        val time = day.minusDays(1).atTime(17, 0)
        assertEquals(0, reminders(b).sendDue(time))
        assertEquals(1, reminders(a).sendDue(time))
        settle()
        assertEquals(0, reminders(a).sendDue(time))
        b.sync.takeSms()
        settle()
        assertEquals(0, reminders(b).sendDue(time))
        assertEquals(1, sms.size)
    }

    @Test
    fun `nahodna prace na dvou telefonech skonci stejne a bez udalosti navic`() = runBlocking {
        connect()
        val r = Random(7)
        var hour = 0
        fun next() = appointment("K${r.nextInt(1000)}", hour % 24, day.plusDays(hour++ / 24L))
        repeat(400) { step ->
            val p = if (r.nextBoolean()) a else b
            val existing = p.all().randomOrNull(r)
            when (r.nextInt(8)) {
                0 -> p.appointments.create(next())
                1, 2 -> existing?.let { p.appointments.reschedule(it, next()) }
                3 -> existing?.let { p.appointments.cancel(it) }
                4, 5 -> p.sync()
                6 -> p.calendar.googleSync()
                else -> p.appointments.syncCalendar()
            }
            if (step % 40 == 39) {
                settle()
                assertSame()
            }
        }
    }

    private fun history(vararg names: String) = ImportedHistory(
        clients = names.mapIndexed { i, n -> ImportedClient("j:$i", n, "+42060000000$i", "", emptyList(), true) },
        visits = emptyList(),
        report = ImportReport(0, 0, 0, 0, 0, 0, 0, emptyMap(), emptyMap(), emptyMap()),
    )
}
