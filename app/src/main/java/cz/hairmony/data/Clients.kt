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
import cz.hairmony.core.ChemKeys
import cz.hairmony.core.ImportedHistory
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** Klientka v kartotéce (zatím jen z importu historie). */
@Entity(tableName = "clients", indices = [Index("phone")])
data class Client(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String,
    /** Celá poznámka z Google Kontaktů beze změn. */
    val contactNotes: String,
    /** false = jméno jen z kalendáře, kontakt se nenašel. */
    val fromContact: Boolean,
    /**
     * Kdy byl klient z kartotéky smazaný (ms od 1970), null = je v kartotéce. Karta se jen skryje: provedené návštěvy
     * zůstanou pro statistiky a načtení historie ze souborů podle ní pozná, koho nemá vracet.
     */
    val deletedAt: Long? = null,
)

/** Minulá návštěva převzatá z kalendáře. */
@Entity(tableName = "history_visits", indices = [Index("clientId"), Index("startKey")])
data class HistoryVisit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: Long,
    /** Začátek jako [toKey]. */
    val startKey: Long,
    val durationMin: Int,
    /** Zkratka z kalendáře, např. „BMS“. */
    val code: String,
    /** ID úkonů z ceníku oddělená čárkou. */
    val serviceIds: String,
    val servicesLabel: String,
    /** Původní název události v kalendáři. */
    val title: String,
    /** Receptura z kontaktu ke stejnému dni. */
    val recipe: String?,
    /** Zkontrolované úkony naplánovaného termínu ([encodeItems]), jinak se odvodí ze zkratky. */
    val plannedItems: String? = null,
    /** Náročnost (délka vlasů) naplánovaného termínu, [cz.hairmony.core.HairLength.id]. */
    val hairLength: String? = null,
    /** Nízká náročnost naplánovaného termínu. */
    val lowDemand: Boolean = false,
) {
    val start get() = keyToDateTime(startKey)
}

/** Záznam z poznámky kontaktu (receptura). [epochDay] null = bez data. */
@Entity(tableName = "client_notes", indices = [Index("clientId")])
data class ClientNote(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: Long,
    val epochDay: Long?,
    /** Další data, ke kterým záznam patří (oddělená čárkou), např. „2019-01-08“. */
    val otherDates: String,
    val text: String,
) {
    val date: LocalDate? get() = epochDay?.let(LocalDate::ofEpochDay)
}

/** Řádek seznamu klientek. */
data class ClientSummary(
    val id: Long,
    val name: String,
    val phone: String,
    val fromContact: Boolean,
    val visits: Int,
    val lastKey: Long?,
    val lastLabel: String?,
)

@Dao
abstract class ClientDao {
    @Query(
        """
        SELECT c.id, c.name, c.phone, c.fromContact,
          (SELECT COUNT(*) FROM history_visits v WHERE v.clientId = c.id AND v.startKey < :nowKey) AS visits,
          (SELECT MAX(v.startKey) FROM history_visits v WHERE v.clientId = c.id AND v.startKey < :nowKey) AS lastKey,
          (SELECT v.servicesLabel FROM history_visits v WHERE v.clientId = c.id AND v.startKey < :nowKey
             ORDER BY v.startKey DESC LIMIT 1) AS lastLabel
        FROM clients c
        WHERE (c.deletedAt IS NOT NULL) = :deleted
        ORDER BY lastKey IS NULL, lastKey DESC, c.name
        """,
    )
    protected abstract fun summaries(nowKey: Long, deleted: Boolean): Flow<List<ClientSummary>>

    /** Klienti v kartotéce. */
    fun summaries(nowKey: Long): Flow<List<ClientSummary>> = summaries(nowKey, deleted = false)

    /** Smazaní klienti, jdou vrátit zpět. */
    fun deletedSummaries(nowKey: Long): Flow<List<ClientSummary>> = summaries(nowKey, deleted = true)

    @Query("SELECT * FROM clients WHERE id = :id")
    abstract suspend fun byId(id: Long): Client?

    @Query("SELECT * FROM clients WHERE phone = :phone AND deletedAt IS NULL LIMIT 1")
    abstract suspend fun byPhone(phone: String): Client?

    /** Karty s telefonem, i smazané ([Client.deletedAt]). */
    @Query("SELECT * FROM clients WHERE phone != '' ORDER BY name")
    abstract suspend fun withPhone(): List<Client>

    @Query("SELECT * FROM clients WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC, id")
    abstract suspend fun deleted(): List<Client>

    @Query("UPDATE clients SET deletedAt = :at WHERE id = :id")
    abstract suspend fun setDeletedAt(id: Long, at: Long?)

    @Query("DELETE FROM history_visits WHERE clientId = :clientId AND startKey >= :fromKey")
    abstract suspend fun deleteVisitsFrom(clientId: Long, fromKey: Long)

    /** Smazaný klient se stejným jménem a telefonem (bez telefonu jen podle jména). */
    suspend fun deletedLike(name: String, phone: String): Client? = deleted().firstOrNull { ChemKeys.samePerson(it.phone, it.name, phone, name) }

    @Query("SELECT * FROM history_visits WHERE clientId = :clientId ORDER BY startKey DESC")
    abstract suspend fun visits(clientId: Long): List<HistoryVisit>

    @Query("SELECT * FROM client_notes WHERE clientId = :clientId ORDER BY epochDay IS NULL, epochDay DESC")
    abstract suspend fun notes(clientId: Long): List<ClientNote>

    @Query("SELECT * FROM history_visits WHERE startKey >= :fromKey ORDER BY startKey")
    abstract suspend fun futureVisits(fromKey: Long): List<HistoryVisit>

