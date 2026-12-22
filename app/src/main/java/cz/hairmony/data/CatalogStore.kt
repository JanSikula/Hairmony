package cz.hairmony.data

import android.content.Context
import cz.hairmony.core.Catalog
import cz.hairmony.core.CatalogEdits
import cz.hairmony.core.CatalogParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ceník a běžný týden: základ ze `sluzby.json` a úpravy z Nastavení ([CatalogEdits]).
 * Úpravy jsou ve vlastním souboru předvoleb.
 */
class CatalogStore(context: Context, prefs: String = "cenik") {
    private val p = context.getSharedPreferences(prefs, Context.MODE_PRIVATE)

    /** Ceník dodaný s aplikací, bez úprav. */
    val base: Catalog = CatalogParser.parse(context.assets.open("sluzby.json").bufferedReader().use { it.readText() })

    private var edits: Map<String, String> = p.all.mapValues { it.value.toString() }
    private val state = MutableStateFlow(CatalogEdits.apply(base, edits))
    val flow: StateFlow<Catalog> = state.asStateFlow()

    /** Platný ceník i s úpravami. */
    val current: Catalog get() = state.value

    @Synchronized
    fun isEdited(key: String): Boolean = key in edits

    /** Uloží úpravu, null ji zruší a platí zase hodnota ze `sluzby.json`. */
    fun set(key: String, value: String?) = update(mapOf(key to value))

    /** Víc úprav najednou (synchronizace), ostatní zůstanou. */
    @Synchronized
    fun update(changes: Map<String, String?>) {
        val m = edits.toMutableMap()
        changes.forEach { (k, v) -> if (v == null) m.remove(k) else m[k] = v }
        if (m == edits) return
        p.edit().apply { changes.forEach { (k, v) -> putString(k, v) } }.apply()
        edits = m
        state.value = CatalogEdits.apply(base, m)
    }

    @Synchronized
    fun toMap(): Map<String, String> = edits
}
