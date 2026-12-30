package cz.hairmony.sync

import androidx.room.withTransaction
import cz.hairmony.core.ChemKeys
import cz.hairmony.core.EetSales
import cz.hairmony.core.SyncEngine
import cz.hairmony.core.SyncKey
import cz.hairmony.core.SyncRecord
import cz.hairmony.data.AppDatabase
import cz.hairmony.data.AppSettings
import cz.hairmony.data.Appointment
import cz.hairmony.data.CatalogStore
import cz.hairmony.data.ChemistryRow
import cz.hairmony.data.Client
import cz.hairmony.data.ClientNote
import cz.hairmony.data.HistoryVisit
import cz.hairmony.data.ReminderStatus
import cz.hairmony.data.WorkHoursStore
import cz.hairmony.data.toKey
import cz.hairmony.eet.EetProfile
import cz.hairmony.eet.EetSaleRow
import cz.hairmony.eet.EetStore
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Převod dat aplikace na záznamy pro synchronizaci a zpět. Klientka je jeden záznam i s návštěvami
 * a poznámkami, chemie jeden záznam za návštěvu.
 *
 * Co platí jen v jednom telefonu (číslo události, kontakt, vybraný kalendář), se nesynchronizuje.
 */
class SyncData(
    private val db: AppDatabase,
    private val settings: AppSettings,
    private val workHours: WorkHoursStore,
    private val catalog: CatalogStore,
    private val device: DeviceStore,
    private val eet: EetStore,
) {
    private val dao = db.sync()

    /** Databáze přenesená z jiného telefonu (záloha Google): čísla událostí a značky v ní neplatí. */
    suspend fun ensureOwnDatabase() = db.withTransaction {
        val owner = dao.meta("device")
        if (owner == device.id) return@withTransaction
        if (owner != null) {
            db.appointments().forgetEvents()
            dao.clearMarks()
            dao.clearEventDeletes()
        }
        dao.setMeta(SyncMeta("device", device.id))
    }

    suspend fun export(): Map<SyncKey, JsonObject> {
        val out = LinkedHashMap<SyncKey, JsonObject>()
        db.appointments().all().forEach { out[SyncKey(APPOINTMENT, it.uid)] = appointmentJson(it) }
        val visits = dao.visits().groupBy { it.clientId }
        val notes = dao.notes().groupBy { it.clientId }
        clientIds().forEach { (key, c) -> out[key] = clientJson(c, visits[c.id].orEmpty(), notes[c.id].orEmpty()) }
        db.chemistry().all().groupBy { it.clientKey to it.startKey }.forEach { (k, rows) ->
            out[SyncKey(CHEMISTRY, "${k.second}|${k.first}")] = chemistryJson(k.first, k.second, rows)
        }
        settings.toMap().forEach { (k, v) -> out[SyncKey(SETTING, k)] = buildJsonObject { put("hodnota", v) } }
        workHours.toMap().forEach { (k, v) -> out[SyncKey(WORK_HOURS, k)] = buildJsonObject { put("hodnota", v) } }
        (catalog.toMap() + settings.calendarRefs()).forEach { (k, v) ->
            out[SyncKey(CONFIG, k)] = buildJsonObject { put("hodnota", v) }
        }
        if (device.smsDevice.isNotEmpty()) {
            out[SMS_DEVICE] = buildJsonObject {
                put("telefon", device.smsDevice)
                put("nazev", device.smsDeviceName)
            }
        }
        db.eet().all().forEach { out[SyncKey(SALE, it.uid)] = saleJson(it) }
        if (device.eetDevice.isNotEmpty()) {
            out[EET_DEVICE] = buildJsonObject {
                put("telefon", device.eetDevice)
                put("nazev", device.eetDeviceName)
            }
        }
        if (eet.profile != EetProfile()) {
            out[EET_PROFILE] = buildJsonObject { eet.profile.toMap().forEach { (k, v) -> put(k, v) } }
        }
        return out
    }

    /**
     * Zapíše záznamy do aplikace. [own] = data zapisuje tento telefon sám (obnova ze zálohy), takže k nim
     * má zapsat i události v kalendáři. Vrací záznamy, které se nepodařilo použít.
     */
    suspend fun apply(records: Map<SyncKey, SyncRecord>, own: Boolean = false): Set<SyncKey> {
        val appointments = db.appointments().all().associateBy { it.uid }
        val clients = clientIds().toMap()
        val failed = HashSet<SyncKey>()
        val hours = workHours.toMap().toMutableMap()
        var hoursChanged = false
        val prices = HashMap<String, String?>()
        // Seřazené, aby klientky se stejným klíčem dostaly v každém telefonu stejné pořadí.
        records.toSortedMap().forEach { (key, r) ->
            val body = r.body
            // Převod před zápisem: poškozený záznam nesmí nechat data napůl.
            try {
                when (key.kind) {
                    APPOINTMENT -> applyAppointment(appointments[key.uid], body?.let { appointment(key.uid, it) }, own)
                    CLIENT, DELETED_CLIENT -> applyClient(clients[key], body)
                    CHEMISTRY -> {
                        val start = key.uid.substringBefore('|').toLong()
                        val client = key.uid.substringAfter('|')
                        val rows = body?.let { chemistryRows(client, start, it) }.orEmpty()
                        db.chemistry().deleteVisit(client, start)
                        db.chemistry().insertAll(rows)
                    }
                    SETTING -> body?.let { settings.fromMap(mapOf(key.uid to it.text("hodnota"))) }
                    WORK_HOURS -> {
                        if (body == null) hours.remove(key.uid) else hours[key.uid] = body.text("hodnota")
                        hoursChanged = true
                    }
                    CONFIG -> {
                        val value = body?.text("hodnota")
                        when {
                            // Úprava ceníku nebo běžného týdne (klíč s dvojtečkou), jinak vybraný kalendář.
                            ':' !in key.uid -> settings.setCalendarRef(key.uid, value.orEmpty())
                            else -> prices[key.uid] = value
                        }
                    }
                    SMS_DEVICE.kind -> body?.let {
                        device.smsDevice = it.text("telefon")
                        device.smsDeviceName = it.text("nazev")
                    }
                    SALE -> body?.let { applySale(sale(key.uid, it)) }
                    EET -> body?.let {
                        when (key) {
                            EET_DEVICE -> device.setEetDevice(it.text("telefon"), it.text("nazev"))
                            EET_PROFILE -> eet.profile = EetProfile.fromMap(it.mapValues { (_, v) -> v.jsonPrimitive.content })
                            else -> failed += key
                        }
                    }
                    else -> failed += key
                }
            } catch (e: IllegalArgumentException) {
                failed += key
            } catch (e: NoSuchElementException) {
                failed += key
            }
        }
        if (records.keys.any { it.kind == CLIENT || it.kind == DELETED_CLIENT }) dropReturned()
        if (hoursChanged) workHours.replaceAll(hours)
        catalog.update(prices)
        return failed
    }

    /**
     * Nahradí data v telefonu zálohou. Záznamy, které v ní nejsou, se smažou. Volat v transakci.
     * Výjimkou jsou tržby: ty se jen doplní, žádná nezmizí a zaevidovaná zůstane zaevidovaná.
     * [own] = false při připojení k existujícím datům, kdy události zapsal jiný telefon.
     */
    suspend fun replaceWith(target: Map<SyncKey, JsonObject>, own: Boolean) {
        val local = export()
        val version = cz.hairmony.core.SyncVersion(0, "")
        val changes = HashMap<SyncKey, SyncRecord>()
        local.keys.filter { it.kind in DATA_KINDS && it !in target }.forEach { changes[it] = SyncRecord(version, null) }
        // Nastavení EET ze zálohy se použije jen v telefonu, kde ještě žádné není. Kdo tržby eviduje, obnova nemění.
        fun keep(k: SyncKey) = k == SMS_DEVICE || k == EET_DEVICE || (k == EET_PROFILE && k in local)
        target.filter { (k, b) -> !keep(k) && local[k]?.let(SyncEngine::hash) != SyncEngine.hash(b) }
            .forEach { (k, b) -> changes[k] = SyncRecord(version, b) }
        apply(changes, own)
    }

    private suspend fun clientIds(): List<Pair<SyncKey, Client>> {
        val used = HashMap<String, Int>()
        return dao.clients().map { c ->
            val base = (c.deletedAt?.let { "$it|" } ?: "") + ChemKeys.clientKey(c.phone, c.name)
            val n = used.merge(base, 1, Int::plus)
            SyncKey(if (c.deletedAt == null) CLIENT else DELETED_CLIENT, if (n == 1) base else "$base#$n") to c
        }
    }

    /**
     * Smazaný klient se nesmí vrátit z telefonu, který o smazání ještě nevěděl (synchronizace se zapnula až po něm)
     * ani zůstat dvakrát, když ho smazaly oba telefony. Odstraní karty, které už mezi smazanými celé jsou.
     */
    private suspend fun dropReturned() {
        val visits = dao.visits().groupBy({ it.clientId }, { it.startKey })
        val all = dao.clients()
        val kept = mutableListOf<Client>()
        // Nejdřív smazané od nejstaršího, ať v každém telefonu zůstane stejná karta.
        all.sortedWith(compareBy(nullsLast<Long>()) { it.deletedAt }).forEach { c ->
            val copy = kept.any { d ->
                val until = keyOf(d.deletedAt!!)
                ChemKeys.samePerson(d.phone, d.name, c.phone, c.name) && d.contactNotes == c.contactNotes &&
                    visits[d.id].orEmpty().containsAll(visits[c.id].orEmpty().filter { it < until })
            }
            if (copy) deleteCard(c.id) else if (c.deletedAt != null) kept += c
        }
    }

    private fun keyOf(millis: Long): Long = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault()).toKey()

    private suspend fun deleteCard(id: Long) {
        dao.deleteVisitsOf(id)
        dao.deleteNotesOf(id)
        dao.deleteClient(id)
    }

    // --- Termíny ---

    private suspend fun applyAppointment(local: Appointment?, remote: Appointment?, own: Boolean) {
        val appointments = db.appointments()
        if (remote == null) {
            if (local == null) return
            local.calendarEventId?.let { dao.deleteEventLater(PendingEventDelete(it)) }
            appointments.delete(local)
            return
        }
        if (local == null) {
            appointments.insert(if (own) remote.copy(calendarDevice = null) else remote)
            return
        }
        // Událost zapsal tento telefon, ale termín mezitím upravil jiný a zapsal vlastní.
        val lostEvent = !own && device.id == local.calendarDevice && remote.calendarDevice != local.calendarDevice
        val rewrite = own && !sameEvent(local, remote)
        if (lostEvent || rewrite) local.calendarEventId?.let { dao.deleteEventLater(PendingEventDelete(it)) }
        // Odeslaná připomínka zůstane odeslaná, i když ji souběžná úprava v druhém telefonu ještě neznala.
        val sent = local.reminderStatus == ReminderStatus.SENT && local.startKey == remote.startKey &&
            remote.reminderStatus in setOf(ReminderStatus.PENDING, ReminderStatus.FAILED)
        appointments.update(
            remote.copy(
                id = local.id,
                contactLookupKey = local.contactLookupKey,
                calendarEventId = if (lostEvent || rewrite) null else local.calendarEventId,
                calendarDevice = if (rewrite) null else if (own) local.calendarDevice else remote.calendarDevice,
                reminderStatus = if (sent) local.reminderStatus else remote.reminderStatus,
                reminderSentAt = if (sent) local.reminderSentAt else remote.reminderSentAt,
                reminderError = if (sent) local.reminderError else remote.reminderError,
            ),
        )
    }

    private fun sameEvent(a: Appointment, b: Appointment) =
        listOf(a.startKey, a.durationMin, a.clientName, a.phone, a.servicesLabel, a.hairLength, a.price, a.note) ==
            listOf(b.startKey, b.durationMin, b.clientName, b.phone, b.servicesLabel, b.hairLength, b.price, b.note)

    private fun appointmentJson(a: Appointment) = buildJsonObject {
        put("jmeno", a.clientName)
        put("telefon", a.phone)
        put("startKey", a.startKey)
        put("faze", a.phases)
        put("delkaMin", a.durationMin)
        put("delkaVlasu", a.hairLength)
        put("nizkaNarocnost", a.lowDemand)
        put("ukony", a.items)
        put("popis", a.servicesLabel)
        put("cena", a.price)
        put("poznamka", a.note)
        put("sms", a.reminderStatus)
        put("smsOdeslana", a.reminderSentAt)
        put("smsChyba", a.reminderError)
        put("vytvoreno", a.createdAt)
        put("udalostZapsal", a.calendarDevice)
    }

    private fun appointment(uid: String, o: JsonObject) = Appointment(
        uid = uid,
        clientName = o.text("jmeno"),
        phone = o.text("telefon"),
        startKey = o.long("startKey"),
        phases = o.text("faze"),
        durationMin = o.int("delkaMin"),
        hairLength = o.text("delkaVlasu"),
        lowDemand = o.getValue("nizkaNarocnost").jsonPrimitive.booleanOrNull ?: false,
        items = o.text("ukony"),
        servicesLabel = o.text("popis"),
        price = o.int("cena"),
        note = o.text("poznamka"),
        reminderStatus = o.text("sms"),
        reminderSentAt = o["smsOdeslana"]?.jsonPrimitive?.longOrNull,
        reminderError = o["smsChyba"]?.jsonPrimitive?.contentOrNull,
        createdAt = o.long("vytvoreno"),
        calendarDevice = o["udalostZapsal"]?.jsonPrimitive?.contentOrNull,
    )

    // --- Tržby (EET) ---

    /** Tržba se nikdy nemaže ani nevrací zpět, stav se jen doplní ([EetSales.merge]). */
    private suspend fun applySale(remote: EetSaleRow) {
        val local = db.eet().byUid(remote.uid)
        if (local == null) {
            db.eet().insert(remote)
        } else {
            val merged = EetSaleRow.of(EetSales.merge(local.toSale(), remote.toSale()), local.year, local.orderNo)
            if (merged != local) db.eet().update(merged)
        }
    }

    private fun saleJson(s: EetSaleRow) = buildJsonObject {
        put("prostredi", s.environment)
        put("eic", s.eic)
        put("provozovna", s.unitId)
        put("pokladna", s.registerId)
        put("cislo", s.number)
        put("rok", s.year)
        put("poradi", s.orderNo)
        put("cas", s.soldAt)
        put("castkaHal", s.amount)
        put("popis", s.label)
        putIfNotNull("termin", s.appointmentUid)
        putIfNotNull("stornoK", s.stornoOf)
        put("zapsal", s.device)
        put("pokusu", s.attempts)
        s.lastAttemptAt?.let { put("posledniPokus", it) }
        putIfNotNull("pok", s.pok)
        s.acceptedAt?.let { put("zaevidovano", it) }
        s.errorCode?.let { put("kodChyby", it) }
        putIfNotNull("chyba", s.error)
        putIfNotNull("varovani", s.warnings)
    }

    /** Převod přes [EetSaleRow.toSale] zároveň ověří údaje, poškozený záznam se odmítne. */
    private fun sale(uid: String, o: JsonObject) = EetSaleRow(
        uid = uid,
        environment = o.text("prostredi"),
        eic = o.text("eic"),
        unitId = o.text("provozovna"),
        registerId = o.text("pokladna"),
        number = o.text("cislo"),
        year = o.int("rok"),
        orderNo = o.int("poradi"),
        soldAt = o.long("cas"),
        amount = o.long("castkaHal"),
        label = o.text("popis"),
        appointmentUid = o["termin"]?.jsonPrimitive?.contentOrNull,
        stornoOf = o["stornoK"]?.jsonPrimitive?.contentOrNull,
        device = o.text("zapsal"),
        attempts = o.int("pokusu"),
        lastAttemptAt = o["posledniPokus"]?.jsonPrimitive?.longOrNull,
        pok = o["pok"]?.jsonPrimitive?.contentOrNull,
        acceptedAt = o["zaevidovano"]?.jsonPrimitive?.longOrNull,
        errorCode = o["kodChyby"]?.jsonPrimitive?.intOrNull,
        error = o["chyba"]?.jsonPrimitive?.contentOrNull,
        warnings = o["varovani"]?.jsonPrimitive?.contentOrNull,
    ).also { it.toSale() }

    // --- Kartotéka ---

    private suspend fun applyClient(local: Client?, body: JsonObject?) {
        if (body == null) {
            local?.let { deleteCard(it.id) }
            return
        }
        val client = Client(
            id = local?.id ?: 0,
            name = body.text("jmeno"),
            phone = body.text("telefon"),
            contactNotes = body.text("poznamka"),
            fromContact = body.getValue("zKontaktu").jsonPrimitive.booleanOrNull ?: true,
            deletedAt = body["smazano"]?.jsonPrimitive?.longOrNull,
        )
        fun visits(id: Long) = body.getValue("navstevy").jsonArray.map { el ->
            val o = el.jsonObject
            HistoryVisit(
                clientId = id,
                startKey = o.long("startKey"),
                durationMin = o.int("delkaMin"),
                code = o.text("zkratka"),
                serviceIds = o.text("ukony"),
                servicesLabel = o.text("popis"),
                title = o.text("nazev"),
                recipe = o["receptura"]?.jsonPrimitive?.contentOrNull,
                plannedItems = o["polozky"]?.jsonPrimitive?.contentOrNull,
                hairLength = o["delkaVlasu"]?.jsonPrimitive?.contentOrNull,
                lowDemand = o["nizkaNarocnost"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }
        fun notes(id: Long) = body.getValue("zaznamy").jsonArray.map { el ->
            val o = el.jsonObject
            ClientNote(
                clientId = id,
                epochDay = o["den"]?.jsonPrimitive?.longOrNull,
                otherDates = o.text("dalsiData"),
                text = o.text("text"),
            )
        }
        // Nejdřív ověřit, že jde vše převést.
        visits(0)
        notes(0)
        local?.let {
            dao.deleteVisitsOf(it.id)
            dao.deleteNotesOf(it.id)
        }
        val id = dao.saveClient(client)
        db.clients().insertVisits(visits(id))
        db.clients().insertNotes(notes(id))
    }

    private fun clientJson(c: Client, visits: List<HistoryVisit>, notes: List<ClientNote>) = buildJsonObject {
        put("jmeno", c.name)
        put("telefon", c.phone)
        put("poznamka", c.contactNotes)
        put("zKontaktu", c.fromContact)
        c.deletedAt?.let { put("smazano", it) }
        put(
            "navstevy",
            buildJsonArray {
                visits.forEach { v ->
                    add(
                        buildJsonObject {
                            put("startKey", v.startKey)
                            put("delkaMin", v.durationMin)
                            put("zkratka", v.code)
                            put("ukony", v.serviceIds)
                            put("popis", v.servicesLabel)
                            put("nazev", v.title)
                            putIfNotNull("receptura", v.recipe)
                            putIfNotNull("polozky", v.plannedItems)
                            putIfNotNull("delkaVlasu", v.hairLength)
                            if (v.lowDemand) put("nizkaNarocnost", true)
                        },
                    )
                }
            },
        )
        put(
            "zaznamy",
            buildJsonArray {
                notes.forEach { n ->
                    add(
                        buildJsonObject {
                            n.epochDay?.let { put("den", it) }
                            put("dalsiData", n.otherDates)
                            put("text", n.text)
                        },
                    )
                }
            },
        )
    }

    // --- Chemie ---

    private fun chemistryJson(clientKey: String, startKey: Long, rows: List<ChemistryRow>) = buildJsonObject {
        put("klientka", clientKey)
        put("startKey", startKey)
        put(
            "radky",
            buildJsonArray {
                rows.sortedBy { it.position }.forEach { r ->
                    add(
                        buildJsonObject {
                            put("poradi", r.position)
                            put("barva", r.code)
                            put("mnozstvi", r.amountG)
                            r.minutes?.let { put("casMin", it) }
                            put("chemie", r.type)
                            r.oxidantPct?.let { put("oxidantPct", it) }
                            r.oxidantG?.let { put("oxidantG", it) }
                            put("poznamka", r.note)
                        },
                    )
                }
            },
        )
    }

    private fun chemistryRows(clientKey: String, startKey: Long, body: JsonObject) = body.getValue("radky").jsonArray.map { el ->
        val o = el.jsonObject
        ChemistryRow(
            clientKey = clientKey,
            startKey = startKey,
            position = o.int("poradi"),
            code = o.text("barva"),
            amountG = requireNotNull(o.getValue("mnozstvi").jsonPrimitive.doubleOrNull),
            minutes = o["casMin"]?.jsonPrimitive?.intOrNull,
            type = o.text("chemie"),
            oxidantPct = o["oxidantPct"]?.jsonPrimitive?.doubleOrNull,
            oxidantG = o["oxidantG"]?.jsonPrimitive?.doubleOrNull,
            note = o.text("poznamka"),
        )
    }

    companion object {
        const val APPOINTMENT = "termin"
        const val CLIENT = "klientka"

        /**
         * Klient smazaný z kartotéky, i s historií. Vlastní druh, ne údaj v [CLIENT]: starší verze aplikace tak uvidí
         * obyčejné smazání karty a historii převezme po aktualizaci.
         */
        const val DELETED_CLIENT = "smazanyKlient"
        const val CHEMISTRY = "chemie"
        const val SETTING = "nastaveni"
        const val WORK_HOURS = "pracovniDoba"

        /**
         * Ceník, běžný týden a vybrané kalendáře. Vlastní druh, ne [SETTING]: starší verze aplikace neznámý druh
         * přeskočí a po aktualizaci ho převezme, neznámé nastavení by si zapamatovala jako smazané.
         */
        const val CONFIG = "konfigurace"
        val SMS_DEVICE = SyncKey("telefon", "sms")

        /** Tržby a nastavení EET. Certifikát ani heslo tu nejsou a být nesmí. */
        const val SALE = "trzba"

        /**
         * Vlastní druh i pro telefon, který eviduje tržby: verze 1.0 bere každý záznam druhu „telefon“ jako telefon
         * pro SMS.
         */
        private const val EET = "eet"
        val EET_DEVICE = SyncKey(EET, "telefon")
        val EET_PROFILE = SyncKey(EET, "provozovna")
        private val DATA_KINDS = setOf(APPOINTMENT, CLIENT, DELETED_CLIENT, CHEMISTRY, WORK_HOURS, CONFIG)
    }
}

private fun JsonObject.text(k: String): String = getValue(k).jsonPrimitive.content
private fun JsonObject.long(k: String): Long = requireNotNull(getValue(k).jsonPrimitive.longOrNull) { k }
private fun JsonObject.int(k: String): Int = requireNotNull(getValue(k).jsonPrimitive.intOrNull) { k }
private fun JsonObjectBuilder.putIfNotNull(k: String, v: String?) {
    if (v != null) put(k, v)
}
