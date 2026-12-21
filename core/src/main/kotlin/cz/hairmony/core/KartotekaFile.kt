package cz.hairmony.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Připravený soubor kartotéky (formát „hairmony-kartoteka“): klientky a už spárované návštěvy.
 * Vzniká mimo aplikaci z exportu kalendáře a kontaktů po ruční kontrole párování,
 * takže aplikace nic nepáruje a jen data převezme.
 */
object KartotekaFile {
    const val FORMAT = "hairmony-kartoteka"

    /** Je text tímto souborem? Pozná se podle začátku. */
    fun matches(text: String): Boolean {
        val head = text.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        return head.startsWith("{") && head.take(300).contains(FORMAT)
    }

    fun parse(text: String): ImportedHistory {
        val root = Json.parseToJsonElement(text.trimStart('\uFEFF')).jsonObject
        require(root.str("format") == FORMAT) { "Soubor není kartotéka Hairmony" }
        val verze = root["verze"]?.jsonPrimitive?.int ?: 0
        require(verze == 1) { "Nepodporovaná verze souboru kartotéky: $verze" }

        val clients = root.arr("klientky").map { el ->
            val o = el.jsonObject
            val id = o.getValue("id").jsonPrimitive.content
            ImportedClient(
                key = "j:$id",
                name = o.str("jmeno").orEmpty(),
                phone = o.str("telefon").orEmpty(),
                contactNotes = o.str("poznamka").orEmpty(),
                entries = o.arr("zaznamy").map { z ->
                    val zo = z.jsonObject
                    val first = zo.str("datum")?.let(LocalDate::parse)
                    val other = zo.arr("dalsi_data").map { LocalDate.parse(it.jsonPrimitive.content) }
                    NoteEntry(listOfNotNull(first) + other, zo.str("text").orEmpty())
                },
                fromContact = true,
            )
        }
        val byKey = clients.associateBy { it.key }
        val keys = byKey.keys
        val chemistry = mutableListOf<ChemVisit>()
        val visits = root.arr("navstevy").map { el ->
            val o = el.jsonObject
            val key = "j:" + o.getValue("klientka").jsonPrimitive.content
            require(key in keys) { "Návštěva odkazuje na neznámou klientku ${key.drop(2)}" }
            val code = o.str("zkratka").orEmpty()
            val start = LocalDateTime.parse(o.str("zacatek"))
            val chem = o.arr("chemie").mapIndexed { i, r -> chemRow(r.jsonObject, i + 1, start) }
            if (chem.isNotEmpty()) {
                val c = byKey.getValue(key)
                chemistry += ChemVisit(ChemKeys.clientKey(c.phone, c.name), start, chem)
            }
            ImportedVisit(
                clientKey = key,
                start = start,
                durationMin = o["delka_min"]?.jsonPrimitive?.int ?: 0,
                code = code,
                serviceIds = o.arr("ukony").map { it.jsonPrimitive.content },
                label = o.str("popis") ?: VisitCodes.label(code),
                title = o.str("zaznam_v_kalendari").orEmpty(),
                recipe = o.str("receptura"),
                plannedItems = o["polozky"]?.takeIf { it !is JsonNull }?.let { _ ->
                    o.arr("polozky").map { p ->
                        val po = p.jsonObject
                        val id = po.str("id") ?: throw IllegalArgumentException("Úkon bez id (${start.toLocalDate()})")
                        VisitItem(id, po.num("pocet")?.toInt() ?: 1, po.num("min")?.toInt())
                    }
                },
                hairLength = o.str("narocnost")?.let { hairLength(it, start) },
                lowDemand = o.str("nizka_narocnost")?.toBooleanStrictOrNull() ?: false,
            )
        }
        val report = ImportReport(
            eventsTotal = visits.size,
            visits = visits.size,
            clients = clients.size,
            clientsFromContacts = clients.size,
            visitsMatchedToContact = visits.size,
            recipesMatchedToVisit = visits.count { it.recipe != null },
            recipesTotal = clients.sumOf { it.entries.size },
            skippedCodes = emptyMap(),
            unmatchedNames = emptyMap(),
            ambiguousNames = emptyMap(),
        )
        return ImportedHistory(clients, visits, report, chemistry)
    }

    /** „krátké“ / „kratke“ / „polodlouhé“ / „dlouhé“. */
    private fun hairLength(text: String, start: LocalDateTime): HairLength {
        val t = HistoryBuilder.norm(text.trim())
        return HairLength.entries.firstOrNull { it.id == t || HistoryBuilder.norm(it.label) == t }
            ?: throw IllegalArgumentException("Neznámá náročnost „$text“ (${start.toLocalDate()})")
    }

    private fun chemRow(o: JsonObject, n: Int, start: LocalDateTime): ChemRow {
        val where = "chemie ${start.toLocalDate()} řádek $n"
        val code = o.str("barva")?.trim().orEmpty()
        require(code.isNotEmpty()) { "Chybí barva ($where)" }
        val amount = o.num("mnozstvi") ?: throw IllegalArgumentException("Chybí množství ($where)")
        val type = o.str("chemie")?.let(ChemType::fromId) ?: throw IllegalArgumentException("Chemie musí být barva, melír nebo trvalá ($where)")
        return ChemRow(
            code = code,
            amountG = amount,
            type = type,
            minutes = o.num("cas_min")?.toInt(),
            oxidantPct = o.num("oxidant_pct"),
            oxidantG = o.num("oxidant_g"),
            note = o.str("poznamka")?.trim().orEmpty(),
        )
    }

    private fun JsonObject.num(name: String): Double? =
        str(name)?.replace(',', '.')?.trim()?.takeIf { it.isNotEmpty() }?.toDoubleOrNull()

    private fun JsonObject.str(name: String): String? =
        this[name]?.takeIf { it !is JsonNull }?.jsonPrimitive?.content

    private fun JsonObject.arr(name: String): List<JsonElement> =
        (this[name]?.takeIf { it !is JsonNull } as? JsonArray) ?: emptyList()
}
