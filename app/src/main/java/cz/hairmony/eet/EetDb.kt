package cz.hairmony.eet

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import cz.hairmony.core.EetData
import cz.hairmony.core.EetEnvironment
import cz.hairmony.core.EetSale
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * Tržba pro EET. Tabulka schválně nemá žádné mazání: opravuje se jen stornem. Zrušení termínu ani obnova zálohy
 * se jí nedotkne (viz `SyncData`).
 */
@Entity(tableName = "eet_sales", indices = [Index("soldAt"), Index("appointmentUid"), Index("stornoOf")])
data class EetSaleRow(
    @PrimaryKey val uid: String,
    val environment: String,
    val eic: String,
    val unitId: String,
    val registerId: String,
    val number: String,
    /** Rok a pořadí v něm, ze kterých je složené [number]. */
    val year: Int,
    val orderNo: Int,
    /** Čas tržby v sekundách od 1970. */
    val soldAt: Long,
    /** Částka v haléřích, u storna záporná. */
    val amount: Long,
    val label: String,
    val appointmentUid: String?,
    val stornoOf: String?,
    val device: String,
    val attempts: Int,
    val lastAttemptAt: Long?,
    val pok: String?,
    val acceptedAt: Long?,
    val errorCode: Int?,
    val error: String?,
    val warnings: String?,
) {
    fun toSale() = EetSale(
        uid = uid,
        environment = EetEnvironment.fromId(environment),
        data = EetData(eic, unitId, registerId, number, Instant.ofEpochSecond(soldAt), amount),
        label = label,
        appointmentUid = appointmentUid,
        stornoOf = stornoOf,
        device = device,
        attempts = attempts,
        lastAttemptAt = lastAttemptAt?.let(Instant::ofEpochSecond),
        pok = pok,
        acceptedAt = acceptedAt?.let(Instant::ofEpochSecond),
        errorCode = errorCode,
        error = error,
        warnings = warnings,
    )

    companion object {
        fun of(s: EetSale, year: Int, orderNo: Int) = EetSaleRow(
            uid = s.uid,
            environment = s.environment.id,
            eic = s.data.eic,
            unitId = s.data.unitId,
            registerId = s.data.registerId,
            number = s.data.number,
            year = year,
            orderNo = orderNo,
            soldAt = s.data.soldAt.epochSecond,
            amount = s.data.amount,
            label = s.label,
            appointmentUid = s.appointmentUid,
            stornoOf = s.stornoOf,
            device = s.device,
            attempts = s.attempts,
            lastAttemptAt = s.lastAttemptAt?.epochSecond,
            pok = s.pok,
            acceptedAt = s.acceptedAt?.epochSecond,
            errorCode = s.errorCode,
            error = s.error,
            warnings = s.warnings,
        )
    }
}

@Dao
interface EetDao {
    @Query("SELECT * FROM eet_sales ORDER BY soldAt, orderNo")
    suspend fun all(): List<EetSaleRow>

    @Query("SELECT * FROM eet_sales WHERE uid = :uid")
    suspend fun byUid(uid: String): EetSaleRow?

    @Query("SELECT * FROM eet_sales WHERE uid = :uid")
    fun watch(uid: String): Flow<EetSaleRow?>

    @Query("SELECT * FROM eet_sales WHERE environment = :environment AND soldAt >= :from AND soldAt < :to ORDER BY soldAt DESC, orderNo DESC")
    fun between(environment: String, from: Long, to: Long): Flow<List<EetSaleRow>>

    @Query("SELECT * FROM eet_sales WHERE appointmentUid = :uid AND environment = :environment ORDER BY soldAt, orderNo")
    fun watchAppointment(uid: String, environment: String): Flow<List<EetSaleRow>>

    @Query("SELECT * FROM eet_sales WHERE appointmentUid = :uid AND environment = :environment")
    suspend fun forAppointment(uid: String, environment: String): List<EetSaleRow>

    @Query("SELECT * FROM eet_sales WHERE stornoOf = :uid ORDER BY soldAt, orderNo")
    suspend fun stornosOf(uid: String): List<EetSaleRow>

    @Query("SELECT * FROM eet_sales WHERE stornoOf = :uid ORDER BY soldAt, orderNo")
    fun watchStornosOf(uid: String): Flow<List<EetSaleRow>>

    @Query("SELECT * FROM eet_sales WHERE pok IS NULL ORDER BY soldAt, orderNo")
    suspend fun unsent(): List<EetSaleRow>

    @Query("SELECT * FROM eet_sales WHERE pok IS NULL ORDER BY soldAt, orderNo")
    fun watchUnsent(): Flow<List<EetSaleRow>>

    @Query("SELECT MAX(orderNo) FROM eet_sales WHERE environment = :environment AND year = :year")
    suspend fun lastOrder(environment: String, year: Int): Int?

    @Insert
    suspend fun insert(row: EetSaleRow)

    @Update
    suspend fun update(row: EetSaleRow)

    /** Začátek pokusu o odeslání: zapíše se předem, aby se ani po pádu aplikace druhý pokus nevydával za první. */
    @Query("UPDATE eet_sales SET attempts = attempts + 1, lastAttemptAt = :at WHERE uid = :uid")
    suspend fun attempt(uid: String, at: Long)

    @Query("UPDATE eet_sales SET pok = :pok, acceptedAt = :at, warnings = :warnings, errorCode = NULL, error = NULL WHERE uid = :uid AND pok IS NULL")
    suspend fun accepted(uid: String, pok: String, at: Long, warnings: String?)

    @Query("UPDATE eet_sales SET errorCode = :code, error = :error WHERE uid = :uid AND pok IS NULL")
    suspend fun failed(uid: String, code: Int?, error: String)
}

/** Verze 7 → 8: tržby pro EET. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `eet_sales` (`uid` TEXT NOT NULL, `environment` TEXT NOT NULL, `eic` TEXT NOT NULL, " +
                "`unitId` TEXT NOT NULL, `registerId` TEXT NOT NULL, `number` TEXT NOT NULL, `year` INTEGER NOT NULL, " +
                "`orderNo` INTEGER NOT NULL, `soldAt` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `label` TEXT NOT NULL, " +
                "`appointmentUid` TEXT, `stornoOf` TEXT, `device` TEXT NOT NULL, `attempts` INTEGER NOT NULL, `lastAttemptAt` INTEGER, " +
                "`pok` TEXT, `acceptedAt` INTEGER, `errorCode` INTEGER, `error` TEXT, `warnings` TEXT, PRIMARY KEY(`uid`))",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_eet_sales_soldAt` ON `eet_sales` (`soldAt`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_eet_sales_appointmentUid` ON `eet_sales` (`appointmentUid`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_eet_sales_stornoOf` ON `eet_sales` (`stornoOf`)")
    }
}
