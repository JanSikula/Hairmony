package cz.hairmony.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cz.hairmony.data.AppDatabase
import cz.hairmony.data.MIGRATION_1_2
import cz.hairmony.data.MIGRATION_2_3
import cz.hairmony.data.MIGRATION_3_4
import cz.hairmony.data.MIGRATION_4_5
import cz.hairmony.data.MIGRATION_5_6
import cz.hairmony.data.MIGRATION_8_9
import cz.hairmony.eet.MIGRATION_7_8
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Aktualizace aplikace nesmí přijít o termíny. Room při otevření ověří, že schéma sedí. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class MigrationTest {
    @Test
    fun `databaze z prvni verze projde na aktualni a terminy dostanou stale oznaceni`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.openOrCreateDatabase("stara.db", Context.MODE_PRIVATE, null).use { db ->
            db.execSQL(
                "CREATE TABLE `appointments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `clientName` TEXT NOT NULL, " +
                    "`phone` TEXT NOT NULL, `contactLookupKey` TEXT, `startKey` INTEGER NOT NULL, `phases` TEXT NOT NULL, " +
                    "`durationMin` INTEGER NOT NULL, `hairLength` TEXT NOT NULL, `items` TEXT NOT NULL, `servicesLabel` TEXT NOT NULL, " +
                    "`price` INTEGER NOT NULL, `note` TEXT NOT NULL, `calendarEventId` INTEGER, `reminderStatus` TEXT NOT NULL, " +
                    "`reminderSentAt` INTEGER, `reminderError` TEXT, `createdAt` INTEGER NOT NULL)",
            )
            db.execSQL("CREATE INDEX `index_appointments_startKey` ON `appointments` (`startKey`)")
            fun add(name: String, event: String) = db.execSQL(
                "INSERT INTO appointments (clientName, phone, startKey, phases, durationMin, hairLength, items, servicesLabel, price, note, " +
                    "calendarEventId, reminderStatus, createdAt) VALUES ('$name', '', 100, 'W30', 30, 'kratke', '', 'Střih', 300, '', $event, 'PENDING', 1)",
            )
            add("Nováková", "55")
            add("Nováková", "NULL")
            db.version = 1
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, "stara.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, migration6to7("tel1"), MIGRATION_7_8, MIGRATION_8_9)
            .build()
        val list = db.appointments().all()
        val expected = LegacyUids()
        assertEquals(List(2) { expected.next(100, "", "Nováková") }, list.map { it.uid })
        assertEquals(2, list.map { it.uid }.toSet().size)
        assertEquals("tel1", list[0].calendarDevice)
        assertNull(list[1].calendarDevice)
        assertEquals("tel1", db.sync().meta("device"))
        assertEquals(0, db.eet().all().size)
        assertEquals(0, db.clients().deleted().size)
        db.close()
    }
}
