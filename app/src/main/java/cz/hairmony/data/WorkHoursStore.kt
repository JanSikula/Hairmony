package cz.hairmony.data

import android.content.Context
import cz.hairmony.core.TimeRange
import cz.hairmony.core.WorkHours
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * Výjimky z pracovní doby pro konkrétní dny (prázdný seznam = zavřeno).
 * Vlastní soubor předvoleb: klíč je datum, hodnota zápis z [WorkHours.encode].
 */
class WorkHoursStore(context: Context, prefs: String = "work_hours") {
    private val p = context.getSharedPreferences(prefs, Context.MODE_PRIVATE)
    private val state = MutableStateFlow(parse(p.all.mapValues { it.value.toString() }))

    val exceptions: StateFlow<Map<LocalDate, List<TimeRange>>> = state.asStateFlow()

    fun set(date: LocalDate, hours: List<TimeRange>) {
        p.edit().putString(date.toString(), WorkHours.encode(hours)).apply()
        state.value = state.value + (date to hours)
    }

    /** Zruší výjimku, platí zase běžný týden. */
    fun clear(date: LocalDate) {
        p.edit().remove(date.toString()).apply()
        state.value = state.value - date
    }

    fun toMap(): Map<String, String> =
        state.value.toSortedMap().entries.associate { (date, hours) -> date.toString() to WorkHours.encode(hours) }

    /** Nahradí všechny výjimky (obnova ze zálohy). */
    fun replaceAll(m: Map<String, String>) {
        val parsed = parse(m)
        p.edit().clear().apply {
            parsed.forEach { (date, hours) -> putString(date.toString(), WorkHours.encode(hours)) }
        }.apply()
        state.value = parsed
    }

    private fun parse(m: Map<String, String>): Map<LocalDate, List<TimeRange>> = m.entries.mapNotNull { (date, hours) ->
        runCatching { LocalDate.parse(date) to WorkHours.decode(hours) }.getOrNull()
    }.toMap()
}
