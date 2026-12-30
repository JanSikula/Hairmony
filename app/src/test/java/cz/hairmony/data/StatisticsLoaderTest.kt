package cz.hairmony.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/** Statistiky z termínů i kartotéky dohromady. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class StatisticsLoaderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val catalog = CatalogStore(context, "test").current
    private val now = LocalDateTime.of(2027, 2, 10, 12, 0)
    private val phone = "+420600000001"

    @After
    fun close() = db.close()

    private fun appointment(name: String, start: LocalDateTime) = Appointment(
        clientName = name, phone = phone, startKey = start.toKey(), phases = "W20,P30,W25", durationMin = 75,
        hairLength = "kratke", items = "barveni:1:;melir_barevny:6:;maska:1:;styling:1:", servicesLabel = "Barvení", price = 300,
    )

    private fun visit(client: Long, start: LocalDateTime) = HistoryVisit(
        clientId = client, startKey = start.toKey(), durationMin = 120, code = "BSS", serviceIds = "barveni,strih,strih",
        servicesLabel = "Barvení, střih ×2", title = "", recipe = null,
    )

    @Test
    fun `navsteva v aplikaci i kartotece se pocita jednou a smazany klient zustava`() = runBlocking {
        val jana = db.clients().insert(Client(name = "Nováková Jana", phone = phone, contactNotes = "", fromContact = true))
        val eva = db.clients().insert(Client(name = "Malá Eva", phone = "", contactNotes = "", fromContact = true, deletedAt = 1))
        val both = LocalDateTime.of(2027, 1, 5, 8, 0)
        db.appointments().insert(appointment("Nováková Jana", both))
        db.clients().insertVisits(listOf(visit(jana, both), visit(jana, both.minusMonths(1)), visit(eva, both.minusMonths(1).plusHours(3))))

        val s = StatisticsLoader(db) { catalog }.load(now)
        val year = s.year(2027)
        assertEquals(1, year.visits)
        assertEquals(75, year.minutes)
        assertEquals(45, year.workMinutes)
        // Alobaly jsou jeden melír, maska a styling jeden úkon.
        assertEquals(mapOf("barveni" to 1, "melir_barevny" to 1, "regenerace_maska_styling" to 1), year.services)

        val old = s.year(2026)
        assertEquals(2, old.visits)
        assertEquals(2, old.clients)
        assertNull(old.workMinutes)
        assertEquals(mapOf("barveni" to 2, "strih" to 4), old.services)
    }
}
