package cz.hairmony.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import cz.hairmony.core.ChemRow
import cz.hairmony.core.ChemType
import cz.hairmony.core.ChemVisit

/**
 * Řádek chemie u návštěvy. Návštěva se pozná podle klientky ([clientKey], viz `ChemKeys`) a začátku,
 * takže chemie zůstane i po novém načtení kartotéky nebo po převzetí termínu do aplikace.
 */
@Entity(tableName = "chemistry", indices = [Index("clientKey", "startKey")])
data class ChemistryRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientKey: String,
    val startKey: Long,
    /** Pořadí řádku u návštěvy. */
    val position: Int,
    /** Kód barvy, např. „6/00“. */
    val code: String,
    val amountG: Double,
    val minutes: Int?,
    /** [ChemType.id]: barva / melir / trvala. */
    val type: String,
    val oxidantPct: Double?,
    val oxidantG: Double?,
    val note: String = "",
) {
    fun toCore() = ChemRow(code, amountG, ChemType.fromId(type) ?: ChemType.BARVA, minutes, oxidantPct, oxidantG, note)

    companion object {
        fun of(clientKey: String, startKey: Long, position: Int, r: ChemRow) = ChemistryRow(
            clientKey = clientKey, startKey = startKey, position = position, code = r.code.trim(),
            amountG = r.amountG, minutes = r.minutes, type = r.type.id, oxidantPct = r.oxidantPct, oxidantG = r.oxidantG,
            note = r.note.trim(),
        )
    }
}

@Dao
abstract class ChemistryDao {
    @Query("SELECT * FROM chemistry WHERE clientKey = :clientKey AND startKey = :startKey ORDER BY position")
    abstract suspend fun forVisit(clientKey: String, startKey: Long): List<ChemistryRow>

    @Query("SELECT * FROM chemistry ORDER BY clientKey, startKey, position")
    abstract suspend fun all(): List<ChemistryRow>

    /** Začátky návštěv klientky, které mají zapsanou chemii. */
    @Query("SELECT DISTINCT startKey FROM chemistry WHERE clientKey = :clientKey")
    abstract suspend fun visitsWithChemistry(clientKey: String): List<Long>

    @Insert
    abstract suspend fun insertAll(rows: List<ChemistryRow>)

    @Query("DELETE FROM chemistry WHERE clientKey = :clientKey AND startKey = :startKey")
    abstract suspend fun deleteVisit(clientKey: String, startKey: Long)

    @Query("UPDATE chemistry SET clientKey = :to WHERE clientKey = :from AND startKey = :startKey")
    abstract suspend fun moveVisit(from: String, to: String, startKey: Long)

    @Query("DELETE FROM chemistry")
    abstract suspend fun deleteAll()

    /** Nahradí chemii jedné návštěvy. */
    @Transaction
    open suspend fun replaceVisit(clientKey: String, startKey: Long, rows: List<ChemRow>) {
        deleteVisit(clientKey, startKey)
        insertAll(rows.mapIndexed { i, r -> ChemistryRow.of(clientKey, startKey, i, r) })
    }

    /** Nahradí chemii návštěv z importu (ostatní zapsaná chemie zůstane). */
    @Transaction
    open suspend fun replaceVisits(visits: List<ChemVisit>) {
        visits.forEach { v -> replaceVisit(v.clientKey, v.start.toKey(), v.rows) }
    }

    /** Celá zapsaná chemie po návštěvách. */
    suspend fun allVisits(): List<ChemVisit> = all().groupBy { it.clientKey to it.startKey }
        .map { (k, rows) -> ChemVisit(k.first, keyToDateTime(k.second), rows.map { it.toCore() }) }
}

/** Verze 2 → 3: přibyla chemie u návštěv. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `chemistry` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`clientKey` TEXT NOT NULL, `startKey` INTEGER NOT NULL, `position` INTEGER NOT NULL, " +
                "`code` TEXT NOT NULL, `amountG` REAL NOT NULL, `minutes` INTEGER, `type` TEXT NOT NULL, " +
                "`oxidantPct` REAL, `oxidantG` REAL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_chemistry_clientKey_startKey` ON `chemistry` (`clientKey`, `startKey`)")
    }
}

/** Verze 3 → 4: poznámka u řádku chemie. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `chemistry` ADD COLUMN `note` TEXT NOT NULL DEFAULT ''")
    }
}
