package cz.hairmony.eet

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cz.hairmony.core.EetCertificateInfo
import cz.hairmony.core.EetCertificates
import cz.hairmony.core.EetDeadline
import cz.hairmony.core.EetEnvironment
import cz.hairmony.core.EetSale
import cz.hairmony.core.EetSigner
import cz.hairmony.data.Appointment
import cz.hairmony.data.toKey
import cz.hairmony.sync.FakeCloud
import cz.hairmony.sync.FakeGoogleCalendar
import cz.hairmony.sync.FakePhone
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Zkušební certifikát vyrobený při testu, v repozitáři žádný není. */
private object TestKey {
    const val PASSWORD = "tajne-heslo-1"
    val file: ByteArray by lazy {
        val dir = File.createTempFile("eet", "").apply { delete(); mkdirs() }
        try {
            fun run(vararg args: String) {
                val command = listOf(File(System.getProperty("java.home"), "bin/keytool").path, *args) +
                    listOf("-keystore", File(dir, "k.p12").path, "-storepass", PASSWORD, "-storetype", "PKCS12")
                val p = ProcessBuilder(command).redirectErrorStream(true).start()
                val out = p.inputStream.readBytes().decodeToString()
                check(p.waitFor() == 0) { out }
            }
            run("-genkeypair", "-alias", "ca", "-dname", "CN=playground test CA", "-keyalg", "RSA", "-keysize", "2048")
            run("-genkeypair", "-alias", "pokladna", "-dname", "CN=CZ00000019", "-signer", "ca", "-keyalg", "RSA", "-keysize", "2048")
            run("-delete", "-alias", "ca")
            File(dir, "k.p12").readBytes()
        } finally {
            dir.deleteRecursively()
        }
    }
}

private class FakeKeys : EetKeys {
    private var pair: Pair<PrivateKey, X509Certificate>? = null

    init {
        import(TestKey.file, TestKey.PASSWORD.toCharArray(), EetEnvironment.TEST)
    }

    override fun info(environment: EetEnvironment) = pair?.let { EetCertificates.info(it.second) }?.takeIf { it.environment == environment }
    override fun signer(environment: EetEnvironment) = pair?.let { (k, c) -> EetSigner(k, c) }
    override fun import(p12: ByteArray, password: CharArray, environment: EetEnvironment): EetCertificateInfo {
        pair = EetCertificates.open(p12, password, environment, Instant.now())
        return info(environment)!!
    }

    override fun remove(environment: EetEnvironment) {
        pair = null
    }
}

/** Server úřadu: potvrdí každou zprávu, nebo dělá, co mu test řekne. */
private class FakeOffice : Dispatcher() {
    val messages = mutableListOf<String>()
    var offline = false
    var error: Int? = null

