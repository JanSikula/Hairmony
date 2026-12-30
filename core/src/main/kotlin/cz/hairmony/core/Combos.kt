package cz.hairmony.core

/** Tlačítka pro skládání termínu. */
enum class Combo(val label: String) {
    BARVENI("Barvení"),
    MELIR("Melír"),
    STRIH("Stříhání"),
    FOUKANA("Foukaná"),
    TRVALA("Trvalá"),
    KOMPLET("Komplet"),
}

/**
 * Výběr tlačítek a variant úkonů.
 * [colorVariant] = `dobarveni_odrostu` nebo `barveni`, [melirVariant] = `melir_blond` nebo `dobarveni_meliru`,
 * [melirWithColor] = melír spolu s barvením, běžně `melir_barevny`; uložený termín může mít i jiný.
 * [foils] = počet alobalů barevného melíru.
 */
data class ComboChoice(
    val combos: Set<Combo> = setOf(Combo.KOMPLET),
    val colorVariant: String = COLOR_DEFAULT,
    val melirVariant: String = MELIR_DEFAULT,
    val melirWithColor: String = COLORED_MELIR,
    val foils: Int = DEFAULT_FOILS,
) {
    /** Druh melíru, který se při současném výběru použije. */
    val melir: String get() = if (Combo.BARVENI in combos) melirWithColor else melirVariant

    fun withMelir(id: String) = if (Combo.BARVENI in combos) copy(melirWithColor = id) else copy(melirVariant = id)

    companion object {
        const val COLOR_DEFAULT = "dobarveni_odrostu"
        const val COLOR_FULL = "barveni"
        const val MELIR_DEFAULT = "melir_blond"
        const val MELIR_TOUCHUP = "dobarveni_meliru"
        const val COLORED_MELIR = "melir_barevny"
        const val DEFAULT_FOILS = 6
    }
}

/** Uložené úkony rozložené na tlačítka: [removed] = úkony tlačítek, které termín nemá, [extras] = úkony mimo tlačítka. */
data class ComboSelection(val choice: ComboChoice, val removed: Set<String>, val extras: List<VisitItem>)

/** Složí úkony z tlačítek. Každý úkon jen jednou, pořadí podle ceníku (`poradi_ukonu`). */
object ComboBuilder {
    fun items(choice: ComboChoice, catalog: Catalog): List<VisitItem> {
        val c = choice.combos
        val out = LinkedHashMap<String, VisitItem>()
        fun add(id: String, quantity: Int = 1) { if (id !in out) out[id] = VisitItem(id, quantity) }
        if (Combo.BARVENI in c) {
            add(choice.colorVariant); add("myti"); add("foukana")
        }
        if (Combo.MELIR in c) {
            add(choice.melir, if (choice.melir == ComboChoice.COLORED_MELIR) choice.foils.coerceIn(1, 99) else 1)
            add("myti"); add(RMS); add("foukana")
        }
        if (Combo.STRIH in c) add("strih")
        if (Combo.FOUKANA in c) { add("foukana"); add(RMS) }
        if (Combo.TRVALA in c) { add("myti"); add("trvala"); add(RMS) }
        if (Combo.KOMPLET in c) { add("myti"); add("foukana"); add(RMS) }
        return ItemsOrder.sort(out.values.toList(), catalog)
    }

    /**
     * Pozná, která tlačítka odpovídají uloženým úkonům, aby úprava vypadala stejně jako nový termín. Barvení, melír, stříhání
     * a trvalá se rozsvítí podle svého hlavního úkonu, foukaná a komplet jen když mají všechny své úkony. Foukaná se
     * nerozsvítí vedle kompletu, který ji už obsahuje. Složením vyjdou zase přesně stejné úkony.
     */
    fun detect(rawItems: List<VisitItem>, catalog: Catalog): ComboSelection {
        val items = catalog.normalize(rawItems)
        // Víc kusů nebo vlastní čas tlačítko neumí, takový úkon zůstane mimo.
        fun has(id: String) = VisitItem(id) in items
        fun foils() = items.firstOrNull { it.serviceId == ComboChoice.COLORED_MELIR && it.quantity in 1..99 && it.minutes == null }?.quantity
        val combos = mutableSetOf<Combo>()
        var choice = ComboChoice(emptySet())

        listOf(ComboChoice.COLOR_DEFAULT, ComboChoice.COLOR_FULL).firstOrNull(::has)?.let {
            combos += Combo.BARVENI
            choice = choice.copy(combos = combos.toSet(), colorVariant = it)
        }
        val melir = ComboChoice.COLORED_MELIR.takeIf { foils() != null }
            ?: listOf(ComboChoice.MELIR_DEFAULT, ComboChoice.MELIR_TOUCHUP).firstOrNull(::has)
        if (melir != null) {
            combos += Combo.MELIR
            choice = choice.withMelir(melir).copy(foils = foils() ?: ComboChoice.DEFAULT_FOILS)
        }
        if (has("strih")) combos += Combo.STRIH
        if (has("trvala")) combos += Combo.TRVALA
        if (has("foukana") && has(RMS)) combos += if (has("myti")) Combo.KOMPLET else Combo.FOUKANA
        choice = choice.copy(combos = combos.toSet())

        val built = items(choice, catalog)
        val removed = built.filter { it !in items }.map { it.serviceId }.toSet()
        return ComboSelection(choice, removed, items.filter { it !in built })
    }
}
