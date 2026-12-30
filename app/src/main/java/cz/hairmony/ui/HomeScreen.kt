package cz.hairmony.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.R
import cz.hairmony.core.DaySchedule
import cz.hairmony.core.EetDeadline
import cz.hairmony.core.TitleParser
import cz.hairmony.core.Weeks
import cz.hairmony.data.Appointment
import cz.hairmony.data.CalendarEntry
import cz.hairmony.data.ExtraEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNew: () -> Unit,
    /** Nastavení, případně rovnou jeho část. */
    onSettings: (SettingsSection?) -> Unit,
    onClients: () -> Unit,
    onEdit: (Appointment) -> Unit,
    onPay: (Appointment) -> Unit,
    onChemistry: (ChemTarget) -> Unit,
    onChemPlan: () -> Unit,
    onWorkHours: () -> Unit,
    onSales: () -> Unit,
    /** Stav drží hlavní obrazovka aplikace, aby se po návratu (úprava, chemie) neztratil týden ani odscrollování. */
    home: HomeState,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val settings = container.settings
    val today = home.today
    val list = home.appointments
    val exceptions by container.workHours.exceptions.collectAsState()
    val holidays by container.holidays.days.collectAsState()
    val catalog by container.catalog.flow.collectAsState()
    val schedule = remember(catalog, exceptions, holidays) { DaySchedule(catalog.schedule, exceptions, holidays) }
    val syncOn by container.device.enabledFlow.collectAsState()
    val syncStatus by container.sync.status.collectAsState()
    var selected by remember { mutableStateOf<Appointment?>(null) }
    var selectedEntry by remember { mutableStateOf<CalendarEntry?>(null) }
    var selectedExtra by remember { mutableStateOf<ExtraEntry?>(null) }
    // Kalendář navíc se vybírá v Nastavení, tady se jen zobrazuje nebo skrývá.
    var extraId by remember { mutableStateOf(settings.extraCalendarId) }
    var calendarId by remember { mutableStateOf(settings.calendarId) }
    var extraShown by remember { mutableStateOf(settings.extraCalendarShown) }
    // Každé oprávnění zvlášť: odmítnutí SMS nesmí blokovat kalendář a naopak.
    val calendarPerm = rememberPermissionRequest(CALENDAR_PERMISSIONS, CALENDAR_SETTINGS_HINT)
    val smsPerm = rememberPermissionRequest(SMS_PERMISSIONS, SMS_SETTINGS_HINT)

    // Při otevření aplikace (a po povolení SMS) dohnat připomínky, které telefon na pozadí odložil.
    LaunchedEffect(smsPerm.granted) { withContext(Dispatchers.IO) { container.reminders.sendDue() } }
    // Budoucí termíny, které ve vybraném kalendáři chybí (např. kalendář vybraný až později), se dopíšou.
    LaunchedEffect(calendarPerm.granted) {
        if (!calendarPerm.granted) return@LaunchedEffect
        // Nový telefon: kalendáře vybrané podle zálohy.
        if (withContext(Dispatchers.IO) { container.adoptCalendars() }) {
            calendarId = settings.calendarId
            extraId = settings.extraCalendarId
        }
        withContext(Dispatchers.IO) { runCatching { container.appointments.syncCalendar(LocalDate.now()) } }
    }
    LaunchedEffect(calendarPerm.granted, home.resumes) {
        if (calendarPerm.granted) withContext(Dispatchers.IO) { container.holidays.refresh() }
    }
    // Události z kalendářů pro zobrazený týden a jeho sousedy, aby byly při listování hned vidět.
    val page = home.pager.currentPage
    LaunchedEffect(calendarPerm.granted, list, page, home.resumes, calendarId, extraId) {
        val pages = (page - 1..page + 1).filter { it in 0 until Weeks.COUNT }
        val from = Weeks.mondayOf(pages.first())
        val to = Weeks.mondayOf(pages.last() + 1)
        val (entries, extras) = withContext(Dispatchers.IO) {
            // Termíny zapsané v kalendáři mimo aplikaci (ručně nebo importem), jen pro čtení.
            val work = runCatching {
                container.calendar.otherEvents(calendarId, from, to).filter { TitleParser.parse(it.title) != null }
            }.getOrDefault(emptyList())
            work to runCatching { container.calendar.extraEntries(extraId, from, to) }.getOrDefault(emptyList())
        }
        val entriesByWeek = entries.groupBy { Weeks.pageOf(it.start.toLocalDate()) }
        val extrasByWeek = extras.groupBy { Weeks.pageOf(it.piece.date) }
        pages.forEach {
            home.entries[it] = entriesByWeek[it].orEmpty()
            home.extras[it] = extrasByWeek[it].orEmpty()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                // Vedle šesti ikon se větší nadpis nevejde.
                title = { Text("Hairmony", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium) },
                actions = {
                    IconButton(onClick = {
                        if (extraId < 0) {
                            onSettings(SettingsSection.CALENDARS)
                        } else {
                            extraShown = !extraShown
                            settings.extraCalendarShown = extraShown
                        }
                    }) {
                        val on = extraId >= 0 && extraShown
                        Icon(
                            Icons.Default.DateRange,
                            contentDescription = if (on) "Skrýt kalendář navíc" else "Zobrazit kalendář navíc",
                            tint = if (on) LocalContentColor.current else LocalContentColor.current.copy(alpha = 0.3f),
                        )
                    }
                    IconButton(onClick = onChemPlan) { Icon(painterResource(R.drawable.ic_brush), contentDescription = "Chemie") }
                    IconButton(onClick = onWorkHours) { Icon(painterResource(R.drawable.ic_clock), contentDescription = "Pracovní doba") }
                    IconButton(onClick = onSales) { Icon(painterResource(R.drawable.ic_receipt), contentDescription = "Tržby") }
                    IconButton(onClick = onClients) { Icon(Icons.Default.Person, contentDescription = "Klienti") }
                    IconButton(onClick = { onSettings(null) }) { Icon(Icons.Default.Settings, contentDescription = "Nastavení") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNew,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Nový termín") },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!calendarPerm.granted) {
                    WarningCard(
                        "Aplikace potřebuje přístup ke kalendáři, aby do něj zapisovala termíny.",
                        "Povolit kalendář",
                        calendarPerm.request,
                    )
                }
                if (!smsPerm.granted) {
                    WarningCard(
                        "Bez povolení SMS se klientkám neodešlou připomínky ani potvrzení.",
                        "Povolit SMS",
                        smsPerm.request,
                    )
                }
                if (calendarPerm.granted && calendarId < 0) {
                    WarningCard("Vyberte kalendář, do kterého se mají termíny zapisovat.", "Otevřít nastavení") {
                        onSettings(SettingsSection.CALENDARS)
                    }
                }
                // Krátký výpadek internetu se dožene sám, upozorní se až na den bez zálohy.
                val stalled = syncStatus.consentNeeded ||
                    (syncStatus.error != null && System.currentTimeMillis() - syncStatus.lastSync > 24 * 3_600_000L)
                if (syncOn && stalled) {
                    WarningCard(
                        if (syncStatus.consentNeeded) "Záloha a synchronizace stojí, Google chce znovu potvrdit přihlášení."
                        else "Data se víc než den nezálohovala: ${syncStatus.error}",
                        "Otevřít nastavení",
                    ) { onSettings(SettingsSection.BACKUP) }
                }
                EetWarnings(home, onSales) { onSettings(SettingsSection.EET) }
            }
            WeekHeader(home)
            HorizontalPager(state = home.pager, modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.Top) { p ->
                WeekPage(
                    home = home,
                    page = p,
                    schedule = schedule,
                    today = today,
                    showExtra = extraId >= 0 && extraShown,
                    onAppointment = { selected = it },
                    onEntry = { selectedEntry = it },
                    onExtra = { selectedExtra = it },
                )
            }
        }
    }

    selected?.let { a ->
        AppointmentDialog(a, onChemistry = onChemistry, onEdit = onEdit, onPay = onPay, onDismiss = { selected = null })
    }

    selectedEntry?.let { e ->
        ReadOnlyEventDialog(
            title = e.title,
            time = "${e.start.toLocalDate().dayLabel()} ${e.start.time()}–${e.end.time()}",
            description = e.description,
            note = "Termín je zapsaný jen v kalendáři. SMS připomínka se k němu neposílá, " +
                "upravit nebo zrušit ho můžete v Google Kalendáři.",
            onDismiss = { selectedEntry = null },
        )
    }

    selectedExtra?.let { e ->
        ReadOnlyEventDialog(
            title = e.title,
            time = e.piece.date.dayLabel() + if (e.piece.allDay) " · celý den" else " ${e.piece.start.time()}–${e.piece.end.time()}",
            description = e.description,
            note = "Událost z kalendáře navíc. Aplikace ho jen zobrazuje, upravit ji můžete v Google Kalendáři. " +
                "Při hledání volného termínu se nebere jako obsazený čas.",
            onDismiss = { selectedExtra = null },
        )
    }
}