    override fun dispatch(request: RecordedRequest): MockResponse {
        val text = request.body.readUtf8()
        messages += text
        if (offline) return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
        val inside = error?.let { """<e:Chyba kod="$it" test="true">Chyba $it</e:Chyba>""" }
            ?: """<e:Potvrzeni pok="${UUID.randomUUID()}-ff" test="true"/>"""
        return MockResponse().setHeader("Content-Type", "text/xml").setBody(
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><e:Odpoved xmlns:e="http://fs.gov.cz/eet/schema/v4">""" +
                """<e:Hlavicka uuid_zpravy="${text.value("uuid_zpravy")}"/>$inside</e:Odpoved></s:Body></s:Envelope>""",
        )
    }
}

private fun String.value(name: String) = Regex("$name=\"([^\"]*)\"").find(this)!!.groupValues[1]
private fun String.data() = substringAfter("<eet:Data ").substringBefore(">")

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class EetServiceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val office = FakeOffice()
    private val server = MockWebServer().apply {
        dispatcher = office
        start()
    }
    private val cloud = FakeCloud()
    private val google = FakeGoogleCalendar()
    private var tick = 1_000_000L
    private var now = Instant.now()
    private var retries = 0

    private inner class Salon(name: String, offset: Long) {
        val phone = FakePhone(context, name, cloud, google, offset) { tick++ }
        val keys = FakeKeys()
        val eet = EetService(
            phone.db, phone.eetStore, keys, phone.device,
            EetClient { server.url("/eet").toString() }, { now }, { retries++ },
        )

        suspend fun sales(): List<EetSale> = phone.db.eet().all().map { it.toSale() }
    }

    private val a = Salon("eet-a", 1_000).apply {
        phone.eetStore.profile = EetProfile(unitId = "11", registerId = "1", name = "Salon")
        phone.device.setEetDevice(phone.device.id, "A")
    }
    private val b = Salon("eet-b", 50_000)

    @After
    fun stop() = server.shutdown()

    private fun appointment(name: String = "Nováková") = Appointment(
        clientName = name, phone = "+420600000001", startKey = LocalDate.now().plusDays(3).atTime(9, 0).toKey(), phases = "W30",
        durationMin = 30, hairLength = "kratke", items = "strih:1:", servicesLabel = "Střih", price = 300,
    )

    private suspend fun settle() = repeat(3) {
        listOf(a, b).forEach {
            it.phone.calendar.googleSync()
            assertTrue(it.phone.sync())
            assertNull(it.phone.sync.status.value.error)
        }
    }

    private suspend fun connect() {
        a.phone.sync.enable(replaceLocal = false)
        b.phone.sync.enable(replaceLocal = false)
        settle()
    }

    private suspend fun assertFails(part: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            assertTrue("čekalo se „$part“, přišlo „${e.message}“", e.message.orEmpty().contains(part))
            return
        }
        fail("Mělo skončit chybou: $part")
    }

    @Test
    fun `pri zaplaceni se termin opravi podle skutecnych ukonu a zustane na svem case`() = runBlocking {
        val payment = VisitPayment(a.phone.appointments, a.eet)
        val planned = a.phone.appointments.create(appointment())
        a.phone.calendar.googleSync()
        val actual = planned.copy(phases = "W45", durationMin = 45, items = "strih:1:,foukana:1:", servicesLabel = "Střih, foukaná", price = 450)
        val (saved, sale) = payment.pay(planned, actual, 45_000, "Střih, foukaná")

        val stored = a.phone.all().single()
        assertEquals(planned.uid, stored.uid)
        assertEquals(planned.startKey, stored.startKey)
        assertEquals("strih:1:,foukana:1:" to 450, stored.items to stored.price)
        assertEquals(stored.uid, saved.uid)
        a.phone.calendar.googleSync()
        assertTrue("V kalendáři musí být jen opravená událost", google.events.values.single().title.endsWith("Střih, foukaná"))
        assertEquals(planned.uid, sale.getOrThrow().appointmentUid)
        assertEquals("450.00", office.messages.single().value("celk_trzba"))

        // Podruhé už zaplatit nejde.
        assertTrue(payment.pay(saved, null, 45_000, "Střih").second.isFailure)
        assertEquals(1, a.sales().size)
    }

    @Test
    fun `kdyz trzbu nejde zapsat, termin se nezmeni`() = runBlocking {
        val payment = VisitPayment(a.phone.appointments, a.eet)
        val planned = a.phone.appointments.create(appointment())
        a.keys.remove(EetEnvironment.TEST)
        val (saved, sale) = payment.pay(planned, planned.copy(price = 999), 99_900, "Střih")
        assertTrue(sale.isFailure)
        assertEquals(300, saved.price)
        assertEquals(300, a.phone.all().single().price)
        assertTrue(a.sales().isEmpty())
    }

    @Test
    fun `zaplaceny termin se zaeviduje a uradu nejde jmeno ani ukony`() = runBlocking {
        val visit = a.phone.appointments.create(appointment())
        val sale = a.eet.sell(30_050, "Střih", visit.uid)
        assertTrue(sale.sent)
        val message = office.messages.single()
        assertEquals("300.50", message.value("celk_trzba"))
        assertEquals("CZ00000019", message.value("eic_popl"))
        assertEquals("true", message.value("prvni_zaslani"))
        assertFalse("Nováková" in message || "Střih" in message || "600000001" in message)
        assertFails("už je zaplacený") { a.eet.sell(30_050, "Střih", visit.uid) }
        assertEquals(1, office.messages.size)
    }

    @Test
    fun `bez internetu se trzba ulozi a posle znovu se stejnymi udaji`() = runBlocking {
        office.offline = true
        val sale = a.eet.sell(66_000, "Barvení")
        assertFalse(sale.sent)
        assertEquals(1, retries)
        now = now.plus(Duration.ofHours(47))
        assertFalse(a.eet.sendPending())
        assertEquals(EetDeadline.Level.URGENT, EetDeadline.level(a.sales().single(), now))
        office.offline = false
        assertTrue(a.eet.sendPending())
        assertTrue(a.sales().single().sent)

        val messages = office.messages
        assertEquals(listOf("true", "false"), listOf(messages.first(), messages.last()).map { it.value("prvni_zaslani") })
        assertEquals(1, messages.count { it.value("prvni_zaslani") == "true" })
        assertEquals(1, messages.map { it.data() }.toSet().size)
        assertNotEquals(messages.first().value("uuid_zpravy"), messages.last().value("uuid_zpravy"))
        val count = messages.size
        a.eet.sendPending(force = true)
        assertEquals("Odeslaná se znovu neposílá", count, messages.size)
    }

    @Test
    fun `odmitnuta trzba ceka na opravu a docasna porucha se zkousi dal`() = runBlocking {
        office.error = 4
        a.eet.sell(10_000, "Střih")
        assertTrue(a.sales().single().rejected)
        a.eet.sendPending()
        assertEquals("Stejná chyba se nemá opakovat hned", 1, office.messages.size)
        office.error = -1
        assertFalse(a.eet.sendPending(force = true))
        assertFalse(a.sales().single().rejected)
        office.error = null
        assertTrue(a.eet.sendPending())
        assertTrue(a.sales().single().sent)
    }

    @Test
    fun `storno po castech a znovu zaplaceni`() = runBlocking {
        val visit = a.phone.appointments.create(appointment())
        val sale = a.eet.sell(30_000, "Střih", visit.uid)
        val part = a.eet.storno(sale, 10_000)
        assertEquals("-100.00", office.messages.last().value("celk_trzba"))
        assertNotEquals(sale.data.number, part.data.number)
        assertFails("nejvýš 200 Kč") { a.eet.storno(sale, 20_001) }
        assertFails("Storno nejde stornovat") { a.eet.storno(part, 100) }
        assertFails("už je zaplacený") { a.eet.sell(30_000, "Střih", visit.uid) }
        a.eet.storno(sale, 20_000)
        a.eet.sell(25_000, "Střih", visit.uid)
        assertEquals(listOf(30_000L, -10_000L, -20_000L, 25_000L), a.sales().map { it.data.amount })
        assertEquals(4, a.sales().map { it.data.number }.toSet().size)
    }

    @Test
    fun `ostry provoz se neda zapnout ani nastavenim`() = runBlocking {
        a.phone.eetStore.profile = a.phone.eetStore.profile.copy(chosen = EetEnvironment.LIVE)
        assertEquals(EetEnvironment.TEST, a.eet.environment)
        assertEquals(EetEnvironment.TEST, a.eet.sell(100, "Zkouška").environment)
        assertFails("vypnutý") { EetClient { server.url("/").toString() }.send(EetEnvironment.LIVE, "x") }
        assertEquals(1, office.messages.size)
    }

    @Test
    fun `overeni spojeni nic nezapise`() = runBlocking {
        office.error = 0
        assertTrue("funguje" in a.eet.verifyConnection())
        assertEquals("true", office.messages.single().value("overeni"))
        assertTrue(a.sales().isEmpty())
    }

    // --- Dva telefony a záloha ---

    @Test
    fun `eviduje jen jeden telefon a druhy trzbu jen vidi`() = runBlocking {
        connect()
        assertEquals("Nastavení provozovny se přenese", "11", b.phone.eetStore.profile.unitId)
        assertFails("eviduje telefon A") { b.eet.sell(100, "Střih") }
        office.offline = true
        a.eet.sell(30_000, "Střih")
        settle()
        val sent = office.messages.size
        b.eet.sendPending(force = true)
        assertEquals("Druhý telefon nic neposílá", sent, office.messages.size)
        office.offline = false
        a.eet.sendPending()
        settle()
        assertEquals(a.sales(), b.sales())
        assertTrue(b.sales().single().sent)

        // Výměna telefonu: číslování pokračuje a první telefon přestane.
        b.phone.sync.takeEet()
        settle()
        assertFalse(a.phone.device.registersSales)
        assertFails("Tržby eviduje telefon") { a.eet.sell(100, "Střih") }
        assertTrue(b.eet.sell(100, "Střih").data.number.endsWith("-00002"))
        // Telefon pro SMS se výměnou nesmí změnit.
        assertTrue(a.phone.device.sendsReminders)
    }

    @Test
    fun `trzba prezije zruseni terminu i obnovu zalohy`() = runBlocking {
        connect()
        val empty = a.phone.sync.exportFile()
        val visit = a.phone.appointments.create(appointment())
        office.offline = true
        a.eet.sell(30_000, "Střih", visit.uid)
        val withUnsent = a.phone.sync.exportFile()
        office.offline = false
        a.eet.sendPending()
        val sent = a.sales()
        assertTrue(sent.single().sent)
        a.phone.appointments.cancel(a.phone.all().single())
        settle()
        assertEquals(sent, a.sales())

        // Záloha bez tržby ji nesmaže a záloha, kde ještě čekala, ji nevrátí mezi neodeslané. Totéž v druhém telefonu.
        for (backup in listOf(withUnsent, empty)) {
            a.phone.sync.importFile(backup)
            settle()
            assertEquals(sent, a.sales())
            assertEquals(sent, b.sales())
            b.phone.sync.importFile(backup)
            settle()
            assertEquals(sent, a.sales())
            assertEquals(sent, b.sales())
        }
        assertTrue(a.phone.device.registersSales)
        a.phone.appointments.deleteAll()
        settle()
        assertEquals(sent, a.sales())
        val messages = office.messages.size
        a.eet.sendPending(force = true)
        assertEquals("Po obnově se nic neposílá podruhé", messages, office.messages.size)

        // Nový telefon tržby ze zálohy dostane.
        val c = Salon("eet-c", 90_000)
        c.phone.sync.importFile(a.phone.sync.exportFile())
        assertEquals(sent, c.sales())
        assertFalse("Nový telefon se musí určit ručně", c.phone.device.registersSales)
    }

    @Test
    fun `bez zmeny se kvuli trzbam nic nenahrava dokola`() = runBlocking {
        connect()
        a.eet.sell(30_000, "Střih")
        settle()
        val writes = cloud.writes
        settle()
        assertEquals(writes, cloud.writes)
    }

    @Test
    fun `certifikat ani heslo nejsou v zaloze ani v ulozenych nastavenich`() = runBlocking {
        connect()
        a.eet.sell(30_000, "Střih")
        settle()
        val certificate = office.messages.single().substringAfter("wsu:Id=\"X509-1\">").substringBefore("<")
        assertTrue(certificate.length > 500)
        val key = String(java.util.Base64.getEncoder().encode(TestKey.file)).take(200)
        val stored = cloud.files.values.map { it.second } + a.phone.sync.exportFile() +
            File(context.applicationInfo.dataDir).walk().filter { it.isFile }.map { it.readBytes().decodeToString() }
        stored.forEach { text ->
            listOf(certificate.take(200), key, TestKey.PASSWORD).forEach { assertFalse(it in text) }
        }
    }
}
