package cz.hairmony.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import cz.hairmony.HairmonyApp
import cz.hairmony.R
import cz.hairmony.core.formatMinutes
import cz.hairmony.core.formatPrice
import cz.hairmony.data.Appointment
import cz.hairmony.data.decodeItems
import cz.hairmony.data.CalendarEntry
import cz.hairmony.data.ReminderStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNew: () -> Unit,
    onSettings: () -> Unit,
    onClients: () -> Unit,
    onEdit: (Appointment) -> Unit,
    onChemistry: (ChemTarget) -> Unit,
    onChemPlan: () -> Unit,
    onWorkHours: () -> Unit,
    /** Stav drží hlavní obrazovka aplikace, aby se po návratu (úprava, chemie) neztratilo odscrollování. */
    home: HomeState,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val today = remember { LocalDate.now() }
    val list by home.appointments
    // Termíny zapsané v kalendáři mimo aplikaci (ručně nebo importem), jen pro čtení.
    var calendarEntries by home.calendarEntries
    var selectedEntry by remember { mutableStateOf<CalendarEntry?>(null) }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<Appointment?>(null) }
    var smsFor by remember { mutableStateOf<Appointment?>(null) }
    // Každé oprávnění zvlášť: odmítnutí SMS nesmí blokovat kalendář a naopak.
    val calendarPerm = rememberPermissionRequest(CALENDAR_PERMISSIONS, CALENDAR_SETTINGS_HINT)
    val smsPerm = rememberPermissionRequest(SMS_PERMISSIONS, SMS_SETTINGS_HINT)

    // Při otevření aplikace (a po povolení SMS) dohnat připomínky, které telefon na pozadí odložil.
    LaunchedEffect(smsPerm.granted) { withContext(Dispatchers.IO) { container.reminders.sendDue() } }
    // Budoucí termíny, které ve vybraném kalendáři chybí (např. kalendář vybraný až později), se dopíšou.
    LaunchedEffect(calendarPerm.granted) {
        if (calendarPerm.granted) withContext(Dispatchers.IO) { runCatching { container.appointments.syncCalendar(today) } }
    }
    LaunchedEffect(calendarPerm.granted, list) {
        calendarEntries = withContext(Dispatchers.IO) {
            runCatching {
                container.calendar.otherEvents(container.settings.calendarId, today, today.plusDays(90))
                    .filter { cz.hairmony.core.TitleParser.parse(it.title) != null }
            }.getOrDefault(emptyList())
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Hairmony") },
                actions = {
                    IconButton(onClick = onChemPlan) { Icon(painterResource(R.drawable.ic_brush), contentDescription = "Chemie") }
                    IconButton(onClick = onWorkHours) { Icon(Icons.Default.DateRange, contentDescription = "Pracovní doba") }
                    IconButton(onClick = onClients) { Icon(Icons.Default.Person, contentDescription = "Klientky") }
                    IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, contentDescription = "Nastavení") }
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
        LazyColumn(
            state = home.listState,
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!calendarPerm.granted) {
                item {
                    WarningCard(
                        "Aplikace potřebuje přístup ke kalendáři, aby do něj zapisovala termíny.",
                        "Povolit kalendář",
                        calendarPerm.request,
                    )
                }
            }
            if (!smsPerm.granted) {
                item {
                    WarningCard(
                        "Bez povolení SMS se klientkám neodešlou připomínky ani potvrzení.",
                        "Povolit SMS",
                        smsPerm.request,
                    )
                }
            }
            if (calendarPerm.granted && container.settings.calendarId < 0) {
                item {
                    WarningCard("Vyberte kalendář, do kterého se mají termíny zapisovat.", "Otevřít nastavení", onSettings)
                }
            }
            if (list.isEmpty() && calendarEntries.isEmpty()) {
                item {
                    Text(
                        "Zatím žádné naplánované termíny. Nový přidáte tlačítkem dole.",
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            }
            // Událost se stejným začátkem jako termín z aplikace je jeho kopie (např. dřívější import .ics).
            val otherEntries = calendarEntries.filter { e -> list.none { it.start == e.start } }
            val days = (list.map { it.start.toLocalDate() } + otherEntries.map { it.start.toLocalDate() }).distinct().sorted()
            days.forEach { date ->
                item(key = "d$date") {
                    Text(
                        date.headerLabel(today),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                val appts = list.filter { it.start.toLocalDate() == date }
                val entries = otherEntries.filter { it.start.toLocalDate() == date }
                item(key = "t$date") {
                    DayTimeline(appts, entries, onAppointment = { selected = it }, onEntry = { selectedEntry = it })
                }
            }
        }
    }

    selected?.let { a ->
        var confirmCancel by remember(a.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(a.clientName) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${a.start.toLocalDate().dayLabel()} ${a.start.time()}–${a.end.time()}")
                    Text(a.servicesLabel)
                    Text("${formatPrice(a.price)} · ${formatMinutes(a.durationMin)} · ${a.length.label.lowercase()} vlasy")
                    if (a.phone.isNotBlank()) Text("Tel.: ${a.phone}")
                    if (a.note.isNotBlank()) Text(a.note)
                    Text(smsStatusText(a), style = MaterialTheme.typography.bodySmall)
                    if (confirmCancel) {
                        Text("Opravdu zrušit? Termín se smaže i z kalendáře.", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            // Širší okno, aby se všech pět tlačítek vešlo na telefonu do jedné řady.
            modifier = Modifier.padding(horizontal = 12.dp),
            properties = DialogProperties(usePlatformDefaultWidth = false),
            confirmButton = {
                if (confirmCancel) {
                    // Na celou šířku, aby okno po klepnutí na „Zrušit termín“ nezměnilo velikost.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { selected = null }) { Text("Zavřít") }
                        TextButton(onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) { container.appointments.cancel(a) }
                                selected = null
                            }
                        }) { Text("Ano, zrušit") }
                    }
                } else {
                    AppointmentActions(
                        onChemistry = {
                            selected = null
                            onChemistry(
                                ChemTarget.of(a.phone, a.clientName, a.start, a.servicesLabel, decodeItems(a.items).map { it.serviceId }, null),
                            )
                        },
                        onSms = {
                            smsFor = a
                            selected = null
                        },
                        onEdit = {
                            selected = null
                            onEdit(a)
                        },
                        onCancel = { confirmCancel = true },
                        onClose = { selected = null },
                    )
                }
            },
        )
    }

    selectedEntry?.let { e ->
        AlertDialog(
            onDismissRequest = { selectedEntry = null },
            title = { Text(e.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${e.start.toLocalDate().dayLabel()} ${e.start.time()}–${e.end.time()}")
                    if (e.description.isNotBlank()) Text(e.description)
                    Text(
                        "Termín je zapsaný jen v kalendáři. SMS připomínka se k němu neposílá, " +
                            "upravit nebo zrušit ho můžete v Google Kalendáři.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { selectedEntry = null }) { Text("Zavřít") } },
        )
    }

    smsFor?.let { a ->
        SmsDialog(
            title = "SMS pro ${a.clientName}",
            initialText = container.reminders.confirmationText(a),
            onSend = { text -> runCatching { container.reminders.sendManual(a.phone, text) }.exceptionOrNull()?.message },
            onDismiss = { smsFor = null },
        )
    }
}

/** Tlačítka v detailu termínu, zleva doprava. Při velkém písmu se zalomí na další řádek ve stejném pořadí. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppointmentActions(
    onChemistry: () -> Unit,
    onSms: () -> Unit,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    onClose: () -> Unit,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        ActionButton("Chemie", onChemistry)
        ActionButton("SMS", onSms)
        ActionButton("Upravit", onEdit)
        ActionButton("Zrušit termín", onCancel)
        ActionButton("Zavřít", onClose)
    }
}

@Composable
private fun ActionButton(text: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.widthIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
    ) { Text(text, maxLines = 1) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppointmentCard(a: Appointment, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${a.start.time()}–${a.end.time()}", fontWeight = FontWeight.Bold)
                Text(a.clientName, fontWeight = FontWeight.Bold)
            }
            Text(a.servicesLabel, style = MaterialTheme.typography.bodyMedium)
            Text(
                "${formatPrice(a.price)} · ${smsStatusText(a)}",
                style = MaterialTheme.typography.bodySmall,
                color = if (a.reminderStatus == ReminderStatus.FAILED) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarEntryCard(e: CalendarEntry, onClick: () -> Unit) {
    val segments = remember(e.title) { cz.hairmony.core.TitleParser.parse(e.title).orEmpty() }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${e.start.time()}–${e.end.time()}", fontWeight = FontWeight.Bold)
                Text(segments.joinToString(", ") { it.name }.ifBlank { e.title }, fontWeight = FontWeight.Bold)
            }
            segments.forEach { s ->
                Text(
                    (s.time?.let { "$it " } ?: "") + cz.hairmony.core.VisitCodes.label(s.code) +
                        if (segments.size > 1) " – ${s.name}" else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text("z kalendáře · bez SMS", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

fun smsStatusText(a: Appointment): String = when (a.reminderStatus) {
    ReminderStatus.PENDING -> "SMS připomínka den předem"
    ReminderStatus.SENT -> "SMS připomínka odeslána"
    ReminderStatus.FAILED -> "SMS se nepodařilo odeslat: ${a.reminderError ?: ""}"
    ReminderStatus.NO_MOBILE -> "bez SMS (není mobilní číslo)"
    ReminderStatus.DISABLED -> "bez SMS (vypnuto)"
    else -> a.reminderStatus
}

/** Stav přehledu, který přežije odchod na jinou obrazovku (seznam termínů, události z kalendáře, scroll). */
class HomeState(
    val appointments: State<List<Appointment>>,
    val calendarEntries: MutableState<List<CalendarEntry>>,
    val listState: LazyListState,
)

@Composable
fun rememberHomeState(): HomeState {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val today = remember { LocalDate.now() }
    val appointments = remember { container.appointments.upcoming(today) }.collectAsState(initial = emptyList())
    val entries = remember { mutableStateOf<List<CalendarEntry>>(emptyList()) }
    val listState = rememberLazyListState()
    return remember(appointments, listState) { HomeState(appointments, entries, listState) }
}
