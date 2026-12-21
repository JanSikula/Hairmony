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
 * [foils] = počet alobalů barevného melíru (melír spolu s barvením).
 */
data class ComboChoice(
    val combos: Set<Combo> = setOf(Combo.KOMPLET),
    val colorVariant: String = COLOR_DEFAULT,
    val melirVariant: String = MELIR_DEFAULT,
    val foils: Int = DEFAULT_FOILS,
) {
    companion object {
        const val COLOR_DEFAULT = "dobarveni_odrostu"
        const val COLOR_FULL = "barveni"
        const val MELIR_DEFAULT = "melir_blond"
        const val MELIR_TOUCHUP = "dobarveni_meliru"
        const val COLORED_MELIR = "melir_barevny"
        const val DEFAULT_FOILS = 6
    }
}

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
            if (Combo.BARVENI in c) add(ComboChoice.COLORED_MELIR, choice.foils.coerceIn(1, 99)) else add(choice.melirVariant)
            add("myti"); add(RMS); add("foukana")
        }
        if (Combo.STRIH in c) add("strih")
        if (Combo.FOUKANA in c) { add("foukana"); add(RMS) }
        if (Combo.TRVALA in c) { add("myti"); add("trvala"); add(RMS) }
        if (Combo.KOMPLET in c) { add("myti"); add("foukana"); add(RMS) }
        return ItemsOrder.sort(out.values.toList(), catalog)
    }
}
