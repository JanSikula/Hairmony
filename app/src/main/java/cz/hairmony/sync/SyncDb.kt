package cz.hairmony.sync

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import cz.hairmony.core.ChemKeys
import cz.hairmony.core.SyncEngine
import cz.hairmony.data.Client
import cz.hairmony.data.ClientNote
import cz.hairmony.data.HistoryVisit

/** Verze záznamu při poslední synchronizaci ([cz.hairmony.core.SyncMark]). [hash] null = smazaný. */
@Entity(tableName = "sync_marks", primaryKeys = ["kind", "uid"])
data class SyncMarkRow(val kind: String, val uid: String, val changedAt: Long, val changedBy: String, val hash: String?)

/** Drobné údaje k databázi, např. ve kterém telefonu vznikla. */
@Entity(tableName = "sync_meta")
data class SyncMeta(@PrimaryKey val name: String, val value: String)

/** Událost, kterou má tento telefon ještě smazat z kalendáře (termín zrušil nebo přesunul jiný telefon). */
@Entity(tableName = "pending_event_deletes")
data class PendingEventDelete(@PrimaryKey val eventId: Long)

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_marks")
    suspend fun marks(): List<SyncMarkRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMarks(rows: List<SyncMarkRow>)

    @Query("DELETE FROM sync_marks")
    suspend fun clearMarks()

    @Query("SELECT value FROM sync_meta WHERE name = :name")
    suspend fun meta(name: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setMeta(m: SyncMeta)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun deleteEventLater(e: PendingEventDelete)

    @Query("SELECT eventId FROM pending_event_deletes")
    suspend fun pendingEventDeletes(): List<Long>

    @Query("DELETE FROM pending_event_deletes WHERE eventId = :eventId")
    suspend fun eventDeleted(eventId: Long)

    @Query("DELETE FROM pending_event_deletes")
    suspend fun clearEventDeletes()

    // --- Kartotéka po celých kartách ---
    @Query("SELECT * FROM clients ORDER BY id")
    suspend fun clients(): List<Client>

    @Query("SELECT * FROM history_visits ORDER BY clientId, startKey, id")
    suspend fun visits(): List<HistoryVisit>

    @Query("SELECT * FROM client_notes ORDER BY clientId, id")
    suspend fun notes(): List<ClientNote>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveClient(c: Client): Long

    @Query("DELETE FROM clients WHERE id = :id")
    suspend fun deleteClient(id: Long)

    @Query("DELETE FROM history_visits WHERE clientId = :id")
    suspend fun deleteVisitsOf(id: Long)

    @Query("DELETE FROM client_notes WHERE clientId = :id")
    suspend fun deleteNotesOf(id: Long)
}

/** Označení termínů, které vznikly před synchronizací: stejný termín dostane v každém telefonu stejné. */
class LegacyUids {
    private val used = HashMap<String, Int>()

    fun next(startKey: Long, phone: String, name: String): String {
        val content = "$startKey|${ChemKeys.clientKey(phone, name)}"
        val n = used.merge(content, 1, Int::plus)
        return "s" + SyncEngine.hash(if (n == 1) content else "$content#$n")
    }
}

/** Verze 6 → 7: stálé označení termínů a tabulky pro synchronizaci mezi telefony. */
fun migration6to7(deviceId: String) = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `appointments` ADD COLUMN `uid` TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE `appointments` ADD COLUMN `calendarDevice` TEXT")
        db.execSQL("UPDATE `appointments` SET `calendarDevice` = ? WHERE `calendarEventId` IS NOT NULL", arrayOf(deviceId))
        val uids = LegacyUids()
        db.query("SELECT `id`, `startKey`, `phone`, `clientName` FROM `appointments` ORDER BY `id`").use { c ->
            while (c.moveToNext()) {
                val uid = uids.next(c.getLong(1), c.getString(2), c.getString(3))
                db.execSQL("UPDATE `appointments` SET `uid` = ? WHERE `id` = ?", arrayOf<Any>(uid, c.getLong(0)))
            }
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sync_marks` (`kind` TEXT NOT NULL, `uid` TEXT NOT NULL, `changedAt` INTEGER NOT NULL, " +
                "`changedBy` TEXT NOT NULL, `hash` TEXT, PRIMARY KEY(`kind`, `uid`))",
        )
        db.execSQL("CREATE TABLE IF NOT EXISTS `sync_meta` (`name` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`name`))")
        db.execSQL("CREATE TABLE IF NOT EXISTS `pending_event_deletes` (`eventId` INTEGER NOT NULL, PRIMARY KEY(`eventId`))")
        db.execSQL("INSERT INTO `sync_meta` VALUES ('device', ?)", arrayOf(deviceId))
    }
}
