package cz.hairmony.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import cz.hairmony.BuildConfig
import cz.hairmony.HairmonyApp
import cz.hairmony.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek

/** Části nastavení v pořadí, jak jsou v nabídce. */
enum class SettingsSection(val title: String) {
    STATISTICS("Statistiky"),
    PRICES("Ceník a časy úkonů"),
    WEEK_HOURS("Výchozí pracovní doba"),
    CALENDARS("Kalendáře"),
    SMS("SMS připomínky a texty"),
    EET("Tržby (EET)"),
    QR("QR platba"),
    PRINTER("Tiskárna účtenek"),
    CALLS("Klientka podle hovoru"),
    BACKUP("Záloha a synchronizace"),
    HISTORY("Historie klientek"),
    MAINTENANCE("Údržba a testování"),
}

/** Nastavení: nabídka a jednotlivé části. [initial] = část otevřená rovnou, zpět z ní vede ven z nastavení. */
@Composable
fun SettingsScreen(initial: SettingsSection?, onBack: () -> Unit) {
    var section by rememberSaveable { mutableStateOf(initial) }
    fun back() {
        if (section == null || section == initial) onBack() else section = null
    }
    BackHandler(onBack = ::back)
    when (section) {
        null -> SettingsMenu(onBack = onBack, onOpen = { section = it })
        // Statistiky mají v liště export.
        SettingsSection.STATISTICS -> StatisticsScreen(onBack = ::back)
        // Ceník má vlastní lištu kvůli úpravě úkonu.
        SettingsSection.PRICES -> PriceListSettings(onBack = ::back)
        SettingsSection.WEEK_HOURS -> SettingsPage(section, ::back) { WeekHoursSettings() }
        SettingsSection.CALENDARS -> SettingsPage(section, ::back) { CalendarSettings() }
        SettingsSection.SMS -> SettingsPage(section, ::back) { SmsSettings() }
        SettingsSection.EET -> SettingsPage(section, ::back) { EetSettings() }
        SettingsSection.QR -> SettingsPage(section, ::back) { QrPaymentSettings() }
        SettingsSection.PRINTER -> SettingsPage(section, ::back) { PrinterSettings() }
        SettingsSection.CALLS -> SettingsPage(section, ::back) { CallSettings() }
        SettingsSection.BACKUP -> SettingsPage(section, ::back) { BackupSettings() }
        SettingsSection.HISTORY -> SettingsPage(section, ::back) { HistorySettings() }
        SettingsSection.MAINTENANCE -> SettingsPage(section, ::back) { MaintenanceSettings() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    floatingButton: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět") }
                },
                actions = { actions() },
            )
        },
        floatingActionButton = floatingButton,
        content = content,
    )
}

@Composable
private fun SettingsPage(section: SettingsSection?, onBack: () -> Unit, content: @Composable () -> Unit) {
    SettingsScaffold(section?.title.orEmpty(), onBack) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}

