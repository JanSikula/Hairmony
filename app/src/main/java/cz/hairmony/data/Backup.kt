package cz.hairmony.data

import cz.hairmony.core.SyncFile
import cz.hairmony.sync.DeviceStore
import cz.hairmony.sync.LegacyUids
import cz.hairmony.sync.SyncManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Ruční záloha do souboru. Automatickou zálohu a synchronizaci dělá [SyncManager].
 */
class Backup(
    private val dao: AppointmentDao,
    private val chemistry: ChemistryDao,
    private val settings: AppSettings,
    private val workHours: WorkHoursStore,
    private val sync: SyncManager,
    private val device: DeviceStore,
) {

    /** Celá data aplikace včetně kartotéky, stejný formát jako synchronizace. */
    suspend fun export(): String = sync.exportFile()

    /** Nahradí data aplikace obsahem zálohy. Vrací počet obnovených termínů. */
    suspend fun import(text: String): Int = if (SyncFile.matches(text)) sync.importFile(text) else importOld(text)

    /** Záloha ze starší verze aplikace (bez kartotéky): nahradí termíny, chemii a nastavení. */
    private suspend fun importOld(text: String): Int {
        val root = Json.parseToJsonElement(text).jsonObject
        require(root["format"]?.jsonPrimitive?.contentOrNull == "hairmony-zaloha") { "Soubor není záloha Hairmony" }
        val uids = LegacyUids()
        val list = root["terminy"]!!.jsonArray.map { el ->
            val o = el.jsonObject
            fun s(k: String) = o[k]?.jsonPrimitive?.contentOrNull
            Appointment(
                clientName = s("jmeno") ?: "",
                phone = s("telefon") ?: "",
                contactLookupKey = s("kontakt"),
                startKey = o["startKey"]!!.jsonPrimitive.longOrNull!!,
                phases = s("faze")!!,
                durationMin = o["delkaMin"]!!.jsonPrimitive.intOrNull!!,
                hairLength = s("delkaVlasu")!!,
                lowDemand = o["nizkaNarocnost"]?.jsonPrimitive?.booleanOrNull ?: false,
                items = s("ukony") ?: "",
                servicesLabel = s("popis") ?: "",
                price = o["cena"]?.jsonPrimitive?.intOrNull ?: 0,
                note = s("poznamka") ?: "",
                calendarEventId = o["udalost"]?.jsonPrimitive?.longOrNull,
                reminderStatus = s("sms") ?: ReminderStatus.PENDING,
                reminderSentAt = o["smsOdeslana"]?.jsonPrimitive?.longOrNull,
                uid = uids.next(o["startKey"]!!.jsonPrimitive.longOrNull!!, s("telefon") ?: "", s("jmeno") ?: ""),
                calendarDevice = o["udalost"]?.let { device.id },
            )
        }
        root["nastaveni"]?.jsonObject?.let { m ->
            settings.fromMap(m.mapValues { it.value.jsonPrimitive.contentOrNull ?: "" })
        }
        // Starší záloha výjimky pracovní doby nemá: pak zůstanou, jak jsou.
        root["pracovniDoba"]?.jsonObject?.let { m ->
            workHours.replaceAll(m.mapValues { it.value.jsonPrimitive.contentOrNull ?: "" })
        }
        // Starší záloha chemii nemá: pak zapsaná chemie zůstane, jak je.
        val chem = root["chemie"]?.jsonArray?.map { el ->
            val o = el.jsonObject
            ChemistryRow(
                clientKey = o["klientka"]!!.jsonPrimitive.content,
                startKey = o["startKey"]!!.jsonPrimitive.longOrNull!!,
                position = o["poradi"]?.jsonPrimitive?.intOrNull ?: 0,
                code = o["barva"]!!.jsonPrimitive.content,
                amountG = o["mnozstvi"]!!.jsonPrimitive.doubleOrNull ?: 0.0,
                minutes = o["casMin"]?.jsonPrimitive?.intOrNull,
                type = o["chemie"]!!.jsonPrimitive.content,
                oxidantPct = o["oxidantPct"]?.jsonPrimitive?.doubleOrNull,
                oxidantG = o["oxidantG"]?.jsonPrimitive?.doubleOrNull,
                note = o["poznamka"]?.jsonPrimitive?.contentOrNull ?: "",
            )
        }
        dao.deleteAll()
        dao.insertAll(list)
        if (chem != null) {
            chemistry.deleteAll()
            chemistry.insertAll(chem)
        }
        return list.size
    }
}
