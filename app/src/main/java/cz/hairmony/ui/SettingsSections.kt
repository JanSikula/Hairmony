package cz.hairmony.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cz.hairmony.HairmonyApp
import cz.hairmony.core.SmsTemplates
import cz.hairmony.data.CalendarInfo
import cz.hairmony.sms.ReminderWorker
import java.time.LocalDate

/** Nastavení → Kalendáře. */
@Composable
internal fun CalendarSettings() {
    val container = (LocalContext.current.applicationContext as HairmonyApp).container
    val settings = container.settings
    val calendarPerm = rememberPermissionRequest(CALENDAR_PERMISSIONS, CALENDAR_SETTINGS_HINT)
    val calendars = remember(calendarPerm.granted) {
        runCatching { container.calendar.writableCalendars() }.getOrDefault(emptyList())
    }
    val readable = remember(calendarPerm.granted) {
        runCatching { container.calendar.readableCalendars() }.getOrDefault(emptyList())
    }
    var extraId by remember { mutableLongStateOf(settings.extraCalendarId) }
    fun chooseExtra(cal: CalendarInfo?) {
        extraId = cal?.id ?: -1
        settings.extraCalendarId = extraId
        settings.extraCalendarRef = cal?.ref.orEmpty()
        settings.extraCalendarShown = true
    }
    var calendarId by remember { mutableLongStateOf(settings.calendarId) }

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
            settings.calendarRef = cal.ref
            // Pracovní kalendář nemůže být zároveň kalendářem navíc.
            if (extraId == cal.id) chooseExtra(null)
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
        RadioRow("Žádný", null, selected = extraId < 0) { chooseExtra(null) }
        readable.filter { it.id != calendarId }.forEach { cal ->
            RadioRow(cal.name, cal.account, selected = extraId == cal.id) { chooseExtra(cal) }
        }
        Text(
            "Události z něj se ukážou na hlavní obrazovce vedle termínů, ikonou kalendáře nahoře je skryjete a zase " +
                "zobrazíte. Aplikace do něj nikdy nezapisuje a při hledání volného termínu ho nebere jako obsazený čas.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Nastavení → SMS připomínky a texty. */
@Composable
internal fun SmsSettings() {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val settings = container.settings
    val smsPerm = rememberPermissionRequest(SMS_PERMISSIONS, SMS_SETTINGS_HINT)
    var salonPhone by remember { mutableStateOf(settings.salonPhone) }
    var reminders by remember { mutableStateOf(settings.remindersEnabled) }
    var noDiacritics by remember { mutableStateOf(settings.withoutDiacritics) }
    var reminderTpl by remember { mutableStateOf(settings.reminderTemplate) }
    var confirmTpl by remember { mutableStateOf(settings.confirmationTemplate) }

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
}

/** Nastavení → Klientka podle hovoru. */
@Composable
internal fun CallSettings() {
    val callPerm = rememberPermissionRequest(CALL_PERMISSIONS, CALL_SETTINGS_HINT)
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
}

/** Nastavení → Záloha a synchronizace. */
@Composable
internal fun BackupSettings() {
    val context = LocalContext.current
    val container = (context.applicationContext as HairmonyApp).container
    val job = rememberDataJob()
    var importUri by remember { mutableStateOf<Uri?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) job.run {
            val text = container.backup.export()
            val out = context.contentResolver.openOutputStream(uri) ?: error("Soubor nejde zapsat")
            out.use { it.write(text.toByteArray()) }
            "Záloha je uložená."
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> importUri = uri }

    SyncSettings()
    HorizontalDivider()
    Text("Záloha do souboru", style = MaterialTheme.typography.titleMedium)
    Text(
        "Navíc si můžete celá data včetně kartotéky, ceníku a nastavení uložit do souboru.",
        style = MaterialTheme.typography.bodySmall,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !job.busy, onClick = { exportLauncher.launch("hairmony-zaloha-${LocalDate.now()}.json") }) {
            Text("Uložit zálohu")
        }
        OutlinedButton(enabled = !job.busy, onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) }) {
            Text("Obnovit")
        }
    }

    importUri?.let { uri ->
        ConfirmDialog(
            title = "Obnovit ze zálohy?",
            text = "Data v aplikaci se nahradí obsahem zálohy" + (if (container.device.enabled) ", i v druhém telefonu." else "."),
            confirm = "Obnovit",
            onDismiss = { importUri = null },
        ) {
            job.run {
                val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                    ?: error("Soubor nejde otevřít")
                "Obnoveno termínů: ${container.backup.import(text)}"
            }
        }
    }
}
