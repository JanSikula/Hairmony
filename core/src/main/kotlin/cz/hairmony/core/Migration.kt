package cz.hairmony.core

/** Úkony pro termín převzatý z kalendáře: balíček (pokud zkratce přesně odpovídá) a položky v pořadí fází. */
data class MigratedServices(val packageId: String?, val items: List<VisitItem>)

/**
 * Převod zkratky z kalendáře (BS, BMS, SS…) na úkony z ceníku, aby se termín převzatý z kalendáře
 * choval stejně, jako kdyby ho kadeřnice zapsala v aplikaci. Délka termínu pak vychází z úkonů.
 *
 * - Zkratka, která přesně odpovídá balíčku, se převede na balíček (S → Střih komplet, BS → Barvení se
 *   střihem komplet, B → Barvení komplet, TS → Trvalá se střihem komplet, F → Foukaná komplet).
 * - Jinak: barvení / melír / trvalá (působení) → mytí (+ maska po barvě) → střih → foukaná nebo vodová
 *   → styling. Bez foukané a vodové se po střihu nebo barvě přidá foukaná, jako v balíčcích.
 * - Opakované písmeno je další člověk: každý další střih je mytí + střih + foukaná, jiné písmeno se zopakuje.
 * - Účes (U) je hodinový, počítá se 60 minut.
 */
/** Pořadí úkonů: jako v balíčku, když úkony přesně odpovídají, jinak podle `poradi_ukonu` v ceníku. */
object ItemsOrder {
    fun sort(rawItems: List<VisitItem>, catalog: Catalog): List<VisitItem> {
        val items = catalog.normalize(rawItems)
        if (items.all { it.quantity == 1 && it.minutes == null }) {
            val ids = items.map { it.serviceId }.sorted()
            catalog.packages.firstOrNull { it.serviceIds.sorted() == ids }?.let { p -> return p.serviceIds.map { VisitItem(it) } }
        }
        val order = catalog.rules.serviceOrder
        return items.sortedBy { order.indexOf(it.serviceId).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }
}

/** Čitelný popis úkonů termínu: název balíčku, pokud úkony přesně odpovídají, jinak výčet. */
object ItemsLabel {
    fun of(rawItems: List<VisitItem>, catalog: Catalog): String {
        val items = catalog.normalize(rawItems)
        if (items.all { it.quantity == 1 && it.minutes == null }) {
            val ids = items.map { it.serviceId }.sorted()
            catalog.packages.firstOrNull { it.serviceIds.sorted() == ids }?.let { return it.name }
        }
        return items.joinToString(", ") { item ->
            val s = catalog.service(item.serviceId)
            when (s.priceType) {
                PriceType.PER_UNIT -> "${s.name} ×${item.quantity}"
                PriceType.HOURLY -> "${s.name} (${item.minutes ?: 0} min)"
                PriceType.FIXED -> if (item.quantity > 1) "${s.name} ×${item.quantity}" else s.name
            }
        }
    }
}

/** Sloučený úkon regenerace / maska / styling. */
const val RMS = "regenerace_maska_styling"

object CodeMigration {
    private val packages = mapOf(
        "S" to "strih_komplet",
        "BS" to "barveni_strih_komplet",
        "B" to "barveni_komplet",
        "TS" to "trvala_strih_komplet",
        "BMS" to "barveni_melir_strih_komplet",
        "MS" to "melir_strih_komplet",
        "F" to "foukana_komplet",
    )

    fun services(code: String, catalog: Catalog): MigratedServices? {
        val parsed = VisitCodes.parse(code) ?: return null
        val letters = code.uppercase()
        val sorted = letters.toSet().sorted().joinToString("")
        // Balíček jen tehdy, když každé písmeno je ve zkratce jednou.
        packages.entries.firstOrNull { it.key.toSet().sorted().joinToString("") == sorted && letters.length == it.key.length }
            ?.let { (_, id) ->
                catalog.packageById(id)?.let { p -> return MigratedServices(id, p.serviceIds.map { VisitItem(it) }) }
            }

        val counts = parsed.groupingBy { it.letter }.eachCount()
        val has = { c: Char -> (counts[c] ?: 0) > 0 }
        val ids = mutableListOf<String>()
        val colored = has('B') || has('P') || has('M')
        if (has('B') || has('P')) ids += "barveni"
        if (has('M')) ids += "melir_blond"
        if (has('T')) ids += "trvala"
        val needsWash = colored || has('T') || has('S') || has('F') || has('V')
        if (needsWash) ids += "myti"
        if (has('S')) ids += "strih"
        when {
            has('V') -> ids += "vodova"
            has('F') -> ids += "foukana"
            has('S') || colored || has('T') -> ids += "foukana"
        }
        if (has('Ž') || needsWash) ids += RMS
        val items = ids.map { VisitItem(it) }.toMutableList()
        if (has('U')) items += VisitItem("spolecensky_uces", minutes = 60)

        // Další lidé (SS, BSS, SSS…).
        repeat((counts['S'] ?: 0) - 1) { items += listOf("myti", "strih", "foukana").map { VisitItem(it) } }
        counts.filterKeys { it != 'S' }.forEach { (letter, n) ->
            repeat(n - 1) { items += VisitItem(VisitCodes.letters.getValue(letter).serviceId, minutes = if (letter == 'U') 60 else null) }
        }
        val known = items.filter { catalog.findService(it.serviceId) != null }
        return if (known.isEmpty()) null else MigratedServices(null, known)
    }
}

/**
 * Krátký popis termínu do přehledu: jen slova „barvení“, „melír“, „střih“.
 * Barvení zahrnuje i dobarvení odrostů, melír i dobarvení melíru, barevný melír a balayage.
 */
object ShortLabel {
    private val groups = listOf(
        "barvení" to setOf("barveni", "dobarveni_odrostu"),
        "melír" to setOf("melir_blond", "dobarveni_meliru", "melir_barevny", "balayage"),
        "střih" to setOf("strih", "zastrih"),
    )

    fun of(serviceIds: Collection<String>): String =
        groups.filter { (_, ids) -> serviceIds.any { it in ids } }.joinToString(", ") { it.first }
}