/** Nabídka: u každé části je vidět, jak je nastavená. Co potřebuje pozornost, je červeně. */
@Composable
private fun SettingsMenu(onBack: () -> Unit, onOpen: (SettingsSection) -> Unit) {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val settings = container.settings
    val catalog by container.catalog.flow.collectAsState()
    val syncOn by container.device.enabledFlow.collectAsState()
    val sync by container.sync.status.collectAsState()
    val calendarOk = rememberPermissionRequest(CALENDAR_PERMISSIONS, CALENDAR_SETTINGS_HINT).granted
    val smsOk = rememberPermissionRequest(SMS_PERMISSIONS, SMS_SETTINGS_HINT).granted
    val callsOk = rememberPermissionRequest(CALL_PERMISSIONS, CALL_SETTINGS_HINT).granted
    val calendarName = remember(calendarOk) {
        runCatching { container.calendar.writableCalendars().firstOrNull { it.id == settings.calendarId }?.name }.getOrNull()
    }

    val printer by container.printer.chosen.collectAsState()
    val eetDevice by container.device.eetDeviceFlow.collectAsState()
    val eetProfile by container.eetStore.flow.collectAsState()
    val eetProblem by produceState<String?>(null, eetDevice, eetProfile) { value = withContext(Dispatchers.IO) { container.eet.notReady() } }

    /** Text pod názvem části a jestli jde o upozornění. */
    fun state(s: SettingsSection): Pair<String, Boolean> = when (s) {
        SettingsSection.STATISTICS -> "Hodiny a úkony po měsících a za rok, export do tabulky" to false
        SettingsSection.PRICES -> "Ceny, délka práce a působení" to false
        SettingsSection.WEEK_HOURS -> (
            DayOfWeek.entries.filter { catalog.schedule.isWorkingDay(it) }.joinToString(", ") { it.shortCz }.ifEmpty { "Zavřeno celý týden" }
            ) to false
        SettingsSection.CALENDARS -> when {
            !calendarOk -> "Chybí povolení kalendáře" to true
            calendarName == null -> "Kalendář pro termíny není vybraný" to true
            else -> calendarName to false
        }
        SettingsSection.SMS -> when {
            !smsOk -> "Chybí povolení posílat SMS" to true
            !settings.remindersEnabled -> "Automatické připomínky jsou vypnuté" to false
            else -> "Připomínka den předem v ${container.reminders.reminderTime}" to false
        }
        SettingsSection.EET -> when {
            eetDevice.isEmpty() -> "Nenastaveno" to false
            eetDevice != container.device.id -> "Eviduje telefon ${container.device.eetDeviceName}" to false
            else -> eetProblem?.let { it to true } ?: ("${eetProfile.environment.label} provoz" to false)
        }
        SettingsSection.QR -> settings.paymentAccount.ifEmpty { "Číslo účtu není zadané" } to false
        SettingsSection.PRINTER -> when {
            printer == null -> "Žádná, účtenky přes tisk telefonu" to false
            !container.printer.permitted -> "Chybí povolení Zařízení v okolí" to true
            else -> printer?.name.orEmpty() to false
        }
        SettingsSection.CALLS -> (if (callsOk) "Povoleno" else "Nepovoleno") to false
        SettingsSection.BACKUP -> when {
            !syncOn -> "Vypnuto, data jsou jen v tomto telefonu" to true
            sync.error != null -> sync.error.orEmpty() to true
            sync.lastSync > 0 -> "Naposledy uloženo ${timeLabel(sync.lastSync)}" to false
            else -> "Zatím neuloženo" to false
        }
        SettingsSection.HISTORY -> "Načtení kartotéky ze souborů" to false
        SettingsSection.MAINTENANCE -> "Kontrola kalendáře, mazání dat" to false
    }

    SettingsScaffold("Nastavení", onBack) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            SettingsSection.entries.forEach { s ->
                val (text, warning) = state(s)
                ListItem(
                    headlineContent = { Text(s.title) },
                    supportingContent = {
                        Text(text, color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    leadingContent = { Icon(s.icon(), contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    modifier = Modifier.clickable { onOpen(s) },
                )
                HorizontalDivider()
            }
            Text("Verze ${BuildConfig.VERSION_NAME}", Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SettingsSection.icon(): Painter {
    fun vector(): ImageVector? = when (this) {
        SettingsSection.PRICES -> Icons.AutoMirrored.Filled.List
        SettingsSection.WEEK_HOURS -> null
        SettingsSection.CALENDARS -> Icons.Default.DateRange
        SettingsSection.SMS -> Icons.Default.Email
        SettingsSection.STATISTICS, SettingsSection.EET, SettingsSection.QR, SettingsSection.PRINTER -> null
        SettingsSection.CALLS -> Icons.Default.Call
        SettingsSection.BACKUP -> Icons.Default.Refresh
        SettingsSection.HISTORY -> Icons.Default.Person
        SettingsSection.MAINTENANCE -> Icons.Default.Build
    }
    return vector()?.let { rememberVectorPainter(it) }
        ?: painterResource(
            when (this) {
                SettingsSection.STATISTICS -> R.drawable.ic_stats
                SettingsSection.EET -> R.drawable.ic_receipt
                SettingsSection.QR -> R.drawable.ic_qr
                SettingsSection.PRINTER -> R.drawable.ic_print
                else -> R.drawable.ic_clock
            },
        )
}

// --- Společné části ---

/** Delší práce s daty na pozadí: během ní jsou tlačítka vypnutá, výsledek se ukáže v okně. */
internal class DataJob(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var result by mutableStateOf<String?>(null)

    fun run(action: suspend () -> String) {
        busy = true
        scope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { action() } }
            busy = false
            result = r.getOrElse { "Chyba: ${it.message}" }
        }
    }
}

@Composable
internal fun rememberDataJob(): DataJob {
    val scope = rememberCoroutineScope()
    val job = remember { DataJob(scope) }
    job.result?.let { text ->
        AlertDialog(
            onDismissRequest = { job.result = null },
            title = { Text(if (text.startsWith("Chyba")) "Nepovedlo se" else "Hotovo") },
            text = { Text(text, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { job.result = null }) { Text("OK") } },
        )
    }
    return job
}

@Composable
internal fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušit") } },
    )
}

@Composable
internal fun RadioRow(title: String, subtitle: String?, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.5f).selectable(selected = selected, enabled = enabled, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(Modifier.padding(start = 8.dp)) {
            Text(title)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
internal fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