/** Neodeslané tržby a končící certifikát. Přepočítá se při každém návratu do aplikace a po změně tržeb. Karty patří do sloupce s ostatními. */
@Composable
private fun EetWarnings(home: HomeState, onSales: () -> Unit, onSettings: () -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val unsent by remember { container.db.eet().watchUnsent() }.collectAsState(initial = emptyList())
    val device by container.device.eetDeviceFlow.collectAsState()
    val warning = remember(unsent, home.resumes) { EetDeadline.warning(unsent.map { it.toSale() }, Instant.now()) }
    val certificateEnds by produceState(false, home.resumes, device) {
        value = withContext(Dispatchers.IO) {
            container.device.registersSales && container.eetKeys.info(container.eet.environment)?.expiresSoon(Instant.now()) == true
        }
    }
    warning?.let { (_, text) -> WarningCard(text, "Otevřít tržby", onSales) }
    if (certificateEnds) WarningCard("Certifikátu pro tržby končí platnost.", "Otevřít nastavení", onSettings)
}

/** Zobrazený týden, šipky na sousední týdny a návrat na dnešek. */
@Composable
private fun WeekHeader(home: HomeState) {
    val scope = rememberCoroutineScope()
    val pager = home.pager
    val page = pager.currentPage
    val current = Weeks.pageOf(home.today)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        IconButton(onClick = { scope.launch { pager.animateScrollToPage(page - 1) } }, enabled = page > 0) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Předchozí týden")
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(weekLabel(Weeks.mondayOf(page)), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            val relative = when (page - current) {
                0 -> "tento týden"
                1 -> "příští týden"
                -1 -> "minulý týden"
                else -> null
            }
            relative?.let {
                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (page != current) TextButton(onClick = home::showToday) { Text("Dnes") }
        IconButton(onClick = { scope.launch { pager.animateScrollToPage(page + 1) } }, enabled = page < Weeks.COUNT - 1) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Další týden")
        }
    }
}

