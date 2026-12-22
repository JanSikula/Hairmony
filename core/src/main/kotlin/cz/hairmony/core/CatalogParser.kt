package cz.hairmony.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.DayOfWeek
import java.time.LocalTime

/** Načte ceník a pracovní dobu ze souboru ve formátu `sluzby.json`. */
object CatalogParser {

    private val dayKeys = mapOf(
        "po" to DayOfWeek.MONDAY,
        "ut" to DayOfWeek.TUESDAY,
        "st" to DayOfWeek.WEDNESDAY,
        "ct" to DayOfWeek.THURSDAY,
        "pa" to DayOfWeek.FRIDAY,
        "so" to DayOfWeek.SATURDAY,
        "ne" to DayOfWeek.SUNDAY,
    )

    fun parse(json: String): Catalog {
        val root = Json.parseToJsonElement(json).jsonObject
        val rulesJson = root.obj("pravidla")

        val services = root.getValue("ukony").jsonArray.map { parseService(it.jsonObject) }
        val packages = root["balicky"]?.jsonArray.orEmpty().map { el ->
            val o = el.jsonObject
            ServicePackage(
                id = o.str("id"),
                name = o.str("nazev"),
                serviceIds = o.getValue("ukony").jsonArray.map { it.jsonPrimitive.content },
            )
        }
        val ids = services.map { it.id }.toSet()
        packages.forEach { p ->
            p.serviceIds.forEach { require(it in ids) { "Balíček ${p.id} odkazuje na neznámý úkon $it" } }
        }

        val hours = root.obj("pracovni_doba").mapNotNull { (key, value) ->
            val day = dayKeys[key] ?: return@mapNotNull null
            day to value.jsonArray.map { parseRange(it.jsonObject) }
        }.toMap()

        val parts = rulesJson["casti_dne"]?.jsonObject.orEmpty().mapNotNull { (key, value) ->
            val day = dayKeys[key] ?: return@mapNotNull null
            day to value.jsonArray.map {
                val o = it.jsonObject
                DayPart(o.str("nazev"), parseRange(o))
            }
        }.toMap()

        val sms = rulesJson["sms_pripominka"]?.jsonObject
        val reminderTime = sms?.get("kdy")?.jsonPrimitive?.contentOrNull
            ?.let { Regex("""(\d{1,2}):(\d{2})""").find(it) }
            ?.let { LocalTime.of(it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
            ?: LocalTime.of(16, 0)

        return Catalog(
            version = root["verze"]?.jsonPrimitive?.intOrNull ?: 0,
            services = services,
            packages = packages,
            schedule = WeekSchedule(hours, parts),
            rules = Rules(
                maxConcurrentClients = rulesJson["max_klientek_soucasne"]?.jsonPrimitive?.intOrNull ?: 2,
                slotStepMin = rulesJson["krok_nabidky_min"]?.jsonPrimitive?.intOrNull ?: 15,
                reminderTime = reminderTime,
                onlyMobileNumbers = sms?.get("jen_mobilni_cisla")?.jsonPrimitive?.booleanOrNull ?: true,
                colorMelir = rulesJson["barveni_s_melirem"]?.jsonObject?.let { o ->
                    ColorMelirRule(
                        factor = o["koeficient_prace"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: 1.0,
                        withFactor = o.ids("ukony_s_koeficientem"),
                        withoutFactor = o.ids("ukony_bez_koeficientu"),
                    )
                },
                serviceOrder = rulesJson["poradi_ukonu"]?.jsonObject?.ids("ukony")?.toList().orEmpty(),
                waitOverlapPct = rulesJson["prekryv_v_pusobeni"]?.jsonObject
                    ?.get("max_procent_prace")?.jsonPrimitive?.intOrNull ?: 0,
            ),
        )
    }

    private fun JsonObject.ids(name: String): Set<String> =
        (this[name] as? JsonArray)?.map { it.jsonPrimitive.content }?.toCollection(LinkedHashSet()) ?: emptySet()

    private fun parseService(o: JsonObject): Service {
        val type = when (val t = o.str("typ_ceny")) {
            "pevna" -> PriceType.FIXED
            "za_kus" -> PriceType.PER_UNIT
            "hodinova" -> PriceType.HOURLY
            else -> throw IllegalArgumentException("Neznámý typ ceny: $t")
        }
        val price = o["cena_kc"]
        val hourlyRate = if (type == PriceType.HOURLY) {
            price!!.jsonObject.getValue("za_hodinu").jsonPrimitive.intOrNull
        } else null
        return Service(
            id = o.str("id"),
            name = o.str("nazev"),
            priceType = type,
            priceByLength = if (type == PriceType.HOURLY) emptyMap() else byLength(price),
            workMinByLength = if (type == PriceType.HOURLY) emptyMap() else byLength(o["prace_min"]),
            waitAfterMin = o["cekani_po_min"]?.jsonPrimitive?.intOrNull ?: 0,
            hourlyRate = hourlyRate,
            unit = o["jednotka"]?.jsonPrimitive?.contentOrNull,
            note = o["poznamka"]?.jsonPrimitive?.contentOrNull,
            workMinLowByLength = o["prace_min_nizka_narocnost"]?.let(::byLength)?.filterValues { it != null }.orEmpty(),
            formerIds = (o["drive"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty(),
        )
    }

    /** Hodnota je buď jedno číslo pro všechny délky, nebo objekt {kratke, polodlouhe, dlouhe}. */
    private fun byLength(el: JsonElement?): Map<HairLength, Int?> = when (el) {
        null, JsonNull -> HairLength.entries.associateWith { null }
        is JsonPrimitive -> HairLength.entries.associateWith { el.intOrNull }
        is JsonObject -> HairLength.entries.associateWith { len -> el[len.id]?.jsonPrimitive?.intOrNull }
        is JsonArray -> throw IllegalArgumentException("Neočekávané pole v ceníku")
    }

    private fun parseRange(o: JsonObject) = TimeRange(LocalTime.parse(o.str("od")), LocalTime.parse(o.str("do")))

    private fun JsonObject.str(key: String): String =
        this[key]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("Chybí položka '$key'")

    private fun JsonObject.obj(key: String): JsonObject =
        this[key]?.jsonObject ?: throw IllegalArgumentException("Chybí sekce '$key'")
}
