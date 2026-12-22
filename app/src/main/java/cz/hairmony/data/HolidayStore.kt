package cz.hairmony.data

import cz.hairmony.core.CzechHolidays
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * Dny, kdy se kvůli svátku nepracuje. Základ jsou zákonné svátky spočítané v telefonu, k nim se přidají
 * státní svátky z Google kalendáře „Svátky v Česku“, když ho telefon má (např. nově zavedený svátek).
 */
class HolidayStore(private val calendar: CalendarRepository) {
    private val base = LocalDate.now().year.let { CzechHolidays.of(it - 1..it + YEARS_AHEAD) }
    private val state = MutableStateFlow(base)
    val days: StateFlow<Map<LocalDate, String>> = state.asStateFlow()

    /** Znovu načte svátky z Google kalendáře. Volat mimo hlavní vlákno. */
    fun refresh() {
        val today = LocalDate.now()
        val google = runCatching { calendar.googleHolidays(today.minusYears(1), today.plusYears(2)) }.getOrDefault(emptyMap())
        state.value = google + base
    }

    private companion object {
        const val YEARS_AHEAD = 5
    }
}
