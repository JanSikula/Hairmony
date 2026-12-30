package cz.hairmony.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import cz.hairmony.core.Booking
import cz.hairmony.core.HairLength
import cz.hairmony.core.Phase
import cz.hairmony.core.VisitItem
import cz.hairmony.eet.EetDao
import cz.hairmony.eet.EetSaleRow
import cz.hairmony.sync.PendingEventDelete
import cz.hairmony.sync.SyncDao
import cz.hairmony.sync.SyncMarkRow
import cz.hairmony.sync.SyncMeta
import kotlinx.coroutines.flow.Flow
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.UUID

/** Stav SMS připomínky u termínu. */
object ReminderStatus {
    const val PENDING = "PENDING"
    const val SENT = "SENT"
    const val FAILED = "FAILED"
    const val NO_MOBILE = "NO_MOBILE"
    const val DISABLED = "DISABLED"
}

/** Převod času na „klíč“ (minuty od 1970 v místním čase), aby šlo v databázi hledat podle rozsahu. */
fun LocalDateTime.toKey(): Long = toEpochSecond(ZoneOffset.UTC) / 60
fun keyToDateTime(key: Long): LocalDateTime = LocalDateTime.ofEpochSecond(key * 60, 0, ZoneOffset.UTC)

@Entity(tableName = "appointments", indices = [Index("startKey")])
data class Appointment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientName: String,
    val phone: String,
    val contactLookupKey: String? = null,
    /** Začátek jako [toKey]. */
    val startKey: Long,
    /** Fáze zakódované přes [Phase.encode], např. `W20,P30,W25`. */
    val phases: String,
    val durationMin: Int,
    val hairLength: String,
    /** Nízká náročnost: kratší práce u úkonů, které ji mají v ceníku. */
    val lowDemand: Boolean = false,
    /** Úkony zakódované přes [encodeItems]. */
    val items: String,
    /** Čitelný popis úkonů, např. „Barvení komplet“. */
    val servicesLabel: String,
    val price: Int,
    val note: String = "",
    val calendarEventId: Long? = null,
    val reminderStatus: String = ReminderStatus.PENDING,
    val reminderSentAt: Long? = null,
    val reminderError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Stálé označení termínu, stejné ve všech synchronizovaných telefonech ([id] platí jen v tomto). */
    val uid: String = UUID.randomUUID().toString(),
    /** Telefon, který zapsal událost do kalendáře. Jen ten ji smí opravovat, jinak by vznikla dvakrát. */
    val calendarDevice: String? = null,
) {
    val start: LocalDateTime get() = keyToDateTime(startKey)
    val end: LocalDateTime get() = start.plusMinutes(durationMin.toLong())
    val length: HairLength get() = HairLength.fromId(hairLength)
    fun toBooking(): Booking = Booking(start, Phase.decode(phases))
}

fun encodeItems(items: List<VisitItem>): String =
    items.joinToString(";") { "${it.serviceId}:${it.quantity}:${it.minutes ?: ""}" }

fun decodeItems(text: String): List<VisitItem> = text.split(';').filter { it.isNotBlank() }.map {
    val p = it.split(':')
    VisitItem(p[0], p.getOrNull(1)?.toIntOrNull() ?: 1, p.getOrNull(2)?.toIntOrNull())
}

data class AppointmentName(val uid: String, val clientName: String)

@Dao
interface AppointmentDao {
    @Query("SELECT * FROM appointments WHERE startKey >= :fromKey ORDER BY startKey")
    fun upcoming(fromKey: Long): Flow<List<Appointment>>

    /** Termíny, které už začaly. */
    @Query("SELECT * FROM appointments WHERE startKey < :toKey")
    fun before(toKey: Long): Flow<List<Appointment>>

    @Query("SELECT * FROM appointments WHERE startKey >= :fromKey AND startKey < :toKey ORDER BY startKey")
    suspend fun inRange(fromKey: Long, toKey: Long): List<Appointment>

    @Query("SELECT * FROM appointments WHERE phone = :phone ORDER BY startKey DESC LIMIT 1")
    suspend fun lastForPhone(phone: String): Appointment?

    @Query("SELECT * FROM appointments WHERE phone = :phone ORDER BY startKey DESC")
    suspend fun forPhone(phone: String): List<Appointment>

    /** Jména klientek k tržbám v přehledu. */
    @Query("SELECT uid, clientName FROM appointments WHERE uid IN (:uids)")
    suspend fun names(uids: List<String>): List<AppointmentName>

    @Query("SELECT * FROM appointments WHERE id = :id")
    suspend fun byId(id: Long): Appointment?

    @Query("SELECT * FROM appointments ORDER BY startKey")
    suspend fun all(): List<Appointment>

    @Insert
    suspend fun insert(a: Appointment): Long

    @Insert
    suspend fun insertAll(list: List<Appointment>)

    @Update
    suspend fun update(a: Appointment)

    /** Mění jen cenu, a to jen když se úkony ani délka vlasů mezitím neupravily. Vrací počet změněných. */
    @Query("UPDATE appointments SET price = :price WHERE id = :id AND items = :items AND hairLength = :hairLength")
    suspend fun setPrice(id: Long, price: Int, items: String, hairLength: String): Int

    /** Mění jen údaje o události, souběžná úprava termínu se nepřepíše. */
    @Query("UPDATE appointments SET calendarEventId = :eventId, calendarDevice = :device WHERE id = :id")
    suspend fun setEvent(id: Long, eventId: Long?, device: String?)

    /** Mění jen stav připomínky, souběžná úprava termínu se nepřepíše. */
    @Query("UPDATE appointments SET reminderStatus = :status, reminderSentAt = :sentAt, reminderError = :error WHERE id = :id")
    suspend fun setReminder(id: Long, status: String, sentAt: Long?, error: String?)

    /** Zapomene čísla událostí (platí jen v telefonu, kde vznikla). */
    @Query("UPDATE appointments SET calendarEventId = NULL")
    suspend fun forgetEvents()

    @Delete
    suspend fun delete(a: Appointment)

    @Query("DELETE FROM appointments")
    suspend fun deleteAll()
}

@Database(
    entities = [
        Appointment::class, Client::class, HistoryVisit::class, ClientNote::class, ChemistryRow::class,
        SyncMarkRow::class, SyncMeta::class, PendingEventDelete::class, EetSaleRow::class,
    ],
    version = 9,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun appointments(): AppointmentDao
    abstract fun clients(): ClientDao
    abstract fun chemistry(): ChemistryDao
    abstract fun sync(): SyncDao
    abstract fun eet(): EetDao
}