    @Query("DELETE FROM history_visits WHERE id = :id")
    abstract suspend fun deleteVisit(id: Long)

    @Query("SELECT COUNT(*) FROM clients")
    abstract suspend fun count(): Int

    @Insert
    abstract suspend fun insert(c: Client): Long

    @Insert
    abstract suspend fun insertVisits(list: List<HistoryVisit>)

    @Insert
    abstract suspend fun insertNotes(list: List<ClientNote>)

    @Query("DELETE FROM clients")
    abstract suspend fun deleteClients()

    @Query("DELETE FROM history_visits")
    abstract suspend fun deleteVisits()

    @Query("DELETE FROM client_notes")
    abstract suspend fun deleteNotes()

    /**
     * Přidá klientku do kartotéky, pokud tam ještě není (podle telefonu, jinak podle jména). Smazaného klienta
     * se stejným jménem i telefonem vrátí i s historií.
     */
    @Transaction
    open suspend fun ensureClient(name: String, phone: String): Long {
        if (phone.isNotBlank()) byPhone(phone)?.let { return it.id }
        byName(name)?.let { if (phone.isBlank() || it.phone.isBlank()) return it.id }
        deletedLike(name, phone)?.let {
            setDeletedAt(it.id, null)
            return it.id
        }
        return insert(Client(name = name, phone = phone, contactNotes = "", fromContact = true))
    }

    @Query("UPDATE clients SET phone = :phone WHERE id = :id")
    abstract suspend fun setPhone(id: Long, phone: String)

    @Query("SELECT * FROM clients WHERE name = :name AND deletedAt IS NULL LIMIT 1")
    abstract suspend fun byName(name: String): Client?

    /** Smaže celou kartotéku (klientky, historii, poznámky), i dřív smazané klienty. */
    @Transaction
    open suspend fun clearAll() {
        deleteVisits()
        deleteNotes()
        deleteClients()
    }

    @Query("DELETE FROM history_visits WHERE clientId IN (SELECT id FROM clients WHERE deletedAt IS NULL)")
    protected abstract suspend fun deleteLiveVisits()

    @Query("DELETE FROM client_notes WHERE clientId IN (SELECT id FROM clients WHERE deletedAt IS NULL)")
    protected abstract suspend fun deleteLiveNotes()

    @Query("DELETE FROM clients WHERE deletedAt IS NULL")
    protected abstract suspend fun deleteLiveClients()

    /**
     * Nahradí celou kartotéku obsahem importu. Smazaní klienti zůstanou smazaní i se svou historií, ze souboru se
     * nevrátí. Vrací, kolik klientů se kvůli tomu přeskočilo.
     */
    @Transaction
    open suspend fun replaceAll(history: ImportedHistory): Int {
        deleteLiveVisits()
        deleteLiveNotes()
        deleteLiveClients()
        val deleted = deleted()
        val (skipped, clients) = history.clients.partition { c -> deleted.any { ChemKeys.samePerson(it.phone, it.name, c.phone, c.name) } }
        val ids = HashMap<String, Long>()
        clients.forEach { c ->
            val id = insert(Client(name = c.name, phone = c.phone, contactNotes = c.contactNotes, fromContact = c.fromContact))
            ids[c.key] = id
            insertNotes(
                c.entries.map { e ->
                    ClientNote(
                        clientId = id,
                        epochDay = e.date?.toEpochDay(),
                        otherDates = e.dates.drop(1).joinToString(","),
                        text = e.text,
                    )
                },
            )
        }
        insertVisits(
            history.visits.mapNotNull { v ->
                val id = ids[v.clientKey] ?: return@mapNotNull null
                HistoryVisit(
                    clientId = id,
                    startKey = v.start.toKey(),
                    durationMin = v.durationMin,
                    code = v.code,
                    serviceIds = v.serviceIds.joinToString(","),
                    servicesLabel = v.label,
                    title = v.title,
                    recipe = v.recipe,
                    plannedItems = v.plannedItems?.let(::encodeItems),
                    hairLength = v.hairLength?.id,
                    lowDemand = v.lowDemand,
                )
            },
        )
        return skipped.size
    }
}

/** Verze 1 → 2: přibyla kartotéka (klientky, historie návštěv, receptury). Termíny zůstávají. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `clients` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `phone` TEXT NOT NULL, `contactNotes` TEXT NOT NULL, `fromContact` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_clients_phone` ON `clients` (`phone`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `history_visits` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`clientId` INTEGER NOT NULL, `startKey` INTEGER NOT NULL, `durationMin` INTEGER NOT NULL, " +
                "`code` TEXT NOT NULL, `serviceIds` TEXT NOT NULL, `servicesLabel` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `recipe` TEXT)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_history_visits_clientId` ON `history_visits` (`clientId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_history_visits_startKey` ON `history_visits` (`startKey`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `client_notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`clientId` INTEGER NOT NULL, `epochDay` INTEGER, `otherDates` TEXT NOT NULL, `text` TEXT NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_client_notes_clientId` ON `client_notes` (`clientId`)")
    }
}

/** Verze 4 → 5: zkontrolované úkony a náročnost u naplánovaných návštěv z kartotéky. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `history_visits` ADD COLUMN `plannedItems` TEXT")
        db.execSQL("ALTER TABLE `history_visits` ADD COLUMN `hairLength` TEXT")
    }
}

/** Verze 5 → 6: nízká náročnost u termínů a naplánovaných návštěv. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `appointments` ADD COLUMN `lowDemand` INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE `history_visits` ADD COLUMN `lowDemand` INTEGER NOT NULL DEFAULT 0")
    }
}

/** Verze 8 → 9: smazaní klienti. */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `clients` ADD COLUMN `deletedAt` INTEGER")
    }
}
