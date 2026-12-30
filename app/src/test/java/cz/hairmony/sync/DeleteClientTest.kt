package cz.hairmony.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cz.hairmony.core.ImportReport
import cz.hairmony.core.ImportedClient
import cz.hairmony.core.ImportedHistory
import cz.hairmony.core.ImportedVisit
import cz.hairmony.data.Appointment
import cz.hairmony.data.CallerLookup
import cz.hairmony.data.Client
import cz.hairmony.data.toKey
import cz.hairmony.eet.EetSaleRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** Smazání klienta z kartotéky: co zmizí, co zůstane a že se nevrátí. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class DeleteClientTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val cloud = FakeCloud()
    private val google = FakeGoogleCalendar()
    // Jako skutečné hodiny: smazání se časuje podle nich.
    private var clock = System.currentTimeMillis()
    private val a = FakePhone(context, "a", cloud, google, 1_000) { clock++ }
    private val b = FakePhone(context, "b", cloud, google, 50_000) { clock++ }
    private val now = LocalDateTime.now()
    private val phone = "+420600000001"

    private fun appointment(name: String, days: Long, number: String = phone) = Appointment(
        clientName = name, phone = number, startKey = now.plusDays(days).toKey(), phases = "W30", durationMin = 30,
        hairLength = "kratke", items = "strih:1:", servicesLabel = "Střih", price = 300,
    )

    /** Dva manželé na jednom čísle a klientka bez telefonu, každý s jednou minulou a jednou budoucí návštěvou. */
    private fun history() = ImportedHistory(
        clients = listOf("Novák Jan" to phone, "Nováková Jana" to phone, "Malá Eva" to "").map { (n, p) ->
            ImportedClient(n, n, p, "poznámka", emptyList(), true)
        },
        visits = listOf("Novák Jan", "Nováková Jana", "Malá Eva").flatMap { n ->
            listOf(-30L, 30L).map { d -> ImportedVisit(n, now.plusDays(d), 30, "S", listOf("strih"), "Střih", "S $n", null) }
        },
        report = ImportReport(0, 0, 0, 0, 0, 0, 0, emptyMap(), emptyMap(), emptyMap()),
    )

    private suspend fun names(p: FakePhone) = p.db.clients().summaries(now.toKey()).first().map { it.name }.sorted()
    private suspend fun deleted(p: FakePhone) = p.db.clients().deleted()
    private suspend fun card(p: FakePhone, name: String): Client = p.db.clients().byName(name)!!

    private suspend fun settle() = repeat(3) {
        listOf(a, b).forEach {
            it.calendar.googleSync()
            assertTrue(it.sync.status.value.error, it.sync())
            it.appointments.syncCalendar()
            assertNull(it.sync.status.value.error)
        }
    }

    private suspend fun connect() {
        a.sync.enable(replaceLocal = false)
        b.sync.enable(replaceLocal = false)
        settle()
    }

    private suspend fun assertDeleted(p: FakePhone, name: String) {
        assertEquals(listOf("Malá Eva", "Novák Jan", "Nováková Jana") - name, names(p))
        val d = deleted(p).single()
        assertEquals(name, d.name)
        // Provedená návštěva zůstala, budoucí ne.
        assertEquals(listOf(now.plusDays(-30).toKey()), p.db.clients().visits(d.id).map { it.startKey })
    }

    @Test
    fun `smazani zrusi jen budouci terminy klienta a nic jineho`() = runBlocking {
        a.db.clients().replaceAll(history())
        listOf(appointment("Novák Jan", -5), appointment("Novák Jan", 5), appointment("Nováková Jana", 6), appointment("Novák Jan", 7))
            .forEach { a.appointments.create(it) }
        val paid = a.all().last()
        val sale = sale(paid.uid)
        a.db.eet().insert(sale)

        val plan = a.cards.deletePlan(card(a, "Novák Jan"), now)
        assertEquals(1, plan.cancelled.size)
        assertEquals(1, plan.cancelledVisits.size)
        assertEquals(listOf("Nováková Jana", "Novák Jan"), plan.kept.map { it.clientName })

        a.cards.delete(card(a, "Novák Jan").id, now)
        assertDeleted(a, "Novák Jan")
        assertEquals(listOf(-5L, 6L, 7L).map { now.plusDays(it).toKey() }, a.all().map { it.startKey })
        a.calendar.googleSync()
        assertEquals(3, google.events.size)
        assertEquals(listOf(sale), a.db.eet().all())
        // Termíny smazaného se neukazují na kartě druhého se stejným číslem.
        assertEquals(listOf("Nováková Jana"), a.cards.appointmentsOf(card(a, "Nováková Jana")).map { it.clientName })
        assertEquals(2, a.cards.appointmentsOf(deleted(a).single()).size)
    }

    @Test
    fun `klient bez telefonu`() = runBlocking {
        a.db.clients().replaceAll(history())
        a.appointments.create(appointment("Malá Eva", 5, ""))
        a.appointments.create(appointment("Jiná Bez", 6, ""))
        a.cards.delete(card(a, "Malá Eva").id, now)
        assertDeleted(a, "Malá Eva")
        assertEquals("Jiná Bez", a.all().single().clientName)
    }

    @Test
    fun `terminy z aplikace jsou na karte i v souhrnu`() = runBlocking {
        a.db.clients().replaceAll(history())
        // Klient založený jen se jménem, bez telefonu a kontaktu.
        a.cards.ensure("Jen Jméno", "")
        a.appointments.create(appointment("Jen Jméno", 5, ""))
        assertEquals(1, a.cards.appointmentsOf(card(a, "Jen Jméno")).size)
        suspend fun row(name: String) = a.cards.summaries(now.toKey()).first().first { it.name == name }
        assertEquals(0, row("Jen Jméno").visits)

        a.appointments.create(appointment("Malá Eva", -5, ""))
        a.appointments.create(appointment("Novák Jan", -40))
        assertEquals(2 to now.plusDays(-5).toKey(), row("Malá Eva").let { it.visits to it.lastKey })
        assertEquals(2 to now.plusDays(-30).toKey(), row("Novák Jan").let { it.visits to it.lastKey })
        assertEquals(1, row("Nováková Jana").visits)
        assertEquals("Malá Eva", a.cards.summaries(now.toKey()).first().first().name)
    }

    @Test
    fun `volajici cislo smazaneho klienta nenabidne`() = runBlocking {
        val lookup = CallerLookup(a.db.clients(), a.db.appointments(), { a.catalog.current })
        a.db.clients().replaceAll(history())
        a.appointments.create(appointment("Novák Jan", -5))
        a.cards.delete(card(a, "Novák Jan").id, now)
        assertEquals(listOf("Nováková Jana"), lookup.find(phone, now).clients.map { it.name })
        a.cards.delete(card(a, "Nováková Jana").id, now)
        assertTrue(lookup.find(phone, now).clients.isEmpty())
    }

    @Test
    fun `nove nacteni historie smazaneho nevrati`() = runBlocking {
        a.db.clients().replaceAll(history())
        a.cards.delete(card(a, "Novák Jan").id, now)
        assertEquals(1, a.db.clients().replaceAll(history()))
        assertDeleted(a, "Novák Jan")
        assertEquals(2, a.db.clients().futureVisits(now.toKey()).size)
    }

    @Test
    fun `smazani se prenese a druhy telefon klienta nevrati`() = runBlocking {
        a.db.clients().replaceAll(history())
        a.appointments.create(appointment("Novák Jan", 5))
        connect()
        assertEquals(3, names(b).size)
        a.cards.delete(card(a, "Novák Jan").id, now)
        settle()
        assertDeleted(a, "Novák Jan")
        assertDeleted(b, "Novák Jan")
        assertTrue(b.all().isEmpty())
        assertTrue(google.events.isEmpty())

        // Ani po novém načtení stejné historie v druhém telefonu.
        b.db.clients().replaceAll(history())
        settle()
        assertDeleted(a, "Novák Jan")
        assertDeleted(b, "Novák Jan")
        val writes = cloud.writes
        settle()
        assertEquals(writes, cloud.writes)

        // Vrácení platí také v obou.
        b.cards.restore(deleted(b).single().id)
        settle()
        listOf(a, b).forEach {
            assertEquals(3, names(it).size)
            assertTrue(deleted(it).isEmpty())
            assertEquals(1, it.db.clients().visits(card(it, "Novák Jan").id).size)
        }
        assertEquals(a.data.export(), b.data.export())
    }

    @Test
    fun `smazani pred zapnutim synchronizace plati i kdyz ma druhy telefon klienta porad`() = runBlocking {
        for ((first, second) in listOf(a to b, b to a)) {
            listOf(a, b).forEach { it.sync.disable(); it.db.clearAllTables(); it.db.clients().replaceAll(history()) }
            cloud.files.clear()
            a.cards.delete(card(a, "Nováková Jana").id, now)
            first.sync.enable(replaceLocal = false)
            second.sync.enable(replaceLocal = false)
            settle()
            assertDeleted(a, "Nováková Jana")
            assertDeleted(b, "Nováková Jana")
            assertEquals(a.data.export(), b.data.export())
        }
    }

    @Test
    fun `smazani v obou telefonech naraz necha klienta mezi smazanymi jednou`() = runBlocking {
        a.db.clients().replaceAll(history())
        connect()
        a.cards.delete(card(a, "Novák Jan").id, now)
        b.cards.delete(card(b, "Novák Jan").id, now.plusSeconds(20))
        settle()
        assertDeleted(a, "Novák Jan")
        assertDeleted(b, "Novák Jan")
        assertEquals(a.data.export(), b.data.export())
    }

    @Test
    fun `obnova stavu pred smazanim klienta vrati`() = runBlocking {
        a.db.clients().replaceAll(history())
        connect()
        val file = a.sync.exportFile()
        a.cards.delete(card(a, "Novák Jan").id, now)
        val fileAfter = a.sync.exportFile()
        a.sync.importFile(file)
        settle()
        assertEquals(3, names(b).size)
        assertTrue(deleted(b).isEmpty())
        a.sync.importFile(fileAfter)
        settle()
        assertDeleted(b, "Novák Jan")
    }

    @Test
    fun `novy termin smazaneho klienta vrati i s historii`() = runBlocking {
        a.db.clients().replaceAll(history())
        val id = card(a, "Novák Jan").id
        a.cards.delete(id, now)
        assertEquals(card(a, "Nováková Jana").id, a.cards.ensure("Nováková Jana", phone))
        assertEquals(1, deleted(a).size)
        a.cards.delete(card(a, "Nováková Jana").id, now)
        // Nové jméno na čísle smazaných klientů je nový klient.
        val other = a.cards.ensure("Nový Petr", phone)
        assertTrue(a.db.clients().visits(other).isEmpty())
        a.cards.delete(other, now)
        assertEquals(id, a.cards.ensure("Novák Jan", phone))
        assertEquals(1, a.db.clients().visits(id).size)
        assertEquals(2, deleted(a).size)
    }

    private fun sale(appointment: String) = EetSaleRow(
        uid = "t1", environment = "TEST", eic = "CZ1", unitId = "11", registerId = "1", number = "T2026-00001", year = 2026, orderNo = 1,
        soldAt = 1, amount = 30_000, label = "Střih", appointmentUid = appointment, stornoOf = null, device = "a", attempts = 0,
        lastAttemptAt = null, pok = null, acceptedAt = null, errorCode = null, error = null, warnings = null,
    )
}
