package cz.hairmony.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.DayOfWeek

/**
 * Úpravy ceníku a běžného týdne z Nastavení. Ukládají se jen změny oproti `sluzby.json`: klíč `ukon:<id>` je
 * úkon (JSON), klíč `doba:<číslo dne 1–7>` pracovní doba (zápis z [WorkHours.encode], prázdný = zavřeno).
 */
object CatalogEdits {
    private const val SERVICE = "ukon:"
    private const val HOURS = "doba:"

    /** Začátek ID úkonů přidaných v aplikaci. */
    const val CUSTOM_PREFIX = "vlastni_"

    /** Značka mezi úpravami: ode kdy platí ceny z aplikace, na které se upravené ceny už vrátily. */
    const val PRICES_FROM = "cenik:platiOd"

    fun serviceKey(id: String) = SERVICE + id
    fun hoursKey(day: DayOfWeek) = HOURS + day.value
    fun isCustom(id: String) = id.startsWith(CUSTOM_PREFIX)

    /** Ceník s úpravami. Poškozená nebo neznámá úprava se přeskočí, aby aplikaci neshodila. */
    fun apply(base: Catalog, edits: Map<String, String>): Catalog {
        val services = base.services.map { s ->
            edits[serviceKey(s.id)]?.let { runCatching { decode(it, s) }.getOrNull() } ?: s
        }
        val custom = edits.filterKeys { it.startsWith(SERVICE + CUSTOM_PREFIX) }.toSortedMap().mapNotNull { (key, text) ->
            runCatching { decode(text, blank(key.removePrefix(SERVICE))) }.getOrNull()
        }.sortedBy { it.name }

        val hours = base.schedule.workingHours.toMutableMap()
        val parts = base.schedule.dayParts.toMutableMap()
        DayOfWeek.entries.forEach { day ->
            val ranges = edits[hoursKey(day)]?.let { runCatching { WorkHours.decode(it) }.getOrNull() } ?: return@forEach
            hours[day] = ranges
            parts[day] = DaySchedule.generalParts(ranges)
        }
        return base.copy(services = services + custom, schedule = WeekSchedule(hours, parts))
    }

    /**
     * Změny, které upraveným úkonům vrátí ceny z aplikace. Upravené časy, názvy a vlastní úkony zůstanou, stejně tak cena
     * pro délku vlasů, pro kterou ji aplikace nemá. Null = úprava už není potřeba.
     */
    fun basePrices(base: Catalog, edits: Map<String, String>): Map<String, String?> = base.services.mapNotNull { s ->
        val key = serviceKey(s.id)
        val edited = edits[key]?.let { runCatching { decode(it, s) }.getOrNull() } ?: return@mapNotNull null
        val reset = if (s.priceType == PriceType.HOURLY) edited.copy(hourlyRate = s.hourlyRate) else edited.copy(
            priceByLength = edited.priceByLength.mapValues { (len, price) -> if (price == null) null else s.priceByLength[len] ?: price },
        )
        key to encode(reset).takeIf { reset != s }
    }.toMap()

    /** Nový prázdný úkon s pevnou cenou. */
    fun blank(id: String) = Service(
        id = id,
        name = "",
        priceType = PriceType.FIXED,
        priceByLength = HairLength.entries.associateWith { null },
        workMinByLength = HairLength.entries.associateWith { null },
        waitAfterMin = 0,
    )

    fun encode(s: Service): String = buildJsonObject {
        put("nazev", s.name)
        if (s.priceType == PriceType.HOURLY) {
            put("za_hodinu", s.hourlyRate)
        } else {
            put("cena_kc", byLength(s.priceByLength))
            put("prace_min", byLength(s.workMinByLength))
            put("prace_min_nizka_narocnost", byLength(s.workMinLowByLength))
        }
        put("cekani_po_min", s.waitAfterMin)
        if (s.hidden) put("nenabizet", true)
    }.toString()

    /** Úkon [base] s upravenými hodnotami. Typ ceny, jednotka a poznámka zůstávají z ceníku. */
    private fun decode(text: String, base: Service): Service {
        val o = Json.parseToJsonElement(text).jsonObject
        val s = base.copy(
            name = o.getValue("nazev").jsonPrimitive.content,
            waitAfterMin = requireNotNull(o.getValue("cekani_po_min").jsonPrimitive.intOrNull),
            hidden = o["nenabizet"]?.jsonPrimitive?.booleanOrNull ?: false,
        )
        val edited = if (base.priceType == PriceType.HOURLY) {
            s.copy(hourlyRate = requireNotNull(o.getValue("za_hodinu").jsonPrimitive.intOrNull))
        } else {
            s.copy(
                priceByLength = lengths(o, "cena_kc"),
                workMinByLength = lengths(o, "prace_min"),
                workMinLowByLength = lengths(o, "prace_min_nizka_narocnost").filterValues { it != null },
            )
        }
        require(ServiceForm.of(edited).error() == null)
        return edited
    }

