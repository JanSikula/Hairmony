package cz.hairmony.sync

import androidx.room.InvalidationTracker
import androidx.room.withTransaction
import cz.hairmony.core.SyncEngine
import cz.hairmony.core.SyncFile
import cz.hairmony.core.SyncKey
import cz.hairmony.core.SyncMark
import cz.hairmony.core.SyncRecord
import cz.hairmony.core.SyncSnapshot
import cz.hairmony.core.SyncVersion
import cz.hairmony.data.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean

/** Stav synchronizace pro obrazovky. */
data class SyncStatus(
    val busy: Boolean = false,
    val lastSync: Long = 0,
    val error: String? = null,
    /** Google chce znovu souhlas, bez něj synchronizace stojí. */
    val consentNeeded: Boolean = false,
)

/** Data jiného telefonu nalezená na Google účtu. */
data class OtherPhone(val name: String, val savedAt: Long, val appointments: Int, val clients: Int)

/** Uložený stav, ke kterému se jde vrátit. */
data class RestorePoint(val fileId: String, val label: String)

/**
 * Záloha a synchronizace. Každý telefon má v úložišti svůj soubor `telefon-<id>` s celým stavem, ostatní
 * soubory jen čte ([SyncEngine]). K tomu jednou denně kopie `zaloha-<datum>-…` se stavem před prvními změnami dne.
 */
