package cz.hairmony.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.formatMinutes
import cz.hairmony.core.formatPrice
import cz.hairmony.data.Appointment
import cz.hairmony.data.ReminderStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onNew: () -> Unit, onSettings: () -> Unit, onClients: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val today = remember { LocalDate.now() }
    val list by remember { container.appointments.upcoming(today) }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<Appointment?>(null) }
    var smsFor by remember { mutableStateOf<Appointment?>(null) }
    // Každé oprávnění zvlášť: odmítnutí SMS nesmí blokovat kalendář a naopak.
    val calendarPerm = rememberPermissionRequest(CALENDAR_PERMISSIONS, CALENDAR_SETTINGS_HINT)
    val smsPerm = rememberPermissionRequest(SMS_PERMISSIONS, SMS_SETTINGS_HINT)

    // Při otevření aplikace (a po povolení SMS) dohnat připomínky, které telefon na pozadí odložil.
    LaunchedEffect(smsPerm.granted) { withContext(Dispatchers.IO) { container.reminders.sendDue() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Hairmony") },
                actions = {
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
            if (list.isEmpty()) {
                item {
                    Text(
                        "Zatím žádné naplánované termíny. Nový přidáte tlačítkem dole.",
                        modifier = Modifier.padding(top = 24.dp),
                    )
                }
            }
            list.groupBy { it.start.toLocalDate() }.forEach { (date, appts) ->
                item(key = "d$date") {
                    Text(
                        date.headerLabel(today),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                items(appts, key = { it.id }) { a -> AppointmentCard(a) { selected = a } }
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
            confirmButton = {
                if (confirmCancel) {
                    TextButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { container.appointments.cancel(a) }
                            selected = null
                        }
                    }) { Text("Ano, zrušit") }
                } else {
                    TextButton(onClick = {
                        smsFor = a
                        selected = null
                    }) { Text("Poslat SMS") }
                }
            },
            dismissButton = {
                Row {
                    if (!confirmCancel) TextButton(onClick = { confirmCancel = true }) { Text("Zrušit termín") }
                    TextButton(onClick = { selected = null }) { Text("Zavřít") }
                }
            },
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

fun smsStatusText(a: Appointment): String = when (a.reminderStatus) {
    ReminderStatus.PENDING -> "SMS připomínka den předem"
    ReminderStatus.SENT -> "SMS připomínka odeslána"
    ReminderStatus.FAILED -> "SMS se nepodařilo odeslat: ${a.reminderError ?: ""}"
    ReminderStatus.NO_MOBILE -> "bez SMS (není mobilní číslo)"
    ReminderStatus.DISABLED -> "bez SMS (vypnuto)"
    else -> a.reminderStatus
}
