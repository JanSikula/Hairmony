package cz.hairmony.core

import java.time.LocalDate
import java.time.LocalDateTime

/** Druh chemie na řádku. Na jednom řádku je vždy právě jeden. */
enum class ChemType(val id: String, val label: String) {
    BARVA("barva", "barva"),
    MELIR("melir", "melír"),
    TRVALA("trvala", "trvalá"),
    ;

    companion object {
        fun fromId(id: String): ChemType? = entries.firstOrNull { it.id == id || it.label == id.lowercase() }

        /** Který druh chemie úkon z ceníku používá (null = žádnou). */
        fun forService(serviceId: String): ChemType? = when (serviceId) {
            "barveni", "dobarveni_odrostu" -> BARVA
            "melir_blond", "melir_barevny", "dobarveni_meliru", "balayage" -> MELIR
            "trvala" -> TRVALA
            else -> null
        }

        /** Druhy chemie pro úkony termínu, v pořadí barva, melír, trvalá. */
        fun forServices(serviceIds: Collection<String>): List<ChemType> =
            serviceIds.mapNotNull(::forService).distinct().sortedBy { it.ordinal }
    }
}

/**
 * Jeden řádek chemie u návštěvy.
 * [code] = kód barvy („6/00“), [amountG] = množství v gramech, [oxidantPct] = síla oxidantu v %,
 * [oxidantG] = množství oxidantu v gramech.
 */
data class ChemRow(
    val code: String,
    val amountG: Double,
    val type: ChemType,
    val minutes: Int? = null,
    val oxidantPct: Double? = null,
    val oxidantG: Double? = null,
    /** Volná poznámka k řádku („na 2x“, „my color“). */
    val note: String = "",
)

/** Chemie použitá u jedné návštěvy klientky. [clientKey] je telefon, jinak jméno. */
data class ChemVisit(val clientKey: String, val start: LocalDateTime, val rows: List<ChemRow>)

/** Objednaný termín, pro který se chystá chemie. */
data class PlannedVisit(
    val clientKey: String,
    val clientName: String,
    val start: LocalDateTime,
    val serviceIds: List<String>,
    val servicesLabel: String,
)

/** Pro termín a druh chemie: naposledy použitá chemie (nebo nic, když ještě nebyla zapsaná). */
data class PlanLine(
    val visit: PlannedVisit,
    val type: ChemType,
    /** Den návštěvy, ze které chemie pochází. */
    val lastUsed: LocalDate?,
    val rows: List<ChemRow>,
)

/** Součet za kód barvy. [clients] = kolik termínů ho potřebuje. */
data class ChemTotal(val type: ChemType, val code: String, val amountG: Double, val clients: Int)

/** Součet oxidantu podle síly. */
data class OxidantTotal(val pct: Double?, val amountG: Double)

data class ChemPlan(
    val lines: List<PlanLine>,
    val totals: List<ChemTotal>,
    val oxidants: List<OxidantTotal>,
    /** Termíny s chemií, u kterých ještě žádná chemie zapsaná není. */
    val missing: List<PlanLine>,
)

/** Přehled chemie na objednané termíny podle naposledy použité chemie u každé klientky. */
object ChemistryPlanner {
    fun plan(planned: List<PlannedVisit>, history: List<ChemVisit>): ChemPlan {
        val byClient = history.groupBy { it.clientKey }
        val lines = planned.sortedBy { it.start }.flatMap { p ->
            ChemType.forServices(p.serviceIds).map { type ->
                val last = byClient[p.clientKey].orEmpty()
                    .filter { it.start < p.start && it.rows.any { r -> r.type == type } }
                    .maxByOrNull { it.start }
                PlanLine(p, type, last?.start?.toLocalDate(), last?.rows?.filter { it.type == type }.orEmpty())
            }
        }
        val used = lines.flatMap { l -> l.rows.map { l to it } }
        val totals = used.groupBy { (_, r) -> r.type to normalizeCode(r.code) }
            .map { (k, list) ->
                ChemTotal(
                    type = k.first,
                    code = list.first().second.code.trim(),
                    amountG = list.sumOf { it.second.amountG },
                    clients = list.map { it.first }.distinct().size,
                )
            }
            .sortedWith(compareBy<ChemTotal>({ it.type.ordinal }, { codeSortKey(it.code) }))
        val oxidants = used.map { it.second }.filter { it.oxidantG != null || it.oxidantPct != null }
            .groupBy { it.oxidantPct }
            .map { (pct, rows) -> OxidantTotal(pct, rows.sumOf { it.oxidantG ?: 0.0 }) }
            .sortedBy { it.pct ?: Double.MAX_VALUE }
        return ChemPlan(lines, totals, oxidants, lines.filter { it.rows.isEmpty() })
    }

    /** „6/00“, „6/0“ a „6 / 00“ je stejný kód jen tehdy, když se shoduje přesně bez mezer a velikosti písmen. */
    fun normalizeCode(code: String): String = code.replace(Regex("\\s+"), "").replace(',', '.').lowercase()

    private fun codeSortKey(code: String): String {
        val m = Regex("""^(\d+)(?:[.,](\d+))?/(\d+)""").find(code.trim()) ?: return "~$code"
        return "%03d.%s/%s".format(m.groupValues[1].toInt(), m.groupValues[2].padEnd(1, '0'), m.groupValues[3])
    }
}

/**
 * Návrh řádků chemie z volného textu receptury („6/00+6/71 40g + 60g 6%“).
 * Výsledek je jen návrh ke kontrole: společné množství pro víc odstínů se dělí rovným dílem.
 */
