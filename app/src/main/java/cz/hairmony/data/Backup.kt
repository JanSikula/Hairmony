package cz.hairmony.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Ruční záloha do souboru (např. na Google Disk přes „Uložit do“).
 * Automatickou zálohu dělá Android sám přes zálohu Google, pokud je v telefonu zapnutá.
 */
class Backup(
    private val dao: AppointmentDao,
    private val chemistry: ChemistryDao,
    private val settings: AppSettings,
    private val workHours: WorkHoursStore,
) {

    suspend fun export(): String {
        val root = buildJsonObject {
            put("format", "hairmony-zaloha")
            put("verze", 1)
            put("nastaveni", JsonObject(settings.toMap().mapValues { JsonPrimitive(it.value) }))
            put("pracovniDoba", JsonObject(workHours.toMap().mapValues { JsonPrimitive(it.value) }))
            put("terminy", buildJsonArray {
                dao.all().forEach { a ->
                    add(buildJsonObject {
                        put("jmeno", a.clientName)
                        put("telefon", a.phone)
                        a.contactLookupKey?.let { put("kontakt", it) }
                        put("zacatek", a.start.toString())
                        put("startKey", a.startKey)
                        put("faze", a.phases)
                        put("delkaMin", a.durationMin)
                        put("delkaVlasu", a.hairLength)
                        if (a.lowDemand) put("nizkaNarocnost", true)
                        put("ukony", a.items)
                        put("popis", a.servicesLabel)
                        put("cena", a.price)
                        put("poznamka", a.note)
                        a.calendarEventId?.let { put("udalost", it) }
                        put("sms", a.reminderStatus)
                        a.reminderSentAt?.let { put("smsOdeslana", it) }
                    })
                }
            })
            put("chemie", buildJsonArray {
                chemistry.all().forEach { r ->
                    add(buildJsonObject {
                        put("klientka", r.clientKey)
                        put("startKey", r.startKey)
                        put("poradi", r.position)
                        put("barva", r.code)
                        put("mnozstvi", r.amountG)
                        r.minutes?.let { put("casMin", it) }
                        put("chemie", r.type)
                        r.oxidantPct?.let { put("oxidantPct", it) }
                        r.oxidantG?.let { put("oxidantG", it) }
                        if (r.note.isNotEmpty()) put("poznamka", r.note)
                    })
                }
            })
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), root)
    }

    /** Nahradí všechny termíny a nastavení obsahem zálohy. Vrací počet obnovených termínů. */
    suspend fun import(text: String): Int {
        val root = Json.parseToJsonElement(text).jsonObject
        require(root["format"]?.jsonPrimitive?.contentOrNull == "hairmony-zaloha") { "Soubor není záloha Hairmony" }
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
