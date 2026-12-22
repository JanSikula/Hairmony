package cz.hairmony.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import cz.hairmony.HairmonyApp
import cz.hairmony.core.Weeks
import cz.hairmony.data.Appointment
import cz.hairmony.data.CalendarEntry
import cz.hairmony.data.ExtraEntry
import java.time.LocalDate

/** Po jak dlouhé době na pozadí se přehled vrátí na aktuální týden (kratší odskok, třeba hovor, týden nechá). */
private const val RESET_AFTER_MS = 10 * 60_000L

/**
 * Stav přehledu, který přežije odchod na jinou obrazovku (úprava, chemie): zobrazený týden,
 * odscrollování a načtené události z kalendářů. Klíčem map je číslo týdne z [Weeks].
 */
class HomeState(private val appointmentList: State<List<Appointment>?>, val pager: PagerState) {
    /** null = ještě se načítá. */
    val appointments: List<Appointment>? get() = appointmentList.value
    val byDate: Map<LocalDate, List<Appointment>> by derivedStateOf {
        appointmentList.value.orEmpty().groupBy { it.start.toLocalDate() }
    }

    val entries = mutableStateMapOf<Int, List<CalendarEntry>>()
    val extras = mutableStateMapOf<Int, List<ExtraEntry>>()
    private val listStates = HashMap<Int, LazyListState>()

    var today: LocalDate by mutableStateOf(LocalDate.now())

    /** Roste při každém návratu do aplikace, aby se kalendář načetl znovu. */
    var resumes by mutableIntStateOf(0)

    /** Roste, když se přehled vrací na dnešek; [positioned] je poslední vyřízená hodnota. */
    var resets by mutableIntStateOf(1)
    var positioned = 0

    fun listState(page: Int): LazyListState = listStates.getOrPut(page) { LazyListState() }

    fun showToday() {
        today = LocalDate.now()
        pager.requestScrollToPage(Weeks.pageOf(today))
        resets++
    }
}

@Composable
fun rememberHomeState(): HomeState {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val appointments = remember { container.appointments.upcoming(Weeks.mondayOf(0)) }.collectAsState(initial = null)
    val pager = rememberPagerState(initialPage = Weeks.pageOf(LocalDate.now())) { Weeks.COUNT }
    val home = remember(appointments, pager) { HomeState(appointments, pager) }
    // Přežije i ukončení aplikace systémem: po něm se začíná aktuálním týdnem, po otočení displeje ne.
    var leftAt by rememberSaveable { mutableLongStateOf(0L) }
    LifecycleStartEffect(home) {
        if (home.today != LocalDate.now() || System.currentTimeMillis() - leftAt > RESET_AFTER_MS) home.showToday()
        home.resumes++
        onStopOrDispose { leftAt = System.currentTimeMillis() }
    }
    return home
}
