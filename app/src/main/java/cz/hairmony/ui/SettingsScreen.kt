package cz.hairmony.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cz.hairmony.BuildConfig
import cz.hairmony.HairmonyApp
import cz.hairmony.core.SmsTemplates
import cz.hairmony.sms.ReminderWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val settings = container.settings
    val scope = rememberCoroutineScope()

    val calendarPerm = rememberPermissionRequest(CALENDAR_PERMISSIONS, CALENDAR_SETTINGS_HINT)
    val smsPerm = rememberPermissionRequest(SMS_PERMISSIONS, SMS_SETTINGS_HINT)
    val callPerm = rememberPermissionRequest(CALL_PERMISSIONS, CALL_SETTINGS_HINT)
    val calendars = remember(calendarPerm.granted) {
        runCatching { container.calendar.writableCalendars() }.getOrDefault(emptyList())
    }

    val readable = remember(calendarPerm.granted) {
        runCatching { container.calendar.readableCalendars() }.getOrDefault(emptyList())
    }

    var extraId by remember { mutableLongStateOf(settings.extraCalendarId) }
    fun chooseExtra(id: Long) {
        extraId = id
        settings.extraCalendarId = id
        settings.extraCalendarShown = true
    }
    var calendarId by remember { mutableLongStateOf(settings.calendarId) }
    var salonPhone by remember { mutableStateOf(settings.salonPhone) }
    var reminders by remember { mutableStateOf(settings.remindersEnabled) }
    var noDiacritics by remember { mutableStateOf(settings.withoutDiacritics) }
    var reminderTpl by remember { mutableStateOf(settings.reminderTemplate) }
    var confirmTpl by remember { mutableStateOf(settings.confirmationTemplate) }
    var importUri by remember { mutableStateOf<Uri?>(null) }

    /** Po obnově nebo připojení: nastavení se mohlo změnit pod rukama. */
    fun reloadFields() {
        salonPhone = settings.salonPhone
        reminders = settings.remindersEnabled
        noDiacritics = settings.withoutDiacritics
        reminderTpl = settings.reminderTemplate
        confirmTpl = settings.confirmationTemplate
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val text = container.backup.export()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                }
            }
            Toast.makeText(context, if (result.isSuccess) "Záloha uložena" else "Zálohu se nepodařilo uložit", Toast.LENGTH_SHORT).show()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> importUri = uri }
    var historyUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var historyBusy by remember { mutableStateOf(false) }
    var historyResult by remember { mutableStateOf<String?>(null) }
    var pendingFuture by remember { mutableStateOf(0) }
    var confirmMigration by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(historyBusy) {
        if (!historyBusy) pendingFuture = withContext(Dispatchers.IO) { runCatching { container.migration.pending().size }.getOrDefault(0) }
    }
    val historyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        historyUris = uris
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Nastavení") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zpět") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // --- Kalendář ---
            Text("Kalendář pro termíny", style = MaterialTheme.typography.titleMedium)
            if (!calendarPerm.granted) {
                OutlinedButton(onClick = calendarPerm.request) { Text("Povolit přístup ke kalendáři") }
            } else if (calendars.isEmpty()) {
                Text("V telefonu není žádný kalendář, do kterého jde zapisovat.")
            }
            calendars.forEach { cal ->
                RadioRow(cal.name, cal.account, selected = calendarId == cal.id) {
                    calendarId = cal.id
                    settings.calendarId = cal.id
                    // Pracovní kalendář nemůže být zároveň kalendářem navíc.
                    if (extraId == cal.id) chooseExtra(-1)
                }
            }
            Text(
                "Termíny se zapisují do vybraného kalendáře. Ostatní události v něm (lékař, dovolená) " +
                    "aplikace bere jako obsazený čas, celodenní událost zablokuje celý den.",
                style = MaterialTheme.typography.bodySmall,
            )

            if (calendarPerm.granted) {
                HorizontalDivider()

                // --- Kalendář navíc ---
                Text("Kalendář navíc (jen zobrazení)", style = MaterialTheme.typography.titleMedium)
                RadioRow("Žádný", null, selected = extraId < 0) { chooseExtra(-1) }
                readable.filter { it.id != calendarId }.forEach { cal ->
                    RadioRow(cal.name, cal.account, selected = extraId == cal.id) { chooseExtra(cal.id) }
                }
                Text(
                    "Události z něj se ukážou na hlavní obrazovce vedle termínů, ikonou kalendáře nahoře je skryjete a zase " +
                        "zobrazíte. Aplikace do něj nikdy nezapisuje a při hledání volného termínu ho nebere jako obsazený čas.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            HorizontalDivider()

            // --- SMS ---
            Text("SMS", style = MaterialTheme.typography.titleMedium)
            if (!smsPerm.granted) {
                Text("Aplikace zatím nemá povolení posílat SMS.", color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = smsPerm.request) { Text("Povolit SMS") }
            }
            OutlinedTextField(
                value = salonPhone,
                onValueChange = {
                    salonPhone = it
                    settings.salonPhone = it
                },
                label = { Text("Telefon salonu (do textu SMS)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow(
                "Automatické připomínky den předem v ${container.reminders.reminderTime}",
                reminders,
            ) {
                reminders = it
                settings.remindersEnabled = it
            }
            SwitchRow("Posílat bez diakritiky (levnější, delší text v jedné SMS)", noDiacritics) {
                noDiacritics = it
                settings.withoutDiacritics = it
            }
            Text(
                "Značky v textu: {den} {datum} {cas} {telefon} {jmeno} {sluzby}",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                value = reminderTpl,
                onValueChange = {
                    reminderTpl = it
                    settings.reminderTemplate = it
                },
                label = { Text("Text připomínky") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = confirmTpl,
                onValueChange = {
                    confirmTpl = it
                    settings.confirmationTemplate = it
                },
                label = { Text("Text potvrzení termínu") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = {
                reminderTpl = SmsTemplates.DEFAULT_REMINDER
                confirmTpl = SmsTemplates.DEFAULT_CONFIRMATION
                settings.reminderTemplate = reminderTpl
                settings.confirmationTemplate = confirmTpl
            }) { Text("Obnovit výchozí texty") }
            Text("Ukázka připomínky:", style = MaterialTheme.typography.labelMedium)
            Text(
                SmsTemplates.render(
                    reminderTpl,
                    LocalDate.now().plusDays(1).atTime(9, 0),
                    clientName = "Jana",
                    salonPhone = salonPhone,
                    services = "Střih komplet",
                    withoutDiacritics = noDiacritics,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = {
                ReminderWorker.runNow(context)
                Toast.makeText(context, "Kontrola připomínek spuštěna", Toast.LENGTH_SHORT).show()
            }) { Text("Zkontrolovat připomínky teď") }
            OutlinedButton(onClick = {
                runCatching {
                    context.startActivity(
                        Intent(
                            AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${context.packageName}"),
                        ),
                    )
                }
            }) { Text("Povolit běh na pozadí (kvůli připomínkám)") }

            HorizontalDivider()

            // --- Hovory ---
            Text("Klientka podle hovoru", style = MaterialTheme.typography.titleMedium)
            Text(
                "Když během hovoru (nebo do 10 minut po něm) otevřete nový termín, nahoře se ukáže klientka " +
                    "podle telefonního čísla a půjdou převzít úkony z minulé návštěvy. " +
                    "V seznamu klientek jde listovat posledními hovory. Čísla zůstávají jen v telefonu.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (callPerm.granted) {
                Text("Povoleno")
            } else {
                OutlinedButton(onClick = callPerm.request) { Text("Povolit Telefon a Seznamy hovorů") }
            }

            HorizontalDivider()

            // --- Záloha a synchronizace ---
            SyncSettings(onRestored = ::reloadFields)
            Text("Záloha do souboru", style = MaterialTheme.typography.titleSmall)
            Text(
                "Navíc si můžete celá data včetně kartotéky uložit do souboru.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { exportLauncher.launch("hairmony-zaloha-${LocalDate.now()}.json") }) {
                    Text("Uložit zálohu")
                }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }) {
                    Text("Obnovit")
                }
            }

            HorizontalDivider()

            // --- Historie klientek ---
            Text("Historie klientek", style = MaterialTheme.typography.titleMedium)
            Text(
                "Načte klientky, návštěvy a receptury. Vyberte buď připravený soubor kartotéky (.json, " +
                    "už spárované klientky a návštěvy), nebo najednou dva soubory: kalendář (.ics, " +
                    "calendar.google.com → Nastavení → Import a export → Exportovat) a kontakty (.csv, " +
                    "contacts.google.com → Exportovat → Google CSV). " +
                    "Kartotéka se při každém načtení nahradí, termíny z aplikace zůstanou.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(enabled = !historyBusy, onClick = { historyLauncher.launch(arrayOf("*/*")) }) {
                Text(if (historyBusy) "Načítám…" else "Načíst historii ze souborů")
            }
            if (pendingFuture > 0) {
                Text(
                    "V importované historii je $pendingFuture naplánovaných termínů ze starého kalendáře. " +
                        "Převzetím se z nich stanou běžné termíny aplikace: zůstane začátek a úkony, konec a cena " +
                        "se spočítají z ceníku podle úkonů a náročnosti ze souboru (jinak polodlouhé vlasy), klientky dostanou SMS připomínku a aplikace " +
                        "termíny zapíše do vybraného kalendáře.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (calendarId < 0) {
                    Text("Nejdřív nahoře vyberte kalendář pro termíny.", color = MaterialTheme.colorScheme.error)
                }
                OutlinedButton(enabled = !historyBusy && calendarId >= 0, onClick = { confirmMigration = true }) {
                    Text("Převzít $pendingFuture naplánovaných termínů")
                }
            }

            HorizontalDivider()

            // --- Testování ---
            Text("Kalendář a testování", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(enabled = !historyBusy, onClick = {
                historyBusy = true
                scope.launch {
                    val r = runCatching { withContext(Dispatchers.IO) { container.appointments.syncCalendar(force = true) } }
                    historyBusy = false
                    historyResult = r.fold(
                        { (fixed, error) ->
                            when {
                                error != null -> "Chyba: zápis do kalendáře se nepovedl ($error). Zapsáno: $fixed"
                                fixed == 0 -> "Všechny budoucí termíny už ve vybraném kalendáři jsou."
                                else -> "Do kalendáře zapsáno termínů: $fixed"
                            }
                        },
                        { "Chyba: ${it.message}" },
                    )
                }
            }) { Text("Zapsat chybějící termíny do kalendáře") }
            Text(
                "Pro testování. Termíny se smažou z aplikace i z vybraného kalendáře.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !historyBusy, onClick = { confirmDelete = "terminy" }) { Text("Smazat všechny termíny") }
                OutlinedButton(enabled = !historyBusy, onClick = { confirmDelete = "kartoteka" }) { Text("Smazat kartotéku") }
            }

            HorizontalDivider()

            // --- Informace ---
            Text("Pracovní doba", style = MaterialTheme.typography.titleMedium)
            DayOfWeek.entries.forEach { d ->
                val hours = container.catalog.schedule.hoursFor(d)
                Text(
                    "${d.longCz}: ${hours.hoursLabel()}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                "Jinou dobu pro konkrétní den nastavíte na hlavní obrazovce ikonou hodin. O státních svátcích se nepracuje. " +
                    "Běžný týden a ceník zatím mění Honza úpravou souboru sluzby.json v repozitáři.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Verze ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
        }
    }

    if (historyUris.isNotEmpty()) {
        val uris = historyUris
        AlertDialog(
            onDismissRequest = { historyUris = emptyList() },
            title = { Text("Načíst historii?") },
            text = { Text("Vybráno souborů: ${uris.size}. Dosavadní kartotéka se nahradí novou. Termíny z aplikace zůstanou.") },
            confirmButton = {
                TextButton(onClick = {
                    historyUris = emptyList()
                    historyBusy = true
                    scope.launch {
                        val result = runCatching {
                            withContext(Dispatchers.IO) {
                                val texts = uris.map { u ->
                                    context.contentResolver.openInputStream(u)?.use { it.readBytes().decodeToString() }
                                        ?: error("Soubor nejde otevřít")
                                }
                                container.history.import(texts)
                            }
                        }
                        historyBusy = false
                        historyResult = result.fold({ historyReportText(it) }, { "Chyba: ${it.message}" })
                    }
                }) { Text("Načíst") }
            },
            dismissButton = { TextButton(onClick = { historyUris = emptyList() }) { Text("Zrušit") } },
        )
    }

    confirmDelete?.let { what ->
        val appointmentsToo = what == "terminy"
        val synced = container.device.enabled
        val everywhere = if (synced) ", a to i v druhém telefonu" else ""
        val undo = if (synced) "Předtím se uloží kopie, vrátit se dá přes Obnovit starší stav." else "Nejde to vrátit."
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(if (appointmentsToo) "Smazat všechny termíny?" else "Smazat kartotéku?") },
            text = {
                Text(
                    if (appointmentsToo) "Smažou se všechny termíny v aplikaci a jejich události ve vybraném kalendáři$everywhere. $undo"
                    else "Smažou se všechny klientky, historie návštěv a receptury$everywhere. Termíny zůstanou. " +
                        if (synced) undo else "Kartotéku jde znovu načíst ze souborů.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    historyBusy = true
                    scope.launch {
                        val r = runCatching {
                            withContext(Dispatchers.IO) {
                                container.sync.copyBeforeDelete()
                                if (appointmentsToo) "Smazáno termínů: ${container.appointments.deleteAll()}"
                                else {
                                    container.history.dao.clearAll()
                                    "Kartotéka smazána."
                                }
                            }
                        }
                        historyBusy = false
                        historyResult = r.fold({ it }, { "Chyba: ${it.message}" })
                    }
                }) { Text("Smazat") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Zrušit") } },
        )
    }

    if (confirmMigration) {
        AlertDialog(
            onDismissRequest = { confirmMigration = false },
            title = { Text("Převzít naplánované termíny?") },
            text = {
                Text(
                    "Do aplikace a do vybraného kalendáře se zapíše $pendingFuture termínů. " +
                        "Ve starém kalendáři zůstanou, smažte je tam až po kontrole. " +
                        "Pokud jste do nového kalendáře už naimportovali soubor .ics, smažte tyto události z něj, " +
                        "jinak tam budou dvakrát.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmMigration = false
                    historyBusy = true
                    scope.launch {
                        val result = runCatching { withContext(Dispatchers.IO) { container.migration.migrate() } }
                        historyBusy = false
                        historyResult = result.fold(
                            { r ->
                                buildString {
                                    appendLine("Převzato termínů: ${r.created}")
                                    if (r.skipped > 0) appendLine("Už v aplikaci byly: ${r.skipped}")
                                    if (r.withoutCalendar > 0) appendLine("Nezapsáno do kalendáře: ${r.withoutCalendar}, důvod: ${r.calendarError ?: "neznámý"}")
                                    if (r.failed.isNotEmpty()) {
                                        appendLine("Nepodařilo se převést (zkratka bez úkonu):")
                                        append(r.failed.joinToString("\n"))
                                    }
                                }.trim()
                            },
                            { "Chyba: ${it.message}" },
                        )
                    }
                }) { Text("Převzít") }
            },
            dismissButton = { TextButton(onClick = { confirmMigration = false }) { Text("Zrušit") } },
        )
    }

    historyResult?.let { text ->
        AlertDialog(
            onDismissRequest = { historyResult = null },
            title = { Text(if (text.startsWith("Chyba")) "Nepovedlo se" else "Hotovo") },
            text = { Text(text, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { historyResult = null }) { Text("OK") } },
        )
    }

    importUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { importUri = null },
            title = { Text("Obnovit ze zálohy?") },
            text = { Text("Data v aplikaci se nahradí obsahem zálohy" + (if (container.device.enabled) ", i v druhém telefonu." else ".")) },
            confirmButton = {
                TextButton(onClick = {
                    importUri = null
                    scope.launch {
                        val result = runCatching {
                            withContext(Dispatchers.IO) {
                                val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                                    ?: error("Soubor nejde otevřít")
                                container.backup.import(text)
                            }
                        }
                        val msg = result.fold({ "Obnoveno $it termínů" }, { "Chyba: ${it.message}" })
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        if (result.isSuccess) reloadFields()
                    }
                }) { Text("Obnovit") }
            },
            dismissButton = { TextButton(onClick = { importUri = null }) { Text("Zrušit") } },
        )
    }
}

private fun historyReportText(r: cz.hairmony.core.ImportReport): String = buildString {
    appendLine("Návštěv: ${r.visits} (z ${r.eventsTotal} událostí v kalendáři)")
    appendLine("Klientek: ${r.clients}, z toho s kontaktem ${r.clientsFromContacts}")
    appendLine("Návštěv přiřazených ke kontaktu: ${r.visitsMatchedToContact}")
    appendLine("Receptur přiřazených k návštěvě: ${r.recipesMatchedToVisit} z ${r.recipesTotal}")
    if (r.ambiguousNames.isNotEmpty()) {
        appendLine()
        appendLine("Jméno sedí na víc kontaktů (zůstává pod jménem z kalendáře):")
        appendLine(r.ambiguousNames.entries.take(15).joinToString(", ") { "${it.key} ${it.value}×" })
    }
    if (r.skippedCodes.isNotEmpty()) {
        appendLine()
        appendLine("Přeskočené zkratky (nejsou úkony):")
        append(r.skippedCodes.entries.take(15).joinToString(", ") { "${it.key} ${it.value}×" })
    }
}.trim()

@Composable
private fun RadioRow(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(title)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
