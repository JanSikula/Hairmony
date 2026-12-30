package cz.hairmony.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cz.hairmony.core.CatalogEdits
import cz.hairmony.core.HairLength
import cz.hairmony.core.formatPrice
import cz.hairmony.data.Appointment
import cz.hairmony.data.Recalculation
import cz.hairmony.data.toKey
import cz.hairmony.eet.EetSaleRow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime

/** Přecenění objednaných termínů podle ceníku od 1. 1. 2027. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PriceUpdateTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val cloud = FakeCloud()
    private val google = FakeGoogleCalendar()
    private var clock = 1_000_000L
    private val a = FakePhone(context, "a", cloud, google, 1_000) { clock++ }
    private val b = FakePhone(context, "b", cloud, google, 50_000) { clock++ }
    private val now = LocalDateTime.of(2026, 12, 31, 12, 0)

    private fun appointment(name: String, start: LocalDateTime, items: String = "strih:1:", price: Int = 200) = Appointment(
        clientName = name, phone = "+420600000001", startKey = start.toKey(), phases = "W30", durationMin = 30,
        hairLength = "kratke", items = items, servicesLabel = "Střih", price = price,
    )

    private suspend fun prices(p: FakePhone) = p.all().associate { it.clientName to it.price }

    private fun sale(uid: String, amount: Long, appointment: String) = EetSaleRow(
        uid = uid, environment = "TEST", eic = "", unitId = "", registerId = "", number = uid, year = 2026, orderNo = 1,
        soldAt = 0, amount = amount, label = "", appointmentUid = appointment, stornoOf = null, device = "a", attempts = 0,
        lastAttemptAt = null, pok = null, acceptedAt = null, errorCode = null, error = null, warnings = null,
    )

    @Test
    fun `terminy od ledna dostanou novou cenu a jinak se nezmeni`() = runBlocking {
        val january = LocalDateTime.of(2027, 1, 4, 9, 0)
        a.appointments.create(appointment("Letos", LocalDateTime.of(2026, 12, 31, 23, 45)))
        a.appointments.create(appointment("Prvni", LocalDateTime.of(2027, 1, 1, 0, 0)))
        a.appointments.create(appointment("Leden", january))
        a.appointments.create(appointment("Ucesy", january.plusHours(2), "myti:1:;spolecensky_uces:1:90;melir_barevny:4:", 810))
        a.appointments.create(appointment("Neznamy", january.plusHours(5), "vlastni_neni:1:", 111))
        val before = a.all()

        assertEquals(3, a.priceUpdate.runOnce(now))
        // Mytí 60, účes 90 min po 600 Kč/h, 4 alobaly po 15 Kč.
        assertEquals(mapOf("Letos" to 200, "Prvni" to 230, "Leden" to 230, "Ucesy" to 1020, "Neznamy" to 111), prices(a))
        assertEquals(before.map { it.copy(price = 0) }, a.all().map { it.copy(price = 0) })
        a.calendar.googleSync()
        assertTrue(google.events.values.single { it.title.startsWith("Leden") }.description.contains(formatPrice(230)))
        assertTrue(google.events.values.single { it.title.startsWith("Letos") }.description.contains(formatPrice(200)))
        assertEquals(5, google.events.size)
    }

    @Test
    fun `probehle a zaplacene zustanou, stornovane se preceni`() = runBlocking {
        val day = LocalDateTime.of(2027, 1, 5, 9, 0)
        listOf("Probehly" to 0L, "Zaplaceny" to 2L, "Storno" to 4L).forEach { (n, h) -> a.appointments.create(appointment(n, day.plusHours(h))) }
        val uid = a.all().associate { it.clientName to it.uid }
        a.db.eet().insert(sale("1", 20_000, uid.getValue("Zaplaceny")))
        a.db.eet().insert(sale("2", 20_000, uid.getValue("Storno")))
        a.db.eet().insert(sale("3", -20_000, uid.getValue("Storno")))

        a.priceUpdate.runOnce(day.plusHours(1))
        assertEquals(mapOf("Probehly" to 200, "Zaplaceny" to 200, "Storno" to 230), prices(a))
    }

    @Test
    fun `preceni se jen jednou`() = runBlocking {
        a.priceUpdate.runOnce(now)
        a.appointments.create(appointment("Pozdejsi", LocalDateTime.of(2027, 2, 1, 9, 0)))
        assertEquals(0, a.priceUpdate.runOnce(now))
        assertEquals(mapOf("Pozdejsi" to 200), prices(a))
    }

    @Test
    fun `druhy telefon cenu prevezme a popis udalosti opravi ten, kdo ji zapsal`() = runBlocking {
        val settle: suspend () -> Unit = {
            repeat(3) {
                listOf(a, b).forEach {
                    it.calendar.googleSync()
                    assertTrue(it.sync.status.value.error, it.sync())
                    it.appointments.syncCalendar()
                }
            }
        }
        a.sync.enable(replaceLocal = false)
        b.sync.enable(replaceLocal = false)
        a.appointments.create(appointment("Leden", LocalDateTime.of(2027, 1, 4, 9, 0)))
        settle()
        b.priceUpdate.runOnce(now)
        settle()
        assertEquals(mapOf("Leden" to 230), prices(a))
        // Termín už má novou cenu z druhého telefonu, popis se přesto opraví.
        assertEquals(0, a.priceUpdate.runOnce(now))
        settle()
        assertEquals(prices(a), prices(b))
        assertTrue(google.events.values.single().description.contains(formatPrice(230)))
    }

    private fun edit(p: FakePhone, price: Int, work: Int) {
        val s = p.catalog.current.service("strih")
        val short = HairLength.SHORT
        p.catalog.set(
            CatalogEdits.serviceKey(s.id),
            CatalogEdits.encode(s.copy(priceByLength = s.priceByLength + (short to price), workMinByLength = s.workMinByLength + (short to work))),
        )
    }

    private fun strih(p: FakePhone) = p.catalog.current.service("strih").let { it.priceByLength[HairLength.SHORT] to it.workMinByLength[HairLength.SHORT] }

    @Test
    fun `ceny upravene pred zdrazenim se vrati na nove a pozdejsi uprava zustane`() = runBlocking {
        edit(a, 200, 25)
        a.appointments.create(appointment("Leden", LocalDateTime.of(2027, 1, 4, 9, 0)))
        a.priceUpdate.runOnce(now)
        assertEquals(230 to 25, strih(a))
        assertEquals(mapOf("Leden" to 230), prices(a))

        edit(a, 260, 25)
        a.priceUpdate.runOnce(now)
        assertEquals(260 to 25, strih(a))

        // Druhý telefon se aktualizuje později a cenu zadanou mezitím nepřepíše.
        a.sync.enable(replaceLocal = false)
        b.sync.enable(replaceLocal = false)
        assertTrue(a.sync())
        assertTrue(b.sync())
        b.priceUpdate.runOnce(now)
        assertEquals(260 to 25, strih(b))
    }

    @Test
    fun `uprava ceny a casu se promitne do budoucich terminu a hlasi kolize`() = runBlocking {
        // Pondělí 4. 1. (7–12, 13–15.30) a úterý 5. 1. (13–21).
        val monday = LocalDateTime.of(2027, 1, 4, 0, 0)
        a.appointments.create(appointment("Prvni", monday.plusHours(9)))
        a.appointments.create(appointment("Druhy", monday.plusHours(9).plusMinutes(30)))
        a.appointments.create(appointment("Pred obedem", monday.plusHours(11).plusMinutes(30)))
        a.appointments.create(appointment("Volno", monday.plusDays(1).plusHours(14)))
        a.appointments.create(appointment("Probehly", LocalDateTime.of(2026, 12, 31, 11, 0)))
        val sent = a.all().single { it.clientName == "Volno" }
        a.db.appointments().setReminder(sent.id, "SENT", 5, null)

        // Jen cena: délka zůstane 30 min.
        edit(a, 250, 30)
        assertEquals(Recalculation(4, emptyList()), a.priceUpdate.recalculate(now))
        assertEquals(mapOf("Prvni" to 250, "Druhy" to 250, "Pred obedem" to 250, "Volno" to 250, "Probehly" to 200), prices(a))
        assertEquals(setOf(30), a.all().map { it.durationMin }.toSet())

        // Delší střih: první dva se překryjí, třetí zasáhne do oběda.
        edit(a, 250, 40)
        val r = a.priceUpdate.recalculate(now)
        assertEquals(4, r.changed)
        assertEquals(listOf("Prvni", "Druhy", "Pred obedem"), r.conflicts.map { it.clientName })
        val free = a.all().single { it.clientName == "Volno" }
        assertEquals("W40" to 40, free.phases to free.durationMin)
        assertEquals("SENT", free.reminderStatus)
        assertEquals(sent.startKey, free.startKey)

        assertEquals(Recalculation(0, emptyList()), a.priceUpdate.recalculate(now))
        a.calendar.googleSync()
        assertEquals(5, google.events.size)
        assertTrue(google.events.values.single { it.title.startsWith("Volno") }.description.contains(formatPrice(250)))
    }

    @Test
    fun `prepocet v jednom telefonu plati i v druhem a udalost je v kalendari jednou`() = runBlocking {
        val settle: suspend () -> Unit = {
            repeat(3) {
                listOf(a, b).forEach {
                    it.calendar.googleSync()
                    assertTrue(it.sync.status.value.error, it.sync())
                    it.appointments.syncCalendar()
                }
            }
        }
        a.sync.enable(replaceLocal = false)
        b.sync.enable(replaceLocal = false)
        a.appointments.create(appointment("Leden", LocalDate.now().plusDays(5).atTime(9, 0)))
        settle()
        edit(b, 250, 30)
        assertEquals(1, b.priceUpdate.recalculate().changed)
        settle()
        edit(b, 270, 45)
        assertEquals(1, b.priceUpdate.recalculate().changed)
        settle()
        assertEquals(b.data.export(), a.data.export())
        assertEquals(270 to 45, a.all().single().let { it.price to it.durationMin })
        assertTrue(google.events.values.single().description.contains(formatPrice(270)))
    }
}