object RecipeParser {
    data class Draft(val rows: List<ChemRow>, val complete: Boolean)

    private val codeRe = Regex(
        // „6/00“, „7,5/71“, nebo starší zápis s tečkou „7.34“, „10.00“ (ne datum „15.10.“, ne „1.5%“ či „7.5g“).
        """(?<![\d/.,])(\d{1,2}(?:[.,]5)?/\d{1,3}|\d{1,2}\.\d{1,2}(?![\d.]|\s*(?:%|g\b|g\d)))(?![\d/])""",
    )
    private val gramRe = Regex("""(\d+(?:[.,]\d+)?)\s*g(?![a-zá-ž])""", RegexOption.IGNORE_CASE)
    private val pctRe = Regex("""(\d+(?:[.,] ?\d+)?)\s*%""")
    private val minRe = Regex("""(\d+)\s*min""", RegexOption.IGNORE_CASE)

    fun parse(text: String, defaultType: ChemType = ChemType.BARVA): Draft {
        val rows = mutableListOf<ChemRow>()
        var complete = true
        var lastType = defaultType
        text.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val low = line.lowercase()
            val type = when {
                Regex("""\bmel""").containsMatchIn(low) || "carbon" in low || "blond" in low -> ChemType.MELIR
                "trval" in low -> ChemType.TRVALA
                else -> if (codeRe.containsMatchIn(line)) defaultType.takeIf { it != ChemType.MELIR } ?: ChemType.BARVA else lastType
            }
            lastType = type
            data class Tok(val pos: Int, val kind: Char, val value: String)
            val toks = (codeRe.findAll(line).map { Tok(it.range.first, 'c', it.groupValues[1]) } +
                gramRe.findAll(line).map { Tok(it.range.first, 'g', it.groupValues[1]) } +
                pctRe.findAll(line).map { Tok(it.range.first, 'p', it.groupValues[1]) })
                .sortedBy { it.pos }.toList()
            if (toks.none { it.kind == 'c' } && toks.none { it.kind == 'g' }) return@forEach
            val minutes = minRe.find(line)?.groupValues?.get(1)?.toIntOrNull()
            val mixRows = mutableListOf<Pair<String, Double?>>()
            val pending = mutableListOf<String>()
            var oxG: Double? = null
            var oxPct: Double? = null
            // Jedna směs = odstíny, jejich množství a oxidant. Na řádku jich může být víc („… konce 10/0 5g s 1,5% 10g“).
            fun flush() {
                pending.forEach { mixRows += it to null }
                pending.clear()
                val total = mixRows.sumOf { it.second ?: 0.0 }
                mixRows.forEach { (code, g) ->
                    if (code.isEmpty() || g == null) complete = false
                    val share = if (total > 0 && g != null) g / total else 1.0 / mixRows.size
                    rows += ChemRow(
                        code = code.ifEmpty { if (type == ChemType.MELIR) "melír" else "" },
                        amountG = g ?: 0.0,
                        type = type,
                        minutes = minutes,
                        oxidantPct = oxPct,
                        oxidantG = oxG?.let { round1(it * share) },
                    )
                }
                mixRows.clear()
                oxG = null
                oxPct = null
            }
            for (t in toks) when (t.kind) {
                'c' -> {
                    if (mixRows.isNotEmpty() && pending.isEmpty() && (oxG != null || oxPct != null)) flush()
                    pending += normCode(t.value)
                }
                'g' -> {
                    val g = num(t.value)
                    if (pending.isNotEmpty()) {
                        pending.forEach { mixRows += it to g / pending.size }
                        pending.clear()
                    } else if (mixRows.isEmpty() && oxG == null && oxPct == null) {
                        // Množství bez kódu („melír carbon 15g“): kód doplní kadeřnice.
                        mixRows += "" to g
                    } else if (oxG == null) {
                        oxG = g
                    }
                }
                'p' -> if (oxPct == null) oxPct = num(t.value)
            }
            flush()
        }
        return Draft(rows, complete && rows.isNotEmpty())
    }

    /** „7,5/00“ → „7.5/00“, „7.34“ → „7/34“. */
    private fun normCode(c: String): String =
        if ('/' in c) c.replace(',', '.') else c.replace('.', '/')

    private fun num(s: String) = s.replace(',', '.').replace(" ", "").toDouble()
    private fun round1(d: Double) = Math.round(d * 10) / 10.0
}

/** Klíč klientky pro chemii: telefon (sjednocený), jinak jméno. Přežije nové načtení kartotéky i převzetí termínu. */
object ChemKeys {
    fun clientKey(phone: String, name: String): String {
        val p = phone.trim()
        if (p.isNotEmpty()) return Phones.classify(p).normalized.ifEmpty { p }
        return "n:" + name.trim().lowercase()
    }

    /** Stejná osoba: sedí telefon i jméno (bez diakritiky). Samotný telefon nestačí, sdílí ho třeba celá rodina. */
    fun samePerson(phoneA: String, nameA: String, phoneB: String, nameB: String): Boolean =
        sameName(nameA, nameB) && phoneA.isBlank() == phoneB.isBlank() &&
            (phoneA.isBlank() || clientKey(phoneA, nameA) == clientKey(phoneB, nameB))

    fun sameName(a: String, b: String): Boolean = HistoryBuilder.norm(a.trim()) == HistoryBuilder.norm(b.trim())
}
