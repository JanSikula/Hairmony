package cz.hairmony.eet

import androidx.room.withTransaction
import cz.hairmony.core.EetData
import cz.hairmony.core.EetDeadline
import cz.hairmony.core.EetEnvironment
import cz.hairmony.core.EetHeader
import cz.hairmony.core.EetResponse
import cz.hairmony.core.EetResponseException
import cz.hairmony.core.EetResult
import cz.hairmony.core.EetRules
import cz.hairmony.core.EetSale
import cz.hairmony.core.EetSales
import cz.hairmony.core.EetSigner
import cz.hairmony.core.Money
import cz.hairmony.data.AppDatabase
import cz.hairmony.sync.DeviceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Tržbu teď nejde zapsat, zpráva říká proč. */
class EetNotReadyException(message: String) : Exception(message)

/** Zapisuje tržby a posílá je Finanční správě přímo z telefonu. */
class EetService(
    private val db: AppDatabase,
    private val store: EetStore,
    private val keys: EetKeys,
    private val device: DeviceStore,
    private val client: EetClient,
    private val clock: () -> Instant = Instant::now,
    /** Naplánuje další pokus na pozadí, až bude internet. */
    private val retryLater: () -> Unit = {},
) {
    private val dao = db.eet()
    private val writing = Mutex()
    private val sending = Mutex()

    val environment: EetEnvironment get() = store.profile.environment

    /** Proč tento telefon teď nemůže evidovat tržby, nebo null, když může. */
    fun notReady(): String? {
        val profile = store.profile
        val certificate = keys.info(environment)
        return when {
            !device.registersSales ->
                if (device.eetDevice.isEmpty()) "Nejdřív v Nastavení → Tržby (EET) zvolte, že tržby eviduje tento telefon."
                else "Tržby eviduje telefon ${device.eetDeviceName}. Zapište ji v něm, aby neodešla dvakrát."
            certificate == null -> "V telefonu není certifikát. Načtěte ho v Nastavení → Tržby (EET)."
            certificate.expired(clock()) -> "Certifikátu skončila platnost. Načtěte nový v Nastavení → Tržby (EET)."
            profile.unitId.toIntOrNull()?.let { it > 0 } != true -> "V Nastavení → Tržby (EET) chybí číslo provozovny."
            EetRules.registerError(profile.registerId) != null -> "V Nastavení → Tržby (EET) opravte označení pokladny."
            else -> null
        }
    }

    /**
     * Zapíše tržbu a hned ji zkusí odeslat. Když se to nepovede, zůstane uložená a pošle se sama později.
     * [amount] je v haléřích.
     */
    suspend fun sell(amount: Long, label: String, appointmentUid: String? = null): EetSale {
        require(amount > 0) { "Částka musí být větší než nula" }
        return record(amount, label, appointmentUid, null) { environment ->
            val paid = appointmentUid?.let { uid -> EetSales.paidFor(uid, environment, dao.forAppointment(uid, environment.id).map { it.toSale() }) } ?: 0
            check(paid == 0L) { "Termín už je zaplacený (${Money.format(paid)})" }
        }
    }

    /** Storno celé tržby nebo její části. Původní záznam zůstává. */
    suspend fun storno(original: EetSale, amount: Long): EetSale {
        require(amount > 0) { "Částka musí být větší než nula" }
        require(original.stornoOf == null) { "Storno nejde stornovat, zapište novou tržbu" }
        return record(-amount, original.label, original.appointmentUid, original) { environment ->
            check(original.environment == environment) { "Tržba je z jiného prostředí" }
            val left = EetSales.remaining(original, dao.stornosOf(original.uid).map { it.toSale() })
            check(amount <= left) { "Stornovat jde nejvýš ${Money.format(left)}" }
        }
    }

    private suspend fun record(
        amount: Long,
        label: String,
        appointmentUid: String?,
        original: EetSale?,
        verify: suspend (EetEnvironment) -> Unit,
    ): EetSale = withContext(NonCancellable + Dispatchers.IO) {
        val sale = writing.withLock {
            notReady()?.let { throw EetNotReadyException(it) }
            val environment = environment
            val profile = store.profile
            val eic = keys.info(environment)!!.eic
            val now = clock().truncatedTo(ChronoUnit.SECONDS)
            val year = now.atZone(EetSigner.ZONE).year
            db.withTransaction {
                verify(environment)
                val order = (dao.lastOrder(environment.id, year) ?: 0) + 1
                val sale = EetSale(
                    uid = UUID.randomUUID().toString(),
                    environment = environment,
                    data = EetData(eic, profile.unitId, profile.registerId, EetRules.number(environment, year, order), now, amount),
                    label = label.trim(),
                    appointmentUid = appointmentUid,
                    stornoOf = original?.uid,
                    device = device.id,
                )
                dao.insert(EetSaleRow.of(sale, year, order))
                sale
            }
        }
        send(sale.uid)
        dao.byUid(sale.uid)!!.toSale().also { if (!it.sent) retryLater() }
    }

    /**
     * Pošle tržby, které ještě nejsou zaevidované. [force] zkusí i ty, které úřad odmítl.
     * Vrací false, když se to má brzy zkusit znovu.
     */
    suspend fun sendPending(force: Boolean = false): Boolean = withContext(NonCancellable + Dispatchers.IO) {
        if (!device.registersSales) return@withContext true
        var done = true
        for (row in dao.unsent()) {
            if (!force && !EetDeadline.isDue(row.toSale(), clock())) continue
            when (send(row.uid)) {
                Outcome.DONE -> Unit
                Outcome.LATER -> done = false
                // Bez spojení by čekaly i další, pokus pro ně nemá smysl.
                Outcome.OFFLINE -> return@withContext false
            }
        }
        done
    }

    /** Pošle zprávu v ověřovacím módu: úřad ji zkontroluje, ale nic neuloží. Vrací text pro uživatelku. */
    suspend fun verifyConnection(): String = withContext(Dispatchers.IO) {
        notReady()?.let { throw EetNotReadyException(it) }
        val environment = environment
        val now = clock()
        val data = EetData(keys.info(environment)!!.eic, store.profile.unitId, store.profile.registerId, "zkouska", now, 100)
        val header = EetHeader(sentAt = now, first = true, check = true)
        val message = keys.signer(environment)?.message(header, data) ?: throw EetNotReadyException("V telefonu není certifikát.")
        val result = try {
            EetResponse.parse(client.send(environment, message), header.uuid, environment)
        } catch (e: IOException) {
            error("Nepodařilo se spojit s Finanční správou (${e.message})")
        }
        when (result) {
            is EetResult.CheckedOk, is EetResult.Accepted ->
                "Spojení funguje, certifikát i údaje jsou v pořádku." + result.warnings.joinToString("") { "\nUpozornění úřadu: $it" }
            is EetResult.Refused -> error("Finanční správa zprávu odmítla: ${result.message} (kód ${result.code})")
        }
    }

    private enum class Outcome { DONE, LATER, OFFLINE }

    private suspend fun send(uid: String): Outcome = sending.withLock {
        val sale = dao.byUid(uid)?.toSale() ?: return Outcome.DONE
        if (sale.sent) return Outcome.DONE
        val signer = try {
            keys.signer(sale.environment)
        } catch (e: Exception) {
            null
        }
        if (signer == null) {
            dao.failed(uid, null, "V telefonu není certifikát")
            return Outcome.LATER
        }
        val now = clock()
        val header = EetHeader(sentAt = now, first = sale.attempts == 0)
        dao.attempt(uid, now.epochSecond)
        try {
            when (val r = EetResponse.parse(client.send(sale.environment, signer.message(header, sale.data)), header.uuid, sale.environment)) {
                is EetResult.Accepted -> {
                    dao.accepted(uid, r.pok, clock().epochSecond, r.warnings.joinToString("\n").ifEmpty { null })
                    Outcome.DONE
                }
                is EetResult.Refused -> if (r.temporary) {
                    dao.failed(uid, null, "Dočasná porucha u Finanční správy: ${r.message}")
                    Outcome.LATER
                } else {
                    dao.failed(uid, r.code, "${r.message} (kód ${r.code})")
                    Outcome.DONE
                }
                is EetResult.CheckedOk -> {
                    dao.failed(uid, null, "Finanční správa tržbu jen zkontrolovala, ale nezaevidovala")
                    Outcome.LATER
                }
            }
        } catch (e: IOException) {
            dao.failed(uid, null, "Bez spojení s Finanční správou")
            Outcome.OFFLINE
        } catch (e: EetResponseException) {
            dao.failed(uid, null, e.message ?: "Nesrozumitelná odpověď")
            Outcome.LATER
        } catch (e: Exception) {
            // Chyba podpisu nebo klíče nesmí shodit aplikaci, tržba je uložená a důvod se ukáže.
            dao.failed(uid, null, "Zprávu se nepodařilo podepsat nebo odeslat: ${e.message ?: e.javaClass.simpleName}")
            Outcome.LATER
        }
    }
}