class SyncManager(
    private val db: AppDatabase,
    private val data: SyncData,
    private val device: DeviceStore,
    private val cloud: CloudStore,
    /** Dopíše a uklidí události v kalendáři po přijatých změnách. */
    private val syncCalendar: suspend () -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private val dirty = AtomicBoolean(true)

    /** Už zpracované soubory ostatních telefonů (id → stamp). */
    private val seen = HashMap<String, String>()
    private val state = MutableStateFlow(SyncStatus(lastSync = device.lastSync))
    val status: StateFlow<SyncStatus> = state.asStateFlow()

    /** Zavolá [onChange] po každé změně dat aplikace. */
    fun watchDatabase(onChange: () -> Unit) {
        db.invalidationTracker.addObserver(
            object : InvalidationTracker.Observer(arrayOf("appointments", "clients", "history_visits", "client_notes", "chemistry", "eet_sales")) {
                override fun onInvalidated(tables: Set<String>) = changed(onChange)
            },
        )
    }

    fun changed(onChange: () -> Unit) {
        dirty.set(true)
        if (device.enabled) onChange()
    }

    /** Ostatní telefony, které mají na účtu data. Vyhodí [ConsentNeededException], když chybí souhlas. */
    suspend fun otherPhones(): List<OtherPhone> = mutex.withLock {
        cloud.list().filter(::isOther).map { SyncFile.decode(cloud.read(it.id)) }.map(::describe).sortedByDescending { it.savedAt }
    }

    /**
     * Zapne synchronizaci. [replaceLocal] = data v tomto telefonu nahradit těmi z účtu, jinak se spojí
     * (u stejných záznamů mají přednost data z účtu).
     */
    suspend fun enable(replaceLocal: Boolean) {
        mutex.withLock {
            data.ensureOwnDatabase()
            device.account = cloud.account()
            if (replaceLocal) {
                saveCopy(cloud.list(), "pred-pripojenim")
                val others = cloud.list().filter(::isOther).map { SyncFile.decode(cloud.read(it.id)).records }
                val merged = SyncEngine.incoming(emptyMap(), others)
                db.withTransaction {
                    data.replaceWith(merged.live(), own = false)
                    db.sync().clearMarks()
                }
            }
            seen.clear()
            dirty.set(true)
            device.enabled = true
        }
        sync()
    }

    /** Vypne synchronizaci v tomto telefonu, data zůstanou v telefonu i na účtu. */
    suspend fun disable() = mutex.withLock {
        device.enabled = false
        device.account = null
        state.value = SyncStatus(lastSync = device.lastSync)
    }

    /** Připomínky bude posílat tento telefon. */
    suspend fun takeSms() {
        mutex.withLock { device.claimSms() }
        dirty.set(true)
        sync()
    }

    /** Tržby (EET) bude evidovat tento telefon. */
    suspend fun takeEet() {
        mutex.withLock { device.setEetDevice(device.id, device.name) }
        dirty.set(true)
        sync()
    }

    /** Stáhne změny z ostatních telefonů a uloží vlastní. Vrací false, když se to má zkusit později. */
    suspend fun sync(): Boolean {
        if (!device.enabled) return true
        return mutex.withLock { attempt { syncLocked() } }
    }

    private suspend fun attempt(block: suspend () -> Unit): Boolean {
        state.update { it.copy(busy = true) }
        return try {
            block()
            device.lastSync = clock()
            state.value = SyncStatus(lastSync = device.lastSync)
            true
        } catch (e: ConsentNeededException) {
            state.update { it.copy(error = e.message, consentNeeded = true) }
            true
        } catch (e: IOException) {
            state.update { it.copy(error = "Bez spojení s Google Diskem, zkusí se to znovu (${e.message})", consentNeeded = false) }
            false
        } catch (e: SyncException) {
            state.update { it.copy(error = e.message, consentNeeded = false) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Poškozený soubor apod. nesmí shodit aplikaci, chyba se ukáže v Nastavení.
            state.update { it.copy(error = e.message ?: "Synchronizace se nepovedla", consentNeeded = false) }
            true
        } finally {
            state.update { it.copy(busy = false) }
        }
    }

    private suspend fun syncLocked() {
        data.ensureOwnDatabase()
        val files = cloud.list()
        val mineFile = files.firstOrNull { it.name == myFile() }
        val others = files.filter { isOther(it) && seen[it.id] != it.stamp }
        if (others.isEmpty() && mineFile != null && !dirty.get()) return
        val remote = others.map { SyncFile.decode(cloud.read(it.id)).records }

        dirty.set(false)
        try {
            if (files.none { it.name.startsWith(copyPrefix(LocalDate.now())) && it.name.endsWith(device.id) }) saveCopy(files, null)
            val (records, received) = db.withTransaction { merge(remote) }
            if (received) syncCalendar()

            val hash = SyncEngine.hash(records.toSortedMap().entries.joinToString("\n") { (k, r) -> "$k ${r.version} ${r.body?.let(SyncEngine::hash)}" })
            if (mineFile == null || hash != device.uploaded) {
                cloud.write(myFile(), SyncFile.encode(snapshot(records)), mineFile?.id)
                device.uploaded = hash
            }
        } catch (e: Throwable) {
            dirty.set(true)
            throw e
        }
        others.forEach { seen[it.id] = it.stamp }
    }

    /** Spojí data telefonu se záznamy ostatních. Vrací celý nový stav a jestli něco přišlo. */
    private suspend fun merge(remote: List<Map<SyncKey, SyncRecord>>): Pair<Map<SyncKey, SyncRecord>, Boolean> {
        val known = marks()
        val now = clock()
        val mine = SyncEngine.detect(data.export(), known, now, device.id, baseline = known.isEmpty() && remote.any { it.isNotEmpty() })
        val incoming = SyncEngine.incoming(mine, remote)
        val failed = if (incoming.isEmpty()) emptySet() else data.apply(incoming)
        if (device.smsDevice.isEmpty()) device.claimSms()

        // Stav po zápisu: co telefon opravdu drží, aby se příště neposílalo jako nová změna.
        val after = data.export()
        val state = HashMap<SyncKey, SyncRecord>()
        (after.keys + mine.keys + incoming.keys).forEach { key ->
            val body = after[key]
            val received = incoming[key]?.takeIf { key !in failed }
            state[key] = when {
                key in failed -> mine[key] ?: return@forEach
                received == null -> mine[key]?.takeIf { it.body == body }
                    // Přijaté změny upravily i jiný záznam (karta smazaného klienta): to je nová změna.
                    ?: SyncRecord(SyncVersion(maxOf(now, (mine[key]?.version?.at ?: 0) + 1), device.id), body)
                // Druhý telefon poslal kartu, která je tu smazaná: smazání se pošle i jemu.
                body == null && received.body != null && key.kind in CARDS ->
                    SyncRecord(SyncVersion(maxOf(now, received.version.at + 1), device.id), null)
                // Zápis si něco ponechal z telefonu (odeslaná SMS, zaevidovaná tržba): to je nová změna i pro ostatní.
                body != null && keptLocal(key, body, received) ->
                    SyncRecord(SyncVersion(maxOf(now, received.version.at + 1), device.id), body)
                else -> SyncRecord(received.version, body)
            }
        }
        db.sync().saveMarks(
            state.map { (k, r) -> SyncMarkRow(k.kind, k.uid, r.version.at, r.version.by, r.body?.let(SyncEngine::hash)) },
        )
        return state to incoming.isNotEmpty()
    }

    private fun keptLocal(key: SyncKey, body: JsonObject, received: SyncRecord): Boolean = when (key.kind) {
        SyncData.APPOINTMENT -> received.body != null && body["sms"] != received.body?.get("sms")
        SyncData.SALE -> received.body?.let(SyncEngine::hash) != SyncEngine.hash(body)
        else -> false
    }

    private suspend fun marks(): Map<SyncKey, SyncMark> =
        db.sync().marks().associate { SyncKey(it.kind, it.uid) to SyncMark(SyncVersion(it.changedAt, it.changedBy), it.hash) }

    // --- Kopie a obnova ---

    /** Kopie před hromadným smazáním. Když ji nejde uložit, vyhodí chybu a mazat se nemá. */
    suspend fun copyBeforeDelete() {
        if (device.enabled) mutex.withLock { saveCopy(cloud.list(), "pred-smazanim") }
    }

    /** Místa, ke kterým se jde vrátit, nejnovější první. */
    suspend fun restorePoints(): List<RestorePoint> = mutex.withLock {
        cloud.list().filter { it.name.startsWith(COPY) }.sortedByDescending { it.name }.mapNotNull { f ->
            val part = f.name.removePrefix(COPY)
            val date = runCatching { LocalDate.parse(part.take(10)) }.getOrNull() ?: return@mapNotNull null
            val time = part.drop(11).take(4)
            val label = "${date.dayOfMonth}. ${date.monthValue}. ${date.year}  ${time.take(2)}:${time.drop(2)}" +
                when {
                    "pred-pripojenim" in part -> " (před připojením telefonu)"
                    "pred-smazanim" in part -> " (před smazáním)"
                    "pred-obnovou" in part -> " (před obnovou)"
                    else -> ""
                }
            RestorePoint(f.id, label)
        }
    }

    /** Vrátí data ke kopii, i v ostatních telefonech. Současný stav se předtím uloží jako další kopie. */
    suspend fun restore(point: RestorePoint) {
        mutex.withLock {
            val snapshot = SyncFile.decode(cloud.read(point.fileId))
            saveCopy(cloud.list(), "pred-obnovou")
            replaceLocal(snapshot)
        }
        syncCalendar()
        sync()
    }

    /** Obsah ruční zálohy do souboru: celá data telefonu. */
    suspend fun exportFile(): String = db.withTransaction { SyncFile.encode(currentSnapshot()) }

    /** Obnova z ručně uloženého souboru. Vrací počet termínů. */
    suspend fun importFile(text: String): Int {
        val snapshot = SyncFile.decode(text)
        mutex.withLock {
            data.ensureOwnDatabase()
            replaceLocal(snapshot)
        }
        syncCalendar()
        return snapshot.live(SyncData.APPOINTMENT)
    }

    private suspend fun replaceLocal(s: SyncSnapshot) {
        db.withTransaction { data.replaceWith(s.records.live(), own = true) }
        dirty.set(true)
    }

    private suspend fun currentSnapshot() = snapshot(SyncEngine.detect(data.export(), marks(), clock(), device.id))

    /** Uloží kopii současného stavu telefonu a smaže nejstarší vlastní kopie. */
    private suspend fun saveCopy(files: List<CloudFile>, note: String?) {
        val name = copyPrefix(LocalDate.now()) + LocalTime.now().format(DateTimeFormatter.ofPattern("HHmm")) +
            (note?.let { "-$it" } ?: "") + "-" + device.id
        val snapshot = db.withTransaction { currentSnapshot() }
        // Prázdný (právě nainstalovaný) telefon není co zálohovat.
        if (snapshot.live(SyncData.APPOINTMENT) + snapshot.live(SyncData.CLIENT) == 0) return
        cloud.write(name, SyncFile.encode(snapshot))
        files.filter { it.name.startsWith(COPY) && it.name.endsWith(device.id) }
            .sortedByDescending { it.name }.drop(KEEP_COPIES - 1).forEach { cloud.delete(it.id) }
    }

    private fun snapshot(records: Map<SyncKey, SyncRecord>) = SyncSnapshot(device.id, device.name, clock(), records)
    private fun describe(s: SyncSnapshot) = OtherPhone(s.deviceName, s.savedAt, s.live(SyncData.APPOINTMENT), s.live(SyncData.CLIENT))
    private fun Map<SyncKey, SyncRecord>.live() = mapNotNull { (k, r) -> r.body?.let { k to it } }.toMap()
    private fun myFile() = PHONE + device.id
    private fun isOther(f: CloudFile) = f.name.startsWith(PHONE) && f.name != myFile()
    private fun copyPrefix(date: LocalDate) = "$COPY$date-"

    private companion object {
        const val PHONE = "telefon-"
        const val COPY = "zaloha-"
        const val KEEP_COPIES = 30
        val CARDS = setOf(SyncData.CLIENT, SyncData.DELETED_CLIENT)
    }
}