    private fun byLength(m: Map<HairLength, Int?>): JsonObject = buildJsonObject {
        HairLength.entries.forEach { len -> m[len]?.let { put(len.id, it) } ?: put(len.id, JsonNull) }
    }

    private fun lengths(o: JsonObject, key: String): Map<HairLength, Int?> {
        val values = o.getValue(key).jsonObject
        return HairLength.entries.associateWith { len ->
            values[len.id]?.jsonPrimitive?.contentOrNull?.toInt()
        }
    }
}

/** Rozepsaný úkon ve formuláři (texty tak, jak je člověk píše). Prázdná cena i čas = pro tuto délku se nedělá. */
data class ServiceForm(
    val name: String,
    val price: Map<HairLength, String>,
    val work: Map<HairLength, String>,
    val workLow: Map<HairLength, String>,
    val wait: String,
    val hourlyRate: String,
    val hourly: Boolean,
    val hidden: Boolean,
) {
    /** První chyba ve formuláři, nebo null. */
    fun error(): String? {
        if (name.isBlank()) return "Vyplňte název úkonu."
        if (number(wait.ifBlank { "0" }, MAX_MINUTES) == null) return "Působení musí být celé číslo v minutách."
        if (hourly) {
            return if (number(hourlyRate, MAX_PRICE) == null) "Vyplňte cenu za hodinu (celé číslo)." else null
        }
        HairLength.entries.forEach { len ->
            val hair = len.label.lowercase()
            val p = price[len].orEmpty()
            val w = work[len].orEmpty()
            val low = workLow[len].orEmpty()
            if (p.isBlank() != w.isBlank()) {
                return "Vlasy $hair: vyplňte cenu i čas, nebo nechte obojí prázdné, když se úkon nedělá."
            }
            if (p.isNotBlank() && number(p, MAX_PRICE) == null) return "Vlasy $hair: cena musí být celé číslo."
            if (w.isNotBlank() && number(w, MAX_MINUTES) == null) return "Vlasy $hair: čas musí být celé číslo v minutách."
            if (low.isNotBlank() && number(low, MAX_MINUTES) == null) {
                return "Vlasy $hair: čas při nízké náročnosti musí být celé číslo v minutách."
            }
            if (low.isNotBlank() && w.isBlank()) return "Vlasy $hair: chybí běžný čas."
        }
        if (HairLength.entries.all { price[it].isNullOrBlank() }) return "Vyplňte cenu a čas aspoň pro jednu délku vlasů."
        return null
    }

    /** Úkon s hodnotami z formuláře. Volat jen bez [error]. */
    fun toService(base: Service): Service {
        fun ints(m: Map<HairLength, String>) = HairLength.entries.associateWith { m[it]?.trim()?.toIntOrNull() }
        val s = base.copy(name = name.trim(), waitAfterMin = wait.trim().toIntOrNull() ?: 0, hidden = hidden)
        return if (hourly) s.copy(hourlyRate = hourlyRate.trim().toInt())
        else s.copy(
            priceByLength = ints(price),
            workMinByLength = ints(work),
            workMinLowByLength = ints(workLow).filterValues { it != null },
        )
    }

    companion object {
        private const val MAX_PRICE = 99_999
        private const val MAX_MINUTES = 600

        private fun number(text: String, max: Int): Int? = text.trim().toIntOrNull()?.takeIf { it in 0..max }

        fun of(s: Service): ServiceForm {
            fun texts(m: Map<HairLength, Int?>) = HairLength.entries.associateWith { m[it]?.toString().orEmpty() }
            return ServiceForm(
                name = s.name,
                price = texts(s.priceByLength),
                work = texts(s.workMinByLength),
                workLow = texts(s.workMinLowByLength),
                wait = s.waitAfterMin.toString(),
                hourlyRate = s.hourlyRate?.toString().orEmpty(),
                hourly = s.priceType == PriceType.HOURLY,
                hidden = s.hidden,
            )
        }
    }
}
