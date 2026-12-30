package cz.hairmony.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import cz.hairmony.HairmonyApp
import cz.hairmony.core.MonoImage
import cz.hairmony.core.PrintException
import cz.hairmony.print.PrinterDevice
import cz.hairmony.print.ReceiptImage
import cz.hairmony.print.ReceiptPrinter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Do Androidu 11 stačí Bluetooth v manifestu, na nic se neptá. */
val PRINTER_PERMISSIONS: Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyArray()
const val PRINTER_SETTINGS_HINT = "Povolte v nastavení aplikace Oprávnění → Zařízení v okolí → Povolit."

/** Průběh tisku na Bluetooth tiskárně: během něj je tlačítko vypnuté, výsledek ukáže [PrintMessage]. */
internal class PrintJob(private val printer: ReceiptPrinter, private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    fun print(image: () -> MonoImage) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            val result = runCatching { printer.print(image) }
            busy = false
            failed = result.isFailure
            message = result.fold(
                { "Odesláno do tiskárny." },
                { (it as? PrintException)?.message ?: "Tisk se nepovedl: ${it.message}" },
            )
        }
    }
}

@Composable
internal fun rememberPrintJob(): PrintJob {
    val printer = (LocalContext.current.applicationContext as HairmonyApp).container.printer
    val scope = rememberCoroutineScope()
    return remember { PrintJob(printer, scope) }
}

@Composable
internal fun PrintMessage(job: PrintJob) {
    job.message?.let { Text(it, color = if (job.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
}

/** Nastavení → Tiskárna účtenek. */
@Composable
internal fun PrinterSettings() {
    val context = LocalContext.current
    val printer = (context.applicationContext as HairmonyApp).container.printer
    val permission = rememberPermissionRequest(PRINTER_PERMISSIONS, PRINTER_SETTINGS_HINT)
    val chosen by printer.chosen.collectAsState()
    val job = rememberPrintJob()
    // Zařízení se páruje v nastavení telefonu, po návratu se seznam načte znovu.
    var resumed by remember { mutableStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose { }
    }
    val enabled = remember(resumed, permission.granted) { printer.enabled }
    val paired = remember(resumed, permission.granted) { printer.paired() }

    PrinterSettingsContent(
        granted = permission.granted,
        enabled = enabled,
        paired = paired,
        chosen = chosen,
        busy = job.busy,
        onPermission = permission.request,
        onBluetooth = { context.openBluetoothSettings() },
        onChoose = printer::choose,
        onTest = { job.print(ReceiptImage::testPage) },
    )
    PrintMessage(job)
}

private fun Context.openBluetoothSettings() {
    runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
}

/** Vzhled nastavení tiskárny, bez vazby na Bluetooth. */
@Composable
internal fun PrinterSettingsContent(
    granted: Boolean,
    enabled: Boolean,
    paired: List<PrinterDevice>,
    chosen: PrinterDevice?,
    busy: Boolean,
    onPermission: () -> Unit,
    onBluetooth: () -> Unit,
    onChoose: (PrinterDevice?) -> Unit,
    onTest: () -> Unit,
) {
    val small = MaterialTheme.typography.bodySmall
    val red = MaterialTheme.colorScheme.error
    Text("Účtenky jdou tisknout přímo na malé Bluetooth tiskárně s papírem 58 mm, která umí příkazy ESC/POS.")
    if (!granted) {
        Text("Pro spojení s tiskárnou povolte Zařízení v okolí.", color = red)
        Button(onClick = onPermission) { Text("Povolit") }
        return
    }
    if (!enabled) {
        Text("Bluetooth je vypnuté.", color = red)
        Button(onClick = onBluetooth) { Text("Otevřít nastavení Bluetooth") }
        return
    }

    Text("Vyberte tiskárnu", style = MaterialTheme.typography.titleMedium)
    // Vybraná tiskárna zůstává vidět, i když už spárovaná není.
    val gone = chosen?.takeIf { c -> paired.none { it.address == c.address } }
    Column {
        paired.forEach { d -> RadioRow(d.name, d.address, d.address == chosen?.address, enabled = !busy) { onChoose(d) } }
        gone?.let { RadioRow(it.name, "Není spárovaná s tímto telefonem", true, enabled = !busy) { } }
        RadioRow("Žádná", "Účtenky jen přes tisk telefonu nebo do PDF", chosen == null, enabled = !busy) { onChoose(null) }
    }
    Text("Chybí v seznamu? Zapněte ji a spárujte v nastavení telefonu. PIN bývá 0000 nebo 1234.", style = small)
    OutlinedButton(enabled = !busy, onClick = onBluetooth) { Text("Spárovat tiskárnu") }

    HorizontalDivider()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Zkouška", style = MaterialTheme.typography.titleMedium)
        Text("Vytiskne krátký lístek bez údajů klientek. Zkontrolujte háčky, čárky a celý rámeček.")
        Button(enabled = !busy && chosen != null, onClick = onTest) { Text(if (busy) "Tisknu…" else "Vytisknout zkoušku") }
    }
    Text("Výběr platí jen pro tento telefon, do zálohy se neukládá.", style = small)
}