@Composable
private fun WeekPage(
    home: HomeState,
    page: Int,
    schedule: DaySchedule,
    today: LocalDate,
    showExtra: Boolean,
    onAppointment: (Appointment) -> Unit,
    onEntry: (CalendarEntry) -> Unit,
    onExtra: (ExtraEntry) -> Unit,
) {
    val byDate = home.byDate
    // Událost se stejným začátkem jako termín z aplikace je jeho kopie (např. dřívější import .ics).
    val entries = home.entries[page].orEmpty()
        .filter { e -> byDate[e.start.toLocalDate()].orEmpty().none { it.start == e.start } }
        .groupBy { it.start.toLocalDate() }
    val extras = if (showExtra) home.extras[page].orEmpty().groupBy { it.piece.date } else emptyMap()
    // Obvykle zavřené dny (víkend) jen tehdy, když v nich něco je nebo se výjimečně pracuje.
    val days = Weeks.days(page).filter { d ->
        d == today || schedule.week.isWorkingDay(d.dayOfWeek) || schedule.isWorkingDay(d) ||
            d in byDate || d in entries || d in extras
    }
    val listState = home.listState(page)

    // V aktuálním týdnu začít dneškem, jakmile jsou načtené termíny i kalendář.
    val loaded = home.appointments != null && page in home.entries
    LaunchedEffect(loaded, home.resets) {
        if (loaded && page == Weeks.pageOf(today) && home.positioned != home.resets) {
            home.positioned = home.resets
            listState.scrollToItem(days.indexOf(today).coerceAtLeast(0))
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(days, key = { it.toString() }) { date ->
            val dayAppointments = byDate[date].orEmpty()
            val dayEntries = entries[date].orEmpty()
            val (allDay, timed) = extras[date].orEmpty().partition { it.piece.allDay }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DayHeader(date, today, schedule)
                allDay.forEach { ExtraAllDay(it) { onExtra(it) } }
                if (dayAppointments.isEmpty() && dayEntries.isEmpty() && timed.isEmpty()) {
                    if (schedule.isWorkingDay(date) && loaded) {
                        Text(
                            "Žádný termín",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    DayTimeline(dayAppointments, dayEntries, timed, onAppointment, onEntry, onExtra)
                }
            }
        }
    }
}

/** Den a u zavřeného dne důvod: „Štědrý den · nepracuje se“. */
@Composable
private fun DayHeader(date: LocalDate, today: LocalDate, schedule: DaySchedule) {
    Column(Modifier.padding(top = 8.dp)) {
        Text(date.headerLabel(today), style = MaterialTheme.typography.titleMedium)
        val closed = if (schedule.isWorkingDay(date)) null else "nepracuje se"
        val text = listOfNotNull(schedule.holiday(date), closed).joinToString(" · ")
        if (text.isNotEmpty()) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** Celodenní událost z kalendáře navíc. */
@Composable
private fun ExtraAllDay(e: ExtraEntry, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Text(
            "celý den · ${e.title}",
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun ReadOnlyEventDialog(title: String, time: String, description: String, note: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(time)
                if (description.isNotBlank()) Text(description)
                Text(note, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Zavřít") } },
    )
}
